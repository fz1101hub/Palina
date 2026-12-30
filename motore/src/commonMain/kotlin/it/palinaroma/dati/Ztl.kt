package it.palinaroma.dati

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.number
import kotlinx.datetime.plus
import kotlin.math.abs

/*
 * Le ZTL di Roma e i blocchi del traffico: quali sono attive adesso, quando ripartono, se
 * l'arrivo ci cade dentro, e le domeniche ecologiche. Nessuno pubblica lo stato dei varchi:
 * si calcola dagli orari della pagina di Roma Mobilita' (che si legge ogni volta, perche' a
 * Natale cambiano), e se la pagina non si legge da quelli abituali scritti qui. I confini
 * sono quelli ufficiali (ConfiniZtl.kt).
 */

/** Quando una ZTL e' attiva: nei [giorni] (1 = lunedi'), da [da] a [a] minuti dalla mezzanotte ([a] oltre 1440: il giorno dopo). */
data class FasciaZtl(
    val giorni: Set<Int>,
    val da: Int,
    val a: Int,
    /** Anche nei giorni festivi. */
    val festivi: Boolean = false,
    /** Solo in questi mesi (vuoto: sempre). */
    val mesi: Set<Int> = emptySet(),
    /** Mai in questi mesi. */
    val maiNei: Set<Int> = emptySet(),
)

enum class ZonaZtl(val codice: String, internal val confine: String?) {
    CENTRO_GIORNO("centro", "CENTRO_GIORNO"),
    CENTRO_NOTTE("centro", "CENTRO_NOTTE"),
    TRIDENTE("tridente", "TRIDENTE"),
    TRASTEVERE_GIORNO("trastevere", "TRASTEVERE_GIORNO"),
    TRASTEVERE_NOTTE("trastevere", "TRASTEVERE_NOTTE"),
    SAN_LORENZO("sanlorenzo", "SAN_LORENZO"),
    TESTACCIO("testaccio", "TESTACCIO"),

    /** Si entra e si esce dallo stesso varco: e' vietato solo attraversarla. */
    APPIA("appia", null),
}

/** Orari straordinari: dal [dal] al [al] le [zone] sono attive tutti i giorni [da]-[a], tranne [tranne]. */
data class EccezioneZtl(val zone: Set<ZonaZtl>, val dal: LocalDate, val al: LocalDate, val da: Int, val a: Int, val tranne: Set<LocalDate> = emptySet())

/** Gli orari di tutte le ZTL. */
data class OrariZtl(
    val fasce: Map<ZonaZtl, List<FasciaZtl>>,
    val eccezioni: List<EccezioneZtl> = emptyList(),
    /** Letti adesso dalla pagina di Roma Mobilita'; falso: quelli abituali. */
    val letti: Boolean = false,
    /** Un orario straordinario che non si e' capito: si mostra com'e' scritto. */
    val avviso: String? = null,
)

private val FERIALI = setOf(1, 2, 3, 4, 5)
private const val AGOSTO = 8
private const val GIORNO_MIN = 24 * 60

/** Gli orari abituali (romamobilita.it, dicembre 2026). */
val ORARI_ZTL_ABITUALI = OrariZtl(
    mapOf(
        ZonaZtl.CENTRO_GIORNO to listOf(FasciaZtl(FERIALI, 390, 1080), FasciaZtl(setOf(6), 840, 1080)),
        ZonaZtl.CENTRO_NOTTE to listOf(FasciaZtl(setOf(5, 6), 1380, GIORNO_MIN + 180, maiNei = setOf(AGOSTO))),
        ZonaZtl.TRIDENTE to listOf(FasciaZtl(FERIALI, 390, 1140), FasciaZtl(setOf(6), 600, 1140)),
        ZonaZtl.TRASTEVERE_GIORNO to listOf(FasciaZtl(FERIALI + 6, 390, 600)),
        ZonaZtl.TRASTEVERE_NOTTE to listOf(
            FasciaZtl(setOf(5, 6), 1290, GIORNO_MIN + 180, festivi = true, maiNei = setOf(AGOSTO)),
            FasciaZtl(setOf(3, 4), 1290, GIORNO_MIN + 180, festivi = true, mesi = (5..10).toSet(), maiNei = setOf(AGOSTO)),
        ),
        ZonaZtl.SAN_LORENZO to listOf(
            FasciaZtl(setOf(5, 6), 1290, GIORNO_MIN + 180, festivi = true, maiNei = setOf(AGOSTO)),
            FasciaZtl(setOf(3, 4), 1290, GIORNO_MIN + 180, festivi = true, mesi = (5..10).toSet(), maiNei = setOf(AGOSTO)),
        ),
        ZonaZtl.TESTACCIO to listOf(FasciaZtl(setOf(5, 6), 1380, GIORNO_MIN + 180, maiNei = setOf(AGOSTO))),
        ZonaZtl.APPIA to listOf(FasciaZtl(setOf(6, 7), 420, 1140, festivi = true, maiNei = setOf(AGOSTO))),
    ),
)

// --- gli orari dalla pagina

