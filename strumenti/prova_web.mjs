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
  pagina.on("console", (m) => registro.push(`[${tema}] console.${m.type()}: ${m.text()}`));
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
