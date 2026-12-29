package it.palinaroma.dati

import kotlinx.coroutines.withContext
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.pow

/*
 * La mappa della rete su ferro: metro, ferrovie e tram in uno schema disegnato per Palina (le coordinate
 * stanno in MappaReteDati.kt). Qui diventa un elenco di linee, cerchi e scritte che ogni app disegna uguale:
 * i pezzi fermi sono tratteggiati, le stazioni chiuse hanno una croce, e i tram seguono l'orario di adesso.
 */

data class PuntoMappa(val x: Double, val y: Double)

/** Una linea da disegnare; [ferma]: tratteggiata. */
data class TracciaMappa(val colore: Long, val spessore: Double, val punti: List<PuntoMappa>, val ferma: Boolean)

/** Una scritta. [lato]: "d" comincia li', "s" finisce li', "c" e' centrata. [righe]: una sotto l'altra. */
data class ScrittaMappa(val righe: List<String>, val x: Double, val y: Double, val lato: String, val peso: Int, val corpo: Double, val tenue: Boolean = false)

data class StazioneMappa(
    /** "Baldo degli Ubaldi". */
    val nome: String,
    val x: Double,
    val y: Double,
    /** Il colore del cerchio; 0: il cerchio e' quello dello scambio. */
    val colore: Long,
    val raggio: Double,
    /** Una fermata dei tram: un quadratino. */
    val tram: Boolean,
    val scritta: ScrittaMappa?,
    val chiusa: Boolean,
    /** Le fermate che si aprono toccandola: di solito una; se c'e' anche il treno due. */
    val fermate: List<String>,
    val perVoce: String,
)

data class ScambioMappa(val x1: Double, val y1: Double, val x2: Double, val y2: Double)

/** Il nome di una linea in un riquadro del suo colore; [ferma]: bordo e scritta rossi, la linea non passa (tutta o in parte). */
data class TargaMappa(val testo: String, val x: Double, val y: Double, val larghezza: Double, val colore: Long, val ferma: Boolean) {
    /** Il nome sul suo colore: bianco, o scuro su quelli chiari (il giallo della FL5). */
    val coloreTesto: Long get() = if (contrasto(colore, BIANCO) >= 3.0) BIANCO else NERO
}

private const val BIANCO = 0xFFFFFFFFL
private const val NERO = 0xFF1D1B20L
private const val FOGLIO_SCURO = 0xFF15131AL

private fun luminanza(argb: Long): Double {
    fun canale(spostamento: Int): Double = ((argb shr spostamento) and 0xFF).toInt().let { v -> (v / 255.0).let { if (it <= 0.03928) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) } }
    return 0.2126 * canale(16) + 0.7152 * canale(8) + 0.0722 * canale(0)
}

private fun contrasto(a: Long, b: Long): Double {
    val x = luminanza(a)
    val y = luminanza(b)
    return (maxOf(x, y) + 0.05) / (minOf(x, y) + 0.05)
}

/** Il colore di una linea sul foglio: con il tema scuro i colori troppo scuri (il blu della FL2) si schiariscono quanto basta. */
fun coloreSulFoglio(colore: Long, scuro: Boolean): Long {
    if (!scuro) return colore
    var c = colore
    var giri = 0
    while (contrasto(c, FOGLIO_SCURO) < 3.0 && giri++ < 20) {
        fun chiaro(spostamento: Int): Long = ((c shr spostamento) and 0xFF).let { it + (255 - it) * 8 / 100 } shl spostamento
        c = 0xFF000000L or chiaro(16) or chiaro(8) or chiaro(0)
    }
    return c
}

/** Una linea che oggi non ha corse, per l'elenco sotto la mappa: "Tram 5", "Oggi non passa: c'e' il bus 19BUS". */
data class LineaSenzaCorse(val id: String, val nome: String, val testo: String)

data class DisegnoMappa(
    val larghezza: Double,
    val altezza: Double,
    val tevere: List<PuntoMappa>,
    val tracce: List<TracciaMappa>,
    val scambi: List<ScambioMappa>,
    val stazioni: List<StazioneMappa>,
    val targhe: List<TargaMappa>,
    val scritte: List<ScrittaMappa>,
    /** Sotto la mappa: le linee che non vanno, "Metro A: servizio interrotto". */
    val stato: StatoFerro?,
    /** I tram e le ferrovie che nell'orario di oggi non hanno corse: sulla mappa sono tratteggiati. */
    val senzaCorse: List<LineaSenzaCorse>,
)