private val MESI_IT = listOf("gennaio", "febbraio", "marzo", "aprile", "maggio", "giugno", "luglio", "agosto", "settembre", "ottobre", "novembre", "dicembre")
private val GIORNI_IT = listOf("lunedi", "martedi", "mercoledi", "giovedi", "venerdi", "sabato", "domenica")
private val M = MESI_IT.joinToString("|")
private val G = GIORNI_IT.joinToString("|")
private const val ORA = "(\\d{1,2})(?:[.:,](\\d{2}))?"

/** Minuscole, senza accenti, spazi semplici; i segni restano (servono "6.30-18.00" e le parentesi). */
private fun piano(html: String): String {
    val t = html.replace(Regex("<(script|style)[^>]*>[\\s\\S]*?</(script|style)>", RegexOption.IGNORE_CASE), " ").replace(Regex("<[^>]+>"), " ")
        .replace("&nbsp;", " ").replace("&#8211;", "-").replace("&ndash;", "-").replace("&#8217;", "'").replace("&rsquo;", "'")
        .replace("&#8220;", "\"").replace("&#8221;", "\"").replace("&amp;", "&").replace(Regex("&#?\\w+;"), " ")
        .replace('–', '-').replace('’', '\'').replace('“', '"').replace('”', '"').replace('\u00A0', ' ').replace("°", "")
    return senzaAccenti(t).lowercase().replace(Regex("\\s+"), " ").trim()
}

private fun minuti(ora: String, min: String): Int = ora.toInt() * 60 + (min.toIntOrNull() ?: 0)

private val SEZIONE = Regex(
    "\\bla (?:zona a traffico limitato \\( ?ztl ?\\)|ztl) (centro storico diurna|centro storico notturna|tridente ?\\( ?a1 ?\\)|tridente|" +
        "diurna trastevere|notturna trastevere|trastevere diurna|trastevere notturna|notturna san lorenzo|san lorenzo|notturna testaccio|testaccio) e (?:interdetta|chiusa|vietata)",
)
private val ORARIO = Regex("$ORA ?(?:-|alle) ?$ORA (?:da |dal |il |la |nelle notti di )?((?:$G)(?: (?:a|al|e|ed)(?: il)? (?:$G))?|tutti i giorni)(?: ?\\(([^)]*)\\))?")
private val MESI_IN_PIU = Regex("da ($M) ad? ($M) e attiva anche (?:il )?($G)(?: e (?:il )?($G))?")
private val MESE_SPENTA = Regex("nel mese di ($M) la ztl (?:notturna )?non e attiva")

private fun giorniDa(testo: String): Set<Int> {
    if (testo == "tutti i giorni") return (1..7).toSet()
    val nomi = Regex(G).findAll(testo).map { GIORNI_IT.indexOf(it.value) + 1 }.toList()
    return if (nomi.size == 2 && Regex(" al? ").containsMatchIn(testo)) (nomi[0]..nomi[1]).toSet() else nomi.toSet()
}

private fun zonaDa(nome: String): ZonaZtl = when {
    nome.startsWith("centro") -> if ("notturna" in nome) ZonaZtl.CENTRO_NOTTE else ZonaZtl.CENTRO_GIORNO
    nome.startsWith("tridente") -> ZonaZtl.TRIDENTE
    "trastevere" in nome -> if ("notturna" in nome) ZonaZtl.TRASTEVERE_NOTTE else ZonaZtl.TRASTEVERE_GIORNO
    "san lorenzo" in nome -> ZonaZtl.SAN_LORENZO
    else -> ZonaZtl.TESTACCIO
}

private fun fasceDa(testo: String): List<FasciaZtl> {
    val spenta = MESE_SPENTA.findAll(testo).map { MESI_IT.indexOf(it.groupValues[1]) + 1 }.toSet()
    val base = ORARIO.findAll(testo).mapNotNull { m ->
        val da = minuti(m.groupValues[1], m.groupValues[2])
        val a = minuti(m.groupValues[3], m.groupValues[4])
        val giorni = giorniDa(m.groupValues[5])
        if (da >= GIORNO_MIN || a > GIORNO_MIN || giorni.isEmpty()) null
        else FasciaZtl(giorni, da, if (a <= da) a + GIORNO_MIN else a, festivi = "anche" in m.groupValues[6], maiNei = spenta)
    }.toList()
    val prima = base.firstOrNull() ?: return emptyList()
    val inPiu = MESI_IN_PIU.findAll(testo).map { m ->
        val (dal, al) = MESI_IT.indexOf(m.groupValues[1]) + 1 to MESI_IT.indexOf(m.groupValues[2]) + 1
        val giorni = listOf(m.groupValues[3], m.groupValues[4]).filter { it.isNotEmpty() }.map { GIORNI_IT.indexOf(it) + 1 }.toSet()
        prima.copy(giorni = giorni, mesi = (dal..al).toSet())
    }
    return base + inPiu
}

private val STRAORDINARIO = Regex(
    "dal (\\d{1,2})(?: ($M))? al (\\d{1,2}) ($M)(?: (\\d{4}))? ?,? ?(?:le|la) ztl ([^.]{0,120}?) ?(?:sono|e|resta|restano) attiv[ae] tutti i giorni[^.]{0,80}? dalle $ORA alle $ORA",
)
private val GIORNO_SPENTE = Regex("(?:$G)? ?(\\d{1,2}) ($M)(?: (\\d{4}))? ?,? le ztl non sono attive")

