package it.palinaroma.dati

import kotlinx.coroutines.CancellationException
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.number

/*
 * Gli avvisi di Roma Mobilita' che ti riguardano, anche ad app chiusa: le
 * linee fissate, quelle dei tragitti salvati e dei promemoria, quelle usate
 * spesso, le fermate preferite, la metro (vedi SceltaAvvisi.kt). E gli
 * scioperi, con le fasce garantite: in Home e con un avviso il giorno prima. Le
 * app controllano ogni tanto in sottofondo; qui le regole.
 */

/** Le linee e le fermate (dell'app) che ti interessano. */
data class LeTueLinee(val linee: Set<String>, val fermate: Set<String>) {
    val vuote: Boolean get() = linee.isEmpty() && fermate.isEmpty()
}

/** L'id di una linea dal nome che ha nei tragitti ("Metro A" -> "MEA", "Metromare", "64"). */
private fun lineeDalNome(orario: Orario, nome: String): List<String> {
    Regex("^Metro ([A-C]1?)$").find(nome)?.let { return listOf("ME" + it.groupValues[1]) }
    if (nome in LineeFerro.REGIONALI) return listOf(nome)
    return orario.cercaLinee(nome).filter { it.nome.equals(nome, ignoreCase = true) && conAvvisi(it.id) }.map { it.id }
}

/**
 * Le linee fissate, quelle dei promemoria e dei tragitti salvati (dalle ultime
 * partenze calcolate, per nome) e la metro e i treni delle stazioni preferite;
 * le fermate preferite e dei promemoria.
 */
fun leTueLinee(
    orario: Orario?,
    preferiti: Set<String>,
    fissate: Set<String>,
    partenze: List<PartenzeTragitto>,
    promemoria: List<Promemoria>,
): LeTueLinee {
    val linee = HashSet<String>()
    fissate.forEach { chiave -> chiave.substringAfter('|', "").takeIf { it.isNotEmpty() }?.let { linee += it } }
    promemoria.filter { it.attivo && it.perLinea }.forEach { linee += it.lineaId }
    val nomi = partenze.flatMap { p -> p.partenze.take(2).flatMap { it.linee } }.filter { it.isNotBlank() }.toSet()
    if (orario != null) {
        nomi.forEach { linee += lineeDalNome(orario, it) }
        // una stazione tra le preferite: la sua metro e' tua. Alle fermate dei bus no: ne passano dieci
        preferiti.filter { conAvvisi(it) }.flatMap { orario.lineeAllaFermata(it) }.map { it.linea.id }.filter { it in LineeFerro.TUTTE }.forEach { linee += it }
    }
    val fermate = preferiti + promemoria.filter { it.attivo && it.perLinea }.map { it.fermataId }
    return LeTueLinee(linee.filter { conAvvisi(it) }.toSet(), fermate.filter { conAvvisi(it) }.toSet())
}

/** Una notifica di un avviso: cosa dire e cosa aprire ("linea:<id>", "fermata:<id>", "home"). */
data class NotificaAvviso(
    val id: String,
    val titolo: String,
    val testo: String,
    val apri: String,
    /** Le linee ferme o con una stazione chiusa di cui parla (per cercare il piano B), vuoto per le altre notifiche. */
    val chiuse: List<String> = emptyList(),
)

/**
 * Le notifiche da mostrare e gli avvisi ormai visti (da ricordare fino al
 * prossimo controllo). [completo]: si e' letto anche il feed dei bus, che si
 * guarda piu' di rado (vedi [controllaAvvisi]).
 */
data class EsitoAvvisi(val notifiche: List<NotificaAvviso>, val visti: Set<String>, val completo: Boolean = true)

object CodificaVisti {
    fun scrivi(visti: Set<String>): String = ScriviJson.testo(visti.sorted())

    /** Null se non si e' mai controllato (la prima volta non si avvisa di tutto quello che c'e' gia'). */
    fun leggi(json: String?): Set<String>? =
        if (json.isNullOrBlank()) null else (runCatching { Json.leggi(json) as? List<*> }.getOrNull())?.mapNotNull { it as? String }?.toSet()
}

/** Un avviso va detto se vale adesso o entro due giorni; se c'e' l'avviso per domani, quelli futuri li dice lui il giorno prima. */
private fun daDire(a: AvvisoServizio, adesso: Long, conDomani: Boolean): Boolean =
    a.attivo(adesso) || (!conDomani && a.periodi.any { it.first in (adesso + 1)..(adesso + 48 * 3600) })

/** Lo stesso avviso ripubblicato con un altro codice: si riconosce dal testo. */
private fun impronta(a: AvvisoServizio): String =
    "#" + (a.linee.sorted().joinToString(",") + "|" + testoInLingua(a.titolo, "it") + "|" + testoInLingua(a.testo, "it")).hashCode().toString(36)

/** Quello che si ricorda anche se non e' nel feed: gli scioperi e le notizie della metro gia' dette. */
private fun nonDelFeed(visto: String): Boolean = visto.startsWith("sciopero:") || visto.startsWith(METRO) || visto.startsWith(DOMANI)

