package it.palinaroma.dati

import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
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

    /** Dopo le 24 vale la durata scritta per quell'ora; se non c'e' e' una corsa di domattina (o di ieri): l'ora dell'orologio. */
    private fun durata(partenza: Int): Int {
        val h = partenza.floorDiv(3600)
        return if (h in 24 until ORE && durate.getOrElse(h) { 0 } > 0) durate[h] else perOra[h.mod(24)]
    }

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
    /** Le linee di cui per questo giorno di festa non c'e' ancora l'orario: le partenze sono di un giorno simile, ma l'ora di apertura puo' essere un'altra. */
    val presunte: Set<String> = emptySet(),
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

/** I giorni che non somigliano agli altri: non si prendono a modello. */
internal val GIORNI_SPECIALI = setOf(12 to 24, 12 to 25, 12 to 31, 1 to 1, 5 to 1, 8 to 15)

/** Per quanti giorni dopo la fine dei dati si va avanti con un giorno simile: poi l'orario e' troppo vecchio. */
private const val OLTRE_LA_FINE = 84

/** Quante linee devono finire lo stesso giorno perche' siano i dati di un'azienda a finire, non le linee. */
private const val STESSA_FINE = 8

/**
 * In che giorni c'e' ogni linea. Roma Mobilita' pubblica ogni azienda per conto suo: a
 * fine dicembre 2026 la metro A arriva al 31, i bus di ATAC al 27 gennaio. Per una linea
 * i cui dati sono finiti si va avanti con l'ultimo giorno dello stesso tipo (un sabato, un
 * festivo...); una linea provvisoria che finisce da sola invece non c'e' piu'.
 */
private class GiorniDelleLinee(private val base: BaseDati, private val lineaDi: Map<Int, String>, linee: (String) -> Linea?) {
    /** linea -> i giorni ("20261225") in cui ha partenze. */
    private val giorniDi = HashMap<String, HashSet<String>>()
    private val date = HashMap<String, LocalDate>()
    private val ultimi: Map<String, String>
    private val primoCoperto: String
    private val continua: Set<String>

    init {
        val perServizio = HashMap<Int, ArrayList<Pair<String, Int>>>()
        base.elenco("SELECT p.servizio, c.linea, SUM(LENGTH(p.minuti)) FROM partenze p JOIN schemi c ON c.id = p.schema GROUP BY p.servizio, c.linea", emptyList()) {
            Triple(it.intero(0), it.testo(1), it.intero(2))
        }.forEach { (servizio, linea, quante) -> perServizio.getOrPut(servizio) { ArrayList() }.add(linea to quante) }
        val pesi = HashMap<String, Int>()
        base.elenco("SELECT giorno, servizio FROM servizi", emptyList()) { it.testo(0) to it.intero(1) }.forEach { (giorno, servizio) ->
            for ((linea, quante) in perServizio[servizio].orEmpty()) {
                giorniDi.getOrPut(linea) { HashSet() }.add(giorno)
                pesi[giorno] = (pesi[giorno] ?: 0) + quante
            }
        }
        for (g in pesi.keys) if (g.length == 8) date[g] = LocalDate(g.substring(0, 4).toInt(), g.substring(4, 6).toInt(), g.substring(6, 8).toInt())
        // ai bordi ci sono giorni con le corse di una sola azienda, che non bastano (meno di un quinto
        // delle partenze di un giorno normale; a Natale sono un terzo)
        val massimo = pesi.values.maxOrNull() ?: 0
        val coperti = pesi.filterValues { it * 5 >= massimo }.keys
        primoCoperto = coperti.minOrNull().orEmpty()
        val ultimoCoperto = coperti.maxOrNull().orEmpty()
        ultimi = giorniDi.mapValues { (_, g) -> g.max() }
        val insieme = ultimi.values.groupingBy { it }.eachCount()
        continua = ultimi.filter { (linea, ultimo) ->
            // metro e ferrovie non spariscono da un giorno all'altro
            ultimo >= ultimoCoperto || insieme.getValue(ultimo) >= STESSA_FINE || linee(linea)?.tipo in 1..2
        }.keys
    }