object TestiMappaRete {
    val TITOLO: String get() = tx("Mappa della metro")
    val SOTTO: String get() = tx("Metro, treni e tram")
    val TOCCA: String get() = tx("Tocca una stazione per i tempi.")
    val STAZIONI: String get() = tx("Tutte le stazioni")
    val UFFICIALE: String get() = tx("Mappa ufficiale di ATAC")
    val METRO: String get() = tx("Metro e ferrovie")
    val TRENI: String get() = tx("Treni di Trenitalia")
    val NOTA: String get() = tx("Schema disegnato da Palina, non in scala. Tratteggiato: fermo per un guasto, o senza corse oggi.")
    val SENZA_CORSE: String get() = tx("Linee ferme, anche solo in parte")
    fun nonPassa(bus: String?): String = if (bus == null) tx("Oggi non ha corse in orario.") else tx("Oggi non passa: c'è il bus {0}.", bus)
    const val PAGINA_ATAC = "https://www.atac.roma.it/utility/mappe"
}

object MappaRete {
    const val LARGHEZZA = 1260.0
    const val ALTEZZA = 1180.0
    const val COLORE_TRAM = 0xFF7C8794L

    private class Traccia(val linee: List<String>, val colore: Long, val spessore: Double, val spigoli: List<PuntoMappa>)

    private fun punto(t: String): PuntoMappa = t.split(',').let { PuntoMappa(it[0].toDouble(), it[1].toDouble()) }
    private fun punti(t: String): List<PuntoMappa> = t.split(';').map { punto(it) }
    private fun colore(t: String): Long = if (t == "-") 0L else 0xFF000000L or t.toLong(16)

    private val tracce: List<Traccia> by lazy {
        TRACCE_MAPPA.map { r -> r.split('|').let { Traccia(it[0].split(','), colore(it[1]), it[2].toDouble(), punti(it[3])) } }
    }

    private val stazioni: List<StazioneMappa> by lazy {
        STAZIONI_MAPPA.map { r ->
            val c = r.split('|')
            val p = punto(c[1])
            val s = c[4].split(',')
            val nome = c[0].replace('\n', ' ')
            val spessore = c[3].toDouble()
            StazioneMappa(
                nome, p.x, p.y, colore(c[2]), if (spessore >= 9) 4.6 else if (spessore >= 6) 3.6 else 3.1, false,
                ScrittaMappa(c[0].split('\n'), s[0].toDouble(), s[1].toDouble(), s[2], s[3].toInt(), s[4].toDouble()), false, c[5].split(','), nome,
            )
        }
    }

    // --- i tram: i nodi della loro rete e i tratti tra un nodo e l'altro

    private class NodoTram(val nome: String, val lat: Double, val lon: Double, val x: Double, val y: Double, val scritta: ScrittaMappa?)

    private fun nodo(nome: String, lat: Double, lon: Double, x: Double, y: Double, lato: String = "", etichetta: String = nome): NodoTram {
        val (dx, dy, come) = when (lato) {
            "s" -> Triple(-9.0, 4.0, "s")
            "d" -> Triple(9.0, 4.0, "d")
            "g" -> Triple(0.0, 19.0, "c")
            "u" -> Triple(0.0, -9.0, "c")
            else -> Triple(0.0, 0.0, "c")
        }
        return NodoTram(nome, lat, lon, x, y, if (lato.isEmpty()) null else ScrittaMappa(etichetta.split('\n'), x + dx, y + dy, come, 400, 10.5, tenue = true))
    }

