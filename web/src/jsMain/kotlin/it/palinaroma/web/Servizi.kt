package it.palinaroma.web

import it.palinaroma.dati.MotoreZtl
import it.palinaroma.dati.NUMERO_TAXI
import it.palinaroma.dati.OraPagella
import it.palinaroma.dati.Pagella
import it.palinaroma.dati.PagellaLinea
import it.palinaroma.dati.Punto
import it.palinaroma.dati.PuntiUtili
import it.palinaroma.dati.Rete
import it.palinaroma.dati.SchermataZtl
import it.palinaroma.dati.TestiConto
import it.palinaroma.dati.TestiPagella
import it.palinaroma.dati.TestiPunti
import it.palinaroma.dati.TestiZtl
import it.palinaroma.dati.VocePunto
import it.palinaroma.dati.Ztl
import it.palinaroma.dati.tx
import kotlinx.browser.document
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.w3c.dom.HTMLElement

/*
 * "Acqua e bagni", le ZTL e la pagella di una linea sul sito, come sulle app. I nasoni e i bagni
 * stanno dentro il motore: funzionano anche senza rete. Gli orari delle ZTL si leggono dalla pagina
 * di Roma Mobilita' solo col ponte; senza valgono quelli abituali, e la schermata lo dice.
 */

internal fun testata(titolo: String) = el("header", "testata") {
    appendChild(bottoneIcona(Icone.INDIETRO, tx("Indietro"), "indietro") { indietro() })
    dentro("h1", testo = titolo)
    dentro("span")
}

private const val SENZA_NUMERO = -1000.0

/** [inizio]: cosa si vede per primo ("acqua", "bagni", "taxi" o "biglietti"). */
fun mostraAcqua(inizio: String? = null) {
    document.title = TestiPunti.TITOLO + " · Palina Roma"
    val scelte = el("div", "scelte")
    val riquadro = riquadroMappa()
    val elenco = el("section", "punti")
    App.radice.sostituisci(testata(TestiPunti.TITOLO), scelte, riquadro, elenco)
    var cosa = inizio?.takeIf { it == PuntiUtili.BAGNI || it == PuntiUtili.TAXI || it == PuntiUtili.BIGLIETTI } ?: PuntiUtili.ACQUA
    var mappa: Mappa? = null
    var scelto: VocePunto? = null

    fun colore() = when (cosa) { PuntiUtili.BAGNI -> "#6A1B9A"; PuntiUtili.TAXI -> "#2B2323"; PuntiUtili.BIGLIETTI -> "#2E7D32"; else -> "#1976D2" }

    fun riga(v: VocePunto) = el("a", "voce") {
        setAttribute("href", "https://www.openstreetmap.org/directions?engine=fossgis_osrm_foot&to=${v.lat}%2C${v.lon}")
        setAttribute("target", "_blank")
        setAttribute("rel", "noopener")
        setAttribute("aria-label", v.perVoce + ". " + TestiPunti.NAVIGA)
        dentro("span", "nome", v.titolo)
        dentro("span", "sotto", listOf(v.distanza, v.note).filter { it.isNotEmpty() }.joinToString(" · "))
    }

    fun chiamaTaxi() = listOf(
        el("p", "rientro") { dentro("a", "pulsante", TestiPunti.CHIAMA) { setAttribute("href", "tel:$NUMERO_TAXI") } },
        el("p", "messaggio rientro", TestiPunti.CHIAMA_NOTA),
    )

    fun disegna() {
        scelte.sostituisci(
            *listOf(PuntiUtili.ACQUA to TestiPunti.ACQUA, PuntiUtili.BAGNI to TestiPunti.BAGNI, PuntiUtili.TAXI to TestiPunti.TAXI, PuntiUtili.BIGLIETTI to TestiPunti.BIGLIETTI).map { (c, t) ->
                el("button", "scelta" + if (c == cosa) " attiva" else "", t) {
                    setAttribute("type", "button")
                    setAttribute("aria-pressed", (c == cosa).toString())
                    alClic {
                        cosa = c
                        scelto = null
                        disegna()
                    }
                }
            }.toTypedArray(),
        )
        val lat = Posizione.lat
        val lon = Posizione.lon
        mappa?.let { m ->
            val z = m.zona()
            // con mezza citta' sullo schermo i punti sarebbero una macchia
            val vicino = z.latSu - z.latGiu < 0.12
            val s = scelto
            m.vetture(
                if (!vicino) emptyList() else PuntiUtili.visibili(cosa, z.latSu, z.lonSinistra, z.latGiu, z.lonDestra).map { p ->
                    val suo = s != null && s.lat == p.lat && s.lon == p.lon
                    SegnoMappa(p.lat, p.lon, if (suo) "#F2A900" else colore(), if (suo) 11 else 7, it.palinaroma.dati.titoloPunto(p.tipo)) {
                        scelto = PuntiUtili.voce(p, lat ?: p.lat, lon ?: p.lon)
                        disegna()
                    }
                },
            )
        }
        val vicini = if (lat != null && lon != null) PuntiUtili.vicini(cosa, lat, lon, raggio = PuntiUtili.raggio(cosa)) else null
        elenco.sostituisci(
            *(
                when (cosa) {
                    PuntiUtili.TAXI -> chiamaTaxi()
                    PuntiUtili.BIGLIETTI -> listOf(el("p", "messaggio rientro", TestiPunti.BIGLIETTI_NOTA), el("p", "rientro") { dentro("a", testo = TestiConto.TITOLO) { setAttribute("href", "#/conviene") } })
                    else -> emptyList()
                } +
                    listOfNotNull(scelto?.let { riga(it).apply { classList.add("scelto") } }) +
                    when {
                        vicini == null -> listOf(el("p", "messaggio rientro", TestiPunti.SENZA_POSIZIONE))
                        vicini.isEmpty() -> listOf(el("p", "messaggio rientro", TestiPunti.nessuno(cosa)))
                        else -> vicini.filter { it.lat != scelto?.lat || it.lon != scelto?.lon }.map { riga(it) }
                    } + el("p", "messaggio rientro", TestiPunti.fonte(cosa))
                ).toTypedArray(),
        )
    }

    // qui la posizione serve davvero: si chiede
    Posizione.avvia()
    disegna()
    App.lavoro = ambito.launch {
        if (!caricaLeaflet()) {
            riquadro.textContent = tx("La mappa non si carica: controlla la connessione.")
        } else {
            val m = Mappa(riquadro)
            mappa = m
            m.vai(Punto(41.8992, 12.4767), 16)
            m.quandoSiFerma { disegna() }
        }
        var prima = SENZA_NUMERO to SENZA_NUMERO
        while (isActive) {
            val lat = Posizione.lat
            val lon = Posizione.lon
            if (lat != null && lon != null) {
                val qui = Punto(lat, lon)
                if (prima.first == SENZA_NUMERO) mappa?.vai(qui, 17)
                // ci si e' spostati di una ventina di metri
                if (kotlin.math.abs(lat - prima.first) + kotlin.math.abs(lon - prima.second) > 0.0002) {
                    prima = lat to lon
                    disegna()
                }
            }
            delay(2_000)
        }
    }
    App.allaChiusura = { mappa?.chiudi() }
}

