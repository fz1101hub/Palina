// Palina sul web: il service worker. La pagina e il motore si prendono dalla
// rete quando c'e' (cosi' gli aggiornamenti arrivano subito) e dalla copia
// quando manca; l'orario (dati/*.deflate?v=...) si scarica una volta per versione.
const NUCLEO = "palina-nucleo";
const DATI = "palina-dati";
const FILE = [
  "./", "index.html", "stile.css", "palina.js", "sql-wasm.js", "sql-wasm.wasm",
  "Doto-Black.ttf", "manifest.webmanifest", "icone/icona-192.png",
];

self.addEventListener("install", (evento) => {
  evento.waitUntil(
    caches.open(NUCLEO).then((c) => c.addAll(FILE.map((f) => new Request(f, { cache: "reload" })))).catch(() => {}),
  );
  self.skipWaiting();
});

self.addEventListener("activate", (evento) => {
  evento.waitUntil(self.clients.claim());
});

self.addEventListener("fetch", (evento) => {
  const richiesta = evento.request;
  if (richiesta.method !== "GET") return;
  const url = new URL(richiesta.url);
  // le fonti dei tempi (Transitous...) vanno sempre in rete
  if (url.origin !== self.location.origin) return;

  if (url.pathname.includes("/dati/") && url.pathname.endsWith(".deflate")) {
    evento.respondWith(orario(richiesta, url));
    return;
  }
  evento.respondWith(
    fetch(richiesta)
      .then((risposta) => {
        if (risposta.ok && !url.pathname.endsWith("versione.json")) {
          const copia = risposta.clone();
          caches.open(NUCLEO).then((c) => c.put(richiesta, copia));
        } else if (risposta.ok) {
          const copia = risposta.clone();
          caches.open(DATI).then((c) => c.put(url.pathname, copia));
        }
        return risposta;
      })
      .catch(() =>
        caches.match(url.pathname.endsWith("versione.json") ? url.pathname : richiesta, { ignoreSearch: true })
          .then((r) => r || caches.match("./")),
      ),
  );
});

/** L'orario: dalla copia se e' la stessa versione, altrimenti dalla rete (e si tolgono le vecchie). */
async function orario(richiesta, url) {
  const cassetto = await caches.open(DATI);
  const salvata = await cassetto.match(richiesta);
  if (salvata) return salvata;
  const risposta = await fetch(richiesta);
  if (risposta.ok) {
    for (const vecchia of await cassetto.keys()) {
      const u = new URL(vecchia.url);
      if (u.pathname === url.pathname && u.search !== url.search) await cassetto.delete(vecchia);
    }
    await cassetto.put(richiesta, risposta.clone());
  }
  return risposta;
}