/** L'anno che manca: quello che mette il giorno piu' vicino a [vicino] (la pagina e' stata cambiata in quei giorni). */
private fun giornoCirca(giorno: Int, mese: Int, anno: String, vicino: LocalDate): LocalDate? {
    val anni = anno.toIntOrNull()?.let { listOf(it) } ?: listOf(vicino.year - 1, vicino.year, vicino.year + 1)
    return anni.mapNotNull { a -> runCatching { LocalDate(a, mese, giorno) }.getOrNull() }.minByOrNull { abs(vicino.daysUntil(it)) }
}

/** La pagina di Roma Mobilita' ([html]), cambiata l'ultima volta il giorno [cambiata]. Le zone che non si capiscono restano con gli orari abituali. */
fun leggiOrariZtl(html: String, cambiata: LocalDate): OrariZtl {
    val t = piano(html)
    val inizi = SEZIONE.findAll(t).toList()
    val trovate = LinkedHashMap<ZonaZtl, List<FasciaZtl>>()
    for ((i, m) in inizi.withIndex()) {
        val fine = inizi.getOrNull(i + 1)?.range?.first ?: t.length
        val pezzo = t.substring(m.range.last + 1, fine).substringBefore("esenzioni")
        val f = fasceDa(pezzo)
        if (f.isNotEmpty()) trovate[zonaDa(m.groupValues[1])] = f
    }
    val eccezioni = STRAORDINARIO.findAll(t).mapNotNull { m ->
        val v = m.groupValues
        val al = giornoCirca(v[3].toInt(), MESI_IT.indexOf(v[4]) + 1, v[5], cambiata) ?: return@mapNotNull null
        val dal = giornoCirca(v[1].toInt(), MESI_IT.indexOf(v[2].ifEmpty { v[4] }) + 1, "", al)?.takeIf { it <= al } ?: return@mapNotNull null
        val nomi = v[6]
        val zone = buildSet {
            if ("centro" in nomi) add(ZonaZtl.CENTRO_GIORNO)
            if ("tridente" in nomi) add(ZonaZtl.TRIDENTE)
            if ("trastevere" in nomi) add(ZonaZtl.TRASTEVERE_GIORNO)
        }
        val tranne = GIORNO_SPENTE.findAll(t).mapNotNull { g -> giornoCirca(g.groupValues[1].toInt(), MESI_IT.indexOf(g.groupValues[2]) + 1, g.groupValues[3], cambiata) }.toSet()
        if (zone.isEmpty()) null else EccezioneZtl(zone, dal, al, minuti(v[7], v[8]), minuti(v[9], v[10]), tranne)
    }.toList()
    // "Orari ZTL - Natale 2026" senza che si sia capito cosa dice: meglio riportarlo che tacere
    val nonCapito = if (eccezioni.isEmpty()) Regex("orari ztl - [^.]{3,60}? dal \\d{1,2}[^.]{10,260}(?:\\.\\d{2}[^.]{0,80})?\\.").find(t)?.value else null
    val giorno = ZonaZtl.entries.filter { it != ZonaZtl.APPIA }
    return OrariZtl(ORARI_ZTL_ABITUALI.fasce + trovate, eccezioni, letti = giorno.all { it in trovate }, avviso = nonCapito?.replaceFirstChar { it.uppercase() })
}

// --- quando e' attiva

private fun istante(giorno: LocalDate, minuti: Int): Long =
    secondiARoma(giorno, minuti % GIORNO_MIN / 60, minuti % 60, minuti / GIORNO_MIN) * 1000

/** Gli intervalli (millisecondi) che cominciano il giorno [d]. */
fun OrariZtl.intervalli(zona: ZonaZtl, d: LocalDate): List<Pair<Long, Long>> {
    val straordinaria = eccezioni.firstOrNull { zona in it.zone && d >= it.dal && d <= it.al }
    if (straordinaria != null) {
        return if (d in straordinaria.tranne) emptyList() else listOf(istante(d, straordinaria.da) to istante(d, straordinaria.a))
    }
    val festivo = tipoGiorno(d) == "D" && d.dayOfWeek.isoDayNumber != 7
    val mese = d.month.number
    return fasce[zona].orEmpty().filter { f ->
        d.dayOfWeek.isoDayNumber in f.giorni && (f.festivi || !festivo) && (f.mesi.isEmpty() || mese in f.mesi) && mese !in f.maiNei
    }.map { istante(d, it.da) to istante(d, it.a) }.sortedBy { it.first }
}

/** Fino a quando e' attiva (millisecondi), o null se adesso non lo e'. */
fun OrariZtl.attivaFino(zona: ZonaZtl, ms: Long): Long? {
    val oggi = giornoARoma(ms)
    return listOf(oggi.plus(DatePeriod(days = -1)), oggi).flatMap { intervalli(zona, it) }.filter { ms >= it.first && ms < it.second }.maxOfOrNull { it.second }
}

/** Quando riparte, nei prossimi 8 giorni. */
fun OrariZtl.prossima(zona: ZonaZtl, ms: Long): Long? {
    val oggi = giornoARoma(ms)
    return (0..8).firstNotNullOfOrNull { n -> intervalli(zona, oggi.plus(DatePeriod(days = n))).firstOrNull { it.first > ms }?.first }
}

