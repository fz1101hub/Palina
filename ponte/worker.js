// Il ponte di Palina sul web (Cloudflare Worker).
//
// 1. Ponte per le fonti che il browser non puo' leggere (CORS): il tempo reale
//    e gli avvisi di Roma Mobilita', i monopattini Cooltra, i treni ASTRAL e il
//    ritardo tipico (release di GitHub). Solo quelle, solo in lettura e solo
//    dal sito di Palina; le risposte restano in cache pochi secondi, cosi' le
//    fonti ricevono una richiesta sola per molti utenti.
// 2. Promemoria: il sito registra i suoi promemoria (giorni, ora, testo) con la
//    sottoscrizione Web Push del browser; ogni minuto il Worker manda quelli
//    dell'ora di Roma. Niente altro si salva: nessun nome, nessuna posizione.
// 3. Arrivo dal vivo (arrivo.js): il link di chi viaggia; il server tiene solo
//    l'ultimo stato, cifrato dall'app, e lo cancella alla fine.
//
// Le chiavi VAPID le crea il Worker la prima volta e restano nel KV.

import { Arrivo, arrivo } from "./arrivo.js";

export { Arrivo };

const ORIGINI = ["https://fz1101hub.github.io", "http://localhost:8000"];

/** Le fonti ammesse, quanto restano in cache (secondi) e se la domanda si manda con POST (ASTRAL). */
const FONTI = [
  ["https://romamobilita.it/sites/default/files/rome_rtgtfs_trip_updates_feed.pb", 15],
  ["https://romamobilita.it/sites/default/files/rome_rtgtfs_vehicle_positions_feed.pb", 15],
  ["https://romamobilita.it/sites/default/files/rome_rtgtfs_service_alerts_feed.pb", 60],
  // le notizie su metro, ferrovie, tram e scioperi
  ["https://romamobilita.it/wp-json/wp/v2/infomobilita?", 120],
  ["https://romamobilita.it/wp-json/wp/v2/primo-piano?", 600],
  // gli orari delle ZTL
  ["https://romamobilita.it/wp-json/wp/v2/muoversi-a-roma/237971?", 3600],
  ["https://maas.zeus.cooltra.com/", 60],
  ["https://gestionecorse.astralspa.it/", 20, "POST"],
  ["https://www.atac.roma.it/tempo-reale/", 300],
  ["https://github.com/fz1101hub/Palina/releases/download/", 600],
];

/** I servizi Web Push dei browser: il Worker manda solo a questi. */
const SERVIZI_PUSH = [
  "fcm.googleapis.com",
  "updates.push.services.mozilla.com",
  "web.push.apple.com",
  ".notify.windows.com",
];

/** Quanti giorni e ore diversi puo' avere un browser: cinque promemoria tutti i giorni. */
const MASSIMO_TURNI = 35;

const AGENTE = "PalinaRoma-ponte (+https://github.com/fz1101hub/Palina)";

export default {
  async fetch(richiesta, env, ctx) {
    const url = new URL(richiesta.url);
    const origine = richiesta.headers.get("Origin");
    const testate = intestazioniCors(origine);
    if (richiesta.method === "OPTIONS") return new Response(null, { status: 204, headers: testate });
    if (await troppe(env.LIMITE, richiesta)) return risposta("troppe richieste", 429, testate);
    if (url.pathname === "/salute") return risposta("ok", 200, testate);
    // l'arrivo dal vivo: lo comincia l'app, lo apre chi ha il link
    if (url.pathname === "/arrivo" || url.pathname.startsWith("/arrivo/")) return arrivo(richiesta, env, () => troppe(env.LIMITE_PROMEMORIA, richiesta));
    if (url.pathname === "/vapid") {
      const chiavi = await chiaviVapid(env);
      return risposta(JSON.stringify({ chiave: chiavi.pubblica }), 200, { ...testate, "Content-Type": "application/json" });
    }
    // il resto solo dal sito di Palina
    if (!origine || !ORIGINI.includes(origine)) return risposta("origine non ammessa", 403, testate);
    if (url.pathname === "/promemoria" && richiesta.method === "POST") {
      if (await troppe(env.LIMITE_PROMEMORIA, richiesta)) return risposta("troppe richieste", 429, testate);
      return salvaPromemoria(richiesta, env, testate);
    }
    if ((richiesta.method === "GET" || richiesta.method === "POST") && url.searchParams.has("u")) {
      return ponte(url.searchParams.get("u"), richiesta, ctx, testate);
    }
    return risposta("non trovato", 404, testate);
  },

  async scheduled(evento, env, ctx) {
    ctx.waitUntil(mandaPromemoria(env, evento.scheduledTime));
  },
};

