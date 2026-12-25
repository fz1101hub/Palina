package it.palinaroma.dati

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/*
 * "L'ultimo mezzo per casa" (Impostazioni, spento finche' non lo si accende): la sera
 * una notifica dice entro quando uscire per tornare con i mezzi di sempre, prima che
 * chiuda la metro e restino solo i bus notturni. Si calcola nel telefono con l'orario
 * programmato (vedi TragittiLocali.kt), dall'ultima posizione che Palina conosce: non
 * esce niente dal telefono e funziona anche senza rete.
 */

data class SceltaUltimoMezzo(
    val attivo: Boolean = false,
    /** Dove si torna. */
    val casa: Luogo? = null,
    /** Quanti minuti prima di dover uscire arriva la notifica. */
    val anticipo: Int = 30,
) {
    /** Acceso e con una casa: si puo' calcolare. */
    val pronto: Boolean get() = attivo && casa?.haCoordinate == true

    // per Swift, che non vede copy() con i valori predefiniti
    fun conAttivo(si: Boolean) = copy(attivo = si)
    fun conCasa(luogo: Luogo) = copy(casa = luogo)
    fun conAnticipo(minuti: Int) = copy(anticipo = minuti)
}

object CodificaUltimoMezzo {
    fun scrivi(s: SceltaUltimoMezzo): String =
        ScriviJson.testo(mapOf("attivo" to s.attivo, "anticipo" to s.anticipo, "casa" to s.casa?.let { luogoInJson(it) }))

    fun leggi(testo: String?): SceltaUltimoMezzo = runCatching {
        val o = Json.leggi(testo?.takeIf { it.isNotBlank() } ?: return SceltaUltimoMezzo()).comeOggetto()
        SceltaUltimoMezzo(o.vero("attivo"), o.oggetto("casa")?.let { luogoDaJson(it) }, o.numero("anticipo")?.toInt() ?: 30)
    }.getOrDefault(SceltaUltimoMezzo())
}

object TestiUltimoMezzo {
    val TITOLO: String get() = tx("L'ultimo mezzo per casa")
    val SPIEGAZIONE: String get() = tx("La sera una notifica ti dice entro quando uscire, prima che restino solo i bus notturni. Palina parte dall'ultima posizione che conosce e calcola tutto nel telefono.")
    val CASA: String get() = tx("Casa")
    val DOVE: String get() = tx("Dove torni")
    val SCEGLI: String get() = tx("Scegli dove torni")
    val SONO_QUI: String get() = tx("Sono a casa adesso")
    val SONO_QUI_NOTA: String get() = tx("Casa è dove sei ora: il calcolo si fa nel telefono")
    val ANTICIPO: String get() = tx("Quanto prima")
    val ORARIO_VECCHIO: String get() = tx("Serve l'orario nuovo: tocca «Aggiorna ora» qui sotto.")
    /** Ultimo mezzo e appuntamenti partono da dove sei. */
    val SERVE_POSIZIONE: String get() = tx("Serve anche la posizione: Palina deve sapere da dove parti.")
    /** Il canale delle notifiche su Android (ultimo mezzo, biglietto, appuntamenti). */
    val CANALE: String get() = tx("Quando uscire e biglietto")
    val CANALE_NOTA: String get() = tx("L'ultimo mezzo per casa, gli appuntamenti del calendario e il biglietto che scade")
    val NIENTE_STASERA: String get() = tx("Per stasera niente da dire: sei già a casa, o Palina non sa ancora da dove parti. Aprila nel pomeriggio.")
    fun anticipo(minuti: Int): String = tx("{0} min prima", minuti)
}

/** Le scelte per "quanto prima". */
fun anticipiUltimoMezzo(): List<Int> = listOf(15, 30, 45, 60)

/** "Sono a casa adesso": la casa e' dove sei, senza cercare l'indirizzo. */
fun casaQui(lat: Double, lon: Double): Luogo = Luogo(TestiUltimoMezzo.CASA, "", lat, lon, TipoLuogo.INDIRIZZO)