// --- dove

private val confiniLetti: Map<String, List<List<Punto>>> by lazy { CONFINI_ZTL.mapValues { (_, anelli) -> anelli.map { decodificaPolilinea(it, 5) } } }

private fun dentroAnello(lat: Double, lon: Double, anello: List<Punto>): Boolean {
    var dentro = false
    var j = anello.lastIndex
    for (i in anello.indices) {
        val a = anello[i]
        val b = anello[j]
        if ((a.lat > lat) != (b.lat > lat) && lon < (b.lon - a.lon) * (lat - a.lat) / (b.lat - a.lat) + a.lon) dentro = !dentro
        j = i
    }
    return dentro
}

private fun dentroConfine(confine: String, lat: Double, lon: Double): Boolean =
    !lat.isNaN() && !lon.isNaN() && confiniLetti[confine].orEmpty().any { dentroAnello(lat, lon, it) }

fun dentroZtl(zona: ZonaZtl, lat: Double, lon: Double): Boolean = zona.confine?.let { dentroConfine(it, lat, lon) } ?: false

fun dentroFasciaVerde(lat: Double, lon: Double): Boolean = dentroConfine("FASCIA_VERDE", lat, lon)

// --- i blocchi del traffico

/** Una giornata senza auto private nella Fascia Verde. [fasce] in minuti dalla mezzanotte. */
data class BloccoTraffico(
    val giorno: LocalDate,
    val fasce: List<Pair<Int, Int>>,
    /** Gli orari sono quelli dell'ordinanza di quel giorno; falso: quelli soliti, che possono cambiare. */
    val confermato: Boolean,
    val url: String?,
)

private val FASCE_SOLITE = listOf(450 to 750, 990 to 1230)

/** Le domeniche ecologiche decise per il 2026-27 (Giunta capitolina). */
private val DOMENICHE_DECISE = listOf(LocalDate(2027, 1, 24), LocalDate(2027, 2, 21), LocalDate(2027, 3, 21))

/** Una notizia come esce dal sito, per cercarci i blocchi. */
data class NotiziaTraffico(val titolo: String, val testo: String, val url: String, val pubblicata: Long, val aggiornata: Long)

fun leggiNotizieTraffico(json: String): List<NotiziaTraffico> = (Json.leggi(json) as? List<*>).orEmpty().mapNotNull { v ->
    val m = v.comeOggetto()
    fun istante(campo: String) = (m[campo] as? String)?.let { leggiIstante(it.removeSuffix("Z") + "Z") }
    val uscita = istante("date_gmt") ?: return@mapNotNull null
    NotiziaTraffico(
        pulisciTestoAvviso(m["title"].comeOggetto()["rendered"] as? String ?: "").replace('\n', ' '), m["content"].comeOggetto()["rendered"] as? String ?: "",
        m["link"] as? String ?: "", uscita, istante("modified_gmt") ?: uscita,
    )
}

private val ECOLOGICA = Regex("domenic\\w+ ecologic|eco-?domenic|giornat\\w+ ecologic")
private val GIORNO_MESE = Regex("\\b(\\d{1,2})(?:[ -]e[ -]\\d{1,2})?[ -]($M)\\b")
private val DUE_ORE = Regex("(?:^|[^\\d.,:])(dalle(?: ore)? )?$ORA ?(?:-|alle(?: ore)?) ?$ORA(?!\\d)")
/** La domenica salta. "Sospesa la ztl" nello stesso titolo invece parla d'altro. */
private val SALTATA = Regex("\\b(rinviat|spostat|posticipat|annullat|revocat|cancellat)|\\bsospes\\w* (la |le )?(domenic|giornat|eco)|\\b(domenic|giornat)\\w+ ecologic\\w*[^.;]{0,40}\\bsospes\\w*(?! l[ae] (ztl|zon))")

/** "Rinviata al 31 gennaio": il giorno nuovo. */
private val RINVIATA_AL = Regex("\\b(?:rinviat|spostat|posticipat)\\w* (?:al?|alla) (?:prossim\\w+ )?(?:domenica )?(\\d{1,2})[ -]($M)\\b")

/** "Spostata dal 24 al 31 gennaio": quello di prima e quello nuovo. */
private val RINVIATA_DAL_AL = Regex("\\b(?:rinviat|spostat|posticipat)\\w* (?:da|dal|dalla) (?:domenica )?(\\d{1,2})(?:[ -]($M))? (?:a|al|alla) (?:domenica )?(\\d{1,2})[ -]($M)\\b")

private fun fasceOrarie(testo: String): List<Pair<Int, Int>> {
    val trovate = ArrayList<Pair<Int, Int>>()
    for (m in DUE_ORE.findAll(testo)) {
        val v = m.groupValues
        // "9-15 novembre" non e' un orario: servono i minuti, o "dalle"
        if (v[1].isEmpty() && v[3].isEmpty() && v[5].isEmpty()) continue
        val da = minuti(v[2], v[3])
        val a = minuti(v[4], v[5])
        if (da < 300 || a > GIORNO_MIN || a - da !in 60..600) continue
        if (trovate.isEmpty() || da >= trovate.last().second) trovate += da to a
        if (trovate.size == 2) break
    }
    // "nel pomeriggio dalle 16 alle 19" da solo: la mattina e' quella di sempre
    return if (trovate.size == 1 && trovate[0].first >= 780) listOf(FASCE_SOLITE[0], trovate[0]) else trovate
}

