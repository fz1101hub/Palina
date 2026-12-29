package it.palinaroma.dati

import kotlinx.coroutines.withContext

/*
 * "Quando partire": quanto dura lo stesso viaggio partendo un po' prima o un po' dopo. Si calcola nel
 * telefono con l'orario programmato, che nelle ore di punta conta gia' le corse piu' lente; il traffico di
 * oggi non lo sa, e la schermata lo dice.
 */

/** Una partenza possibile: il viaggio piu' veloce di quel quarto d'ora. */
data class PartenzaPossibile(
    /** Quando si esce, in millisecondi. */
    val parte: Long,
    /** "08:15". */
    val ora: String,
    /** "32 min". */
    val durata: String,
    val minuti: Int,
    /** "arrivi alle 08:47 · 64, Metro A · di solito +3′". */
    val nota: String,
    /** Quanto e' lunga la barra, da 0 a 1. */
    val quanto: Double,
    val migliore: Boolean,
    /** Quella che si prenderebbe partendo quando si e' chiesto. */
    val scelta: Boolean,
    val perVoce: String,
)

data class EsitoQuandoPartire(
    /** "Conviene partire alle 09:15: 32 min invece di 45." */
    val risposta: String,
    val partenze: List<PartenzaPossibile>,
    /** Perche' non c'e' niente da mostrare, o null. */
    val errore: String?,
)

object TestiQuandoPartire {
    val TITOLO: String get() = tx("Quando partire")
    val APRI: String get() = tx("Prima o dopo?")
    val CALCOLO: String get() = tx("Provo a partire prima e dopo…")
    val FONTE: String get() = tx("Dall'orario programmato, senza i treni di Trenitalia: non conta il traffico e i ritardi di oggi.")
    val NIENTE: String get() = tx("Per questo viaggio l'orario nel telefono non trova partenze in queste ore.")
}

private const val PASSO_MS = 15 * 60_000L

/** Quanto prima e quanto dopo guardare. */
private const val PASSI_PRIMA = 4
private const val PASSI_DOPO = 8

/** Sotto questa differenza partire prima o dopo e' uguale. */
private const val MINUTI_CHE_CONTANO = 4

/**
 * Le partenze intorno a [istante] (mai prima di [adessoMs]) da [da] a [a]: per ogni quarto d'ora il viaggio
 * piu' corto. [ritardi]: i ritardi tipici, se ci sono.
 */
fun quandoPartire(cerca: CercaLocale, da: Luogo, a: Luogo, istante: Long, adessoMs: Long, ritardi: DatiAffidabilita?): EsitoQuandoPartire {
    val centro = istante / PASSO_MS * PASSO_MS
    // quello che si prenderebbe partendo quando si e' chiesto: il primo che arriva
    val scelta = cerca.tragitti(da, a, maxOf(istante, adessoMs), false, 3).minByOrNull { it.arrivo } ?: return EsitoQuandoPartire("", emptyList(), TestiQuandoPartire.NIENTE)
    val altri = (-PASSI_PRIMA..PASSI_DOPO).mapNotNull { k ->
        val t = maxOf(centro + k * PASSO_MS, adessoMs)
        val fine = centro + (k + 1) * PASSO_MS
        if (fine <= adessoMs) return@mapNotNull null
        cerca.tragitti(da, a, t, false, 3).filter { it.partenza in t until fine }.minWithOrNull(compareBy({ it.durata }, { it.partenza }))
    }.distinctBy { it.partenza }
    // nel suo quarto d'ora vale quello scelto, a meno che un altro non sia davvero diverso
    val trovati = (altri.filter { it.partenza / PASSO_MS != scelta.partenza / PASSO_MS } + scelta).sortedBy { it.partenza }
    fun minuti(t: Tragitto) = (t.durata + 59) / 60
    val corta = trovati.minOf { minuti(it) }
    val lunga = trovati.maxOf { minuti(it) }
    // a parita' di durata, la piu' vicina a quando si voleva partire
    val migliore = trovati.filter { minuti(it) == corta }.minBy { kotlin.math.abs(it.partenza - scelta.partenza) }
    // su un viaggio lungo pochi minuti contano meno
    val conta = maxOf(MINUTI_CHE_CONTANO, lunga / 12)
    val uguale = minuti(scelta) - corta < conta
    val righe = trovati.map { t ->
        val mezzi = t.mezzi.joinToString(", ") { nomeCorto(it) }
        val nota = listOfNotNull(tx("arrivi alle {0}", oraARoma(t.arrivo)), mezzi.ifEmpty { null }, t.mezzi.firstOrNull()?.let { ritardoTipicoTratto(ritardi, it) }).joinToString(" · ")
        val durata = testoDurata(t.durata)
        PartenzaPossibile(
            t.partenza, oraARoma(t.partenza), durata, minuti(t), nota, minuti(t).toDouble() / lunga, t === migliore && !uguale, t === scelta,
            tx("Partendo alle {0}: {1}", oraARoma(t.partenza), durata) + ". " + nota,
        )
    }
    val risposta = when {
        lunga - corta < conta -> tx("Partire prima o dopo cambia poco.")
        uguale -> tx("Alle {0} è già un buon momento: {1}.", oraARoma(scelta.partenza), testoDurata(scelta.durata))
        else -> tx("Conviene partire alle {0}: {1} invece di {2}.", oraARoma(migliore.partenza), testoDurata(migliore.durata), testoDurata(scelta.durata))
    }
    return EsitoQuandoPartire(risposta, righe, null)
}

private fun nomeCorto(t: Tratto): String = t.linea.ifEmpty { t.nomeMezzo }

/** Per le schermate: legge l'orario e calcola fuori dall'interfaccia. [istante] null: adesso. */
suspend fun quandoPartire(orario: Orario, da: Luogo, a: Luogo, istante: Long?, evitate: List<LineaEvitata>): EsitoQuandoPartire = withContext(dispatcherDati) {
    val adesso = adessoMs()
    val quando = maxOf(istante ?: adesso, adesso)
    val rete = orario.caricaReteOraria(giornoDiServizio(quando)) ?: return@withContext EsitoQuandoPartire("", emptyList(), TestiUltimoMezzo.ORARIO_VECCHIO)
    quandoPartire(CercaLocale(rete, evitate), da, a, quando, adesso, Affidabilita.dati())
}
