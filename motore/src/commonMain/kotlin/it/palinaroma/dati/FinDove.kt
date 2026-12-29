package it.palinaroma.dati

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/*
 * "Fin dove arrivo": da un punto e a una certa ora, le zone di Roma dove si arriva in 15, 30 e 45
 * minuti con i mezzi. Si calcola nel telefono con l'orario programmato (vedi TragittiLocali.kt):
 * quando si arriva a ogni fermata, piu' la strada a piedi da li', su una griglia; i contorni
 * diventano le zone colorate sulla mappa.
 */

/** Una zona: il contorno e i buchi (dove non si arriva in tempo, dentro una zona dove si arriva). */
data class ZonaRaggio(val fuori: List<Punto>, val buchi: List<List<Punto>>)

/** Dove si arriva entro [minuti]. */
data class FasciaRaggio(
    val minuti: Int,
    val parti: List<ZonaRaggio>,
    /** "42 km²". */
    val area: String,
    /** "Entro 30 minuti: 42 km², 512 fermate". */
    val testo: String,
)

/** Una stazione dove si arriva. */
data class MetaRaggio(val luogo: Luogo, val nome: String, val minuti: Int, /** "in 24 min". */ val testo: String, val fascia: Int)

/** Con "Adesso" le zone di qualche minuto fa sono ancora quelle; dopo si ricalcola. */
private const val RAGGIO_VALE_MS = 5 * 60_000L

/** [messaggio]: perche' non c'e' niente (allora [fasce] e' vuoto). [istante]: quando si parte, [da]: da dove. */
data class EsitoRaggio(
    val fasce: List<FasciaRaggio>,
    val mete: List<MetaRaggio>,
    val istante: Long,
    val nota: String,
    val messaggio: String?,
    val da: Luogo = Luogo.posizione(),
    /** Le linee evitate quando si e' calcolato: con altre le zone cambiano. */
    val evitate: String = chiaviEvitateAdesso(),
) {
    fun meteDi(fascia: Int): List<MetaRaggio> = mete.filter { it.fascia == fascia }

    /** Riaprendo la schermata vale ancora: si parte dallo stesso posto e alla stessa ora ([scelto]; null: adesso). */
    fun ancoraBuono(da: Luogo, scelto: Long?, adessoMs: Long): Boolean =
        fasce.isNotEmpty() && evitate == chiaviEvitateAdesso() && da.haCoordinate && this.da.haCoordinate && metriVicini(this.da.lat, this.da.lon, da.lat, da.lon) < 200 &&
            (if (scelto != null && scelto > adessoMs) istante == scelto else adessoMs - istante in 0 until RAGGIO_VALE_MS)
}

object TestiRaggio {
    val TITOLO: String get() = tx("Fin dove arrivo")
    val SPIEGAZIONE: String get() = tx("Le zone di Roma dove arrivi in 15, 30 e 45 minuti con i mezzi. Si calcola nel telefono, con gli orari programmati.")
    val DA: String get() = tx("Parti da")
    val CALCOLO: String get() = tx("Calcolo fin dove arrivi…")
    val METE: String get() = tx("Le stazioni che raggiungi")
    val TRAGITTO: String get() = tx("Apri il tragitto")
    fun entro(minuti: Int): String = tx("Entro {0} minuti", minuti)
}

/** Le fasce, dalla piu' vicina. */
val FASCE_RAGGIO: List<Int> = listOf(15, 30, 45)

/** Dopo l'ultimo mezzo si cammina al massimo un quarto d'ora. */
private const val PIEDI_DOPO_S = 15 * 60

/** Il lato di una cella della griglia. */
private const val CELLA_M = 120.0

/** Le zone piu' piccole di cosi' (e i buchi) sono rumore della griglia. */
private const val ZONA_MINIMA_M2 = 25_000.0
private const val BUCO_MINIMO_M2 = 120_000.0

/** Quanto si puo' raddrizzare un contorno. */
private const val TOLLERANZA_M = 22.0

