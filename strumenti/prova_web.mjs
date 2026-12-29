// Prova Palina sul web in Chromium, come un telefono a Roma: Home (con una
// preferita chiamata "Lavoro" e la posizione a Termini), ricerca e fermata.
//   node strumenti/prova_web.mjs http://localhost:8000/ CARTELLA_IMMAGINI
import { chromium } from "playwright";
import { mkdirSync, writeFileSync } from "node:fs";

const [indirizzo, cartella] = process.argv.slice(2);
mkdirSync(cartella, { recursive: true });
const registro = [];
// la prova fallisce (e il sito non si pubblica) con un errore nella pagina o una schermata che non si apre
let fallita = false;
const browser = await chromium.launch();

async function prova(tema) {
  const contesto = await browser.newContext({
    viewport: { width: 412, height: 915 },
    deviceScaleFactor: 2,
    isMobile: true,
    hasTouch: true,
    geolocation: { latitude: 41.9010, longitude: 12.5005 },
    permissions: ["geolocation"],
    locale: "it-IT",
    timezoneId: "Europe/Rome",
    colorScheme: tema,
  });
  await contesto.addInitScript(() => {
    if (!localStorage.getItem("preferiti")) {
      localStorage.setItem("preferiti", JSON.stringify(["70078", "05000"]));
      localStorage.setItem("nomi_fermate", JSON.stringify({ "70078": "Lavoro" }));
      localStorage.setItem("posizione", "si");
    }
  });
  const pagina = await contesto.newPage();
  pagina.on("console", (m) => {
    registro.push(`[${tema}] console.${m.type()}: ${m.text()}`);
    // la politica di sicurezza della pagina (index.html) non deve fermare niente di quello che serve
    if (/Content Security Policy/i.test(m.text())) fallita = true;
  });
  pagina.on("pageerror", (e) => {
    fallita = true;
    registro.push(`[${tema}] ERRORE: ${e.message}\n${e.stack}`);
  });
  pagina.on("requestfailed", (r) => registro.push(`[${tema}] rete fallita: ${r.url()} ${r.failure()?.errorText}`));

  const inizio = Date.now();
  await pagina.goto(indirizzo);
  await pagina.waitForSelector(".sezione", { timeout: 120000 });
  registro.push(`[${tema}] Home pronta in ${Date.now() - inizio} ms`);
  // i tempi arrivano da Transitous
  await pagina.waitForTimeout(12000);
  await pagina.screenshot({ path: `${cartella}/home-${tema}.png`, fullPage: true });

  await pagina.fill("input[type=search]", "termini");
  await pagina.waitForTimeout(800);
  await pagina.screenshot({ path: `${cartella}/cerca-${tema}.png` });
  // una linea si apre dalla ricerca, come sulle app
  await pagina.fill("input[type=search]", "64");
  await pagina.waitForTimeout(800);
  const trovate = await pagina.$$(".linee-trovate a");
  registro.push(`[${tema}] ricerca "64": ${trovate.length} linee`);
  if (trovate.length === 0) fallita = true;
  await pagina.screenshot({ path: `${cartella}/cerca-linea-${tema}.png` });
  await pagina.fill("input[type=search]", "");

  await pagina.goto(indirizzo + "#/fermata/70078");
  await pagina.waitForSelector(".intestazione h1", { timeout: 30000 });
  await pagina.waitForTimeout(12000);
  // si fissa la prima linea con la puntina
  const puntina = await pagina.$(".riga .puntina");
  if (puntina) {
    await puntina.click();
    await pagina.waitForTimeout(500);
  }
  await pagina.screenshot({ path: `${cartella}/fermata-${tema}.png`, fullPage: true });
  registro.push(`[${tema}] fermata: ${(await pagina.$$(".riga")).length} righe`);

  // la linea dalla fermata: mappa, direzioni e fermate
  const linea = await pagina.$(".voce.linea");
  if (linea) {
    await linea.click();
    try {
      await pagina.waitForSelector(".mappa.leaflet-container", { timeout: 30000 });
      await pagina.waitForTimeout(6000);
      registro.push(`[${tema}] linea: ${(await pagina.$$(".fermata-linea")).length} fermate, ${await pagina.title()}`);
    } catch (e) {
      fallita = true;
      registro.push(`[${tema}] linea: la mappa non si apre (${e.message})`);
    }
    await pagina.screenshot({ path: `${cartella}/linea-${tema}.png`, fullPage: true });
  } else {
    fallita = true;
    registro.push(`[${tema}] fermata: nessuna linea da aprire`);
  }

  // le previsioni della pioggia arrivano davvero al browser? (se piove i tragitti cambiano ordine)
  pagina.on("response", async (r) => {
    if (r.url().includes("open-meteo")) registro.push(`[${tema}] meteo: ${r.status()} ${(await r.text().catch(() => "")).slice(0, 200)}`);
  });
  // un tragitto da Termini al Colosseo: la scelta del luogo, i risultati e il dettaglio
  await pagina.goto(indirizzo + "#/luogo/da/termini");
  await pagina.waitForSelector(".voce.scegli", { timeout: 30000 });
  await (await pagina.$$(".voce.scegli"))[0].click();
  await pagina.goto(indirizzo + "#/luogo/a/colosseo");
  await pagina.waitForTimeout(1500);
  await pagina.screenshot({ path: `${cartella}/luogo-${tema}.png` });
  await (await pagina.$$(".voce.scegli"))[0].click();
  try {
    await pagina.waitForSelector(".carta-tragitto", { timeout: 60000 });
    registro.push(`[${tema}] tragitti: ${(await pagina.$$(".carta-tragitto")).length} carte`);
    await pagina.screenshot({ path: `${cartella}/tragitti-${tema}.png`, fullPage: true });
    // "Prima o dopo?": quanto dura lo stesso viaggio partendo a un'altra ora
    await pagina.click(".risultati p.rientro button.scelta");
    await pagina.waitForFunction(() => document.querySelectorAll(".partenza-possibile").length > 2, null, { timeout: 60000 });
    registro.push(`[${tema}] prima o dopo: ${(await pagina.$$(".partenza-possibile")).length} partenze, "${await pagina.textContent(".quando-partire p")}"`);
    await pagina.screenshot({ path: `${cartella}/quando-${tema}.png`, fullPage: true });
    await pagina.click(".quando-partire .capo button");
    // senza gradini: la ricerca riparte
    await pagina.click(".interruttore input");
    await pagina.waitForTimeout(500);
    await pagina.waitForSelector(".carta-tragitto", { timeout: 60000 });
    registro.push(`[${tema}] tragitti senza gradini: ${(await pagina.$$(".carta-tragitto")).length} carte`);
    // "Passa per…": una sosta lungo la strada, e il tragitto in due pezzi
    await pagina.goto(indirizzo + "#/luogo/sosta/navona");
    await pagina.waitForSelector(".voce.scegli", { timeout: 30000 });
    await pagina.waitForTimeout(1500);
    await (await pagina.$$(".voce.scegli"))[0].click();
    await pagina.waitForFunction(() => /Sosta a /.test(document.querySelector(".risultati")?.textContent || ""), null, { timeout: 60000 });
    registro.push(`[${tema}] tragitti con la sosta: ${(await pagina.$$(".carta-tragitto")).length} carte`);
    await pagina.screenshot({ path: `${cartella}/sosta-${tema}.png`, fullPage: true });
    await (await pagina.$$(".carta-tragitto"))[0].click();
    await pagina.waitForSelector(".dettaglio-tragitto", { timeout: 30000 });
    await pagina.waitForTimeout(5000);
    await pagina.screenshot({ path: `${cartella}/tragitto-${tema}.png`, fullPage: true });
  } catch (e) {
    // Transitous puo' non rispondere: si annota senza fermare la pubblicazione
    registro.push(`[${tema}] tragitti: nessun risultato (${e.message})`);
    await pagina.screenshot({ path: `${cartella}/tragitti-${tema}.png`, fullPage: true });
  }

  // impostazioni: la lingua cambia i testi
  await pagina.goto(indirizzo + "#/impostazioni");
  await pagina.waitForSelector("select.seleziona", { timeout: 30000 });
  await pagina.screenshot({ path: `${cartella}/impostazioni-${tema}.png`, fullPage: true });
  if (!(await pagina.isChecked("#pioggia"))) {
    fallita = true;
    registro.push(`[${tema}] impostazioni: «Se piove, meno strada a piedi» dovrebbe essere acceso`);
  }
  // l'abbonamento: scelto il mensile compare fino a quando vale
  await pagina.selectOption("#abbonamento", "mese");
  const vale = await pagina.textContent("section:has(#abbonamento) .messaggio");
  if (!/\d|domani|ultimo giorno/.test(vale ?? "")) {
    fallita = true;
    registro.push(`[${tema}] abbonamento: "${vale}"`);
  }
  await pagina.selectOption("#abbonamento", "");
  // la mappa dal vivo (anche senza ponte la pagina si apre e dice cosa succede)
  await pagina.goto(indirizzo + "#/mappa");
  await pagina.waitForSelector(".mappa.leaflet-container", { timeout: 30000 });
  await pagina.waitForTimeout(8000);
  await pagina.screenshot({ path: `${cartella}/mappa-${tema}.png` });
  registro.push(`[${tema}] mappa dal vivo: ${await pagina.textContent("p.messaggio.rientro")}`);
  // acqua e bagni: i dati sono dentro il sito
  await pagina.goto(indirizzo + "#/acqua");
  await pagina.waitForSelector(".mappa.leaflet-container", { timeout: 30000 });
  await pagina.waitForSelector(".punti .voce", { timeout: 30000 });
  await pagina.waitForTimeout(4000);
  await pagina.screenshot({ path: `${cartella}/acqua-${tema}.png` });
  registro.push(`[${tema}] acqua: ${await pagina.locator(".punti .voce").count()} punti, il primo ${await pagina.textContent(".punti .voce .sotto")}`);
  // la mappa e' centrata dove si e' (Termini): qualche nasone dell'elenco si vede
  const vicini = await pagina.evaluate(() => [...document.querySelectorAll(".leaflet-tile")].map((i) => i.src).filter((u) => /\/17\/7008[5-9]\//.test(u)).length);
  if (vicini === 0) {
    fallita = true;
    registro.push(`[${tema}] acqua: la mappa non e' centrata sulla posizione`);
  }
  // i taxi: il numero da chiamare e i posteggi
  await pagina.click(".scelte button:nth-of-type(3)");
  await pagina.waitForSelector('a[href="tel:060609"]', { timeout: 10000 });
  await pagina.waitForTimeout(1500);
  await pagina.screenshot({ path: `${cartella}/taxi-${tema}.png` });
  registro.push(`[${tema}] taxi: ${await pagina.locator(".punti .voce").count()} posteggi`);
  // dove comprare il biglietto
  await pagina.click(".scelte button:nth-of-type(4)");
  await pagina.waitForSelector(".punti .voce", { timeout: 10000 });
  await pagina.waitForTimeout(1500);
  await pagina.screenshot({ path: `${cartella}/biglietti-${tema}.png` });
  registro.push(`[${tema}] biglietti: ${await pagina.locator(".punti .voce").count()} punti vendita, il primo ${await pagina.textContent(".punti .voce .nome")}`);
  // la mappa della metro: si apre sul centro, si ingrandisce, e una stazione si tocca
  await pagina.goto(indirizzo + "#/rete");
  await pagina.waitForSelector(".rete svg circle", { timeout: 30000 });
  await pagina.waitForTimeout(6000);
  await pagina.screenshot({ path: `${cartella}/rete-${tema}.png` });
  registro.push(`[${tema}] rete: ${await pagina.locator(".rete svg polyline").count()} linee, ${await pagina.locator(".rete svg circle").count()} stazioni, "${await pagina.textContent("p.messaggio")}"`);
  await pagina.click(".zoom-rete button:nth-of-type(2)");
  await pagina.waitForTimeout(300);
  await pagina.screenshot({ path: `${cartella}/rete-vicina-${tema}.png` });
  const punto = await pagina.evaluate(() => {
    const foglio = document.querySelector(".rete").getBoundingClientRect();
    const scritta = [...document.querySelectorAll(".rete text.scritta")].map((t) => t.getBoundingClientRect())
      .find((r) => r.left > foglio.left + 20 && r.right < foglio.right - 20 && r.top > foglio.top + 20 && r.bottom < foglio.bottom - 20);
    return scritta ? { x: scritta.left + scritta.width / 2, y: scritta.top + scritta.height / 2 } : null;
  });
  if (punto) {
    await pagina.mouse.click(punto.x, punto.y);
    await pagina.waitForTimeout(1500);
  }
  const aperta = await pagina.evaluate(() => location.hash.startsWith("#/fermata/") || document.querySelectorAll(".nota .riga-modulo a").length === 2);
  registro.push(`[${tema}] rete: toccata una stazione, ${aperta ? "si apre" : "non si apre"}`);
  if (!aperta) fallita = true;
  // Roma da vedere: i luoghi con la loro fermata
  await pagina.goto(indirizzo + "#/vedere");
  await pagina.waitForFunction(() => document.querySelectorAll(".fermata-comoda").length > 25, null, { timeout: 60000 });
  await pagina.waitForTimeout(1500);
  await pagina.screenshot({ path: `${cartella}/vedere-${tema}.png` });
  registro.push(`[${tema}] da vedere: ${await pagina.locator(".da-vedere .voce").count()} luoghi, ${await pagina.locator(".fermata-comoda").count()} con la fermata, il primo ${await pagina.textContent(".da-vedere .nome")}`);
  // ti conviene l'abbonamento?
  await pagina.goto(indirizzo + "#/conviene");
  await pagina.waitForSelector(".conviene .nota strong", { timeout: 10000 });
  await pagina.screenshot({ path: `${cartella}/conviene-${tema}.png`, fullPage: true });
  const primo = await pagina.textContent(".conviene .nota strong");
  for (let i = 0; i < 8; i++) await pagina.click(".quanti button:first-of-type");
  const dopo = await pagina.textContent(".conviene .nota strong");
  registro.push(`[${tema}] conviene: con 10 viaggi "${primo}", con 2 "${dopo}"`);
  if (primo === dopo) fallita = true;
  // la tua settimana: senza ponte dice che gli avvisi non si leggono, ma si apre
  await pagina.goto(indirizzo + "#/settimana");
  await pagina.waitForSelector("p.piede, p.messaggio", { timeout: 20000 });
  await pagina.waitForTimeout(6000);
  await pagina.screenshot({ path: `${cartella}/settimana-${tema}.png`, fullPage: true });
  registro.push(`[${tema}] settimana: ${(await pagina.textContent("main"))?.slice(0, 160)}`);
  // fin dove arrivo: tre fasce, calcolate nel browser
  await pagina.goto(indirizzo + "#/raggio");
  // con un orario pubblicato prima della 0.35 non ci sono le partenze: la pagina lo dice
  await pagina.waitForFunction(() => document.querySelector(".fascia") || /orario nuovo/.test(document.querySelector("p.messaggio")?.textContent || ""), null, { timeout: 60000 });
  await pagina.waitForTimeout(4000);
  await pagina.screenshot({ path: `${cartella}/raggio-${tema}.png`, fullPage: true });
  const fasce = await pagina.locator(".fascia").allTextContents();
  registro.push(`[${tema}] fin dove arrivo: ${fasce.join("; ")}`);
  if (fasce.length !== 3 && fasce.length !== 0) fallita = true;
  // le ZTL: sei, con lo stato di adesso
  await pagina.goto(indirizzo + "#/ztl");
  await pagina.waitForSelector(".voce.ztl", { timeout: 30000 });
  await pagina.waitForTimeout(4000);
  await pagina.screenshot({ path: `${cartella}/ztl-${tema}.png`, fullPage: true });
  const zone = await pagina.locator(".voce.ztl").count();
  registro.push(`[${tema}] ztl: ${zone} zone, Centro ${await pagina.textContent(".voce.ztl .stato")}`);
  if (zone !== 6) fallita = true;
  await pagina.goto(indirizzo + "#/impostazioni");
  await pagina.waitForSelector("select.seleziona", { timeout: 30000 });
  await pagina.selectOption("select.seleziona", "en");
  await pagina.waitForSelector(".sezione h2", { timeout: 60000 });
  await pagina.goto(indirizzo + "#/impostazioni");
  await pagina.waitForSelector("select.seleziona", { timeout: 30000 });
  const titolo = await pagina.textContent("h1");
  if (titolo !== "Settings") {
    fallita = true;
    registro.push(`[${tema}] lingua: il titolo e' "${titolo}" invece di "Settings"`);
  }
  await pagina.selectOption("select.seleziona", "");
  await pagina.waitForSelector(".sezione h2", { timeout: 60000 });

  // senza rete: la pagina e l'orario restano (service worker)
  await contesto.setOffline(true);
  await pagina.goto(indirizzo);
  try {
    await pagina.waitForSelector(".sezione", { timeout: 60000 });
    registro.push(`[${tema}] senza rete: Home aperta`);
  } catch (e) {
    fallita = true;
    registro.push(`[${tema}] senza rete: la Home non si apre (${e.message})`);
  }
  await pagina.screenshot({ path: `${cartella}/senza-rete-${tema}.png` });
  await contesto.close();
}

try {
  await prova("dark");
  await prova("light");
} catch (e) {
  fallita = true;
  registro.push(`PROVA INTERROTTA: ${e.message}`);
} finally {
  writeFileSync(`${cartella}/registro.txt`, registro.join("\n") + "\n");
  await browser.close();
}
console.log(registro.join("\n"));
if (fallita) process.exitCode = 1;
