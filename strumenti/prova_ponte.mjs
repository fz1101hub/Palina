// Prova il ponte (ponte/worker.js) senza Cloudflare: cifratura Web Push
// decifrata con http_ece, firma VAPID, salvataggio e invio dei promemoria con
// un KV finto, e l'arrivo dal vivo con un Durable Object finto.
// node prova_ponte.mjs (con worker.js e arrivo.js nella stessa cartella, "type": "module")
import mod, { _prove, Arrivo } from "./worker.js";
import * as ece from "http_ece";
import crypto from "node:crypto";
import assert from "node:assert/strict";

const b64 = (b) => Buffer.from(b).toString("base64url");
const ua = crypto.createECDH("prime256v1");
ua.generateKeys();
const auth = crypto.randomBytes(16);
const sub = { endpoint: "https://fcm.googleapis.com/fcm/send/abc", keys: { p256dh: b64(ua.getPublicKey()), auth: b64(auth) } };

// cifratura (RFC 8291): la decifra una libreria indipendente
const corpo = await _prove.cifra(sub, JSON.stringify({ titolo: "Lavoro · 64" }));
assert.equal(ece.decrypt(Buffer.from(corpo), { version: "aes128gcm", privateKey: ua, authSecret: auth }).toString(), '{"titolo":"Lavoro · 64"}');

// l'ora di Roma: martedi' 1 dicembre 2026 alle 8:10 (7:10 UTC) e in estate
assert.deepEqual(_prove.oraDiRoma(Date.UTC(2026, 11, 1, 7, 10)), { giorno: 2, minuti: 490 });
assert.deepEqual(_prove.oraDiRoma(Date.UTC(2026, 6, 5, 6, 10)), { giorno: 7, minuti: 490 });

// solo i servizi push dei browser, solo collegamenti interni
assert.equal(_prove.sottoscrizioneValida(sub), true);
assert.equal(_prove.sottoscrizioneValida({ ...sub, endpoint: "https://esempio.it/x" }), false);
// chiavi finte: accettarle vorrebbe dire scrivere nel KV per niente e fallire a ogni invio
assert.equal(_prove.sottoscrizioneValida({ ...sub, keys: { p256dh: "x", auth: b64(auth) } }), false);
assert.equal(_prove.sottoscrizioneValida({ ...sub, keys: { ...sub.keys, auth: "abc" } }), false);
assert.equal(_prove.pulisciVoce({ id: "p", giorni: [1, 9], minuti: 490, apri: "javascript:x" }).apri, "#/");

// salvataggio, origine, cambio di orario e invio con una firma VAPID valida
const kv = new Map();
const env = { PROMEMORIA: {
  async get(k, t) { const v = kv.get(k); return v == null ? null : (t === "json" ? JSON.parse(v) : v); },
  async put(k, v) { kv.set(k, v); },
  async delete(k) { kv.delete(k); },
} };
const sito = { Origin: "https://fz1101hub.github.io" };
const manda = (voci, testate = sito) =>
  mod.fetch(new Request("https://ponte.example/promemoria", { method: "POST", headers: testate, body: JSON.stringify({ sub, voci }) }), env, {});
const { chiave } = await (await mod.fetch(new Request("https://ponte.example/vapid"), env, {})).json();
const voce = { id: "p1", giorni: [1, 2, 3, 4, 5], minuti: 490, titolo: "Lavoro · 64", testo: "Tocca", apri: "#/fermata/70078" };
assert.equal((await manda([voce])).status, 200);
assert.equal([...kv.keys()].filter((k) => k.startsWith("t:")).length, 5);
assert.equal((await manda([voce], { Origin: "https://altro.example" })).status, 403);
assert.equal((await manda([{ ...voce, giorni: [1], minuti: 540 }])).status, 200);
const turni = () => [...kv.keys()].filter((k) => k.startsWith("t:"));
assert.equal(turni().length, 1);
assert.match(turni()[0], /^t:1:0900:[0-9a-f]$/);
// il turno perso (due browser che scrivevano insieme) torna salvando di nuovo
kv.delete(turni()[0]);
assert.equal((await manda([{ ...voce, giorni: [1], minuti: 540 }])).status, 200);
assert.equal(turni().length, 1);

// lo stesso elenco di nuovo non scrive niente; troppi orari diversi si rifiutano
{
  let scritture = 0;
  const put = env.PROMEMORIA.put;
  env.PROMEMORIA.put = async (k, v) => { scritture++; return put(k, v); };
  assert.equal((await manda([{ ...voce, giorni: [1], minuti: 540 }])).status, 200);
  assert.equal(scritture, 0);
  const tanti = Array.from({ length: 6 }, (_, i) => ({ ...voce, id: "p" + i, giorni: [1, 2, 3, 4, 5, 6, 7], minuti: 400 + i }));
  assert.equal((await manda(tanti)).status, 400);
  assert.equal(scritture, 0);
  env.PROMEMORIA.put = put;
}

