package it.palinaroma.dati

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.plus
import kotlin.math.abs
import kotlin.math.roundToInt

/*
 * "Il tuo treno": quello che si prende ogni mattina. Un po' prima della partenza Palina guarda se e' in
 * ritardo, soppresso o se cambia binario e lo dice prima di uscire di casa. Quanto prima, in che giorni e
 * se dirlo anche quando va tutto bene lo sceglie chi lo segue.
 */

data class MioTreno(
    val id: String,
    val fermataId: String,
    /** "Acilia": per i testi, anche senza l'orario. */
    val stazione: String,
    val lineaId: String,
    /** "Metromare", "FL1". */
    val nomeLinea: String,
    val direzione: Int?,
    val capolinea: String,
    /** L'ora di partenza da orario, in minuti dalla mezzanotte (7:48 = 468). */
    val minuti: Int,
    /** 1 = lunedi' ... 7 = domenica. */
    val giorni: Set<Int>,
    /** Quanti minuti prima della partenza controllare. */
    val prima: Int = PRIMA,
    /** Dirlo anche quando e' in orario. */
    val sempre: Boolean = false,
    val attivo: Boolean = true,
) {
    companion object {
        const val PRIMA = 45
        val SCELTE_PRIMA = listOf(15, 30, 45, 60, 90, 120)
        const val MASSIMO = 6
    }
}

object CodificaMioTreno {
    fun scrivi(elenco: List<MioTreno>): String = ScriviJson.testo(
        elenco.map {
            mapOf(
                "id" to it.id, "fermataId" to it.fermataId, "stazione" to it.stazione, "lineaId" to it.lineaId, "nomeLinea" to it.nomeLinea,
                "direzione" to it.direzione, "capolinea" to it.capolinea, "minuti" to it.minuti, "giorni" to it.giorni.sorted(),
                "prima" to it.prima, "sempre" to it.sempre, "attivo" to it.attivo,
            )
        },
    )

    fun leggi(json: String?): List<MioTreno> = runCatching {
        if (json.isNullOrBlank()) return emptyList()
        (Json.leggi(json) as? List<*>).orEmpty().mapNotNull { v ->
            val o = v.comeOggetto()
            MioTreno(
                id = o.testo("id") ?: return@mapNotNull null,
                fermataId = o.testo("fermataId") ?: return@mapNotNull null,
                stazione = o.testo("stazione").orEmpty(),
                lineaId = o.testo("lineaId") ?: return@mapNotNull null,
                nomeLinea = o.testo("nomeLinea").orEmpty(),
                direzione = o.numero("direzione")?.toInt(),
                capolinea = o.testo("capolinea").orEmpty(),
                minuti = o.numero("minuti")?.toInt()?.takeIf { it in 0..1439 } ?: return@mapNotNull null,
                giorni = (o["giorni"] as? List<*>).orEmpty().mapNotNull { (it as? Number)?.toInt() }.filter { it in 1..7 }.toSet(),
                prima = (o.numero("prima")?.toInt() ?: MioTreno.PRIMA).coerceIn(5, 240),
                sempre = o["sempre"] == true,
                attivo = o["attivo"] != false,
            )
        }
    }.getOrDefault(emptyList())
}

object TestiMioTreno {
    val TITOLO: String get() = tx("Il tuo treno")
    val SEGUI: String get() = tx("Seguilo ogni giorno")
    val SEGUITO: String get() = tx("È il tuo treno")
    val SPIEGAZIONE: String get() = tx("Prima che parta, Palina controlla se è in ritardo, soppresso o se cambia binario, e te lo dice prima che esci di casa.")
    val NESSUNO: String get() = tx("Apri una stazione, tocca il treno che prendi di solito e poi «Seguilo ogni giorno».")
    val PRIMA: String get() = tx("Quanto prima controllare")
    val SEMPRE: String get() = tx("Dimmelo anche se è in orario")
    val GIORNI: String get() = tx("In quali giorni")
    val TOGLI: String get() = tx("Non seguirlo più")
    val TROPPI: String get() = tx("Puoi seguire fino a {0} treni.", MioTreno.MASSIMO)

    /** iOS decide quando svegliare l'app: si dice com'e'. */
    val NOTA_IPHONE: String get() = tx("L'iPhone decide da solo quando far lavorare le app in secondo piano: se non può controllare in tempo, la notifica ti invita a guardare.")

    fun prima(minuti: Int): String = tx("{0} min prima", minuti)
}

private fun giornoDi(d: LocalDate): Int = d.dayOfWeek.isoDayNumber

/** La partenza da orario di [t] nel giorno [g], in millisecondi. */
private fun partenza(t: MioTreno, g: LocalDate): Long = secondiARoma(g, t.minuti / 60, t.minuti % 60) * 1000

