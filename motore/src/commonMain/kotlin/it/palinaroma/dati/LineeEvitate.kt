package it.palinaroma.dati

/*
 * "Evita una linea" nei tragitti: per esempio la Metro A chiusa per sciopero.
 * Transitous non sa escludere una linea sola, quindi:
 *  - dai risultati si tolgono i tragitti che la usano;
 *  - si fa anche una ricerca senza quel tipo di mezzo (senza metro, senza bus...),
 *    che trova le alternative piu' lente che altrimenti non comparirebbero
 *    (il 70 o il 590 invece della Metro A);
 *  - le due liste si uniscono.
 * Si puo' evitare anche una fermata o una stazione (chiusa per lavori, per
 * sicurezza): si tolgono i tragitti che ci fanno salire, scendere o cambiare, e si
 * cerca scendendo o salendo alla fermata accanto (vedi [fermateAccanto]).
 * Le linee e le fermate evitate valgono 24 ore (uno sciopero, un guasto), poi tornano.
 */

/**
 * Una linea da evitare: il nome come nei risultati ("Metro A", "64"), il tipo di mezzo
 * di Transitous e da quando. Con [fermata] e' invece una fermata (o stazione) da
 * evitare per quel tipo di mezzo: [nome] e' quello della fermata, [fermata] dov'e'.
 */
data class LineaEvitata(
    val nome: String,
    val modo: String,
    val colore: Long,
    val dalMs: Long = 0L,
    val fermata: Punto? = null,
) {
    val eFermata: Boolean get() = fermata != null

    /**
     * Due linee sono la stessa se hanno lo stesso nome e lo stesso tipo di mezzo (il bus "C"
     * non e' la Metro C); due fermate se hanno lo stesso nome e lo stesso genere di mezzo
     * (la stazione Termini della metro non e' quella dei treni).
     */
    val chiave: String
        get() = if (fermata != null) "fermata|" + famigliaMezzo(modo) + "|" + normalizza(nome)
        else modoTransitous(modo) + "|" + nome.trim().lowercase()

    /** "Senza Metro A", "Senza la fermata Barberini" (sulle scelte in cima ai tragitti). */
    val etichetta: String get() = if (fermata != null) TestiLineeEvitate.senzaFermata(nome) else TestiLineeEvitate.senza(nome)

    /** Nel menu: "Metro A", o "Barberini · Metro" per una fermata. */
    val nomeNelMenu: String get() = if (fermata != null) nome + " · " + nomeMezzo(modo) else nome
}

/** Quanto vale "evita": poi la linea torna nei risultati. */
const val DURATA_LINEE_EVITATE_MS = 24 * 60 * 60_000L

/** Il tipo di mezzo come lo chiede Transitous (i nomi vecchi diventano quelli nuovi). */
fun modoTransitous(modo: String): String = when (modo) {
    "METRO" -> "SUBWAY"
    "REGIONAL_FAST_RAIL" -> "REGIONAL_RAIL"
    "AREAL_LIFT", "CABLE_CAR" -> "AERIAL_LIFT"
    else -> modo
}

/** La linea di un tratto con un mezzo, da poter evitare. */
fun lineaDelTratto(t: Tratto, adessoMs: Long = 0L): LineaEvitata =
    LineaEvitata(t.linea.ifEmpty { t.nomeMezzo }, modoTransitous(t.modo), coloreTratto(t), adessoMs)

/**
 * Le linee evitate ancora valide (meno di 24 ore). Una scelta "dopo" [adessoMs] vale:
 * le schermate aggiornano il loro "adesso" ogni tanto, la scelta e' appena fatta.
 */
fun lineeEvitateAttive(evitate: List<LineaEvitata>, adessoMs: Long): List<LineaEvitata> =
    evitate.filter { adessoMs - it.dalMs < DURATA_LINEE_EVITATE_MS }

/** Una fermata del tragitto ([tappa], col tipo di mezzo [modo]) e' la fermata evitata [f]: vicina, stesso genere di mezzo. */
fun eFermataEvitata(tappa: Tappa, modo: String, f: LineaEvitata): Boolean {
    val p = f.fermata ?: return false
    if (tappa.lat.isNaN() || tappa.lon.isNaN()) return false
    if (famigliaMezzo(modo) != famigliaMezzo(f.modo)) return false
    val d = distanzaMetri(tappa.lat, tappa.lon, p.lat, p.lon)
    // le paline di bus e tram sono piccole: quella accanto, con un altro nome, resta buona
    val vicino = if (famigliaMezzo(modo) == "BUS" || famigliaMezzo(modo) == "TRAM") STESSA_PALINA else VICINO_ALLA_FERMATA
    return d <= vicino || (d <= STESSO_NOME_ENTRO && normalizza(tappa.nome) == normalizza(f.nome))
}

