package it.palinaroma.web

import it.palinaroma.dati.FermataConTempi
import it.palinaroma.dati.PillolaPassaggio
import it.palinaroma.dati.RigaArrivo
import it.palinaroma.dati.SchedaPreferitaVista
import it.palinaroma.dati.VoceFermata
import it.palinaroma.dati.tx
import org.w3c.dom.HTMLElement

/*
 * I pezzi comuni alle schermate, come nel disegno delle app: il tabellone con
 * le righe a cifre dorate, i bollini delle linee, le pillole dei passaggi.
 */

object Icone {
    const val INDIETRO = "M20 11H7.83l5.59-5.59L12 4l-8 8 8 8 1.41-1.41L7.83 13H20v-2z"
    const val CUORE_PIENO = "M12 21.35l-1.45-1.32C5.4 15.36 2 12.28 2 8.5 2 5.42 4.42 3 7.5 3c1.74 0 3.41.81 4.5 2.09C13.09 3.81 14.76 3 16.5 3 19.58 3 22 5.42 22 8.5c0 3.78-3.4 6.86-8.55 11.54L12 21.35z"
    const val CUORE = "M16.5 3c-1.74 0-3.41.81-4.5 2.09C10.91 3.81 9.24 3 7.5 3 4.42 3 2 5.42 2 8.5c0 3.78 3.4 6.86 8.55 11.54L12 21.35l1.45-1.32C18.6 15.36 22 12.28 22 8.5 22 5.42 19.58 3 16.5 3zm-4.4 15.55l-.1.1-.1-.1C7.14 14.24 4 11.39 4 8.5 4 6.5 5.5 5 7.5 5c1.54 0 3.04.99 3.57 2.36h1.87C13.46 5.99 14.96 5 16.5 5c2 0 3.5 1.5 3.5 3.5 0 2.89-3.14 5.74-7.9 10.05z"
    const val MATITA = "M3 17.25V21h3.75L17.81 9.94l-3.75-3.75L3 17.25zM20.71 7.04a1 1 0 000-1.41l-2.34-2.34a1 1 0 00-1.41 0l-1.83 1.83 3.75 3.75 1.83-1.83z"
    const val PUNTINA = "M16 9V4h1c.55 0 1-.45 1-1s-.45-1-1-1H7c-.55 0-1 .45-1 1s.45 1 1 1h1v5c0 1.66-1.34 3-3 3v2h5.97v7l1 1 1-1v-7H19v-2c-1.66 0-3-1.34-3-3z"
    const val LENTE = "M15.5 14h-.79l-.28-.27A6.47 6.47 0 0016 9.5 6.5 6.5 0 109.5 16c1.61 0 3.09-.59 4.23-1.57l.27.28v.79l5 4.99L20.49 19l-4.99-5zm-6 0C7.01 14 5 11.99 5 9.5S7.01 5 9.5 5 14 7.01 14 9.5 11.99 14 9.5 14z"
    const val POSIZIONE = "M12 8c-2.21 0-4 1.79-4 4s1.79 4 4 4 4-1.79 4-4-1.79-4-4-4zm8.94 3A8.994 8.994 0 0013 3.06V1h-2v2.06A8.994 8.994 0 003.06 11H1v2h2.06A8.994 8.994 0 0011 20.94V23h2v-2.06A8.994 8.994 0 0020.94 13H23v-2h-2.06zM12 19c-3.87 0-7-3.13-7-7s3.13-7 7-7 7 3.13 7 7-3.13 7-7 7z"
}

/** Un'icona disegnata (i tracciati sono qui sopra, scritti da noi). */
fun HTMLElement.icona(tracciato: String, misura: Int = 22) {
    innerHTML = """<svg viewBox="0 0 24 24" width="$misura" height="$misura" fill="currentColor" aria-hidden="true"><path d="$tracciato"/></svg>"""
}

fun bottoneIcona(tracciato: String, descrizione: String, classe: String = "icona", azione: () -> Unit): HTMLElement =
    el("button", classe) {
        setAttribute("type", "button")
        icona(tracciato)
        etichetta(descrizione)
        alClic(azione)
    }

/** Il titolo di una sezione ("PREFERITI") con "aggiornato 20 s fa" e il puntino che pulsa. */
fun sezione(titolo: String, aggiornato: String? = null): HTMLElement = el("div", "sezione") {
    dentro("h2", testo = titolo)
    if (aggiornato != null) {
        dentro("span", "aggiornato") {
            dentro("span", "vivo")
            dentro("span", testo = aggiornato)
        }
    }
}

/** Il bollino della linea ("64" su fondo porpora, o il colore della sua rete). */
fun bollino(nome: String, colore: Long, classe: String = "numero"): HTMLElement = el("span", classe, nome) {
    style.background = coloreCss(colore)
}