/** I blocchi da oggi in poi: quelli decisi, corretti da quello che dicono le [notizie]. */
fun blocchiTraffico(notizie: List<NotiziaTraffico>, adessoMs: Long): List<BloccoTraffico> {
    val oggi = giornoARoma(adessoMs)
    val giorni = HashMap<LocalDate, BloccoTraffico>()
    for (d in DOMENICHE_DECISE) giorni[d] = BloccoTraffico(d, FASCE_SOLITE, false, null)
    // dalla piu' vecchia: l'ultima parola e' quella della notizia aggiornata per ultima
    for (n in notizie.sortedBy { it.aggiornata }) {
        val titolo = piano(n.titolo)
        val testo = piano(n.testo)
        if (!ECOLOGICA.containsMatchIn(titolo) && !ECOLOGICA.containsMatchIn(testo.take(400))) continue
        val uscita = giornoARoma(n.pubblicata)
        fun domeniche(t: String) = GIORNO_MESE.findAll(t).mapNotNull { m ->
            val mese = MESI_IT.indexOf(m.groupValues[2]) + 1
            listOf(uscita.year - 1, uscita.year, uscita.year + 1).mapNotNull { a -> runCatching { LocalDate(a, mese, m.groupValues[1].toInt()) }.getOrNull() }
                .firstOrNull { it.dayOfWeek.isoDayNumber == 7 && uscita.daysUntil(it) in -60..300 }
        }.toList()
        val slug = n.url.trimEnd('/').substringAfterLast('/')
        val nominate = domeniche(titolo) + domeniche(slug) + domeniche(testo)
        // la domenica di cui parla: la prima nominata, o il giorno in cui e' uscita ("nella mattinata oltre mille verifiche")
        /** Il giorno di prima (se si dice) e quello nuovo. */
        fun rinvio(t: String): Pair<LocalDate?, LocalDate>? {
            RINVIATA_DAL_AL.find(t)?.groupValues?.let { v ->
                val dopo = domeniche(v[3] + " " + v[4]).firstOrNull() ?: return@let
                return domeniche(v[1] + " " + v[2].ifEmpty { v[4] }).firstOrNull() to dopo
            }
            return RINVIATA_AL.find(t)?.let { domeniche(it.groupValues[1] + " " + it.groupValues[2]).firstOrNull() }?.let { null to it }
        }
        val delTitolo = domeniche(titolo) + domeniche(slug)
        // il testo di un'altra domenica puo' ricordare il rinvio di quella prima: conta solo se e' di questa che parla
        val spostata = rinvio(titolo) ?: rinvio(slug.replace('-', ' ')) ?: rinvio(testo)?.takeIf { delTitolo.isEmpty() || it.second in delTitolo || SALTATA.containsMatchIn(titolo) }
        if (spostata != null) {
            val (vecchia, nuova) = spostata
            // quella di prima: la nominata, o la prima decisa tra l'annuncio e il giorno nuovo
            (vecchia ?: nominate.firstOrNull { it < nuova && it >= uscita } ?: giorni.keys.filter { it >= uscita && it < nuova }.minOrNull())?.let { giorni.remove(it) }
            val fasce = fasceOrarie(testo)
            giorni[nuova] = if (fasce.isNotEmpty()) BloccoTraffico(nuova, fasce, true, n.url) else giorni[nuova] ?: BloccoTraffico(nuova, FASCE_SOLITE, false, n.url)
            continue
        }
        val sua = nominate.firstOrNull() ?: uscita.takeIf { it.dayOfWeek.isoDayNumber == 7 }
        for (d in nominate) if (d !in giorni) giorni[d] = BloccoTraffico(d, FASCE_SOLITE, false, n.url)
        if (sua != null) {
            if (SALTATA.containsMatchIn(titolo)) {
                giorni.remove(sua)
            } else {
                val fasce = fasceOrarie(testo)
                if (fasce.isNotEmpty()) giorni[sua] = BloccoTraffico(sua, fasce, true, n.url)
            }
        }
    }
    return giorni.values.filter { it.giorno >= oggi && istante(it.giorno, it.fasce.last().second) > adessoMs }.sortedBy { it.giorno }
}

private val SMOG = Regex("\\b(smog|pm10|polveri sottili|qualita dell'aria|inquinament)")
private val DIVIETO = Regex("\\b(blocco|stop|divieto|limitazioni|limiti|superati)\\b")

/** Una notizia di questi giorni su un blocco per lo smog (non le domeniche ecologiche): se ne riporta il titolo. */
fun avvisoSmog(notizie: List<NotiziaTraffico>, adessoMs: Long): NotiziaTraffico? = notizie.filter { n ->
    val t = piano(n.titolo)
    adessoMs - n.aggiornata < 3 * 24 * 3600_000L && !ECOLOGICA.containsMatchIn(t) && SMOG.containsMatchIn(t) && DIVIETO.containsMatchIn(t)
}.maxByOrNull { it.aggiornata }

// --- da leggere

