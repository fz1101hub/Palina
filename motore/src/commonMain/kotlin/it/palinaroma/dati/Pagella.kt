package it.palinaroma.dati

import kotlinx.coroutines.CancellationException
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.plus
import kotlin.math.roundToInt

/*
 * La pagella di una linea: ora per ora, quanto e' puntuale e quanto e' piena, nei giorni
 * feriali, di sabato e nei festivi. I conti li fa ogni ora strumenti/affidabilita.py dal
 * tempo reale di Roma Mobilita' (8 file: qui si scarica solo quello della linea). Finche' le
 * ore non bastano si usano le fasce di 4 ore del ritardo tipico, che si raccolgono da prima.
 */

/** I conti di un'ora ("F07"): corse, ritardo medio (s), % in orario, % oltre 5 minuti; poi corse di cui si sa quanto sono piene, % in piedi, % piene. */
data class DatiPagella(val aggiornato: Long, val settimane: Int, val linee: Map<String, Map<String, List<Int>>>)

fun leggiPagella(json: String): DatiPagella? = try {
    val o = Json.leggi(json).comeOggetto()
    DatiPagella(
        o.numero("aggiornato")?.toLong() ?: 0L, o.numero("settimane")?.toInt() ?: 0,
        o.oggetto("linee").orEmpty().mapValues { (_, ore) ->
            ore.comeOggetto().mapValues { (_, v) -> (v as? List<*>).orEmpty().mapNotNull { (it as? Number)?.toInt() } }.filterValues { it.size >= 4 }
        },
    )
} catch (_: Exception) {
    null
}

/** Una colonna del grafico. */
data class OraPagella(
    /** Da che ora, e quante ore vale (1, o 4 per le fasce). */
    val ora: Int,
    val ore: Int,
    /** "7", o "5-9". */
    val etichetta: String,
    /** % di corse in orario, o -1 se non si sa. */
    val puntuali: Int,
    /** Minuti di ritardo in media (0 anche se non si sa). */
    val ritardo: Int,
    /** % di corse con posti a sedere, o -1 se non si sa. */
    val posti: Int,
    val adesso: Boolean,
    /** "In orario 7 corse su 10, ritardo medio 4 min. Posto a sedere 9 volte su 10." */
    val testo: String,
    val perVoce: String,
)

/** Un tipo di giorno. */
data class GiornoPagella(
    val codice: String,
    /** "Feriali", "Sabato", "Festivi". */
    val nome: String,
    val oggi: Boolean,
    /** I voti da 1 a 10 (0: non si sa). */
    val puntualita: Int,
    val posti: Int,
    /** "Il momento migliore: 10-11. Il peggiore: 18-19." */
    val consiglio: String?,
    val ore: List<OraPagella>,
)

data class PagellaLinea(
    val titolo: String,
    val giorni: List<GiornoPagella>,
    /** Quanto e' piena ancora non si sa: i dati si stanno raccogliendo. */
    val postiInArrivo: Boolean,
    val fonte: String,
)

object TestiPagella {
    val TITOLO: String get() = tx("Pagella della linea")
    val APRI: String get() = tx("Quanto è puntuale e quanto è piena, ora per ora")
    val PUNTUALITA: String get() = tx("Puntualità")
    val POSTI: String get() = tx("Posti a sedere")
    val IN_ARRIVO: String get() = tx("Quanto è piena: sto raccogliendo i dati, servono un paio di settimane.")
    val NESSUNO: String get() = tx("Per questa linea non ci sono ancora abbastanza corse per un voto.")
    val SOLO_ROMA: String get() = tx("La pagella c'è per i bus e i tram di Roma.")
    val LEGENDA: String get() = tx("Ogni colonna è un'ora: più è alta, più corse sono in orario (da 1 minuto in anticipo a 5 di ritardo).")
}

/** In quale degli 8 file sta la linea (come in affidabilita.py). */
internal fun filePagella(linea: String): Int = linea.sumOf { it.code } % 8

/** Le ore dopo mezzanotte sono ancora della sera prima. */
private const val FINE_NOTTE = 4

