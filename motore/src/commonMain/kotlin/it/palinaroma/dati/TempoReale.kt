package it.palinaroma.dati

import kotlin.concurrent.Volatile

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Un passaggio a una fermata. [tracciato]: il tempo viene dal tempo reale (per
 * Roma una vettura seguita via GPS); altrimenti e' calcolato sull'orario
 * programmato. [gps]: la vettura della corsa e' vista ora dal GPS, e si puo'
 * mostrare sulla mappa. [avviso] per quello che il solo orario non dice (per ora
 * dai treni Cotral: "soppresso", "bus sostitutivo").
 */
data class Passaggio(
    val orario: Long,
    val corsaId: String,
    val tracciato: Boolean,
    val avviso: String? = null,
    val gps: Boolean = false,
    /** La corsa per Transitous, per chiederne tutte le fermate (dettaglio della corsa). */
    val idTransitous: String? = null,
    /** Ritardo in secondi rispetto all'orario, quando la fonte lo dice a parte (ASTRAL). */
    val ritardo: Int? = null,
    /** Quanto e' pieno il mezzo (GTFS-RT occupancy_status), dal suo GPS; null se non si sa. */
    val affollamento: Int? = null,
    /** L'orario e' stimato dalla posizione GPS del mezzo (la fonte non dava una previsione). */
    val stimaGps: Boolean = false,
)

/** Un gruppo di passaggi della stessa linea e direzione a una fermata. */
data class Arrivo(
    val lineaId: String,
    val nomeLinea: String,
    val direzione: Int?,
    val capolinea: String,
    val passaggi: List<Passaggio>,
) {
    val orari: List<Long> get() = passaggi.map { it.orario }
}

/** Il contenuto di un feed e i suoi validatori HTTP, per chiedere poi "e' cambiato?". */
class RispostaFeed(val dati: ByteArray, val etag: String?, val modificato: String?)

/**
 * Un feed tenuto in memoria. Si richiede di nuovo dopo [validitaMs]; se il server
 * risponde che non e' cambiato (304) restano i dati gia' letti, senza riscaricare
 * alcuni MB. La decodifica avviene fuori dal thread dell'interfaccia. Dopo un
 * errore passeggero valgono gli ultimi dati, per al massimo [tolleranzaMs].
 *
 * [scarica] riceve i validatori dell'ultima risposta e restituisce null se il
 * feed non e' cambiato.
 */
class FeedInMemoria<T>(
    private val validitaMs: Long,
    private val tolleranzaMs: Long = 120_000,
    private val orologio: () -> Long = ::adessoMs,
    private val scarica: suspend (etag: String?, modificato: String?) -> RispostaFeed?,
    private val decodifica: (ByteArray) -> List<T>,
) {
    private val mutex = Mutex()
    private var dati: List<T> = emptyList()
    private var caricato = false
    private var quando = 0L
    private var etag: String? = null
    private var modificato: String? = null

    suspend fun ottieni(forza: Boolean = false): List<T> = mutex.withLock {
        val adesso = orologio()
        if (!forza && caricato && adesso - quando in 0..validitaMs) return@withLock dati
        try {
            val risposta = scarica(etag, modificato)
            if (risposta != null) {
                dati = withContext(Dispatchers.Default) { decodifica(risposta.dati) }
                etag = risposta.etag
                modificato = risposta.modificato
            }
            caricato = true
            quando = adesso
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!caricato || adesso - quando !in 0..tolleranzaMs) throw e
        }
        dati
    }
}

/** Feed in tempo reale di Roma Mobilita', con una piccola cache. */
object TempoReale {
    const val URL_CORSE = "https://romamobilita.it/sites/default/files/rome_rtgtfs_trip_updates_feed.pb"
    const val URL_MEZZI = "https://romamobilita.it/sites/default/files/rome_rtgtfs_vehicle_positions_feed.pb"

