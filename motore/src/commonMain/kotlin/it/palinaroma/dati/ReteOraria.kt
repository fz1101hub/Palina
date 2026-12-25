package it.palinaroma.dati

import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.number
import kotlinx.datetime.plus
import kotlin.math.cos
import kotlin.math.sqrt

/*
 * L'orario programmato di un giorno, pronto per cercare tragitti senza rete
 * (TragittiLocali.kt) e l'ultimo mezzo per casa (UltimoMezzo.kt). Nel database
 * dell'orario ci sono, per ogni linea, le sequenze di fermate con i loro tempi e
 * le partenze dal capolinea (tabelle schemi, partenze e servizi): i passaggi alle
 * altre fermate si ricavano da li'.
 */

/** Una sequenza di fermate di una linea con le partenze di un giorno. */
class SchemaLinea(
    val linea: Linea,
    val direzione: Int,
    val capolinea: String,
    /** Le fermate, come indici in [ReteOraria.fermate]. */
    val fermate: IntArray,
    /** I secondi dal capolinea a ogni fermata, in una corsa tipica. */
    val secondi: IntArray,
    /** Quanto dura la corsa per ogni ora di partenza (0: a quell'ora non parte). */
    private val durate: IntArray,
    /** Le partenze dal capolinea in secondi dalla mezzanotte del giorno, in ordine (negative: ieri). */
    val partenze: IntArray,
) {
    val modo: String = modoDaTipo(linea.tipo)

    /** Quanto dura una corsa tipica. */
    private val tipica = secondi.last().coerceAtLeast(1)

    /** La durata per ogni ora, senza buchi, e la piu' lunga. */
    private val perOra = IntArray(ORE) { h -> durate.getOrElse(h) { 0 }.takeIf { it > 0 } ?: piuVicina(h) }
    private val massima = perOra.max()

    private fun piuVicina(h: Int): Int {
        for (d in 1 until ORE) {
            durate.getOrNull(h - d)?.takeIf { it > 0 }?.let { return it }
            durate.getOrNull(h + d)?.takeIf { it > 0 }?.let { return it }
        }
        return tipica
    }

    private fun durata(partenza: Int): Int = perOra[(if (partenza < 0) partenza + GIORNO else partenza).floorDiv(3600).coerceIn(0, ORE - 1)]

    /** Quando passa alla fermata [i] la corsa partita a [partenza]. */
    fun passaggio(partenza: Int, i: Int): Int = partenza + (secondi[i].toLong() * durata(partenza) / tipica).toInt()

    /** La prima corsa che passa alla fermata [i] non prima di [da], come indice in [partenze]; -1 se non ce n'e'. */
    fun primaCorsa(i: Int, da: Int): Int {
        val limite = da - (secondi[i].toLong() * massima / tipica).toInt()
        var basso = 0
        var alto = partenze.size
        while (basso < alto) {
            val meta = (basso + alto) ushr 1
            if (partenze[meta] < limite) basso = meta + 1 else alto = meta
        }
        var k = basso
        while (k < partenze.size) {
            if (passaggio(partenze[k], i) >= da) return k
            k++
        }
        return -1
    }

    /** L'ultima corsa che passa alla fermata [i] entro [entro], come indice in [partenze]; -1 se non ce n'e'. */
    fun ultimaCorsa(i: Int, entro: Int): Int {
        var k = partenze.size - 1
        // le partenze dopo [entro] non passano prima
        var basso = 0
        var alto = partenze.size
        while (basso < alto) {
            val meta = (basso + alto) ushr 1
            if (partenze[meta] <= entro) basso = meta + 1 else alto = meta
        }
        k = minOf(k, basso - 1)
        while (k >= 0) {
            if (passaggio(partenze[k], i) <= entro) return k
            k--
        }
        return -1
    }

    companion object {
        const val GIORNO = 86_400
        private const val ORE = 30
    }
}

/** Una sosta a piedi tra due fermate vicine. */
class APiedi(val fermate: IntArray, val secondi: IntArray)