/** "D18": il tipo di giorno e l'ora di adesso. */
internal fun chiaveOra(ms: Long): String {
    val ora = oraDelGiornoARoma(ms)
    val g = giornoARoma(ms)
    return tipoGiorno(if (ora < FINE_NOTTE) g.plus(DatePeriod(days = -1)) else g) + ora.toString().padStart(2, '0')
}

/** Da 1 a 10. */
private fun voto(percento: Double): Int = (percento / 10).roundToInt().coerceIn(1, 10)

private fun suDieci(percento: Int): Int = (percento / 10.0).roundToInt().coerceIn(0, 10)

private class Conti(val n: Int, val ritardo: Int, val puntuali: Int, val visti: Int, val inPiedi: Int, val piene: Int)

private fun colonna(ora: Int, ore: Int, c: Conti, adesso: Boolean): OraPagella {
    val fine = (ora + ore) % 24
    val etichetta = if (ore == 1) "$ora" else "$ora-$fine"
    val minuti = (c.ritardo / 60.0).roundToInt()
    val puntuali = if (c.n > 0) c.puntuali else -1
    val posti = if (c.visti > 0) (100 - c.inPiedi - c.piene).coerceIn(0, 100) else -1
    val testo = listOfNotNull(
        if (puntuali >= 0) {
            tx("In orario {0} corse su 10", suDieci(puntuali)) + when {
                minuti > 0 -> ", " + tx("ritardo medio {0} min", minuti)
                minuti < 0 -> ", " + tx("anticipo medio {0} min", -minuti)
                else -> ""
            } + "."
        } else {
            null
        },
        if (posti >= 0) tx("Posto a sedere {0} volte su 10.", suDieci(posti)) else null,
    ).joinToString(" ")
    return OraPagella(ora, ore, etichetta, puntuali, minuti, posti, adesso, testo, tx("Dalle {0} alle {1}", ora, fine) + ". " + testo)
}

private fun nomeTipo(codice: String): String = when (codice) {
    "F" -> tx("Feriali")
    "S" -> tx("Sabato")
    else -> tx("Festivi")
}

private fun giorno(codice: String, colonne: List<Pair<OraPagella, Conti>>, oggi: Boolean): GiornoPagella {
    val conTempi = colonne.filter { it.second.n > 0 }
    val conPosti = colonne.filter { it.second.visti > 0 }
    val corse = conTempi.sumOf { it.second.n }
    val viste = conPosti.sumOf { it.second.visti }
    // di giorno: le notturne passano di rado e falserebbero "il momento migliore"
    val diurne = conTempi.map { it.first }.filter { it.ora in 5..22 }
    val meglio = diurne.maxByOrNull { it.puntuali * 100 - it.ora }
    val peggio = diurne.minByOrNull { it.puntuali * 100 + it.ora }
    val consiglio = if (meglio != null && peggio != null && diurne.size >= 3 && meglio.puntuali - peggio.puntuali >= 10) {
        tx("Il momento migliore è {0}-{1}, il peggiore {2}-{3}.", meglio.ora, (meglio.ora + meglio.ore) % 24, peggio.ora, (peggio.ora + peggio.ore) % 24)
    } else {
        null
    }
    return GiornoPagella(
        codice, nomeTipo(codice), oggi,
        if (corse > 0) voto(conTempi.sumOf { it.second.puntuali.toDouble() * it.second.n } / corse) else 0,
        if (viste > 0) voto(conPosti.sumOf { (100.0 - it.second.inPiedi - it.second.piene) * it.second.visti } / viste) else 0,
        consiglio, colonne.map { it.first },
    )
}

/** Dalle 4 del mattino alle 3 di notte. */
private fun ordine(ora: Int): Int = (ora - FINE_NOTTE + 24) % 24

/**
 * La pagella della linea [lineaId]: dai conti ora per ora ([pagella]), o dalle fasce di 4 ore
 * ([fasce]) finche' quelli non bastano. Null se non c'e' niente.
 */