    /** Quando Roma Mobilita' ha prodotto l'ultimo feed delle corse letto (secondi epoch, 0 se non si sa). */
    @Volatile
    var istanteCorse = 0L
        private set

    private val feedCorse = FeedInMemoria(
        validitaMs = 20_000,
        scarica = { etag, modificato -> scaricaFeed(URL_CORSE, etag, modificato) },
        decodifica = {
            istanteCorse = FeedTempoReale.istante(it)
            FeedTempoReale.corse(it)
        },
    )
    private val feedMezzi = FeedInMemoria(
        validitaMs = 15_000,
        scarica = { etag, modificato -> scaricaFeed(URL_MEZZI, etag, modificato) },
        decodifica = { FeedTempoReale.mezzi(it) },
    )

    suspend fun corse(forza: Boolean = false): List<CorsaRT> = feedCorse.ottieni(forza)

    suspend fun mezzi(forza: Boolean = false): List<MezzoRT> = feedMezzi.ottieni(forza)

    /**
     * Le corse da usare: null se il feed e' vuoto o fermo ([fermo]), cosi' resta l'orario di
     * Transitous. I codici delle corse si ripetono ogni giorno: un feed di ieri nasconderebbe
     * i bus di oggi.
     */
    fun utili(corse: List<CorsaRT>?): List<CorsaRT>? = corse?.takeUnless { fermo(it) }

    /** Vero se il feed delle corse appena letto non dice niente: vedi [senzaTempoReale]. */
    fun fermo(corse: List<CorsaRT>?): Boolean = senzaTempoReale(corse, istanteCorse, adessoMs() / 1000)
}

/**
 * Vero se un feed in tempo reale e' stato letto ma non serve: nessuna corsa in
 * tutta la rete (succede quando chi lo pubblica smette di esportare i dati, anche
 * se il file continua ad aggiornarsi) oppure prodotto piu' di [vecchioDopo]
 * secondi fa. Falso se il feed non si e' potuto leggere ([corse] null): li' e'
 * un problema di rete, che l'app dice a parte.
 */
fun senzaTempoReale(corse: List<CorsaRT>?, istante: Long, adesso: Long, vecchioDopo: Long = 600): Boolean =
    corse != null && (corse.isEmpty() || (istante > 0 && adesso - istante > vecchioDopo))

/**
 * Scarica un feed GTFS-Realtime, chiedendo se e' cambiato dall'ultima volta;
 * null se non e' cambiato (304). [intestazioni] in piu' per chi le chiede (BusOne).
 */
internal suspend fun scaricaFeed(
    url: String,
    etag: String?,
    modificato: String?,
    intestazioni: Map<String, String> = emptyMap(),
): RispostaFeed? {
    val campi = LinkedHashMap<String, String>()
    campi["User-Agent"] = Collegamento.agenteUtente
    campi.putAll(intestazioni)
    if (etag != null) campi["If-None-Match"] = etag
    if (modificato != null) campi["If-Modified-Since"] = modificato
    val risposta = Collegamento.http.richiedi(url, campi, Attesa.MEDIA)
    return when {
        risposta.codice == 304 -> null
        !risposta.riuscita -> throw ErroreRete(tx("Il server ha risposto {0}", risposta.codice))
        else -> RispostaFeed(risposta.corpo, risposta.intestazione("ETag"), risposta.intestazione("Last-Modified"))
    }
}

/** Un passaggio con la sua linea, prima di raggruppare per linea e direzione. */
data class PassaggioLinea(
    val lineaId: String,
    val nomeLinea: String?,
    val direzione: Int?,
    val capolinea: String,
    val passaggio: Passaggio,
)

/**
 * I prossimi passaggi alla fermata secondo il feed in tempo reale di Roma Mobilita',
 * raggruppati per linea e direzione.
 */