// le fonti: solo quelle dell'elenco, anche con gli indirizzi cifrati
const ammessa = (u, metodo = "GET") => _prove.fonteAmmessa(u, metodo) !== null;
const corse = "https://github.com/fz1101hub/Palina/releases/download/";
assert.ok(ammessa(corse + "ultima/affidabilita.json"));
assert.ok(ammessa("https://romamobilita.it/sites/default/files/rome_rtgtfs_service_alerts_feed.pb"));
assert.ok(ammessa("https://gestionecorse.astralspa.it/api/partenze", "POST"));
assert.ok(!ammessa("https://gestionecorse.astralspa.it/api/partenze", "GET"));
assert.ok(!ammessa(corse + "ultima/affidabilita.json", "POST"));
for (const u of [
  corse + "../../../../altro/progetto", corse + "%2e%2e/%2e%2e/%2e%2e/%2e%2e/altro", corse + "%252e%252e/%252e%252e/altro",
  "https://github.com@example.org/", "https://romamobilita.it.example.org/", "http://romamobilita.it/sites/default/files/rome_rtgtfs_service_alerts_feed.pb",
  "non un indirizzo",
]) assert.ok(!ammessa(u), u);
// troppe richieste dallo stesso indirizzo
const pieno = { ...env, LIMITE: { limit: async () => ({ success: false }) } };
assert.equal((await mod.fetch(new Request("https://ponte.example/salute"), pieno, {})).status, 429);

// --- l'arrivo dal vivo

const oggetti = new Map();
const sveglie = new Map();
env.ARRIVI = {
  idFromName: (n) => n,
  get(n) {
    if (!oggetti.has(n)) {
      const m = new Map();
      oggetti.set(n, new Arrivo({ storage: {
        async get(k) { return structuredClone(m.get(k)); }, async put(k, v) { m.set(k, structuredClone(v)); },
        async setAlarm(t) { sveglie.set(n, t); }, async deleteAll() { m.clear(); },
      } }));
    }
    return { fetch: (u, i) => oggetti.get(n).fetch(new Request(u, i)) };
  },
};
const P = "https://ponte.example";
const chiama = (dove, init) => mod.fetch(new Request(P + dove, init), env, {});
const nuovo = await chiama("/arrivo", { method: "POST", body: "{}" });
assert.equal(nuovo.status, 200);
const { id: idA, scrivi } = await nuovo.json();
assert.match(idA, /^[A-Za-z0-9_-]{22}$/);
assert.notEqual(idA, scrivi);
// un sito qualunque non puo' cominciarne una
assert.equal((await chiama("/arrivo", { method: "POST", body: "{}", headers: { Origin: "https://altro.example" } })).status, 403);
// cifrato come fa l'app: 12 byte a caso, il cifrato, il sigillo
const chiaveA = crypto.randomBytes(16);
const cifraA = (o) => {
  const iv = crypto.randomBytes(12);
  const c = crypto.createCipheriv("aes-128-gcm", chiaveA, iv);
  return b64(Buffer.concat([iv, c.update(JSON.stringify(o)), c.final(), c.getAuthTag()]));
};
const metti = (cosa, o, s = scrivi) => chiama("/arrivo/" + idA + cosa, { method: "POST", headers: { "X-Palina-Scrivi": s }, body: JSON.stringify({ dati: cifraA(o) }) });
assert.equal((await metti("", { nome: "Casa" }, "sbagliato")).status, 403);
assert.equal((await metti("", { nome: "Casa", arrivo: "15:02", lat: 41.9, lon: 12.5 })).status, 200);
const letto = await (await chiama("/arrivo/" + idA + "/dati")).json();
assert.equal(letto.fine, false);
assert.ok(!JSON.stringify(letto).includes("Casa"), "il server non deve poter leggere");
const bA = Buffer.from(letto.dati, "base64url");
const kA = await crypto.webcrypto.subtle.importKey("raw", chiaveA, "AES-GCM", false, ["decrypt"]);
assert.equal(JSON.parse(Buffer.from(await crypto.webcrypto.subtle.decrypt({ name: "AES-GCM", iv: bA.subarray(0, 12) }, kA, bA.subarray(12)))).arrivo, "15:02");
assert.equal((await chiama("/arrivo/" + idA, { method: "POST", headers: { "X-Palina-Scrivi": scrivi }, body: JSON.stringify({ dati: "<script>" }) })).status, 400);
assert.equal((await chiama("/arrivo/" + idA, { method: "POST", headers: { "X-Palina-Scrivi": scrivi }, body: "x".repeat(7000) })).status, 413);
const pagina = await chiama("/arrivo/" + idA);
assert.equal(pagina.status, 200);
assert.match(pagina.headers.get("Content-Security-Policy"), /default-src 'none'/);
assert.equal(pagina.headers.get("Referrer-Policy"), "origin");
new Function(await (await chiama("/arrivo/pagina.js")).text());
assert.equal((await chiama("/arrivo/AAAAAAAAAAAAAAAAAAAAAA/dati")).status, 404);
assert.equal((await chiama("/arrivo/../x")).status, 403);
// senza notizie per un'ora (il telefono senza rete non ha detto che era finita) si cancella; altrimenti si aspetta
{
  const vero = Date.now;
  const via = await (await chiama("/arrivo", { method: "POST", body: "{}" })).json();
  const scriviVia = () => chiama("/arrivo/" + via.id, { method: "POST", headers: { "X-Palina-Scrivi": via.scrivi }, body: JSON.stringify({ dati: "AAAA" }) });
  const inizio = vero();
  try {
    Date.now = () => inizio + 50 * 60_000;
    assert.equal((await scriviVia()).status, 200);
    Date.now = () => inizio + 61 * 60_000;
    await oggetti.get(via.id).alarm();
    assert.equal((await chiama("/arrivo/" + via.id + "/dati")).status, 200);
    assert.equal(sveglie.get(via.id), inizio + 110 * 60_000);
    Date.now = () => inizio + 111 * 60_000;
    await oggetti.get(via.id).alarm();
    assert.equal((await scriviVia()).status, 404);
  } finally {
    Date.now = vero;
  }
}
// la fine: resta venti minuti, poi si cancella; non si riapre
assert.equal((await metti("/fine", { fine: true, arrivato: true })).status, 200);
assert.equal((await metti("", { nome: "Casa" })).status, 410);
assert.ok(sveglie.get(idA) - Date.now() <= 20 * 60_000);
assert.equal((await (await chiama("/arrivo/" + idA + "/dati")).json()).fine, true);
await oggetti.get(idA).alarm();
assert.equal((await chiama("/arrivo/" + idA + "/dati")).status, 404);
// un ponte senza Durable Object: l'app dice che non e' ancora attivo
assert.equal((await mod.fetch(new Request(P + "/arrivo", { method: "POST", body: "{}" }), { ...env, ARRIVI: undefined }, {})).status, 404);