/** Tutto quello che si sa adesso. */
data class SituazioneZtl(val orari: OrariZtl, val blocchi: List<BloccoTraffico>, val smog: NotiziaTraffico?)

object Ztl {
    private const val BASE = "https://romamobilita.it/wp-json/wp/v2/"
    private const val CAMPI = "&_fields=date_gmt,modified_gmt,link,title,content"
    const val PAGINA = "https://romamobilita.it/muoversi-a-roma/ztl-in-centro/"
    const val PAGINA_FASCIA_VERDE = "https://romamobilita.it/muoversi-a-roma/ztl/"
    internal const val URL_ORARI = BASE + "muoversi-a-roma/237971?_fields=modified_gmt,content"
    internal const val URL_DOMENICHE = BASE + "primo-piano?search=ecologica&per_page=8&orderby=modified" + CAMPI
    internal const val URL_DI_GIORNATA = BASE + "infomobilita?search=ecologica&per_page=4&orderby=modified" + CAMPI
    internal const val URL_SMOG = BASE + "infomobilita?search=smog&per_page=4&orderby=modified" + CAMPI

    private const val ORE_6 = 6 * 3600_000L
    private const val SETTIMANA = 7 * 24 * 3600_000L

    private fun <T : Any> memoria(url: String, leggi: (String) -> List<T>) = FeedInMemoria(
        validitaMs = ORE_6, tolleranzaMs = SETTIMANA,
        scarica = { etag, modificato -> scaricaFeed(url, etag, modificato) },
        decodifica = { leggi(it.decodeToString()) },
    )

    private val orari = memoria(URL_ORARI) { json ->
        val o = Json.leggi(json).comeOggetto()
        val cambiata = o.testo("modified_gmt")?.let { leggiIstante(it.removeSuffix("Z") + "Z") } ?: adessoMs()
        listOf(leggiOrariZtl(o.oggetto("content")?.testo("rendered").orEmpty(), giornoARoma(cambiata)))
    }
    private val domeniche = memoria(URL_DOMENICHE) { leggiNotizieTraffico(it) }
    private val diGiornata = memoria(URL_DI_GIORNATA) { leggiNotizieTraffico(it) }
    private val smog = memoria(URL_SMOG) { leggiNotizieTraffico(it) }

    private var diProva: SituazioneZtl? = null

    /** Per le prove su emulatore e simulatore: niente rete, e una domenica ecologica [tra] quanti giorni (null: di nuovo il sito). */
    fun prova(tra: Int?, adessoMs: Long) {
        diProva = tra?.let { n ->
            SituazioneZtl(ORARI_ZTL_ABITUALI.copy(letti = true), listOf(BloccoTraffico(giornoARoma(adessoMs).plus(DatePeriod(days = n)), FASCE_SOLITE, true, null)), null)
        }
    }

