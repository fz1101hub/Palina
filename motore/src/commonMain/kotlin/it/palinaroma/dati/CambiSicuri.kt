package it.palinaroma.dati

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sqrt

/*
 * Quanto e' sicuro un cambio: il margine tra quando si scende (e si cammina) e quando passa il mezzo dopo,
 * confrontato con quanto di solito tardano le due linee (Affidabilita.kt) o con il tempo reale. Si dice solo
 * quando il cambio e' stretto o a rischio, e se perderlo costa davvero: con la metro ogni 5 minuti no.
 */

enum class LivelloCambio { STRETTO, RISCHIO }

/** Un cambio da tenere d'occhio. [tratto]: l'indice del mezzo che si potrebbe perdere. */
data class CambioTragitto(
    val tratto: Int,
    val livello: LivelloCambio,
    /** Quante volte su cento riesce. */
    val riesce: Int,
    /** I minuti di margine, a piedi gia' tolti. */
    val margine: Int,
    /** Per la carta: "Cambio stretto a Termini: 3 min". */
    val breve: String,
    /** Per il dettaglio: "Cambio stretto: hai 3 min di margine. Se lo perdi, il prossimo 64 è alle 08:22." */
    val testo: String,
) {
    val aRischio: Boolean get() = livello == LivelloCambio.RISCHIO
}

private const val SICURO = 0.85
private const val STRETTO = 0.70

/** Se quello dopo passa entro questi secondi, perdere il cambio non e' un guaio. */
private const val SUBITO_DOPO_S = 6 * 60

/** Il ritardo atteso e quanto puo' ballare, in secondi. */
internal class Ritardo(val medio: Double, val scarto: Double)

/** Il quantile della normale (Acklam, basta una cifra): quante volte lo scarto sta sotto [p]. */
private fun scartiPer(p: Double): Double {
    // si cerca per bisezione: serve di rado e su pochi numeri
    var basso = -4.0
    var alto = 4.0
    repeat(40) {
        val m = (basso + alto) / 2
        if (sottoLaNormale(m) < p) basso = m else alto = m
    }
    return (basso + alto) / 2
}

/** La probabilita' che una normale stia sotto [z] (Abramowitz e Stegun 26.2.17). */
internal fun sottoLaNormale(z: Double): Double {
    val x = abs(z)
    val t = 1 / (1 + 0.2316419 * x)
    val coda = 0.3989422804 * exp(-x * x / 2) * t * (0.319381530 + t * (-0.356563782 + t * (1.781477937 + t * (-1.821255978 + t * 1.330274429))))
    return if (z >= 0) 1 - coda else coda
}

/** Quanto tarda di solito il mezzo di [t] rispetto all'ora scritta nel tragitto. */
internal fun ritardoAtteso(t: Tratto, d: DatiAffidabilita?, adessoMs: Long): Ritardo {
    val manca = ((t.arrivo - adessoMs) / 1000.0).coerceAtLeast(0.0)
    // il ritardo di adesso e' gia' nell'ora scritta: resta quello che puo' succedere da qui all'arrivo
    if (t.tempoReale) return Ritardo(0.0, (45 + 0.06 * manca).coerceAtMost(240.0))
    if (t.modo == "SUBWAY") return Ritardo(20.0, 50.0)
    if (famigliaMezzo(t.modo) == "RAIL") return Ritardo(45.0, 110.0)
    val v = if (Rete.daTransitous(t.lineaId) == Rete.ROMA) codiceDaTransitous(t.lineaId)?.let { d?.linee?.get(it) }?.get(chiaveFascia(t.partenza)) else null
    if (v == null) return Ritardo(90.0, 190.0)
    val medio = v[1].toDouble()
    // con quante corse oltre i 5 minuti si ricava quanto balla
    val oltre = (v[3] / 100.0).coerceIn(0.005, 0.6)
    val z = scartiPer(1 - oltre)
    val scarto = if (z > 0.15) (300 - medio) / z else 240.0
    return Ritardo(medio, scarto.coerceIn(60.0, 420.0))
}

/** Quante volte (0-1) si riesce a prendere [poi] scendendo da [prima], con [aPiedi] secondi di strada. */
internal fun probabilitaCambio(prima: Tratto, poi: Tratto, aPiedi: Int, d: DatiAffidabilita?, adessoMs: Long): Double {
    val margine = (poi.partenza - prima.arrivo) / 1000.0 - aPiedi
    val a = ritardoAtteso(prima, d, adessoMs)
    val b = ritardoAtteso(poi, d, adessoMs)
    // un treno (o la metro) non parte prima dell'ora scritta; un bus puo' anche passare in anticipo
    val treno = poi.modo == "SUBWAY" || famigliaMezzo(poi.modo) == "RAIL"
    val medioPoi = if (treno) 0.0 else b.medio
    val scartoPoi = if (treno) 20.0 else b.scarto
    return sottoLaNormale((margine + medioPoi - a.medio) / sqrt(a.scarto * a.scarto + scartoPoi * scartoPoi))
}

