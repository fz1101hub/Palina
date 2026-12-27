package it.palinaroma.dati

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.isoDayNumber

/*
 * "Auto più metro": in macchina fino a un parcheggio di scambio, poi con i mezzi. I parcheggi
 * sono quelli di scambio di Roma (posizioni da OpenStreetMap, licenza ODbL): Transitous da
 * solo manderebbe in macchina fino in centro. Il tempo in auto e' quello delle strade vuote:
 * nelle ore di punta si allunga di una stima, e si dice.
 */

/** Un parcheggio di scambio; [linee]: cosa si prende li' ("Metro A"). [posti] 0 se non si sanno. */
data class Parcheggio(val nome: String, val lat: Double, val lon: Double, val linee: String, val posti: Int)

val PARCHEGGI_DI_SCAMBIO: List<Parcheggio> = listOf(
    Parcheggio("Anagnina", 41.84427, 12.58665, "Metro A", 1900),
    Parcheggio("Cinecittà", 41.84932, 12.57317, "Metro A", 592),
    Parcheggio("Arco di Travertino", 41.86656, 12.53645, "Metro A", 986),
    Parcheggio("Battistini", 41.90751, 12.41876, "Metro A", 177),
    Parcheggio("Cipro", 41.90662, 12.44785, "Metro A", 282),
    Parcheggio("Laurentina", 41.82607, 12.48119, "Metro B", 1268),
    Parcheggio("Magliana", 41.83800, 12.46272, "Metro B, Metromare", 962),
    Parcheggio("Santa Maria del Soccorso", 41.91458, 12.55800, "Metro B", 575),
    Parcheggio("Ponte Mammolo", 41.92012, 12.56291, "Metro B", 1317),
    Parcheggio("Rebibbia", 41.92656, 12.57322, "Metro B", 465),
    Parcheggio("Annibaliano", 41.92346, 12.51541, "Metro B1", 262),
    Parcheggio("Conca d'Oro", 41.93939, 12.52862, "Metro B1", 198),
    Parcheggio("Jonio", 41.94734, 12.52753, "Metro B1", 252),
    Parcheggio("Giardinetti", 41.86467, 12.60910, "Metro C", 0),
    Parcheggio("Torrenova", 41.86324, 12.61788, "Metro C", 0),
    Parcheggio("Grotte Celoni", 41.86154, 12.64497, "Metro C", 532),
    Parcheggio("Fontana Candida", 41.86547, 12.65877, "Metro C", 383),
    Parcheggio("Monte Compatri-Pantano", 41.86600, 12.70780, "Metro C", 0),
    Parcheggio("Vitinia", 41.79576, 12.40467, "Metromare", 150),
    Parcheggio("Saxa Rubra", 41.97560, 12.49562, "Roma Nord", 499),
    Parcheggio("Labaro", 41.98808, 12.49494, "Roma Nord", 209),
    Parcheggio("La Celsa", 41.99665, 12.49709, "Roma Nord", 125),
    Parcheggio("Montebello", 42.01078, 12.48999, "Roma Nord", 350),
    Parcheggio("Nuovo Salario", 41.95528, 12.51146, "FL1", 222),
    Parcheggio("Nomentana", 41.93423, 12.52346, "FL1", 105),
    Parcheggio("Villa Bonelli", 41.84726, 12.45555, "FL1", 329),
    Parcheggio("La Storta", 42.00306, 12.37949, "FL3", 489),
    Parcheggio("La Giustiniana", 41.98533, 12.40452, "FL3", 236),
    Parcheggio("Ipogeo degli Ottavi", 41.96851, 12.40797, "FL3", 0),
)

/** Una proposta: in auto fino al parcheggio, poi [mezzi]. */
data class ViaggioAuto(
    val parcheggio: Parcheggio,
    /** "Laurentina · Metro B". */
    val titolo: String,
    /** "Parti alle 8:05, arrivi alle 8:58". */
    val quando: String,
    /** "Auto 24 min circa · Metro B · 53 min in tutto". */
    val testo: String,
    /** "1268 posti". */
    val posti: String,
    val partenza: Long,
    val arrivo: Long,
    /** Quando si sale sul primo mezzo al parcheggio: per aprire quel tragitto. */
    val partenzaMezzi: Long,
    val minutiAuto: Int,
    /** Il navigatore del telefono fino al parcheggio. */
    val lat: Double,
    val lon: Double,
    val perVoce: String,
)

