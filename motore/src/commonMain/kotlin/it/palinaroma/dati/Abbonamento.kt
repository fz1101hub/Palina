package it.palinaroma.dati

import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.number
import kotlinx.datetime.plus

/*
 * L'abbonamento Metrebus: quale e fino a quando, scritto da chi lo ha (Palina non legge la
 * tessera). Finche' vale non si parla piu' di BIT; prima della scadenza arriva una notifica.
 */

data class TipoAbbonamento(val codice: String, val nome: String, val spiegazione: String)

fun tipiAbbonamento(): List<TipoAbbonamento> = listOf(
    TipoAbbonamento("mese", tx("Metrebus Roma mensile"), tx("Vale per il mese del calendario.")),
    TipoAbbonamento("anno", tx("Metrebus Roma annuale"), tx("Vale 365 giorni da quando comincia.")),
    TipoAbbonamento("lazio", tx("Metrebus Lazio"), tx("Mensile o annuale, per le zone che hai scelto.")),
)

/** [scade]: l'ultimo giorno in cui vale ("2026-12-31"). */
data class Abbonamento(val tipo: String, val scade: String) {
    val lazio: Boolean get() = tipo == "lazio"

    internal val ultimoGiorno: LocalDate? get() = giornoDaTesto(scade)

    /** La mezzanotte dopo l'ultimo giorno, in millisecondi. */
    val fine: Long get() = ultimoGiorno?.let { secondiARoma(it.plus(DatePeriod(days = 1)), 0, 0) * 1000 } ?: 0L

    fun valido(ms: Long): Boolean = ms < fine

    /** Il giorno di scadenza a mezzogiorno, per aprire il selettore di date li'. */
    fun mezzogiorno(): Long = ultimoGiorno?.let { secondiARoma(it, 12, 0) * 1000 } ?: 0L
}

private fun giornoDaTesto(testo: String): LocalDate? {
    val p = testo.split('-').mapNotNull { it.toIntOrNull() }
    return if (p.size == 3) runCatching { LocalDate(p[0], p[1], p[2]) }.getOrNull() else null
}

object CodificaAbbonamento {
    fun scrivi(a: Abbonamento?): String = if (a == null) "" else a.tipo + "|" + a.scade

    fun leggi(testo: String?): Abbonamento? {
        val p = testo?.split('|')?.takeIf { it.size == 2 } ?: return null
        return Abbonamento(p[0], p[1]).takeIf { a -> a.ultimoGiorno != null && tipiAbbonamento().any { it.codice == a.tipo } }
    }
}

/** L'abbonamento appena scelto, con la scadenza piu' probabile: fine mese, o un anno da oggi. */
fun abbonamentoNuovo(tipo: String, adessoMs: Long): Abbonamento {
    val oggi = giornoARoma(adessoMs)
    val fine = if (tipo == "anno") oggi.plus(DatePeriod(days = 364)) else LocalDate(oggi.year, oggi.month.number, 1).plus(DatePeriod(months = 1)).minus(DatePeriod(days = 1))
    return Abbonamento(tipo, fine.toString())
}

/** "L'ho rinnovato": il periodo dopo quello che c'era, o da oggi se e' gia' scaduto. */
fun abbonamentoRinnovato(a: Abbonamento, adessoMs: Long): Abbonamento = abbonamentoNuovo(a.tipo, maxOf(adessoMs, a.fine + 12 * 3600_000L))

/** Con la scadenza scelta dal calendario dell'app ([ms]: un istante di quel giorno). */
fun conScadenza(a: Abbonamento, ms: Long): Abbonamento = a.copy(scade = giornoARoma(ms).toString())

/** Dal selettore di date di Android, che da' la mezzanotte UTC del giorno scelto. */
fun conScadenzaUtc(a: Abbonamento, msUtc: Long): Abbonamento = a.copy(scade = testoIstante(msUtc).take(10))