/** Tra cosa scegliere la casa: gli arrivi e le partenze dei tragitti salvati, i luoghi cercati, le fermate preferite. */
fun luoghiPerCasa(salvati: List<TragittoSalvato>, recenti: List<Luogo>, preferite: List<Fermata>): List<Luogo> =
    (salvati.map { it.arrivo } + salvati.map { it.partenza } + recenti + preferite.map { luogoDaFermata(it) })
        .filter { it.haCoordinate && it.tipo != TipoLuogo.POSIZIONE }
        .distinctBy { it.nome + "|" + decimali(it.lat, 3) + "|" + decimali(it.lon, 3) }
        .take(20)

/** Quando arriva la notifica, cosa dice e cosa apre. */
data class AvvisoUltimoMezzo(
    val quando: Long,
    /** Entro quando uscire. */
    val esci: Long,
    val titolo: String,
    val testo: String,
    /** Vedi [leggiVai]. */
    val apri: String,
)

/** Il codice delle notifiche dell'ultimo mezzo: una sola, quella nuova prende il posto di quella di prima. */
const val ID_ULTIMO_MEZZO = "ultimo-mezzo"

private val NOTTURNO = Regex("^n[A-Z0-9]", RegexOption.IGNORE_CASE)

/** Un bus notturno di Roma ("nMA", "n70"). */
fun eNotturno(t: Tratto): Boolean = !t.aPiedi && eNotturno(t.modo, t.linea)

fun eNotturno(modo: String, linea: String): Boolean = modo == "BUS" && NOTTURNO.containsMatchIn(linea)

/** A casa, o quasi: non serve nessun mezzo. */
private const val GIA_A_CASA = 900.0

private const val TROPPO_LUNGO = 150 * 60

/** Dopo otto ore l'ultima posizione non dice piu' dove si e' la sera. */
private const val POSIZIONE_BUONA_MS = 8 * 3600_000L

/** All'ora della notifica puo' essere piu' vecchia (la notifica lo dice): il sabato l'ultima metro e' all'1:30, e l'app si e' aperta il pomeriggio. */
private const val POSIZIONE_ALLA_NOTIFICA_MS = 11 * 3600_000L

/** Perdere una coincidenza dell'ultimo giro vuol dire restare fuori: tre minuti in piu' a ogni cambio. */
private const val AGIO_CAMBI = 180

/** Una metro ferma adesso conta se la notifica e' tra poco: tra qualche ora puo' avere ripreso. */
private const val PRESTO_MS = 3 * 3600_000L

/** La sera comincia alle 18: prima e' presto per dire "l'ultimo". */
private const val INIZIO_SERA = 18

/**
 * L'ultimo mezzo per [casa] stasera partendo da [da], o null: gia' a casa, ormai restano solo i
 * notturni, o l'orario non dice niente. Con il primo modo di tornare dopo, se c'e'.
 * Va bene un viaggio che non dura molto piu' di quello di inizio serata: se la metro ha
 * chiuso e il bus ci mette il triplo, l'ultimo era la metro.
 */
