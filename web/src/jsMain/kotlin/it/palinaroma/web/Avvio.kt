package it.palinaroma.web

import it.palinaroma.dati.Lingue
import it.palinaroma.dati.MotoreHome
import it.palinaroma.dati.Orario
import it.palinaroma.dati.apriOrarioWeb
import it.palinaroma.dati.preparaMotoreWeb
import it.palinaroma.dati.tx
import kotlinx.browser.document
import kotlinx.browser.window
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.await
import kotlinx.coroutines.launch
import org.khronos.webgl.Uint8Array
import org.w3c.dom.HTMLElement
import org.w3c.fetch.Response
import kotlin.js.Promise

/*
 * Palina sul web: la pagina scarica l'orario (lo stesso delle app, compresso),
 * lo apre con sql.js e mostra Home, ricerca e fermate. I dati arrivano dal
 * motore: qui c'e' solo il disegno.
 */

val ambito = MainScope()

object App {
    lateinit var orario: Orario
    val home: MotoreHome by lazy { MotoreHome(orario) }
    val radice: HTMLElement get() = document.getElementById("app") as HTMLElement

    /** Il lavoro della schermata aperta (i tempi che si aggiornano): si ferma cambiando schermata. */
    var lavoro: Job? = null

    /** Da fare lasciando la schermata (chiudere la mappa). */
    var allaChiusura: (() -> Unit)? = null
}

fun main() {
    preparaMotoreWeb("PalinaRoma-web (+https://github.com/fz1101hub/Palina)", window.navigator.language, Memoria.lingua)
    document.documentElement?.setAttribute("lang", Lingue.attuale.codice)
    StatoWeb.leggiOpzioni()
    registraServiceWorker()
    ambito.launch { avvia() }
}

private fun registraServiceWorker() {
    val navigatore: dynamic = window.navigator
    if (navigatore.serviceWorker != undefined) {
        runCatching { navigatore.serviceWorker.register("sw.js") }
    }
}

private suspend fun avvia() {
    val barra = el("div")
    App.radice.sostituisci(
        el("div", "caricamento") {
            dentro("p", testo = tx("Preparo l'orario di Roma…"))
            appendChild(el("div", "barra") { appendChild(barra) })
            dentro("p", "piede", tx("La prima volta scarica circa 9 MB, poi l'orario resta nel browser."))
        },
    )
    // un browser senza la decompressione (Safari prima di iOS 16.4): l'orario non si puo' aprire
    if (js("typeof DecompressionStream") == "undefined") {
        App.radice.sostituisci(el("div", "caricamento") { dentro("p", testo = tx("Questo browser è troppo vecchio per Palina: aggiornalo, o usa l'app.")) })
        return
    }
    // il ponte (se c'e'): tempo reale di Roma Mobilita', promemoria
    Ponte.leggi()
    // prima la versione nuova (se c'e' rete); se non si scarica tutta, quella completa che c'e' gia'
    val rete = runCatching { leggiVersione(dallaRete = true) }.getOrNull()
    val locale = runCatching { leggiVersione(dallaRete = false) }.getOrNull()
    var aperto = false
    for (versione in listOfNotNull(rete, locale?.takeIf { it.codice != rete?.codice })) {
        try {
            val totale = versione.file.values.sumOf { it.db }.toDouble().coerceAtLeast(1.0)
            var letti = 0.0
            barra.style.width = "0%"
            val avanza = { n: Int ->
                letti += n
                barra.style.width = "${(letti * 100 / totale).coerceAtMost(100.0)}%"
            }
            val roma = scaricaDb("orario.db", versione, avanza)
            val reti = runCatching { scaricaDb("reti.db", versione, avanza) }.getOrNull()
            App.orario = apriOrarioWeb(roma.dati, reti?.dati)
            // solo adesso (tutto scaricato, aperto e messo da parte) questa e' la versione da
            // usare senza rete; se il browser non tiene la copia (spazio, navigazione privata)
            // Palina funziona lo stesso, solo non senza rete
            if (versione === rete && roma.salvato && reti?.salvato != false) salvaVersioneCompleta(versione)
            aperto = true
            break
        } catch (e: Throwable) {
            continue
        }
    }
    if (!aperto) {
        App.radice.sostituisci(
            el("div", "caricamento") {
                dentro("p", testo = tx("Non riesco a scaricare l'orario. Controlla la connessione."))
                dentro("button", "pulsante", tx("Riprova")).alClic { window.location.reload() }
            },
        )
        return
    }
    // la prima pagina: da qui "indietro" va in Home, non fuori dal sito
    if (window.history.state == null) window.history.replaceState(js("({ dentro: false })"), "")
    window.addEventListener("hashchange", {
        // una pagina aperta da dentro Palina: "indietro" ci torna
        if (window.history.state == null) window.history.replaceState(js("({ dentro: true })"), "")
        mostra()
    })
    // tornando sulla pagina i tempi si chiedono subito
    document.addEventListener("visibilitychange", { sveglia.trySend(Unit) })
    mostra()
    // i promemoria salvati qui e quelli del ponte si riallineano (il browser puo' cambiare indirizzo per le notifiche)
    Notifiche.riallinea()
}