fun arriviAllaFermata(
    corse: List<CorsaRT>,
    fermataId: String,
    orario: Orario?,
    adesso: Long,
    orizzonteMinuti: Int = 90,
    tracciate: Set<String> = emptySet(),
): List<Arrivo> = raggruppa(passaggiTempoReale(corse, fermataId, orario, adesso, orizzonteMinuti, tracciate), orario)

/** I passaggi del feed in tempo reale; la direzione e' quella dell'orario, se nota. */
fun passaggiTempoReale(
    corse: List<CorsaRT>,
    fermataId: String,
    orario: Orario?,
    adesso: Long,
    orizzonteMinuti: Int = 90,
    tracciate: Set<String> = emptySet(),
): List<PassaggioLinea> {
    val passaggi = ArrayList<Pair<CorsaRT, Long>>()
    for (corsa in corse) {
        if (corsa.cancellata) continue
        for (f in corsa.fermate) {
            if (f.saltata || !stessoCodice(f.fermataId, fermataId)) continue
            val secondi = f.orario - adesso
            if (secondi in -30..(orizzonteMinuti * 60L)) passaggi.add(corsa to f.orario)
        }
    }
    if (passaggi.isEmpty()) return emptyList()

    val info = orario?.corse(passaggi.map { it.first.corsaId }) ?: emptyMap()
    val lineeFermata = orario?.lineeAllaFermata(fermataId) ?: emptyList()
    return passaggi.map { (corsa, quando) ->
        val dati = info[corsa.corsaId]
        val direzione = dati?.direzione ?: corsa.direzione
        val capolinea = bellaScrittura(corsa.capolinea).ifEmpty { dati?.capolinea ?: "" }.ifEmpty {
            lineeFermata.firstOrNull {
                it.linea.id == corsa.lineaId && (direzione == null || it.direzione == direzione)
            }?.capolinea ?: ""
        }
        val tracciato = corsa.veicolo.isNotEmpty() || (corsa.corsaId.isNotEmpty() && corsa.corsaId in tracciate)
        PassaggioLinea(corsa.lineaId, null, direzione, capolinea, Passaggio(quando, corsa.corsaId, tracciato, gps = tracciato))
    }
}

/** Corsa di Transitous: "20261109_17:05_it-Lazio-Rome_" + codice della corsa nell'orario. */
private val FORMATO_CORSA = Regex("^\\d{8}_\\d{2}:\\d{2}_([^_]+)_(.+)$")

/**
 * Il codice della corsa nell'orario di Roma dentro quello di Transitous; null se
 * il formato non e' quello o se la corsa e' di un'altra rete (Cotral, Trenitalia):
 * il suo codice potrebbe coincidere per caso con quello di una corsa di Roma.
 */
fun corsaDaTransitous(id: String): String? =
    FORMATO_CORSA.find(id)?.takeIf { it.groupValues[1] == Rete.ROMA.datiTransitous }?.groupValues?.get(2)

/**
 * La corsa come la chiama l'app, da quella di Transitous, per tutte le reti
 * dell'app: "20261123_03:45_it-Lazio-Cotral_158556819" -> "C:158556819", per Roma
 * il codice senza prefisso. Null se il formato non e' quello o la rete non e' nota.
 */
fun corsaApp(id: String): String? {
    val m = FORMATO_CORSA.find(id) ?: return null
    val rete = Rete.entries.firstOrNull { it.datiTransitous == m.groupValues[1] } ?: return null
    return rete.prefisso + m.groupValues[2]
}

/**
 * Il codice dell'orario dentro un codice di Transitous: per le corse quello dopo
 * data, ora e nome dei dati; per linee e fermate quello dopo il nome dei dati
 * ("it-Lazio-Rome_913" -> "913"). Null se il formato non e' questo.
 */
fun codiceDaTransitous(id: String): String? =
    corsaDaTransitous(id) ?: id.substringAfter('_', "").ifEmpty { null }