/** Fino a quando dopo la partenza ha ancora senso guardarlo. */
private const val DOPO_MS = 20 * 60_000L

/** La prossima partenza di [t] (anche quella appena passata, se puo' essere in ritardo), o null. */
fun prossimaPartenza(t: MioTreno, adessoMs: Long): Long? {
    if (!t.attivo || t.giorni.isEmpty()) return null
    val oggi = giornoARoma(adessoMs)
    return (0..8).map { oggi.plus(DatePeriod(days = it)) }.filter { giornoDi(it) in t.giorni }.map { partenza(t, it) }.firstOrNull { it + DOPO_MS > adessoMs }
}

/** Quando controllare per la partenza [parte]: all'ora scelta, a meta' strada e dieci minuti prima. */
private fun controlli(t: MioTreno, parte: Long): List<Long> =
    listOf(t.prima, t.prima / 2, 10).filter { it <= t.prima }.distinct().map { parte - it * 60_000L }

/** Il prossimo momento in cui guardare un treno, fra tutti (per la sveglia di Android). */
fun prossimoControlloTreni(elenco: List<MioTreno>, adessoMs: Long): Long? = elenco.mapNotNull { t ->
    val parte = prossimaPartenza(t, adessoMs) ?: return@mapNotNull null
    controlli(t, parte).firstOrNull { it > adessoMs }
        ?: prossimaPartenza(t, parte + DOPO_MS)?.let { controlli(t, it).first() }
}.minOrNull()

/** I treni da guardare adesso, con la loro partenza: da [MioTreno.prima] minuti prima fino alla partenza. */
fun treniDaControllare(elenco: List<MioTreno>, adessoMs: Long, tolleranzaMs: Long = 60_000): List<Pair<MioTreno, Long>> =
    elenco.mapNotNull { t -> prossimaPartenza(t, adessoMs)?.let { t to it } }
        .filter { (t, parte) -> adessoMs in parte - t.prima * 60_000L - tolleranzaMs..parte + DOPO_MS }

/** Com'e' messo il treno. */
enum class StatoTreno { IN_ORARIO, SENZA_TEMPO_REALE, RITARDO, BINARIO, SOPPRESSO, BUS, ALTRA_ORA, NON_C_E, NON_SO }

data class NotiziaTreno(
    val treno: MioTreno,
    /** La partenza da orario. */
    val parte: Long,
    val stato: StatoTreno,
    /** "Metromare delle 07:48". */
    val titolo: String,
    val testo: String,
    /** Va detto anche a chi vuole sapere solo i problemi. */
    val problema: Boolean,
    /** Per non ripetere la stessa notizia. */
    val chiave: String,
    val perVoce: String,
)

private const val RITARDO_CHE_CONTA = 3

/**
 * La notizia su [t] che parte a [parte]. [partenze]: quelle della stazione intorno a quell'ora (null: la
 * fonte non ha risposto). [corsa]: il dettaglio del treno trovato. [astral]: lo stesso treno visto da ASTRAL.
 */