    private val nodiTram: List<NodoTram> by lazy {
        listOf(
            nodo("Mancini", 41.9305, 12.4646, 440.0, 262.0, "s"), nodo("Flaminio", 41.9120, 12.4762, 480.0, 420.0), nodo("Belle Arti", 41.9208, 12.4723, 440.0, 354.0),
            nodo("Valle Giulia", 41.9168, 12.4812, 588.0, 354.0, "d"), nodo("Buenos Aires", 41.9180, 12.5004, 634.0, 434.0, "s"), nodo("Policlinico", 41.9073, 12.5137, 690.0, 490.0),
            nodo("Porta Maggiore", 41.8915, 12.5158, 700.0, 640.0, "u", "P.ta Maggiore"), nodo("Manzoni", 41.8903, 12.5064, 620.0, 640.0), nodo("Colosseo", 41.8899, 12.4942, 500.0, 680.0),
            nodo("Circo Massimo", 41.8834, 12.4880, 500.0, 725.0), nodo("Piramide", 41.8771, 12.4816, 500.0, 780.0), nodo("Porta Portese", 41.8838, 12.4743, 412.0, 800.0, "g", "Porta\nPortese"),
            nodo("Trastevere", 41.8733, 12.4660, 343.0, 786.0), nodo("Casaletto", 41.8774, 12.4404, 170.0, 800.0, "g"), nodo("Termini", 41.9010, 12.5015, 620.0, 560.0),
            nodo("Venezia", 41.8962, 12.4806, 412.0, 640.0, "u"), nodo("Piazza dei Gerani", 41.8845, 12.5570, 880.0, 640.0, "g", "P. dei Gerani"), nodo("Togliatti", 41.8935, 12.5790, 1040.0, 594.0, "d"),
            nodo("Risorgimento", 41.9065, 12.4580, 404.0, 376.0, "s"),
        )
    }

    private val trattiTram: Map<Set<String>, List<PuntoMappa>> by lazy {
        fun t(a: String, b: String, p: String) = setOf(a, b) to punti(p)
        mapOf(
            t("Mancini", "Belle Arti", "440,262;440,354"), t("Flaminio", "Belle Arti", "480,420;440,380;440,354"), t("Belle Arti", "Valle Giulia", "440,354;588,354"),
            t("Valle Giulia", "Buenos Aires", "588,354;622,388;622,422;634,434"), t("Buenos Aires", "Policlinico", "634,434;690,490"), t("Policlinico", "Porta Maggiore", "690,490;700,500;700,640"),
            t("Porta Maggiore", "Manzoni", "700,640;620,640"), t("Manzoni", "Colosseo", "620,640;596,664;526,664;500,680"), t("Colosseo", "Circo Massimo", "491,680;491,725"),
            t("Circo Massimo", "Piramide", "491,725;491,780"), t("Piramide", "Porta Portese", "491,780;491,790;481,800;412,800"), t("Porta Portese", "Trastevere", "412,800;360,800;343,786"),
            t("Trastevere", "Casaletto", "343,786;329,800;170,800"), t("Trastevere", "Venezia", "343,786;412,717;412,640"), t("Termini", "Porta Maggiore", "620,589;671,640;700,640"),
            t("Porta Maggiore", "Piazza dei Gerani", "700,640;880,640"), t("Porta Maggiore", "Togliatti", "700,640;746,594;1040,594"), t("Belle Arti", "Risorgimento", "440,354;426,354;404,376"),
        )
    }

    /** Le linee dei tram e dove sta la loro targa. */
    private val TARGHE_TRAM = listOf("2" to PuntoMappa(440.0, 238.0), "3" to PuntoMappa(655.0, 376.0), "5" to PuntoMappa(925.0, 640.0), "8" to PuntoMappa(125.0, 800.0), "14" to PuntoMappa(1134.0, 594.0), "19" to PuntoMappa(404.0, 352.0))

    /** La Termini-Centocelle, che e' del comune e non di Cotral. */
    private val CENTOCELLE = punti("620,589;647,616;960,616")
    private const val COLORE_CENTOCELLE = 0xFF555B63L

    /** I nodi dei tram toccati da un percorso, in ordine. */
    private fun nodiDi(fermate: List<Fermata>): List<NodoTram> {
        val esito = ArrayList<NodoTram>()
        for (f in fermate) {
            val n = nodiTram.map { it to metriVicini(f.lat, f.lon, it.lat, it.lon) }.filter { it.second < 320 }.minByOrNull { it.second }?.first ?: continue
            if (esito.lastOrNull() !== n) esito.add(n)
        }
        return esito
    }

    // --- le linee

