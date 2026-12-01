package it.palinaroma.dati

import kotlinx.coroutines.CancellationException

/*
 * Ascensori, scale mobili e accessi chiusi nelle stazioni della metro: la pagina
 * "Accessibilita' stazioni metro" di ATAC (una tabella: linea, stazione, stato
 * dell'accessibilita', stato dei servizi di stazione). Si legge solo quando
 * si apre una stazione della metro, al massimo ogni 10 minuti; quello che non
 * e' "Accessibile" (o un accesso chiuso) diventa un avviso della stazione.
 */

const val INDIRIZZO_ACCESSIBILITA_ATAC = "https://www.atac.roma.it/tempo-reale/accessibilit%C3%A0-stazioni-metroferroviarie"

/** Una riga della tabella di ATAC. [linea]: "A", "B", "B1", "C". */
data class StatoStazione(val linea: String, val stazione: String, val accessibilita: String, val servizi: String) {
    /** C'e' qualcosa da dire: non pienamente accessibile o un accesso chiuso. */
    val daSegnalare: Boolean get() = !normalizza(accessibilita).equals("accessibile") || servizi.isNotBlank()
}

// [\\s\\S] e non "." con DOT_MATCHES_ALL, che c'e' solo sulla JVM
private val RIGA = Regex("<tr\\b[^>]*>([\\s\\S]*?)</tr>", RegexOption.IGNORE_CASE)
private val CELLA = Regex("<t[dh]\\b[^>]*>([\\s\\S]*?)</t[dh]>", RegexOption.IGNORE_CASE)
private val A_CAPO = Regex("<br\\s*/?>|</p>|</div>|</li>", RegexOption.IGNORE_CASE)
private val ETICHETTE = Regex("<[^>]+>")
private val ENTITA_NUMERICA = Regex("&#(x?)([0-9a-fA-F]+);")
private val LINEA = Regex("^LINEA\\s+([A-C]\\d?)\\b", RegexOption.IGNORE_CASE)

/** Il testo di una cella: senza etichette HTML, con le entita' sciolte e gli spazi in ordine. */
internal fun testoCella(html: String): String {
    var t = A_CAPO.replace(html, " ")
    t = ETICHETTE.replace(t, "")
    t = ENTITA_NUMERICA.replace(t) { m ->
        val codice = m.groupValues[2].toIntOrNull(if (m.groupValues[1].isEmpty()) 10 else 16)
        codice?.let { c -> if (c in 0..0xFFFF) c.toChar().toString() else "" } ?: ""
    }
    t = t.replace("&nbsp;", " ").replace("&rsquo;", "’").replace("&lsquo;", "‘").replace("&quot;", "\"")
        .replace("&agrave;", "à").replace("&egrave;", "è").replace("&eacute;", "é").replace("&igrave;", "ì")
        .replace("&ograve;", "ò").replace("&ugrave;", "ù").replace("&Agrave;", "À").replace("&Egrave;", "È")
        .replace("&ndash;", "–").replace("&mdash;", "—").replace("&rdquo;", "”").replace("&ldquo;", "“")
        .replace("&lt;", "<").replace("&gt;", ">").replace("&#39;", "'").replace("&amp;", "&")
    // il link "Info qui" della pagina non dice niente fuori da li'
    return t.replace(Regex("\\s+"), " ").replace(Regex("\\s*Info qui\\s*", RegexOption.IGNORE_CASE), " ").trim()
}

/** Le righe della tabella di ATAC; una riga senza la linea prende quella della riga prima. */
fun leggiAccessibilitaAtac(html: String): List<StatoStazione> {
    val stati = ArrayList<StatoStazione>()
    var lineaPrima: String? = null
    for (riga in RIGA.findAll(html)) {
        val celle = CELLA.findAll(riga.groupValues[1]).map { testoCella(it.groupValues[1]) }.toList()
        if (celle.size < 3) continue
        val linea = LINEA.find(celle[0])?.groupValues?.get(1)?.uppercase()
        val (l, resto) = when {
            linea != null -> linea to celle.drop(1)
            lineaPrima != null && celle.size == 3 -> lineaPrima to celle
            else -> continue
        }
        lineaPrima = l
        val stazione = resto.getOrNull(0).orEmpty()
        if (stazione.isEmpty() || normalizza(stazione) == "stazioni") continue
        stati.add(StatoStazione(l, stazione, resto.getOrNull(1).orEmpty(), resto.getOrNull(2).orEmpty()))
    }
    return stati
}

