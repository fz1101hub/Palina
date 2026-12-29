package it.palinaroma.web

import it.palinaroma.dati.DaVedere
import it.palinaroma.dati.EsitoQuandoPartire
import it.palinaroma.dati.FermataComoda
import it.palinaroma.dati.Luogo
import it.palinaroma.dati.LuogoDaVedere
import it.palinaroma.dati.PartenzaPossibile
import it.palinaroma.dati.PrezziAtac
import it.palinaroma.dati.Punto
import it.palinaroma.dati.TestiConto
import it.palinaroma.dati.TestiDaVedere
import it.palinaroma.dati.TestiQuandoPartire
import it.palinaroma.dati.VIAGGI_MASSIMI
import it.palinaroma.dati.adessoMs
import it.palinaroma.dati.contoAbbonamento
import it.palinaroma.dati.tx
import it.palinaroma.dati.viaggiProposti
import kotlinx.browser.document
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.w3c.dom.HTMLElement

/*
 * "Roma da vedere", "Ti conviene l'abbonamento?" e "Prima o dopo?" sul sito: testi e conti sono nel
 * motore, come sulle app.
 */

fun mostraDaVedere() {
    document.title = TestiDaVedere.TITOLO + " · Palina Roma"
    val scelte = el("div", "scelte")
    val elenco = el("section", "da-vedere")
    App.radice.sostituisci(testata(TestiDaVedere.TITOLO), el("p", "messaggio rientro", TestiDaVedere.SPIEGAZIONE), scelte, elenco)
    var tipo: String? = null
    val fermate = HashMap<String, FermataComoda?>()

    fun scheda(l: LuogoDaVedere) = el("div", "voce") {
        dentro("span", "nome", l.nome)
        dentro("span", testo = l.testo)
        dentro("div", "capo") {
            val f = fermate[l.id]
            if (f != null) {
                dentro("a", "fermata-comoda") {
                    setAttribute("href", indirizzoFermata(f.fermataId))
                    dentro("strong", testo = f.testo)
                    dentro("span", "sotto", f.aPiedi)
                }
            } else {
                dentro("span")
            }
            dentro("button", "pulsante secondario", TestiDaVedere.PORTAMI) {
                setAttribute("type", "button")
                setAttribute("aria-label", TestiDaVedere.PORTAMI + ", " + l.nome)
                alClic {
                    StatoWeb.tragitti.togliSosta()
                    StatoWeb.tragitti.scegliDa(Luogo.posizione())
                    StatoWeb.tragitti.scegliA(l.luogo())
                    StatoWeb.tragitti.adesso()
                    vai("#/tragitti")
                }
            }
        }
    }

    fun disegna() {
        scelte.aggiorna(
            *(listOf<String?>(null) + DaVedere.TIPI).map { t ->
                el("button", "scelta" + if (t == tipo) " attiva" else "", if (t == null) TestiDaVedere.TUTTI else TestiDaVedere.tipo(t)) {
                    setAttribute("type", "button")
                    setAttribute("aria-pressed", (t == tipo).toString())
                    alClic {
                        tipo = t
                        disegna()
                    }
                }
            }.toTypedArray(),
        )
        val lat = Posizione.lat
        val lon = Posizione.lon
        val qui = if (lat != null && lon != null) Punto(lat, lon) else null
        elenco.aggiorna(*(DaVedere.elenco(tipo, qui).map { scheda(it) } + el("p", "messaggio rientro", TestiDaVedere.FONTE)).toTypedArray())
    }

    if (Memoria.posizioneConcessa) Posizione.avvia()
    disegna()
    App.lavoro = ambito.launch {
        // una per volta: la pagina non si ferma mentre si cercano le fermate
        DaVedere.luoghi().chunked(4).forEach { gruppo ->
            gruppo.forEach { l -> fermate[l.id] = runCatching { DaVedere.fermataComoda(App.orario, l) }.getOrNull() }
            disegna()
            delay(1)
        }
        // con la posizione, dal piu' vicino
        repeat(10) {
            if (Memoria.posizioneConcessa && Posizione.lat == null) delay(1_000)
        }
        disegna()
    }
}