    /** Gli spigoli arrotondati, come una fila di punti fitti. */
    internal fun arrotonda(p: List<PuntoMappa>, raggio: Double = 16.0): List<PuntoMappa> {
        if (p.size < 3) return p
        val esito = ArrayList<PuntoMappa>()
        esito.add(p.first())
        for (i in 1 until p.size - 1) {
            val (a, b, c) = Triple(p[i - 1], p[i], p[i + 1])
            val la = hypot(a.x - b.x, a.y - b.y)
            val lc = hypot(c.x - b.x, c.y - b.y)
            val k = min(raggio, min(la, lc) / 2)
            val s = PuntoMappa(b.x + (a.x - b.x) * k / la, b.y + (a.y - b.y) * k / la)
            val e = PuntoMappa(b.x + (c.x - b.x) * k / lc, b.y + (c.y - b.y) * k / lc)
            for (n in 0..6) {
                val t = n / 6.0
                val u = 1 - t
                esito.add(PuntoMappa(u * u * s.x + 2 * u * t * b.x + t * t * e.x, u * u * s.y + 2 * u * t * b.y + t * t * e.y))
            }
        }
        esito.add(p.last())
        return esito
    }

    /** Quanto e' lontano dall'inizio di [linea] il suo punto piu' vicino a [p]. */
    private fun lungo(linea: List<PuntoMappa>, p: PuntoMappa): Double {
        var fatto = 0.0
        var meglio = Double.MAX_VALUE
        var dove = 0.0
        for ((a, b) in linea.zipWithNext()) {
            val l = hypot(b.x - a.x, b.y - a.y)
            if (l == 0.0) continue
            val t = (((p.x - a.x) * (b.x - a.x) + (p.y - a.y) * (b.y - a.y)) / (l * l)).coerceIn(0.0, 1.0)
            val d = hypot(p.x - a.x - t * (b.x - a.x), p.y - a.y - t * (b.y - a.y))
            if (d < meglio) {
                meglio = d
                dove = fatto + t * l
            }
            fatto += l
        }
        return dove
    }

    /** Il pezzo di [linea] tra due distanze dall'inizio. */
    private fun pezzo(linea: List<PuntoMappa>, da: Double, a: Double): List<PuntoMappa> {
        val esito = ArrayList<PuntoMappa>()
        var fatto = 0.0
        for ((p, q) in linea.zipWithNext()) {
            val l = hypot(q.x - p.x, q.y - p.y)
            fun qui(d: Double) = PuntoMappa(p.x + (q.x - p.x) * (d - fatto) / l, p.y + (q.y - p.y) * (d - fatto) / l)
            if (l > 0 && fatto + l >= da && fatto <= a) {
                if (esito.isEmpty()) esito.add(qui(maxOf(da, fatto)))
                esito.add(qui(minOf(a, fatto + l)))
            }
            fatto += l
        }
        return esito
    }

    /**
     * Cosa non va adesso: per ogni linea il pezzo fermo (null: tutta), le fermate chiuse, le linee ferme [inParte]
     * ma non si capisce dove (solo la targa rossa), e il titolo dell'avviso di ognuna.
     */
    class Guasti(
        val ferme: Map<String, Pair<PuntoMappa, PuntoMappa>?>, val chiuse: Set<String>,
        val inParte: Set<String> = emptySet(), val notizie: Map<String, String> = emptyMap(),
    )

    /** Quanto e' lontano un punto da una linea fatta di segmenti. */
    private fun distanza(linea: List<PuntoMappa>, x: Double, y: Double): Double = linea.zipWithNext().minOf { (a, b) ->
        val l = hypot(b.x - a.x, b.y - a.y)
        val t = if (l == 0.0) 0.0 else (((x - a.x) * (b.x - a.x) + (y - a.y) * (b.y - a.y)) / (l * l)).coerceIn(0.0, 1.0)
        hypot(x - a.x - t * (b.x - a.x), y - a.y - t * (b.y - a.y))
    }

    /** Le fermate di una linea nella mappa, in ordine, coi loro codici. */
    private fun fermateDi(linea: String): List<Pair<StazioneMappa, String>> {
        // le ferrovie regionali: le stazioni di Trenitalia lungo la loro riga (due linee vicine distano 6 punti)
        if (linea in LineeFerro.REGIONALI) return tracce.filter { linea in it.linee }.flatMap { t ->
            stazioni.mapNotNull { s -> s.fermate.firstOrNull { it.startsWith("T:") }?.let { s to it } }
                .filter { (s, _) -> distanza(t.spigoli, s.x, s.y) < 14 }.sortedBy { (s, _) -> lungo(t.spigoli, PuntoMappa(s.x, s.y)) }
        }
        val prefisso = when (linea) { "MEA" -> "AP"; "MEB", "MEB1" -> "BP"; "MEC" -> "CP"; LineeFerro.METROMARE -> "F:RL_"; "F:RVURB" -> "F:RN_"; else -> return emptyList() }
        val sue = stazioni.mapNotNull { s -> s.fermate.firstOrNull { it.startsWith(prefisso) }?.let { s to it } }
        fun numero(id: String) = id.removePrefix(prefisso).toIntOrNull()
        return when (linea) {
            "MEB" -> sue.filter { numero(it.second)!! <= 22 }.sortedBy { numero(it.second) }
            "MEB1" -> sue.filter { numero(it.second)!! !in 16..22 }.sortedBy { numero(it.second) }
            "MEA", "MEC" -> sue.sortedBy { numero(it.second) }
            else -> sue
        }
    }

