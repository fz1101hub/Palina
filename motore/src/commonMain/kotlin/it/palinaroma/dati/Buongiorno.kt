package it.palinaroma.dati

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.plus

/*
 * Il buongiorno: una notifica al mattino, prima di uscire. Se il tragitto di sempre e'
 * regolare e a che ora uscire, se piove, se c'e' sciopero o un blocco del traffico. Si puo'
 * spegnere (anche dalla notifica stessa). Qui cosa dire e quando; le app la programmano.
 * Android la prepara all'ora giusta; l'iPhone, che da chiuso non puo', la prepara prima e la
 * rifa' ogni volta che riesce: per questo [Buongiorno.notifica] vale anche per domani.
 */

data class SceltaBuongiorno(
    val attivo: Boolean = true,
    /** 1 = lunedi'. */
    val giorni: Set<Int> = Promemoria.FERIALI,
    /** Minuti dalla mezzanotte. */
    val minuti: Int = 7 * 60 + 15,
    /** Il tragitto salvato; vuoto: il primo. */
    val tragittoId: String = "",
    /** Arrivare entro (minuti dalla mezzanotte), o -1: il primo che parte dopo la notifica. */
    val entro: Int = -1,
)

object CodificaBuongiorno {
    fun scrivi(s: SceltaBuongiorno): String =
        ScriviJson.testo(mapOf("attivo" to s.attivo, "giorni" to s.giorni.sorted(), "minuti" to s.minuti, "tragitto" to s.tragittoId, "entro" to s.entro))

    /** Senza niente di salvato vale la scelta di partenza: acceso, nei feriali alle 7:15. */
    fun leggi(json: String?): SceltaBuongiorno {
        if (json.isNullOrBlank()) return SceltaBuongiorno()
        return try {
            val o = Json.leggi(json).comeOggetto()
            SceltaBuongiorno(
                o["attivo"] as? Boolean ?: true,
                (o["giorni"] as? List<*>)?.mapNotNull { (it as? Number)?.toInt()?.takeIf { g -> g in 1..7 } }?.toSet() ?: Promemoria.FERIALI,
                o.numero("minuti")?.toInt()?.takeIf { it in 0 until 24 * 60 } ?: (7 * 60 + 15),
                o.testo("tragitto").orEmpty(),
                o.numero("entro")?.toInt()?.takeIf { it in 0 until 24 * 60 } ?: -1,
            )
        } catch (_: Exception) {
            SceltaBuongiorno()
        }
    }
}

object TestiBuongiorno {
    val TITOLO: String get() = tx("Buongiorno")
    val SPIEGAZIONE: String get() = tx("Una notifica al mattino: se il tuo tragitto è regolare, a che ora uscire, se piove, se c'è sciopero o un blocco del traffico.")
    val ORA: String get() = tx("A che ora")
    val TRAGITTO: String get() = tx("Tragitto")
    val PRIMO: String get() = tx("Il primo dei salvati")
    val ENTRO: String get() = tx("Devo arrivare entro")
    val QUANDO_CAPITA: String get() = tx("Non importa")
    val SPEGNI: String get() = tx("Non mandarmelo più")
    val PROVA: String get() = tx("Prova adesso")
    val SENZA_TRAGITTI: String get() = tx("Salva un tragitto (per esempio da casa al lavoro) e ti dico anche quando uscire.")
    val NIENTE: String get() = tx("Adesso non riesco a prepararlo: controlla la connessione.")
}

/** La notifica pronta. */
data class NotificaBuongiorno(
    val alleMs: Long,
    val titolo: String,
    val testo: String,
    /** "tragitto:<id>" o "home". */
    val apri: String,
)

/** Le prossime [quante] mattine (millisecondi). */
fun prossimiBuongiorno(s: SceltaBuongiorno, adessoMs: Long, quante: Int = 1): List<Long> {
    if (!s.attivo || s.giorni.isEmpty()) return emptyList()
    val oggi = giornoARoma(adessoMs)
    return (0..14).asSequence().map { oggi.plus(DatePeriod(days = it)) }.filter { it.dayOfWeek.isoDayNumber in s.giorni }
        .map { secondiARoma(it, s.minuti / 60, s.minuti % 60) * 1000 }.filter { it > adessoMs }.take(quante).toList()
}

fun tragittoDelBuongiorno(s: SceltaBuongiorno, salvati: List<TragittoSalvato>): TragittoSalvato? =
    salvati.firstOrNull { it.id == s.tragittoId } ?: salvati.firstOrNull()

