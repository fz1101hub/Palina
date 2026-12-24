package it.palinaroma.dati

/*
 * Le alternative a una linea evitata con altre linee dello stesso tipo (il 64
 * evitato: il 40, l'H, il 60...). Transitous non sa escludere una linea sola,
 * ma sa passare per una fermata ("via"). Con le linee e i percorsi dell'orario
 * di Palina si cercano le linee che fanno lo stesso pezzo di strada della linea
 * evitata (dove si sale e dove si scende) e, su ciascuna, una fermata dove la
 * linea evitata non passa: la ricerca "via quella fermata" trova un tragitto con
 * l'altra linea. Se nessuna linea fa tutto il pezzo, si cerca un cambio: una
 * linea dalla salita e una verso la discesa che si incontrano.
 */

/** Quello che serve dell'orario: fermate vicine, linee di una fermata, percorsi, linee per nome. */
interface ReteDiLinee {
    fun fermateVicine(lat: Double, lon: Double, raggio: Double): List<Pair<Fermata, Double>>
    fun lineeAllaFermata(fermataId: String): List<LineaFermata>
    fun fermateDelPercorso(lineaId: String, direzione: Int): List<Fermata>

    /** Le linee dell'orario che sono [evitata] (stesso nome e tipo di mezzo). */
    fun lineeUguali(evitata: LineaEvitata): List<Linea>
}

/** L'orario di Palina come [ReteDiLinee]. */
fun Orario.comeRete(): ReteDiLinee = object : ReteDiLinee {
    override fun fermateVicine(lat: Double, lon: Double, raggio: Double) = this@comeRete.fermateVicine(lat, lon, raggio)
    override fun lineeAllaFermata(fermataId: String) = this@comeRete.lineeAllaFermata(fermataId)
    override fun fermateDelPercorso(lineaId: String, direzione: Int) = this@comeRete.fermateDelPercorso(lineaId, direzione)
    override fun lineeUguali(evitata: LineaEvitata) = tutteLeLinee.filter { stessaLinea(it, evitata) }
}

/** Il tipo di mezzo di una linea dell'orario (route_type di GTFS) come lo dice Transitous. */
fun modoDaTipo(tipo: Int): String = when (tipo) {
    0, in 900..999 -> "TRAM"
    1, in 400..499 -> "SUBWAY"
    2, in 100..199 -> "REGIONAL_RAIL"
    4, 1000, 1200 -> "FERRY"
    5, 6, 1300 -> "AERIAL_LIFT"
    7, 1400 -> "FUNICULAR"
    else -> "BUS"
}

/** I treni sono tutti "treno" (Transitous e l'orario possono dare tipi diversi alla stessa linea). */
fun famigliaMezzo(modo: String): String = when (val m = modoTransitous(modo)) {
    "HIGHSPEED_RAIL", "LONG_DISTANCE", "NIGHT_RAIL", "REGIONAL_RAIL", "SUBURBAN", "RAIL" -> "RAIL"
    "COACH", "BUS" -> "BUS"
    else -> m
}

/** La linea dell'orario e' la linea evitata: stesso nome (come lo scrive Transitous) e stesso tipo di mezzo. */
fun stessaLinea(linea: Linea, evitata: LineaEvitata): Boolean {
    val modo = modoDaTipo(linea.tipo)
    return famigliaMezzo(modo) == famigliaMezzo(evitata.modo) &&
        nomeLinea(linea.nome, linea.descrizione, modo).trim().equals(evitata.nome.trim(), ignoreCase = true)
}

/** Il pezzo di un tragitto fatto con una linea evitata: dove si sale e dove si scende. */
data class PezzoEvitato(val salita: Punto, val discesa: Punto)

/** I pezzi fatti con le linee [evitate] nei tragitti trovati (al massimo 2, diversi). */
fun pezziEvitati(tragitti: List<Tragitto>, evitate: List<LineaEvitata>): List<PezzoEvitato> {
    val chiavi = evitate.map { it.chiave }.toSet()
    return tragitti.flatMap { t -> t.mezzi.filter { lineaDelTratto(it).chiave in chiavi } }
        .map { PezzoEvitato(Punto(it.da.lat, it.da.lon), Punto(it.a.lat, it.a.lon)) }
        .filter { !it.salita.lat.isNaN() && !it.discesa.lat.isNaN() }
        .distinctBy { listOf(arrotonda(it.salita), arrotonda(it.discesa)) }
        .take(2)
}

private fun arrotonda(p: Punto) = (p.lat * 1000).toInt() to (p.lon * 1000).toInt()

/** Quanto lontano a piedi si cercano le fermate delle altre linee, dalla salita e dalla discesa. */
private const val RAGGIO_FERMATE = 500.0

