// Prova il ponte (ponte/worker.js) senza Cloudflare: cifratura Web Push
// decifrata con http_ece, firma VAPID, salvataggio e invio dei promemoria con
// un KV finto. node prova_ponte.mjs (con worker.mjs nella stessa cartella)
import mod, { _prove } from "./worker.mjs";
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
const attese = [];
const ctx = { waitUntil: (p) => attese.push(p) };
// lunedi' 30 novembre 2026 alle 9:00 di Roma: parte; la seconda volta il browser dice 410 e si toglie tutto
await mod.scheduled({ scheduledTime: Date.UTC(2026, 10, 30, 8, 0) }, env, ctx);
await mod.scheduled({ scheduledTime: Date.UTC(2026, 11, 7, 8, 0) }, env, ctx);
await Promise.all(attese);
assert.equal(inviate, 2);
assert.deepEqual([...kv.keys()], ["vapid"]);
console.log("ponte: tutte le prove passate");