/** Quello che si sa per la mattina, senza rete: i testi si compongono da qui (vedi BuongiornoTest). */
data class MattinaBuongiorno(
    val alleMs: Long,
    val nomeTragitto: String?,
    val tragittoId: String?,
    val tragitto: Tragitto?,
    /** Cosa non va sulle linee del tragitto: "Metro A · Chiusa stazione Re di Roma". */
    val problemi: List<String>,
    /** Si sono potuti guardare gli avvisi. */
    val avvisiLetti: Boolean,
    val sciopero: Sciopero?,
    val pioggia: Pair<Long, Long>?,
    val blocco: BloccoTraffico?,
    /** Preparata da piu' di un'ora e mezza: si dice. */
    val preparataMs: Long,
)

private const val VECCHIA_MS = 90 * 60_000L

/** Il testo; null se non c'e' niente che valga una notifica (senza un tragitto la pioggia da sola non basta). */
fun componiBuongiorno(m: MattinaBuongiorno): NotificaBuongiorno? {
    val righe = ArrayList<String>()
    val t = m.tragitto
    if (t != null) {
        val mezzi = t.mezzi.joinToString(" → ") { it.linea.ifEmpty { it.nomeMezzo } }.ifEmpty { tx("A piedi") }
        righe += tx("{0}: esci alle {1} con {2}, arrivi alle {3}.", m.nomeTragitto.orEmpty(), oraARoma(t.partenza), mezzi, oraARoma(t.arrivo))
    }
    righe += m.problemi.take(2)
    if (m.sciopero != null) righe += listOfNotNull(tx("Sciopero oggi"), m.sciopero.fasce ?: m.sciopero.titolo).joinToString(": ")
    if (m.pioggia != null) {
        val (da, a) = m.pioggia
        righe += if (da <= m.alleMs) tx("Piove fino alle {0} circa: prendi l'ombrello.", oraARoma(a)) else tx("Piove dalle {0} alle {1} circa: prendi l'ombrello.", oraARoma(da), oraARoma(a))
    }
    if (m.blocco != null) righe += tx("Domenica ecologica.") + " " + testoBlocco(m.blocco)
    if (t == null && m.problemi.isEmpty() && m.sciopero == null && m.blocco == null) return null
    val titolo = when {
        m.sciopero != null -> tx("Buongiorno: oggi c'è sciopero")
        m.problemi.isNotEmpty() -> tx("Buongiorno: attenzione al tuo tragitto")
        m.blocco != null -> tx("Buongiorno: oggi domenica ecologica")
        m.pioggia != null -> tx("Buongiorno: oggi piove")
        t != null && m.avvisiLetti && m.alleMs - m.preparataMs < VECCHIA_MS -> tx("Buongiorno: tutto regolare")
        else -> tx("Buongiorno")
    }
    if (m.alleMs - m.preparataMs >= VECCHIA_MS) righe += tx("Preparato alle {0}: tocca per i ritardi di adesso.", oraARoma(m.preparataMs))
    return NotificaBuongiorno(m.alleMs, titolo, righe.joinToString("\n"), m.tragittoId?.let { "tragitto:$it" } ?: "home")
}

/** Gli effetti che cambiano la mattina: sospeso, ridotto, ritardi, stazione chiusa. Una deviazione vale solo se comincia oggi. */
private fun conta(a: AvvisoServizio, alle: Long): Boolean {
    if (eUnoSciopero(a) || !a.attivo(alle)) return false
    if (a.effetto in setOf(1, 2, 3, EFFETTO_STAZIONE_CHIUSA)) return true
    val inizio = a.periodi.map { it.first }.filter { it in 1..alle }.maxOrNull() ?: return false
    return alle - inizio < 24 * 3600
}

/** Cosa non va all'ora [alle] (secondi) sulle [linee] (id -> nome). */
fun problemiDelTragitto(avvisi: List<AvvisoServizio>, linee: Map<String, String>, alle: Long, fresca: Boolean): List<String> =
    avvisi.filter { a -> conta(a, alle) && a.linee.any { it in linee } && (fresca || a.periodi.any { it.second == 0L || it.second > alle }) }
        .sortedBy { it.effetto }.map { a ->
            val mie = a.linee.filter { it in linee }.map { linee.getValue(it) }.distinct()
            val titolo = pulisciTestoAvviso(testoInLingua(a.titolo)).replace('\n', ' ')
            // "Metro A, chiusa stazione Re di Roma" dice gia' la linea
            if (mie.any { titolo.startsWith(it) }) titolo else mie.joinToString(", ") + " · " + titolo
        }.distinct()