fun mostraZtl() {
    document.title = TestiZtl.TITOLO + " · Palina Roma"
    val alto = el("section")
    val riquadro = riquadroMappa()
    val basso = el("section")
    App.radice.sostituisci(testata(TestiZtl.TITOLO), alto, riquadro, basso)
    alto.sostituisci(el("p", "messaggio rientro", "…"))
    var mappa: Mappa? = null
    var disegnate = ""

    fun nota(titolo: String, testo: String?, url: String?, pulsante: String) = el("div", "nota") {
        dentro("strong", testo = titolo)
        if (testo != null) dentro("div", testo = testo)
        if (url != null) dentro("a", testo = pulsante) {
            setAttribute("href", url)
            setAttribute("target", "_blank")
            setAttribute("rel", "noopener")
        }
    }

    fun disegna(s: SchermataZtl) {
        val blocco = s.bloccoTitolo?.let { nota(it, s.bloccoTesto, s.bloccoUrl, TestiZtl.DETTAGLI) }
        alto.sostituisci(
            *listOfNotNull(
                s.qui?.let { el("p", "messaggio rientro oro", it) },
                blocco?.takeIf { s.bloccoVicino },
                s.smog?.let { nota(it, null, s.smogUrl, TestiZtl.PAGINA) },
                s.straordinario?.let { nota(it, null, null, "") },
            ).toTypedArray(),
        )
        basso.sostituisci(
            *(
                s.schede.map { z ->
                    el("div", "voce ztl" + if (z.attiva) " attiva" else "") {
                        setAttribute("role", "group")
                        setAttribute("aria-label", z.perVoce)
                        dentro("span", "nome", z.nome)
                        dentro("span", "stato", z.stato)
                        z.orari.forEach { dentro("span", "sotto", it) }
                        dentro("span", "sotto", z.chi)
                    }
                } + listOfNotNull(
                    el("p", "messaggio rientro", TestiZtl.NOTA),
                    nota("Fascia Verde", s.fasciaVerde, Ztl.PAGINA_FASCIA_VERDE, TestiZtl.PAGINA),
                    blocco?.takeIf { !s.bloccoVicino },
                    el("p", "messaggio rientro", s.fonte),
                )
                ).toTypedArray(),
        )
        // i confini si ridisegnano solo quando una ZTL si accende o si spegne
        val adesso = s.contorni.joinToString("") { if (it.attiva) "1" else "0" }
        val m = mappa
        if (m != null && adesso != disegnate) {
            disegnate = adesso
            m.pulisci()
            s.contorni.forEach { m.area(it.punti, if (it.attiva) "#C62828" else "#2E7D32", it.attiva) }
            m.inquadra(s.contorni.flatMap { it.punti })
        }
    }

    if (Memoria.posizioneConcessa) Posizione.avvia()
    App.lavoro = ambito.launch {
        if (caricaLeaflet()) mappa = Mappa(riquadro) else riquadro.textContent = tx("La mappa non si carica: controlla la connessione.")
        while (isActive) {
            disegna(MotoreZtl().schermata(Posizione.lat ?: Double.NaN, Posizione.lon ?: Double.NaN, it.palinaroma.dati.adessoMs()))
            delay(if (Memoria.posizioneConcessa && Posizione.lat == null) 3_000 else 60_000)
        }
    }
    App.allaChiusura = { mappa?.chiudi() }
}

