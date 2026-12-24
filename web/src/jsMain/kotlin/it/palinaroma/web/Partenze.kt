package it.palinaroma.web

import it.palinaroma.dati.SchedaPartenze
import it.palinaroma.dati.TestiPartenze
import it.palinaroma.dati.adessoMs
import it.palinaroma.dati.partenzeDalCapolinea
import it.palinaroma.dati.tx
import kotlinx.browser.document
import kotlinx.browser.window
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/*
 * "Partenze dal capolinea": l'orario programmato di tutte le partenze della linea
 * in un giorno, ora per ora, come sulle app (calcolo e testi nel motore).
 */

fun indirizzoPartenze(lineaId: String, direzione: Int): String =
    "#/partenze/" + encodeURIComponent(lineaId) + "/" + direzione

fun mostraPartenze(lineaId: String, direzioneIniziale: Int) {
    var direzione = direzioneIniziale
    var domani = false
    val testata = el("header", "testata") {
        appendChild(bottoneIcona(Icone.INDIETRO, tx("Indietro"), "indietro") { indietro() })
    }
    val capo = el("section", "intestazione")
    val scelte = el("div", "scelte")
    val corpo = el("section", "partenze")
    App.radice.sostituisci(testata, capo, scelte, corpo)

    fun disegna(s: SchedaPartenze?) {
        document.title = (s?.titolo ?: TestiPartenze.DAL_CAPOLINEA) + " · Palina Roma"
        capo.aggiorna(
            el("h1", testo = s?.titolo ?: TestiPartenze.DAL_CAPOLINEA),
            el("div", "sotto", s?.percorso.orEmpty()),
        )
        scelte.aggiorna(
            *listOf(false, true).map { d ->
                el("button", "scelta" + if (d == domani) " attiva" else "", if (d) TestiPartenze.DOMANI else TestiPartenze.OGGI) {
                    setAttribute("type", "button")
                    setAttribute("aria-pressed", (d == domani).toString())
                    alClic {
                        domani = d
                        carica()
                    }
                }
            }.toTypedArray(),
            *listOfNotNull(
                s?.altraDirezione?.let { altra ->
                    el("button", "scelta", "⇄ " + TestiPartenze.CAMBIA_DIREZIONE) {
                        setAttribute("type", "button")
                        alClic {
                            direzione = altra
                            window.history.replaceState(window.history.state, "", indirizzoPartenze(lineaId, altra))
                            carica()
                        }
                    }
                },
            ).toTypedArray(),
        )
        if (s == null) {
            corpo.aggiorna(el("p", "messaggio rientro", TestiPartenze.CARICO))
            return
        }
        corpo.aggiorna(
            el("div", "giorno") {
                dentro("strong", testo = s.giorno)
                s.riepilogo?.let { dentro("div", "sotto", it) }
            },
            *listOfNotNull(
                s.messaggio?.let { m ->
                    el("p", "messaggio oro rientro", m) {
                        if (s.riprova) {
                            dentro("button", "scelta", tx("Riprova")) {
                                setAttribute("type", "button")
                                alClic { carica() }
                            }
                        }
                    }
                },
            ).toTypedArray(),
            el("div", "tabella-partenze") {
                setAttribute("role", "list")
                s.ore.forEach { ora ->
                    dentro("div", "ora-partenze") {
                        setAttribute("role", "listitem")
                        setAttribute("aria-label", ora.perVoce)
                        dentro("span", "ora", ora.ora)
                        dentro("span", "minuti") {
                            ora.minuti.forEach { m ->
                                dentro("span", "minuto" + (if (m.passata) " passata" else "") + (if (m.prossima) " prossima" else ""), m.minuti)
                            }
                        }
                    }
                }
            },
            el("p", "messaggio rientro", s.nota),
        )
    }

    fun avvia() {
        disegna(null)
        App.lavoro?.cancel()
        App.lavoro = ambito.launch {
            val letta = try {
                partenzeDalCapolinea(App.orario, lineaId, direzione, domani)
            } catch (e: CancellationException) {
                // si e' gia' su un'altra schermata: non se ne cambia il titolo
                throw e
            } catch (_: Throwable) {
                null
            }
            disegna(letta)
            // la tabella resta aperta: le partenze passate e la prossima seguono l'ora
            while (isActive && letta != null) {
                delay(30_000)
                disegna(letta.aggiornata(adessoMs()))
            }
        }
    }
    carica = ::avvia
    avvia()
}

/** Ricarica la schermata delle partenze (oggi/domani, direzione, riprova). */
private var carica: () -> Unit = {}