    /** Il giorno da leggere per [linea] nel giorno [giorno]: quello, uno simile, o nessuno. */
    private fun modello(linea: String, giorno: LocalDate): LocalDate? {
        val g = testoGiorno(giorno)
        val suoi = giorniDi.getValue(linea)
        if (g in suoi) return giorno
        val dopo = g > ultimi.getValue(linea)
        val prima = g < primoCoperto && g < suoi.min()
        if (!(dopo && linea in continua) && !prima) return null
        val tipo = tipoGiorno(giorno)
        fun lontano(d: LocalDate) = if (d > giorno) giorno.daysUntil(d) else d.daysUntil(giorno)
        val possibili = suoi.mapNotNull { date[it] }.filter { lontano(it) <= OLTRE_LA_FINE }
        val normali = possibili.filter { (it.month.number to it.day) !in GIORNI_SPECIALI }
        val simili = normali.filter { tipoGiorno(it) == tipo }
        // il venerdi' la metro chiude piu' tardi: prima lo stesso giorno della settimana
        val stesso = if (tipo == "F") simili.filter { it.dayOfWeek == giorno.dayOfWeek } else simili
        return listOf(stesso, simili, normali.filter { it.dayOfWeek == giorno.dayOfWeek }, normali, possibili).firstOrNull { it.isNotEmpty() }?.minByOrNull { lontano(it) }
    }

    /** Nei giorni di festa con un orario tutto loro, le linee prese da un altro giorno. */
    fun presunte(giorno: LocalDate): Set<String> =
        if ((giorno.month.number to giorno.day) !in GIORNI_SPECIALI) emptySet() else giorniDi.keys.filter { linea -> modello(linea, giorno).let { it != null && it != giorno } }.toSet()

    /** Le partenze di un giorno: schema -> minuti dalla mezzanotte, un elenco per servizio. */
    fun partenze(giorno: LocalDate): Map<Int, List<IntArray>> {
        val daLeggere = HashMap<LocalDate, HashSet<String>>()
        for (linea in giorniDi.keys) modello(linea, giorno)?.let { daLeggere.getOrPut(it) { HashSet() }.add(linea) }
        val trovate = HashMap<Int, ArrayList<IntArray>>()
        for ((g, linee) in daLeggere) {
            base.elenco(
                "SELECT p.schema, p.minuti FROM servizi s JOIN partenze p ON p.servizio = s.servizio WHERE s.giorno = ?",
                listOf(testoGiorno(g)),
            ) { it.intero(0) to it.testo(1) }.forEach { (schema, minuti) ->
                if (lineaDi[schema] in linee) trovate.getOrPut(schema) { ArrayList() }.add(numeri(minuti))
            }
        }
        return trovate
    }
}

/** Dopo quante ore della mattina dopo non serve guardare: chi cerca la notte trova il primo mezzo. */
private const val MATTINA_DOPO = 10 * 60

/** Le corse di ieri che possono essere ancora in giro dopo mezzanotte. */
private const val SERA_PRIMA = 1440 - 150

/**
 * L'orario del [giorno] dalle [basi] (Roma e ferrovie Cotral), con le corse di ieri
 * ancora in giro dopo mezzanotte e quelle della mattina dopo. Null se la prima base
 * (Roma) non ha le partenze programmate, o sono di mesi fa: le ferrovie da sole
 * farebbero attraversare la citta' a piedi.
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
    val presunte = HashSet<String>()
    for ((quale, base) in basi.withIndex()) {
        // un database scaricato da una versione vecchia non ha queste tabelle
        val letti = runCatching {
            val grezzi = base.elenco("SELECT id, linea, direzione, capolinea, fermate, secondi, durate FROM schemi", emptyList()) {
                GrezzoSchema(it.intero(0), it.testo(1), it.intero(2), it.testo(3), it.testo(4), it.testo(5), it.testo(6))
            }
            val giorni = GiorniDelleLinee(base, grezzi.associate { it.id to it.linea }, linee)
            presunte += giorni.presunte(giorno)
            grezzi to listOf(ieri, giorno, domani).map { giorni.partenze(it) }
        }.getOrNull()
        if (letti == null || letti.second[1].isEmpty()) {
            if (quale == 0) return null
            continue
        }
        val (grezzi, giornate) = letti
        val (diIeri, diOggi, diDomani) = giornate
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
    return if (schemi.isEmpty()) null else ReteOraria(giorno, inizio, fermate, schemi, presunte)
}

/**
 * L'inizio del giorno di servizio GTFS: mezzogiorno meno dodici ore (nei giorni in cui
 * cambia l'ora non e' la mezzanotte dell'orologio).
 */
private fun inizioServizio(giorno: LocalDate): Long = (secondiARoma(giorno, 12, 0) - 12 * 3600) * 1000