/**
 * I codici dell'orario da provare per una corsa: quello dentro il codice di
 * Transitous, se ha quel formato, e il codice intero. Mai pezzi piu' corti:
 * di "913_1_5" non si prova "1_5", che puo' essere la corsa di tutt'altra linea.
 */
fun candidatiCorsa(id: String): List<String> = listOfNotNull(corsaDaTransitous(id), id).distinct()

/**
 * I codici dell'orario da provare per una linea di Transitous: "it-Lazio-Rome_913"
 * -> 913 di Roma; "it-Lazio-Cotral_45" -> "C:45" (con il prefisso della rete,
 * mai il 45 di Roma); di altri dati solo il codice intero.
 */
fun candidatiLinea(id: String): List<String> {
    val rete = Rete.daTransitous(id)
    val codice = id.substringAfter('_', "").ifEmpty { null }
    return when {
        codice == null -> listOf(id)
        rete == Rete.ROMA -> listOf(codice, id).distinct()
        rete != null -> listOf(rete.prefisso + codice)
        else -> listOf(id)
    }
}

/** Quanto dopo l'orario si cerca ancora col GPS un bus in ritardo (secondi). */
const val RITARDO_MASSIMO = 20 * 60L

/**
 * I passaggi di Transitous (orario programmato, con il tempo reale quando c'e'),
 * riportati agli identificativi dell'orario dell'app. [adesso] in secondi.
 */
fun passaggiProgrammati(
    partenze: List<PartenzaTransitous>,
    orario: Orario?,
    adesso: Long,
    orizzonteMinuti: Int = 90,
    mezzi: List<MezzoRT> = emptyList(),
    fermataId: String? = null,
): List<PassaggioLinea> {
    // le fermate di linea e direzione, per stimare dal GPS l'arrivo dei bus senza previsione
    val percorsi = HashMap<Pair<String, Int>, List<Fermata>>()
    val utili = partenze.filter { p ->
        val tra = p.orario / 1000 - adesso
        // gia' oltre l'orario ma senza previsione: se il GPS lo vede ancora per strada e' solo in ritardo
        !p.cancellata && (tra in -30..(orizzonteMinuti * 60L) || (!p.tempoReale && mezzi.isNotEmpty() && fermataId != null && tra in -RITARDO_MASSIMO..-30))
    }
    if (utili.isEmpty()) return emptyList()
    val candidati = utili.associateWith { candidatiCorsa(it.corsaId) }
    val info = orario?.corse(candidati.values.flatten()) ?: emptyMap()
    return utili.mapNotNull { p ->
        // la corsa dell'orario vale solo se e' della stessa linea indicata da Transitous
        val locale = candidati.getValue(p).firstOrNull { c ->
            val trovata = info[c] ?: return@firstOrNull false
            val nome = orario?.linea(trovata.lineaId)?.nome
            nome == null || nome.equals(p.linea, ignoreCase = true) ||
                trovata.lineaId.equals(codiceDaTransitous(p.lineaId) ?: p.lineaId, ignoreCase = true)
        }
        val dati = locale?.let { info[it] }
        val lineaId = dati?.lineaId
            ?: candidatiLinea(p.lineaId).firstOrNull { orario?.linea(it) != null }
            ?: p.linea
        // per le altre reti la corsa col prefisso dell'app ("C:..."), come nei loro feed GPS
        val corsa = locale ?: corsaApp(p.corsaId)?.takeIf { Rete.di(it) != Rete.ROMA } ?: p.corsaId
        val mezzo = mezzoDellaCorsa(mezzi, corsa)?.takeIf { posizioneRecente(it, adesso) }
        val gps = mezzo != null
        val tracciato = p.tempoReale || gps
        val direzione = dati?.direzione ?: p.direzione
        // visto dal GPS ma senza previsione: l'arrivo si stima dalla sua posizione
        val stima = if (mezzo != null && !p.tempoReale && fermataId != null && orario != null && direzione != null) {
            val percorso = percorsi.getOrPut(lineaId to direzione) { orario.fermateDelPercorso(lineaId, direzione) }
            stimaArrivoGps(mezzo, percorso, fermataId, adesso, programmato = p.orario / 1000)
        } else {
            null
        }
        // l'ora e' passata e il GPS non dice che deve ancora arrivare: non c'e' piu'
        if (p.orario / 1000 - adesso < -30 && stima == null) return@mapNotNull null
        PassaggioLinea(
            lineaId = lineaId,
            nomeLinea = p.linea.takeIf { orario?.linea(lineaId) == null },
            direzione = direzione,
            capolinea = dati?.capolinea?.takeIf { it.isNotEmpty() } ?: p.capolinea,
            passaggio = Passaggio(
                stima ?: (p.orario / 1000), corsa, tracciato, gps = gps, idTransitous = p.corsaId.ifEmpty { null }, stimaGps = stima != null,
            ),
        )
    }
}