/**
 * Gli avvisi nuovi sulle tue linee e fermate: uno per notifica (al massimo 3,
 * poi uno che li riassume), prima le linee ferme e le tue fermate saltate.
 * [visti] null: prima volta, si ricordano tutti senza avvisare; anche dopo si
 * ricordano pure quelli delle altre linee, cosi' una linea aggiunta oggi non fa
 * arrivare le deviazioni di mesi fa. [adesso] in secondi.
 */
fun nuoviAvvisiPerTe(
    avvisi: List<AvvisoServizio>,
    tue: LeTueLinee,
    nomiLinee: Map<String, String>,
    visti: Set<String>?,
    adesso: Long,
    nomiFermate: Map<String, String> = emptyMap(),
    conDomani: Boolean = false,
): EsitoAvvisi {
    val presenti = avvisi.flatMap { listOf(it.id, impronta(it)) }.toSet()
    // si ricordano solo gli avvisi ancora nel feed, cosi' l'elenco non cresce
    val ricordati = visti.orEmpty().filter { it in presenti || nonDelFeed(it) }.toSet()
    val daDireAdesso = avvisi.filter { daDire(it, adesso, conDomani) }
    val poi = ricordati + daDireAdesso.flatMap { listOf(it.id, impronta(it)) }
    if (visti == null) return EsitoAvvisi(emptyList(), poi)

    class Nuovo(val a: AvvisoServizio, val linee: List<String>, val ferma: Boolean, val fermata: String?)
    val nuovi = daDireAdesso.filter { it.id !in ricordati && impronta(it) !in ricordati }.mapNotNull { a ->
        val linee = a.linee.filter { it in tue.linee }
        val fermata = a.fermate.firstOrNull { it in tue.fermate } ?: fermateSaltate(a).firstOrNull { it in tue.fermate }
        if (linee.isEmpty() && fermata == null) null else Nuovo(a, linee, linee.isNotEmpty() && fermaLaLinea(a), fermata)
    }.sortedBy { if (it.ferma) 0 else if (it.fermata != null) 1 else 2 }
    val notifiche = nuovi.take(3).map { n ->
        val nomi = (n.linee.ifEmpty { n.a.linee.toList() }).map { nomiLinee[it] ?: it }.distinct().sorted()
        val scheda = schedaAvviso(n.a, adesso, nomi)
        val nomeFermata = n.fermata?.let { nomiFermate[it] }
        val titolo = when {
            n.ferma -> TestiInterruzioni.sospesa(nomi.joinToString(", "))
            nomeFermata != null -> tx("{0}: fermata saltata o spostata", nomeFermata)
            else -> listOfNotNull(nomi.takeIf { it.isNotEmpty() }?.joinToString(", "), scheda.tipo).joinToString(" · ").ifEmpty { tx("Avviso di Roma Mobilità") }
        }
        NotificaAvviso(
            id = "avviso:" + n.a.id,
            titolo = titolo,
            testo = listOfNotNull(nomi.takeIf { nomeFermata != null && !n.ferma && it.isNotEmpty() }?.joinToString(", "), scheda.titolo, scheda.periodo).joinToString(" · "),
            apri = n.linee.firstOrNull()?.let { "linea:$it" } ?: n.fermata?.let { "fermata:$it" } ?: "home",
        )
    }.toMutableList()
    if (nuovi.size > 3) {
        notifiche += NotificaAvviso(
            "avvisi:altri", tx("Avvisi di Roma Mobilità"),
            txn("Ancora {0} avviso sulle tue linee: aprili da Palina.", "Ancora {0} avvisi sulle tue linee: aprili da Palina.", nuovi.size - 3),
            "home",
        )
    }
    return EsitoAvvisi(notifiche, poi)
}

// --- la metro, le ferrovie e i tram: chiuse, e quando riprendono

/**
 * Cosa si e' detto di una notizia: "metro:<notizia>:<linea>:f" (linea ferma),
 * ":s" (stazione chiusa), ":x" (finita: lo dice un'altra notizia); "metro:<notizia>:m" (lavori).
 */
private const val METRO = "metro:"

/** Quante cose dette si ricordano (le notizie hanno numeri crescenti: si tengono le ultime). */
private const val DETTE_RICORDATE = 80

private val DI_UNA_STAZIONE = Regex("\\b(stazion[ei]|fermat[ae])\\b", RegexOption.IGNORE_CASE)
private val FINE_DEL_NOME = Regex("[.,:;(]|\\b(per|dopo|al|attiva|chiusa|chiuse|riaperta|riaperte|direzione|solo)\\b")
private val NOME_PROPRIO = Regex("[A-Z][A-Za-zÀ-ÿ']{2,}")

/** Le stazioni di un titolo: i nomi dopo "stazione" o "fermata" ("Metro A, chiusa stazione Re di Roma per ..." -> "roma"). */
private fun stazioniNominate(titolo: String): Set<String> = DI_UNA_STAZIONE.findAll(titolo).flatMap { m ->
    val dopo = titolo.substring(m.range.last + 1).trimStart()
    NOME_PROPRIO.findAll(dopo.substring(0, FINE_DEL_NOME.find(dopo)?.range?.first ?: dopo.length)).map { normalizza(it.value) }
}.filter { it != "metro" }.toSet()