/** [soloMezzi]: lo stesso viaggio senza auto ("Solo con i mezzi: 1 h 12 min"), se si sa. */
data class EsitoAuto(
    val viaggi: List<ViaggioAuto>,
    val soloMezzi: String?,
    val messaggio: String?,
    /** Senza auto si fa prima: [soloMezzi] va in cima. */
    val meglioSenza: Boolean = false,
    /** La domenica ecologica di quel giorno, la ZTL dov'e' l'arrivo. */
    val avvisi: List<String> = emptyList(),
)

object TestiAuto {
    val TITOLO: String get() = tx("Auto più metro")
    val SPIEGAZIONE: String get() = tx("In macchina fino a un parcheggio di scambio, poi con i mezzi.")
    val NOTA: String get() = tx("Il tempo in auto è una stima: Palina non conosce il traffico. Posti liberi, orari e tariffe dei parcheggi li dice ATAC. Posizioni: © OpenStreetMap.")
    val NAVIGA: String get() = tx("Guidami in auto")
    val MEZZI: String get() = tx("Dal parcheggio")
}

/** Parcheggiare e arrivare al binario. */
private const val PARCHEGGIARE_S = 6 * 60

/** Quanti parcheggi si provano davvero (ognuno e' una ricerca). */
private const val QUANTI_PARCHEGGI = 3

/** Un parcheggio a due passi dall'arrivo non e' "di scambio": si e' gia' attraversata la citta' in macchina. */
private const val TROPPO_VICINO_ALL_ARRIVO = 2_500.0

/** Le strade vuote non esistono: di quanto si allunga il tempo in auto a [ms]. */
fun fattoreTraffico(ms: Long): Double {
    val g = giornoARoma(ms)
    val ora = oraDelGiornoARoma(ms)
    val feriale = g.dayOfWeek.isoDayNumber <= 5 && tipoGiorno(g) != "D"
    return when {
        ora < 7 || ora >= 21 -> 1.1
        feriale && (ora in 7..9 || ora in 17..19) -> 1.6
        feriale -> 1.35
        else -> 1.2
    }
}

/**
 * I parcheggi da provare da [da] a [a], dal piu' promettente: [auto] i secondi in macchina
 * (strade vuote) per ognuno di [parcheggi]; il resto coi mezzi si stima dalla distanza.
 */
fun parcheggiDaProvare(da: Punto, a: Punto, parcheggi: List<Parcheggio>, auto: List<Int?>, fattore: Double, quanti: Int = QUANTI_PARCHEGGI): List<Pair<Parcheggio, Int>> {
    val diretto = metriVicini(da.lat, da.lon, a.lat, a.lon)
    return parcheggi.zip(auto).mapNotNull { (p, s) ->
        val resto = metriVicini(p.lat, p.lon, a.lat, a.lon)
        if (s == null || resto < TROPPO_VICINO_ALL_ARRIVO || resto > diretto * 1.05) return@mapNotNull null
        val auto1 = (s * fattore).toInt()
        // sulla metro circa 25 km/h con le fermate, in linea d'aria; la ferrovia passa piu' di rado
        val attesa = if (p.linee.startsWith("Metro ")) 5 * 60 else 12 * 60
        Triple(p, auto1, auto1 + PARCHEGGIARE_S + attesa + (resto / 6.2).toInt())
    }.sortedBy { it.third }.take(quanti).map { it.first to it.second }
}

