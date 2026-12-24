package it.palinaroma.dati

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

/*
 * "Partenze": l'orario programmato di tutte le partenze di una linea dal suo
 * capolinea in un giorno (dalle 3 alle 3 del giorno dopo, cosi' ci sono anche le
 * corse dopo mezzanotte), come la tabella appesa alla palina: per ogni ora i
 * minuti. Le partenze sono quelle di Transitous alla prima fermata del percorso,
 * della linea e della direzione scelte. Uguale su Android, iPhone e web.
 */

/** I minuti di una partenza ("05"), se e' gia' passata e se e' la prossima. */
data class MinutoPartenza(val minuti: String, val passata: Boolean, val prossima: Boolean)

/** Una riga della tabella: l'ora ("06") e i minuti delle partenze. */
data class OraPartenze(val ora: String, val minuti: List<MinutoPartenza>, val perVoce: String)

/** La schermata delle partenze di una linea dal capolinea. */
data class SchedaPartenze(
    /** "Partenze · 64", "Partenze · Metro A". */
    val titolo: String,
    /** "Da Termini verso Stazione S. Pietro". */
    val percorso: String,
    /** "Oggi, sabato 5 dicembre" o "Domani, ...". */
    val giorno: String,
    val ore: List<OraPartenze>,
    /** "112 partenze · prima 5:30, ultima 0:15", o null. */
    val riepilogo: String?,
    /** "Orari programmati: con il traffico i bus possono partire più tardi.". */
    val nota: String,
    /** Nessuna partenza, percorso sconosciuto o rete assente. */
    val messaggio: String?,
    val riprova: Boolean,
    /** L'altra direzione della linea, se c'e' (per "Cambia direzione"). */
    val altraDirezione: Int?,
    /** Gli istanti (ms) di tutte le partenze, per rifare [ore] mentre la schermata resta aperta. */
    val orari: List<Long> = emptyList(),
) {
    /** La stessa tabella con le partenze passate e la prossima di [adessoMs]. */
    fun aggiornata(adessoMs: Long): SchedaPartenze = if (orari.isEmpty()) this else copy(ore = tabellaPartenze(orari, adessoMs))
}

object TestiPartenze {
    val PARTENZE: String get() = tx("Partenze")
    val DAL_CAPOLINEA: String get() = tx("Partenze dal capolinea")
    val OGGI: String get() = tx("Oggi")
    val DOMANI: String get() = tx("Domani")
    val CAMBIA_DIREZIONE: String get() = tx("Cambia direzione")
    val CARICO: String get() = tx("Leggo l'orario…")
    val NOTA: String get() = tx("Orari programmati dal capolinea: con il traffico i mezzi possono partire o passare più tardi.")
}

/** L'istante in cui comincia la giornata del servizio (le 3 di notte) di oggi o domani. */
fun inizioGiornata(adessoMs: Long, domani: Boolean): Long {
    // prima delle 3 di notte la giornata e' ancora quella di ieri
    val oggi = if (oraDelGiornoARoma(adessoMs) < 3) giornoARoma(adessoMs - 3 * 3_600_000L) else giornoARoma(adessoMs)
    return secondiARoma(oggi, 3, 0, giorniDopo = if (domani) 1 else 0) * 1000
}

/** Le 3 di notte del giorno dopo quello che comincia a [inizio]. */
fun fineGiornata(inizio: Long): Long = secondiARoma(giornoARoma(inizio), 3, 0, giorniDopo = 1) * 1000

/** Transitous da' al massimo 12 ore di partenze per volta. */
private const val MASSIMO_PER_VOLTA_MS = 12 * 3_600_000L

/** La tabella: per ogni ora (nell'ordine del giorno, anche dopo mezzanotte) i minuti delle partenze. */
fun tabellaPartenze(orari: List<Long>, adessoMs: Long): List<OraPartenze> {
    val ordinati = orari.distinct().sorted()
    val prossima = ordinati.firstOrNull { it >= adessoMs - 30_000 }
    val ore = LinkedHashMap<String, MutableList<MinutoPartenza>>()
    for (t in ordinati) {
        val (ora, minuti) = oraARoma(t).split(":")
        ore.getOrPut(ora) { ArrayList() } += MinutoPartenza(minuti, passata = t < adessoMs - 30_000, prossima = t == prossima)
    }
    return ore.map { (ora, minuti) ->
        OraPartenze(ora, minuti, tx("Alle {0}: {1}", ora.trimStart('0').ifEmpty { "0" }, minuti.joinToString(", ") { it.minuti }))
    }
}