// --- la pagella

/** Chiusa e' una riga; aperta, i voti e le colonne ora per ora. Null per le linee che non sono di Roma. */
fun schedaPagella(lineaId: String, nome: String): HTMLElement? {
    if (Rete.di(lineaId) != Rete.ROMA) return null
    val contenuto = el("div", "pagella")
    var chiesta = false
    return el("details", "nota scheda-pagella") {
        dentro("summary") {
            dentro("strong", testo = TestiPagella.TITOLO)
            dentro("div", "sotto", TestiPagella.APRI)
        }
        appendChild(contenuto)
        addEventListener("toggle", {
            if (!chiesta) {
                chiesta = true
                contenuto.sostituisci(el("p", "messaggio", "…"))
                ambito.launch { mostraPagella(contenuto, Pagella.linea(lineaId, nome)) }
            }
        })
    }
}

private fun mostraPagella(dove: HTMLElement, p: PagellaLinea?) {
    if (p == null || p.giorni.isEmpty()) {
        dove.sostituisci(el("p", "messaggio", TestiPagella.NESSUNO))
        return
    }
    var quale = p.giorni.indexOfFirst { it.oggi }.coerceAtLeast(0)
    fun disegna() {
        val g = p.giorni[quale]
        val scelta = el("p", testo = g.ore.firstOrNull { it.adesso }?.perVoce.orEmpty())
        fun colonne(titolo: String, valore: (OraPagella) -> Int) = el("div") {
            dentro("div", "sotto", titolo)
            dentro("div", "colonne") {
                g.ore.forEachIndexed { i, o ->
                    val v = valore(o)
                    dentro("button", "colonna" + if (o.adesso) " adesso" else "") {
                        setAttribute("type", "button")
                        setAttribute("aria-label", o.perVoce)
                        dentro("span", "asta" + if (v < 0) " vuota" else if (v >= 75) " bene" else if (v >= 50) "" else " male") { setAttribute("style", "height:" + maxOf(4, v * 60 / 100) + "px") }
                        dentro("span", "ora", if (g.ore.size <= 8 || i % 3 == 0) o.etichetta else "\u00A0")
                        alClic { scelta.textContent = o.perVoce }
                    }
                }
            }
        }
        dove.sostituisci(
            *listOfNotNull(
                el("div", "scelte") {
                    p.giorni.forEachIndexed { i, x ->
                        dentro("button", "scelta" + if (i == quale) " attiva" else "", x.nome) {
                            setAttribute("type", "button")
                            setAttribute("aria-pressed", (i == quale).toString())
                            alClic {
                                quale = i
                                disegna()
                            }
                        }
                    }
                },
                el("p", testo = listOfNotNull(
                    if (g.puntualita > 0) TestiPagella.PUNTUALITA + " " + g.puntualita + "/10" else null,
                    if (g.posti > 0) TestiPagella.POSTI + " " + g.posti + "/10" else null,
                ).joinToString(" · ")).apply { classList.add("voti") },
                g.consiglio?.let { el("p", testo = it) },
                colonne(TestiPagella.PUNTUALITA) { it.puntuali },
                if (g.ore.any { it.posti >= 0 }) colonne(TestiPagella.POSTI) { it.posti } else null,
                scelta,
                if (p.postiInArrivo) el("p", "sotto", TestiPagella.IN_ARRIVO) else null,
                el("p", "sotto", TestiPagella.LEGENDA + " " + p.fonte.replaceFirstChar { it.uppercase() } + "."),
            ).toTypedArray(),
        )
    }
    disegna()
}
