package it.palinaroma.dati

import kotlinx.coroutines.withContext
import kotlin.math.hypot
import kotlin.math.min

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

/** Il nome di una linea in un riquadro del suo colore. */
data class TargaMappa(val testo: String, val x: Double, val y: Double, val larghezza: Double, val colore: Long)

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
)

object TestiMappaRete {
    val TITOLO: String get() = tx("Mappa della metro")
    val SOTTO: String get() = tx("Metro, treni e tram")
    val TOCCA: String get() = tx("Tocca una stazione per i tempi.")
    val UFFICIALE: String get() = tx("Mappa ufficiale di ATAC")
    val METRO: String get() = tx("Metro e ferrovie")
    val TRENI: String get() = tx("Treni di Trenitalia")
    val NOTA: String get() = tx("Schema disegnato da Palina, non in scala. I colori delle FL servono solo a distinguerle; i tram sono quelli che oggi hanno corse in orario.")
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
            else -> Triple(-8.0, -6.0, "s")
        }
        return NodoTram(nome, lat, lon, x, y, if (lato.isEmpty()) null else ScrittaMappa(etichetta.split('\n'), x + dx, y + dy, come, 400, 10.5, tenue = true))
    }

    private val nodiTram: List<NodoTram> by lazy {
        listOf(
            nodo("Mancini", 41.9305, 12.4646, 440.0, 262.0, "s"), nodo("Flaminio", 41.9120, 12.4762, 480.0, 420.0), nodo("Belle Arti", 41.9208, 12.4723, 440.0, 354.0, "a"),
            nodo("Valle Giulia", 41.9168, 12.4812, 588.0, 354.0, "d"), nodo("Buenos Aires", 41.9180, 12.5004, 634.0, 434.0, "s"), nodo("Policlinico", 41.9073, 12.5137, 690.0, 490.0),
            nodo("Porta Maggiore", 41.8915, 12.5158, 700.0, 640.0, "u", "P.ta Maggiore"), nodo("Manzoni", 41.8903, 12.5064, 620.0, 640.0), nodo("Colosseo", 41.8899, 12.4942, 500.0, 680.0),
            nodo("Circo Massimo", 41.8834, 12.4880, 500.0, 725.0), nodo("Piramide", 41.8771, 12.4816, 500.0, 780.0), nodo("Porta Portese", 41.8838, 12.4743, 412.0, 800.0, "g", "Porta\nPortese"),
            nodo("Trastevere", 41.8733, 12.4660, 343.0, 786.0), nodo("Casaletto", 41.8774, 12.4404, 170.0, 800.0, "g"), nodo("Termini", 41.9010, 12.5015, 620.0, 560.0),
            nodo("Venezia", 41.8962, 12.4806, 412.0, 640.0, "u"), nodo("Piazza dei Gerani", 41.8845, 12.5570, 960.0, 640.0, "u"), nodo("Togliatti", 41.8935, 12.5790, 1040.0, 618.0, "d"),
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
            t("Porta Maggiore", "Piazza dei Gerani", "700,640;960,640"), t("Porta Maggiore", "Togliatti", "700,640;722,618;1040,618"), t("Belle Arti", "Risorgimento", "440,354;426,354;404,376"),
        )
    }

    /** I nodi dei tram toccati da un percorso, in ordine. */
    private fun nodiDi(fermate: List<Punto>): List<NodoTram> {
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

    /** Cosa non va adesso: per ogni linea il pezzo fermo (null: tutta), e le fermate chiuse. */
    class Guasti(val ferme: Map<String, Pair<PuntoMappa, PuntoMappa>?>, val chiuse: Set<String>)

    /** Le fermate di una linea nella mappa, in ordine, coi loro codici. */
    private fun fermateDi(linea: String): List<Pair<StazioneMappa, String>> {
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
        for (n in valideAdesso(notizie, adessoMs)) for ((linea, stato) in n.stati) {
            val sue = fermateDi(linea)
            if (stato == StatoServizio.INTERROTTA) {
                val tratta = trattaChiusa(n.chiusura.ifEmpty { n.titolo }, sue.map { it.first.nome })
                val pezzo = tratta?.let { (a, b) -> PuntoMappa(sue[a].first.x, sue[a].first.y) to PuntoMappa(sue[b].first.x, sue[b].first.y) }
                // due notizie sulla stessa linea: se una la ferma tutta, e' tutta ferma
                ferme[linea] = if (linea in ferme && ferme[linea] == null) null else pezzo
            } else if (stato == StatoServizio.STAZIONE_CHIUSA) {
                val t = " " + normalizza(n.chiusura.ifEmpty { n.titolo }) + " "
                sue.filter { (s, _) -> nomiStazione(s.nome).any { " $it " in t } }.forEach { chiuse.add(it.second) }
            }
        }
        return Guasti(ferme, chiuse)
    }

    /** Il disegno. [tram]: i percorsi dei tram di oggi, ognuno con le sue fermate. */
    fun disegno(tram: List<List<Punto>>, guasti: Guasti, stato: StatoFerro?): DisegnoMappa {
        val esito = ArrayList<TracciaMappa>()
        val coppie = tram.flatMap { nodiDi(it).zipWithNext() }.map { (a, b) -> setOf(a.nome, b.nome) }.filter { it in trattiTram }.distinct()
        coppie.mapTo(esito) { TracciaMappa(COLORE_TRAM, 3.0, arrotonda(trattiTram.getValue(it), 12.0), false) }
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
        val nodi = coppie.flatten().toSet()
        val suoi = nodiTram.filter { it.nome in nodi && it.scritta != null }.map { n ->
            StazioneMappa(n.nome, n.x, n.y, COLORE_TRAM, 3.4, true, n.scritta, false, emptyList(), n.nome)
        }
        val tutte = stazioni.map { s -> if (s.fermate.any { it in guasti.chiuse }) s.copy(chiusa = true, perVoce = s.nome + ", " + tx("chiusa")) else s }
        val targhe = TARGHE_MAPPA.map { r -> r.split('|') }.filter { it[0] != "Tram" || coppie.isNotEmpty() }.map { c ->
            val p = punto(c[1])
            TargaMappa(c[0], p.x, p.y, 12 + 8.2 * c[0].length, colore(c[2]))
        }
        val frecce = FRECCE_MAPPA.map { r -> r.split('|').let { c -> punto(c[1]).let { ScrittaMappa(listOf("→ " + c[0]), it.x, it.y, "c", 400, 11.0, tenue = true) } } }
        return DisegnoMappa(
            LARGHEZZA, ALTEZZA, arrotonda(punti(TEVERE_MAPPA.first()), 40.0), esito,
            SCAMBI_MAPPA.map { r -> punti(r).let { ScambioMappa(it[0].x, it[0].y, it[1].x, it[1].y) } }, tutte + suoi, targhe,
            frecce + ScrittaMappa(listOf(tx("Tevere")), 412.0, 200.0, "s", 400, 12.0, tenue = true), stato,
        )
    }

    /** La mappa di adesso. Legge l'orario e gli avvisi: senza rete resta il disegno, senza lo stato. */
    suspend fun carica(orario: Orario?): DisegnoMappa = withContext(dispatcherDati) {
        val adesso = adessoMs()
        val tram = orario?.let { o -> runCatching { o.tutteLeLinee.filter { it.tipo == 0 && Rete.di(it.id) == Rete.ROMA }.flatMap { l -> (0..1).map { d -> o.fermateDelPercorso(l.id, d).map { Punto(it.lat, it.lon) } } } }.getOrNull() }.orEmpty().filter { it.isNotEmpty() }
        val notizie = Infomobilita.inCorso()
        val stato = runCatching { statoFerro(notizie, orario?.caricaReteOraria(giornoDiServizio(adesso)), adesso) }.getOrNull()
        disegno(tram, guasti(notizie, adesso), stato)
    }

    /** Il disegno subito, senza aspettare niente: tutte le linee, nessun guasto. */
    fun vuota(): DisegnoMappa = disegno(emptyList(), Guasti(emptyMap(), emptySet()), null)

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

    /** Se la stazione ne apre due (la metro e il treno): i pulsanti da mostrare, codice ed etichetta. */
    fun scelte(s: StazioneMappa): List<Pair<String, String>> {
        val metro = s.fermate.firstOrNull { Rete.di(it) != Rete.TRENITALIA }
        val treno = s.fermate.firstOrNull { Rete.di(it) == Rete.TRENITALIA }
        return listOfNotNull(metro?.let { it to TestiMappaRete.METRO }, treno?.let { it to TestiMappaRete.TRENI })
    }
}
