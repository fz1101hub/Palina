package it.palinaroma.dati

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

/*
 * La mappa dal vivo intorno a te: tutti i bus e i tram col GPS nel pezzo di mappa che si
 * guarda, non solo quelli di una linea. Si puo' spegnere: allora in Home non compare.
 */

/** Un mezzo sulla mappa. */
data class MezzoVicino(
    val id: String,
    val lineaId: String,
    val linea: String,
    /** La direzione da aprire toccando la linea (-1 se non si sa). */
    val direzione: Int,
    val lat: Double,
    val lon: Double,
    /** In gradi da nord, -1 se non si sa. */
    val rotta: Double,
    val colore: Long,
    val tram: Boolean,
    /** "64 · verso Termini". */
    val titolo: String,
    /** "a 320 m da te · rilevata 20 secondi fa · quasi pieno". */
    val sotto: String,
    /** La posizione ha piu' di tre minuti: piu' chiaro sulla mappa. */
    val vecchio: Boolean,
    val perVoce: String,
)

data class StatoMezziVicini(
    val mezzi: List<MezzoVicino>,
    /** "23 mezzi in questa zona · aggiornato alle 18:41". */
    val testo: String,
    /** Le linee presenti, per il filtro: le piu' numerose prima. */
    val linee: List<String>,
)

object TestiMezziVicini {
    val TITOLO: String get() = tx("Mezzi intorno a te")
    val BREVE: String get() = tx("Mappa dal vivo")
    val INTERRUTTORE: String get() = tx("Mappa dal vivo in Home")
    val SPIEGAZIONE: String get() = tx("I bus e i tram col GPS che si muovono intorno a te, su una mappa. Usa la rete solo mentre la guardi. Metro e treni non hanno il GPS.")
    val TUTTE: String get() = tx("Tutte le linee")
    val APRI: String get() = tx("Apri la linea")
}

/** Al massimo quanti sulla mappa: oltre non si distinguono piu' (e il telefono rallenta). */
private const val MASSIMO_MEZZI = 150

/** Oltre quindici minuti il GPS e' spento: il mezzo non e' piu' li'. */
private const val MEZZO_PERSO_S = 15 * 60L

private const val MEZZO_VECCHIO_S = 180L

private const val COLORE_TRAM = 0xFF00695CL

/** Il pezzo di mappa che si vede, dagli angoli. */
class Riquadro(val latSu: Double, val lonSinistra: Double, val latGiu: Double, val lonDestra: Double) {
    val centro: Punto get() = Punto((latSu + latGiu) / 2, (lonSinistra + lonDestra) / 2)
    fun contiene(lat: Double, lon: Double): Boolean = lat in latGiu..latSu && lon in lonSinistra..lonDestra
}