/**
 * Le corse che il feed di Roma Mobilita' conosce per [fermataId], anche quelle
 * che non mostra: cancellate, che saltano la fermata, gia' passate o oltre i 90
 * minuti. Per queste vale il feed, non l'orario di Transitous.
 */
fun corseDelFeed(corse: List<CorsaRT>, fermataId: String): Set<String> =
    corse.filter { c ->
        // una corsa cancellata di solito non ha nemmeno le fermate: vale dappertutto
        c.corsaId.isNotEmpty() && (c.cancellata || c.fermate.any { stessoCodice(it.fermataId, fermataId) })
    }
        .map { it.corsaId }.toSet()

/**
 * Unisce i due elenchi: per le corse presenti in entrambi vale il tempo reale di
 * Roma Mobilita'; si scarta anche un programmato della stessa linea a meno di
 * 90 secondi da un passaggio in tempo reale (la stessa corsa con un altro codice)
 * e uno di una corsa che il feed conosce ma non mostra ([nelFeed]: gia' passata,
 * cancellata o che salta la fermata), che altrimenti sembrerebbe ancora in arrivo.
 */
fun uniscPassaggi(
    tempoReale: List<PassaggioLinea>,
    programmati: List<PassaggioLinea>,
    nelFeed: Set<String> = emptySet(),
): List<PassaggioLinea> {
    val corseRT = tempoReale.map { it.passaggio.corsaId }.toSet() + nelFeed
    val aggiunti = programmati.filter { p ->
        candidatiCorsa(p.passaggio.corsaId).none { it in corseRT } && tempoReale.none { r ->
            r.lineaId == p.lineaId &&
                (r.direzione == null || p.direzione == null || r.direzione == p.direzione) &&
                kotlin.math.abs(r.passaggio.orario - p.passaggio.orario) < 90
        }
    }
    return tempoReale + aggiunti
}

/** Raggruppa per linea, direzione e capolinea, dal primo passaggio. */
fun raggruppa(elenco: List<PassaggioLinea>, orario: Orario?): List<Arrivo> {
    val gruppi = LinkedHashMap<Triple<String, Int?, String>, MutableList<PassaggioLinea>>()
    for (p in elenco) gruppi.getOrPut(Triple(p.lineaId, p.direzione, p.capolinea)) { ArrayList() }.add(p)
    return gruppi.map { (chiave, voci) ->
        Arrivo(
            lineaId = chiave.first,
            nomeLinea = orario?.linea(chiave.first)?.nome ?: voci.firstNotNullOfOrNull { it.nomeLinea } ?: chiave.first,
            direzione = chiave.second,
            capolinea = chiave.third,
            passaggi = voci.map { it.passaggio }.sortedBy { it.orario }.distinctBy { it.orario },
        )
    }.sortedBy { it.orari.first() }
}

/**
 * Toglie i passaggi gia' avvenuti da piu' di [tolleranza] secondi e i gruppi
 * rimasti vuoti: se l'aggiornamento non riesce (per esempio senza rete) un
 * autobus gia' passato non resta "in arrivo".
 */
