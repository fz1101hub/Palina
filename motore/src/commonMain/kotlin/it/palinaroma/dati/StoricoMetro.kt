package it.palinaroma.dati

import kotlinx.coroutines.CancellationException
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.minus
import kotlinx.datetime.number

/*
 * Quante volte si e' fermata una linea nell'ultimo mese, e in quanto tempo e'
 * ripartita: dalle notizie di Roma Mobilita'. La stessa notizia nasce "Metro A,
 * chiusa stazione Re di Roma" e finisce "Metro A, riaperta stazione Re di Roma":
 * il titolo cambia, l'indirizzo no, e le due ore dicono quanto e' durata.
 */

/** Una volta che la linea si e' fermata o una stazione ha chiuso. */
data class StopLinea(
    /** Secondi. */
    val quando: Long,
    val stazione: Boolean,
    val titolo: String,
    /** Minuti, o null se non si sa. */
    val durata: Int?,
    val url: String,
    /** Lavori annunciati prima: conta il giorno, non l'ora. */
    val programmata: Boolean = false,
) {
    /** "16/11 alle 11:18 · dopo 15 min". */
    val sotto: String
        get() {
            val ms = quando * 1000
            val g = giornoARoma(ms)
            if (programmata) return "${g.day}/${g.month.number} · " + tx("programmata")
            return tx("{0} alle {1}", "${g.day}/${g.month.number}", oraARoma(ms)) + (durata?.let { " · " + tx("dopo {0}", testoDurata(it * 60)) } ?: "")
        }
}

/** Per la schermata di una linea: "Ultimi 30 giorni: 4 interruzioni e 9 stazioni chiuse. Di solito riprende in 35 min." */
data class StoricoLinea(val testo: String, val stop: List<StopLinea>)

private const val GIORNI_STORICO = 30

/** "metro-a-chiusa-stazione-re-di-roma" -> "Metro A, chiusa stazione re di roma": le lettere delle linee maiuscole, come nei titoli. */
private fun titoloDalloSlug(url: String): String =
    url.trimEnd('/').substringAfterLast('/').replace(Regex("-\\d$"), "").replace('-', ' ')
        .replace(Regex("\\b(metro ?|linea )(a|b1|b|c)\\b")) { it.groupValues[1].trim() + " " + it.groupValues[2].uppercase() + "," }

/** Le volte che [lineaId] si e' fermata, dalle notizie, le piu' recenti prima. */
fun stopDellaLinea(notizie: List<NotiziaMobilita>, lineaId: String, adessoMs: Long): List<StopLinea> {
    val limite = adessoMs / 1000 - GIORNI_STORICO * 86_400L
    val stop = ArrayList<StopLinea>()
    // prima quelle nate come chiusure (si sa quanto sono durate), poi le altre
    val nate = notizie.filter { it.pubblicata >= limite && it.sciopero == null && it.inizio == null && lineaId in it.stati }
        .associateWith { statiDellaNotizia(titoloDalloSlug(it.url), "").values.minByOrNull { s -> s.ordinal } }
    for ((n, nata) in nate.entries.sortedBy { it.value == StatoServizio.REGOLARE || it.value == null }) {
        val finale = n.stati.getValue(lineaId)
        val natoChiuso = nata == StatoServizio.INTERROTTA || nata == StatoServizio.STAZIONE_CHIUSA
        if (!natoChiuso && !(finale == StatoServizio.REGOLARE || n.chiude(lineaId))) continue
        if (finale == StatoServizio.MODIFICATA) continue
        val stazione = if (natoChiuso) nata == StatoServizio.STAZIONE_CHIUSA else if (n.chiude(lineaId)) finale == StatoServizio.STAZIONE_CHIUSA else "stazion" in n.titolo.lowercase() || "fermat" in n.titolo.lowercase()
        // "servizio ripristinato" in una notizia a parte: e' la fine di quella di prima, non un'altra volta
        if (!natoChiuso && stop.any { it.stazione == stazione && n.pubblicata - it.quando in -3600L..12 * 3600L }) continue
        val minuti = ((n.aggiornata - n.pubblicata) / 60).toInt()
        // ripresa, e in giornata: se la notizia e' stata ritoccata dopo giorni la durata non dice niente
        val durata = minuti.takeIf { natoChiuso && finale == StatoServizio.REGOLARE && it in 3..18 * 60 }
        // "sabato-12-dicembre-bus-al-posto-dei-tram", uscita il 10
        val giorno = giorniAnnunciati("", "", n.url, n.pubblicata)?.first?.let { istanteDelGiorno(it) }
        stop += StopLinea(giorno ?: n.pubblicata, stazione, n.titolo, durata.takeIf { giorno == null }, n.url, programmata = giorno != null)
    }
    return stop.sortedByDescending { it.quando }
}

fun storicoLinea(notizie: List<NotiziaMobilita>, lineaId: String, adessoMs: Long): StoricoLinea {
    val stop = stopDellaLinea(notizie, lineaId, adessoMs)
    if (stop.isEmpty()) return StoricoLinea(tx("Ultimi 30 giorni: nessuna interruzione tra le notizie di Roma Mobilità."), stop)
    val linea = stop.count { !it.stazione }
    val stazioni = stop.count { it.stazione }
    val parti = listOfNotNull(
        linea.takeIf { it > 0 }?.let { txn("{0} interruzione", "{0} interruzioni", it) },
        stazioni.takeIf { it > 0 }?.let { txn("{0} stazione chiusa", "{0} stazioni chiuse", it) },
    )
    val durate = stop.mapNotNull { it.durata }.sorted()
    val mediana = if (durate.size >= 3) (durate[durate.size / 2] + durate[(durate.size - 1) / 2]) / 2 else null
    return StoricoLinea(
        tx("Ultimi 30 giorni: {0}.", parti.joinToString(", ")) + (mediana?.let { " " + tx("Di solito riprende in {0}.", testoDurata(it * 60)) } ?: ""),
        stop,
    )
}

/** Le parole con cui cercare le notizie di una linea; null se non ha uno storico. */
private fun parolaDaCercare(lineaId: String): String? = when (lineaId) {
    in LineeFerro.METRO, LineeFerro.METROMARE -> "metro"
    in LineeFerro.ROMA_NORD, LineeFerro.TERMINI_CENTOCELLE -> "ferrovia"
    in LineeFerro.TRAM -> "tram"
    else -> null
}

/** Lo storico dell'ultimo mese di una linea su ferro; null per le altre, senza rete o nel browser senza il ponte. */
suspend fun storicoPerLinea(lineaId: String, adessoMs: Long): StoricoLinea? {
    val parola = parolaDaCercare(lineaId) ?: return null
    val dal = giornoARoma(adessoMs).minus(DatePeriod(days = GIORNI_STORICO))
    return try {
        Infomobilita.cerca(parola, "${dal}T00:00:00")?.let { storicoLinea(it, lineaId, adessoMs) }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
}