/** Una notizia uscita dopo dice che quello che c'era sulla [linea] e' finito ("Metro A: servizio ripristinato su intera tratta"). */
private fun finitaPer(n: NotiziaMobilita, linea: String, notizie: List<NotiziaMobilita>): NotiziaMobilita? = notizie.firstOrNull { m ->
    m.id != n.id && m.aggiornata > n.aggiornata && m.stati[linea] == StatoServizio.REGOLARE &&
        // di una stazione deve parlare della stessa; una riaperta non dice niente di una linea ferma
        if (n.stati[linea] == StatoServizio.STAZIONE_CHIUSA) stazioniNominate(m.titolo).any { it in stazioniNominate(n.titolo) } else !DI_UNA_STAZIONE.containsMatchIn(m.titolo)
}

/** Le notizie che valgono adesso, senza le linee per cui sono gia' finite. */
internal fun ancoraValide(notizie: List<NotiziaMobilita>): List<NotiziaMobilita> = notizie.filter { !it.archiviata }.mapNotNull { n ->
    // quelle annunciate per i prossimi giorni restano: non le finisce una notizia di oggi
    val stati = n.stati.filterKeys { !n.chiude(it) || n.inizio != null || finitaPer(n, it, notizie) == null }
    if (stati.isEmpty() && n.sciopero == null) null else n.copy(stati = stati)
}

/** "Metro A, Metro C", "Tram 3, 8". Una notizia sulla "Metro B" vale anche per la B1, ma si chiama Metro B. */
private fun nomiPerNotizia(linee: Collection<String>, orario: Orario?): String {
    val (tram, altre) = linee.map { if (it == "MEB1" && "MEB" in linee) "MEB" else it }.distinct().partition { it.first().isDigit() }
    val nomi = altre.map { nomeLineaPerTe(it, orario) } + if (tram.isEmpty()) emptyList() else listOf(tx("Tram") + " " + tram.joinToString(", "))
    return nomi.joinToString(", ")
}

internal fun apriLineaONiente(linea: String): String = if (linea in LineeFerro.REGIONALI) "home" else "linea:$linea"

/** Il titolo della notizia e la prima frase del testo, se aggiunge qualcosa. */
private fun testoNotizia(n: NotiziaMobilita): String {
    val prima = n.testo.split(Regex("\\.\\s+|\\n")).firstOrNull { it.trim().length > 12 }?.trim()?.trimEnd('.').orEmpty()
    val titolo = normalizza(n.titolo).split(' ').toSet()
    val nuove = normalizza(prima).split(' ').filter { it.length > 3 && it !in titolo }
    return if (prima.length > 220 || nuove.size < 3) n.titolo else n.titolo + "\n" + prima + "."
}

/**
 * Cosa dire delle [notizie] (le ultime uscite o cambiate) sulle [linee]: una
 * linea che si ferma o una stazione che chiude, una volta sola; poi quando
 * riprende, se lo si era detto (la notifica prende il posto di quella di
 * prima). I lavori si dicono solo se la notizia e' nuova, e quello che comincia
 * nei prossimi giorni quando comincia. Fuori orario ([inOrario] falso) si dice
 * solo che e' ripreso quello che si era gia' detto. [visti]: vedi [METRO].
 */