/** Oltre il limite per indirizzo (wrangler.toml); senza il limite configurato si passa. */
async function troppe(limite, richiesta) {
  if (!limite) return false;
  try {
    const { success } = await limite.limit({ key: richiesta.headers.get("CF-Connecting-IP") || "?" });
    return !success;
  } catch (e) {
    return false;
  }
}

function intestazioniCors(origine) {
  const t = { "Vary": "Origin" };
  if (origine && ORIGINI.includes(origine)) {
    t["Access-Control-Allow-Origin"] = origine;
    t["Access-Control-Allow-Methods"] = "GET, POST, OPTIONS";
    t["Access-Control-Allow-Headers"] = "Content-Type, Accept, Accept-Language";
    t["Access-Control-Max-Age"] = "86400";
  }
  return t;
}

function risposta(testo, stato, testate) {
  return new Response(testo, { status: stato, headers: { "Content-Type": "text/plain; charset=utf-8", ...testate } });
}

// --- il ponte

/** La fonte ammessa per [destinazione] e l'indirizzo da leggere, o null. Si confronta l'indirizzo gia' normalizzato ("%2e%2e" e' ".."). */
function fonteAmmessa(destinazione, metodo) {
  let u;
  try { u = new URL(destinazione); } catch (e) { return null; }
  if (u.username || u.password || u.port) return null;
  const fonte = FONTI.find(([prefisso]) => u.href.startsWith(prefisso));
  if (!fonte || (fonte[2] || "GET") !== metodo) return null;
  // un indirizzo cifrato due volte (%252e%252e) lo aprirebbe il server della fonte
  let aperto = u.pathname;
  for (let i = 0; i < 3; i++) {
    try { aperto = decodeURIComponent(aperto); } catch (e) { return null; }
  }
  if (aperto.split("/").includes("..")) return null;
  u.hash = "";
  return { indirizzo: u.href, secondi: fonte[1] };
}

async function ponte(destinazione, richiesta, ctx, testate) {
  const fonte = fonteAmmessa(destinazione, richiesta.method);
  if (!fonte) return risposta("fonte non ammessa", 403, testate);
  let corpo = null;
  if (richiesta.method === "POST") {
    corpo = await richiesta.text();
    if (corpo.length > 2000) return risposta("troppo grande", 413, testate);
    try { JSON.parse(corpo); } catch (e) { return risposta("JSON non valido", 400, testate); }
  }
  const cache = caches.default;
  const chiave = new Request("https://ponte.palina.cache/" + encodeURIComponent(fonte.indirizzo) + (corpo === null ? "" : "?corpo=" + (await impronta(corpo))));
  let copia = await cache.match(chiave);
  if (!copia) {
    let fuori;
    try {
      const intestazioni = { "User-Agent": AGENTE, "Accept": "*/*" };
      if (corpo !== null) intestazioni["Content-Type"] = "application/json";
      fuori = await fetch(fonte.indirizzo, { method: richiesta.method, headers: intestazioni, body: corpo, redirect: "follow" });
    } catch (e) {
      return risposta("fonte non raggiungibile", 502, testate);
    }
    copia = new Response(fuori.body, { status: fuori.status, headers: { "Content-Type": fuori.headers.get("Content-Type") || "application/octet-stream" } });
    if (fuori.headers.get("Last-Modified")) copia.headers.set("Last-Modified", fuori.headers.get("Last-Modified"));
    copia.headers.set("Cache-Control", "public, max-age=" + fonte.secondi);
    if (fuori.ok) ctx.waitUntil(cache.put(chiave, copia.clone()));
  }
  const uscita = new Response(copia.body, copia);
  for (const [k, v] of Object.entries(testate)) uscita.headers.set(k, v);
  uscita.headers.set("Cache-Control", "no-store");
  return uscita;
}

// --- promemoria con Web Push