/** Le lettere delle linee della metro di una fermata ("MEA" -> "A", "Metro B1" -> "B1"). */
fun lettereMetro(nomiLinee: Collection<String>): Set<String> = nomiLinee.mapNotNull { n ->
    Regex("^(?:ME|Metro\\s*)([A-C]\\d?)$", RegexOption.IGNORE_CASE).find(n.trim())?.groupValues?.get(1)?.uppercase()
}.toSet()

/**
 * Le righe di ATAC per la stazione [nome] (come nell'orario) sulle linee [linee]
 * ("A", "B"...): stesso nome, o il nome di ATAC all'inizio di quello dell'orario
 * ("Ottaviano" per "Ottaviano - S. Pietro - Musei Vaticani").
 */
fun statiDellaStazione(stati: List<StatoStazione>, nome: String, linee: Set<String>): List<StatoStazione> {
    val n = paroleStazione(nome)
    return stati.filter { s ->
        val stessaLinea = linee.isEmpty() || s.linea in linee || (s.linea.startsWith("B") && linee.any { it.startsWith("B") })
        stessaLinea && stessaStazione(paroleStazione(s.stazione), n)
    }
}

/** Le parole di un nome di stazione, senza "(MC)", "MA", "MB" che dicono solo la linea. */
private fun paroleStazione(nome: String): List<String> =
    normalizza(nome).split(' ').filter { it.isNotEmpty() && it !in setOf("ma", "mb", "mc", "metro") }

/**
 * Lo stesso nome, anche se uno dei due e' piu' lungo ("Ottaviano" e "Ottaviano
 * S. Pietro Musei Vaticani") o abbreviato ("S. Giovanni" e "San Giovanni").
 */
private fun stessaStazione(a: List<String>, b: List<String>): Boolean {
    if (a.isEmpty() || b.isEmpty()) return false
    val (corto, lungo) = if (a.size <= b.size) a to b else b to a
    return corto.indices.all { i ->
        val x = corto[i]
        val y = lungo[i]
        x == y || (x.length == 1 && y.startsWith(x)) || (y.length == 1 && x.startsWith(y))
    }
}

/** Gli avvisi della stazione, come quelli di Roma Mobilita' (stessa scheda sulle app). */
fun avvisiAccessibilita(stati: List<StatoStazione>): List<SchedaAvviso> =
    stati.filter { it.daSegnalare }.distinctBy { listOf(it.accessibilita, it.servizi) }.map { s ->
        val parti = listOfNotNull(
            s.accessibilita.takeIf { normalizza(it) != "accessibile" && it.isNotBlank() },
            s.servizi.takeIf { it.isNotBlank() },
        )
        SchedaAvviso(
            id = "atac-" + s.linea + "-" + normalizza(s.stazione),
            titolo = tx("Ascensori e accessi · Metro {0}", s.linea),
            testo = parti.joinToString(". ") { it.trimEnd('.') } + ".",
            tipo = tx("Accessibilità"),
            periodo = null,
            url = INDIRIZZO_ACCESSIBILITA_ATAC,
            linee = listOf("Metro " + s.linea),
            futuro = false,
            perVoce = tx("Ascensori e accessi, Metro {0}: {1}", s.linea, parti.joinToString(". ")),
        )
    }

object AccessibilitaAtac {
    private val pagina = FeedInMemoria(
        validitaMs = 10 * 60_000L,
        tolleranzaMs = 60 * 60_000L,
        scarica = { etag, modificato -> scaricaFeed(INDIRIZZO_ACCESSIBILITA_ATAC, etag, modificato) },
        decodifica = { leggiAccessibilitaAtac(it.decodeToString()) },
    )

    /** Le righe di ATAC (vuoto se la pagina non si legge: non deve fermare nient'altro). */
    suspend fun tutte(): List<StatoStazione> {
        if (!Collegamento.http.puoLeggere(INDIRIZZO_ACCESSIBILITA_ATAC)) return emptyList()
        return try {
            pagina.ottieni()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    }
}
