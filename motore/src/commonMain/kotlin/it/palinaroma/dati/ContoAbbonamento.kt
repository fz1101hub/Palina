package it.palinaroma.dati

import kotlin.math.ceil
import kotlin.math.roundToInt

/*
 * "Ti conviene l'abbonamento?": quanto si spende al mese con i biglietti e con gli abbonamenti, dato
 * quanti viaggi si fanno alla settimana. Il numero lo propone «Il tuo mese», ma Palina conosce solo i
 * viaggi seguiti: per questo si puo' cambiare. I prezzi sono di ATAC e portano la data.
 */

/** I prezzi per Roma, in centesimi (sito di ATAC). Quando cambiano si aggiorna anche [DEL]. */
object PrezziAtac {
    const val DEL = "2026-12"
    const val BIT = 150
    const val MESE = 3500
    const val ANNO = 25000

    /** L'annuale per chi ha meno di 19 anni e abita a Roma. */
    const val ANNO_GIOVANI = 5000
    const val SITO = "https://www.atac.roma.it"
}

/** Una riga del confronto. */
data class RigaConto(
    /** "bit", "mese", "anno". */
    val codice: String,
    /** "Biglietti singoli". */
    val titolo: String,
    /** "62,40 €": quanto costa in un mese. */
    val prezzo: String,
    /** "42 viaggi da 1,50 €", "250 € all'anno". */
    val nota: String,
    /** Quanto e' lunga la barra, da 0 a 1. */
    val parte: Double,
    /** La meno cara. */
    val migliore: Boolean,
    val perVoce: String,
)

data class ContoAbbonamento(
    /** "Ti conviene il mensile". */
    val risposta: String,
    val spiegazione: String,
    val righe: List<RigaConto>,
)

object TestiConto {
    val TITOLO: String get() = tx("Ti conviene l'abbonamento?")
    val QUANTI: String get() = tx("Viaggi alla settimana")
    val QUANTI_NOTA: String get() = tx("Andata e ritorno sono due viaggi.")
    val AL_MESE: String get() = tx("Quanto spendi in un mese")
    val GIOVANI: String get() = tx("Se hai meno di 19 anni e abiti a Roma, l'annuale costa {0}.", euro(PrezziAtac.ANNO_GIOVANI))
    val SITO: String get() = tx("Prezzi sul sito di ATAC")
    val FONTE: String
        get() {
            val (a, m) = PrezziAtac.DEL.split('-').map { it.toInt() }
            return tx("Prezzi di ATAC per Roma, {0}: prima di comprare controlla che non siano cambiati. Si conta un biglietto per viaggio, da 100 minuti.", nomeMese(m) + " " + a)
        }

    /** Da dove viene il numero proposto. */
    fun proposta(daDiario: Boolean): String =
        if (daDiario) tx("Parte dai viaggi che hai seguito con Palina nelle ultime settimane: se ne fai di più, aumentalo.")
        else tx("Palina non sa ancora quanti viaggi fai: scrivilo tu.")
}

/** "35 €", "1,50 €"; in inglese "€35". */
fun euro(centesimi: Int): String =
    tx("{0} €", if (centesimi % 100 == 0) (centesimi / 100).toString() else decimali(centesimi / 100.0, 2, separatoreDecimale()))

const val VIAGGI_MASSIMI = 40
private const val VIAGGI_PROPOSTI = 10

/** Quanti viaggi alla settimana proporre, e se il numero viene da «Il tuo mese» (questo mese e quello prima). */
fun viaggiProposti(d: Diario, adessoMs: Long): Pair<Int, Boolean> {
    val oggi = giornoARoma(adessoMs)
    val chiave = oggi.toString().take(7)
    val prima = giornoARoma(adessoMs - oggi.day * 86_400_000L).toString()
    val mesi = listOfNotNull(d[chiave]?.let { it to oggi.day }, d[prima.take(7)]?.let { it to prima.takeLast(2).toInt() })
    val viaggi = mesi.sumOf { it.first.viaggi }
    // con pochi giorni o pochi viaggi il conto non direbbe niente
    val giorni = mesi.sumOf { it.second }
    if (viaggi < 4 || giorni < 10) return VIAGGI_PROPOSTI to false
    return ceil(viaggi * 7.0 / giorni).toInt().coerceIn(1, VIAGGI_MASSIMI) to true
}

/** Il confronto per [viaggi] viaggi alla settimana. */
fun contoAbbonamento(viaggi: Int): ContoAbbonamento {
    val alMese = (viaggi.coerceIn(0, VIAGGI_MASSIMI) * 52 / 12.0).roundToInt()
    val bit = alMese * PrezziAtac.BIT
    val anno = (PrezziAtac.ANNO / 12.0).roundToInt()
    val minimo = minOf(bit, PrezziAtac.MESE, anno)
    val massimo = maxOf(bit, PrezziAtac.MESE)
    fun riga(codice: String, titolo: String, quanto: Int, nota: String) =
        RigaConto(codice, titolo, euro(quanto), nota, quanto.toDouble() / massimo, quanto == minimo, "$titolo: ${euro(quanto)}. $nota.")
    val righe = listOf(
        riga("bit", tx("Biglietti singoli"), bit, txn("{0} viaggio", "{0} viaggi", alMese) + " × " + euro(PrezziAtac.BIT)),
        riga("mese", tx("Mensile"), PrezziAtac.MESE, tx("Vale per il mese del calendario.").trimEnd('.')),
        riga("anno", tx("Annuale"), anno, tx("{0} in una volta, per 365 giorni", euro(PrezziAtac.ANNO))),
    )
    val pareggioMese = ceil(PrezziAtac.MESE / PrezziAtac.BIT.toDouble()).toInt()
    val pareggioAnno = ceil(PrezziAtac.ANNO / PrezziAtac.BIT.toDouble()).toInt()
    return when {
        bit <= anno -> ContoAbbonamento(tx("Ti convengono i biglietti"), tx("Il mensile conviene da {0} viaggi al mese, l'annuale da {1} viaggi all'anno.", pareggioMese, pareggioAnno), righe)
        bit <= PrezziAtac.MESE -> ContoAbbonamento(tx("Ti conviene l'annuale"), tx("Solo se viaggi così quasi tutto l'anno: altrimenti i biglietti costano meno del mensile."), righe)
        else -> ContoAbbonamento(tx("Ti conviene l'abbonamento"), tx("Il mensile ti fa risparmiare {0} al mese sui biglietti; l'annuale, se viaggi così tutto l'anno, {1}.", euro(bit - PrezziAtac.MESE), euro(bit - anno)), righe)
    }
}