object TestiAbbonamento {
    val TITOLO: String get() = tx("Abbonamento")
    val NESSUNO: String get() = tx("Nessuno")
    val SPIEGAZIONE: String get() = tx("Se hai l'abbonamento Metrebus, Palina smette di parlarti di biglietti e ti avvisa prima che scada.")
    val SCADE: String get() = tx("Ultimo giorno")
    val RINNOVATO: String get() = tx("L'ho rinnovato")
}

/** L'abbonamento in Home (solo se scade presto o e' scaduto) e nelle impostazioni. */
data class CartaAbbonamento(
    /** "Metrebus Roma mensile". */
    val titolo: String,
    /** "Vale fino al 31 dicembre", "Scade domani", "Scaduto il 31 dicembre". */
    val sotto: String,
    /** Da mostrare in Home: mancano al massimo tre giorni, o e' scaduto da meno di dieci. */
    val inHome: Boolean,
    val valido: Boolean,
)

private const val GIORNI_PRIMA = 3

fun cartaAbbonamento(a: Abbonamento?, adessoMs: Long): CartaAbbonamento? {
    val ultimo = a?.ultimoGiorno ?: return null
    val nome = tipiAbbonamento().firstOrNull { it.codice == a.tipo }?.nome ?: return null
    val oggi = giornoARoma(adessoMs)
    val mancano = giorniTra(oggi, ultimo)
    val data = giornoLungo(ultimo)
    val sotto = when {
        mancano < 0 -> tx("Scaduto: valeva fino al {0}", data)
        mancano == 0 -> tx("Oggi è l'ultimo giorno")
        mancano == 1 -> tx("Vale fino a domani")
        mancano <= GIORNI_PRIMA -> tx("Vale ancora {0} giorni, fino al {1}", mancano, data)
        else -> tx("Vale fino al {0}", data)
    }
    return CartaAbbonamento(nome, sotto, mancano in -10..GIORNI_PRIMA, mancano >= 0)
}

/** "31 dicembre". */
internal fun giornoLungo(g: LocalDate): String = tx("{0} {1}", g.day, nomeMese(g.month.number))

private fun giorniTra(a: LocalDate, b: LocalDate): Int =
    ((secondiARoma(b, 12, 0) - secondiARoma(a, 12, 0) + 43_200).floorDiv(86_400L)).toInt()

const val ID_ABBONAMENTO = "abbonamento"

/**
 * Le notifiche: qualche giorno prima (tre, se non si e' scelto altro) e l'ultimo giorno, all'ora
 * scelta (le nove). Valgono fino alla mezzanotte: a quell'ora il telefono puo' essere spento.
 */
fun avvisiAbbonamento(a: Abbonamento?, orari: OrariNotifiche = OrariNotifiche()): List<AvvisoBiglietto> {
    val ultimo = a?.ultimoGiorno ?: return emptyList()
    val nome = tipiAbbonamento().firstOrNull { it.codice == a.tipo }?.nome ?: return emptyList()
    fun avviso(giorniPrima: Int, titolo: String, testo: String): AvvisoBiglietto {
        val g = ultimo.minus(DatePeriod(days = giorniPrima))
        return AvvisoBiglietto(secondiARoma(g, orari.abbonamento / 60, orari.abbonamento % 60) * 1000, titolo, testo, secondiARoma(g, 0, 0, giorniDopo = 1) * 1000, giorniPrima)
    }
    val giorni = orari.abbonamentoGiorni
    return listOfNotNull(
        if (giorni <= 0) null
        else avviso(
            giorni, if (giorni == 1) tx("L'abbonamento scade domani") else tx("L'abbonamento scade tra {0} giorni", giorni),
            tx("{0}: vale fino al {1}.", nome, giornoLungo(ultimo)),
        ),
        avviso(0, tx("L'abbonamento scade oggi"), tx("{0}: da domani serve quello nuovo, o un biglietto.", nome)),
    )
}
