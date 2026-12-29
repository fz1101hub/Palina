package it.palinaroma.web

import it.palinaroma.dati.MotoreSettimana
import it.palinaroma.dati.RiepilogoSettimana
import it.palinaroma.dati.SceltaAvvisi
import it.palinaroma.dati.TestiSettimana
import it.palinaroma.dati.VoceSettimana
import it.palinaroma.dati.adessoMs
import it.palinaroma.dati.leTueLinee
import it.palinaroma.dati.tx
import kotlinx.browser.document
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.w3c.dom.HTMLElement

/*
 * "La tua settimana" sul sito: scioperi, chiusure e lavori sulle linee fissate, giorno per giorno. Gli
 * avvisi un browser li legge solo attraverso il ponte: senza, in Home non c'e' il collegamento.
 */

private val SEGNI = mapOf("sciopero" to "✊", "chiusura" to "⛔️", "avviso" to "🚧", "festivo" to "📅", "blocco" to "🚗")

fun mostraSettimana() {
    document.title = TestiSettimana.TITOLO + " · Palina Roma"
    val corpo = el("main")
    App.radice.sostituisci(testata(TestiSettimana.TITOLO), corpo)

    fun voce(v: VoceSettimana): HTMLElement {
        val dove = when {
            v.apri.startsWith("linea:") -> indirizzoLinea(v.apri.removePrefix("linea:"), 0)
            v.apri == "ztl" -> "#/ztl"
            else -> null
        }
        return el(if (dove != null) "a" else "div", "voce") {
            if (dove != null) setAttribute("href", dove)
            setAttribute("aria-label", v.perVoce)
            dentro("span", "nome", (SEGNI[v.tipo].orEmpty() + " " + v.titolo).trim())
            if (v.testo.isNotEmpty()) dentro("span", "sotto", v.testo)
        }
    }

    fun disegna(r: RiepilogoSettimana) {
        val parti = ArrayList<HTMLElement>()
        if (r.periodo.isNotEmpty()) parti += el("p", "nota", r.periodo)
        r.messaggio?.let { parti += el("p", "messaggio rientro", it) }
        r.giorni.forEach { g ->
            parti += sezione(g.titolo)
            parti += el("div") { g.voci.forEach { appendChild(voce(it)) } }
        }
        r.suggerimento?.let { parti += el("p", "messaggio rientro", it) }
        parti += el("p", "piede", TestiSettimana.NOTA)
        corpo.aggiorna(*parti.toTypedArray())
    }

    corpo.aggiorna(el("p", "messaggio rientro", tx("Controllo gli avvisi…")))
    App.lavoro = ambito.launch {
        val tue = leTueLinee(App.orario, Memoria.preferite, Memoria.fissate, emptyList(), PromemoriaSalvati.elenco)
        try {
            disegna(MotoreSettimana().riepilogo(App.orario, SceltaAvvisi(), tue, emptySet(), adessoMs()))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            corpo.aggiorna(el("p", "messaggio rientro", TestiSettimana.SENZA_RETE))
        }
    }
}