/** Una riga del tabellone: linea, capolinea, "ultima corsa", minuti a cifre dorate. */
fun rigaTabellone(riga: RigaArrivo, fissa: ((RigaArrivo) -> Unit)? = null): HTMLElement = el("div", "riga") {
    setAttribute("role", "listitem")
    appendChild(bollino(riga.nome, riga.colore).also { it.setAttribute("aria-hidden", "true") })
    dentro("div", "centro") {
        setAttribute("aria-hidden", "true")
        dentro("div", "capolinea" + if (riga.capolineaNoto) "" else " incerto", riga.capolinea)
        if (riga.poi.isNotEmpty()) dentro("div", "poi", riga.poi)
        // dalla sera: e' l'ultimo (o il penultimo) di oggi
        if (riga.ultima.isNotEmpty()) dentro("div", "ultima", riga.ultima)
    }
    if (fissa != null) {
        val testo = if (riga.fissata) tx("Togli il {0} dalle tue linee", riga.nome) else tx("Fissa il {0} in cima", riga.nome)
        appendChild(bottoneIcona(Icone.PUNTINA, testo, "puntina" + if (riga.fissata) " fissa" else "") { fissa(riga) })
    } else if (riga.fissata) {
        dentro("span", "puntina fissa") { icona(Icone.PUNTINA, 16) }
    }
    val oro = riga.tempoReale || riga.evidenzia
    dentro("div", "destra") {
        setAttribute("aria-hidden", "true")
        if (riga.minuti) {
            dentro("div", "attesa" + if (riga.tempoReale) "" else " orario", riga.attesa + "′")
        } else {
            dentro("div", "attesa parole" + if (oro) "" else " orario", riga.attesa)
        }
        dentro("div", "fonte" + if (oro) " oro" else "", riga.sotto)
    }
    dentro("span", "nascosto", riga.perVoce)
}

fun pillola(p: PillolaPassaggio): HTMLElement = el("span", "pillola" + if (p.tempoReale) " reale" else "", p.testo)

/** La scheda di una preferita in Home: il tabellone con le linee fissate e le altre in pillole. */
fun schedaPreferita(scheda: SchedaPreferitaVista, nome: String?): HTMLElement = el("a", "tabellone") {
    setAttribute("href", indirizzoFermata(scheda.id))
    dentro("div", "capo") {
        dentro("div") {
            if (nome != null) dentro("div", "etichetta", nome.uppercase())
            dentro("div", "nome", scheda.nome)
        }
        dentro("span", "sotto", scheda.sotto)
    }
    if (scheda.righe.isNotEmpty()) dentro("div") {
        setAttribute("role", "list")
        scheda.righe.forEach { appendChild(rigaTabellone(it)) }
    }
    scheda.messaggio?.let { dentro("div", "messaggio", it) }
    if (scheda.pillole.isNotEmpty()) dentro("div", "pillole") {
        dentro("span", "sotto", tx("Altre:"))
        scheda.pillole.forEach { appendChild(pillola(it)) }
        if (scheda.inPiu > 0) dentro("span", "sotto", "+${scheda.inPiu}")
    }
}

/** Una fermata vicina con i prossimi passaggi ("64 · 3′"). */
fun fermataConTempi(riga: FermataConTempi): HTMLElement = el("a", "vicina") {
    setAttribute("href", indirizzoFermata(riga.voce.id))
    setAttribute("aria-label", riga.perVoce)
    dentro("div", "capo") {
        dentro("span", "nome", riga.voce.nome)
        dentro("span", "sotto", riga.voce.sotto + (riga.voce.distanza?.let { " · $it" } ?: ""))
    }
    if (riga.pillole.isNotEmpty()) {
        dentro("div", "pillole") {
            riga.pillole.forEach { appendChild(pillola(it)) }
            if (riga.altre > 0) dentro("span", "sotto", "+${riga.altre}")
        }
    } else if (riga.voce.linee.isNotEmpty()) {
        appendChild(lineeDellaVoce(riga.voce))
    }
}

/** Una fermata trovata con la ricerca: nome, "Palina 70078", distanza e linee. */
fun voceFermata(voce: VoceFermata): HTMLElement = el("a", "voce") {
    setAttribute("href", indirizzoFermata(voce.id))
    setAttribute("aria-label", voce.perVoce)
    dentro("div", "capo") {
        dentro("span", "nome", voce.nome)
        voce.distanza?.let { dentro("span", "sotto", it) }
    }
    dentro("span", "sotto", voce.sotto)
    if (voce.linee.isNotEmpty()) appendChild(lineeDellaVoce(voce))
}

private fun lineeDellaVoce(voce: VoceFermata): HTMLElement = el("div", "linee") {
    setAttribute("aria-hidden", "true")
    voce.linee.forEach { appendChild(bollino(it, voce.colore, "")) }
}
