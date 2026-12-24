package it.palinaroma.ponte

import it.palinaroma.dati.Json
import it.palinaroma.dati.MinutoPartenza
import it.palinaroma.dati.OraPartenze
import it.palinaroma.dati.Orario
import it.palinaroma.dati.SchedaPartenze
import it.palinaroma.dati.ScriviJson
import it.palinaroma.dati.TestiPartenze
import it.palinaroma.dati.adessoMs
import it.palinaroma.dati.partenzeDalCapolinea
import it.palinaroma.dati.tabellaPartenze
import it.palinaroma.dati.tx
import kotlinx.coroutines.CancellationException

/*
 * "Partenze dal capolinea" sugli orologi: l'orologio chiede al telefono le
 * partenze di una linea (quella della riga toccata, nella sua direzione) e il
 * telefono le calcola come nella sua schermata Partenze, con l'orario e
 * Transitous. Stesso formato per Wear OS e Apple Watch.
 */

/** La richiesta dell'orologio: le partenze della linea [lineaId] in [direzione] dal capolinea, oggi o [domani]. */
data class RichiestaPartenze(val lineaId: String, val direzione: Int, val domani: Boolean = false) {
    /** Per riconoscere la risposta a questa richiesta. */
    val chiave: String get() = "$lineaId|$direzione|$domani"

    fun testoJson(): String = ScriviJson.testo(mapOf("linea" to lineaId, "direzione" to direzione, "domani" to domani))

    companion object {
        fun leggi(testo: String?): RichiestaPartenze? = try {
            val o = oggetto(Json.leggi(testo ?: return null))
            val linea = o.testoO("linea")
            val direzione = o.intero("direzione")
            if (linea.isEmpty() || direzione == null) null else RichiestaPartenze(linea, direzione, o["domani"] == true)
        } catch (_: Exception) {
            null
        }
    }
}

/** Le partenze calcolate dal telefono per la richiesta [chiave], quando ([creato], ms). */
data class PartenzeOrologio(val chiave: String, val creato: Long, val scheda: SchedaPartenze)

/** Le partenze in JSON e ritorno (dal telefono all'orologio). */
object CodificaPartenzeOrologio {
    fun scrivi(p: PartenzeOrologio): String = ScriviJson.testo(
        buildMap {
            put("v", 1)
            put("chiave", p.chiave)
            put("creato", p.creato)
            val s = p.scheda
            put("titolo", s.titolo)
            put("percorso", s.percorso)
            put("giorno", s.giorno)
            put(
                "ore",
                s.ore.map { o ->
                    mapOf(
                        "ora" to o.ora,
                        "voce" to o.perVoce,
                        // "05", "05p" (passata), "05*" (la prossima)
                        "minuti" to o.minuti.map { it.minuti + (if (it.passata) "p" else "") + (if (it.prossima) "*" else "") },
                    )
                },
            )
            s.riepilogo?.let { put("riepilogo", it) }
            put("nota", s.nota)
            s.messaggio?.let { put("messaggio", it) }
            put("riprova", s.riprova)
            s.altraDirezione?.let { put("altra", it) }
        },
    )

    /** Null se il testo non sono delle partenze (o e' rovinato). */
    fun leggi(json: String?): PartenzeOrologio? {
        if (json.isNullOrBlank()) return null
        return try {
            val o = oggetto(Json.leggi(json))
            val scheda = SchedaPartenze(
                titolo = o.testoO("titolo"),
                percorso = o.testoO("percorso"),
                giorno = o.testoO("giorno"),
                ore = oggetti(o["ore"]).map { r ->
                    OraPartenze(
                        ora = r.testoO("ora"),
                        minuti = (r["minuti"] as? List<*>).orEmpty().mapNotNull { it as? String }.map { m ->
                            MinutoPartenza(m.trimEnd('p', '*'), passata = 'p' in m, prossima = '*' in m)
                        },
                        perVoce = r.testoO("voce"),
                    )
                },
                riepilogo = o.testoO("riepilogo").ifEmpty { null },
                nota = o.testoO("nota"),
                messaggio = o.testoO("messaggio").ifEmpty { null },
                riprova = o["riprova"] == true,
                altraDirezione = o.intero("altra"),
            )
            PartenzeOrologio(o.testoO("chiave"), o.lungo("creato") ?: 0L, scheda)
        } catch (_: Exception) {
            null
        }
    }
}

/** Sul telefono: le partenze chieste dall'orologio (come la schermata Partenze del telefono). */
suspend fun calcolaPartenzeOrologio(orario: Orario?, richiesta: RichiestaPartenze, adessoMs: Long = adessoMs()): PartenzeOrologio {
    val scheda = if (orario == null) {
        schedaConMessaggio(tx("Il telefono sta ancora aprendo l'orario: riprova tra poco."))
    } else {
        try {
            partenzeDalCapolinea(orario, richiesta.lineaId, richiesta.direzione, richiesta.domani, adessoMs)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            schedaConMessaggio(tx("Non riesco a leggere le partenze: controlla la connessione e riprova."))
        }
    }
    return PartenzeOrologio(richiesta.chiave, adessoMs, scheda)
}

/** Le partenze quando il telefono non risponde in tempo o non le trova. */
fun schedaConMessaggio(messaggio: String): SchedaPartenze =
    SchedaPartenze(TestiPartenze.DAL_CAPOLINEA, "", "", emptyList(), null, TestiPartenze.NOTA, messaggio, true, null)

/** Le partenze di esempio, per le prove degli orologi senza telefono (ogni 12 minuti dalle 5:30). */
fun partenzeDiEsempio(richiesta: RichiestaPartenze, adessoMs: Long): PartenzeOrologio {
    val inizio = it.palinaroma.dati.inizioGiornata(adessoMs, richiesta.domani) + 150 * 60_000L
    val orari = (0 until 95).map { inizio + it * 12 * 60_000L }
    // i capolinea delle linee del tabellone di esempio
    val (da, verso) = when (richiesta.lineaId) {
        "8" -> "Piazza Venezia" to "Casaletto"
        "H" -> "Termini" to "Capannelle"
        "MEB" -> if (richiesta.direzione == 0) "Rebibbia" to "Laurentina" else "Laurentina" to "Rebibbia"
        else -> "Termini" to "Stazione S. Pietro"
    }
    val scheda = SchedaPartenze(
        titolo = tx("Partenze del {0}", richiesta.lineaId.substringAfter(':')),
        percorso = tx("Da {0} verso {1}", da, verso),
        giorno = TestiPartenze.OGGI,
        ore = tabellaPartenze(orari, adessoMs),
        riepilogo = null,
        nota = TestiPartenze.NOTA,
        messaggio = null,
        riprova = false,
        altraDirezione = 1 - richiesta.direzione,
    )
    return PartenzeOrologio(richiesta.chiave, adessoMs, scheda)
}
