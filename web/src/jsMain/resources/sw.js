// Palina sul web: il service worker. La pagina e il motore si prendono dalla
// rete quando c'e' (cosi' gli aggiornamenti arrivano subito) e dalla copia
// quando manca. L'orario (dati/) lo tiene la pagina stessa nella cache
// "palina-dati": qui si usa solo quando manca la rete.
const NUCLEO = "palina-nucleo";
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
  const dati = url.pathname.includes("/dati/");
  evento.respondWith(
    fetch(richiesta)
      .then((risposta) => {
        if (risposta.ok && !dati) {
          const copia = risposta.clone();
          caches.open(NUCLEO).then((c) => c.put(richiesta, copia));
        }
        return risposta;
      })
      .catch(() =>
        caches.match(richiesta, { ignoreSearch: !dati })
          .then((r) => r || (richiesta.mode === "navigate" ? caches.match("./") : undefined))
          .then((r) => r || Response.error()),
      ),
  );
});