/**
 * "s:<id>": la sottoscrizione e i suoi promemoria; "t:<giorno>:<HHMM>:<x>": chi avvisare in quel
 * minuto. L'elenco e' diviso in 16 parti (x = la prima cifra dell'id): due browser che salvano
 * insieme lo stesso orario non si cancellano a vicenda (KV non ha scritture atomiche, e un
 * elenco con "list" ogni minuto supererebbe il piano gratuito).
 */
async function salvaPromemoria(richiesta, env, testate) {
  let dati;
  try {
    const testo = await richiesta.text();
    if (testo.length > 20000) return risposta("troppo grande", 413, testate);
    dati = JSON.parse(testo);
  } catch (e) {
    return risposta("JSON non valido", 400, testate);
  }
  const sotto = dati && dati.sub;
  if (!sottoscrizioneValida(sotto)) return risposta("sottoscrizione non valida", 400, testate);
  const voci = (Array.isArray(dati.voci) ? dati.voci : []).slice(0, 20).map(pulisciVoce).filter(Boolean);
  // ogni giorno e ora diversi sono una scrittura nel KV, e il piano gratuito ne ha mille al giorno per tutti
  if (new Set(turni(voci)).size > MASSIMO_TURNI) return risposta("troppi orari", 400, testate);
  const id = await idSottoscrizione(sotto.endpoint);
  const prima = await env.PROMEMORIA.get("s:" + id, "json");
  const vecchie = new Set(prima ? turni(prima.voci) : []);
  const nuove = new Set(turni(voci));
  for (const turno of vecchie) if (!nuove.has(turno)) await cambiaTurno(env, turno, id, false);
  // anche quelli che c'erano gia': se ne mancava uno (scritture insieme) si rimette
  for (const turno of nuove) await cambiaTurno(env, turno, id, true);
  if (voci.length === 0) {
    await env.PROMEMORIA.delete("s:" + id);
  } else {
    const sottoscrizione = { endpoint: sotto.endpoint, keys: { p256dh: sotto.keys.p256dh, auth: sotto.keys.auth } };
    const adesso = JSON.stringify({ sub: sottoscrizione, voci });
    if (JSON.stringify(prima) !== adesso) await env.PROMEMORIA.put("s:" + id, adesso);
  }
  return risposta(JSON.stringify({ ok: true, promemoria: voci.length }), 200, { ...testate, "Content-Type": "application/json" });
}

function sottoscrizioneValida(s) {
  if (!s || typeof s.endpoint !== "string" || !s.keys) return false;
  if (typeof s.keys.p256dh !== "string" || typeof s.keys.auth !== "string") return false;
  // le chiavi vere: un punto P-256 non compresso e 16 byte. Con altre la cifratura fallirebbe ogni volta
  try {
    const punto = da64u(s.keys.p256dh);
    if (punto.length !== 65 || punto[0] !== 4 || da64u(s.keys.auth).length !== 16) return false;
  } catch (e) { return false; }
  let u;
  try { u = new URL(s.endpoint); } catch (e) { return false; }
  if (u.protocol !== "https:") return false;
  return SERVIZI_PUSH.some((h) => (h.startsWith(".") ? u.hostname.endsWith(h) : u.hostname === h));
}

function pulisciVoce(v) {
  if (!v || !Array.isArray(v.giorni) || !Number.isInteger(v.minuti) || v.minuti < 0 || v.minuti >= 1440) return null;
  const giorni = [...new Set(v.giorni.filter((g) => Number.isInteger(g) && g >= 1 && g <= 7))];
  if (giorni.length === 0) return null;
  const testo = (x, n) => String(x || "").slice(0, n);
  const apri = testo(v.apri, 200);
  return {
    id: testo(v.id, 40),
    giorni,
    minuti: v.minuti,
    titolo: testo(v.titolo, 120),
    testo: testo(v.testo, 200),
    apri: apri.startsWith("#/") ? apri : "#/",
  };
}

function turni(voci) {
  const t = [];
  for (const v of voci || []) for (const g of v.giorni) t.push(chiaveTurno(g, v.minuti));
  return t;
}

function chiaveTurno(giorno, minuti) {
  const hh = String(Math.floor(minuti / 60)).padStart(2, "0");
  const mm = String(minuti % 60).padStart(2, "0");
  return "t:" + giorno + ":" + hh + mm;
}

