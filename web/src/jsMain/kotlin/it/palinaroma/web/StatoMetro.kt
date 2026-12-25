package it.palinaroma.web

import it.palinaroma.dati.StatoFerro
import it.palinaroma.dati.TestiStatoMetro
import it.palinaroma.dati.adessoMs
import it.palinaroma.dati.statoFerroAdesso
import it.palinaroma.dati.tx
import kotlinx.browser.document
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/*
 * "Stato della metro": le quattro metro, la Metromare e la Roma Nord, come sulle app. Le
 * notizie di Roma Mobilita' un browser le legge solo attraverso il ponte: senza, in Home
 * non c'e' il collegamento.
 */
fun mostraStatoMetro() {
    document.title = TestiStatoMetro.TITOLO + " · Palina Roma"
    val testata = el("header", "testata") {
        appendChild(bottoneIcona(Icone.INDIETRO, tx("Indietro"), "indietro") { indietro() })
        dentro("h1", testo = TestiStatoMetro.TITOLO)
        dentro("span")
    }
    val corpo = el("main")
    App.radice.sostituisci(testata, corpo)

    fun disegna(s: StatoFerro?) {
        if (s == null) {
            corpo.aggiorna(el("p", "messaggio rientro", tx("Controllo gli avvisi…")))
            return
        }
        corpo.aggiorna(
            el("p", "nota", s.riassunto),
            el("div") {
                s.linee.forEach { l ->
                    dentro("a", "voce") {
                        setAttribute("href", indirizzoLinea(l.lineaId, 0))
                        setAttribute("aria-label", l.perVoce)
                        dentro("span", "nome", l.segno + " " + l.nome)
                        dentro("span", "sotto", listOf(l.stato, l.dettaglio).filter { it.isNotEmpty() }.joinToString(" · "))
                    }
                }
            },
            el("p", "piede", TestiStatoMetro.aggiornato(s.calcolato) + ". " + TestiStatoMetro.FONTE),
        )
    }
    disegna(null)
    App.lavoro = ambito.launch {
        while (isActive) {
            try {
                disegna(statoFerroAdesso(App.orario, adessoMs()))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // resta quello di prima
            }
            delay(5 * 60_000L)
        }
    }
}
