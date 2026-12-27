package it.palinaroma.dati

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull

/*
 * Se piove, prima i tragitti con meno strada a piedi. Le previsioni sono di Open-Meteo
 * (gratuito per le app non commerciali, dati CC BY 4.0: va citato). Si chiedono sempre per
 * il centro di Roma: la posizione non esce dal telefono.
 */

/** Un'ora di previsione: quando comincia (secondi), quanta pioggia (mm) e quanto e' probabile (%). */
data class OraDiPioggia(val inizio: Long, val millimetri: Double, val probabilita: Int)

fun leggiMeteo(json: String): List<OraDiPioggia> {
    val ore = Json.leggi(json).comeOggetto().oggetto("hourly") ?: return emptyList()
    fun numeri(chiave: String): List<Double?> = (ore[chiave] as? List<*>).orEmpty().map { (it as? Number)?.toDouble() }
    val tempi = numeri("time")
    val mm = numeri("precipitation")
    val prob = numeri("precipitation_probability")
    return tempi.mapIndexedNotNull { i, t ->
        // Open-Meteo alle 16 dice quanta ne cade tra le 15 e le 16
        t?.let { OraDiPioggia(it.toLong() - 3600, mm.getOrNull(i) ?: 0.0, (prob.getOrNull(i) ?: 0.0).toInt()) }
    }
}

/** All'ora [istanteMs] piove: almeno due decimi di millimetro, e piu' probabile che no. */
fun pioveAlle(previsioni: List<OraDiPioggia>, istanteMs: Long): Boolean {
    val s = istanteMs / 1000
    val ora = previsioni.lastOrNull { it.inizio <= s }?.takeIf { s - it.inizio < 3600 } ?: return false
    return ora.millimetri >= 0.2 && ora.probabilita >= 50
}

object Meteo {
    const val FONTE = "Open-Meteo.com"
    const val SITO = "https://open-meteo.com/"

    /** Le ore passate servono per quella in corso. */
    const val URL = "https://api.open-meteo.com/v1/forecast?latitude=41.90&longitude=12.50" +
        "&hourly=precipitation,precipitation_probability&timeformat=unixtime&forecast_days=3"

    private val memoria = FeedInMemoria(
        validitaMs = 30 * 60_000L,
        tolleranzaMs = 3 * 60 * 60_000L,
        scarica = { etag, modificato -> scaricaFeed(URL, etag, modificato) },
        decodifica = { leggiMeteo(it.decodeToString()) },
    )

    private var diProva: Boolean? = null

    /** Per le prove su emulatore e simulatore: piove (o no) sempre; null, di nuovo le previsioni. */
    fun prova(piove: Boolean?) {
        diProva = piove
    }

    // la lettura va avanti anche se chi cerca non l'aspetta piu': serve alla ricerca dopo
    private val ambito = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var lettura: Deferred<List<OraDiPioggia>?>? = null
    private var fallita = 0L

    /** Comincia a leggere le previsioni mentre si cercano i tragitti (se non si riesce si riprova dopo cinque minuti). */
    fun prepara() {
        if (diProva != null || lettura?.isActive == true || adessoMs() - fallita in 0..5 * 60_000L) return
        lettura = ambito.async {
            try {
                memoria.ottieni()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                fallita = adessoMs()
                null
            }
        }
    }

    /** Le previsioni dei prossimi tre giorni (null se non si leggono): per il buongiorno, che puo' aspettare. */
    suspend fun previsioni(): List<OraDiPioggia>? {
        diProva?.let { piove ->
            val ora = adessoMs() / 3600_000 * 3600
            return (0 until 48).map { OraDiPioggia(ora + it * 3600, if (piove && it in 1..3) 1.2 else 0.0, if (piove) 80 else 5) }
        }
        prepara()
        return withTimeoutOrNull(8_000) { lettura?.await() }
    }

    /**
     * Se non si sa (senza rete, o Open-Meteo e' lento) non piove: i tragitti restano come
     * sempre. Quelli gia' pronti aspettano le previsioni al massimo un secondo.
     */
    suspend fun piove(istanteMs: Long): Boolean {
        diProva?.let { return it }
        prepara()
        return withTimeoutOrNull(1_000) { lettura?.await() }?.let { pioveAlle(it, istanteMs) } ?: false
    }
}

/** Da quando a quando piove tra [dal] e [al] (millisecondi): il primo rovescio, con pause fino a un'ora. Null se resta asciutto. */
fun quandoPiove(previsioni: List<OraDiPioggia>, dal: Long, al: Long): Pair<Long, Long>? {
    val bagnate = previsioni.filter { it.millimetri >= 0.2 && it.probabilita >= 50 && (it.inizio + 3600) * 1000 > dal && it.inizio * 1000 < al }.sortedBy { it.inizio }
    val prima = bagnate.firstOrNull() ?: return null
    var fine = prima.inizio + 3600
    for (o in bagnate) if (o.inizio <= fine + 3600) fine = maxOf(fine, o.inizio + 3600)
    return maxOf(prima.inizio * 1000, dal) to minOf(fine * 1000, al)
}

object TestiPioggia {
    val TITOLO: String get() = tx("Se piove, meno strada a piedi")
    val SPIEGAZIONE: String get() = tx("Con la pioggia i tragitti con meno strada a piedi vengono per primi. Le previsioni sono di Open-Meteo per il centro di Roma: la tua posizione non serve.")
    val NOTA: String get() = tx("Piove: prima i tragitti con meno strada a piedi. Meteo: {0}", Meteo.FONTE)
}

/** Con la pioggia un minuto a piedi pesa come quattro di attesa: vince chi cammina poco, ma non chi parte tra un'ora. */
private const val PESO_PIOGGIA = 4

fun ordinaConPioggia(tragitti: List<Tragitto>): List<Tragitto> =
    tragitti.sortedWith(compareBy({ it.arrivo + it.minutiAPiedi * PESO_PIOGGIA * 60_000L }, { it.partenza }))