fun pagellaLinea(pagella: DatiPagella?, fasce: DatiAffidabilita?, lineaId: String, nome: String, adessoMs: Long): PagellaLinea? {
    val linea = idOriginale(lineaId)
    val adesso = chiaveOra(adessoMs)
    fun giorni(colonne: Map<String, List<Pair<OraPagella, Conti>>>) = listOf("F", "S", "D").mapNotNull { t ->
        colonne[t]?.takeIf { it.isNotEmpty() }?.let { giorno(t, it, adesso.startsWith(t)) }
    }
    val ore = pagella?.linee?.get(linea).orEmpty()
    // servono almeno sei ore diurne in un tipo di giorno, se no il grafico e' piu' povero delle fasce
    val bastano = ore.keys.groupBy { it.take(1) }.values.any { k -> k.count { (it.drop(1).toIntOrNull() ?: 0) in 5..22 } >= 6 }
    if (pagella != null && bastano) {
        val colonne = ore.entries.groupBy { it.key.take(1) }.mapValues { (_, v) ->
            v.mapNotNull { (k, c) ->
                val ora = k.drop(1).toIntOrNull() ?: return@mapNotNull null
                val conti = Conti(c[0], c[1], c[2], c.getOrElse(4) { 0 }, c.getOrElse(5) { 0 }, c.getOrElse(6) { 0 })
                colonna(ora, 1, conti, k == adesso) to conti
            }.sortedBy { ordine(it.first.ora) }
        }
        val g = giorni(colonne)
        return PagellaLinea(
            tx("Pagella del {0}", nome), g, g.all { it.posti == 0 },
            txn("ultima settimana, dal tempo reale di Roma Mobilità", "ultime {0} settimane, dal tempo reale di Roma Mobilità", pagella.settimane),
        )
    }
    val diFascia = fasce?.linee?.get(linea) ?: return null
    val adessoFascia = chiaveFascia(adessoMs)
    val colonne = diFascia.entries.groupBy { it.key.take(1) }.mapValues { (_, v) ->
        v.mapNotNull { (k, c) ->
            val ora = k.drop(1).toIntOrNull() ?: return@mapNotNull null
            val conti = Conti(c[0], c[1], c[2], 0, 0, 0)
            colonna(ora, 4, conti, k == adessoFascia) to conti
        }.sortedBy { ordine(if (it.first.ora == 1) 25 else it.first.ora) }
    }
    val g = giorni(colonne)
    return if (g.isEmpty()) null else PagellaLinea(tx("Pagella del {0}", nome), g, true, fonteAffidabilita(fasce))
}

object Pagella {
    private const val BASE = "https://github.com/fz1101hub/Palina/releases/download/ultima/pagelle-"
    private val memorie = HashMap<Int, FeedInMemoria<DatiPagella>>()
    private var diProva = false

    /** Per le prove: una pagella finta, con i posti. */
    fun prova(si: Boolean) {
        diProva = si
    }

    private suspend fun dati(linea: String): DatiPagella? = try {
        val n = filePagella(linea)
        memorie.getOrPut(n) {
            FeedInMemoria(
                validitaMs = 12 * 3600_000L, tolleranzaMs = 7 * 24 * 3600_000L,
                scarica = { etag, modificato -> scaricaFeed("$BASE$n.json", etag, modificato) },
                decodifica = { listOfNotNull(leggiPagella(it.decodeToString())) },
            )
        }.ottieni().firstOrNull()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    /** Per la schermata della linea; null se non ci sono dati (o la linea non e' di Roma). */
    suspend fun linea(lineaId: String, nome: String, adessoMs: Long = adessoMs()): PagellaLinea? {
        if (diProva) return pagellaLinea(datiDiProva(idOriginale(lineaId), adessoMs), null, lineaId, nome, adessoMs)
        if (Rete.di(lineaId) != Rete.ROMA) return null
        return try {
            pagellaLinea(dati(idOriginale(lineaId)), Affidabilita.dati(), lineaId, nome, adessoMs)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }
}

internal fun datiDiProva(linea: String, adessoMs: Long): DatiPagella = DatiPagella(
    adessoMs, 5,
    mapOf(
        linea to buildMap {
            for (t in listOf("F", "S", "D")) for (ora in 5..23) {
                val punta = t == "F" && (ora in 7..9 || ora in 17..19)
                put(t + ora.toString().padStart(2, '0'), listOf(80, if (punta) 380 else 90, if (punta) 48 else 84 - ora % 5, 10, 60, if (punta) 45 else 6, if (punta) 22 else 1))
            }
        },
    ),
)
