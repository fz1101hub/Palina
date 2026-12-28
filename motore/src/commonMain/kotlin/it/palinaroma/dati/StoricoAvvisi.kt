package it.palinaroma.dati

import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus

/*
 * Lo storico degli avvisi: le notifiche che Palina ha mandato negli ultimi giorni, per rileggere
 * quella chiusa senza guardarla. Resta su questo dispositivo: non passa sugli altri ne' nei
 * backup. Gli avvisi di un viaggio in corso ("Scendi alla prossima") non ci sono: dopo non servono.
 */

/** [quando]: quando e' arrivata; sull'iPhone puo' essere nel futuro (programmata: si vede quando arriva). [apri]: cosa apre il tocco. */
data class AvvisoRicevuto(val id: String, val quando: Long, val titolo: String, val testo: String, val apri: String)

object StoricoAvvisi {
    const val GIORNI = 14
    private const val QUANTI = 200

    fun scrivi(elenco: List<AvvisoRicevuto>): String =
        ScriviJson.testo(elenco.map { mapOf("id" to it.id, "quando" to it.quando, "titolo" to it.titolo, "testo" to it.testo, "apri" to it.apri) })

    fun leggi(testo: String?): List<AvvisoRicevuto> = runCatching {
        (Json.leggi(testo?.takeIf { it.isNotBlank() } ?: return emptyList()) as? List<*>).orEmpty().mapNotNull { v ->
            val o = v.comeOggetto()
            AvvisoRicevuto(o.testo("id").orEmpty(), o.numero("quando")?.toLong() ?: return@mapNotNull null, o.testo("titolo").orEmpty(), o.testo("testo").orEmpty(), o.testo("apri").orEmpty())
        }
    }.getOrDefault(emptyList())

    private fun tieni(elenco: List<AvvisoRicevuto>, adessoMs: Long): List<AvvisoRicevuto> =
        elenco.filter { it.quando > adessoMs - GIORNI * 24 * 3600_000L }.sortedByDescending { it.quando }.take(QUANTI)

    /**
     * Con la notifica [a]. Una ancora da arrivare con lo stesso [AvvisoRicevuto.id] prende il posto di
     * quella programmata prima; la stessa cosa ridetta entro un'ora (un aggiornamento) e' una sola.
     */
    fun con(elenco: List<AvvisoRicevuto>, a: AvvisoRicevuto, adessoMs: Long): List<AvvisoRicevuto> {
        val altri = elenco.filterNot { x ->
            x.id == a.id && (x.quando > adessoMs || (a.quando - x.quando in 0 until 3600_000L && x.titolo == a.titolo && x.testo == a.testo))
        }
        return tieni(altri + a, adessoMs)
    }

    /** [a] completa l'ultima con lo stesso id (il piano B arrivato poco dopo): resta una sola, all'ora della prima. */
    fun aggiornata(elenco: List<AvvisoRicevuto>, a: AvvisoRicevuto, adessoMs: Long): List<AvvisoRicevuto> {
        val prima = elenco.filter { it.id == a.id && it.quando <= adessoMs }.maxByOrNull { it.quando } ?: return con(elenco, a, adessoMs)
        return tieni(elenco - prima + a.copy(quando = prima.quando), adessoMs)
    }

    /** Senza quelle programmate con gli id in [ids]: non arriveranno. Quelle gia' arrivate restano. */
    fun senzaProgrammate(elenco: List<AvvisoRicevuto>, ids: Collection<String>, adessoMs: Long): List<AvvisoRicevuto> {
        val quali = ids.toSet()
        return elenco.filterNot { it.quando > adessoMs && it.id in quali }
    }

    /** Senza nessuna di quelle programmate (si riprogrammano tutte). */
    fun soloArrivate(elenco: List<AvvisoRicevuto>, adessoMs: Long): List<AvvisoRicevuto> = elenco.filter { it.quando <= adessoMs }
}

object TestiStorico {
    val TITOLO: String get() = tx("Avvisi ricevuti")
    val SPIEGAZIONE: String get() = tx("Le notifiche di Palina degli ultimi {0} giorni, su questo dispositivo.", StoricoAvvisi.GIORNI)
    val NESSUNO: String get() = tx("Ancora nessun avviso. Qui ritrovi le notifiche che Palina ti manda, anche dopo averle chiuse.")
    val SVUOTA: String get() = tx("Cancella tutto")
    val SVUOTA_DOMANDA: String get() = tx("Vuoi cancellare gli avvisi ricevuti?")
}

/** Un avviso nell'elenco. */
data class VoceStorico(val ora: String, val titolo: String, val testo: String, val apri: String, val perVoce: String)

data class GiornoStorico(val titolo: String, val voci: List<VoceStorico>)

/** L'elenco da mostrare, un giorno per volta, dal piu' recente; quelle programmate non ci sono ancora. */
fun vistaStorico(elenco: List<AvvisoRicevuto>, adessoMs: Long): List<GiornoStorico> {
    val oggi = giornoARoma(adessoMs)
    return elenco.filter { it.quando in (adessoMs - StoricoAvvisi.GIORNI * 24 * 3600_000L)..adessoMs }
        .sortedByDescending { it.quando }
        .groupBy { giornoARoma(it.quando) }
        .map { (giorno, avvisi) ->
            val titolo = titoloDelGiorno(giorno, oggi)
            GiornoStorico(titolo, avvisi.map { a ->
                val ora = oraARoma(a.quando)
                VoceStorico(ora, a.titolo, a.testo, a.apri, "$titolo, $ora. ${a.titolo}. ${a.testo}")
            })
        }
}

private fun titoloDelGiorno(g: LocalDate, oggi: LocalDate): String = when (g) {
    oggi -> tx("Oggi")
    oggi.minus(DatePeriod(days = 1)) -> tx("Ieri")
    else -> giornoDellaSettimana(secondiARoma(g, 12, 0)).replaceFirstChar { it.uppercase() }
}