fun ancoraAttesi(arrivi: List<Arrivo>, adesso: Long, tolleranza: Long = 60): List<Arrivo> =
    arrivi.mapNotNull { a ->
        val futuri = a.passaggi.filter { it.orario >= adesso - tolleranza }
        when {
            futuri.isEmpty() -> null
            futuri.size == a.passaggi.size -> a
            else -> a.copy(passaggi = futuri)
        }
    }.sortedBy { it.orari.first() }

/**
 * La vettura che sta facendo una corsa. Va bene anche un identificativo di
 * Transitous, che finisce con "_" + l'identificativo di Roma Mobilita'.
 */
fun mezzoDellaCorsa(mezzi: List<MezzoRT>, corsaId: String): MezzoRT? {
    if (corsaId.isEmpty()) return null
    val locale = corsaApp(corsaId)
    return mezzi.firstOrNull { it.corsaId == corsaId } ?: locale?.let { l -> mezzi.firstOrNull { it.corsaId == l } }
}

/**
 * La direzione di una corsa dalle sue fermate: quella del percorso che ne
 * contiene di piu' ([perDirezione]: le fermate di ogni direzione della linea).
 * Null se nessuna fermata e' nota o se due direzioni pareggiano.
 */
fun direzioneDalleFermate(fermate: Collection<String>, perDirezione: Map<Int, Set<String>>): Int? {
    if (fermate.isEmpty()) return null
    val conteggi = perDirezione.mapValues { (_, insieme) -> fermate.count { it in insieme } }.filterValues { it > 0 }
    val massimo = conteggi.values.maxOrNull() ?: return null
    return conteggi.filterValues { it == massimo }.keys.singleOrNull()
}

/**
 * Per le reti senza corse nell'orario dell'app (Cotral): la direzione delle
 * vetture che il feed non dice, dalle fermate della loro corsa nel feed dei tempi
 * e da quella a cui stanno arrivando.
 */
fun conDirezione(mezzi: List<MezzoRT>, corse: List<CorsaRT>, perDirezione: Map<Int, Set<String>>): List<MezzoRT> {
    if (perDirezione.size < 2) return mezzi
    val perCorsa = corse.associateBy { it.corsaId }
    return mezzi.map { m ->
        if (m.direzione != null) return@map m
        val fermate = perCorsa[m.corsaId]?.fermate?.map { it.fermataId }.orEmpty() + listOf(m.fermataId).filter { it.isNotEmpty() }
        direzioneDalleFermate(fermate, perDirezione)?.let { m.copy(direzione = it) } ?: m
    }
}

/** "adesso", "40 s fa", "3 min fa"; null se l'ora del rilevamento non e' nota. */
fun etaRilevamento(rilevato: Long, adesso: Long): String? {
    if (rilevato <= 0) return null
    val secondi = (adesso - rilevato).coerceAtLeast(0)
    return when {
        secondi < 15 -> tx("adesso")
        secondi < 60 -> tx("{0} s fa", secondi / 5 * 5)
        secondi < 3600 -> tx("{0} min fa", secondi / 60)
        else -> tx("oltre un'ora fa")
    }
}

/** Le vetture di una linea: quelle nella direzione scelta e quelle nell'altra. */
data class VettureLinea(val inDirezione: List<MezzoRT>, val altre: List<MezzoRT>)

/**
 * Completa le vetture senza corsa o senza linea con i dati delle corse in tempo
 * reale. Con la corsa nota si usa quella; altrimenti il numero di vettura, ma
 * solo se compare in una sola corsa e in una sola vettura (aziende diverse
 * possono avere numeri uguali) e se la linea non contraddice quella del feed.
 */