    fun guasti(notizie: List<NotiziaMobilita>?, adessoMs: Long): Guasti {
        val ferme = HashMap<String, Pair<PuntoMappa, PuntoMappa>?>()
        val chiuse = HashSet<String>()
        val inParte = HashSet<String>()
        val titoli = HashMap<String, String>()
        for (n in valideAdesso(notizie, adessoMs)) for ((linea, stato) in n.stati) {
            val sue = fermateDi(linea)
            if (stato == StatoServizio.INTERROTTA) {
                val chiusura = n.chiusura.ifEmpty { n.titolo }
                val tratta = trattaChiusa(chiusura, sue.map { it.first.nome })
                if (linea !in titoli) titoli[linea] = n.titolo
                // "limitato tra due fermate" che la mappa non ha: non e' ferma tutta
                if (tratta == null && normalizza(chiusura).let { IN_PARTE.containsMatchIn(it) && "intera" !in it }) {
                    inParte.add(linea)
                    continue
                }
                val pezzo = tratta?.let { (a, b) -> PuntoMappa(sue[a].first.x, sue[a].first.y) to PuntoMappa(sue[b].first.x, sue[b].first.y) }
                // due notizie sulla stessa linea: se una la ferma tutta, e' tutta ferma
                ferme[linea] = if (linea in ferme && ferme[linea] == null) null else pezzo
            } else if (stato == StatoServizio.STAZIONE_CHIUSA) {
                val t = " " + normalizza(n.chiusura.ifEmpty { n.titolo }) + " "
                sue.filter { (s, _) -> nomiStazione(s.nome).any { " $it " in t } }.forEach { chiuse.add(it.second) }
            }
        }
        return Guasti(ferme, chiuse, inParte - ferme.keys, titoli)
    }

    /**
     * Le linee dei tram e la Termini-Centocelle nell'orario di oggi: id -> le fermate di ogni direzione (vuoto:
     * non ha corse). [bus]: il bus che ne ha preso il posto, se si riconosce dal nome.
     */
    class CorseTram(val percorsi: Map<String, List<List<Fermata>>>, val bus: Map<String, String>) {
        fun passa(linea: String): Boolean = percorsi[linea].orEmpty().any { it.isNotEmpty() }
    }