fun notizieDaDire(
    notizie: List<NotiziaMobilita>,
    linee: Set<String>,
    visti: Set<String>,
    orario: Orario?,
    adessoMs: Long = adessoMs(),
    inOrario: Boolean = true,
): EsitoAvvisi {
    val oggi = giornoARoma(adessoMs).toString()
    // dopo mezzanotte la metro e' ancora quella di ieri: la chiusura di sabato vale fino all'ultima corsa
    val servizio = giornoDiServizio(adessoMs).toString()
    val primaVolta = visti.none { it.startsWith(METRO) }
    // (notizia, linea) -> f, s, x
    val dette = LinkedHashMap<Pair<Long, String>, String>()
    val lavoriDetti = LinkedHashSet<Long>()
    for (v in visti) {
        if (!v.startsWith(METRO)) continue
        val resto = v.removePrefix(METRO)
        val id = resto.substringBefore(':').toLongOrNull() ?: continue
        val linea = resto.substringAfter(':').substringBeforeLast(':', "")
        val tipo = resto.substringAfterLast(':')
        if (tipo == "m") lavoriDetti += id else if (linea.isNotEmpty()) dette[id to linea] = tipo
    }
    val notifiche = ArrayList<NotificaAvviso>()
    for (n in notizie.sortedBy { it.aggiornata }) {
        if (n.annunciata(oggi) || n.finita(servizio)) continue
        // comincia oggi, e la sera prima lo si e' gia' detto: a mezzanotte e un minuto non si sveglia nessuno
        if (n.inizio == oggi && minutiDelGiornoARoma(adessoMs) < 6 * 60) continue
        val chiuse = ArrayList<String>()
        val riprese = ArrayList<Pair<String, String>>()
        var ultima: NotiziaMobilita = n
        for ((linea, stato) in n.stati) {
            val detto = dette[n.id to linea]
            val finita = if (n.chiude(linea)) finitaPer(n, linea, notizie) else null
            if (n.chiude(linea) && !n.archiviata && finita == null) {
                val tipo = if (stato == StatoServizio.INTERROTTA) "f" else "s"
                if (inOrario && linea in linee && detto != tipo && detto != "x") {
                    chiuse += linea
                    dette[n.id to linea] = tipo
                }
            } else if (detto == "f" || detto == "s") {
                // finita: lo dice questa notizia, o un'altra. In archivio senza dirlo: si smette e basta
                if ((stato == StatoServizio.REGOLARE || finita != null) && linea in linee) riprese += linea to detto
                if (finita != null) {
                    ultima = finita
                    dette[n.id to linea] = "x"
                } else {
                    dette.remove(n.id to linea)
                }
            } else if (finita != null) {
                dette[n.id to linea] = "x"
            }
        }
        if (chiuse.isNotEmpty()) {
            val nomi = nomiPerNotizia(if ("MEB1" in chiuse && "MEB" in n.stati) chiuse - "MEB1" + "MEB" else chiuse, orario)
            val ferma = chiuse.any { n.stati[it] == StatoServizio.INTERROTTA }
            notifiche += NotificaAvviso(METRO + n.id, if (ferma) tx("{0}: servizio interrotto", nomi) else tx("{0}: stazione chiusa", nomi), testoNotizia(n), apriLineaONiente(chiuse.first()), chiuse)
        }
        if (riprese.isNotEmpty()) {
            val sue = riprese.map { it.first }
            val nomi = nomiPerNotizia(if ("MEB1" in sue && "MEB" in n.stati) sue - "MEB1" + "MEB" else sue, orario)
            val ferma = riprese.any { it.second == "f" }
            notifiche += NotificaAvviso(METRO + n.id, if (ferma) tx("{0}: servizio ripreso", nomi) else tx("{0}: stazione riaperta", nomi), ultima.titolo, apriLineaONiente(sue.first()))
        }
        val lavori = n.stati.filterValues { it == StatoServizio.MODIFICATA }.keys
        if (inOrario && lavori.isNotEmpty() && !n.archiviata && lavoriDetti.add(n.id)) {
            val miei = lavori.filter { it in linee }
            if (!primaVolta && miei.isNotEmpty() && chiuse.isEmpty()) {
                notifiche += NotificaAvviso(METRO + n.id, tx("{0}: modifiche al servizio", nomiPerNotizia(miei, orario)), testoNotizia(n), apriLineaONiente(miei.first()))
            }
        }
    }
    val memoria = (dette.map { (chi, tipo) -> chi.first to "$METRO${chi.first}:${chi.second}:$tipo" } + lavoriDetti.map { it to "$METRO$it:m" })
        .sortedByDescending { it.first }.take(DETTE_RICORDATE).map { it.second }
    // "metro:0:m": si e' gia' guardato, anche se non c'era niente da ricordare
    return EsitoAvvisi(notifiche.takeLast(4), visti.filter { !it.startsWith(METRO) }.toSet() + memoria + (METRO + "0:m"))
}

// --- gli scioperi

/** Uno sciopero: il giorno, cosa dice l'avviso e le fasce garantite (se l'avviso le dice). */
data class Sciopero(
    val id: String,
    /** "venerdì 28 novembre". */
    val giorno: String,
    /** "Sciopero di 24 ore", il titolo dell'avviso. */
    val titolo: String,
    /** "Servizio garantito dall'inizio alle 8:30 e dalle 17 alle 20", o null. */
    val fasce: String?,
    val testo: String,
    val url: String?,
    val oggi: Boolean,
    val domani: Boolean,
    /** Secondi: quando comincia. */
    val inizio: Long,
    val perVoce: String,
)

internal val PAROLA_SCIOPERO = Regex("sciopero|scioperi|strike", RegexOption.IGNORE_CASE)
private val PAROLA_GARANZIA = Regex("garantit|fasce|fascia", RegexOption.IGNORE_CASE)

/** Le frasi dell'avviso che dicono le fasce garantite (le frasi finiscono con ". " o a capo: "8.30" resta intero). */
fun fasceGarantite(testo: String): String? =
    testo.split(Regex("\\.\\s+|\\n")).map { it.trim().trimEnd('.') }
        .filter { PAROLA_GARANZIA.containsMatchIn(it) && it.length in 8..220 }
        .distinct().take(2).joinToString(". ").ifEmpty { null }

private const val TOLTO = "(revocato|rinviato|differito|annullato|posticipato)"

/**
 * Lo sciopero non c'e' piu' (o non in quel giorno). Conta solo se si parla dello sciopero:
 * "servizio sospeso", "alcune corse annullate" sono quello che lo sciopero fa.
 */
private val SCIOPERO_TOLTO = listOf(
    // "Revocato lo sciopero", "REVOCATO - Sciopero del 9 gennaio", "sospeso lo sciopero"
    Regex("\\b(revocato|rinviato|differito|annullato|posticipato|sospeso)\\W+((lo|uno)\\s+)?sciopero\\b", RegexOption.IGNORE_CASE),
    // "Rinviato al 20 gennaio lo sciopero del 9 gennaio"
    Regex("\\b(rinviato|spostato|differito|posticipato)\\s+(al|a)\\s[^.;\\n]{0,30}\\bsciopero\\b", RegexOption.IGNORE_CASE),
    // "revoca dello sciopero", "rinvio sciopero"
    Regex("\\b(revoca|rinvio|differimento|annullamento)\\b[^.\\n]{0,30}\\bsciopero\\b", RegexOption.IGNORE_CASE),
    // "sciopero revocato", "lo sciopero del 9 gennaio e' stato rinviato"
    Regex("\\bsciopero\\b[^.,;:\\n]{0,60}\\b$TOLTO\\b", RegexOption.IGNORE_CASE),
    Regex("\\bsciopero\\s+((è|e'|e’)\\s+)?(stato\\s+)?sospeso\\b", RegexOption.IGNORE_CASE),
    Regex("\\bstrike\\b[^.,;:\\n]{0,30}\\b(called off|cancell?ed|postponed)\\b|\\b(called off|cancell?ed|postponed)\\W+(the )?strike\\b", RegexOption.IGNORE_CASE),
)