/** I cambi di [t] da tenere d'occhio. [prossimo]: quando passa la corsa dopo di un tratto (ms), se si sa. */
fun cambiDaGuardare(t: Tragitto, d: DatiAffidabilita?, adessoMs: Long, prossimo: (Tratto) -> Long?): List<CambioTragitto> {
    val trovati = ArrayList<CambioTragitto>()
    var prima: Tratto? = null
    var aPiedi = 0
    var fermata = false
    for ((i, tr) in t.tratti.withIndex()) {
        if (t.sosta?.tratto == i) fermata = true
        if (tr.aPiedi) {
            aPiedi += tr.durata
            continue
        }
        val sceso = prima
        val strada = aPiedi
        val conSosta = fermata
        prima = tr
        aPiedi = 0
        fermata = false
        // con una sosta in mezzo il tempo lo ha scelto la persona; un viaggio gia' passato quel punto non serve
        if (sceso == null || conSosta || sceso.cancellato || tr.cancellato || tr.partenza < adessoMs) continue
        // nelle prove delle schermate ogni cambio e' stretto: quelli veri dipendono dall'ora
        val finto = OpzioniFermata.prova
        if (tr.modo == "SUBWAY" && !finto) continue
        val p = if (finto) (SICURO + STRETTO) / 2 else probabilitaCambio(sceso, tr, strada, d, adessoMs)
        if (p >= SICURO) continue
        val dopo = prossimo(tr)
        if (!finto && dopo != null && dopo - tr.partenza <= SUBITO_DOPO_S * 1000L) continue
        val margine = (((tr.partenza - sceso.arrivo) / 1000 - strada) / 60).toInt().coerceAtLeast(0)
        val livello = if (p >= STRETTO) LivelloCambio.STRETTO else LivelloCambio.RISCHIO
        val dove = tr.da.nome
        val nome = tr.linea.ifEmpty { tr.nomeMezzo }
        val seLoPerdi = when {
            dopo == null -> ""
            else -> " " + tx("Se lo perdi, il prossimo {0} è alle {1}.", nome, oraARoma(dopo))
        }
        trovati += CambioTragitto(
            i, livello, (p * 100).toInt(), margine,
            if (livello == LivelloCambio.STRETTO) tx("Cambio stretto a {0}: {1} min", dove, margine) else tx("Cambio a rischio a {0}: {1} min", dove, margine),
            (if (livello == LivelloCambio.STRETTO) txn("Cambio stretto: hai {0} minuto di margine.", "Cambio stretto: hai {0} minuti di margine.", margine)
            else txn("Cambio a rischio: hai {0} minuto di margine, e un ritardo basta a perderlo.", "Cambio a rischio: hai {0} minuti di margine, e un ritardo basta a perderlo.", margine)) + seLoPerdi,
        )
    }
    return trovati
}

/** La corsa dopo di [t] alla stessa fermata, dall'orario (ms); null se non si sa o e' l'ultima. */
fun corsaDopo(rete: ReteOraria, t: Tratto): Long? {
    if (t.da.lat.isNaN() || t.da.lon.isNaN()) return null
    val linea = when (Rete.daTransitous(t.lineaId)) {
        Rete.ROMA -> codiceDaTransitous(t.lineaId)
        Rete.COTRAL_TRENI -> candidatiLinea(t.lineaId).firstOrNull { it.startsWith(Rete.COTRAL_TRENI.prefisso) }
        else -> null
    } ?: return null
    val da = rete.secondi(t.partenzaPrevista) + 60
    var prima = Int.MAX_VALUE
    for ((f, _) in rete.vicinoA(t.da.lat, t.da.lon, 90.0)) {
        for (codice in rete.passanoDa[f]) {
            val s = rete.schemi[codice / ReteOraria.PASSO]
            val i = codice % ReteOraria.PASSO
            if (s.linea.id != linea || i >= s.fermate.size - 1) continue
            // nella direzione giusta: piu' avanti passa vicino a dove si scende
            val scende = (i + 1 until s.fermate.size).any { j ->
                val g = rete.fermate[s.fermate[j]]
                metriVicini(g.lat, g.lon, t.a.lat, t.a.lon) < 120
            }
            if (!scende) continue
            val k = s.primaCorsa(i, da).takeIf { it >= 0 } ?: continue
            prima = minOf(prima, s.passaggio(s.partenze[k], i))
        }
    }
    return if (prima == Int.MAX_VALUE) null else rete.istante(prima)
}

/** Per ogni tragitto ([Tragitto.chiave]) i cambi stretti o a rischio. Senza dati nuovi va comunque: usa quelli tipici. */
suspend fun cambiDeiTragitti(orario: Orario, tragitti: List<Tragitto>, d: DatiAffidabilita?, adessoMs: Long = adessoMs()): Map<String, List<CambioTragitto>> = try {
    val conCambi = tragitti.filter { it.mezzi.size > 1 }
    if (conCambi.isEmpty()) {
        emptyMap()
    } else {
        withContext(dispatcherDati) {
            val reti = HashMap<String, ReteOraria?>()
            conCambi.associate { t ->
                val g = giornoDiServizio(t.partenza)
                // nel browser leggere tutto l'orario ferma la pagina: si fa a meno della corsa dopo
                val rete = if (Collegamento.sistema == Sistema.WEB) null else reti.getOrPut(g.toString()) { orario.caricaReteOraria(g) }
                t.chiave to cambiDaGuardare(t, d, adessoMs) { tr -> rete?.let { corsaDopo(it, tr) } }
            }.filterValues { it.isNotEmpty() }
        }
    }
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    emptyMap()
}

/** Il cambio piu' a rischio, per la carta. */
fun peggiore(cambi: List<CambioTragitto>?): CambioTragitto? = cambi?.minByOrNull { it.riesce }