    /** Il disegno. [corse] null: l'orario non c'e' ancora, e nessuno e' dato per fermo. */
    fun disegno(corse: CorseTram?, guasti: Guasti, stato: StatoFerro?): DisegnoMappa {
        val esito = ArrayList<TracciaMappa>()
        val tram = corse?.percorsi?.filterKeys { it != LineeFerro.TERMINI_CENTOCELLE }.orEmpty()
        val percorsi = tram.values.flatten()
        val serviti = tram.filterKeys { it !in guasti.ferme }.values.flatten().flatMap { nodiDi(it).zipWithNext() }.map { (a, b) -> setOf(a.nome, b.nome) }.toSet()
        // un tratto senza tram, o con tutte le sue linee interrotte da un avviso, e' tratteggiato
        for ((tratto, punti) in trattiTram) {
            val fermo = corse != null && tratto !in serviti
            esito.add(TracciaMappa(COLORE_TRAM, if (fermo) 2.0 else 3.0, arrotonda(punti, 12.0), fermo))
        }
        fun colpita(linea: String) = linea in guasti.ferme || linea in guasti.inParte
        val centocelleFerma = corse != null && !corse.passa(LineeFerro.TERMINI_CENTOCELLE) || LineeFerro.TERMINI_CENTOCELLE in guasti.ferme
        esito.add(TracciaMappa(COLORE_CENTOCELLE, if (centocelleFerma) 2.4 else 4.0, arrotonda(CENTOCELLE, 12.0), centocelleFerma))
        // prima le linee sottili, sopra quelle della metro
        for (t in tracce.sortedBy { it.spessore }) {
            val linea = arrotonda(t.spigoli)
            // il tronco comune di B e B1 e' fermo se e' ferma la B
            val quale = t.linee.first()
            if (quale !in guasti.ferme) {
                esito.add(TracciaMappa(t.colore, t.spessore, linea, false))
                continue
            }
            val tutta = lungo(linea, linea.last())
            val pezzo = guasti.ferme[quale]
            val (a, b) = if (pezzo == null) 0.0 to tutta else listOf(lungo(linea, pezzo.first), lungo(linea, pezzo.second)).sorted().let { it[0] to it[1] }
            // il pezzo fermo non e' su questo ramo
            if (b - a < 1) {
                esito.add(TracciaMappa(t.colore, t.spessore, linea, false))
                continue
            }
            if (a > 1) esito.add(TracciaMappa(t.colore, t.spessore, pezzo(linea, 0.0, a), false))
            if (b < tutta - 1) esito.add(TracciaMappa(t.colore, t.spessore, pezzo(linea, b, tutta), false))
            esito.add(TracciaMappa(t.colore, t.spessore * 0.45, pezzo(linea, a, b), true))
        }
        val fermateTram = percorsi.flatten()
        val suoi = nodiTram.filter { it.scritta != null }.map { n ->
            // dove adesso passa un tram si toccano i suoi tempi
            val qui = fermateTram.map { it to metriVicini(it.lat, it.lon, n.lat, n.lon) }.filter { it.second < 320 }.minByOrNull { it.second }?.first
            StazioneMappa(n.nome, n.x, n.y, COLORE_TRAM, 3.4, true, n.scritta, false, listOfNotNull(qui?.id), n.nome)
        } + StazioneMappa("Centocelle", 960.0, 616.0, COLORE_CENTOCELLE, 3.1, false, null, false, emptyList(), "Centocelle")
        val tutte = stazioni.map { s -> if (s.fermate.any { it in guasti.chiuse }) s.copy(chiusa = true, perVoce = s.nome + ", " + tx("chiusa")) else s }
        fun targa(testo: String, p: PuntoMappa, colore: Long, ferma: Boolean) = TargaMappa(testo, p.x, p.y, 12 + 8.2 * testo.length, colore, ferma)
        val sigle = mapOf("A" to "MEA", "B" to "MEB", "B1" to "MEB1", "C" to "MEC", "Metromare" to LineeFerro.METROMARE, "Roma Nord" to "F:RVURB")
        val targhe = TARGHE_MAPPA.map { r -> r.split('|') }.filter { it[0] != "Tram" }.map { c -> targa(c[0], punto(c[1]), colore(c[2]), colpita(sigle[c[0]] ?: c[0])) } +
            TARGHE_TRAM.map { (n, p) -> targa("Tram $n", p, COLORE_TRAM, corse != null && !corse.passa(n) || colpita(n)) } +
            targa("Termini-Centocelle", PuntoMappa(1052.0, 620.0), COLORE_CENTOCELLE, centocelleFerma || colpita(LineeFerro.TERMINI_CENTOCELLE))
        // la metro, la Metromare e la Roma Nord sono gia' nello stato: qui i tram, la Termini-Centocelle e le FL
        val altre = TARGHE_TRAM.map { it.first } + LineeFerro.TERMINI_CENTOCELLE + LineeFerro.REGIONALI
        val senzaCorse = altre.mapNotNull { id ->
            val nome = if (id == LineeFerro.TERMINI_CENTOCELLE) "Termini-Centocelle" else if (id in LineeFerro.REGIONALI) id else "Tram $id"
            when {
                colpita(id) -> LineaSenzaCorse(
                    id, nome, listOfNotNull(if (id in guasti.ferme && guasti.ferme[id] == null) tx("Servizio interrotto") else tx("Servizio interrotto in parte"), guasti.notizie[id]?.ifEmpty { null }).joinToString(". "),
                )
                corse != null && id !in LineeFerro.REGIONALI && !corse.passa(id) -> LineaSenzaCorse(id, nome, TestiMappaRete.nonPassa(corse.bus[id]))
                else -> null
            }
        }
        val frecce = FRECCE_MAPPA.map { r -> r.split('|').let { c -> punto(c[1]).let { ScrittaMappa(listOf("→ " + c[0]), it.x, it.y, "c", 400, 11.0, tenue = true) } } }
        return DisegnoMappa(
            LARGHEZZA, ALTEZZA, arrotonda(punti(TEVERE_MAPPA.first()), 40.0), esito,
            SCAMBI_MAPPA.map { r -> punti(r).let { ScambioMappa(it[0].x, it[0].y, it[1].x, it[1].y) } }, tutte + suoi, targhe,
            frecce + ScrittaMappa(listOf(tx("Tevere")), 412.0, 200.0, "s", 400, 12.0, tenue = true), stato, senzaCorse,
        )
    }

