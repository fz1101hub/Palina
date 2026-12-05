package it.palinaroma.dati

/*
 * "Evita una linea" nei tragitti: per esempio la Metro A chiusa per sciopero.
 * Transitous non sa escludere una linea sola, quindi:
 *  - dai risultati si tolgono i tragitti che la usano;
 *  - si fa anche una ricerca senza quel tipo di mezzo (senza metro, senza bus...),
 *    che trova le alternative piu' lente che altrimenti non comparirebbero
 *    (il 70 o il 590 invece della Metro A);
 *  - le due liste si uniscono.
 * Le linee evitate valgono 24 ore (uno sciopero, un guasto), poi tornano.
 */

/** Una linea da evitare: il nome come nei risultati ("Metro A", "64"), il tipo di mezzo di Transitous e da quando. */
data class LineaEvitata(val nome: String, val modo: String, val colore: Long, val dalMs: Long = 0L) {
    /** Due linee sono la stessa se hanno lo stesso nome e lo stesso tipo di mezzo (il bus "C" non e' la Metro C). */
    val chiave: String get() = modoTransitous(modo) + "|" + nome.trim().lowercase()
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

/** Il tragitto usa una delle linee [evitate]. */
fun usaLineeEvitate(t: Tragitto, evitate: List<LineaEvitata>): Boolean {
    if (evitate.isEmpty()) return false
    val chiavi = evitate.map { it.chiave }.toSet()
    return t.mezzi.any { lineaDelTratto(it).chiave in chiavi }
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

/** I tipi di mezzo delle linee evitate (al massimo 3 ricerche in piu'). */
fun modiDaEvitare(evitate: List<LineaEvitata>): List<String> = evitate.map { modoTransitous(it.modo) }.distinct().take(3)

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

/** Aggiunge [linea] alle evitate (da adesso), o la toglie se c'e' gia'. */
fun cambiaLineaEvitata(evitate: List<LineaEvitata>, linea: LineaEvitata, adessoMs: Long): List<LineaEvitata> {
    val senza = evitate.filter { it.chiave != linea.chiave }
    return if (senza.size < evitate.size) senza else senza + linea.copy(dalMs = adessoMs)
}

object TestiLineeEvitate {
    val EVITA: String get() = tx("Evita una linea")
    val SPIEGAZIONE: String get() = tx("I tragitti senza le linee scelte, per 24 ore: per esempio se una metro è chiusa per sciopero.")
    fun senza(nome: String): String = tx("Senza {0}", nome)
    fun togli(nome: String): String = tx("Usa di nuovo {0}", nome)
    val NESSUN_TRAGITTO: String get() = tx("Nessun tragitto senza le linee evitate in questo orario. Prova a cambiare l'ora o a usarne di nuovo una.")
}

/** Le linee evitate come testo da salvare (una per riga: nome, tipo di mezzo, colore, da quando). */
object CodificaLineeEvitate {
    fun scrivi(evitate: List<LineaEvitata>): String =
        ScriviJson.testo(evitate.map { mapOf("nome" to it.nome, "modo" to it.modo, "colore" to it.colore, "dal" to it.dalMs) })

    fun leggi(testo: String?): List<LineaEvitata> = runCatching {
        val elenco = Json.leggi(testo?.takeIf { it.isNotBlank() } ?: return emptyList()) as? List<*> ?: return emptyList()
        elenco.mapNotNull { v ->
            val o = v as? Map<*, *> ?: return@mapNotNull null
            LineaEvitata(
                nome = o["nome"] as? String ?: return@mapNotNull null,
                modo = o["modo"] as? String ?: return@mapNotNull null,
                colore = (o["colore"] as? Number)?.toLong() ?: Colori.PORPORA,
                dalMs = (o["dal"] as? Number)?.toLong() ?: 0L,
            )
        }
    }.getOrDefault(emptyList())
}
