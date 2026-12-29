package it.palinaroma.dati

import kotlinx.coroutines.CancellationException
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.minus
import kotlinx.datetime.number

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

/** L'ora e' quella in cui la metro di solito e' chiusa. */
fun metroChiusaDiNotte(adessoMs: Long): Boolean {
    val minuti = minutiDelGiornoARoma(adessoMs).let { if (it < APERTURA_METRO) it + 1440 else it }
    return minuti >= chiusuraMetro(adessoMs)
}

/** Quanto prima della chiusura dirlo. */
private const val PRIMA_DI_CHIUDERE_MIN = 45

/** Da quando passano i bus notturni (minuti dalla mezzanotte). */
private const val INIZIO_NOTTURNI = 23 * 60 + 30

/** Le metro che contano per l'avviso: la B1 e' un ramo della B. */
private val LINEE_NOTTE = setOf("MEA", "MEB", "MEC")

/**
 * L'avviso della notte per la Home: "La metro chiude alle 23:30" negli ultimi 45
 * minuti, "Metro chiusa fino alle 5:30..." dopo; null di giorno. Con lo [stato] della
 * metro valgono le ore programmate di oggi: a Natale riapre piu' tardi e si ferma dopo
 * pranzo, a Capodanno non chiude.
 */
fun avvisoNotte(adessoMs: Long, stato: StatoFerro? = null): String? {
    val metro = stato?.takeIf { adessoMs - it.calcolato in -60_000L..15 * 60_000L }?.linee.orEmpty().filter { it.lineaId in LINEE_NOTTE && it.riapre != null }
    if (metro.isNotEmpty()) {
        val aperte = metro.filter { it.riapre == 0L }
        if (aperte.isEmpty()) {
            val riapre = oraARoma(metro.minOf { it.riapre!! })
            val minuti = minutiDelGiornoARoma(adessoMs)
            return if (minuti < APERTURA_METRO || minuti >= INIZIO_NOTTURNI) testoMetroChiusa(riapre) else tx("Metro chiusa fino alle {0}.", riapre)
        }
        val chiude = aperte.map { it.chiude }.filter { it > 0 }.minOrNull() ?: return null
        return if (chiude - adessoMs in -60 * 60_000L..PRIMA_DI_CHIUDERE_MIN * 60_000L) testoMetroChiude(oraARoma(chiude)) else null
    }
    // la vigilia, Natale e Capodanno non seguono le ore di sempre: senza l'orario meglio non dire niente
    if (giornoSpeciale(adessoMs)) return null
    val minuti = minutiDelGiornoARoma(adessoMs).let { if (it < APERTURA_METRO) it + 1440 else it }
    val chiusura = chiusuraMetro(adessoMs)
    return when {
        minuti >= chiusura -> testoMetroChiusa("5:30")
        minuti >= chiusura - PRIMA_DI_CHIUDERE_MIN -> testoMetroChiude((chiusura % 1440).let { "${it / 60}:${(it % 60).toString().padStart(2, '0')}" })
        else -> null
    }
}

/** Il giorno di servizio (la notte e' ancora la sera prima) e' uno di quelli con un orario tutto suo. */
private fun giornoSpeciale(adessoMs: Long): Boolean =
    (if (minutiDelGiornoARoma(adessoMs) < APERTURA_METRO) giornoARoma(adessoMs).minus(DatePeriod(days = 1)) else giornoARoma(adessoMs)).let { (it.month.number to it.day) in GIORNI_SPECIALI }

/** Come [avvisoNotte], con le ore programmate lette dall'[orario]: per chi non tiene lo stato della metro (gli orologi). */
suspend fun avvisoNotteDaOrario(orario: Orario, adessoMs: Long): String? {
    // di giorno la metro va: non c'e' da leggere tutto l'orario
    if (minutiDelGiornoARoma(adessoMs) in APERTURA_METRO until 20 * 60 && !giornoSpeciale(adessoMs)) return null
    val stato = try {
        orario.caricaReteOraria(giornoDiServizio(adessoMs))?.let { statoFerro(null, it, adessoMs) }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
    return avvisoNotte(adessoMs, stato)
}

private fun testoMetroChiusa(riapre: String): String = tx("Metro chiusa fino alle {0}: di notte passano i bus notturni (le linee n).", riapre)

private fun testoMetroChiude(ora: String): String = tx("La metro chiude: ultime partenze dai capolinea alle {0}.", ora)