fun notiziaTreno(t: MioTreno, parte: Long, partenze: List<PartenzaTransitous>?, corsa: DettaglioCorsa?, astral: PassaggioLinea?): NotiziaTreno {
    val titolo = tx("{0} delle {1}", t.nomeLinea.ifEmpty { tx("Treno") }, oraARoma(parte))
    fun notizia(stato: StatoTreno, testo: String, problema: Boolean, segno: String = ""): NotiziaTreno =
        NotiziaTreno(t, parte, stato, titolo, testo, problema, t.id + "|" + giornoARoma(parte) + "|" + stato.name + "|" + segno, "$titolo. $testo")

    val stessa = partenze.orEmpty().filter { (t.lineaId in candidatiLinea(it.lineaId) || it.lineaId == t.lineaId) && (t.direzione == null || it.direzione == null || it.direzione == t.direzione) }.sortedBy { it.previsto }
    val questa = stessa.minByOrNull { abs(it.previsto - parte) }?.takeIf { abs(it.previsto - parte) <= 90_000 }
    val dopo = stessa.firstOrNull { it.previsto > parte + 90_000 && !it.cancellata }?.let { " " + tx("Il prossimo parte alle {0}.", oraARoma(it.orario)) }.orEmpty()

    val qui = corsa?.let { c -> c.qui?.let { c.fermate.getOrNull(it) } }
    when {
        astral?.passaggio?.avviso == "bus sostitutivo" -> return notizia(StatoTreno.BUS, tx("Oggi al posto del treno c'è un bus.") + dopo, true)
        astral?.passaggio?.avviso == "soppresso" || questa?.cancellata == true || corsa?.tratto?.cancellato == true || qui?.soppressa == true ->
            return notizia(StatoTreno.SOPPRESSO, tx("Soppresso.") + dopo, true)
        astral == null && questa == null && partenze == null -> return notizia(StatoTreno.NON_SO, tx("Non riesco a sapere come va: guarda i tempi prima di uscire."), false)
        astral == null && questa == null -> {
            // l'orario puo' essere cambiato di qualche minuto, o oggi essere festivo
            val vicina = stessa.minByOrNull { abs(it.previsto - parte) }
            val minuti = vicina?.let { abs(it.previsto - parte) / 60_000 }
            return when {
                vicina == null -> notizia(StatoTreno.NON_C_E, tx("Oggi in orario non c'è: può essere un giorno festivo o un orario cambiato."), true)
                minuti!! <= 12 -> notizia(StatoTreno.ALTRA_ORA, tx("Oggi parte alle {0}, non alle {1}.", oraARoma(vicina.previsto), oraARoma(parte)), true, oraARoma(vicina.previsto))
                else -> notizia(StatoTreno.NON_C_E, tx("Oggi in orario non c'è: il più vicino parte alle {0}.", oraARoma(vicina.orario)), true, oraARoma(vicina.previsto))
            }
        }
    }
    val dalVivo = astral?.passaggio?.ritardo != null || questa?.tempoReale == true || corsa?.fonte == FonteCorsa.TEMPO_REALE
    val ritardo = astral?.passaggio?.ritardo?.let { (it / 60.0).roundToInt() } ?: qui?.ritardoMinuti ?: questa?.let { ((it.orario - it.previsto) / 60_000.0).roundToInt() } ?: 0
    val binario = qui?.binario?.takeIf { it.isNotBlank() }
    val dalBinario = binario?.let { " " + tx("Binario {0}.", it) }.orEmpty()
    return when {
        ritardo >= RITARDO_CHE_CONTA -> notizia(
            StatoTreno.RITARDO, tx("{0} min di ritardo: parte alle {1}.", ritardo, oraARoma(parte + ritardo * 60_000L)) +
                (if (qui?.binarioCambiato == true) " " + tx("Cambia binario: parte dal {0}.", binario.orEmpty()) else dalBinario),
            true, (ritardo / 5).toString() + "|" + (binario.takeIf { qui?.binarioCambiato == true }.orEmpty()),
        )
        qui?.binarioCambiato == true -> notizia(StatoTreno.BINARIO, tx("Cambia binario: parte dal {0}.", binario.orEmpty()), true, binario.orEmpty())
        dalVivo -> notizia(StatoTreno.IN_ORARIO, tx("In orario.") + dalBinario, false)
        else -> notizia(StatoTreno.SENZA_TEMPO_REALE, tx("Nessun problema segnalato, ma ora per questo treno non c'è il tempo reale.") + dalBinario, false)
    }
}

/**
 * Se la notizia [n] va detta, sapendo l'ultima gia' detta ([detta], la sua chiave): i problemi quando
 * cambiano, il ritorno alla normalita' dopo un problema, il resto solo a chi lo ha chiesto (una volta).
 */
fun daDireTreno(n: NotiziaTreno, detta: String?): Boolean {
    if (n.chiave == detta) return false
    if (n.problema) return true
    val prefisso = n.treno.id + "|" + giornoARoma(n.parte) + "|"
    val oggi = detta?.takeIf { it.startsWith(prefisso) }?.removePrefix(prefisso)?.substringBefore('|')
    val problemaPrima = oggi != null && oggi !in listOf(StatoTreno.IN_ORARIO.name, StatoTreno.SENZA_TEMPO_REALE.name, StatoTreno.NON_SO.name)
    if (problemaPrima) return n.stato == StatoTreno.IN_ORARIO
    return n.treno.sempre && oggi == null
}

