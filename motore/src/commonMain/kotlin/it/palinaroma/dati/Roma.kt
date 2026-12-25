package it.palinaroma.dati

import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/** L'ora di Roma (con l'ora legale), per gli orari dei treni che arrivano come "07:42". */
private val FUSO_ROMA = TimeZone.of("Europe/Rome")

/** Il giorno a Roma nell'istante [millisecondi]. */
@OptIn(ExperimentalTime::class)
fun giornoARoma(millisecondi: Long): LocalDate =
    Instant.fromEpochMilliseconds(millisecondi).toLocalDateTime(FUSO_ROMA).date

/** Il giorno dopo quello di Roma nell'istante [millisecondi] (anche nei giorni di 23 o 25 ore). */
fun domaniARoma(millisecondi: Long): LocalDate = giornoARoma(millisecondi).plus(DatePeriod(days = 1))

/** I secondi dal 1970 dell'ora [ore]:[minuti] di Roma nel [giorno] (piu' [giorniDopo]). */
@OptIn(ExperimentalTime::class)
fun secondiARoma(giorno: LocalDate, ore: Int, minuti: Int, giorniDopo: Int = 0): Long {
    val data = if (giorniDopo == 0) giorno else giorno.plus(DatePeriod(days = giorniDopo))
    return LocalDateTime(data, LocalTime(ore, minuti)).toInstant(FUSO_ROMA).epochSeconds
}

/** I millisecondi dell'ora [ore]:[minuti] di Roma del giorno indicato (piu' [giorniDopo]); serve anche alle prove. */
fun istanteARoma(anno: Int, mese: Int, giorno: Int, ore: Int, minuti: Int, giorniDopo: Int = 0): Long =
    secondiARoma(LocalDate(anno, mese, giorno), ore, minuti, giorniDopo) * 1000

/** "2026-12-01T18:30": il giorno e l'ora di Roma, come li scrive il campo data e ora del browser. */
fun dataEOraARoma(millisecondi: Long): String = giornoARoma(millisecondi).toString() + "T" + oraARoma(millisecondi)

/** L'ora (0-23) di Roma nell'istante [millisecondi]. */
@OptIn(ExperimentalTime::class)
fun oraDelGiornoARoma(millisecondi: Long): Int = Instant.fromEpochMilliseconds(millisecondi).toLocalDateTime(FUSO_ROMA).hour

/** I minuti dalla mezzanotte di Roma (0..1439) nell'istante [millisecondi]. */
@OptIn(ExperimentalTime::class)
fun minutiDelGiornoARoma(millisecondi: Long): Int =
    Instant.fromEpochMilliseconds(millisecondi).toLocalDateTime(FUSO_ROMA).let { it.hour * 60 + it.minute }

/** "07:42": l'ora di Roma di un istante in millisecondi. */
@OptIn(ExperimentalTime::class)
fun oraARoma(millisecondi: Long): String {
    val t = Instant.fromEpochMilliseconds(millisecondi).toLocalDateTime(FUSO_ROMA)
    return t.hour.toString().padStart(2, '0') + ":" + t.minute.toString().padStart(2, '0')
}
