package it.palinaroma.web

import it.palinaroma.dati.Punto
import it.palinaroma.dati.Riquadro
import it.palinaroma.dati.tx
import kotlinx.browser.document
import kotlinx.coroutines.CompletableDeferred
import org.w3c.dom.HTMLElement

/*
 * La mappa sul web: Leaflet (copiato nel sito, in leaflet/) con le mappe di
 * OpenStreetMap, come sulle app Android. Si carica solo quando serve: la Home
 * non lo scarica.
 */

private var caricamento: CompletableDeferred<Boolean>? = null

/** Carica Leaflet una volta (false se non si riesce: la schermata resta senza mappa). */
suspend fun caricaLeaflet(): Boolean {
    caricamento?.let { return it.await() }
    val pronto = CompletableDeferred<Boolean>()
    caricamento = pronto
    val stile = document.createElement("link")
    stile.setAttribute("rel", "stylesheet")
    stile.setAttribute("href", "leaflet/leaflet.css")
    document.head?.appendChild(stile)
    val script = document.createElement("script") as HTMLElement
    script.setAttribute("src", "leaflet/leaflet.js")
    script.addEventListener("load", { pronto.complete(true) })
    script.addEventListener("error", {
        caricamento = null
        pronto.complete(false)
    })
    document.head?.appendChild(script)
    return pronto.await()
}

/** Un segno sulla mappa toccabile (fermata o vettura). */
class SegnoMappa(val lat: Double, val lon: Double, val colore: String, val raggio: Int, val titolo: String, val azione: (() -> Unit)?)

/**
 * Una mappa in [contenitore]: le linee (piena o tratteggiata), i segni delle
 * fermate e quelli delle vetture (che si aggiornano senza ridisegnare il resto).
 */
class Mappa(contenitore: HTMLElement) {
    private val l: dynamic = js("window.L")
    private val mappa: dynamic
    private val strati: dynamic
    private val vetture: dynamic
    private var inquadrata = false

    init {
        val opzioni: dynamic = js("({ zoomControl: true, attributionControl: true })")
        mappa = l.map(contenitore, opzioni)
        val opzioniTasselli: dynamic = js("({ maxZoom: 19 })")
        opzioniTasselli.attribution = "© <a href=\"https://www.openstreetmap.org/copyright\">OpenStreetMap</a>"
        l.tileLayer("https://tile.openstreetmap.org/{z}/{x}/{y}.png", opzioniTasselli).addTo(mappa)
        strati = l.layerGroup().addTo(mappa)
        vetture = l.layerGroup().addTo(mappa)
        mappa.setView(arrayOf(41.9, 12.49), 12)
    }

    /** Una linea: piena per il percorso, tratteggiata per l'altra direzione o a piedi. */
    fun linea(punti: List<Punto>, colore: String, tratteggiata: Boolean = false, spessore: Int = 5) {
        if (punti.size < 2) return
        val opzioni: dynamic = js("({})")
        opzioni.color = colore
        opzioni.weight = spessore
        opzioni.opacity = if (tratteggiata) 0.55 else 0.95
        if (tratteggiata) opzioni.dashArray = "6 8"
        l.polyline(punti.map { arrayOf(it.lat, it.lon) }.toTypedArray(), opzioni).addTo(strati)
    }

    /** Una zona col suo contorno; [piena]: piu' marcata. */
    fun area(punti: List<Punto>, colore: String, piena: Boolean) {
        val opzioni: dynamic = js("({ weight: 2 })")
        opzioni.color = colore
        opzioni.fillColor = colore
        opzioni.fillOpacity = if (piena) 0.28 else 0.1
        l.polygon(punti.map { arrayOf(it.lat, it.lon) }.toTypedArray(), opzioni).addTo(strati)
    }

    /** Una zona coi suoi [buchi] ("Fin dove arrivo"). */
    fun zona(fuori: List<Punto>, buchi: List<List<Punto>>, colore: String) {
        val opzioni: dynamic = js("({ weight: 1.5, fillOpacity: 0.38, interactive: false })")
        opzioni.color = colore
        opzioni.fillColor = colore
        val anelli = (listOf(fuori) + buchi).map { a -> a.map { arrayOf(it.lat, it.lon) }.toTypedArray() }.toTypedArray()
        l.polygon(anelli, opzioni).addTo(strati)
    }

    fun segni(elenco: List<SegnoMappa>) = elenco.forEach { aggiungi(it, strati) }

    /** Le vetture (al posto di quelle di prima). */
    fun vetture(elenco: List<SegnoMappa>) {
        vetture.clearLayers()
        elenco.forEach { aggiungi(it, vetture) }
    }

    private fun aggiungi(s: SegnoMappa, gruppo: dynamic) {
        val opzioni: dynamic = js("({ weight: 2, fillOpacity: 1 })")
        opzioni.radius = s.raggio
        opzioni.color = "#1C1A1A"
        opzioni.fillColor = s.colore
        val segno = l.circleMarker(arrayOf(s.lat, s.lon), opzioni)
        // un elemento, non una stringa: Leaflet la leggerebbe come HTML, e i nomi arrivano dalle fonti
        segno.bindTooltip(el("span", testo = s.titolo))
        val azione = s.azione
        if (azione != null) segno.on("click", { azione() })
        segno.addTo(gruppo)
    }

    /** Inquadra i punti (solo la prima volta, poi la mappa resta dove l'hai spostata). */
    fun inquadra(punti: List<Punto>, sempre: Boolean = false) {
        if ((inquadrata && !sempre) || punti.isEmpty()) return
        inquadrata = true
        val limiti = l.latLngBounds(punti.map { arrayOf(it.lat, it.lon) }.toTypedArray())
        val opzioni: dynamic = js("({ padding: [24, 24] })")
        mappa.fitBounds(limiti, opzioni)
    }

    /** Toglie linee e segni (per ridisegnare un'altra direzione); la prossima [inquadra] inquadra di nuovo. */
    fun pulisci() {
        strati.clearLayers()
        vetture.clearLayers()
        inquadrata = false
    }

    fun vai(centro: Punto, zoom: Int) {
        // senza animazione: durante quella di un "vai" appena chiesto Leaflet ignora il successivo
        val opzioni: dynamic = js("({ animate: false })")
        mappa.setView(arrayOf(centro.lat, centro.lon), zoom, opzioni)
    }

    /** Il pezzo di mappa che si vede. */
    fun zona(): Riquadro {
        val b = mappa.getBounds()
        return Riquadro((b.getNorth() as Number).toDouble(), (b.getWest() as Number).toDouble(), (b.getSouth() as Number).toDouble(), (b.getEast() as Number).toDouble())
    }

    /** Dopo che la mappa e' stata spostata o ingrandita. */
    fun quandoSiFerma(azione: () -> Unit) {
        mappa.on("moveend", { azione() })
    }

    /** Dopo che il contenitore ha cambiato misura. */
    fun ridimensiona() {
        mappa.invalidateSize()
    }

    fun chiudi() {
        runCatching { mappa.remove() }
    }
}

/** Il riquadro della mappa con il testo di riserva se Leaflet non si carica. */
fun riquadroMappa(): HTMLElement = el("div", "mappa") {
    setAttribute("role", "region")
    setAttribute("aria-label", tx("Mappa"))
}
