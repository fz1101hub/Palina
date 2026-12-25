package it.palinaroma.dati

import kotlin.math.abs

/*
 * Le abitudini: quando apri una fermata il telefono lo ricorda (solo li', mai
 * in rete). Se la apri piu' giorni alla stessa ora, la Home te la propone in
 * cima a quell'ora: "Di solito a quest'ora · Lavoro".
 */

/** Quante settimane si ricordano. */
private const val GIORNI_RICORDATI = 28

/** Al massimo tante aperture per fermata e tante fermate. */
private const val APERTURE_PER_FERMATA = 40
private const val FERMATE_RICORDATE = 30

/** Due aperture entro mezz'ora contano una volta sola. */
private const val STESSA_VOLTA_S = 30 * 60

/** Quanto lontano dall'ora di adesso conta un'apertura (minuti, prima e dopo). */
private const val FINESTRA_MINUTI = 40

/** Quanti giorni diversi servono per dire "di solito". */
private const val GIORNI_MINIMI = 3

/** Le aperture per fermata, in secondi, salvate come JSON: {"70078":[1764...,...]}. */
object CodificaAbitudini {
    fun scrivi(storico: Map<String, List<Long>>): String = ScriviJson.testo(storico)

    fun leggi(testo: String?): Map<String, List<Long>> {
        if (testo.isNullOrBlank()) return emptyMap()
        return try {
            Json.leggi(testo).comeOggetto().mapNotNull { (id, v) ->
                (v as? List<*>)?.mapNotNull { (it as? Number)?.toLong() }?.let { id to it }
            }.toMap()
        } catch (_: Exception) {
            emptyMap()
        }
    }
}

/** Lo storico con l'apertura di [fermataId] adesso (e senza le aperture troppo vecchie). */
fun conApertura(storico: Map<String, List<Long>>, fermataId: String, adessoMs: Long): Map<String, List<Long>> {
    val adesso = adessoMs / 1000
    val limite = adesso - GIORNI_RICORDATI * 86_400L
    val pulito = storico.mapValues { (_, volte) -> volte.filter { it >= limite } }.filterValues { it.isNotEmpty() }.toMutableMap()
    val volte = pulito[fermataId].orEmpty()
    if (volte.any { abs(adesso - it) < STESSA_VOLTA_S }) return pulito
    pulito[fermataId] = (volte + adesso).takeLast(APERTURE_PER_FERMATA)
    // si tengono le fermate aperte piu' di recente
    return pulito.entries.sortedByDescending { it.value.max() }.take(FERMATE_RICORDATE).associate { it.key to it.value }
}

/** Come [conApertura], sul testo salvato (per l'iPhone e il web, che salvano il testo). */
fun conAperturaTesto(testo: String?, fermataId: String, adessoMs: Long): String =
    CodificaAbitudini.scrivi(conApertura(CodificaAbitudini.leggi(testo), fermataId, adessoMs))

/**
 * La fermata che di solito apri a quest'ora: aperta in almeno tre giorni diversi
 * delle ultime quattro settimane, a meno di 40 minuti da adesso e in un giorno
 * dello stesso tipo (feriale, sabato, festivo). Null se non c'e' (o e' in [escluse]).
 */
fun fermataAbituale(storico: Map<String, List<Long>>, adessoMs: Long, escluse: Set<String> = emptySet()): String? {
    val adesso = adessoMs / 1000
    val limite = adesso - GIORNI_RICORDATI * 86_400L
    val minutiAdesso = minutiDelGiornoARoma(adessoMs)
    val tipoAdesso = tipoGiorno(giornoARoma(adessoMs))
    return storico.entries
        .filter { it.key !in escluse }
        .mapNotNull { (id, volte) ->
            val giorni = volte.filter { t ->
                val ms = t * 1000
                val distanza = abs(minutiDelGiornoARoma(ms) - minutiAdesso).let { minOf(it, 1440 - it) }
                t in limite until adesso && distanza <= FINESTRA_MINUTI && tipoGiorno(giornoARoma(ms)) == tipoAdesso
            }.map { giornoARoma(it * 1000) }.toSet()
            if (giorni.size >= GIORNI_MINIMI) Triple(id, giorni.size, volte.max()) else null
        }
        .maxWithOrNull(compareBy({ it.second }, { it.third }))
        ?.first
}

/** Il titolo della sezione: "Di solito a quest'ora" (con il nome dato alla fermata). */
fun titoloAbituale(nome: String?): String =
    if (nome.isNullOrBlank()) tx("Di solito a quest'ora") else tx("Di solito a quest'ora") + " · " + nome

/**
 * Per le prove su emulatore e simulatore: [fermataId] aperta alla stessa ora negli ultimi
 * tre giorni dello stesso tipo (a Natale le domeniche), cosi' adesso e' "di solito".
 */
fun abitudiniDiProva(fermataId: String, adessoMs: Long): Map<String, List<Long>> {
    val oggi = tipoGiorno(giornoARoma(adessoMs))
    val giorni = (1 until GIORNI_RICORDATI).filter { tipoGiorno(giornoARoma(adessoMs - it * 86_400_000L)) == oggi }.take(GIORNI_MINIMI)
    return mapOf(fermataId to giorni.reversed().map { adessoMs / 1000 - it * 86_400L })
}

fun abitudiniDiProvaTesto(fermataId: String, adessoMs: Long): String = CodificaAbitudini.scrivi(abitudiniDiProva(fermataId, adessoMs))