suspend fun ultimoMezzo(orario: Orario, da: Luogo, casa: Luogo, adessoMs: Long, evitate: List<LineaEvitata>): Pair<Tragitto, Tragitto?>? = withContext(dispatcherDati) {
    if (metriVicini(da.lat, da.lon, casa.lat, casa.lon) < GIA_A_CASA) return@withContext null
    val giorno = giornoDiServizio(adessoMs)
    val rete = orario.caricaReteOraria(giorno) ?: return@withContext null
    // si cerca senza i notturni, non tra i risultati: se no il notturno che arriva un minuto prima nasconde la metro
    val diGiorno = CercaLocale(rete, evitate, senzaNotturni = true, agio = AGIO_CAMBI)
    val tutti = CercaLocale(rete, evitate, agio = AGIO_CAMBI)
    val sera = secondiARoma(giorno, INIZIO_SERA, 30) * 1000
    val fine = secondiARoma(giorno, 3, 0, giorniDopo = 1) * 1000
    val normale = diGiorno.tragitti(da, casa, sera, false, quanti = 4).minOfOrNull { it.durata }
        ?: return@withContext null
    var limite = normale * 7 / 5 + 8 * 60
    var primo: Pair<Tragitto, Tragitto?>? = null
    repeat(3) {
        val ultimo = diGiorno.ultimo(da, casa, maxOf(adessoMs, sera), fine, limite) ?: return@withContext primo
        val dopo = tutti.tragitti(da, casa, ultimo.partenza + 2 * 60_000L, false, quanti = 3).filter { it.partenza > ultimo.partenza }.minByOrNull { it.arrivo }
        // il notturno subito dopo ci mette meno: l'ultimo che conta e' uno prima, che non perde contro il notturno
        val vale = dopo == null || dopo.mezzi.none { eNotturno(it) } || dopo.durata + 5 * 60 >= ultimo.durata || dopo.partenza - ultimo.partenza > 60 * 60_000L
        if (vale) return@withContext ultimo to dopo
        if (primo == null) primo = ultimo to dopo
        limite = dopo!!.durata + 5 * 60
    }
    primo
}

/** "nMA", "n70 → n913": i mezzi in ordine. */
private fun mezziInFila(t: Tragitto): String = t.mezzi.joinToString(" → ") { it.linea.ifEmpty { it.nomeMezzo } }

fun testoUltimoMezzo(ultimo: Tragitto, dopo: Tragitto?): String {
    val primo = ultimo.mezzi.first()
    // il primo mezzo di solito e' vicino: conta di piu' quello che poi non passa piu'
    val base = tx("Esci entro le {0}: {1} alle {2} da {3}, arrivi alle {4}.", oraARoma(ultimo.partenza), mezziInFila(ultimo), oraARoma(primo.partenza), primo.da.nome, oraARoma(ultimo.arrivo))
    val poi = when {
        // tre ore in giro per la notte non sono un modo di tornare
        dopo == null || dopo.durata > TROPPO_LUNGO || dopo.partenza - ultimo.partenza > 3 * 3600_000L -> tx("Dopo non ci sono altri mezzi fino al mattino.")
        else -> tx("Dopo: {0}, {1}.", mezziInFila(dopo), testoDurata(dopo.durata))
    }
    return "$base $poi"
}

/** Le notizie di Roma Mobilita', senza aspettarle troppo; senza rete vale l'orario. */
private suspend fun notizieSeCiSono(): List<NotiziaMobilita>? = try {
    withTimeoutOrNull(4_000) { Infomobilita.inCorso() }
} catch (e: CancellationException) {
    throw e
} catch (_: Throwable) {
    null
}

/**
 * La notifica di stasera, o null se non serve (spento, senza posizione, gia' a casa, troppo tardi).
 * [posizioneMs]: quando Palina ha saputo dov'eri; una posizione di ieri non vale.
 * [presto]: anche di mattina, per l'anteprima nelle Impostazioni e per l'iPhone, che deve
 * preparare la notifica quando puo' (Android ricalcola tutto la sera).
 */
