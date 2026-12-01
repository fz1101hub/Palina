package it.palinaroma.dati

import kotlinx.datetime.DatePeriod
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.minus

/*
 * La notte a Roma: la metro di solito va dalle 5:30 alle 23:30 (il venerdi' e il
 * sabato fino all'1:30); dopo restano i bus notturni (le linee "n"). In Home un
 * avviso lo dice, mezz'ora prima e quando la metro e' chiusa.
 */

private const val APERTURA_METRO = 5 * 60 + 30

/** L'ultima partenza della metro (minuti dalla mezzanotte del giorno di servizio, anche oltre le 24). */
fun chiusuraMetro(adessoMs: Long): Int {
    val minuti = minutiDelGiornoARoma(adessoMs)
    // prima delle 5:30 e' ancora la notte del giorno prima
    val giorno = if (minuti < APERTURA_METRO) giornoARoma(adessoMs).minus(DatePeriod(days = 1)) else giornoARoma(adessoMs)
    return if (giorno.dayOfWeek == DayOfWeek.FRIDAY || giorno.dayOfWeek == DayOfWeek.SATURDAY) 25 * 60 + 30 else 23 * 60 + 30
}

/**
 * L'avviso della notte per la Home: "La metro chiude alle 23:30" negli ultimi 45
 * minuti, "Metro chiusa fino alle 5:30..." dopo; null di giorno.
 */
fun avvisoNotte(adessoMs: Long): String? {
    val minuti = minutiDelGiornoARoma(adessoMs).let { if (it < APERTURA_METRO) it + 1440 else it }
    val chiusura = chiusuraMetro(adessoMs)
    val ora = (chiusura % 1440).let { "${it / 60}:${(it % 60).toString().padStart(2, '0')}" }
    return when {
        minuti >= chiusura -> tx("Metro chiusa fino alle 5:30: di notte passano i bus notturni (le linee n).")
        minuti >= chiusura - 45 -> tx("La metro chiude: ultime partenze dai capolinea alle {0}.", ora)
        else -> null
    }
}
