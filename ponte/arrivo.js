// "Arrivo dal vivo": chi viaggia con Palina manda un link, e chi lo apre vede su una mappa
// dov'e' e a che ora arriva, finche' non arriva.
//
// Il server non sa leggere quello che tiene: l'app cifra (AES-GCM) con una chiave che sta nel
// link dopo il "#", e i browser quella parte non la mandano. Si tiene solo l'ultimo stato; si
// cancella venti minuti dopo la fine del viaggio, dopo un'ora senza notizie (il telefono senza
// rete non ha potuto dire che era finito) e comunque dopo sei ore.
//
//   POST /arrivo             l'app comincia: {id, scrivi}
//   POST /arrivo/<id>        l'app aggiorna (con X-Palina-Scrivi)
//   POST /arrivo/<id>/fine   l'ultimo stato, senza la posizione
//   GET  /arrivo/<id>        la pagina
//   GET  /arrivo/<id>/dati   lo stato cifrato, per la pagina

const DURA_MS = 6 * 3600 * 1000;
const DOPO_LA_FINE_MS = 20 * 60 * 1000;
const SENZA_NOTIZIE_MS = 3600 * 1000;
const PIU_LUNGO = 6000;
const ID = /^[A-Za-z0-9_-]{22}$/;

/** Una condivisione: un Durable Object ciascuna, con la sua memoria e la sua sveglia per cancellarla. */
export class Arrivo {
  constructor(ctx) {
    this.memoria = ctx.storage;
  }

  async fetch(richiesta) {
    const cosa = new URL(richiesta.url).pathname.slice(1);
    const c = await this.memoria.get("c");
    if (cosa === "crea") {
      if (c) return json({ errore: "esiste" }, 409);
      const { scrivi } = await richiesta.json();
      await this.memoria.put("c", { scrivi, dati: null, inizio: Date.now(), ora: Date.now(), fine: false });
      await this.memoria.setAlarm(Date.now() + SENZA_NOTIZIE_MS);
      return json({ ok: true });
    }
    if (!c) return json({ errore: "non c'e'" }, 404);
    if (cosa === "dati") return json({ dati: c.dati, ora: c.ora, adesso: Date.now(), fine: c.fine });
    // scrivere: solo chi l'ha cominciata
    if (richiesta.headers.get("X-Palina-Scrivi") !== c.scrivi) return json({ errore: "non permesso" }, 403);
    // finita: non si riapre
    if (c.fine) return json({ errore: "finita" }, 410);
    const testo = await richiesta.text();
    if (testo.length > PIU_LUNGO) return json({ errore: "troppo grande" }, 413);
    let dati;
    try { dati = JSON.parse(testo).dati; } catch (e) { return json({ errore: "JSON non valido" }, 400); }
    if (typeof dati !== "string" || !/^[A-Za-z0-9_-]+$/.test(dati)) return json({ errore: "dati non validi" }, 400);
    const fine = cosa === "fine";
    await this.memoria.put("c", { scrivi: c.scrivi, dati, inizio: c.inizio, ora: Date.now(), fine });
    if (fine) await this.memoria.setAlarm(Date.now() + DOPO_LA_FINE_MS);
    return json({ ok: true });
  }

  /** Suona ogni tanto invece che a ogni posizione: se c'e' ancora da aspettare si rimette. */
  async alarm() {
    const c = await this.memoria.get("c");
    const scade = !c || c.fine ? 0 : Math.min(c.ora + SENZA_NOTIZIE_MS, c.inizio + DURA_MS);
    if (scade > Date.now()) await this.memoria.setAlarm(scade);
    else await this.memoria.deleteAll();
  }
}

function json(o, stato = 200) {
  return new Response(JSON.stringify(o), { status: stato, headers: { "Content-Type": "application/json", "Cache-Control": "no-store" } });
}