suspend fun avvisoUltimoMezzo(orario: Orario?, scelta: SceltaUltimoMezzo, posizione: Punto?, posizioneMs: Long, adessoMs: Long, presto: Boolean = false): AvvisoUltimoMezzo? {
    val casa = scelta.casa
    if (orario == null || !scelta.pronto || casa == null || posizione == null) return null
    if (adessoMs - posizioneMs > POSIZIONE_BUONA_MS) return null
    val ora = oraDelGiornoARoma(adessoMs)
    // dalla mattina presto si aspetta il pomeriggio: la giornata puo' portare altrove
    if (ora in 3..14 && !presto) return null
    val da = Luogo(tx("La mia posizione"), "", posizione.lat, posizione.lon, TipoLuogo.POSIZIONE)
    val (ultimo, dopo) = try {
        val evitate = lineeEvitateAttive(OpzioniTragitti.lineeEvitate, adessoMs)
        val trovato = ultimoMezzo(orario, da, casa, adessoMs, evitate)
        // la metro ferma adesso non riporta a casa: se e' ora di dirlo si guarda senza
        val ferme = if (trovato == null || trovato.first.partenza - scelta.anticipo * 60_000L - adessoMs > PRESTO_MS) emptyList()
        else lineeFerme(notizieSeCiSono(), adessoMs).filter { f -> trovato.first.mezzi.any { lineaDelTratto(it).chiave == f.chiave } }
        if (ferme.isEmpty()) trovato else ultimoMezzo(orario, da, casa, adessoMs, evitate + ferme)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        // un orario chiuso a meta' (se ne e' appena scaricato uno nuovo): si riprova al prossimo giro
        null
    } ?: return null
    val quando = ultimo.partenza - scelta.anticipo * 60_000L
    // l'app chiusa puo' svegliarsi tardi: finche' si fa in tempo a uscire si dice subito
    if (ultimo.partenza < adessoMs) return null
    // all'ora della notifica la posizione sarebbe di mezza giornata prima: meglio niente
    if (maxOf(quando, adessoMs) - posizioneMs > POSIZIONE_ALLA_NOTIFICA_MS) return null
    val nome = casa.nome.substringBefore(",").trim().take(28)
    // con l'app chiusa la posizione puo' essere di qualche ora fa: lo si dice
    val daDove = if (maxOf(quando, adessoMs) - posizioneMs > 60 * 60_000L) " " + tx("Calcolato da dove eri alle {0}.", oraARoma(posizioneMs)) else ""
    return AvvisoUltimoMezzo(
        maxOf(quando, adessoMs), ultimo.partenza, tx("Ultimo mezzo per {0}", nome), testoUltimoMezzo(ultimo, dopo) + daDove, scriviVai(casa, null),
    )
}

/** La sera di un istante ("2026-12-25"): dopo mezzanotte e' ancora quella di prima. Per dirlo una volta sola. */
fun seraDi(adessoMs: Long): String = giornoARoma(adessoMs - 5 * 3600_000L).toString()

/**
 * Quando guardare di nuovo: all'ora della notifica, o prima perche' nel frattempo ci si puo'
 * essere spostati; dette le cose di stasera ([detto]), domani pomeriggio.
 */
fun prossimoControlloUltimoMezzo(avviso: AvvisoUltimoMezzo?, detto: Boolean, adessoMs: Long): Long {
    val giorno = giornoARoma(adessoMs)
    val pomeriggio = secondiARoma(giorno, 17, 0) * 1000
    val domani = secondiARoma(giorno, 17, 0, giorniDopo = 1) * 1000
    val ora = oraDelGiornoARoma(adessoMs)
    return when {
        adessoMs < pomeriggio && ora >= 3 -> pomeriggio
        detto || (ora < 3 && avviso == null) -> if (ora < 3) pomeriggio else domani
        else -> minOf(avviso?.quando?.takeIf { it > adessoMs } ?: Long.MAX_VALUE, adessoMs + 45 * 60_000L)
    }
}

// --- le notifiche che aprono "Come arrivo"

/** "Come arrivo" verso [arrivo], con "arriva entro" se [entro] c'e'. */
data class RichiestaVai(val arrivo: Luogo, val entro: Long?)

const val VAI = "vai:"

fun scriviVai(arrivo: Luogo, entro: Long?): String = VAI + (entro ?: 0L) + ":" + arrivo.inRiga()

fun leggiVai(testo: String?): RichiestaVai? {
    if (testo == null || !testo.startsWith(VAI)) return null
    val resto = testo.removePrefix(VAI)
    val arrivo = luogoDaRiga(resto.substringAfter(':', "")) ?: return null
    return RichiestaVai(arrivo, resto.substringBefore(':').toLongOrNull()?.takeIf { it > 0 })
}
