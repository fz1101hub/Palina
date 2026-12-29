package it.palinaroma.web

import it.palinaroma.dati.DisegnoMappa
import it.palinaroma.dati.MappaRete
import it.palinaroma.dati.PuntoMappa
import it.palinaroma.dati.ScrittaMappa
import it.palinaroma.dati.StazioneMappa
import it.palinaroma.dati.TestiMappaRete
import it.palinaroma.dati.coloreSulFoglio
import it.palinaroma.dati.tx
import kotlinx.browser.document
import kotlinx.browser.window
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.w3c.dom.Element
import org.w3c.dom.HTMLElement
import org.w3c.dom.events.MouseEvent

/*
 * "Mappa della metro" sul sito: lo stesso disegno delle app (motore, MappaRete.kt) in SVG. Si sposta
 * scorrendo e si ingrandisce con i pulsanti; i colori del foglio seguono il tema dal foglio di stile.
 */

private const val SVG = "http://www.w3.org/2000/svg"

private fun Element.svg(tag: String, vararg attributi: Pair<String, Any>, testo: String? = null): Element {
    val e = document.createElementNS(SVG, tag)
    attributi.forEach { (k, v) -> e.setAttribute(k, v.toString()) }
    if (testo != null) e.textContent = testo
    appendChild(e)
    return e
}

private fun punti(p: List<PuntoMappa>) = p.joinToString(" ") { "${it.x},${it.y}" }

private fun Element.scritta(t: ScrittaMappa) = t.righe.forEachIndexed { i, riga ->
    svg(
        "text", "x" to t.x, "y" to t.y + i * (t.corpo + 0.5), "font-size" to t.corpo, "font-weight" to t.peso,
        "text-anchor" to when (t.lato) { "d" -> "start"; "s" -> "end"; else -> "middle" },
        "class" to if (t.tenue) "scritta tenue" else "scritta", testo = riga,
    )
}

/** Il disegno intero. */
private fun disegnaRete(d: DisegnoMappa, scuro: Boolean): Element {
    fun colore(argb: Long) = coloreCss(coloreSulFoglio(argb, scuro))
    val foglio = document.createElementNS(SVG, "svg")
    foglio.setAttribute("viewBox", "0 0 ${d.larghezza} ${d.altezza}")
    // sotto c'e' l'elenco delle stazioni: il lettore dello schermo usa quello
    foglio.setAttribute("aria-hidden", "true")
    foglio.svg("polyline", "points" to punti(d.tevere), "class" to "acqua", "stroke-width" to 16)
    d.tracce.forEach { t ->
        val linea = foglio.svg("polyline", "points" to punti(t.punti), "stroke" to colore(t.colore), "stroke-width" to t.spessore, "class" to "traccia")
        if (t.ferma) {
            linea.setAttribute("stroke-dasharray", "6 5")
            linea.setAttribute("stroke-linecap", "butt")
        }
    }
    d.stazioni.filter { !it.tram && it.colore != 0L }.forEach { s ->
        foglio.svg("circle", "cx" to s.x, "cy" to s.y, "r" to s.raggio, "class" to "foglio", "stroke" to colore(s.colore), "stroke-width" to 1.7)
    }
    d.scambi.forEach { s ->
        // una riga lunga zero non si disegna
        val y2 = s.y2 + 0.01
        foglio.svg("line", "x1" to s.x1, "y1" to s.y1, "x2" to s.x2, "y2" to y2, "class" to "scambio", "stroke-width" to 17)
        foglio.svg("line", "x1" to s.x1, "y1" to s.y1, "x2" to s.x2, "y2" to y2, "class" to "scambio dentro", "stroke-width" to 12)
    }
    d.stazioni.filter { it.tram }.forEach { s ->
        foglio.svg("rect", "x" to s.x - s.raggio, "y" to s.y - s.raggio, "width" to s.raggio * 2, "height" to s.raggio * 2, "class" to "foglio", "stroke" to colore(s.colore), "stroke-width" to 1.6)
    }
    d.stazioni.filter { it.chiusa }.forEach { s ->
        foglio.svg("path", "d" to "M${s.x - 7} ${s.y - 7}L${s.x + 7} ${s.y + 7}M${s.x - 7} ${s.y + 7}L${s.x + 7} ${s.y - 7}", "class" to "croce")
    }
    d.stazioni.forEach { s -> s.scritta?.let { foglio.scritta(it) } }
    d.scritte.forEach { foglio.scritta(it) }
    d.targhe.forEach { t ->
        val riquadro = foglio.svg("rect", "x" to t.x - t.larghezza / 2, "y" to t.y - 10, "width" to t.larghezza, "height" to 20, "rx" to 5)
        if (t.ferma) riquadro.setAttribute("class", "targa ferma") else riquadro.setAttribute("fill", colore(t.colore))
        val nome = foglio.svg("text", "x" to t.x, "y" to t.y + 4.5, "text-anchor" to "middle", "font-size" to 12.5, "font-weight" to 700, "class" to if (t.ferma) "nome-targa ferma" else "nome-targa", testo = t.testo)
        if (!t.ferma) nome.setAttribute("fill", coloreCss(t.coloreTesto))
    }
    return foglio
}