fun completaMezzi(mezzi: List<MezzoRT>, corse: List<CorsaRT>): List<MezzoRT> {
    val perCorsa = corse.associateBy { it.corsaId }
    val perVettura = corse.filter { it.veicolo.isNotEmpty() }.groupBy { it.veicolo }
        .filterValues { it.size == 1 }.mapValues { it.value.single() }
    val vettureUguali = mezzi.groupingBy { it.etichetta }.eachCount()
    return mezzi.map { m ->
        if (m.corsaId.isNotEmpty() && m.lineaId.isNotEmpty()) return@map m
        val corsa = when {
            m.corsaId.isNotEmpty() -> perCorsa[m.corsaId]
            m.etichetta.isNotEmpty() && vettureUguali[m.etichetta] == 1 -> perVettura[m.etichetta]
            else -> null
        } ?: return@map m
        if (m.lineaId.isNotEmpty() && !m.lineaId.equals(corsa.lineaId, ignoreCase = true)) return@map m
        m.copy(
            corsaId = m.corsaId.ifEmpty { corsa.corsaId },
            lineaId = m.lineaId.ifEmpty { corsa.lineaId },
            direzione = m.direzione ?: corsa.direzione,
        )
    }
}

/**
 * Le vetture di una linea. La linea e' quella indicata dal feed; se manca, quella
 * della corsa nell'orario. Il codice si confronta anche con il nome della linea
 * e senza badare alle maiuscole ("nMA" e "NMA"). La direzione viene dall'orario
 * se la corsa e' nota, altrimenti dal feed; senza direzione la vettura conta
 * nella direzione scelta.
 */
fun vettureDellaLinea(
    mezzi: List<MezzoRT>,
    lineaId: String,
    nomeLinea: String?,
    direzione: Int?,
    orario: Orario?,
): VettureLinea {
    val info = orario?.corse(mezzi.map { it.corsaId }) ?: emptyMap()
    fun stessaLinea(id: String) =
        id.isNotEmpty() && (id.equals(lineaId, ignoreCase = true) || (nomeLinea != null && id.equals(nomeLinea, ignoreCase = true)))
    val dellaLinea = mezzi.filter { m ->
        if (m.lineaId.isNotEmpty()) stessaLinea(m.lineaId) else info[m.corsaId]?.let { stessaLinea(it.lineaId) } ?: false
    }
    if (direzione == null) return VettureLinea(dellaLinea, emptyList())
    val (dentro, fuori) = dellaLinea.partition { (info[it.corsaId]?.direzione ?: it.direzione ?: direzione) == direzione }
    return VettureLinea(dentro, fuori)
}

/**
 * Distanza in metri di un punto dal tracciato (la spezzata [forma]).
 * Infinita se il tracciato e' vuoto.
 */
fun distanzaDalTracciato(lat: Double, lon: Double, forma: List<Punto>): Double {
    if (forma.isEmpty()) return Double.POSITIVE_INFINITY
    if (forma.size == 1) return distanzaMetri(lat, lon, forma[0].lat, forma[0].lon)
    // piano locale in metri attorno al punto: basta per distanze di qualche chilometro
    val kx = 111_320.0 * kotlin.math.cos(radianti(lat))
    val ky = 110_540.0
    var minimo = Double.POSITIVE_INFINITY
    for (i in 0 until forma.size - 1) {
        val ax = (forma[i].lon - lon) * kx
        val ay = (forma[i].lat - lat) * ky
        val bx = (forma[i + 1].lon - lon) * kx
        val by = (forma[i + 1].lat - lat) * ky
        val dx = bx - ax
        val dy = by - ay
        val lunghezza = dx * dx + dy * dy
        val t = if (lunghezza == 0.0) 0.0 else (-(ax * dx + ay * dy) / lunghezza).coerceIn(0.0, 1.0)
        val px = ax + t * dx
        val py = ay + t * dy
        minimo = minOf(minimo, kotlin.math.sqrt(px * px + py * py))
    }
    return minimo
}
