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
}

fun main() {
    preparaMotoreWeb("PalinaRoma-web (+https://github.com/fz1101hub/Palina)", window.navigator.language, Memoria.lingua)
    document.documentElement?.setAttribute("lang", Lingue.attuale.codice)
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
    try {
        val versione = leggiVersione()
        val totale = versione.file.values.sumOf { it.db }.toDouble().coerceAtLeast(1.0)
        var letti = 0.0
        val avanza = { n: Int ->
            letti += n
            barra.style.width = "${(letti * 100 / totale).coerceAtMost(100.0)}%"
        }
        val roma = scaricaDb("orario.db", versione, avanza)
        val reti = runCatching { scaricaDb("reti.db", versione, avanza) }.getOrNull()
        App.orario = apriOrarioWeb(roma, reti)
    } catch (e: Throwable) {
        App.radice.sostituisci(
            el("div", "caricamento") {
                dentro("p", testo = tx("Non riesco a scaricare l'orario. Controlla la connessione."))
                dentro("button", "pulsante", tx("Riprova")).alClic { window.location.reload() }
            },
        )
        return
    }
    window.addEventListener("hashchange", {
        // una pagina aperta da dentro Palina: "indietro" ci torna
        if (window.history.state == null) window.history.replaceState(js("({ dentro: true })"), "")
        mostra()
    })
    // tornando sulla pagina i tempi si chiedono subito
    document.addEventListener("visibilitychange", { sveglia.trySend(Unit) })
    mostra()
}

/** Apre la schermata dell'indirizzo (#/, #/fermata/70078). */
fun mostra() {
    App.lavoro?.cancel()
    App.lavoro = null
    val percorso = window.location.hash.removePrefix("#")
    when {
        percorso.startsWith("/fermata/") -> mostraFermata(decodeURIComponent(percorso.removePrefix("/fermata/")))
        else -> mostraHome()
    }
    window.scrollTo(0.0, 0.0)
}

fun vai(indirizzo: String) {
    if (window.location.hash == indirizzo) mostra() else window.location.hash = indirizzo
}

/** Il file dati/versione.json scritto dalla pubblicazione: la versione dell'orario e le dimensioni. */
private class Versione(val codice: String, val file: Map<String, Dimensioni>)
private class Dimensioni(val compresso: Int, val db: Int)

private suspend fun leggiVersione(): Versione {
    val init: dynamic = js("({ cache: 'no-cache' })")
    val risposta = window.fetch("dati/versione.json", init).await()
    val j: dynamic = risposta.json().await()
    val file = HashMap<String, Dimensioni>()
    val elencaChiavi: dynamic = js("Object.keys")
    val chiavi = elencaChiavi(j.file).unsafeCast<Array<String>>()
    chiavi.forEach { k -> file[k] = Dimensioni((j.file[k].compresso as Number).toInt(), (j.file[k].db as Number).toInt()) }
    return Versione(j.versione as String, file)
}

/**
 * Scarica un file dell'orario compresso (dati/orario.db.deflate, lo stesso che
 * scarica l'iPhone) e lo decomprime mentre arriva. Il service worker lo tiene:
 * la seconda volta non serve la rete.
 */
private suspend fun scaricaDb(nome: String, versione: Versione, avanza: (Int) -> Unit): Uint8Array {
    val dimensione = versione.file[nome]?.db ?: error("manca $nome")
    val risposta = window.fetch("dati/$nome.deflate?v=${versione.codice}").await()
    if (!risposta.ok) error("$nome: ${risposta.status}")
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
    return if (posizione == dimensione) tutto else tutto.subarray(0, posizione)
}