fun mostraRete() {
    document.title = TestiMappaRete.TITOLO + " · Palina Roma"
    val riassunto = el("p", "messaggio rientro")
    val foglio = el("div", "rete")
    val pulsanti = el("div", "scelte zoom-rete")
    val scelta = el("div")
    val sotto = el("section")
    App.radice.sostituisci(testata(TestiMappaRete.TITOLO), riassunto, foglio, pulsanti, scelta, sotto)
    var disegno = MappaRete.vuota()
    // si apre sul centro, con le scritte gia' leggibili
    var zoom = 2.6
    var disegnata = ""

    fun apri(s: StazioneMappa) {
        val scelte = MappaRete.scelte(s)
        if (scelte.size == 1) {
            vai(indirizzoFermata(scelte[0].first))
            return
        }
        scelta.sostituisci(
            el("div", "nota") {
                dentro("strong", testo = s.nome)
                dentro("div", "riga-modulo") { scelte.forEach { (id, nome) -> dentro("a", "pulsante", nome) { setAttribute("href", indirizzoFermata(id)) } } }
            },
        )
        scelta.asDynamic().scrollIntoView(js("({ block: 'nearest' })"))
    }

    /** Le misure del foglio per lo zoom, tenendo fermo il punto al centro del riquadro. */
    fun ingrandisci(nuovo: Double, x: Double, y: Double) {
        zoom = nuovo.coerceIn(1.0, 6.0)
        val f = foglio.firstElementChild ?: return
        f.setAttribute("style", "width:${(zoom * 100).toInt()}%")
        val largo = foglio.scrollWidth.toDouble()
        val alto = foglio.scrollHeight.toDouble()
        foglio.scrollLeft = x * largo - foglio.clientWidth / 2.0
        foglio.scrollTop = y * alto - foglio.clientHeight / 2.0
    }

    fun centroX() = if (foglio.scrollWidth == 0) 0.5 else (foglio.scrollLeft + foglio.clientWidth / 2.0) / foglio.scrollWidth
    fun centroY() = if (foglio.scrollHeight == 0) 0.5 else (foglio.scrollTop + foglio.clientHeight / 2.0) / foglio.scrollHeight

    listOf("−" to tx("Rimpicciolisci"), "+" to tx("Ingrandisci")).forEach { (segno, nome) ->
        pulsanti.dentro("button", "scelta", segno) {
            setAttribute("type", "button")
            etichetta(nome)
            alClic { ingrandisci(if (segno == "+") zoom * 1.4 else zoom / 1.4, centroX(), centroY()) }
        }
    }
    pulsanti.dentro("a", "scelta", TestiMappaRete.UFFICIALE) {
        setAttribute("href", TestiMappaRete.PAGINA_ATAC)
        setAttribute("target", "_blank")
        setAttribute("rel", "noopener")
    }

    foglio.addEventListener("click", { e ->
        val f = foglio.firstElementChild ?: return@addEventListener
        val r = f.getBoundingClientRect()
        val scala = disegno.larghezza / r.width
        val x = ((e as MouseEvent).clientX - r.left) * scala
        val y = (e.clientY - r.top) * scala
        // un polpastrello: 24 punti intorno
        MappaRete.tocca(disegno, x, y, 24 * scala)?.let { apri(it) }
    })

    fun riga(nome: String, testo: String) = el("div", "voce") {
        dentro("span", "nome", nome)
        dentro("span", "sotto", testo)
    }

    fun mostraDisegno(d: DisegnoMappa) {
        disegno = d
        // "Nessuna interruzione", o che gli avvisi non si leggono (sul sito serve il ponte)
        riassunto.textContent = listOfNotNull(d.stato?.riassunto?.removeSuffix("."), TestiMappaRete.TOCCA).joinToString(". ")
        val prima = disegnata.isEmpty()
        val scuro = window.matchMedia("(prefers-color-scheme: dark)").matches
        val nuovo = d.toString() + scuro
        if (nuovo == disegnata) return
        val x = if (prima) 600.0 / d.larghezza else centroX()
        val y = if (prima) 590.0 / d.altezza else centroY()
        disegnata = nuovo
        while (foglio.firstChild != null) foglio.removeChild(foglio.firstChild!!)
        foglio.appendChild(disegnaRete(d, scuro))
        ingrandisci(zoom, x, y)
        val guai = d.stato?.linee.orEmpty().filter { it.codice in setOf("ferma", "stazione", "avviso") }
        sotto.aggiorna(
            *(
                guai.map { riga(it.nome, listOf(it.stato, it.dettaglio).filter { t -> t.isNotEmpty() }.joinToString(". ")) } +
                    (if (d.senzaCorse.isEmpty()) emptyList() else listOf(sezione(TestiMappaRete.SENZA_CORSE)) + d.senzaCorse.map { riga(it.nome, it.testo) }) +
                    el("p", "messaggio rientro", TestiMappaRete.NOTA) +
                    sezione(TestiMappaRete.STAZIONI) +
                    MappaRete.inElenco(d).flatMap { s -> MappaRete.scelte(s).map { s to it } }.map { (s, c) ->
                        el("a", "voce") {
                            setAttribute("href", indirizzoFermata(c.first))
                            dentro("span", "nome", if (s.chiusa) s.nome + " · " + tx("chiusa") else s.nome)
                            if (MappaRete.scelte(s).size > 1) dentro("span", "sotto", c.second)
                        }
                    }
                ).toTypedArray<HTMLElement>(),
        )
    }

    mostraDisegno(disegno)
    App.lavoro = ambito.launch {
        while (isActive) {
            try {
                mostraDisegno(MappaRete.carica(App.orario))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // resta il disegno di prima
            }
            delay(5 * 60_000L)
        }
    }
}
