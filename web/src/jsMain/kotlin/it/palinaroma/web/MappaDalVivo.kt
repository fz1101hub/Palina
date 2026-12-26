package it.palinaroma.web

import it.palinaroma.dati.MotoreMezzi
import it.palinaroma.dati.Punto
import it.palinaroma.dati.StatoMezziVicini
import it.palinaroma.dati.TestiMezziVicini
import it.palinaroma.dati.tx
import kotlinx.browser.document
import kotlinx.browser.localStorage
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/*
 * La mappa dal vivo, come sulle app: i bus e i tram col GPS nel pezzo di mappa che si guarda.
 * Le posizioni di Roma Mobilita' un browser le legge solo attraverso il ponte: senza, in Home
 * non c'e' il collegamento. Si spegne dalle impostazioni.
 */
object MappaAccesa {
    var si: Boolean = runCatching { localStorage.getItem("mappa_dal_vivo") != "no" }.getOrDefault(true)
        private set

    fun imposta(accesa: Boolean) {
        si = accesa
        runCatching { if (accesa) localStorage.removeItem("mappa_dal_vivo") else localStorage.setItem("mappa_dal_vivo", "no") }
    }
}

fun mostraMappaDalVivo() {
    document.title = TestiMezziVicini.TITOLO + " · Palina Roma"
    val testata = el("header", "testata") {
        appendChild(bottoneIcona(Icone.INDIETRO, tx("Indietro"), "indietro") { indietro() })
        dentro("h1", testo = TestiMezziVicini.TITOLO)
        dentro("span")
    }
    val filtro = el("div", "scelte")
    val riquadro = riquadroMappa()
    riquadro.classList.add("grande")
    val sotto = el("p", "messaggio rientro", tx("Cerco i mezzi…"))
    val scheda = el("section")
    App.radice.sostituisci(testata, filtro, riquadro, sotto, scheda)

    val motore = MotoreMezzi(App.orario)
    var mappa: Mappa? = null
    var linea = ""
    var scelto = ""
    var stato: StatoMezziVicini? = null
    var disegno: Job? = null

    fun disegna() {
        val s = stato ?: return
        sotto.textContent = s.testo
        filtro.sostituisci(
            *(listOf("") + (listOf(linea).filter { it.isNotEmpty() } + s.linee.take(40)).distinct()).map { l ->
                el("button", "scelta" + if (l == linea) " attiva" else "", l.ifEmpty { TestiMezziVicini.TUTTE }) {
                    setAttribute("type", "button")
                    setAttribute("aria-pressed", (l == linea).toString())
                    alClic {
                        linea = l
                        sveglia.trySend(Unit)
                    }
                }
            }.toTypedArray(),
        )
        mappa?.vetture(
            s.mezzi.map { m ->
                SegnoMappa(m.lat, m.lon, if (m.id == scelto) "#F2A900" else coloreCss(m.colore), if (m.id == scelto) 12 else 9, m.titolo) {
                    scelto = m.id
                    disegna()
                }
            },
        )
        val m = s.mezzi.firstOrNull { it.id == scelto }
        scheda.sostituisci(
            *listOfNotNull(
                m?.let {
                    el("a", "voce") {
                        setAttribute("href", indirizzoLinea(it.lineaId, maxOf(0, it.direzione)))
                        dentro("span", "nome", it.titolo)
                        dentro("span", "sotto", it.sotto)
                    }
                },
            ).toTypedArray(),
        )
    }

    /** I mezzi del pezzo di mappa che si vede adesso. */
    suspend fun guarda() {
        val z = mappa?.zona() ?: return
        stato = motore.visibili(z.latSu, z.lonSinistra, z.latGiu, z.lonDestra, Posizione.lat ?: Double.NaN, Posizione.lon ?: Double.NaN, linea)
        disegna()
    }

    if (Memoria.posizioneConcessa) Posizione.avvia()
    App.lavoro = ambito.launch {
        if (!caricaLeaflet()) {
            riquadro.textContent = tx("La mappa non si carica: controlla la connessione.")
            return@launch
        }
        val m = Mappa(riquadro)
        mappa = m
        var centrata = false
        m.vai(Punto(41.9010, 12.5013), 15)
        m.quandoSiFerma {
            disegno?.cancel()
            disegno = ambito.launch { guarda() }
        }
        var ultima = 0.0
        while (isActive) {
            val lat = Posizione.lat
            val lon = Posizione.lon
            if (!centrata && lat != null && lon != null) {
                centrata = true
                m.vai(Punto(lat, lon), 16)
            }
            val adesso = js("Date.now()") as Double
            if (document.asDynamic().hidden != true && adesso - ultima >= 15_000) {
                ultima = adesso
                motore.aggiorna()
            }
            guarda()
            withTimeoutOrNull(5_000) { sveglia.receive() }
        }
    }
    App.allaChiusura = {
        disegno?.cancel()
        mappa?.chiudi()
    }
}