/** Le fermate e le linee di un giorno. [inizio]: la mezzanotte del giorno, in millisecondi. */
class ReteOraria(
    val giorno: LocalDate,
    val inizio: Long,
    val fermate: List<Fermata>,
    val schemi: List<SchemaLinea>,
) {
    /** Per ogni fermata, gli schemi che ci passano e in che posizione: schema * [PASSO] + posizione. */
    val passanoDa: Array<IntArray>

    /** Le celle della griglia (circa 400 metri) per trovare le fermate vicine. */
    private val griglia = HashMap<Long, ArrayList<Int>>()

    private val vicine = arrayOfNulls<APiedi>(fermate.size)

    init {
        val conto = IntArray(fermate.size)
        for (s in schemi) for (f in s.fermate) conto[f]++
        passanoDa = Array(fermate.size) { IntArray(conto[it]) }
        conto.fill(0)
        for ((n, s) in schemi.withIndex()) {
            for ((i, f) in s.fermate.withIndex()) passanoDa[f][conto[f]++] = n * PASSO + i
        }
        for ((i, f) in fermate.withIndex()) {
            if (passanoDa[i].isNotEmpty()) griglia.getOrPut(cella(f.lat, f.lon, 0, 0)) { ArrayList() }.add(i)
        }
    }

    private fun cella(lat: Double, lon: Double, dy: Int, dx: Int): Long =
        ((lat / CELLA_LAT).toLong() + dy) * 1_000_000L + ((lon / CELLA_LON).toLong() + dx)

    /** Le fermate servite entro [raggio] metri in linea d'aria, con la distanza. */
    fun vicinoA(lat: Double, lon: Double, raggio: Double): List<Pair<Int, Double>> {
        val celle = (raggio / METRI_CELLA).toInt() + 1
        val trovate = ArrayList<Pair<Int, Double>>()
        for (dy in -celle..celle) {
            for (dx in -celle..celle) {
                for (i in griglia[cella(lat, lon, dy, dx)] ?: continue) {
                    val d = metriVicini(lat, lon, fermate[i].lat, fermate[i].lon)
                    if (d <= raggio) trovate.add(i to d)
                }
            }
        }
        return trovate.sortedBy { it.second }
    }

    /** I cambi a piedi da una fermata: le altre entro [METRI_CAMBIO] metri. */
    fun cambi(fermata: Int): APiedi = vicine[fermata] ?: run {
        val f = fermate[fermata]
        val altre = vicinoA(f.lat, f.lon, METRI_CAMBIO).filter { it.first != fermata }
        APiedi(IntArray(altre.size) { altre[it].first }, IntArray(altre.size) { secondiAPiedi(altre[it].second) }).also { vicine[fermata] = it }
    }

    fun istante(secondi: Int): Long = inizio + secondi * 1000L

    /** I secondi dalla mezzanotte del giorno (anche negativi o oltre le 24 ore). */
    fun secondi(istante: Long): Int = ((istante - inizio) / 1000).toInt()

    companion object {
        const val PASSO = 1000
        private const val CELLA_LAT = 0.0036
        private const val CELLA_LON = 0.0048
        private const val METRI_CELLA = 395.0
        const val METRI_CAMBIO = 300.0
    }
}

/** La distanza in metri tra due punti della stessa citta' (senza la curvatura: basta e costa poco). */
fun metriVicini(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val dy = (lat2 - lat1) * 111_320.0
    val dx = (lon2 - lon1) * 111_320.0 * COSENO_ROMA
    return sqrt(dx * dx + dy * dy)
}

private val COSENO_ROMA = cos(radianti(41.9))

/** Le strade non sono dritte: si cammina circa un terzo in piu' della linea d'aria, a 4,5 km/h. */
fun metriAPiedi(lineaDAria: Double): Double = lineaDAria * 1.3

fun secondiAPiedi(lineaDAria: Double): Int = (metriAPiedi(lineaDAria) / 1.25).toInt()

// --- la lettura dal database

private class GrezzoSchema(
    val id: Int, val linea: String, val direzione: Int, val capolinea: String,
    val fermate: String, val secondi: String, val durate: String,
)

/** "20261225", come nella tabella servizi. */
private fun testoGiorno(g: LocalDate): String =
    g.year.toString() + g.month.number.toString().padStart(2, '0') + g.day.toString().padStart(2, '0')

private fun numeri(testo: String): IntArray {
    if (testo.isEmpty()) return IntArray(0)
    var quanti = 1
    for (c in testo) if (c == ',') quanti++
    val r = IntArray(quanti)
    var i = 0
    var n = 0
    for (c in testo) {
        if (c == ',') {
            r[i++] = n
            n = 0
        } else {
            n = n * 10 + (c - '0')
        }
    }
    r[i] = n
    return r
}

/** Le partenze di un giorno (schema -> minuti); [giorni]: quelli che l'orario ha. */
private fun partenzeDelGiorno(base: BaseDati, giorni: Set<String>, giorno: LocalDate): Map<Int, List<IntArray>> {
    fun leggi(g: LocalDate): List<Pair<Int, String>> = base.elenco(
        "SELECT p.schema, p.minuti FROM servizi s JOIN partenze p ON p.servizio = s.servizio WHERE s.giorno = ?",
        listOf(testoGiorno(g)),
    ) { it.intero(0) to it.testo(1) }
    // un giorno che l'orario non ha (e' vecchio, o e' troppo lontano): lo stesso giorno della settimana piu' vicino che c'e'
    val scelto = if (testoGiorno(giorno) in giorni) giorno
    else (1..12).firstNotNullOfOrNull { n ->
        listOf(giorno.minus(DatePeriod(days = 7 * n)), giorno.plus(DatePeriod(days = 7 * n))).firstOrNull { testoGiorno(it) in giorni }
    } ?: return emptyMap()
    return leggi(scelto).groupBy({ it.first }, { numeri(it.second) })
}