    private suspend fun <T : Any> leggi(url: String, da: FeedInMemoria<T>): List<T>? {
        if (!Collegamento.http.puoLeggere(url)) return null
        return try {
            withTimeoutOrNull(10_000) { da.ottieni() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    /** Non fallisce mai: senza rete valgono gli orari abituali e le domeniche gia' decise. */
    suspend fun situazione(adessoMs: Long = adessoMs()): SituazioneZtl {
        diProva?.let { return it }
        return coroutineScope {
            val o = async { leggi(URL_ORARI, orari)?.firstOrNull() }
            val d = async { leggi(URL_DOMENICHE, domeniche).orEmpty() }
            val g = async { leggi(URL_DI_GIORNATA, diGiornata).orEmpty() }
            val s = async { leggi(URL_SMOG, smog).orEmpty() }
            SituazioneZtl(o.await() ?: ORARI_ZTL_ABITUALI, blocchiTraffico(d.await() + g.await(), adessoMs), avvisoSmog(s.await(), adessoMs))
        }
    }
}

// --- cosa si vede

/** Una ZTL nella schermata. */
data class SchedaZtl(
    val codice: String,
    val nome: String,
    val attiva: Boolean,
    /** "Attiva fino alle 18:00", "Non attiva · domani dalle 06:30". */
    val stato: String,
    /** "Lun-ven 06:30-18:00". */
    val orari: List<String>,
    /** Per chi vale: "Auto", "Auto, moto e motorini". */
    val chi: String,
    /** Sei (o arrivi) qui dentro. */
    val dentro: Boolean,
    val perVoce: String,
)

/** Il contorno di una ZTL sulla mappa. */
data class ContornoZtl(val codice: String, val attiva: Boolean, val punti: List<Punto>)

data class SchermataZtl(
    /** "Domani domenica ecologica" ... o null. */
    val bloccoTitolo: String?,
    val bloccoTesto: String?,
    val bloccoUrl: String?,
    /** Oggi o domani: in evidenza. */
    val bloccoVicino: Boolean,
    val smog: String?,
    val smogUrl: String?,
    // non "zone": in Swift ogni oggetto ha gia' una proprieta' con quel nome
    val schede: List<SchedaZtl>,
    /** "Sei nella ZTL Centro Storico, attiva fino alle 18:00.", o null. */
    val qui: String?,
    val fasciaVerde: String,
    /** L'orario straordinario in corso ("Fino al 26 dicembre..."), o quello che non si e' capito. */
    val straordinario: String?,
    val fonte: String,
    val contorni: List<ContornoZtl>,
)

object TestiZtl {
    val TITOLO: String get() = tx("ZTL e blocchi del traffico")
    val NOTA: String get() = tx("Fa fede il pannello luminoso al varco: «varco attivo» vuol dire che non puoi entrare senza permesso.")
    val SERA_PRIMA: String get() = tx("Avvisami il giorno prima di un blocco")
    val SERA_PRIMA_NOTA: String get() = tx("Prima di una domenica ecologica, all'ora che scegli.")
    val PAGINA: String get() = tx("Regole e permessi su Roma Mobilità")
    val DETTAGLI: String get() = tx("Chi può circolare lo stesso")
}

private val ORDINE = listOf("centro", "tridente", "trastevere", "sanlorenzo", "testaccio", "appia")

fun nomeZtl(codice: String): String = when (codice) {
    "centro" -> "Centro Storico"
    "tridente" -> "Tridente"
    "trastevere" -> "Trastevere"
    "sanlorenzo" -> "San Lorenzo"
    "testaccio" -> "Testaccio"
    else -> "Appia Antica"
}

private fun ora(ms: Long): String = oraARoma(ms)

/** "alle 18:00", o "alle 03:00 di domani". */
private fun quandoRiparte(ms: Long, adessoMs: Long): String {
    return when (giornoARoma(adessoMs).daysUntil(giornoARoma(ms))) {
        0 -> tx("dalle {0}", ora(ms))
        1 -> tx("domani dalle {0}", ora(ms))
        else -> tx("{0} dalle {1}", nomeGiornoSettimana(giornoARoma(ms).dayOfWeek.isoDayNumber), ora(ms))
    }
}

private fun fasciaScritta(f: FasciaZtl): String {
    val ore = testoMinutiDelGiorno(f.da) + "-" + testoMinutiDelGiorno(f.a % GIORNO_MIN)
    val quando = testoGiorni(f.giorni).replaceFirstChar { it.uppercase() } + " " + ore
    return if (f.mesi.isEmpty()) quando else tx("{0}, da maggio a ottobre", quando)
}

private fun scheda(codice: String, o: OrariZtl, dove: Punto?, adessoMs: Long): SchedaZtl {
    val zone = ZonaZtl.entries.filter { it.codice == codice }
    val fino = zone.mapNotNull { o.attivaFino(it, adessoMs) }.maxOrNull()
    val dopo = zone.mapNotNull { o.prossima(it, adessoMs) }.minOrNull()
    val stato = when {
        fino != null -> tx("Attiva fino alle {0}", ora(fino))
        dopo != null -> tx("Non attiva") + " · " + quandoRiparte(dopo, adessoMs)
        else -> tx("Non attiva")
    }
    val dentro = dove != null && zone.any { dentroZtl(it, dove.lat, dove.lon) }
    val oggi = giornoARoma(adessoMs)
    val orari = zone.flatMap { z ->
        val e = o.eccezioni.firstOrNull { z in it.zone && oggi >= it.dal && oggi <= it.al }
        if (e != null) listOf(tx("Fino al {0} tutti i giorni {1}", giornoEMese(e.al), testoMinutiDelGiorno(e.da) + "-" + testoMinutiDelGiorno(e.a))) else o.fasce[z].orEmpty().map { fasciaScritta(it) }
    }
    val chi = when (codice) {
        "tridente" -> tx("Auto, moto e motorini")
        "appia" -> tx("Vietato solo attraversarla: si entra e si esce dallo stesso varco")
        else -> tx("Auto")
    }
    val nome = nomeZtl(codice)
    return SchedaZtl(codice, nome, fino != null, stato, orari, chi, dentro, "ZTL $nome. $stato. " + orari.joinToString(". "))
}

/** "24 gennaio", nella lingua dell'app. */
internal fun giornoEMese(d: LocalDate): String = tx("{0} {1}§giorno mese", d.day, nomeMese(d.month.number))

internal fun orarioBlocco(b: BloccoTraffico): String =
    b.fasce.joinToString(" " + tx("e") + " ") { tx("dalle {0} alle {1}", testoMinutiDelGiorno(it.first), testoMinutiDelGiorno(it.second)) }

/** "Oggi domenica ecologica", "Domani domenica ecologica", "Domenica ecologica il 24 gennaio". */
fun titoloBlocco(b: BloccoTraffico, adessoMs: Long): String = when (giornoARoma(adessoMs).daysUntil(b.giorno)) {
    0 -> tx("Oggi domenica ecologica")
    1 -> tx("Domani domenica ecologica")
    else -> tx("Domenica ecologica il {0}", giornoEMese(b.giorno))
}

fun testoBlocco(b: BloccoTraffico): String =
    tx("Le auto private non possono circolare nella Fascia Verde {0}.", orarioBlocco(b)) + if (b.confermato) "" else " " + tx("Gli orari possono cambiare: li conferma l'ordinanza.")

/** La schermata; [dove]: la tua posizione (o quella dell'arrivo), per dire se sei dentro. */
fun schermataZtl(s: SituazioneZtl, dove: Punto?, adessoMs: Long): SchermataZtl {
    val o = s.orari
    val zone = ORDINE.map { scheda(it, o, dove, adessoMs) }
    val b = s.blocchi.firstOrNull()
    val giorni = b?.let { giornoARoma(adessoMs).daysUntil(it.giorno) } ?: 99
    val dentro = zone.filter { it.dentro }
    val oggi = giornoARoma(adessoMs)
    return SchermataZtl(
        bloccoTitolo = b?.let { titoloBlocco(it, adessoMs) },
        bloccoTesto = b?.let { testoBlocco(it) },
        bloccoUrl = b?.url,
        bloccoVicino = giorni <= 1,
        smog = s.smog?.titolo,
        smogUrl = s.smog?.url,
        schede = zone,
        qui = when {
            dove == null -> null
            dentro.isNotEmpty() -> dentro.sortedByDescending { it.attiva }.first().let { tx("Qui sei nella ZTL {0}: {1}.", it.nome, it.stato.replaceFirstChar { c -> c.lowercase() }) }
            dentroFasciaVerde(dove.lat, dove.lon) -> tx("Qui non sei in una ZTL del centro, ma sei nella Fascia Verde.")
            else -> tx("Qui non sei in una ZTL.")
        },
        fasciaVerde = if (oggi <= LocalDate(2027, 10, 31)) {
            tx("Nella Fascia Verde, dal lunedì al sabato e a tutte le ore, non possono circolare le auto a benzina fino a Euro 2, quelle diesel fino a Euro 3, le moto e i motorini fino a Euro 1. Nei giorni festivi sì.")
        } else {
            tx("Nella Fascia Verde i veicoli più vecchi non possono circolare: le regole sono su Roma Mobilità.")
        },
        straordinario = o.avviso,
        fonte = if (o.letti) tx("Orari letti adesso da Roma Mobilità.") else tx("Orari abituali: adesso non riesco a leggere quelli di Roma Mobilità, controlla prima di partire."),
        contorni = ZonaZtl.entries.filter { it.confine != null }.flatMap { z ->
            val attiva = o.attivaFino(z, adessoMs) != null
            confiniLetti[z.confine].orEmpty().map { ContornoZtl(z.codice, attiva, it) }
        }.sortedBy { it.attiva },
    )
}


/**
 * Per chi arriva in auto a [lat], [lon] alle [ms]: "Arrivi nella ZTL Centro Storico, attiva fino
 * alle 18:00." Null se il posto non e' in una ZTL, o se per tre ore resta libera.
 */
fun ztlAllArrivo(o: OrariZtl, lat: Double, lon: Double, ms: Long): String? {
    val zone = ZonaZtl.entries.filter { dentroZtl(it, lat, lon) }
    val attiva = zone.mapNotNull { z -> o.attivaFino(z, ms)?.let { z to it } }.maxByOrNull { it.second }
    if (attiva != null) return tx("L'arrivo è nella ZTL {0}, attiva fino alle {1}: in auto non ci puoi entrare senza permesso.", nomeZtl(attiva.first.codice), ora(attiva.second))
    val dopo = zone.mapNotNull { z -> o.prossima(z, ms)?.let { z to it } }.minByOrNull { it.second } ?: return null
    return if (dopo.second - ms < 3 * 3600_000L) tx("L'arrivo è nella ZTL {0}, che si attiva alle {1}.", nomeZtl(dopo.first.codice), ora(dopo.second)) else null
}

/** Il blocco del giorno in cui si viaggia: "Domenica ecologica: ...". Null se quel giorno non c'e', o a quell'ora e' finito. */
fun bloccoPerIlViaggio(blocchi: List<BloccoTraffico>, ms: Long): String? {
    val b = blocchi.firstOrNull { it.giorno == giornoARoma(ms) } ?: return null
    if (istante(b.giorno, b.fasce.last().second) <= ms) return null
    return tx("Domenica ecologica.") + " " + testoBlocco(b)
}

/** L'avviso del giorno prima, da programmare: quando (millisecondi), titolo e testo; [fino]: la mezzanotte, poi non e' piu' "domani". */
data class AvvisoBlocco(val alleMs: Long, val titolo: String, val testo: String, val giorno: String, val fino: Long)

/** Quelli ancora da dare, all'ora scelta ([minuti] dalla mezzanotte); il primo puo' essere di oggi, a un'ora gia' passata. */
fun avvisiBlocco(blocchi: List<BloccoTraffico>, adessoMs: Long, minuti: Int = OrariNotifiche().blocco): List<AvvisoBlocco> = blocchi.map { b ->
    val prima = b.giorno.plus(DatePeriod(days = -1))
    AvvisoBlocco(istante(prima, minuti), tx("Domani domenica ecologica"), testoBlocco(b), b.giorno.toString(), istante(b.giorno, 0))
}.filter { it.fino > adessoMs }

/** Per le app: tutto insieme, senza eccezioni. */
class MotoreZtl {
    suspend fun schermata(lat: Double, lon: Double, adessoMs: Long): SchermataZtl =
        schermataZtl(Ztl.situazione(adessoMs), if (lat.isNaN() || lon.isNaN()) null else Punto(lat, lon), adessoMs)

    suspend fun avvisi(adessoMs: Long, minuti: Int): List<AvvisoBlocco> = avvisiBlocco(Ztl.situazione(adessoMs).blocchi, adessoMs, minuti)
}