object Buongiorno {
    /**
     * La notifica delle [alleMs], preparata adesso ([adessoMs], anche la sera prima). [posizione]:
     * per i tragitti che partono da dove sei. Null se non c'e' niente da dire.
     */
    suspend fun notifica(s: SceltaBuongiorno, salvati: List<TragittoSalvato>, orario: Orario?, posizione: Punto?, alleMs: Long, adessoMs: Long = adessoMs()): NotificaBuongiorno? = coroutineScope {
        val salvato = tragittoDelBuongiorno(s, salvati)
        val giorno = giornoARoma(alleMs)
        val fresca = alleMs - adessoMs < VECCHIA_MS
        val viaggio = async { salvato?.let { tranquillo { cerca(it, s, orario, posizione, alleMs) } } }
        val avvisi = async { tranquillo { withTimeoutOrNull(12_000) { AvvisiRoma.tutti() } } }
        // metro e scioperi sono solo nelle notizie del sito: se non si leggono non si puo' dire "tutto regolare"
        val notizie = async { tranquillo { withTimeoutOrNull(12_000) { Infomobilita.inCorso() } } }
        val meteo = async { tranquillo { Meteo.previsioni() } }
        val ztl = async { tranquillo { withTimeoutOrNull(12_000) { Ztl.situazione(adessoMs) } } }
        val t = viaggio.await()
        val tutti = avvisi.await()
        val problemi = if (t != null && orario != null && !tutti.isNullOrEmpty()) {
            val linee = tranquillo { withContext(dispatcherDati) { lineeDelTragitto(orario, t) } }.orEmpty()
            problemiDelTragitto(tutti, linee, alleMs / 1000, fresca)
        } else {
            emptyList()
        }
        componiBuongiorno(
            MattinaBuongiorno(
                alleMs, salvato?.nome, salvato?.id, t, problemi, orario != null && !tutti.isNullOrEmpty() && notizie.await() != null,
                tutti?.let { a -> scioperi(a, alleMs / 1000).firstOrNull { it.oggi } },
                // fino a sera: chi esce la mattina torna nel pomeriggio
                meteo.await()?.let { quandoPiove(it, alleMs, secondiARoma(giorno, 20, 0) * 1000) },
                ztl.await()?.blocchi?.firstOrNull { it.giorno == giorno },
                adessoMs,
            ),
        )
    }

    private suspend fun cerca(t: TragittoSalvato, s: SceltaBuongiorno, orario: Orario?, posizione: Punto?, alleMs: Long): Tragitto? {
        val da = if (t.partenza.tipo == TipoLuogo.POSIZIONE) posizione?.let { Luogo(tx("La mia posizione"), "", it.lat, it.lon, TipoLuogo.POSIZIONE) } ?: return null else t.partenza
        val entro = if (s.entro >= 0) secondiARoma(giornoARoma(alleMs), s.entro / 60, s.entro % 60) * 1000 else -1L
        if (entro > alleMs) {
            val r = cercaTragitti(da, t.arrivo, entro, true, orario)
            r.tragitti.filter { it.partenza >= alleMs && it.arrivo <= entro + 60_000 }.maxByOrNull { it.partenza }?.let { return it }
        }
        // un quarto d'ora per prepararsi, se non si e' detto quando bisogna arrivare
        val r = cercaTragitti(da, t.arrivo, alleMs + if (entro > 0) 0 else 15 * 60_000, false, orario)
        return r.tragitti.minByOrNull { it.arrivo } ?: r.soloAPiedi
    }

    private suspend fun <T> tranquillo(f: suspend () -> T): T? = try {
        f()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
}

/** Per l'iPhone e il sito: la scelta come testo, senza eccezioni. */
class MotoreBuongiorno {
    fun leggi(json: String?): SceltaBuongiorno = CodificaBuongiorno.leggi(json)

    fun scrivi(attivo: Boolean, giorni: List<Int>, minuti: Int, tragittoId: String, entro: Int): String =
        CodificaBuongiorno.scrivi(SceltaBuongiorno(attivo, giorni.toSet(), minuti, tragittoId, entro))

    fun prossimi(s: SceltaBuongiorno, adessoMs: Long, quante: Int): List<Long> = prossimiBuongiorno(s, adessoMs, quante)

    suspend fun notifica(s: SceltaBuongiorno, salvati: List<TragittoSalvato>, orario: Orario?, posizione: Punto?, alleMs: Long, adessoMs: Long): NotificaBuongiorno? =
        try {
            Buongiorno.notifica(s, salvati, orario, posizione, alleMs, adessoMs)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
}