private const val GRADO_M = 111_320.0

/** Una griglia di tempi (secondi dalla partenza) intorno a dove si arriva. Le righe vanno da sud a nord. */
internal class GrigliaTempi(val lat0: Double, val lon0: Double, val righe: Int, val colonne: Int, private val coseno: Double) {
    val tempi = IntArray(righe * colonne) { Int.MAX_VALUE }

    /** Da [lat], [lon] raggiunto dopo [dopo] secondi, a piedi per al massimo [piedi] secondi. */
    fun cammina(lat: Double, lon: Double, dopo: Int, piedi: Int) {
        val y = (lat - lat0) * GRADO_M / CELLA_M
        val x = (lon - lon0) * GRADO_M * coseno / CELLA_M
        // quanto ci si allontana in linea d'aria, in celle
        val raggio = piedi / secondiPerCella
        for (r in max(0, floor(y - raggio).toInt())..min(righe - 1, (y + raggio).toInt() + 1)) {
            for (c in max(0, floor(x - raggio).toInt())..min(colonne - 1, (x + raggio).toInt() + 1)) {
                val dy = r - y
                val dx = c - x
                val s = kotlin.math.sqrt(dy * dy + dx * dx) * secondiPerCella
                // una cella oltre il limite serve a disegnare il contorno al posto giusto (non oltre il quarto d'ora a piedi)
                if (s > piedi + secondiPerCella || (s > piedi && piedi == PIEDI_DOPO_S)) continue
                val t = dopo + s.toInt()
                val i = r * colonne + c
                if (t < tempi[i]) tempi[i] = t
            }
        }
    }

    private val secondiPerCella = secondiAPiedi(1000.0) / 1000.0 * CELLA_M

    fun punto(riga: Double, colonna: Double): Punto = Punto(lat0 + riga * CELLA_M / GRADO_M, lon0 + colonna * CELLA_M / (GRADO_M * coseno))

    /**
     * I contorni di dove si arriva entro [limite] secondi, in celle (riga, colonna): antiorari quelli
     * esterni, orari i buchi. "Marching squares": per ogni quadrato di quattro punti della griglia il
     * pezzo di contorno che lo attraversa, col dentro a sinistra.
     */
    fun contorni(limite: Int): List<List<DoubleArray>> {
        // il bordo della griglia e' sempre fuori: ogni contorno si chiude
        fun dentro(r: Int, c: Int) = r > 0 && c > 0 && r < righe - 1 && c < colonne - 1 && tempi[r * colonne + c] <= limite
        val prossimo = IntArray(righe * colonne * 2) { -1 }
        fun orizzontale(r: Int, c: Int) = (r * colonne + c) * 2
        fun verticale(r: Int, c: Int) = (r * colonne + c) * 2 + 1
        for (r in 0 until righe - 1) {
            for (c in 0 until colonne - 1) {
                val caso = (if (dentro(r, c)) 1 else 0) + (if (dentro(r, c + 1)) 2 else 0) + (if (dentro(r + 1, c + 1)) 4 else 0) + (if (dentro(r + 1, c)) 8 else 0)
                if (caso == 0 || caso == 15) continue
                val sotto = orizzontale(r, c)
                val destra = verticale(r, c + 1)
                val sopra = orizzontale(r + 1, c)
                val sinistra = verticale(r, c)
                fun va(da: Int, a: Int) {
                    prossimo[da] = a
                }
                when (caso) {
                    1 -> va(sotto, sinistra)
                    2 -> va(destra, sotto)
                    3 -> va(destra, sinistra)
                    4 -> va(sopra, destra)
                    // due angoli opposti: si tengono separati
                    5 -> { va(sotto, sinistra); va(sopra, destra) }
                    6 -> va(sopra, sotto)
                    7 -> va(sopra, sinistra)
                    8 -> va(sinistra, sopra)
                    9 -> va(sotto, sopra)
                    10 -> { va(destra, sotto); va(sinistra, sopra) }
                    11 -> va(destra, sopra)
                    12 -> va(sinistra, destra)
                    13 -> va(sotto, destra)
                    14 -> va(sinistra, sotto)
                }
            }
        }
        fun valore(r: Int, c: Int): Double = if (dentro(r, c)) tempi[r * colonne + c].toDouble() else {
            // un punto mai raggiunto vale appena fuori: il contorno resta vicino a dove si arriva
            val t = tempi[r * colonne + c]
            if (t <= limite || t > limite + 2 * secondiPerCella) limite + 2 * secondiPerCella else t.toDouble()
        }
        fun posto(lato: Int): DoubleArray {
            val i = lato / 2
            val r = i / colonne
            val c = i % colonne
            val r2 = if (lato % 2 == 1) r + 1 else r
            val c2 = if (lato % 2 == 1) c else c + 1
            val a = valore(r, c)
            val b = valore(r2, c2)
            val quota = if (abs(b - a) < 1e-6) 0.5 else ((limite + 0.5 - a) / (b - a)).coerceIn(0.02, 0.98)
            return doubleArrayOf(r + (r2 - r) * quota, c + (c2 - c) * quota)
        }
        val anelli = ArrayList<List<DoubleArray>>()
        for (partenza in prossimo.indices) {
            if (prossimo[partenza] < 0) continue
            val anello = ArrayList<DoubleArray>()
            var i = partenza
            while (prossimo[i] >= 0) {
                anello.add(posto(i))
                val dopo = prossimo[i]
                prossimo[i] = -1
                i = dopo
            }
            if (anello.size >= 3) anelli.add(anello)
        }
        return anelli
    }