/** "Revocato da Cisl e Uil, confermato da Usb": lo sciopero resta. */
private val SCIOPERO_CONFERMATO = Regex("\\bconferma(to|no|ta)?\\b[^.;\\n]{0,20}\\b(da|dall\\w*|lo sciopero|usb|cobas|orsa|faisa|cub|sgb)\\b", RegexOption.IGNORE_CASE)

internal fun scioperoTolto(t: String): Boolean = SCIOPERO_TOLTO.any { it.containsMatchIn(t) } && !SCIOPERO_CONFERMATO.containsMatchIn(t)

fun scioperoRevocato(a: AvvisoServizio): Boolean =
    listOf(testoInLingua(a.titolo, "it"), testoInLingua(a.testo, "it")).any { scioperoTolto(it) }

fun eUnoSciopero(a: AvvisoServizio): Boolean =
    a.causa == 4 || PAROLA_SCIOPERO.containsMatchIn(testoInLingua(a.titolo, "it")) || PAROLA_SCIOPERO.containsMatchIn(testoInLingua(a.titolo))

/** "lunedì" (1) ... "domenica" (7), per intero: anche per chi ascolta lo schermo. */
fun nomeGiornoSettimana(n: Int): String = when (n) {
    1 -> tx("lunedì")
    2 -> tx("martedì")
    3 -> tx("mercoledì")
    4 -> tx("giovedì")
    5 -> tx("venerdì")
    6 -> tx("sabato")
    else -> tx("domenica")
}

/** "venerdì 28 novembre". */
fun giornoDellaSettimana(secondi: Long): String {
    val g = giornoARoma(secondi * 1000)
    return tx("{0} {1} {2}§giorno", nomeGiornoSettimana(g.dayOfWeek.isoDayNumber), g.day, nomeMese(g.month.number))
}

/**
 * Gli scioperi nei prossimi [giorni] giorni (anche quello in corso), dal piu'
 * vicino. Le fasce garantite si cercano nel testo dell'avviso.
 */
fun scioperi(avvisi: List<AvvisoServizio>, adesso: Long, giorni: Int = 3): List<Sciopero> {
    val oggi = giornoARoma(adesso * 1000)
    val domani = domaniARoma(adesso * 1000)
    return avvisi.filter { eUnoSciopero(it) && !scioperoRevocato(it) }.mapNotNull { a ->
        val inizio = when {
            a.attivo(adesso) -> a.periodi.filter { (i, f) -> (i == 0L || i <= adesso) && (f == 0L || adesso <= f) }.minOfOrNull { it.first }?.takeIf { it > 0 } ?: adesso
            else -> a.periodi.map { it.first }.filter { it > adesso }.minOrNull() ?: return@mapNotNull null
        }
        if (inizio - adesso > giorni * 24 * 3600L) return@mapNotNull null
        val scheda = schedaAvviso(a, adesso)
        val tutto = pulisciTestoAvviso(testoInLingua(a.testo))
        val fasce = fasceGarantite(tutto)
        val giorno = giornoARoma(maxOf(inizio, adesso) * 1000)
        val nomeGiorno = giornoDellaSettimana(maxOf(inizio, adesso))
        Sciopero(
            id = a.id,
            giorno = nomeGiorno,
            titolo = scheda.titolo,
            fasce = fasce,
            testo = scheda.testo,
            url = a.url,
            oggi = giorno == oggi,
            domani = giorno == domani,
            inizio = inizio,
            perVoce = listOfNotNull(tx("Sciopero {0}", nomeGiorno), scheda.titolo, fasce).joinToString(". ") + ".",
        )
    }.distinctBy { it.giorno + it.titolo }.sortedBy { it.inizio }
}

/** Il titolo del riquadro in Home: "Sciopero oggi", "Sciopero domani", "Sciopero venerdì 28 novembre". */
fun titoloSciopero(s: Sciopero): String = when {
    s.oggi -> tx("Sciopero oggi")
    s.domani -> tx("Sciopero domani")
    else -> tx("Sciopero {0}", s.giorno)
}

/**
 * La notifica dello sciopero: il giorno prima (dall'ora scelta, [dalle] minuti dalla mezzanotte)
 * o la mattina stessa, una volta sola. Null se non e' il momento o e' gia' stata data.
 */