/** La stessa palina di bus o tram, con le coordinate un po' diverse. */
private const val STESSA_PALINA = 30.0

/** Le banchine di una stessa stazione possono essere a qualche decina di metri. */
private const val VICINO_ALLA_FERMATA = 120.0

/** Le fermate con lo stesso nome (i capolinea di Termini) anche piu' lontane. */
private const val STESSO_NOME_ENTRO = 400.0

/**
 * Il tragitto usa una delle linee [evitate], o fa salire, scendere o cambiare a una
 * fermata evitata (passarci senza fermarsi va bene: la metro non ferma, il treno nemmeno).
 */
fun usaLineeEvitate(t: Tragitto, evitate: List<LineaEvitata>): Boolean {
    if (evitate.isEmpty()) return false
    val chiavi = evitate.filter { !it.eFermata }.map { it.chiave }.toSet()
    val fermate = evitate.filter { it.eFermata }
    return t.mezzi.any { m ->
        lineaDelTratto(m).chiave in chiavi ||
            fermate.any { f -> eFermataEvitata(m.da, m.modo, f) || eFermataEvitata(m.a, m.modo, f) }
    }
}

/** I tipi di mezzo da chiedere a Transitous: tutti tranne [senza]. */
private val MODI_MEZZI = listOf(
    "TRAM", "SUBWAY", "FERRY", "AIRPLANE", "BUS", "COACH", "HIGHSPEED_RAIL", "LONG_DISTANCE",
    "NIGHT_RAIL", "REGIONAL_RAIL", "SUBURBAN", "FUNICULAR", "AERIAL_LIFT", "OTHER",
)

/** Gli stessi con i nomi che Transitous conosce da sempre (se non accetta quelli nuovi). */
private val MODI_MEZZI_SICURI = listOf(
    "TRAM", "SUBWAY", "FERRY", "AIRPLANE", "BUS", "COACH", "HIGHSPEED_RAIL", "LONG_DISTANCE",
    "NIGHT_RAIL", "REGIONAL_RAIL", "FUNICULAR", "OTHER",
)

/** Il parametro transitModes senza il tipo di mezzo [senza]; null se non c'e' niente da togliere. */
fun modiSenza(senza: String, sicuri: Boolean = false): String? {
    val tutti = if (sicuri) MODI_MEZZI_SICURI else MODI_MEZZI
    val m = modoTransitous(senza)
    if (m !in tutti) return null
    return tutti.filter { it != m }.joinToString(",")
}

/** I tipi di mezzo delle linee evitate (al massimo 3 ricerche in piu'; le fermate non contano). */
fun modiDaEvitare(evitate: List<LineaEvitata>): List<String> =
    evitate.filter { !it.eFermata }.map { modoTransitous(it.modo) }.distinct().take(3)

/**
 * Unisce i risultati della ricerca normale e di quelle senza i tipi di mezzo delle
 * linee evitate: senza doppioni, senza le linee evitate, in ordine di partenza.
 */
fun uniscTragittiSenzaLinee(liste: List<List<Tragitto>>, evitate: List<LineaEvitata>): List<Tragitto> =
    liste.flatten().filter { !usaLineeEvitate(it, evitate) }.distinctBy { it.chiave }.sortedBy { it.partenza }

/** Le linee dei tragitti trovati, nell'ordine in cui compaiono, per scegliere quale evitare. */
fun lineeDaEvitare(tragitti: List<Tragitto>, evitate: List<LineaEvitata>): List<LineaEvitata> {
    val gia = evitate.map { it.chiave }.toSet()
    return tragitti.flatMap { t -> t.mezzi.map { lineaDelTratto(it) } }
        .distinctBy { it.chiave }
        .filter { it.chiave !in gia }
}

/** La fermata dove si sale o si scende ([tappa], col mezzo del tratto [t]) come fermata da evitare. */
fun fermataDelTratto(tappa: Tappa, t: Tratto, adessoMs: Long = 0L): LineaEvitata =
    LineaEvitata(pulisciNome(tappa.nome), modoTransitous(t.modo), coloreTratto(t), adessoMs, Punto(tappa.lat, tappa.lon))

/**
 * Le fermate dove i tragitti trovati fanno salire, scendere o cambiare (al massimo
 * [quante]), per scegliere quale evitare: una stazione chiusa per lavori.
 */