/**
 * Apre la schermata dell'indirizzo: #/, #/fermata/70078, #/linea/64/1[/70078],
 * #/partenze/64/0, #/tragitti, #/luogo/a, #/tragitto/0, #/stato, #/mappa, #/acqua[/taxi],
 * #/raggio, #/ztl, #/rete, #/settimana, #/vedere, #/conviene, #/impostazioni.
 */
fun mostra() {
    App.lavoro?.cancel()
    App.lavoro = null
    App.allaChiusura?.invoke()
    App.allaChiusura = null
    val percorso = window.location.hash.removePrefix("#")
    // un indirizzo rovinato (%E0) non blocca la pagina: si va in Home
    val parti = runCatching { percorso.trim('/').split("/").map { decodeURIComponent(it) } }.getOrNull().orEmpty()
    val schermata = parti.firstOrNull().orEmpty()
    // la posizione serve in Home e per partire da dove sei: altrove il GPS non resta acceso
    if (schermata != "" && schermata != "tragitti" && schermata != "luogo" && schermata != "mappa") Posizione.ferma()
    when {
        schermata == "fermata" && parti.size >= 2 -> mostraFermata(parti[1])
        schermata == "linea" && parti.size >= 3 && parti[2].toIntOrNull() != null ->
            mostraLinea(parti[1], parti[2].toInt(), parti.getOrNull(3))
        schermata == "partenze" && parti.size >= 3 && parti[2].toIntOrNull() != null -> mostraPartenze(parti[1], parti[2].toInt())
        schermata == "tragitti" -> mostraTragitti()
        schermata == "luogo" && parti.size >= 2 -> mostraSceltaLuogo(parti[1], parti.getOrNull(2).orEmpty())
        schermata == "tragitto" && parti.size >= 2 && parti[1].toIntOrNull() != null -> mostraDettaglioTragitto(parti[1].toInt())
        schermata == "impostazioni" -> mostraImpostazioni()
        schermata == "stato" -> mostraStatoMetro()
        schermata == "mappa" -> mostraMappaDalVivo()
        schermata == "acqua" -> mostraAcqua(parti.getOrNull(1))
        schermata == "raggio" -> mostraRaggio()
        schermata == "ztl" -> mostraZtl()
        schermata == "rete" -> mostraRete()
        schermata == "settimana" -> mostraSettimana()
        schermata == "vedere" -> mostraDaVedere()
        schermata == "conviene" -> mostraConviene()
        else -> mostraHome()
    }
    // il lettore dello schermo parte dal titolo della schermata nuova; dove si scrive, dal campo
    val daScrivere = if (schermata == "luogo") document.querySelector("input[type=search]") as? HTMLElement else null
    if (daScrivere != null) daScrivere.focus() else (document.querySelector("h1") as? HTMLElement)?.let { titolo ->
        titolo.setAttribute("tabindex", "-1")
        titolo.focus()
    }
    window.scrollTo(0.0, 0.0)
}

fun vai(indirizzo: String) {
    if (window.location.hash == indirizzo) mostra() else window.location.hash = indirizzo
}

/** Il file dati/versione.json scritto dalla pubblicazione: la versione dell'orario e le dimensioni. */
private class Versione(val codice: String, val file: Map<String, Dimensioni>, val testo: String)
private class Dimensioni(val compresso: Int, val db: Int)

/** Dove il browser tiene l'orario (Cache API): resta anche senza rete e senza service worker. */
private const val CASSETTO = "palina-dati"

private suspend fun cassetto(): dynamic {
    val caches: dynamic = window.asDynamic().caches
    if (caches == null) return null
    return runCatching { caches.open(CASSETTO).unsafeCast<Promise<dynamic>>().await() }.getOrNull()
}