/** Una fermata "via" e' buona se la linea evitata non ci passa vicino. */
private const val LONTANO_DALLA_LINEA = 150.0

/** Una fermata da cui passare per evitare la linea, e quanto e' buona (meno e' meglio). */
data class FermataVia(val fermataId: String, val linea: String, val costo: Double)

/**
 * Le fermate "via" per i [pezzi] fatti con le linee [evitate]: prima le linee che
 * fanno tutto il pezzo (al massimo [quante], una per linea), poi i cambi.
 */
fun fermateVia(rete: ReteDiLinee, pezzi: List<PezzoEvitato>, evitate: List<LineaEvitata>, quante: Int = 2): List<FermataVia> {
    if (pezzi.isEmpty()) return emptyList()
    val escluse = evitate.flatMap { rete.lineeUguali(it) }
    val idEscluse = escluse.map { it.id }.toSet()
    val percorsi = HashMap<Pair<String, Int>, List<Fermata>>()
    fun percorso(id: String, direzione: Int) = percorsi.getOrPut(id to direzione) { rete.fermateDelPercorso(id, direzione) }
    // dove passa la linea evitata (le due direzioni): li' non serve passare
    val fermateEscluse = escluse.flatMap { l -> (0..1).flatMap { percorso(l.id, it) } }
    fun lontanaDallaLinea(f: Fermata) = fermateEscluse.none { distanzaMetri(f.lat, f.lon, it.lat, it.lon) < LONTANO_DALLA_LINEA }
    fun evitata(l: Linea) = l.id in idEscluse || evitate.any { stessaLinea(l, it) }

    val trovate = ArrayList<FermataVia>()
    for (pezzo in pezzi) {
        val daSalita = rete.fermateVicine(pezzo.salita.lat, pezzo.salita.lon, RAGGIO_FERMATE).take(12)
        val versoDiscesa = rete.fermateVicine(pezzo.discesa.lat, pezzo.discesa.lon, RAGGIO_FERMATE).take(12)
        val distanzaDiscesa = versoDiscesa.associate { it.first.id to it.second }

        // 1. una linea che fa tutto il pezzo
        for ((f, metriSalita) in daSalita) {
            for (lf in rete.lineeAllaFermata(f.id)) {
                if (evitata(lf.linea)) continue
                val p = percorso(lf.linea.id, lf.direzione)
                val i = p.indexOfFirst { it.id == f.id }.takeIf { it >= 0 } ?: continue
                val j = (i + 1 until p.size).firstOrNull { p[it].id in distanzaDiscesa } ?: continue
                // la fermata di mezzo piu' vicina al centro del pezzo dove la linea evitata non passa
                val via = (i + 1..j).sortedBy { kotlin.math.abs(it - (i + j) / 2.0) }.map { p[it] }.firstOrNull { lontanaDallaLinea(it) } ?: continue
                trovate += FermataVia(via.id, lf.linea.nome, metriSalita + distanzaDiscesa.getValue(p[j].id) + (j - i) * 100.0)
            }
        }
        // 2. un cambio: una linea dalla salita e una verso la discesa che si incontrano
        if (trovate.isEmpty()) {
            val dopoSalita = daSalita.flatMap { (f, _) ->
                rete.lineeAllaFermata(f.id).filter { !evitata(it.linea) }.flatMap { lf ->
                    val p = percorso(lf.linea.id, lf.direzione)
                    val i = p.indexOfFirst { it.id == f.id }
                    if (i < 0) emptyList() else p.drop(i + 1).take(25)
                }
            }.distinctBy { it.id }.take(300)
            val primaDiscesa = versoDiscesa.flatMap { (f, _) ->
                rete.lineeAllaFermata(f.id).filter { !evitata(it.linea) }.flatMap { lf ->
                    val p = percorso(lf.linea.id, lf.direzione)
                    val j = p.indexOfFirst { it.id == f.id }
                    if (j <= 0) emptyList() else p.take(j).takeLast(25)
                }
            }.distinctBy { it.id }.take(300)
            for (a in dopoSalita) {
                if (!lontanaDallaLinea(a)) continue
                val b = primaDiscesa.minByOrNull { distanzaMetri(a.lat, a.lon, it.lat, it.lon) } ?: continue
                val cambio = distanzaMetri(a.lat, a.lon, b.lat, b.lon)
                if (cambio <= 200.0) trovate += FermataVia(a.id, "", 1_000.0 + cambio)
            }
        }
    }
    return trovate.sortedBy { it.costo }
        .distinctBy { it.linea.ifEmpty { it.fermataId } }
        .distinctBy { it.fermataId }
        .take(quante)
}