/** Va a vedere come va [t] che parte a [parte]. */
suspend fun controllaTreno(orario: Orario, t: MioTreno, parte: Long): NotiziaTreno {
    val f = withContext(dispatcherDati) { orario.fermata(t.fermataId) } ?: return notiziaTreno(t, parte, null, null, null)
    suspend fun <T> prova(cosa: suspend () -> T?): T? = try {
        cosa()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
    val adesso = adessoMs()
    val astral = if (Rete.di(t.lineaId) != Rete.COTRAL_TRENI) null else prova {
        val linee = withContext(dispatcherDati) { lineeGtfsTreniCotral(orario.lineeAllaFermata(f.id)) }
        Astral.passaggi(f.nome, linee, adesso, ((parte - adesso) / 60_000).toInt() + 120)
            ?.filter { it.lineaId == t.lineaId && (t.direzione == null || it.direzione == null || it.direzione == t.direzione) }
            ?.firstOrNull { abs((it.passaggio.orario - (it.passaggio.ritardo ?: 0)) * 1000 - parte) <= 90_000 }
    }
    val partenze = prova { Transitous.partenze(f.id, f.lat, f.lon, da = parte - 15 * 60_000L, finestra = 2 * 3600) }
    val scelta = partenze?.let { scegliCorsa(it, t.lineaId, t.direzione, parte) }
    val corsa = scelta?.corsaId?.takeIf { it.isNotEmpty() }?.let { id ->
        prova { Transitous.corsa(id)?.let { dettaglioCorsa(it, t.fermataId, f.lat, f.lon, astral?.passaggio?.ritardo) } }
    }
    return notiziaTreno(t, parte, partenze, corsa, astral)
}

/** Il treno della [richiesta] da seguire ogni giorno: nei feriali, o nel giorno in cui lo si e' toccato se e' un festivo. */
fun nuovoMioTreno(richiesta: RichiestaCorsa, stazione: String, nomeLinea: String, capolinea: String, adessoMs: Long = adessoMs()): MioTreno {
    val ms = richiesta.previsto * 1000
    val g = giornoDi(giornoARoma(ms))
    return MioTreno(
        "t" + adessoMs.toString(36), richiesta.fermataId, stazione, richiesta.lineaId, nomeLinea, richiesta.direzione, capolinea,
        minutiDelGiorno(ms), if (g <= 5) Promemoria.FERIALI else setOf(g),
    )
}

/** I minuti dalla mezzanotte di Roma di un istante. */
fun minutiDelGiorno(ms: Long): Int = ((ms / 1000 - secondiARoma(giornoARoma(ms), 0, 0)) / 60).toInt().coerceIn(0, 1439)

/** Quello gia' seguito che corrisponde alla [richiesta], o null. */
fun mioTrenoDi(elenco: List<MioTreno>, richiesta: RichiestaCorsa): MioTreno? {
    val nuovo = nuovoMioTreno(richiesta, "", "", "", 0)
    return elenco.firstOrNull { it.fermataId == nuovo.fermataId && it.lineaId == nuovo.lineaId && it.direzione == nuovo.direzione && abs(it.minuti - nuovo.minuti) <= 1 }
}

fun conMioTreno(elenco: List<MioTreno>, t: MioTreno): List<MioTreno> =
    if (elenco.any { it.id == t.id }) elenco.map { if (it.id == t.id) t else it } else (elenco + t).take(MioTreno.MASSIMO)

fun senzaMioTreno(elenco: List<MioTreno>, id: String): List<MioTreno> = elenco.filter { it.id != id }

/** Per l'iPhone, dove copy() non ha i valori predefiniti. */
fun mioTrenoModificato(t: MioTreno, giorni: List<Int>, prima: Int, sempre: Boolean, attivo: Boolean): MioTreno =
    t.copy(giorni = giorni.filter { it in 1..7 }.toSet(), prima = prima.coerceIn(5, 240), sempre = sempre, attivo = attivo)

/** La riga nelle impostazioni: "Metromare delle 07:48 da Acilia" / "nei giorni feriali · 45 min prima". */
fun titoloMioTreno(t: MioTreno): String = tx("{0} delle {1} da {2}", t.nomeLinea.ifEmpty { tx("Treno") }, testoMinutiDelGiorno(t.minuti), t.stazione)

fun sottoMioTreno(t: MioTreno): String =
    listOf((if (t.capolinea.isEmpty()) "" else tx("verso {0}", t.capolinea)), testoGiorni(t.giorni), TestiMioTreno.prima(t.prima)).filter { it.isNotEmpty() }.joinToString(" · ")

/**
 * Per l'iPhone: le notifiche da programmare in anticipo, che invitano a guardare. Quando l'app riesce a
 * controllare le toglie o le cambia. L'id e' "treno-<id>@<partenza>".
 */
fun notificheMieiTreni(elenco: List<MioTreno>, adessoMs: Long, massimo: Int = 12): List<NotificaPromemoria> = elenco.flatMap { t ->
    var da = adessoMs
    val volte = ArrayList<Long>()
    while (volte.size < 5) {
        val parte = prossimaPartenza(t, da) ?: break
        volte.add(parte)
        da = parte + DOPO_MS
    }
    volte.map { parte ->
        NotificaPromemoria("treno-" + t.id + "@" + parte, parte - t.prima * 60_000L, tx("{0} delle {1}", t.nomeLinea, oraARoma(parte)), tx("Tocca per vedere se è in orario prima di uscire."), "fermata:" + t.fermataId, "")
    }.filter { it.alleMs > adessoMs }
}.sortedBy { it.alleMs }.take(massimo)