fun fermateDaEvitare(tragitti: List<Tragitto>, evitate: List<LineaEvitata>, quante: Int = 10): List<LineaEvitata> {
    val gia = evitate.map { it.chiave }.toSet()
    return tragitti.flatMap { t -> t.mezzi.flatMap { m -> listOf(fermataDelTratto(m.da, m), fermataDelTratto(m.a, m)) } }
        .filter { f -> f.nome.isNotBlank() && f.fermata?.lat?.isNaN() == false }
        .distinctBy { it.chiave }
        .filter { it.chiave !in gia }
        .take(quante)
}

/**
 * Dove scendere o salire invece che alle fermate evitate: la fermata prima sulla stessa
 * corsa (per chi ci scendeva) o quella dopo (per chi ci saliva), come id di Transitous.
 * Una ricerca "via" quella fermata, scendendo li', trova il tragitto che la evita.
 */
fun fermateAccanto(tragitti: List<Tragitto>, evitate: List<LineaEvitata>, quante: Int = 2): List<String> {
    val fermate = evitate.filter { it.eFermata }
    if (fermate.isEmpty()) return emptyList()
    fun evitata(tappa: Tappa, modo: String) = fermate.any { eFermataEvitata(tappa, modo, it) }
    val accanto = ArrayList<String>()
    for (t in tragitti) {
        for (m in t.mezzi) {
            val candidati = buildList {
                if (evitata(m.a, m.modo)) addAll(m.intermedie.asReversed())
                if (evitata(m.da, m.modo)) addAll(m.intermedie)
            }
            // la prima fermata accanto che non e' anche lei evitata (Termini e Repubblica chiuse insieme)
            candidati.firstOrNull { it.fermataId != null && !it.cancellata && !evitata(it, m.modo) }
                ?.fermataId?.let { if (it !in accanto) accanto += it }
            if (accanto.size >= quante) return accanto
        }
    }
    return accanto
}

/** Aggiunge [linea] alle evitate (da adesso), o la toglie se c'e' gia'. */
fun cambiaLineaEvitata(evitate: List<LineaEvitata>, linea: LineaEvitata, adessoMs: Long): List<LineaEvitata> {
    val senza = evitate.filter { it.chiave != linea.chiave }
    return if (senza.size < evitate.size) senza else senza + linea.copy(dalMs = adessoMs)
}

object TestiLineeEvitate {
    val EVITA: String get() = tx("Evita una linea o una fermata")
    val LINEE: String get() = tx("Linee")
    val FERMATE: String get() = tx("Fermate")
    val SPIEGAZIONE: String get() = tx("I tragitti senza le linee e le fermate scelte, per 24 ore: per esempio se una metro è chiusa per sciopero o una stazione per lavori.")
    fun senza(nome: String): String = tx("Senza {0}", nome)
    fun senzaFermata(nome: String): String = tx("Senza la fermata {0}", nome)
    fun togli(nome: String): String = tx("Usa di nuovo {0}", nome)
    val NESSUN_TRAGITTO: String get() = tx("Nessun tragitto senza le linee evitate in questo orario. Prova a cambiare l'ora o a usarne di nuovo una.")
}

/** Le linee e le fermate evitate come testo da salvare (nome, tipo di mezzo, colore, da quando; per le fermate dove sono). */
object CodificaLineeEvitate {
    fun scrivi(evitate: List<LineaEvitata>): String =
        ScriviJson.testo(
            evitate.map {
                val f = it.fermata
                val base = mapOf("nome" to it.nome, "modo" to it.modo, "colore" to it.colore, "dal" to it.dalMs)
                if (f == null) base else base + mapOf("lat" to f.lat, "lon" to f.lon)
            },
        )

    fun leggi(testo: String?): List<LineaEvitata> = runCatching {
        val elenco = Json.leggi(testo?.takeIf { it.isNotBlank() } ?: return emptyList()) as? List<*> ?: return emptyList()
        elenco.mapNotNull { v ->
            val o = v as? Map<*, *> ?: return@mapNotNull null
            LineaEvitata(
                nome = o["nome"] as? String ?: return@mapNotNull null,
                modo = o["modo"] as? String ?: return@mapNotNull null,
                colore = (o["colore"] as? Number)?.toLong() ?: Colori.PORPORA,
                dalMs = (o["dal"] as? Number)?.toLong() ?: 0L,
                fermata = (o["lat"] as? Number)?.toDouble()?.let { lat ->
                    (o["lon"] as? Number)?.toDouble()?.let { lon -> Punto(lat, lon) }
                },
            )
        }
    }.getOrDefault(emptyList())
}