async function cambiaTurno(env, turno, id, aggiungi) {
  const chiave = turno + ":" + id[0];
  const elenco = new Set((await env.PROMEMORIA.get(chiave, "json")) || []);
  if (elenco.has(id) === aggiungi) return;
  if (aggiungi) elenco.add(id); else elenco.delete(id);
  if (elenco.size === 0) await env.PROMEMORIA.delete(chiave);
  else await env.PROMEMORIA.put(chiave, JSON.stringify([...elenco]));
}

/** Tutti quelli da avvisare nel turno, dalle 16 parti. */
async function delTurno(env, turno) {
  const parti = await Promise.all([..."0123456789abcdef"].map((x) => env.PROMEMORIA.get(turno + ":" + x, "json")));
  return parti.flatMap((p) => p || []);
}

/** Le prime 32 cifre esadecimali dello SHA-256. */
async function impronta(testo) {
  const h = new Uint8Array(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(testo)));
  return [...h.slice(0, 16)].map((b) => b.toString(16).padStart(2, "0")).join("");
}

const idSottoscrizione = impronta;

/** Giorno (1 = lunedi') e minuti dalla mezzanotte, ora di Roma. */
function oraDiRoma(ms) {
  const parti = new Intl.DateTimeFormat("en-GB", {
    timeZone: "Europe/Rome", weekday: "short", hour: "2-digit", minute: "2-digit", hourCycle: "h23",
  }).formatToParts(new Date(ms));
  const p = Object.fromEntries(parti.map((x) => [x.type, x.value]));
  const giorno = ["Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"].indexOf(p.weekday) + 1;
  return { giorno, minuti: Number(p.hour) * 60 + Number(p.minute) };
}

async function mandaPromemoria(env, ms) {
  const { giorno, minuti } = oraDiRoma(ms);
  const ids = await delTurno(env, chiaveTurno(giorno, minuti));
  if (ids.length === 0) return;
  // le chiavi si leggono una volta sola e la firma vale per tutti quelli dello stesso servizio:
  // un giro del Worker ha pochi millisecondi di calcolo
  const firme = { chiavi: await chiaviVapid(env), perServizio: new Map() };
  for (const id of ids) {
    const s = await env.PROMEMORIA.get("s:" + id, "json").catch(() => undefined);
    if (s === undefined) continue; // KV non risponde: gli altri si mandano lo stesso
    if (!s) {
      await cambiaTurno(env, chiaveTurno(giorno, minuti), id, false).catch(() => {});
      continue;
    }
    for (const v of s.voci.filter((x) => x.minuti === minuti && x.giorni.includes(giorno))) {
      try {
        const esito = await inviaPush(firme, s.sub, { titolo: v.titolo, testo: v.testo, apri: v.apri, id: v.id });
        if (esito.status === 404 || esito.status === 410) {
          // la sottoscrizione non c'e' piu' (notifiche tolte, browser cambiato)
          for (const turno of turni(s.voci)) await cambiaTurno(env, turno, id, false);
          await env.PROMEMORIA.delete("s:" + id);
          break;
        }
      } catch (e) {
        console.log("push non riuscita", e && e.message);
      }
    }
  }
}

// --- Web Push (RFC 8291 aes128gcm, RFC 8292 VAPID) con WebCrypto

const testoInByte = (t) => new TextEncoder().encode(t);

function unisci(...pezzi) {
  const tutto = new Uint8Array(pezzi.reduce((n, p) => n + p.length, 0));
  let i = 0;
  for (const p of pezzi) { tutto.set(p, i); i += p.length; }
  return tutto;
}