    /** Le zone entro [limite] secondi, e quanto sono grandi in tutto (metri quadri). */
    fun zone(limite: Int): Pair<List<ZonaRaggio>, Double> {
        val anelli = contorni(limite).map { it to areaConSegno(it) * CELLA_M * CELLA_M }
        val fuori = anelli.filter { it.second >= ZONA_MINIMA_M2 }.sortedByDescending { it.second }
        val buchi = Array(fuori.size) { ArrayList<List<DoubleArray>>() }
        var area = fuori.sumOf { it.second }
        for ((b, a) in anelli) {
            if (-a < BUCO_MINIMO_M2) continue
            // la zona piu' piccola che lo contiene
            val quale = fuori.indices.lastOrNull { dentroAnello(b[0], fuori[it].first) } ?: continue
            buchi[quale].add(b)
            area += a
        }
        fun punti(a: List<DoubleArray>) = raddrizza(a, TOLLERANZA_M / CELLA_M).map { punto(it[0], it[1]) }
        return fuori.mapIndexed { i, (a, _) -> ZonaRaggio(punti(a), buchi[i].map { punti(it) }) } to area
    }
}

/** Positiva se l'anello gira in senso antiorario (riga = nord, colonna = est). */
internal fun areaConSegno(anello: List<DoubleArray>): Double {
    var s = 0.0
    for (i in anello.indices) {
        val a = anello[i]
        val b = anello[(i + 1) % anello.size]
        s += a[1] * b[0] - b[1] * a[0]
    }
    return s / 2
}

internal fun dentroAnello(p: DoubleArray, anello: List<DoubleArray>): Boolean {
    var dentro = false
    var j = anello.size - 1
    for (i in anello.indices) {
        val a = anello[i]
        val b = anello[j]
        if ((a[0] > p[0]) != (b[0] > p[0]) && p[1] < (b[1] - a[1]) * (p[0] - a[0]) / (b[0] - a[0]) + a[1]) dentro = !dentro
        j = i
    }
    return dentro
}