fun notificaSciopero(elenco: List<Sciopero>, visti: Set<String>, adesso: Long, dalle: Int = SceltaAvvisi().oraScioperi): NotificaAvviso? {
    val minuti = minutiDelGiornoARoma(adesso * 1000)
    // il primo non ancora notificato (due scioperi la stessa sera: arrivano tutti e due, uno per volta)
    val s = elenco.firstOrNull {
        ((it.domani && minuti >= dalle) || (it.oggi && minuti / 60 in 5..10)) && "sciopero:" + it.id !in visti
    } ?: return null
    return NotificaAvviso("sciopero:" + s.id, titoloSciopero(s), listOfNotNull(s.titolo, s.fasce).joinToString(" · "), "home")
}

/** Il feed dei bus e gli scioperi si guardano circa ogni due ore: cambiano poco. La metro a ogni controllo. */
private const val MINUTI_FEED = 110

/** Ogni quanti minuti conviene controllare: la metro si ferma e riprende in mezz'ora, i lavori durano giorni. */
fun minutiTraControlli(s: SceltaAvvisi, attive: LeTueLinee): Int = if (s.attiva && attive.linee.any { it in LineeFerro.TUTTE || it in LineeFerro.TRAM }) 15 else 120

/** Tra le 2 e le 5 non passa quasi niente e si dorme: si guarda dopo. */
private fun notteFonda(adessoMs: Long): Boolean = oraDelGiornoARoma(adessoMs) in 2..4

/** Il feed non si e' ancora mai letto: la prima volta si ricorda senza avvisare. */
private const val FEED_MAI_LETTO = "feed:mai"

/**
 * Il controllo in sottofondo: legge gli avvisi e dice quali notifiche mostrare.
 * [tue] e [frequenti] sono le linee di [leTueLinee] e [lineeFrequenti],
 * [nomiFermate] i nomi dati alle fermate; [visti] e' quello salvato l'ultima
 * volta (null se mai) e [ultimoCompletoMs] quando si e' letto il feed dei bus
 * (si salva quando l'esito e' [EsitoAvvisi.completo]). Null: niente da cambiare.
 */
suspend fun controllaAvvisi(
    orario: Orario?,
    scelta: SceltaAvvisi,
    tue: LeTueLinee,
    frequenti: Set<String>,
    nomiFermate: Map<String, String>,
    visti: Set<String>?,
    ultimoCompletoMs: Long,
    adessoMs: Long,
): EsitoAvvisi? {
    if (!scelta.attiva || (notteFonda(adessoMs) && !Infomobilita.inProva)) return null
    val adesso = adessoMs / 1000
    val attive = lineeConAvvisi(scelta, tue, frequenti)
    val inOrario = scelta.inOrario(adessoMs)
    // quando comincia una fascia si guarda tutto subito
    val completo = adessoMs - ultimoCompletoMs !in 0 until MINUTI_FEED * 60_000L || (inOrario && !scelta.inOrario(ultimoCompletoMs))
    // fuori orario la metro si guarda solo se c'e' da dire che e' ripreso qualcosa di gia' detto
    val ferro = minutiTraControlli(scelta, attive) < 120 && (inOrario || visti.orEmpty().any { it.startsWith(METRO) && (it.endsWith(":f") || it.endsWith(":s")) })
    val conDomani = scelta.domani && minutiDelGiornoARoma(adessoMs) >= scelta.oraDomani && completo && !attive.vuote
    val notizie = if (ferro || (completo && scelta.scioperi)) Infomobilita.ultime() else null
    val notifiche = ArrayList<NotificaAvviso>()
    var memoria: Set<String> = visti ?: setOf(FEED_MAI_LETTO)
    var letto = false
    if (notizie != null && ferro) {
        val esito = notizieDaDire(notizie, attive.linee, memoria, orario, adessoMs, inOrario)
        notifiche += esito.notifiche
        memoria = esito.visti
        letto = true
    }
    var feedLetto = false
    if (completo) {
        val avvisi = AvvisiRoma.dalFeed()?.takeIf { it.isNotEmpty() }
        if (avvisi != null && !inOrario) feedLetto = true
        if (conDomani && avvisi != null && visti != null) {
            // le notizie "In agenda" non sono sempre tra le ultime: si guardano quelle in corso
            avvisiDiDomani(avvisi, Infomobilita.inCorso().orEmpty(), attive.linee, orario, memoria, adessoMs)?.let { (n, dette) ->
                notifiche += n
                memoria = senzaIeri(memoria, adessoMs) + dette
                letto = true
            }
        }
        if (avvisi != null && inOrario) {
            val nomi = attive.linee.associateWith { nomeLineaPerTe(it, orario) }
            val fermate = attive.fermate.mapNotNull { id -> (nomiFermate[id] ?: runCatching { orario?.fermata(id)?.nome }.getOrNull())?.let { id to it } }.toMap()
            val primaVolta = FEED_MAI_LETTO in memoria
            val gia = memoria - FEED_MAI_LETTO
            val esito = nuoviAvvisiPerTe(avvisi, attive, nomi, if (primaVolta) null else gia, adesso, fermate, scelta.domani)
            notifiche += esito.notifiche
            memoria = esito.visti + gia.filter { nonDelFeed(it) }
            feedLetto = true
            letto = true
        }
        if (scelta.scioperi && visti != null) {
            val tutti = avvisi.orEmpty() + scioperiDalleNotizie(Infomobilita.annunciScioperi().orEmpty() + notizie.orEmpty(), adesso)
            notificaSciopero(scioperi(tutti, adesso), memoria, adesso, scelta.oraScioperi)?.let {
                notifiche.add(0, it)
                memoria = memoria + it.id
                letto = true
            }
        }
    }
    return if (letto || feedLetto) EsitoAvvisi(notifiche, memoria, completo = feedLetto) else null
}