function aCaso() {
  let s = "";
  for (const b of crypto.getRandomValues(new Uint8Array(16))) s += String.fromCharCode(b);
  return btoa(s).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

/** Le richieste di /arrivo; [troppe] dice se da quell'indirizzo ne sono arrivate troppe. */
export async function arrivo(richiesta, env, troppe) {
  const parti = new URL(richiesta.url).pathname.split("/").filter(Boolean);
  if (!env.ARRIVI) return json({ errore: "non attivo" }, 404);
  if (richiesta.method === "POST") {
    // l'app non manda Origin: un sito qualunque non puo' cominciare o cambiare una condivisione
    if (richiesta.headers.get("Origin")) return json({ errore: "origine non ammessa" }, 403);
    if (parti.length === 1) {
      if (await troppe()) return json({ errore: "troppe richieste" }, 429);
      const id = aCaso();
      const scrivi = aCaso();
      const r = await oggetto(env, id).fetch("https://arrivo/crea", { method: "POST", body: JSON.stringify({ scrivi }) });
      return r.ok ? json({ id, scrivi }) : json({ errore: "riprova" }, 503);
    }
    if (!ID.test(parti[1]) || parti.length > 3 || (parti.length === 3 && parti[2] !== "fine")) return json({ errore: "non trovato" }, 404);
    return oggetto(env, parti[1]).fetch("https://arrivo/" + (parti[2] || "stato"), {
      method: "POST", headers: { "X-Palina-Scrivi": richiesta.headers.get("X-Palina-Scrivi") || "" }, body: await richiesta.text(),
    });
  }
  if (richiesta.method !== "GET" && richiesta.method !== "HEAD") return json({ errore: "non ammesso" }, 405);
  if (parti.length === 2 && parti[1] === "pagina.js") {
    return new Response(PROGRAMMA, { headers: { "Content-Type": "text/javascript; charset=utf-8", "Cache-Control": "public, max-age=3600", "X-Content-Type-Options": "nosniff" } });
  }
  if (parti.length < 2 || !ID.test(parti[1])) return json({ errore: "non trovato" }, 404);
  if (parti.length === 3 && parti[2] === "dati") return oggetto(env, parti[1]).fetch("https://arrivo/dati");
  if (parti.length !== 2) return json({ errore: "non trovato" }, 404);
  return new Response(PAGINA, { headers: TESTATE_PAGINA });
}

function oggetto(env, id) {
  return env.ARRIVI.get(env.ARRIVI.idFromName(id));
}

const TESTATE_PAGINA = {
  "Content-Type": "text/html; charset=utf-8",
  "Cache-Control": "no-store",
  "X-Robots-Tag": "noindex, nofollow",
  "X-Content-Type-Options": "nosniff",
  "X-Frame-Options": "DENY",
  // alle mappe arriva solo l'indirizzo del sito, mai quello di questa condivisione
  "Referrer-Policy": "origin",
  "Content-Security-Policy": "default-src 'none'; script-src 'self' https://cdn.jsdelivr.net/npm/leaflet@1.9.4/; style-src 'unsafe-inline' https://cdn.jsdelivr.net/npm/leaflet@1.9.4/; " +
    "img-src https://tile.openstreetmap.org https://cdn.jsdelivr.net/npm/leaflet@1.9.4/ data:; connect-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'",
};

const PAGINA = `<!DOCTYPE html>
<html lang="it">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover">
<meta name="robots" content="noindex">
<meta name="color-scheme" content="light dark">
<title>Palina Roma</title>
<link rel="stylesheet" href="https://cdn.jsdelivr.net/npm/leaflet@1.9.4/dist/leaflet.css" integrity="sha256-p4NxAoJBhIIN+hmNHrzRCf9tD/miZyoHS5obTRR9BMY=" crossorigin="anonymous">
<style>
:root { --sfondo: #F6F2EC; --carta: #fff; --testo: #1C1715; --tenue: #5F5751; --accento: #8A5A00; --bordo: #DDD4C9; }
@media (prefers-color-scheme: dark) { :root { --sfondo: #0E0B0B; --carta: #161111; --testo: #F4EFEA; --tenue: #B9B1AB; --accento: #F2A900; --bordo: #2B2323; } }
* { box-sizing: border-box; }
body { margin: 0; height: 100dvh; display: flex; flex-direction: column; background: var(--sfondo); color: var(--testo); font: 16px/1.4 -apple-system, system-ui, "Segoe UI", Roboto, sans-serif; }
#mappa { flex: 1; min-height: 40dvh; background: var(--bordo); }
#mappa[hidden] { display: none; }
main { padding: 16px 18px calc(16px + env(safe-area-inset-bottom)); background: var(--carta); border-top: 1px solid var(--bordo); }
h1 { margin: 0; font-size: 15px; font-weight: 600; color: var(--tenue); }
#ora { font-size: 44px; line-height: 1.1; font-weight: 800; color: var(--accento); font-variant-numeric: tabular-nums; }
#stato { font-size: 19px; font-weight: 700; margin-top: 6px; }
#testo, #quando, footer { color: var(--tenue); }
#quando { font-size: 14px; margin-top: 8px; }
footer { font-size: 13px; margin-top: 12px; }
footer a { color: inherit; }
</style>
</head>
<body>
<div id="mappa" hidden></div>
<main aria-live="polite">
<h1 id="dove"></h1>
<div id="ora"></div>
<div id="stato"></div>
<div id="testo"></div>
<div id="quando"></div>
<footer><a href="https://github.com/fz1101hub/Palina" rel="noreferrer">Palina Roma</a> · <span id="nota"></span></footer>
</main>
<script src="https://cdn.jsdelivr.net/npm/leaflet@1.9.4/dist/leaflet.js" integrity="sha256-20nQCchB9co0qIjJZRGuk2/Z9VM+kNiyxNV1lvTlZBo=" crossorigin="anonymous"></script>
<script src="/arrivo/pagina.js"></script>
</body>
</html>`;

// il programma della pagina: legge lo stato ogni quindici secondi e lo decifra qui, nel browser
const PROGRAMMA = String.raw`(() => {
  "use strict";
  const TESTI = {
    it: { arriva: "Arrivo a {0} alle", carico: "Un momento…", fa_s: "Aggiornato {0} secondi fa", fa_m: "Aggiornato {0} minuti fa", ferma: "Posizione di {0} minuti fa: forse è in galleria", muto: "Nessun aggiornamento da {0} minuti", senza: "La posizione non c'è ancora", arrivato: "Viaggio finito: è a {0}", smesso: "Non condivide più la posizione", scaduto: "Questo link non vale più", rotto: "Il link è incompleto: aprilo dal messaggio, o copialo tutto", rete: "Nessuna connessione: riprovo", nota: "la posizione la legge solo chi ha questo link" },
    en: { arriva: "Arriving at {0} at", carico: "One moment…", fa_s: "Updated {0} seconds ago", fa_m: "Updated {0} minutes ago", ferma: "Position from {0} minutes ago: maybe in a tunnel", muto: "No updates for {0} minutes", senza: "No position yet", arrivato: "Trip over: now at {0}", smesso: "No longer sharing the position", scaduto: "This link is no longer valid", rotto: "The link is incomplete: open it from the message, or copy all of it", rete: "No connection: trying again", nota: "only people with this link can read the position" },
    fr: { arriva: "Arrivée à {0} à", carico: "Un instant…", fa_s: "Mis à jour il y a {0} secondes", fa_m: "Mis à jour il y a {0} minutes", ferma: "Position d'il y a {0} minutes : peut-être dans un tunnel", muto: "Aucune mise à jour depuis {0} minutes", senza: "Pas encore de position", arrivato: "Trajet terminé : arrivée à {0}", smesso: "La position n'est plus partagée", scaduto: "Ce lien n'est plus valable", rotto: "Le lien est incomplet : ouvrez-le depuis le message, ou copiez-le en entier", rete: "Pas de connexion : nouvel essai", nota: "seules les personnes qui ont ce lien lisent la position" },
    es: { arriva: "Llega a {0} a las", carico: "Un momento…", fa_s: "Actualizado hace {0} segundos", fa_m: "Actualizado hace {0} minutos", ferma: "Posición de hace {0} minutos: quizá en un túnel", muto: "Sin novedades desde hace {0} minutos", senza: "Aún no hay posición", arrivato: "Viaje terminado: está en {0}", smesso: "Ya no comparte la posición", scaduto: "Este enlace ya no es válido", rotto: "El enlace está incompleto: ábrelo desde el mensaje o cópialo entero", rete: "Sin conexión: lo intento de nuevo", nota: "la posición solo la lee quien tiene este enlace" },
    de: { arriva: "Ankunft {0} um", carico: "Einen Moment…", fa_s: "Vor {0} Sekunden aktualisiert", fa_m: "Vor {0} Minuten aktualisiert", ferma: "Position von vor {0} Minuten: vielleicht im Tunnel", muto: "Seit {0} Minuten keine Neuigkeiten", senza: "Noch keine Position", arrivato: "Fahrt beendet: jetzt bei {0}", smesso: "Die Position wird nicht mehr geteilt", scaduto: "Dieser Link gilt nicht mehr", rotto: "Der Link ist unvollständig: öffne ihn aus der Nachricht oder kopiere ihn ganz", rete: "Keine Verbindung: neuer Versuch", nota: "nur wer diesen Link hat, kann die Position lesen" },
    pt: { arriva: "Chegada a {0} às", carico: "Um momento…", fa_s: "Atualizado há {0} segundos", fa_m: "Atualizado há {0} minutos", ferma: "Posição de {0} minutos atrás: talvez em um túnel", muto: "Sem novidades há {0} minutos", senza: "Ainda sem posição", arrivato: "Viagem encerrada: está em {0}", smesso: "Não compartilha mais a posição", scaduto: "Este link não vale mais", rotto: "O link está incompleto: abra pela mensagem ou copie inteiro", rete: "Sem conexão: tentando de novo", nota: "só quem tem este link lê a posição" },
  };
  const mia = (navigator.languages || [navigator.language || "it"]).map((l) => l.slice(0, 2)).find((l) => TESTI[l]) || "en";
  const T = TESTI[mia];
  document.documentElement.lang = mia;
  const di = (t, x) => t.replace("{0}", x);
  const $ = (id) => document.getElementById(id);
  const scrivi = (id, testo) => { if ($(id).textContent !== testo) $(id).textContent = testo; };
  scrivi("nota", T.nota);
  scrivi("stato", T.carico);

  const da64 = (t) => Uint8Array.from(atob(t.replace(/-/g, "+").replace(/_/g, "/") + "===".slice((t.length + 3) % 4)), (c) => c.charCodeAt(0));
  const chiaveTesto = location.hash.slice(1);
  let chiave = null;
  let mappa = null, segno = null, alone = null, ultimo = null, ricevuto = 0, eta = 0, fermo = false;

  function solo(testo) {
    fermo = true;
    for (const id of ["dove", "ora", "testo", "quando"]) scrivi(id, "");
    scrivi("stato", testo);
    $("mappa").hidden = true;
  }

  async function decifra(testo) {
    const b = da64(testo);
    const chiaro = await crypto.subtle.decrypt({ name: "AES-GCM", iv: b.slice(0, 12) }, chiave, b.slice(12));
    return JSON.parse(new TextDecoder().decode(chiaro));
  }

  function disegna(s) {
    if (typeof s.lat !== "number" || typeof s.lon !== "number" || !window.L) return;
    const dove = [s.lat, s.lon];
    const colore = "#" + ((Number(s.colore) || 0x862633) & 0xffffff).toString(16).padStart(6, "0");
    if (!mappa) {
      $("mappa").hidden = false;
      mappa = L.map("mappa", { zoomControl: true, attributionControl: true }).setView(dove, 15);
      L.tileLayer("https://tile.openstreetmap.org/{z}/{x}/{y}.png", { maxZoom: 19, attribution: "&copy; <a href=\"https://www.openstreetmap.org/copyright\">OpenStreetMap</a>" }).addTo(mappa);
      alone = L.circle(dove, { radius: 0, stroke: false, fillOpacity: 0.15 }).addTo(mappa);
      segno = L.circleMarker(dove, { radius: 11, color: "#fff", weight: 3, fillOpacity: 1 }).addTo(mappa);
    } else if (!mappa.getBounds().pad(-0.2).contains(dove)) {
      mappa.panTo(dove);
    }
    segno.setLatLng(dove).setStyle({ fillColor: colore });
    alone.setLatLng(dove).setRadius(Math.min(Number(s.precisione) || 0, 1000)).setStyle({ fillColor: colore });
  }

  /** Le righe che cambiano da sole col passare del tempo. */
  function tempi() {
    if (!ultimo || fermo) return;
    const secondi = Math.max(0, Math.round((Date.now() - ricevuto) / 1000) + eta);
    const minuti = Math.round(secondi / 60);
    // di quanto e' piu' vecchia la posizione dello stato che la porta
    const ferma = Math.round((secondi * 1000 + (ultimo.pos ? ultimo.ora - ultimo.pos : 0)) / 60000);
    scrivi("quando", minuti >= 4 ? di(T.muto, minuti) : ultimo.pos && ferma >= 3 ? di(T.ferma, ferma) : !ultimo.pos ? T.senza : secondi < 90 ? di(T.fa_s, secondi) : di(T.fa_m, minuti));
  }

  async function giro() {
    if (fermo || document.hidden) return;
    let r;
    try {
      r = await fetch(location.pathname + "/dati", { cache: "no-store" });
    } catch (e) {
      if (!ultimo) scrivi("stato", T.rete);
      return;
    }
    if (r.status === 404) return solo(ultimo && ultimo.fine ? $("stato").textContent : T.scaduto);
    if (!r.ok) return;
    const o = await r.json();
    if (!o.dati) return;
    let s;
    try { s = await decifra(o.dati); } catch (e) { return solo(T.rotto); }
    ultimo = s;
    ricevuto = Date.now();
    eta = Math.max(0, Math.round((o.adesso - o.ora) / 1000));
    if (s.fine) return solo(s.arrivato ? di(T.arrivato, s.nome) : T.smesso);
    document.title = s.arrivo + " · " + s.nome;
    scrivi("dove", di(T.arriva, s.nome));
    scrivi("ora", String(s.arrivo || ""));
    scrivi("stato", String(s.titolo || ""));
    scrivi("testo", String(s.testo || ""));
    disegna(s);
    tempi();
  }

  (async () => {
    try {
      const b = da64(chiaveTesto);
      if (b.length !== 16) throw new Error("chiave");
      chiave = await crypto.subtle.importKey("raw", b, "AES-GCM", false, ["decrypt"]);
    } catch (e) {
      return solo(T.rotto);
    }
    await giro();
    setInterval(giro, 15000);
    setInterval(tempi, 5000);
    document.addEventListener("visibilitychange", giro);
  })();
})();
`;

export const _prove = { ID, PAGINA, PROGRAMMA };