/** Meno punti, spostando il contorno al massimo di [tolleranza] (Douglas-Peucker, senza ricorsione). */
internal fun raddrizza(anello: List<DoubleArray>, tolleranza: Double): List<DoubleArray> {
    if (anello.size < 8) return anello
    val chiuso = anello + listOf(anello[0])
    // un anello si divide in due: il primo e l'ultimo punto coincidono
    val lontano = anello.indices.maxByOrNull { i -> (anello[i][0] - anello[0][0]).let { it * it } + (anello[i][1] - anello[0][1]).let { it * it } } ?: 0
    val tieni = BooleanArray(chiuso.size)
    tieni[0] = true
    tieni[lontano] = true
    tieni[chiuso.lastIndex] = true
    val pila = ArrayList<IntArray>()
    pila.add(intArrayOf(0, lontano))
    pila.add(intArrayOf(lontano, chiuso.lastIndex))
    while (pila.isNotEmpty()) {
        val (da, a) = pila.removeAt(pila.lastIndex)
        var peggio = 0.0
        var quale = -1
        for (k in da + 1 until a) {
            val d = distanzaDalSegmento(chiuso[k], chiuso[da], chiuso[a])
            if (d > peggio) {
                peggio = d
                quale = k
            }
        }
        if (quale >= 0 && peggio > tolleranza) {
            tieni[quale] = true
            pila.add(intArrayOf(da, quale))
            pila.add(intArrayOf(quale, a))
        }
    }
    val corto = (0 until chiuso.lastIndex).filter { tieni[it] }.map { chiuso[it] }
    return if (corto.size >= 4) corto else anello
}

private fun distanzaDalSegmento(p: DoubleArray, a: DoubleArray, b: DoubleArray): Double {
    val dy = b[0] - a[0]
    val dx = b[1] - a[1]
    val q = dy * dy + dx * dx
    val t = if (q == 0.0) 0.0 else (((p[0] - a[0]) * dy + (p[1] - a[1]) * dx) / q).coerceIn(0.0, 1.0)
    val ey = p[0] - a[0] - t * dy
    val ex = p[1] - a[1] - t * dx
    return kotlin.math.sqrt(ey * ey + ex * ex)
}

/** Quante stazioni per fascia nell'elenco. */
private const val METE_PER_FASCIA = 8