// --- gli avvisi per domani

private const val DOMANI = "domani:"

/** Senza le cose dette per i giorni passati: "domani:2026-11-27" serve fino a quel giorno. */
private fun senzaIeri(visti: Set<String>, adessoMs: Long): Set<String> {
    val oggi = DOMANI + giornoARoma(adessoMs)
    return visti.filterTo(HashSet()) { !it.startsWith(DOMANI) || it >= oggi }
}

/**
 * Quello che comincia domani sulle [linee], in una notifica sola: dal feed (la
 * deviazione che parte alle 6) e dalle notizie ("Domenica temporanea deviazione
 * per la linea 53"). Con le chiavi da ricordare; null se non c'e' niente. Detto
 * una volta, nello stesso giorno si dice solo quello che si e' saputo dopo.
 */
fun avvisiDiDomani(
    feed: List<AvvisoServizio>,
    notizie: List<NotiziaMobilita>,
    linee: Set<String>,
    orario: Orario?,
    visti: Set<String>,
    adessoMs: Long,
): Pair<NotificaAvviso, Set<String>>? {
    val domani = domaniARoma(adessoMs).toString()
    val giaDetto = DOMANI + domani in visti
    val inizio = istanteDelGiorno(domani)
    // titolo -> linee: il feed ripete lo stesso avviso per ogni linea
    val voci = LinkedHashMap<String, LinkedHashSet<String>>()
    val dette = LinkedHashSet<String>()
    for (n in notizie) {
        val chiave = DOMANI + domani + ":" + n.id
        if (n.archiviata || n.inizio != domani || chiave in visti) continue
        val mie = (n.stati.filterValues { it != StatoServizio.REGOLARE }.keys + n.bus).filter { it in linee }
        if (mie.isEmpty()) continue
        voci.getOrPut(n.titolo) { LinkedHashSet() } += mie
        dette += chiave
        if (n.stati.values.any { it == StatoServizio.MODIFICATA }) dette += METRO + n.id + ":m"
    }
    val gia = voci.values.flatten().toSet()
    for (a in feed) {
        if (a.id in visti || impronta(a) in visti || a.attivo(adessoMs / 1000) || eUnoSciopero(a)) continue
        if (a.periodi.none { it.first in inizio until inizio + 24 * 3600 }) continue
        val mie = a.linee.filter { it in linee }
        if (mie.isEmpty()) continue
        dette += listOf(a.id, impronta(a))
        // la stessa cosa detta anche da una notizia, scritta meglio
        if (mie.all { it in gia }) continue
        voci.getOrPut(pulisciTestoAvviso(testoInLingua(a.titolo)).replace('\n', ' ').ifEmpty { tx("Avviso di Roma Mobilità") }) { LinkedHashSet() } += mie
    }
    if (voci.isEmpty()) return null
    val righe = voci.entries.take(4).map { (titolo, sue) -> sue.sortedWith(compareBy({ it.length }, { it })).joinToString(", ") { nomeLineaPerTe(it, orario) } + " · " + titolo }
    val altri = voci.size - righe.size
    val testo = righe + if (altri > 0) listOf(txn("e {0} altro avviso", "e altri {0} avvisi", altri)) else emptyList()
    val sola = voci.values.flatten().distinct().singleOrNull()
    // la seconda volta un'altra notifica: la prima puo' essere ancora da leggere
    val codice = DOMANI + domani + if (giaDetto) "+" + voci.keys.joinToString().hashCode().toString(36) else ""
    return NotificaAvviso(codice, tx("Domani sulle tue linee"), testo.joinToString("\n"), sola?.let { apriLineaONiente(it) } ?: "home") to (dette + (DOMANI + domani))
}

// --- l'iPhone: preparati prima, perche' all'ora scelta Palina puo' non essere sveglia

/** Uno sciopero o un avviso per domani gia' pronto per l'ora scelta. [chiavi]: cosa ricordare quando e' arrivato. */
data class AvvisoProgrammato(val alleMs: Long, val notifica: NotificaAvviso, val chiavi: Set<String>)

/**
 * Quelli delle prossime due volte (oggi e domani, o domani e dopodomani), con quello che si sa
 * adesso. Null: non si e' letto niente, restano quelli di prima. [visti] null: mai controllato.
 */
suspend fun avvisiProgrammati(orario: Orario?, scelta: SceltaAvvisi, tue: LeTueLinee, frequenti: Set<String>, visti: Set<String>?, adessoMs: Long): List<AvvisoProgrammato>? {
    if (visti == null || !(scelta.scioperi || scelta.domani)) return emptyList()
    val feed = AvvisiRoma.dalFeed()?.takeIf { it.isNotEmpty() } ?: return null
    val linee = lineeConAvvisi(scelta, tue, frequenti).linee
    val notizie = Infomobilita.inCorso() ?: return null
    val annunci = if (scelta.scioperi) (Infomobilita.annunciScioperi() ?: return null) + Infomobilita.ultime().orEmpty() else emptyList()
    return programmaAvvisi(feed, notizie, annunci, linee, orario, scelta, visti, adessoMs)
}

