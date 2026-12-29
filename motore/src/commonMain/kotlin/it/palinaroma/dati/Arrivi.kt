package it.palinaroma.dati

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

/** I passaggi delle fermate mostrate (Home dell'app), e di quando sono. */
data class ArriviFermate(
    val perFermata: Map<String, List<Arrivo>> = emptyMap(),
    val aggiornatoAlle: Long = 0L,
    val errore: Boolean = false,
    /** Il feed di Roma Mobilita' si legge ma non ha nessuna corsa (o e' fermo). */
    val romaFerma: Boolean = false,
    /** Le fermate di cui non si riesce a leggere l'orario (Transitous e ASTRAL non rispondono): un elenco vuoto non vuol dire "non passa niente". */
    val senzaOrario: Set<String> = emptySet(),
)

private suspend fun <T> seNonFallisce(blocco: suspend () -> T): T? =
    try {
        blocco()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

/** Le fonti di una fermata che non si chiede piu' valgono ancora 3 minuti (poi il tempo reale e' vecchio). */
private const val FONTI_VALIDE_MS = 180_000L

/**
 * Tiene i passaggi di un gruppo di fermate, da chiedere ogni 30 secondi. Per
 * tutte: il feed in tempo reale di Roma Mobilita' (uno solo per tutta la citta').
 * Per le [complete] anche gli orari di Transitous o di ASTRAL, al massimo una
 * volta al minuto per fermata. Lo usano la Home di Android e quella dell'iPhone.
 */
class CaricatoreArrivi {
    /** Le fonti lette per fermata (orario di Transitous o ASTRAL), con l'ora della lettura. */
    private val fonti = HashMap<String, Pair<Long, FontiFermata>>()

    /** Quando si e' provato a leggere una fermata (anche senza riuscirci): si riprova dopo un minuto. */
    private val tentativi = HashMap<String, Long>()

    suspend fun aggiorna(
        orario: Orario,
        complete: List<Fermata>,
        soloTempoReale: List<String>,
        precedente: ArriviFermate,
    ): ArriviFermate {
        val idComplete = complete.map { it.id }
        val adessoMs = adessoMs()
        // i bus Cotral col GPS servono solo se c'e' una fermata Cotral
        val conCotral = (idComplete + soloTempoReale).any { Rete.di(it) == Rete.COTRAL }
        // nel browser il feed di Roma Mobilita' non si legge: non e' un errore di rete
        val romaLeggibile = Collegamento.http.puoLeggere(TempoReale.URL_CORSE)
        // per le stazioni di scambio (Metromare e Metro B...) le fonti di ogni loro fermata
        val daCaricare = withContext(dispatcherDati) {
            complete.flatMap { f ->
                val membri = orario.stazioneUnita(f.id)
                if (membri.size == 1) listOf(f) else orario.fermate(membri).values.toList()
            }.distinctBy { it.id }
        }
        val (corse, mezzi, lette) = coroutineScope {
            val c = async { if (romaLeggibile) seNonFallisce { TempoReale.corse() } else null }
            val m = async { if (romaLeggibile) seNonFallisce { TempoReale.mezzi() } else null }
            val mc = async { if (conCotral) seNonFallisce { BusOne.mezzi() } else null }
            // ogni lettura restituisce il suo risultato: la mappa si scrive dopo, da qui solo
            val nuove = daCaricare
                .filter { f -> (tentativi[f.id] ?: 0L).let { adessoMs - it > 60_000 } }
                .map { f -> async { f.id to caricaFonti(f, orario, adessoMs) } }
                .awaitAll()
            // i codici Cotral hanno il prefisso "C:": non si confondono con quelli di Roma
            Triple(c.await(), m.await().orEmpty() + mc.await().orEmpty(), nuove)
        }
        for ((id, f) in lette) {
            tentativi[id] = adessoMs
            if (!f.vuote) fonti[id] = adessoMs to f
        }
        val caricate = daCaricare.map { it.id }.toSet()
        // le fermate che non si leggono piu' (uscite dalle complete) non tengono fonti vecchie
        fonti.entries.removeAll { (id, letta) -> id !in caricate && adessoMs - letta.first > FONTI_VALIDE_MS }
        tentativi.keys.retainAll { it in caricate }
        val fresche = lette.any { !it.second.vuote }
        val recenti = daCaricare.filter { f -> fonti[f.id]?.let { adessoMs - it.first in 0..FONTI_VALIDE_MS } == true }.map { it.id }.toSet()
        // questa volta si e' chiesto qualcosa e non ha risposto nessuno
        if (corse == null && !fresche && (lette.isNotEmpty() || (romaLeggibile && daCaricare.isEmpty()))) {
            // senza rete restano i tempi gia' letti, che si consumano da soli
            return precedente.copy(errore = true)
        }
        // nei giri senza letture nuove (le fermate si rileggono ogni minuto) vale quello che si e' visto
        // l'ultima volta: l'avviso non compare e scompare ogni 30 secondi
        if (lette.isEmpty() && corse == null && precedente.errore) return precedente
        val ids = (idComplete + soloTempoReale).distinct()
        val adesso = adessoMs() / 1000
        // una fotografia delle fonti: il calcolo va su un altro thread, la mappa resta qui
        val fontiOra = HashMap(fonti)
        val calcolati = withContext(dispatcherDati) {
            ids.associateWith { id ->
                // il tempo reale di Roma Mobilita' vale solo per le sue fermate (lo filtra arriviStazione)
                val membri = orario.stazioneUnita(id)
                val dalleFonti = membri.associateWith { m ->
                    val letta = fontiOra[m] ?: return@associateWith null
                    when {
                        adessoMs - letta.first <= FONTI_VALIDE_MS -> letta.second
                        // da tre minuti non risponde: dell'ultima lettura resta buono l'orario, non il tempo reale
                        m in caricate -> letta.second.soloOrario()
                        else -> null
                    }
                }
                arriviStazione(membri, orario, TempoReale.utili(corse), mezzi, dalleFonti, adesso)
            }
        }
        return ArriviFermate(
            calcolati, adessoMs(), errore = false, romaFerma = TempoReale.fermo(corse),
            senzaOrario = idComplete.filter { id -> orario.stazioneUnita(id).none { it in recenti } }.toSet(),
        )
    }
}
