// Palina sul web: il service worker. La pagina e il motore si prendono dalla
// rete quando c'e' (cosi' gli aggiornamenti arrivano subito) e dalla copia
// quando manca o e' troppo lenta. L'orario (dati/) lo tiene la pagina stessa
// nella cache "palina-dati": qui si usa solo quando manca la rete.
const NUCLEO = "palina-nucleo";
const FILE = [
  "./", "index.html", "stile.css", "palina.js", "sql-wasm.js", "sql-wasm.wasm",
  "Doto-Black.ttf", "manifest.webmanifest", "icone/icona-192.png",
];
// con una rete lentissima non si aspetta il browser: dopo 4 secondi la copia
const PAZIENZA_MS = 4000;

self.addEventListener("install", (evento) => {
  evento.waitUntil(
    caches.open(NUCLEO)
      .then((c) => c.addAll(FILE.map((f) => new Request(f, { cache: "reload" }))))
      .catch((errore) => console.warn("Palina: copia dei file non riuscita", errore)),
  );
  self.skipWaiting();
});

self.addEventListener("activate", (evento) => {
  evento.waitUntil(self.clients.claim());
});

/** Il file senza "?...": un collegamento con parametri non aggiunge copie. */
function chiave(url) {
  return url.origin + url.pathname;
}

function dallaCopia(richiesta, url, dati) {
  return caches.match(dati ? richiesta : chiave(url), { ignoreSearch: !dati })
    .then((r) => r || (richiesta.mode === "navigate" ? caches.match("./") : undefined));
}

self.addEventListener("fetch", (evento) => {
  const richiesta = evento.request;
  if (richiesta.method !== "GET") return;
  const url = new URL(richiesta.url);
  // le fonti dei tempi (Transitous...) vanno sempre in rete
  if (url.origin !== self.location.origin) return;
  const dati = url.pathname.includes("/dati/");
  const dallaRete = fetch(richiesta).then((risposta) => {
    if (risposta.ok && !dati) {
      const copia = risposta.clone();
      caches.open(NUCLEO).then((c) => c.put(chiave(url), copia));
    }
    return risposta;
  });
  if (dati) {
    // l'orario: la rete, e senza rete la copia della pagina (niente limite di tempo: e' grande)
    evento.respondWith(dallaRete.catch(() => dallaCopia(richiesta, url, true).then((r) => r || Response.error())));
    return;
  }
  evento.respondWith(new Promise((risolvi) => {
    let fatto = false;
    const usaCopia = () => dallaCopia(richiesta, url, false).then((r) => {
      if (r && !fatto) { fatto = true; risolvi(r); }
      return r;
    });
    const attesa = setTimeout(usaCopia, PAZIENZA_MS);
    dallaRete
      .then((r) => {
        clearTimeout(attesa);
        const usaRete = () => { if (!fatto) { fatto = true; risolvi(r); } };
        // il server risponde con un errore (manutenzione, sito spento): meglio la copia, se c'e'
        if (r.ok || r.type === "opaqueredirect") usaRete(); else usaCopia().then((c) => { if (!c) usaRete(); }, usaRete);
      })
      .catch(() => {
        clearTimeout(attesa);
        usaCopia().then((r) => { if (!r && !fatto) { fatto = true; risolvi(Response.error()); } });
      });
  }));
});

// i promemoria (Web Push dal ponte di Palina): titolo, testo e cosa aprire
self.addEventListener("push", (evento) => {
  let dati = {};
  try { dati = evento.data ? evento.data.json() : {}; } catch (e) { dati = {}; }
  evento.waitUntil(self.registration.showNotification(dati.titolo || "Palina Roma", {
    body: dati.testo || "",
    icon: "icone/icona-192.png",
    badge: "icone/icona-192.png",
    tag: dati.id || "palina",
    data: { apri: typeof dati.apri === "string" && dati.apri.startsWith("#/") ? dati.apri : "#/" },
  }));
});

self.addEventListener("notificationclick", (evento) => {
  evento.notification.close();
  const indirizzo = new URL("./", self.registration.scope).href + ((evento.notification.data && evento.notification.data.apri) || "#/");
  evento.waitUntil(
    self.clients.matchAll({ type: "window", includeUncontrolled: true }).then((finestre) => {
      for (const finestra of finestre) {
        if ("focus" in finestra) {
          return finestra.focus().then((f) => (f && "navigate" in f ? f.navigate(indirizzo) : f));
        }
      }
      return self.clients.openWindow(indirizzo);
    }),
  );
});