private suspend fun dallaCopia(indirizzo: String): Response? {
    val c: dynamic = cassetto()
    if (c == null) return null
    return runCatching { c.match(indirizzo).unsafeCast<Promise<Response?>>().await() }.getOrNull()
}

/** La versione dell'orario: dalla rete (quella pubblicata) o dalla copia (l'ultima scaricata tutta). */
private suspend fun leggiVersione(dallaRete: Boolean): Versione {
    val indirizzo = "dati/versione.json"
    val risposta = if (dallaRete) {
        val init: dynamic = js("({ cache: 'no-cache' })")
        window.fetch(indirizzo, init).await().takeIf { it.ok } ?: error("versione.json non raggiungibile")
    } else {
        dallaCopia(indirizzo) ?: error("nessuna versione salvata")
    }
    val j: dynamic = risposta.json().await()
    val file = HashMap<String, Dimensioni>()
    val elencaChiavi: dynamic = js("Object.keys")
    val chiavi = elencaChiavi(j.file).unsafeCast<Array<String>>()
    chiavi.forEach { k -> file[k] = Dimensioni((j.file[k].compresso as Number).toInt(), (j.file[k].db as Number).toInt()) }
    return Versione(j.versione as String, file, JSON.stringify(j))
}

/** Salva la versione appena scaricata tutta e toglie i file delle versioni vecchie. */
private suspend fun salvaVersioneCompleta(versione: Versione) {
    val c: dynamic = cassetto()
    if (c == null) return
    runCatching {
        val init: dynamic = js("({ headers: { 'Content-Type': 'application/json' } })")
        val testo = versione.testo
        val risposta: dynamic = js("new Response(testo, init)")
        c.put("dati/versione.json", risposta).unsafeCast<Promise<Any?>>().await()
        val chiavi = c.keys().unsafeCast<Promise<Array<dynamic>>>().await()
        chiavi.filter { r ->
            val u = r.url as String
            u.contains("/dati/") && u.contains(".deflate") && !u.endsWith("?v=" + versione.codice)
        }.forEach { c.delete(it) }
    }
}

/**
 * Un file dell'orario compresso (dati/orario.db.deflate, lo stesso che scarica
 * l'iPhone), decompresso mentre arriva. Si scarica una volta per versione: poi
 * resta nel browser e le versioni vecchie si tolgono.
 */
/** Un file dell'orario aperto, e se e' anche nella copia del browser. */
private class FileOrario(val dati: Uint8Array, val salvato: Boolean)

private suspend fun scaricaDb(nome: String, versione: Versione, avanza: (Int) -> Unit): FileOrario {
    val dimensione = versione.file[nome]?.db ?: error("manca $nome")
    val indirizzo = "dati/$nome.deflate?v=${versione.codice}"
    var salvataggio: Promise<Any?>? = null
    val copia = dallaCopia(indirizzo)
    val risposta = copia ?: run {
        val rete = window.fetch(indirizzo).await()
        if (!rete.ok) error("$nome: ${rete.status}")
        val c: dynamic = cassetto()
        if (c != null) salvataggio = c.put(indirizzo, rete.clone()).unsafeCast<Promise<Any?>>()
        rete
    }
    try {
        val corpo: dynamic = risposta.body
        val flusso: dynamic = corpo.pipeThrough(js("new DecompressionStream('deflate-raw')"))
        val lettore: dynamic = flusso.getReader()
        val tutto = Uint8Array(dimensione)
        var posizione = 0
        while (true) {
            val pezzo: dynamic = lettore.read().unsafeCast<Promise<dynamic>>().await()
            if (pezzo.done == true) break
            val arrivati = pezzo.value.unsafeCast<Uint8Array>()
            if (posizione + arrivati.length > dimensione) error("$nome: piu' grande del previsto")
            tutto.asDynamic().set(arrivati, posizione)
            posizione += arrivati.length
            avanza(arrivati.length)
        }
        if (posizione != dimensione) error("$nome: incompleto")
        // il file deve essere davvero nella copia prima di dire che la versione e' completa
        val salvato = salvataggio?.let { runCatching { it.await() }.isSuccess } ?: (copia != null)
        return FileOrario(tutto, salvato)
    } catch (e: Throwable) {
        // una copia rovinata non si riusa: la prossima volta si riscarica
        val c: dynamic = cassetto()
        if (c != null) runCatching { c.delete(indirizzo).unsafeCast<Promise<Any?>>().await() }
        throw e
    }
}