fun mostraConviene() {
    document.title = TestiConto.TITOLO + " · Palina Roma"
    val corpo = el("section", "conviene")
    App.radice.sostituisci(testata(TestiConto.TITOLO), corpo)
    // il sito non tiene il diario dei viaggi: si parte dal numero di chi va e torna nei giorni feriali
    var viaggi = viaggiProposti(emptyMap(), adessoMs()).first

    fun disegna() {
        val c = contoAbbonamento(viaggi)
        fun passo(segno: String, nome: String, di: Int) = el("button", "scelta", segno) {
            setAttribute("type", "button")
            etichetta(nome)
            if (viaggi + di !in 0..VIAGGI_MASSIMI) setAttribute("disabled", "")
            alClic {
                viaggi = (viaggi + di).coerceIn(0, VIAGGI_MASSIMI)
                disegna()
            }
        }
        corpo.aggiorna(
            el("div", "quanti rientro") {
                dentro("span", testo = TestiConto.QUANTI)
                appendChild(passo("−", tx("Meno"), -1))
                dentro("strong", testo = viaggi.toString()) { setAttribute("aria-live", "polite") }
                appendChild(passo("+", tx("Di più"), 1))
            },
            el("p", "messaggio rientro", TestiConto.QUANTI_NOTA),
            el("div", "nota") {
                dentro("strong", testo = c.risposta)
                dentro("div", testo = c.spiegazione)
            },
            sezione(TestiConto.AL_MESE),
            el("div") {
                c.righe.forEach { r ->
                    dentro("div", "voce" + if (r.migliore) " migliore" else "") {
                        setAttribute("role", "group")
                        setAttribute("aria-label", r.perVoce)
                        dentro("div", "capo") {
                            dentro("span", "nome", r.titolo)
                            dentro("strong", testo = r.prezzo)
                        }
                        dentro("div", "asta-conto") { dentro("div") { setAttribute("style", "width:" + (r.parte * 100).toInt().coerceIn(1, 100) + "%") } }
                        dentro("span", "sotto", r.nota)
                    }
                }
            },
            el("p", "messaggio rientro", TestiConto.GIOVANI),
            el("p", "rientro") {
                dentro("a", testo = TestiConto.SITO) {
                    setAttribute("href", PrezziAtac.SITO)
                    setAttribute("target", "_blank")
                    setAttribute("rel", "noopener")
                }
            },
            el("p", "messaggio rientro", TestiConto.FONTE),
        )
    }
    disegna()
}

/** Tra i risultati di un tragitto: quanto dura lo stesso viaggio partendo prima o dopo. */
object QuandoWeb {
    private var aperto = false
    private var chiave = ""
    private var esito: EsitoQuandoPartire? = null

    fun pannello(cambiato: () -> Unit): HTMLElement {
        if (!aperto) {
            return el("p", "rientro") {
                dentro("button", "scelta", TestiQuandoPartire.APRI) {
                    setAttribute("type", "button")
                    alClic {
                        aperto = true
                        cambiato()
                    }
                }
            }
        }
        val nuova = StatoWeb.tragitti.chiaveQuando()
        if (nuova != chiave) {
            chiave = nuova
            esito = null
            ambito.launch {
                // prima si vede "Provo a partire prima e dopo...": il calcolo occupa la pagina per un attimo
                delay(50)
                val e = runCatching { StatoWeb.tragitti.quandoPartire() }.getOrNull() ?: EsitoQuandoPartire("", emptyList(), TestiQuandoPartire.NIENTE)
                if (chiave == nuova) {
                    esito = e
                    cambiato()
                }
            }
        }
        val e = esito
        return el("div", "nota quando-partire") {
            dentro("div", "capo") {
                dentro("strong", testo = TestiQuandoPartire.TITOLO)
                dentro("button", "scelta", tx("Chiudi")) {
                    setAttribute("type", "button")
                    alClic {
                        aperto = false
                        cambiato()
                    }
                }
            }
            if (e == null) {
                dentro("p", testo = TestiQuandoPartire.CALCOLO)
            } else {
                dentro("p", testo = e.errore ?: e.risposta)
                e.partenze.forEach { p -> appendChild(riga(p, cambiato)) }
                if (e.errore == null) dentro("p", "sotto", TestiQuandoPartire.FONTE)
            }
        }
    }

    private fun riga(p: PartenzaPossibile, cambiato: () -> Unit) = el("button", "partenza-possibile" + (if (p.migliore) " migliore" else "") + if (p.scelta) " scelta-ora" else "") {
        setAttribute("type", "button")
        setAttribute("aria-label", p.perVoce)
        dentro("span", "ora-partenza", p.ora)
        dentro("span", "asta-conto") { dentro("span") { setAttribute("style", "width:" + (p.quanto * 100).toInt().coerceIn(1, 100) + "%") } }
        dentro("span", "durata", p.durata)
        dentro("span", "sotto", p.nota)
        alClic {
            StatoWeb.tragitti.parti(p.parte)
            cambiato()
        }
    }
}