const raw = Buffer.from(chiave, "base64url");
const pubblica = crypto.createPublicKey({ key: { kty: "EC", crv: "P-256", x: b64(raw.subarray(1, 33)), y: b64(raw.subarray(33)) }, format: "jwk" });
let inviate = 0;
globalThis.fetch = async (url, init) => {
  const [a, b, c] = init.headers.Authorization.match(/t=([^,]+)/)[1].split(".");
  assert.ok(crypto.verify("sha256", Buffer.from(a + "." + b), { key: pubblica, dsaEncoding: "ieee-p1363" }, Buffer.from(c, "base64url")));
  const testo = ece.decrypt(Buffer.from(init.body), { version: "aes128gcm", privateKey: ua, authSecret: auth }).toString();
  assert.equal(JSON.parse(testo).apri, "#/fermata/70078");
  inviate++;
  return new Response(null, { status: inviate === 1 ? 201 : 410 });
};
// un turno rimasto senza sottoscrizione, col KV che non accetta scritture, non ferma gli altri
const turnoOrfano = [...kv.keys()].find((k) => k.startsWith("t:")).slice(0, -1) + "0";
const elencoPrima = kv.get(turnoOrfano);
kv.set(turnoOrfano, JSON.stringify([...(elencoPrima ? JSON.parse(elencoPrima) : []), "0rfano"]));
const del = env.PROMEMORIA.delete, metteva = env.PROMEMORIA.put;
env.PROMEMORIA.delete = env.PROMEMORIA.put = async () => { throw new Error("quota"); };
const attese = [];
const ctx = { waitUntil: (p) => attese.push(p) };
// lunedi' 30 novembre 2026 alle 9:00 di Roma: parte; la seconda volta il browser dice 410 e si toglie tutto
await mod.scheduled({ scheduledTime: Date.UTC(2026, 10, 30, 8, 0) }, env, ctx);
await Promise.all(attese);
assert.equal(inviate, 1);
env.PROMEMORIA.delete = del;
env.PROMEMORIA.put = metteva;
await mod.scheduled({ scheduledTime: Date.UTC(2026, 11, 7, 8, 0) }, env, ctx);
await Promise.all(attese);
assert.equal(inviate, 2);
assert.deepEqual([...kv.keys()], ["vapid"]);
console.log("ponte: tutte le prove passate");