/**
 * I giorni che l'orario copre davvero: ai bordi ci sono giorni con le corse di una
 * sola azienda, che non bastano (meno di un quinto delle partenze di un giorno normale; a Natale sono un terzo).
 */
private fun giorniConOrario(base: BaseDati): Set<String> {
    val quante = base.elenco(
        "SELECT s.giorno, SUM(LENGTH(p.minuti)) FROM servizi s JOIN partenze p ON p.servizio = s.servizio GROUP BY s.giorno", emptyList(),
    ) { it.testo(0) to it.intero(1) }
    val massimo = quante.maxOfOrNull { it.second } ?: return emptySet()
    return quante.filter { it.second * 5 >= massimo }.map { it.first }.toSet()
}

/** Dopo quante ore della mattina dopo non serve guardare: chi cerca la notte trova il primo mezzo. */
private const val MATTINA_DOPO = 10 * 60

/** Le corse di ieri che possono essere ancora in giro dopo mezzanotte. */
private const val SERA_PRIMA = 1440 - 150

/**
 * L'orario del [giorno] dalle [basi] (Roma e ferrovie Cotral), con le corse di ieri
 * ancora in giro dopo mezzanotte e quelle della mattina dopo. Null se nessuna base
 * ha le partenze programmate.
 */
fun leggiReteOraria(basi: List<BaseDati>, linee: (String) -> Linea?, giorno: LocalDate): ReteOraria? {
    val inizio = inizioServizio(giorno)
    val ieri = giorno.minus(DatePeriod(days = 1))
    val domani = giorno.plus(DatePeriod(days = 1))
    val scartoIeri = ((inizioServizio(ieri) - inizio) / 1000).toInt()
    val scartoDomani = ((inizioServizio(domani) - inizio) / 1000).toInt()
    val fermate = ArrayList<Fermata>()
    val indice = HashMap<String, Int>()
    val schemi = ArrayList<SchemaLinea>()
    for (base in basi) {
        // un database senza queste tabelle (scaricato da una versione vecchia) si salta
        val letti = runCatching {
            val grezzi = base.elenco("SELECT id, linea, direzione, capolinea, fermate, secondi, durate FROM schemi", emptyList()) {
                GrezzoSchema(it.intero(0), it.testo(1), it.intero(2), it.testo(3), it.testo(4), it.testo(5), it.testo(6))
            }
            val giorni = giorniConOrario(base)
            grezzi to listOf(ieri, giorno, domani).map { partenzeDelGiorno(base, giorni, it) }
        }.getOrNull() ?: continue
        val (grezzi, giornate) = letti
        val (diIeri, diOggi, diDomani) = giornate
        if (grezzi.isEmpty() || diOggi.isEmpty()) continue
        val posti = HashMap<String, Fermata>()
        base.elenco("SELECT id, codice, nome, lat, lon FROM fermate WHERE id NOT LIKE 'C:%' AND id NOT LIKE 'T:%'", emptyList()) { c ->
            Fermata(c.testo(0), c.testo(1), c.testo(2), c.decimale(3), c.decimale(4))
        }.forEach { posti[it.id] = it }
        for (g in grezzi) {
            val linea = linee(g.linea) ?: continue
            val partenze = ArrayList<Int>()
            diIeri[g.id]?.forEach { m -> m.forEach { if (it >= SERA_PRIMA) partenze.add(it * 60 + scartoIeri) } }
            diOggi[g.id]?.forEach { m -> m.forEach { partenze.add(it * 60) } }
            diDomani[g.id]?.forEach { m -> m.forEach { if (it <= MATTINA_DOPO) partenze.add(it * 60 + scartoDomani) } }
            if (partenze.isEmpty()) continue
            val ids = g.fermate.split(',')
            if (ids.any { it !in posti }) continue
            val secondi = numeri(g.secondi)
            if (secondi.size != ids.size || ids.size < 2 || ids.size >= ReteOraria.PASSO) continue
            schemi.add(
                SchemaLinea(
                    linea, g.direzione, bellaScrittura(g.capolinea),
                    IntArray(ids.size) { i -> indice.getOrPut(ids[i]) { fermate.add(posti.getValue(ids[i])); fermate.size - 1 } },
                    secondi, numeri(g.durate), partenze.toIntArray().also { it.sort() },
                ),
            )
        }
    }
    return if (schemi.isEmpty()) null else ReteOraria(giorno, inizio, fermate, schemi)
}

/**
 * L'inizio del giorno di servizio GTFS: mezzogiorno meno dodici ore (nei giorni in cui
 * cambia l'ora non e' la mezzanotte dell'orologio).
 */
private fun inizioServizio(giorno: LocalDate): Long = (secondiARoma(giorno, 12, 0) - 12 * 3600) * 1000