function b64u(byte) {
  const b = typeof byte === "string" ? testoInByte(byte) : byte;
  let s = "";
  for (const x of b) s += String.fromCharCode(x);
  return btoa(s).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

function da64u(testo) {
  const s = atob(testo.replace(/-/g, "+").replace(/_/g, "/") + "===".slice((testo.length + 3) % 4));
  return Uint8Array.from(s, (c) => c.charCodeAt(0));
}

async function chiaviVapid(env) {
  let chiavi = await env.PROMEMORIA.get("vapid", "json");
  if (!chiavi) {
    const coppia = await crypto.subtle.generateKey({ name: "ECDSA", namedCurve: "P-256" }, true, ["sign", "verify"]);
    const privata = await crypto.subtle.exportKey("jwk", coppia.privateKey);
    const pubblica = new Uint8Array(await crypto.subtle.exportKey("raw", coppia.publicKey));
    chiavi = { privata, pubblica: b64u(pubblica) };
    await env.PROMEMORIA.put("vapid", JSON.stringify(chiavi));
  }
  return chiavi;
}

async function jwtVapid(chiavi, pubblico) {
  const testa = b64u(JSON.stringify({ typ: "JWT", alg: "ES256" }));
  const corpo = b64u(JSON.stringify({
    aud: pubblico,
    exp: Math.floor(Date.now() / 1000) + 12 * 3600,
    sub: "https://github.com/fz1101hub/Palina",
  }));
  const chiave = await crypto.subtle.importKey("jwk", chiavi.privata, { name: "ECDSA", namedCurve: "P-256" }, false, ["sign"]);
  const firma = new Uint8Array(await crypto.subtle.sign({ name: "ECDSA", hash: "SHA-256" }, chiave, testoInByte(testa + "." + corpo)));
  return testa + "." + corpo + "." + b64u(firma);
}

async function hkdf(sale, ikm, info, lunghezza) {
  const k = await crypto.subtle.importKey("raw", ikm, "HKDF", false, ["deriveBits"]);
  return new Uint8Array(await crypto.subtle.deriveBits({ name: "HKDF", hash: "SHA-256", salt: sale, info }, k, lunghezza * 8));
}

async function cifra(sotto, testo) {
  const pubblicaUA = da64u(sotto.keys.p256dh);
  const auth = da64u(sotto.keys.auth);
  const locale = await crypto.subtle.generateKey({ name: "ECDH", namedCurve: "P-256" }, true, ["deriveBits"]);
  const pubblicaLocale = new Uint8Array(await crypto.subtle.exportKey("raw", locale.publicKey));
  const chiaveUA = await crypto.subtle.importKey("raw", pubblicaUA, { name: "ECDH", namedCurve: "P-256" }, false, []);
  const segreto = new Uint8Array(await crypto.subtle.deriveBits({ name: "ECDH", public: chiaveUA }, locale.privateKey, 256));
  const ikm = await hkdf(auth, segreto, unisci(testoInByte("WebPush: info\0"), pubblicaUA, pubblicaLocale), 32);
  const sale = crypto.getRandomValues(new Uint8Array(16));
  const cek = await hkdf(sale, ikm, testoInByte("Content-Encoding: aes128gcm\0"), 16);
  const nonce = await hkdf(sale, ikm, testoInByte("Content-Encoding: nonce\0"), 12);
  const chiave = await crypto.subtle.importKey("raw", cek, "AES-GCM", false, ["encrypt"]);
  const cifrato = new Uint8Array(await crypto.subtle.encrypt({ name: "AES-GCM", iv: nonce }, chiave, unisci(testoInByte(testo), new Uint8Array([2]))));
  const testa = new Uint8Array(16 + 4 + 1 + pubblicaLocale.length);
  testa.set(sale, 0);
  new DataView(testa.buffer).setUint32(16, 4096);
  testa[20] = pubblicaLocale.length;
  testa.set(pubblicaLocale, 21);
  return unisci(testa, cifrato);
}

async function inviaPush(firme, sotto, dati) {
  const { chiavi, perServizio } = firme;
  const servizio = new URL(sotto.endpoint).origin;
  if (!perServizio.has(servizio)) perServizio.set(servizio, await jwtVapid(chiavi, servizio));
  const jwt = perServizio.get(servizio);
  return fetch(sotto.endpoint, {
    method: "POST",
    headers: {
      "Authorization": "vapid t=" + jwt + ", k=" + chiavi.pubblica,
      "TTL": "900",
      "Urgency": "high",
      "Content-Encoding": "aes128gcm",
      "Content-Type": "application/octet-stream",
    },
    body: await cifra(sotto, JSON.stringify(dati)),
  });
}

// per le prove (node): le funzioni pure
export const _prove = { fonteAmmessa, cifra, oraDiRoma, chiaveTurno, pulisciVoce, sottoscrizioneValida, b64u, da64u, hkdf };