/** "Oggi, sabato 5 dicembre". */
private fun testoGiorno(inizio: Long, domani: Boolean): String =
    (if (domani) TestiPartenze.DOMANI else TestiPartenze.OGGI) + ", " + giornoLungo(inizio + 12 * 3_600_000L)

/** Le partenze della linea [lineaId] in [direzione] dal capolinea, oggi o [domani]. */
suspend fun partenzeDalCapolinea(
    orario: Orario,
    lineaId: String,
    direzione: Int,
    domani: Boolean,
    adessoMs: Long = adessoMs(),
): SchedaPartenze {
    val (linea, percorso, percorsi) = withContext(dispatcherDati) {
        Triple(orario.linea(lineaId), orario.fermateDelPercorso(lineaId, direzione), orario.percorsi(lineaId))
    }
    val nome = if (lineaId in LineeFerro.TUTTE) nomeLineaPerTe(lineaId, null)
    else linea?.let { nomeLinea(it.nome, it.descrizione, modoDaTipo(it.tipo)) } ?: lineaId
    val titolo = TestiPartenze.PARTENZE + " · " + nome
    val inizio = inizioGiornata(adessoMs, domani)
    // fino alle 3 del giorno dopo: con l'ora legale il giorno ha 23 o 25 ore
    val fine = fineGiornata(inizio)
    val giorno = testoGiorno(inizio, domani)
    val altra = percorsi.map { it.direzione }.firstOrNull { it != direzione }
    val capolinea = percorso.firstOrNull()
        ?: return SchedaPartenze(titolo, "", giorno, emptyList(), null, TestiPartenze.NOTA, tx("Il percorso di questa linea non è nell'orario."), false, altra)
    val verso = percorsi.firstOrNull { it.direzione == direzione }?.capolinea?.takeIf { it.isNotBlank() } ?: percorso.last().nome
    val testoPercorso = tx("Da {0} verso {1}", capolinea.nome, verso)
    val partenze = try {
        coroutineScope {
            // Transitous da' al massimo 12 ore per volta
            generateSequence(inizio) { it + MASSIMO_PER_VOLTA_MS }.takeWhile { it < fine }.toList().map { da ->
                async { Transitous.partenzeFinoA(capolinea.id, capolinea.lat, capolinea.lon, da, minOf(da + MASSIMO_PER_VOLTA_MS, fine)) }
            }.awaitAll().flatten()
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        return SchedaPartenze(
            titolo, testoPercorso, giorno, emptyList(), null, TestiPartenze.NOTA,
            tx("Non riesco a leggere le partenze: controlla la connessione e riprova."), true, altra,
        )
    }
    val orari = withContext(dispatcherDati) { orariDellaLinea(partenze, orario, lineaId, linea?.nome, direzione) }
        .filter { it in inizio until fine }
        .distinct()
        .sorted()
    if (orari.isEmpty()) {
        return SchedaPartenze(
            titolo, testoPercorso, giorno, emptyList(), null, TestiPartenze.NOTA,
            if (domani) tx("Nessuna partenza domani da questo capolinea.") else tx("Nessuna partenza oggi da questo capolinea."), false, altra,
        )
    }
    val riepilogo = txn("{0} partenza", "{0} partenze", orari.size) + " · " +
        tx("prima {0}, ultima {1}", oraARoma(orari.first()), oraARoma(orari.last()))
    return SchedaPartenze(titolo, testoPercorso, giorno, tabellaPartenze(orari, adessoMs), riepilogo, TestiPartenze.NOTA, null, false, altra, orari)
}

/**
 * Gli orari programmati (ms) delle partenze della linea [lineaId] in [direzione]:
 * la corsa dell'orario se c'e' (linea e direzione sicure), se no la linea e la
 * direzione dette da Transitous.
 */
fun orariDellaLinea(partenze: List<PartenzaTransitous>, orario: Orario?, lineaId: String, nomeLinea: String?, direzione: Int): List<Long> {
    val candidati = partenze.associateWith { candidatiCorsa(it.corsaId) }
    val info = orario?.corse(candidati.values.flatten()).orEmpty()
    return partenze.filter { p ->
        if (p.cancellata) return@filter false
        val corsa = candidati.getValue(p).firstNotNullOfOrNull { info[it] }
        if (corsa != null) {
            corsa.lineaId == lineaId && corsa.direzione == direzione
        } else {
            val stessa = candidatiLinea(p.lineaId).any { it == lineaId } ||
                (nomeLinea != null && p.linea.equals(nomeLinea, ignoreCase = true))
            stessa && (p.direzione == null || p.direzione == direzione)
        }
    }.map { it.previsto }
}