/** I mezzi di [mezzi] dentro [riquadro], dal piu' vicino al centro. [qui] null se la posizione non si sa. */
fun mezziVicini(mezzi: List<MezzoRT>, orario: Orario, riquadro: Riquadro, qui: Punto?, soloLinea: String?, adesso: Long): StatoMezziVicini {
    val centro = riquadro.centro
    val dentro = mezzi
        .filter { it.lineaId.isNotEmpty() && (it.lat != 0.0 || it.lon != 0.0) && (it.rilevato == 0L || adesso - it.rilevato < MEZZO_PERSO_S) }
        .filter { riquadro.contiene(it.lat, it.lon) }
        .sortedBy { metriVicini(centro.lat, centro.lon, it.lat, it.lon) }
    val corse = orario.corse(dentro.map { it.corsaId }.filter { it.isNotEmpty() })
    val percorsi = HashMap<String, List<Percorso>>()
    val voci = dentro.mapNotNull { m ->
        val corsa = corse[m.corsaId]
        val linea = orario.linea(m.lineaId) ?: corsa?.let { orario.linea(it.lineaId) } ?: return@mapNotNull null
        val direzione = corsa?.direzione ?: m.direzione
        val capolinea = corsa?.capolinea?.takeIf { it.isNotEmpty() }
            ?: percorsi.getOrPut(linea.id) { orario.percorsi(linea.id) }.firstOrNull { it.direzione == direzione }?.capolinea.orEmpty()
        val tram = linea.tipo == 0
        val titolo = (if (tram) tx("Tram") + " " else "") + linea.nome + if (capolinea.isEmpty()) "" else " · " + tx("verso {0}", capolinea)
        val sotto = listOfNotNull(
            qui?.let { tx("a {0} da te", testoMetri(distanzaMetri(it.lat, it.lon, m.lat, m.lon))) },
            etaRilevamento(m.rilevato, adesso)?.let { tx("rilevata {0}", it) },
            testoAffollamento(m.affollamento),
        ).joinToString(" · ")
        MezzoVicino(
            id = m.lineaId + "|" + m.etichetta.ifEmpty { m.corsaId }, lineaId = linea.id, linea = linea.nome, direzione = direzione ?: -1,
            lat = m.lat, lon = m.lon, rotta = m.rotta?.toDouble() ?: -1.0,
            // nell'orario di Roma bus e tram non hanno un colore: i tram si distinguono dai bus
            colore = leggiColore(linea.colore)?.let { it.toLong() and 0xFFFFFFFFL } ?: if (tram) COLORE_TRAM else coloreReteArgb(linea.id), tram = tram,
            titolo = titolo, sotto = sotto, vecchio = m.rilevato > 0 && adesso - m.rilevato > MEZZO_VECCHIO_S, perVoce = "$titolo. $sotto.",
        )
    }.distinctBy { it.id }
    val linee = voci.groupingBy { it.linea }.eachCount().entries.sortedWith(compareBy({ -it.value }, { it.key })).map { it.key }
    val scelti = if (soloLinea == null) voci else voci.filter { it.linea == soloLinea }
    return StatoMezziVicini(scelti.take(MASSIMO_MEZZI), if (scelti.size > MASSIMO_MEZZI) tx("I {0} mezzi più vicini al centro della mappa", MASSIMO_MEZZI) else "", linee)
}

/** La mappa dal vivo: legge i mezzi (Roma Mobilita', BusOne per Cotral) e li tiene, cosi' spostando la mappa rispondono subito. */
class MotoreMezzi(private val orario: Orario) {
    private var letti: List<MezzoRT> = emptyList()
    private var alle = 0L
    private var ferma = false
    private var errore = false

    /** Da chiamare ogni 15 secondi mentre la mappa si vede. */
    suspend fun aggiorna(): Boolean = withContext(Dispatchers.Main) {
        try {
            val nuovi = coroutineScope {
                val cotral = async { seRispondono { BusOne.mezzi() } }
                val corse = async { seRispondono { TempoReale.utili(TempoReale.corse()).orEmpty() } }
                val roma = TempoReale.mezzi()
                val completi = withContext(Dispatchers.Default) { completaMezzi(roma, corse.await()) }
                ferma = roma.isEmpty()
                completi + cotral.await()
            }
            letti = nuovi
            alle = adessoMs()
            errore = false
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            errore = true
        }
        !errore
    }

    /** Quelli da disegnare nel pezzo di mappa che si vede, dagli angoli; [linea] vuota: tutte. */
    suspend fun visibili(
        latSu: Double, lonSinistra: Double, latGiu: Double, lonDestra: Double, quiLat: Double, quiLon: Double, linea: String,
    ): StatoMezziVicini = withContext(dispatcherDati) {
        val adesso = adessoMs() / 1000
        val s = try {
            mezziVicini(letti, orario, Riquadro(latSu, lonSinistra, latGiu, lonDestra), if (quiLat.isNaN()) null else Punto(quiLat, quiLon), linea.ifEmpty { null }, adesso)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            StatoMezziVicini(emptyList(), "", emptyList())
        }
        val ora = if (alle > 0) " · " + tx("aggiornato alle {0}", oraARoma(alle)) else ""
        s.copy(
            testo = when {
                errore && letti.isEmpty() -> tx("Non riesco a leggere le posizioni dei mezzi: controlla la connessione.")
                alle == 0L -> tx("Cerco i mezzi…")
                ferma && s.mezzi.isEmpty() -> tx("Adesso Roma Mobilità non pubblica le posizioni dei mezzi.")
                s.mezzi.isEmpty() -> tx("Nessun mezzo col GPS in questa zona.") + ora
                s.testo.isNotEmpty() -> s.testo + ora
                else -> txn("{0} mezzo in questa zona", "{0} mezzi in questa zona", s.mezzi.size) + ora
            },
        )
    }

    private suspend fun <T> seRispondono(leggi: suspend () -> List<T>): List<T> = try {
        leggi()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        emptyList()
    }
}