/** Il conto di [avvisiProgrammati], senza rete. */
fun programmaAvvisi(
    feed: List<AvvisoServizio>, notizie: List<NotiziaMobilita>, annunci: List<NotiziaMobilita>, linee: Set<String>, orario: Orario?,
    scelta: SceltaAvvisi, visti: Set<String>, adessoMs: Long,
): List<AvvisoProgrammato> {
    val pronti = ArrayList<AvvisoProgrammato>()
    val memoria = HashSet(visti)
    fun prossime(minuti: Int): List<Long> =
        (0..2).map { secondiARoma(giornoARoma(adessoMs), minuti / 60, minuti % 60, giorniDopo = it) * 1000 }.filter { it > adessoMs }.take(2)
    if (scelta.scioperi) {
        for (alle in prossime(scelta.oraScioperi)) {
            val quelGiorno = scioperi(feed + scioperiDalleNotizie(annunci, alle / 1000), alle / 1000)
            while (true) {
                val n = notificaSciopero(quelGiorno.filter { it.domani }, memoria, alle / 1000, scelta.oraScioperi) ?: break
                memoria += n.id
                pronti += AvvisoProgrammato(alle, n, setOf(n.id))
            }
        }
    }
    if (scelta.domani && linee.isNotEmpty()) {
        for (alle in prossime(scelta.oraDomani)) {
            val (n, dette) = avvisiDiDomani(feed, notizie, linee, orario, memoria, alle) ?: continue
            memoria += dette
            pronti += AvvisoProgrammato(alle, n, dette)
        }
    }
    return pronti
}

/** Quelli programmati la cui ora e' passata sono arrivati: non si ripetono. */
fun conProgrammati(visti: Set<String>?, programmati: List<AvvisoProgrammato>, adessoMs: Long): Set<String>? =
    visti?.let { v -> v + programmati.filter { it.alleMs <= adessoMs }.flatMap { it.chiavi } }

/** Le notifiche programmate, da ricordare fino alla loro ora (senza i testi, che ha gia' il sistema). */
object CodificaProgrammati {
    fun scrivi(elenco: List<AvvisoProgrammato>): String =
        ScriviJson.testo(elenco.map { mapOf("alle" to it.alleMs, "id" to it.notifica.id, "chiavi" to it.chiavi.sorted()) })

    fun leggi(testo: String?): List<AvvisoProgrammato> = runCatching {
        (Json.leggi(testo?.takeIf { it.isNotBlank() } ?: return emptyList()) as? List<*>).orEmpty().mapNotNull { v ->
            val o = v.comeOggetto()
            AvvisoProgrammato(
                o.numero("alle")?.toLong() ?: return@mapNotNull null, NotificaAvviso(o.testo("id") ?: return@mapNotNull null, "", "", "home"),
                (o["chiavi"] as? List<*>).orEmpty().mapNotNull { it as? String }.toSet(),
            )
        }
    }.getOrDefault(emptyList())
}

/** Le linee che ti interessano ferme adesso, o con una stazione chiusa: in cima alla Home (al massimo 3). Senza rete vuoto. */
suspend fun chiusureInVista(orario: Orario?, attive: Set<String>, adessoMs: Long): List<SchedaAvviso> = try {
    if (attive.none { it in LineeFerro.TUTTE || it in LineeFerro.TRAM }) emptyList() else schedeChiusure(Infomobilita.inCorso().orEmpty(), attive, orario, adessoMs)
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    emptyList()
}

/** Lo stesso in poche parole, per l'orologio ("Metro A, stop Battistini-Ottaviano. Bus sostitutivi"); null se va tutto bene. */
suspend fun chiusureInBreve(attive: Set<String>, adessoMs: Long): String? =
    chiusureInVista(null, attive, adessoMs).take(2).joinToString("\n") { it.titolo }.ifEmpty { null }

fun schedeChiusure(notizie: List<NotiziaMobilita>, attive: Set<String>, orario: Orario?, adessoMs: Long): List<SchedaAvviso> =
    ancoraValide(notizie).filter { n -> !n.annunciata(giornoARoma(adessoMs).toString()) && !n.finita(giornoDiServizio(adessoMs).toString()) }.mapNotNull { n ->
        val mie = n.stati.keys.filter { it in attive && n.chiude(it) }
        if (mie.isEmpty()) return@mapNotNull null
        val nomi = nomiPerNotizia(if ("MEB1" in mie && "MEB" in n.stati) mie - "MEB1" + "MEB" else mie, orario).split(", ")
        n.comeAvviso()?.let { a -> a.effetto to schedaAvviso(a, adessoMs / 1000, nomi) }
    }.sortedBy { it.first }.map { it.second }.take(3)

/** Lo sciopero per il riquadro in Home (il piu' vicino nei prossimi 3 giorni), o null. Senza rete null. */
suspend fun scioperoInVista(adessoMs: Long = adessoMs()): Sciopero? = try {
    scioperi(AvvisiRoma.tutti(), adessoMs / 1000).firstOrNull()
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    null
}