/** Fin dove si arriva da [da] partendo a [istante], nella [rete] di quel giorno. */
fun finDove(rete: ReteOraria, evitate: List<LineaEvitata>, da: Punto, istante: Long, fasce: List<Int> = FASCE_RAGGIO): EsitoRaggio {
    val limite = fasce.max() * 60
    val parte = rete.secondi(istante)
    val arrivi = CercaLocale(rete, evitate).arriviOvunque(da, istante)
    // a ogni fermata in quanti secondi (solo quelle in tempo)
    val dopo = IntArray(arrivi.size) { i -> if (arrivi[i] >= Int.MAX_VALUE / 4) Int.MAX_VALUE else arrivi[i] - parte }
    val raggiunte = dopo.indices.filter { dopo[it] <= limite }
    // la griglia copre tutte le fermate e la strada a piedi da ognuna
    val margine = max(PIEDI_DOPO_S, limite) / (metriAPiedi(1000.0) / 1000.0) * 1.25 / GRADO_M + 4 * CELLA_M / GRADO_M
    val coseno = metriVicini(da.lat, da.lon, da.lat, da.lon + 0.01) / (0.01 * GRADO_M)
    val latGiu = min(da.lat, raggiunte.minOfOrNull { rete.fermate[it].lat } ?: da.lat) - margine
    val latSu = max(da.lat, raggiunte.maxOfOrNull { rete.fermate[it].lat } ?: da.lat) + margine
    val lonSinistra = min(da.lon, raggiunte.minOfOrNull { rete.fermate[it].lon } ?: da.lon) - margine / coseno
    val lonDestra = max(da.lon, raggiunte.maxOfOrNull { rete.fermate[it].lon } ?: da.lon) + margine / coseno
    val g = GrigliaTempi(
        latGiu, lonSinistra, ((latSu - latGiu) * GRADO_M / CELLA_M).toInt() + 2, ((lonDestra - lonSinistra) * GRADO_M * coseno / CELLA_M).toInt() + 2, coseno,
    )
    g.cammina(da.lat, da.lon, 0, limite)
    for (i in raggiunte) g.cammina(rete.fermate[i].lat, rete.fermate[i].lon, dopo[i], min(PIEDI_DOPO_S, limite - dopo[i]))
    val esito = fasce.sorted().map { minuti ->
        val (zone, area) = g.zone(minuti * 60)
        val quante = raggiunte.count { dopo[it] <= minuti * 60 }
        val km = testoArea(area)
        FasciaRaggio(minuti, zone, km, tx("Entro {0} minuti", minuti) + ": " + km + ", " + txn("{0} fermata", "{0} fermate", quante))
    }
    val stazioni = nodi(rete).filter { (f, costo) -> costo == 0 && dopo[f] <= limite }.map { it.first }.sortedBy { dopo[it] }
    val tutte = ArrayList<Pair<MetaRaggio, Int>>()
    for (f in stazioni) {
        val x = rete.fermate[f]
        // la stessa stazione ha una fermata per linea e per senso
        if (tutte.any { (m, _) -> normalizza(m.nome) == normalizza(x.nome) || metriVicini(m.luogo.lat, m.luogo.lon, x.lat, x.lon) < 250 }) continue
        // sei gia' li'
        if (metriVicini(da.lat, da.lon, x.lat, x.lon) < 300) continue
        val minuti = max(1, (dopo[f] + 59) / 60)
        val linee = (rete.cambi(f).fermate.toList() + f).flatMap { g -> rete.passanoDa[g].map { rete.schemi[it / ReteOraria.PASSO].linea.id } }.distinct().size
        tutte += MetaRaggio(Luogo(x.nome, "", x.lat, x.lon, TipoLuogo.FERMATA), x.nome, minuti, tx("in {0} min", minuti), fasce.sorted().first { minuti <= it }) to linee
    }
    // le piu' note di ogni fascia: quelle da cui passano piu' linee
    val mete = tutte.groupBy { it.first.fascia }.toList().sortedBy { it.first }
        .flatMap { (_, sue) -> sue.sortedByDescending { it.second }.take(METE_PER_FASCIA).map { it.first }.sortedBy { it.minuti } }
    val nota = tx("Partendo alle {0}, con gli orari programmati di metro, tram, bus, Metromare e Roma–Viterbo, senza i treni regionali; dopo l'ultimo mezzo al massimo 15 minuti a piedi.", oraARoma(istante))
    return EsitoRaggio(esito, mete, istante, nota, null)
}

/** "0,8 km²", "42 km²". */
private fun testoArea(m2: Double): String {
    val km2 = m2 / 1e6
    if (km2 >= 10) return tx("{0} km²", km2.toInt())
    val decimi = (km2 * 10 + 0.5).toInt()
    val punto = if (Lingue.attuale == Lingua.EN) "." else ","
    return tx("{0} km²", "" + decimi / 10 + punto + decimi % 10)
}

/** "Fin dove arrivo" da [da], partendo a [istante] (null: adesso). */
suspend fun finDoveArrivo(orario: Orario, da: Luogo, istante: Long?): EsitoRaggio = withContext(dispatcherDati) {
    val quando = istante ?: adessoMs()
    fun niente(m: String) = EsitoRaggio(emptyList(), emptyList(), quando, "", m)
    try {
        if (!da.haCoordinate) return@withContext niente(tx("Non riesco a leggere la tua posizione: attiva la localizzazione e riprova."))
        val rete = orario.caricaReteOraria(giornoDiServizio(quando)) ?: return@withContext niente(TestiUltimoMezzo.ORARIO_VECCHIO)
        if (rete.vicinoA(da.lat, da.lon, 3_000.0).isEmpty()) return@withContext niente(tx("Da qui non ci sono fermate vicine: scegli un punto di Roma."))
        finDove(rete, lineeEvitateAttive(OpzioniTragitti.lineeEvitate, adessoMs()), Punto(da.lat, da.lon), quando).copy(da = da)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        niente(tx("Non riesco a calcolarlo: riprova."))
    }
}