/** "Auto più metro" da [da] a [a]; [istante] null: adesso; [arrivaEntro]: e' l'arrivo. */
suspend fun autoPiuMetro(da: Luogo, a: Luogo, istante: Long?, arrivaEntro: Boolean, orario: Orario?): EsitoAuto {
    if (!da.haCoordinate || !a.haCoordinate) return EsitoAuto(emptyList(), null, tx("Non riesco a leggere la tua posizione: attiva la localizzazione e riprova."))
    val quando = istante ?: adessoMs()
    if (metriVicini(da.lat, da.lon, a.lat, a.lon) < 4_000) return EsitoAuto(emptyList(), null, tx("È troppo vicino: prendere l'auto fino a un parcheggio non conviene."))
    return try {
        val qui = Punto(da.lat, da.lon)
        val auto = Transitous.secondiInAuto(qui, PARCHEGGI_DI_SCAMBIO.map { Punto(it.lat, it.lon) })
        val fattore = fattoreTraffico(quando)
        val scelti = parcheggiDaProvare(qui, Punto(a.lat, a.lon), PARCHEGGI_DI_SCAMBIO, auto, fattore)
        if (scelti.isEmpty()) return EsitoAuto(emptyList(), null, tx("Non c'è un parcheggio di scambio comodo per questo viaggio."))
        coroutineScope {
            val ztl = async { withTimeoutOrNull(8_000) { Ztl.situazione() } }
            val solo = async { migliore(cercaTragitti(da, a, istante, arrivaEntro, orario), quando, arrivaEntro) }
            val viaggi = scelti.map { (p, secondi) ->
                async {
                    val prima = secondi + PARCHEGGIARE_S
                    val dal = Luogo(p.nome, "", p.lat, p.lon, TipoLuogo.LUOGO)
                    val r = cercaTragitti(dal, a, if (arrivaEntro) istante else quando + prima * 1000L, arrivaEntro, orario)
                    // per "arriva entro" si deve poter ancora partire
                    migliore(r, if (arrivaEntro) quando else quando + prima * 1000L, arrivaEntro)?.let { viaggioAuto(p, secondi, it) }?.takeIf { it.partenza >= adessoMs() - 60_000 }
                }
            }.awaitAll().filterNotNull()
            val ordinati = daProporre(viaggi, arrivaEntro)
            val coiMezzi = solo.await()
            val traffico = ztl.await()
            val arriva = ordinati.firstOrNull()?.arrivo ?: quando
            val avvisi = if (traffico == null) emptyList() else listOfNotNull(
                bloccoPerIlViaggio(traffico.blocchi, ordinati.firstOrNull()?.partenza ?: quando),
                ztlAllArrivo(traffico.orari, a.lat, a.lon, arriva),
            )
            val meglioSenza = coiMezzi != null && ordinati.isNotEmpty() && (if (arrivaEntro) coiMezzi.partenza >= ordinati.first().partenza else coiMezzi.arrivo <= ordinati.first().arrivo)
            EsitoAuto(
                ordinati,
                coiMezzi?.let {
                    val durata = testoDurata(((it.arrivo - it.partenza) / 1000).toInt())
                    if (meglioSenza) tx("Senza auto fai prima: {0}, arrivi alle {1}.", durata, oraARoma(it.arrivo)) else tx("Solo con i mezzi: {0}, arrivi alle {1}.", durata, oraARoma(it.arrivo))
                },
                if (ordinati.isEmpty()) tx("Non trovo un viaggio comodo passando da un parcheggio di scambio a quest'ora.") else null,
                meglioSenza,
                avvisi,
            )
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        EsitoAuto(emptyList(), null, tx("Per «Auto più metro» serve la rete: controlla la connessione e riprova."))
    }
}

/** Dal migliore; quelli che arrivano (o fanno partire) mezz'ora peggio non sono una proposta. */
fun daProporre(viaggi: List<ViaggioAuto>, arrivaEntro: Boolean): List<ViaggioAuto> {
    if (viaggi.isEmpty()) return emptyList()
    return if (arrivaEntro) {
        val ultimo = viaggi.maxOf { it.partenza }
        viaggi.filter { ultimo - it.partenza <= PEGGIO_MS }.sortedByDescending { it.partenza }
    } else {
        val primo = viaggi.minOf { it.arrivo }
        viaggi.filter { it.arrivo - primo <= PEGGIO_MS }.sortedBy { it.arrivo }
    }
}

private const val PEGGIO_MS = 30 * 60_000L

private fun migliore(r: EsitoRicercaTragitti, quando: Long, arrivaEntro: Boolean): Tragitto? =
    if (arrivaEntro) r.tragitti.filter { it.arrivo <= quando + 60_000 }.maxByOrNull { it.partenza } else r.tragitti.filter { it.partenza >= quando - 60_000 }.minByOrNull { it.arrivo }

fun viaggioAuto(p: Parcheggio, secondi: Int, t: Tragitto): ViaggioAuto {
    val parte = t.partenza - (secondi + PARCHEGGIARE_S) * 1000L
    val minuti = maxOf(1, (secondi + 30) / 60)
    val mezzi = t.mezzi.joinToString(" → ") { it.linea.ifEmpty { it.nomeMezzo } }.ifEmpty { tx("A piedi") }
    val titolo = p.nome + " · " + p.linee
    val quando = tx("Parti alle {0}, arrivi alle {1}", oraARoma(parte), oraARoma(t.arrivo))
    val testo = listOf(tx("auto {0} min circa", minuti), mezzi, tx("{0} in tutto", testoDurata(((t.arrivo - parte) / 1000).toInt()))).joinToString(" · ")
    return ViaggioAuto(
        p, titolo, quando, testo, if (p.posti > 0) tx("{0} posti", p.posti) else "", parte, t.arrivo, t.partenza, minuti, p.lat, p.lon,
        "$titolo. $quando. $testo.",
    )
}

/** La partenza del tragitto dal parcheggio, da aprire nella schermata dei tragitti. */
fun luogoParcheggio(p: Parcheggio): Luogo = Luogo(tx("Parcheggio {0}", p.nome), p.linee, p.lat, p.lon, TipoLuogo.LUOGO)