    /** I tram e la Termini-Centocelle nell'orario di oggi. Legge il database. */
    fun corseTram(orario: Orario): CorseTram {
        val linee = TARGHE_TRAM.map { it.first } + LineeFerro.TERMINI_CENTOCELLE
        // "19BUS" fa il giro del 19
        val bus = orario.tutteLeLinee.filter { it.tipo == 3 && Rete.di(it.id) == Rete.ROMA }.map { it.nome }
        return CorseTram(
            linee.associateWith { l -> (0..1).map { d -> orario.fermateDelPercorso(l, d) }.filter { it.isNotEmpty() } },
            linee.mapNotNull { l -> bus.firstOrNull { it.uppercase() == l + "BUS" || it.uppercase() == l + "NAV" }?.let { l to it } }.toMap(),
        )
    }

    /** La mappa di adesso. Legge l'orario e gli avvisi: senza rete resta il disegno, senza lo stato. */
    suspend fun carica(orario: Orario?): DisegnoMappa = withContext(dispatcherDati) {
        val adesso = adessoMs()
        val corse = orario?.let { runCatching { corseTram(it) }.getOrNull() }
        val notizie = Infomobilita.inCorso()
        val stato = runCatching { statoFerro(notizie, orario?.caricaReteOraria(giornoDiServizio(adesso)), adesso) }.getOrNull()
        disegno(corse, guasti(notizie, adesso), stato)
    }

    /** Il disegno subito, senza aspettare niente: tutte le linee, nessun guasto. */
    fun vuota(): DisegnoMappa = disegno(null, Guasti(emptyMap(), emptySet()), null)

    /** La stazione toccata nel punto [x], [y] del foglio, entro [raggio]; vale anche toccare il nome. */
    fun tocca(d: DisegnoMappa, x: Double, y: Double, raggio: Double): StazioneMappa? {
        fun lontana(s: StazioneMappa): Double {
            val cerchio = hypot(s.x - x, s.y - y)
            val t = s.scritta ?: return cerchio
            val largo = t.righe.maxOf { it.length } * t.corpo * 0.56
            val x0 = when (t.lato) { "d" -> t.x; "s" -> t.x - largo; else -> t.x - largo / 2 }
            val y0 = t.y - t.corpo
            val y1 = t.y + (t.righe.size - 1) * (t.corpo + 0.5) + 2
            // il nome vale un po' meno del cerchio: due scritte vicine non si rubano il tocco
            return min(cerchio, 4 + hypot(maxOf(x0 - x, 0.0, x - x0 - largo), maxOf(y0 - y, 0.0, y - y1)))
        }
        return d.stazioni.filter { it.fermate.isNotEmpty() }.map { it to lontana(it) }.filter { it.second <= raggio }.minByOrNull { it.second }?.first
    }

    /** Le stazioni in ordine alfabetico, per chi non puo' toccare il disegno. */
    fun inElenco(d: DisegnoMappa): List<StazioneMappa> = d.stazioni.filter { it.fermate.isNotEmpty() }.sortedBy { normalizza(it.nome) }

    /** Se la stazione ne apre due (la metro e il treno): i pulsanti da mostrare, codice ed etichetta. */
    fun scelte(s: StazioneMappa): List<Pair<String, String>> {
        val metro = s.fermate.firstOrNull { Rete.di(it) != Rete.TRENITALIA }
        val treno = s.fermate.firstOrNull { Rete.di(it) == Rete.TRENITALIA }
        return listOfNotNull(metro?.let { it to TestiMappaRete.METRO }, treno?.let { it to TestiMappaRete.TRENI })
    }
}
