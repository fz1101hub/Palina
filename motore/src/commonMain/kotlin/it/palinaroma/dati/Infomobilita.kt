package it.palinaroma.dati

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.number
import kotlinx.datetime.plus

/*
 * Le notizie di Roma Mobilita' ("Oggi a Roma", romamobilita.it) su metro,
 * ferrovie, tram e scioperi. Il feed GTFS-Realtime degli avvisi parla solo dei
 * bus: "Metro A, chiusa stazione Re di Roma" o "Metro A, stop
 * Battistini-Ottaviano" escono solo qui. La stessa notizia cambia titolo quando
 * il servizio riprende ("Metro A, riaperta stazione Re di Roma"), poi va in
 * archivio. I testi sono scritti a mano: le regole vengono da quelli veri
 * dell'ultimo anno (vedi InfomobilitaTest).
 */

/** Cosa dice una notizia di una linea. */
enum class StatoServizio {
    /** Ferma, tutta o in parte (di solito con i bus sostitutivi). */
    INTERROTTA,

    /** Una o piu' stazioni chiuse (o aperte solo in uscita): i treni passano. */
    STAZIONE_CHIUSA,

    /** Lavori, ultime corse anticipate, corse ridotte. */
    MODIFICATA,

    /** Riaperta, ripristinata, regolare. */
    REGOLARE,
}

/** Una notizia di Roma Mobilita', con lo stato delle linee su ferro di cui parla. */
data class NotiziaMobilita(
    val id: Long,
    /** Secondi: quando e' uscita e quando e' cambiata l'ultima volta. */
    val pubblicata: Long,
    val aggiornata: Long,
    val titolo: String,
    val testo: String,
    val url: String,
    /** Non vale piu'. */
    val archiviata: Boolean,
    /** Id della linea nell'app ("MEA", "F:ROMALIDO", "8") -> cosa le succede. */
    val stati: Map<String, StatoServizio>,
    /** Le frasi che dicono cosa e' chiuso ("Metro A, stop Battistini-Ottaviano"), per capire quale tratta. */
    val chiusura: String = "",
    /** Il giorno di uno sciopero dei trasporti di cui parla ("2026-12-04"), o null. */
    val sciopero: String? = null,
    /** Il giorno in cui comincia, se la notizia lo annuncia prima ("Metro C, sabato stop tra Giardinetti e Pantano"); null: vale gia'. */
    val inizio: String? = null,
    /** L'ultimo giorno, se con [inizio] si sa ("sabato": quel giorno solo; "dal 18 luglio al 30 agosto"). */
    val fine: String? = null,
    /** Le linee dei bus (e dei tram) nominate, come si chiamano ("64", "n5", "C4"). */
    val bus: Set<String> = emptySet(),
    /** I codici delle fermate dette sospese o disattivate. */
    val saltate: Set<String> = emptySet(),
) {
    /** Comincia dopo il giorno [oggi] ("2026-02-17"). */
    fun annunciata(oggi: String): Boolean = inizio != null && inizio > oggi

    /** L'ultimo giorno e' passato (il sito la mette in archivio dopo). */
    fun finita(oggi: String): Boolean = fine != null && fine < oggi

    /** Per lavori o fino a un giorno preciso: non e' un guasto che finisce in giornata. */
    val duratura: Boolean get() = DURATURA.containsMatchIn(normalizza("$titolo $testo"))

    /** Una linea ferma o una stazione chiusa. */
    fun chiude(linea: String): Boolean = stati[linea] == StatoServizio.INTERROTTA || stati[linea] == StatoServizio.STAZIONE_CHIUSA
}

private val DURATURA = Regex("\\b(lavori|cantiere|riqualificazione|fino al|sino al|dal \\d{1,2}|da lunedi)\\b")

// --- le linee

/** Metro e ferrovie urbane: gli id delle linee nell'app. */
object LineeFerro {
    val METRO = setOf("MEA", "MEB", "MEB1", "MEC")
    const val METROMARE = "F:ROMALIDO"
    val ROMA_NORD = setOf("F:RVURB", "F:RVEXT")
    const val TERMINI_CENTOCELLE = "RMG"
    val FERROVIE = ROMA_NORD + METROMARE + TERMINI_CENTOCELLE

    /** Le ferrovie regionali di Trenitalia: nell'orario dell'app non sono linee, ma se si fermano lo si puo' dire. */
    val REGIONALI = (1..8).map { "FL$it" }.toSet()
    val TUTTE = METRO + FERROVIE + REGIONALI

    /** I tram (anche con i nomi delle tratte provvisorie: "3L", "19NAV"). */
    internal val TRAM = setOf("2", "3", "5", "8", "14", "19", "514", "519")
}

/** Il nome di una linea per chi legge: "Metro A" per "MEA", "Metromare", "64". */
fun nomeLineaPerTe(id: String, orario: Orario?): String = when {
    id in LineeFerro.METRO -> nomeLinea(id, null, "METRO")
    id == LineeFerro.TERMINI_CENTOCELLE -> "Termini-Centocelle"
    Rete.di(id) == Rete.COTRAL_TRENI && id in LineeFerro.FERROVIE -> nomeLineaTreniCotral(idOriginale(id))
    else -> orario?.linea(id)?.nome ?: idOriginale(id)
}

/** Il titolo della schermata di una linea: "Metro A", "Metromare", "Linea 64". */
fun titoloLinea(id: String, nome: String): String =
    if (id in LineeFerro.TUTTE) nomeLineaPerTe(id, null) else tx("Linea {0}", nome)

// le lettere solo maiuscole: "Natale in metro a ritmo di swing" non e' la Metro A
private const val LETTERA = "(?:A|B1|B|C)\\b"
private val METRO_CON_LETTERA = Regex(
    "(?:\\b(?:[Mm]etropolitan[ae]|METROPOLITAN[AE]|[Mm]etro|METRO)|[Mm]etrò|\\b(?:[Ll]ine[ae]|LINE[AE]))(?:\\s+(?:metro|METRO|linea))?\\s*" +
        "($LETTERA(?:\\s*(?:/|-|–|,|\\be\\b|\\bed\\b)\\s*(?:(?:[Mm]etro|METRO|[Ll]inea)\\s+)?$LETTERA)*)",
)
private val SIGLA_DOPO_STAZIONE = Regex("[/(]\\s?M($LETTERA)")
private val SOLE_LETTERE = Regex("A|B1|B|C")
private val METRO_GENERICA = Regex("\\b(linee metro|linee della metro\\w*|metropolitane|metro|metropolitana)\\b")
private val METROMARE = Regex("\\b(metromare|roma lido|roma ostia lido)\\b")
private val ROMA_NORD = Regex("\\b(roma nord|roma viterbo|roma civita ?castellana)\\b")
private val TERMINI_CENTOCELLE = Regex("\\b(termini|roma) (centocelle|giardinetti)\\b")
private val FL = Regex("\\bFL ?([1-8])\\b(?:(?: ?, ?| e )(?:FL ?)?([1-8])\\b)?")
private val NUMERI_LINEE = Regex("(?:\\b[Ll]ine[ae](?:\\s+(?:di\\s+)?[Tt]ram)?|\\b[Tt]ram(?:\\s+[Ll]ine[ae])?)\\s+(\\d{1,3}[A-Za-z]{0,3}(?:\\s*(?:,|/|\\be\\b|\\bed\\b)\\s*\\d{1,3}[A-Za-z]{0,3})*)")
private val NUMERO_LINEA = Regex("(\\d{1,3})([A-Za-z]{0,3})")

/** Le linee su ferro nominate in un testo, come id dell'app. "Metro B" vale anche per la B1 (hanno le stesse stazioni fino a Bologna). */
fun lineeNominate(testo: String): Set<String> {
    val linee = LinkedHashSet<String>()
    val lettere = METRO_CON_LETTERA.findAll(testo).map { it.groupValues[1] } + SIGLA_DOPO_STAZIONE.findAll(testo).map { it.groupValues[1] }
    lettere.flatMap { SOLE_LETTERE.findAll(it).map { l -> l.value } }.forEach { l ->
        linee += "ME$l"
        if (l == "B") linee += "MEB1"
    }
    val t = normalizza(testo)
    if (METROMARE.containsMatchIn(t)) linee += LineeFerro.METROMARE
    if (ROMA_NORD.containsMatchIn(t)) linee += LineeFerro.ROMA_NORD
    if (TERMINI_CENTOCELLE.containsMatchIn(t)) linee += LineeFerro.TERMINI_CENTOCELLE
    FL.findAll(testo).forEach { m -> m.groupValues.drop(1).filter { it.isNotEmpty() }.forEach { linee += "FL$it" } }
    NUMERI_LINEE.findAll(testo).flatMap { NUMERO_LINEA.findAll(it.groupValues[1]) }.forEach { m ->
        val (numero, coda) = m.destructured
        if (numero in LineeFerro.TRAM) {
            linee += numero
            if (coda.isNotEmpty()) linee += numero + coda.uppercase()
        }
    }
    return linee
}

// i bus: "le linee 3L, 23, 30 e 780", "linee bus H, 40, 60", "la linea bus 654", "le linee 01, 05B, C4 e C13"
private const val NOME_BUS = "(?:n?\\d{1,3}[A-Za-z]{0,3}|C\\d{1,2}|H|n(?:MA|MB1|MB|MC|ME)|Free ?\\d)\\b"
private val ELENCO_BUS = Regex("\\b(?:[Ll]ine[ae]|[Bb]us)(?:\\s+(?:di|bus|tram|e|numero|scolastic[ahe]+))*\\s+($NOME_BUS(?:\\s*(?:,|/|\\be\\b|\\bed\\b)\\s*(?:[Bb]us\\s+)?$NOME_BUS)*)")
private val UN_BUS = Regex(NOME_BUS)

/** Le linee dei bus nominate in un testo ("64", "n5", "C4"). */
fun busNominati(testo: String): Set<String> =
    ELENCO_BUS.findAll(testo).flatMap { UN_BUS.findAll(it.groupValues[1]) }.map { it.value.replace(" ", "") }.toSet()

// --- lo stato: sui testi normalizzati (minuscoli, senza accenti ne' punteggiatura)

/** Dopo "riapre", "riapertura" un giorno o un'ora: e' ancora chiusa. */
private const val NON_ANCORA = "(?! (alle|dalle|dal|il \\d|il giorno|domani|previst|lunedi|martedi|mercoledi|giovedi|venerdi|sabato|domenica))"

private val RIPRESA = Regex(
    "\\b(riapert[aeio]|(riapertura|riapre|riaprono|riprende)$NON_ANCORA|ripristinat[aeio]|ripristino|riattivat[aeio]|riattivazione|ripres[aeio]|" +
        "ripartit[aeio]|tornat[aeio]|torna(no)?|regolar[ei]|regolarmente|(di nuovo|nuovamente) (attiv|apert|operativ|in servizio)\\w*|" +
        "normalita|normale (servizio|percorso|circolazione)|terminat[aeio]|conclus[aeio]|su tram|anche in (entrata|uscita)|prosegue servizio|prosegue il servizio)\\b",
)
private val ANCORA_CHIUSA = Regex("\\b(ancora|resta|restano|rimane|rimangono|non e)\\b")

private val STAZIONE = Regex("\\b(stazion[ei]|fermat[ae]|banchin[ae])\\b")
private val CHIUSO = Regex("\\b(chius[aeoi]|chiusur[ae]|chiude|chiudono)\\b")
private val STAZIONE_SALTATA = Regex("\\b((transitano|passano) senza|senza (fermare|effettuare)|non (ferma|fermano|accessibil[ei])|(solo|soltanto) (in |per )?(l ?|la )?(uscita|entrata|discesa))\\b")

/** "chiusa al traffico", "chiusure sulla via Ostiense": e' una strada. */
private val STRADA_CHIUSA = Regex("\\bchius\\w*( \\w+){0,2} (via|viale|piazza|piazzale|largo|corso|lungotevere|corsia|strada|galleria|rampa|complanare|parcheggio|traffico|transito)\\b")

/** Un ascensore, un accesso, la biglietteria: la stazione e' aperta. */
private val SOLO_ACCESSO = Regex("\\b(ascensor[ei]|scal[ae] mobil[ei]|montascale|servoscala|biglietteri[ae]|parcheggi\\w*|bike box|chius[aeoi] (l |lo |gli |un |le |la )?(access[oi]|ingress[oi]|uscit[ae]))\\b")

private val FERMA = Regex(
    "\\b(interrott[aeio]|interruzione|sospes[aeio]|sospensione|sospesa|si fermano|si ferma|stop|sostitutiv[aeio]|navett[ae]|sostituit[aeio]|" +
        "limitat[aeio]|limitano|limita|limitando|non attiv[aeo]|non e attiv[ao]|su bus|servizio bus|bus (al posto|nella tratta|tra)|fermi|" +
        "(metro|linea)( [abc]1?)? ferma(?! (a|al|alla|in) ))\\b",
)

/** "Circolazione bloccata", "bloccata la linea": e' il servizio. Un ascensore o il traffico bloccato no. */
private val BLOCCATA = Regex(
    "\\b(metro|linea|tram|servizio|circolazione|tratta|treni|ferrovia|metromare|roma nord)( ([abc]1?|\\d{1,2}|e|resta|ancora|completamente|temporaneamente))* bloccat[aeio]\\b|" +
        "\\bbloccat[aeio] (la |il |i |l )?(circolazione|servizio|linea|metro|tratta|treni)\\b|^bloccat[ao] (tra|fra|da)\\b",
)

/** I bus che dalla chiusura anticipata prendono il posto dei treni. */
private val AL_POSTO = Regex("\\b(bus|navett[ae]|sostitutiv[aeio])\\b")

private val CHIUDE_PRIMA = Regex("\\b(chiusur[ae] anticipat[ae]|chiud(e|ono) (prima|in anticipo))\\b")

private val MODIFICHE = Regex(
    "\\b(lavori|cantiere|termina in anticipo|terminera in anticipo|anticipat[aeio]|ultime corse|ultima corsa|modific\\w+|riduzion[ei]|ridott[aeio]|rallentat[aeio]|rallentament[oi]|ritard[oi]|servizio in parte)\\b",
)

/** L'orario piu' lungo del venerdi' e del sabato, i concerti: non serve avvisare. */
private val PROLUNGATA = Regex("\\b(1 30|prolungat[aeio]|potenziat[aeio]|corse in piu|in piu)\\b")

/** Il titolo parla prima di tutto della linea ("Ferrovia Metromare, cantiere serale"), non di un cantiere o di un evento vicino. */
private val COMINCIA_CON_LA_LINEA = Regex(
    "^((oggi|domani|da oggi|da domani|ferrovia|ferrovie|regionali|ferro tranvia|rete|sulla|per|la|linea|linee) )*(metro|metropolitan[ae]|metromare|roma nord|roma viterbo|roma civita|roma lido|termini centocelle|fl ?[1-8]\\b|modifiche sulla fl|[abc]1?\\b|tram|\\d{1,3}[a-z]{0,3}\\b)",
)

private val PARLA_DEL_SERVIZIO = Regex("^(?!.*\\borari?\\b).*\\b(servizio|circolazione|tratta|percorso|situazione|aggiornamento)\\b")

// "linee 2, 3 e 8", "Metropolitane A, B-B1 e C": l'elenco resta intero
private val PEZZI = Regex("[.;:,!?]\\s+(?!(?:\\d{1,3}[A-Za-z]{0,3}|[ABC]1?)\\b)|\\s+[-–—]\\s+|\\s\\bma\\b\\s|\\s\\bmentre\\b\\s|\\n")
private val FRASI = Regex("[.;!?]\\s+|\\n")

/** Cosa dice un pezzo di frase (null: niente sul servizio). [diUnaStazione]: il pezzo prima parlava di una stazione ("Stazione Lepanto, chiusa per lavori"). */
private fun statoDi(pezzo: String, diUnaStazione: Boolean = false): StatoServizio? {
    val t = normalizza(pezzo)
    if (t.isEmpty() || "agitazione" in t) return null
    if (RIPRESA.containsMatchIn(t) && !(ANCORA_CHIUSA.containsMatchIn(t) && CHIUSO.containsMatchIn(t))) return StatoServizio.REGOLARE
    // "chiusura anticipata alle 21": di giorno la linea va
    if (CHIUDE_PRIMA.containsMatchIn(t)) return StatoServizio.MODIFICATA
    val strada = STRADA_CHIUSA.containsMatchIn(t)
    val accesso = SOLO_ACCESSO.containsMatchIn(t)
    val chiuso = CHIUSO.containsMatchIn(t) && !strada && !accesso
    if (STAZIONE.containsMatchIn(t) && !accesso) {
        if (chiuso || STAZIONE_SALTATA.containsMatchIn(t)) return StatoServizio.STAZIONE_CHIUSA
    }
    if (FERMA.containsMatchIn(t) || (!accesso && BLOCCATA.containsMatchIn(t))) return StatoServizio.INTERROTTA
    if (chiuso && !STAZIONE.containsMatchIn(t)) return if (diUnaStazione) StatoServizio.STAZIONE_CHIUSA else StatoServizio.INTERROTTA
    return null
}

private fun peggiore(a: StatoServizio?, b: StatoServizio): StatoServizio = if (a == null || b.ordinal < a.ordinal) b else a

/**
 * Lo stato di ogni linea in un testo, a pezzi ("Metro A, chiusa stazione Re di
 * Roma" -> la linea vale anche per il pezzo dopo). [iniziali] sono le linee di
 * cui si parla finche' non se ne nominano altre.
 */
private fun statiDelTesto(testo: String, iniziali: Set<String>): Map<String, StatoServizio> {
    val stati = LinkedHashMap<String, StatoServizio>()
    var linee = iniziali
    var stazione = false
    var primaDelSolito = false
    for (pezzo in testo.split(PEZZI)) {
        val nominate = lineeNominate(pezzo)
        if (nominate.isNotEmpty()) linee = nominate
        val piano = normalizza(pezzo)
        val letto = statoDi(pezzo, stazione)
        // "chiusura anticipata alle 21, bus sostitutivi": i bus ci sono solo dopo
        val stato = if (letto == StatoServizio.INTERROTTA && primaDelSolito && nominate.isEmpty() && AL_POSTO.containsMatchIn(piano)) StatoServizio.MODIFICATA else letto
        primaDelSolito = CHIUDE_PRIMA.containsMatchIn(piano) || (primaDelSolito && nominate.isEmpty())
        stazione = STAZIONE.containsMatchIn(piano)
        if (stato != null) linee.forEach { stati[it] = peggiore(stati[it], stato) }
    }
    return stati
}

/** Le stazioni della Metro B dopo Bologna: la B1 non ci passa. E quelle in comune. */
private val RAMO_REBIBBIA = Regex("\\b(tiburtina|quintiliani|monti tiburtini|pietralata|santa maria del soccorso|ponte mammolo|rebibbia)\\b")
private val TRATTO_COMUNE_B = Regex("\\b(laurentina|eur|marconi|san paolo|garbatella|piramide|circo massimo|colosseo|cavour|termini|castro pretorio|policlinico)\\b")

/** Nelle notizie di uno sciopero lo stato e' una riga per linea: "Metro A chiusa", "Metro B/B1: attiva con riduzione di corse". */
private fun statiDelloSciopero(titolo: String, testo: String): Map<String, StatoServizio> {
    val stati = LinkedHashMap<String, StatoServizio>()
    for (riga in testo.lines()) {
        val r = riga.trim().trimStart('-', '–', '•', '*').trim()
        val inizio = r.take(24)
        val linee = lineeNominate(inizio)
        if (linee.isEmpty() || !COMINCIA_CON_LA_LINEA.containsMatchIn(normalizza(r))) continue
        val t = normalizza(r)
        val stato = when {
            Regex("\\b(chius[aeo]|chiusura|sospes[aeo]|ferm[aeo]|non attiv[aeo]|interrott[aeo])\\b").containsMatchIn(t) -> StatoServizio.INTERROTTA
            Regex("\\b(riduzion[ei]|ridott[aeio]|rallentat[aeo])\\b").containsMatchIn(t) -> StatoServizio.MODIFICATA
            Regex("\\b(attiv[aeo]|regolar[ei]|prosegue|apert[aeo]|in servizio)\\b").containsMatchIn(t) -> StatoServizio.REGOLARE
            "ultime corse" in t -> StatoServizio.INTERROTTA
            else -> null
        } ?: continue
        linee.forEach { stati[it] = peggiore(stati[it], stato) }
    }
    if (stati.isNotEmpty()) return stati
    // senza le righe conta il titolo: "Sciopero, chiusa la metro C. Attive le linee A e B/B1"
    var linee = emptySet<String>()
    for (pezzo in titolo.split(PEZZI)) {
        lineeNominate(pezzo).let { if (it.isNotEmpty()) linee = it }
        val t = normalizza(pezzo)
        val stato = when {
            linee.isEmpty() -> null
            Regex("\\b(chius[aeo]|chiusura|stop|sospes[aeo]|ferm[aeo])\\b").containsMatchIn(t) -> StatoServizio.INTERROTTA
            Regex("\\b(attiv[aeo]|regolar[ei]|apert[aeo])\\b").containsMatchIn(t) -> StatoServizio.REGOLARE
            else -> null
        } ?: continue
        linee.forEach { stati[it] = peggiore(stati[it], stato) }
    }
    return stati
}

/** Le frasi che dicono cosa e' chiuso, fino a dove si parla di quello che resta aperto. */
private fun frasiChiuse(titolo: String, testo: String): String =
    (listOf(titolo) + testo.split(FRASI)).filter { f ->
        f.split(PEZZI).any { statoDi(it).let { s -> s == StatoServizio.INTERROTTA || s == StatoServizio.STAZIONE_CHIUSA } }
    }.joinToString("\n") { it.split(Regex("\\b(mentre|resta|restano|invece|regolare)\\b"))[0].trim() }

/** Lo stato delle linee di cui parla una notizia: prima il titolo, poi le prime frasi del testo. */
fun statiDellaNotizia(titolo: String, testo: String): Map<String, StatoServizio> {
    if (PAROLA_SCIOPERO.containsMatchIn(titolo)) return statiDelloSciopero(titolo, testo)
    val t = normalizza(titolo)
    var linee = lineeNominate(titolo)
    if (linee.isEmpty()) {
        // "Linee metro, riaperta fermata Termini": quali lo dice il testo
        if (!METRO_GENERICA.containsMatchIn(t)) return emptyMap()
        linee = lineeNominate(testo).filter { it in LineeFerro.METRO }.toSet().ifEmpty { LineeFerro.METRO }
    }
    // "Corteo a Centocelle/Metro C", "Cantiere Metro C, chiusa via ...": la linea e' solo un posto
    val dellaLinea = COMINCIA_CON_LA_LINEA.containsMatchIn(t)
    var stati = statiDelTesto(titolo, linee)
    if (stati.isEmpty() && dellaLinea && !PROLUNGATA.containsMatchIn(t)) {
        stati = when {
            MODIFICHE.containsMatchIn(t) -> linee.associateWith { StatoServizio.MODIFICATA }
            // "Metro A, servizio attivo Battistini-Colli Albani": cosa non va lo dice il testo
            PARLA_DEL_SERVIZIO.containsMatchIn(t) -> testo.split(FRASI).take(4).fold(emptyMap()) { gia, f -> gia.ifEmpty { statiDelTesto(f, linee) } }
            else -> stati
        }
    }
    // una tratta oltre Bologna, verso Rebibbia: la B1 non c'entra
    if ("MEB1" in stati && "MEB" in stati && "B1" !in titolo) {
        val dove = normalizza(frasiChiuse(titolo, testo).ifEmpty { titolo })
        if (RAMO_REBIBBIA.containsMatchIn(dove) && !TRATTO_COMUNE_B.containsMatchIn(dove)) stati = stati - "MEB1"
    }
    return stati
}

// --- gli scioperi

private val MESI = listOf("gennaio", "febbraio", "marzo", "aprile", "maggio", "giugno", "luglio", "agosto", "settembre", "ottobre", "novembre", "dicembre")
private val GIORNO_E_MESE = Regex("\\b(\\d{1,2})(?: e \\d{1,2})? (${MESI.joinToString("|")})\\b")

/** Uno sciopero di una o due linee di bus, o dei soli taxi: non riguarda la rete. */
private val ALTRO_SCIOPERO = Regex("^(linea|linee)\\b|^(?!.*\\b(atac|trasport\\w*|superficie|metro|bus|rete)\\b).*\\btaxi\\b")

/**
 * Il giorno dello sciopero di cui parla una notizia: dal titolo, dall'indirizzo
 * ("venerdi-20-novembre-sciopero-generale": il titolo quel giorno diventa "Oggi
 * lo sciopero"), dal testo; altrimenti "oggi", "domani" o, per le notizie sullo
 * stato del servizio, il giorno in cui sono state aggiornate.
 */
fun giornoDelloSciopero(titolo: String, testo: String, url: String, pubblicata: Long, aggiornata: Long): String? {
    val t = normalizza(titolo)
    if (!PAROLA_SCIOPERO.containsMatchIn(titolo) || ALTRO_SCIOPERO.containsMatchIn(t)) return null
    val uscita = giornoARoma(pubblicata * 1000)
    val slug = normalizza(url.trimEnd('/').substringAfterLast('/'))
    for (dove in listOf(t, slug, normalizza(testo.take(400)))) {
        val m = GIORNO_E_MESE.find(dove) ?: continue
        val giorno = m.groupValues[1].toInt()
        val mese = MESI.indexOf(m.groupValues[2]) + 1
        return giornoVicino(giorno, mese, uscita)?.toString()
    }
    return (if (Regex("\\bdomani\\b").containsMatchIn(t)) domaniARoma(aggiornata * 1000) else giornoARoma(aggiornata * 1000)).toString()
}

// --- quando comincia

private val GIORNI = listOf("lunedi", "martedi", "mercoledi", "giovedi", "venerdi", "sabato", "domenica")
private val GIA_COMINCIATA = Regex("\\b(oggi|in corso|al momento|stasera|questa sera|questa mattina|stamattina|ultimo giorno|prosegue|proseguono|ancora|giornata di)\\b")

/** La parola prima di un giorno che non e' un inizio: "dal lunedi' al venerdi'", "il sabato", "fino al 30 agosto". */
private val NON_E_UN_INIZIO = setOf("a", "al", "il", "la", "le", "i", "ogni", "tutti", "tutte", "del", "dei", "nei", "nelle", "fino", "sino", "entro", "ex")
private val GIORNO_NOMINATO = Regex("(?:\\b([a-z]+) )?\\b(?:(${GIORNI.joinToString("|")}) )?(\\d{1,2}) (${MESI.joinToString("|")})\\b")
private val GIORNO_SETTIMANA = Regex("(?:\\b([a-z]+) )?\\b(${GIORNI.joinToString("|")})\\b(?: (\\d{1,2})\\b(?! ore))?")
private val DAL_AL = Regex("\\bdal (\\d{1,2})(?: (${MESI.joinToString("|")}))? al (\\d{1,2}) (${MESI.joinToString("|")})\\b")
private val AL_FUTURO = Regex("\\b(sara|saranno|verra|verranno|in programma|previst[aeio]|modificheranno|devieranno)\\b")

private fun giornoVicino(giorno: Int, mese: Int, uscita: LocalDate): LocalDate? {
    // l'anno non c'e' quasi mai: a dicembre un giorno di gennaio e' dell'anno dopo
    val anno = if (mese < uscita.month.number - 6) uscita.year + 1 else uscita.year
    return runCatching { LocalDate(anno, mese, giorno) }.getOrNull()
}

/** "fino alle 21 di sabato", "sino a domenica", "fino al 30 agosto": e' la fine, non l'inizio. */
private val FINO_A = Regex("\\b(fino|sino|entro)( ad?| al| alle| all| alla)?( ore)?( \\d{1,2}( \\d{2})?)?( di| del)?( (${GIORNI.joinToString("|")}))?( \\d{1,2})?( (${MESI.joinToString("|")}))?\\b")

/** "riapre il 16 gennaio", "riapertura prevista lunedi'", "lavori completati il 30": e' quando finisce, non quando comincia. */
private val RIAPERTURA = Regex(
    "\\b(riapr\\w*|riapert\\w*|riprend\\w*(?! i lavori)|ripres[aeio]|riattiv\\w*|ripristin\\w*|di nuovo (apert|attiv|regolar)\\w*|conclus\\w*|conclud\\w*(?! il servizio)|completat\\w*|completament[oi]|terminat[aeio]|termin(a|ano|era|eranno|ata)(?! (in anticipo|prima|alle|il servizio)))\\b" +
        "(( \\w+){0,6}? ((al|dal|il|per|da) )?((${GIORNI.joinToString("|")}) )?\\d{1,2} (${MESI.joinToString("|")})|( \\w+){0,3}? (${GIORNI.joinToString("|")}|domani))\\b",
)

/** "sabato 16 e domenica 17 gennaio", "15, 16 e 17 gennaio". */
private val PIU_DATE = Regex("\\b((?:(?:(?:${GIORNI.joinToString("|")}) )?\\d{1,2} )+)e (?:(?:${GIORNI.joinToString("|")}) )?(\\d{1,2}) (${MESI.joinToString("|")})\\b")

/** "sabato e domenica", "venerdi', sabato e domenica". */
private val PIU_GIORNI = Regex("(?:\\b([a-z]+) )??\\b((?:(?:${GIORNI.joinToString("|")})(?: \\d{1,2})? )+)e (${GIORNI.joinToString("|")})(?: (\\d{1,2})(?! ore))?\\b")
private val FINE_SETTIMANA = Regex("\\b(nel|questo|prossimo|nel corso del) (prossimo )?(fine settimana|weekend|week end)\\b")
private val LETTERE_LINEA = Regex("\\b(metro|metropolitan[ae]|linee|linea)(?: metro)?(?: (?:e |ed )?[abc]1?\\b)+")

/** (inizio, fine) da un testo normalizzato: "da lunedi 28 dicembre", "sabato", "domani"; null se non c'e' un inizio. */
private fun giorniDi(testo: String, uscita: LocalDate): Pair<LocalDate, LocalDate?>? {
    // "metro a sabato": la "a" e' la linea, non una preposizione
    val t = RIAPERTURA.replace(FINO_A.replace(LETTERE_LINEA.replace(testo, "$1"), " ; "), " ; ")
    DAL_AL.find(t)?.let { m ->
        val (g1, m1, g2, m2) = m.destructured
        val fine = giornoVicino(g2.toInt(), MESI.indexOf(m2) + 1, uscita)
        giornoVicino(g1.toInt(), MESI.indexOf(m1.ifEmpty { m2 }) + 1, uscita)?.let { inizio ->
            // "dal 20 dicembre al 10 gennaio" letto a gennaio: e' cominciata l'anno prima
            return if (fine != null && inizio > fine) inizio.minus(DatePeriod(years = 1)) to fine else inizio to fine
        }
    }
    PIU_DATE.find(t)?.let { m ->
        val ultimo = m.groupValues[2].toInt()
        val giorni = m.groupValues[1].trim().split(' ').mapNotNull { it.toIntOrNull() } + ultimo
        // solo i giorni di fila: prima puo' esserci un'ora ("dalle 21, 16 e 17 gennaio")
        var i = giorni.size - 1
        while (i > 0 && giorni[i] - giorni[i - 1] in 1..3) i--
        val numero = MESI.indexOf(m.groupValues[3]) + 1
        val fine = giornoVicino(ultimo, numero, uscita)
        if (i < giorni.size - 1) giornoVicino(giorni[i], numero, uscita)?.let { return it to fine }
        // "31 e 1 gennaio": il primo e' del mese prima
        else if (giorni[i - 1] > ultimo) fine?.minus(DatePeriod(months = 1))?.let { p -> runCatching { LocalDate(p.year, p.month.number, giorni[i - 1]) }.getOrNull() }?.let { return it to fine }
    }
    for (m in GIORNO_NOMINATO.findAll(t)) {
        val (prima, _, giorno, mese) = m.destructured
        // "il 16 gennaio" e' un giorno preciso ("il sabato" invece e' ogni sabato)
        if (prima in NON_E_UN_INIZIO && prima != "il") continue
        val g = giornoVicino(giorno.toInt(), MESI.indexOf(mese) + 1, uscita) ?: continue
        return g to g.takeIf { prima != "da" && prima != "dal" }
    }
    /** Il prossimo "sabato"; con il numero ("sabato 23", senza il mese) quello che cade quel giorno, se c'e'. */
    fun prossimo(nome: String, numero: Int? = null): LocalDate {
        val primo = uscita.plus(DatePeriod(days = (GIORNI.indexOf(nome) + 1 - uscita.dayOfWeek.isoDayNumber + 7) % 7))
        return if (numero == null) primo else (0..6).map { primo.plus(DatePeriod(days = it * 7)) }.firstOrNull { it.day == numero } ?: primo
    }
    PIU_GIORNI.find(t)?.takeIf { it.groupValues[1] !in NON_E_UN_INIZIO }?.let { m ->
        val fine = prossimo(m.groupValues[3], m.groupValues[4].toIntOrNull())
        val inizio = m.groupValues[2].trim().split(' ').let { prossimo(it[0], it.getOrNull(1)?.toIntOrNull()) }
        // uscita la domenica: il sabato e' quello di ieri
        return (if (inizio > fine) inizio.minus(DatePeriod(days = 7)) else inizio) to fine
    }
    // "nel fine settimana", ma non "nei fine settimana" (tutti)
    if (FINE_SETTIMANA.containsMatchIn(t)) return if (uscita.dayOfWeek.isoDayNumber == 7) uscita.minus(DatePeriod(days = 1)) to uscita else prossimo("sabato") to prossimo("sabato").plus(DatePeriod(days = 1))
    for (m in GIORNO_SETTIMANA.findAll(t)) {
        val (prima, nome, numero) = m.destructured
        if (prima in NON_E_UN_INIZIO || prima == "dal") continue
        val g = prossimo(nome, numero.toIntOrNull())
        return g to g.takeIf { prima != "da" }
    }
    if (Regex("\\b(domani)\\b").containsMatchIn(t)) return uscita.plus(DatePeriod(days = 1)).let { it to it }
    return null
}

/**
 * Quando comincia quello che la notizia annuncia, e quando finisce se si sa: dal
 * titolo, dall'indirizzo ("metro-c-sabato-stop-tra-giardinetti-e-pantano": il
 * titolo cambia, l'indirizzo no), o dalla prima frase del testo se parla al
 * futuro. Null se vale gia' da quando e' uscita.
 */
fun giorniAnnunciati(titolo: String, testo: String, url: String, pubblicata: Long): Pair<String, String?>? {
    val uscita = giornoARoma(pubblicata * 1000)
    val t = normalizza(titolo)
    if (GIA_COMINCIATA.containsMatchIn(t)) return null
    val slug = normalizza(url.trimEnd('/').substringAfterLast('/'))
    val frase = normalizza(testo.split(FRASI).firstOrNull { it.trim().length > 12 }.orEmpty())
    val dalTesto = frase.takeIf { AL_FUTURO.containsMatchIn(it) && !GIA_COMINCIATA.containsMatchIn(it) && !Regex("\\b(riapr|riapert|ripr|riattiv|ripristin)").containsMatchIn(it) }
    val (inizio, fine) = giorniDi(t, uscita) ?: giorniDi(slug, uscita) ?: dalTesto?.let { giorniDi(it, uscita) } ?: return null
    return if (inizio > uscita) inizio.toString() to fine?.toString() else null
}

// --- la lettura

private const val ARCHIVIO = 2656
private const val OGGI_A_ROMA = 2258
private const val IN_AGENDA = 2257

/** Le notizie dal JSON del sito (quelle che non parlano di linee ne' di scioperi si scartano). */
fun leggiNotizieMobilita(json: String): List<NotiziaMobilita> =
    (Json.leggi(json) as? List<*>).orEmpty().mapNotNull { v ->
        val m = v.comeOggetto()
        val id = (m["id"] as? Number)?.toLong() ?: return@mapNotNull null
        fun istante(campo: String) = (m[campo] as? String)?.let { leggiIstante(it.removeSuffix("Z") + "Z") }?.let { it / 1000 }
        val pubblicata = istante("date_gmt") ?: return@mapNotNull null
        val aggiornata = istante("modified_gmt") ?: pubblicata
        val titolo = pulisciTestoAvviso(m["title"].comeOggetto()["rendered"] as? String ?: "").replace('\n', ' ')
        val testo = pulisciTestoAvviso((m["content"].comeOggetto()["rendered"] as? String ?: "").replace(Regex("</(li|h\\d)>", RegexOption.IGNORE_CASE), "<br>"))
        val url = m["link"] as? String ?: ""
        val categorie = (m["categories"] as? List<*>).orEmpty().mapNotNull { (it as? Number)?.toInt() }
        val stati = statiDellaNotizia(titolo, testo)
        val sciopero = giornoDelloSciopero(titolo, testo, url, pubblicata, aggiornata)
        val bus = busNominati("$titolo\n$testo")
        if (titolo.isEmpty() || (stati.isEmpty() && sciopero == null && bus.isEmpty())) return@mapNotNull null
        val giorni = giorniAnnunciati(titolo, testo, url, pubblicata)
        NotiziaMobilita(
            id = id,
            pubblicata = pubblicata,
            aggiornata = aggiornata,
            titolo = titolo,
            testo = testo,
            url = url,
            archiviata = ARCHIVIO in categorie,
            stati = stati,
            chiusura = if (stati.keys.any { stati[it] != StatoServizio.REGOLARE }) frasiChiuse(titolo, testo) else "",
            sciopero = sciopero,
            inizio = giorni?.first,
            fine = giorni?.second,
            bus = bus,
            saltate = fermateSospeseNelTesto(titolo, testo),
        )
    }

/** Un effetto in piu' oltre a quelli di GTFS-Realtime: una stazione chiusa. */
const val EFFETTO_STAZIONE_CHIUSA = 101

/** La notizia come gli altri avvisi (sulla linea, sulla stazione, nei tragitti, in Home); null se dice che e' tutto a posto. */
fun NotiziaMobilita.comeAvviso(): AvvisoServizio? {
    val colpite = stati.filterValues { it != StatoServizio.REGOLARE }
    val peggio = colpite.values.minByOrNull { it.ordinal } ?: return null
    return AvvisoServizio(
        id = "info-$id",
        periodi = inizio?.let { listOf(istanteDelGiorno(it) to (fine?.let { f -> istanteDelGiorno(f) + FINE_DEL_SERVIZIO_S } ?: 0L)) }.orEmpty(),
        linee = colpite.keys,
        fermate = emptySet(),
        generale = false,
        effetto = when (peggio) {
            StatoServizio.INTERROTTA -> 1
            StatoServizio.STAZIONE_CHIUSA -> EFFETTO_STAZIONE_CHIUSA
            else -> 6
        },
        titolo = mapOf("" to titolo),
        testo = mapOf("" to testo),
        url = url.ifEmpty { null },
        chiusura = chiusura,
        momentaneo = !duratura && inizio == null && peggio != StatoServizio.MODIFICATA,
    )
}

/** La mezzanotte con cui comincia un giorno "2026-12-04", in secondi. */
internal fun istanteDelGiorno(giorno: String): Long =
    giorno.split('-').map { it.toInt() }.let { (a, m, g) -> istanteARoma(a, m, g, 0, 0) / 1000 }

/** Il servizio di un giorno finisce alle 3 della notte dopo. */
private const val FINE_DEL_SERVIZIO_S = 27 * 3600L

/**
 * Le fermate sospese di una notizia sui bus, come avviso da guardare solo per le
 * fermate (la deviazione la dice gia' il feed); null se non ne nomina.
 */
fun NotiziaMobilita.comeAvvisoFermate(): AvvisoServizio? = if (saltate.isEmpty() || bus.isEmpty()) null else AvvisoServizio(
    id = "info-$id",
    periodi = inizio?.let { listOf(istanteDelGiorno(it) to (fine?.let { f -> istanteDelGiorno(f) + FINE_DEL_SERVIZIO_S } ?: 0L)) }.orEmpty(),
    linee = bus,
    fermate = emptySet(),
    generale = false,
    effetto = 4,
    titolo = mapOf("" to titolo),
    testo = mapOf("" to testo),
    url = url.ifEmpty { null },
)

private val SCIOPERO_DEL = Regex("\\bsciopero (?:\\w+ ){0,4}?(?:del|dell|di|previsto (?:per )?(?:il )?) ?(?:(?:${GIORNI.joinToString("|")}) )?(\\d{1,2}) (${MESI.joinToString("|")})\\b")

/** Il giorno in cui non si sciopera piu': "Rinviato al 20 gennaio lo sciopero del 9 gennaio" e' il 9. */
private fun giornoTolto(n: NotiziaMobilita): String? =
    SCIOPERO_DEL.find(normalizza(n.titolo))?.let { m -> giornoVicino(m.groupValues[1].toInt(), MESI.indexOf(m.groupValues[2]) + 1, giornoARoma(n.pubblicata * 1000))?.toString() } ?: n.sciopero

/**
 * Gli scioperi, uno per giorno, come avvisi di tutta la rete: prima del giorno
 * la notizia che lo annuncia, quel giorno l'ultima aggiornata (dice cosa e' chiuso).
 */
fun scioperiDalleNotizie(notizie: List<NotiziaMobilita>, adesso: Long): List<AvvisoServizio> {
    val oggi = giornoARoma(adesso * 1000).toString()
    // le revoche escono di solito come notizie nuove
    val tolte = notizie.filter { it.sciopero != null && scioperoTolto(it.titolo) }.map { giornoTolto(it) to it.aggiornata }
    return notizie.filter { it.sciopero != null && it.sciopero >= oggi }.distinctBy { it.id }.groupBy { it.sciopero!! }.mapNotNull { (giorno, sue) ->
        // la revoca vale se dopo non se ne annuncia un altro
        val revoca = tolte.filter { it.first == giorno }.maxOfOrNull { it.second }
        if (revoca != null && sue.none { !scioperoTolto(it.titolo) && it.pubblicata > revoca }) return@mapNotNull null
        val scelta = if (giorno == oggi) {
            sue.filter { !it.archiviata }.maxByOrNull { it.aggiornata } ?: sue.maxBy { it.aggiornata }
        } else {
            sue.minBy { it.pubblicata }
        }
        AvvisoServizio(
            id = "info-sciopero-$giorno",
            periodi = giorno.split('-').map { it.toInt() }.let { (a, m, g) ->
                listOf(istanteARoma(a, m, g, 0, 0) / 1000 to istanteARoma(a, m, g, 0, 0, giorniDopo = 1) / 1000)
            },
            linee = emptySet(),
            fermate = emptySet(),
            generale = true,
            effetto = 0,
            titolo = mapOf("" to scelta.titolo),
            testo = mapOf("" to scelta.testo),
            url = scelta.url.ifEmpty { null },
            causa = 4,
        )
    }
}

/** Le notizie di Roma Mobilita', tenute in memoria qualche minuto. */
object Infomobilita {
    private const val BASE = "https://romamobilita.it/wp-json/wp/v2/"
    private const val CAMPI = "&_fields=id,date_gmt,modified_gmt,link,title,content,categories"

    /** Le ultime cambiate, anche quelle appena finite: per dire quando il servizio riprende. */
    const val URL_ULTIME = BASE + "infomobilita?per_page=25&orderby=modified" + CAMPI

    /** Quelle che valgono adesso. */
    const val URL_IN_CORSO = BASE + "infomobilita?categories=$OGGI_A_ROMA,$IN_AGENDA&categories_exclude=$ARCHIVIO&per_page=100&orderby=modified" + CAMPI

    /** Gli scioperi annunciati, in primo piano. */
    const val URL_SCIOPERI = BASE + "primo-piano?search=sciopero&per_page=5&orderby=modified" + CAMPI

    private fun memoria(url: String, minuti: Int) = FeedInMemoria(
        validitaMs = minuti * 60_000L,
        tolleranzaMs = 60 * 60_000L,
        scarica = { etag, modificato -> scaricaFeed(url, etag, modificato) },
        decodifica = { leggiNotizieMobilita(it.decodeToString()) },
    )

    private val ultimeInMemoria = memoria(URL_ULTIME, 3)
    private val inCorsoInMemoria = memoria(URL_IN_CORSO, 5)
    private val scioperiInMemoria = memoria(URL_SCIOPERI, 60)

    private var diProva: List<NotiziaMobilita>? = null

    /** Ci sono le notizie finte di [prova]. */
    internal val inProva: Boolean get() = diProva != null

    /**
     * Per le prove su emulatore e simulatore, al posto del sito: [fase] 1, la Metro A
     * ferma e Re di Roma chiusa; 2, tutto ripreso; 0, di nuovo il sito.
     */
    fun prova(fase: Int, adessoMs: Long) {
        fun notizia(id: Long, minutiFa: Int, titolo: String, testo: String) = NotiziaMobilita(
            id, adessoMs / 1000 - 3600, adessoMs / 1000 - minutiFa * 60, titolo, testo, "https://romamobilita.it/infomobilita/oggi-a-roma/",
            archiviata = false, stati = statiDellaNotizia(titolo, testo), chiusura = titolo,
        )
        diProva = when (fase) {
            1 -> listOf(
                notizia(1, 12, "Metro A, stop Battistini-Ottaviano. Bus sostitutivi", "Per un intervento tecnico la circolazione sulla linea A della metropolitana è interrotta tra Battistini e Ottaviano. Atac ha attivato un servizio di bus sostitutivi."),
                notizia(2, 5, "Metro A, chiusa stazione Re di Roma", "Metro A, al momento, la stazione Re di Roma è chiusa al servizio viaggiatori."),
            )
            2 -> listOf(
                notizia(1, 1, "Metro A, circolazione riattivata su intera tratta", "La circolazione sulla Metro A è tornata regolare."),
                notizia(2, 1, "Metro A, riaperta stazione Re di Roma", "Metro A, stazione Re di Roma riaperta al servizio viaggiatori."),
            )
            else -> null
        }
    }

    /** Null se non si leggono (senza rete, o nel browser senza il ponte): non deve fermare nient'altro. */
    private suspend fun leggi(url: String, memoria: FeedInMemoria<NotiziaMobilita>): List<NotiziaMobilita>? {
        diProva?.let { return it }
        if (!Collegamento.http.puoLeggere(url)) return null
        return try {
            memoria.ottieni()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    suspend fun ultime(): List<NotiziaMobilita>? = leggi(URL_ULTIME, ultimeInMemoria)

    suspend fun inCorso(): List<NotiziaMobilita>? = leggi(URL_IN_CORSO, inCorsoInMemoria)

    suspend fun annunciScioperi(): List<NotiziaMobilita>? = leggi(URL_SCIOPERI, scioperiInMemoria)

    // le ricerche dello storico: una per parola, tenute un'ora
    private val ricerche = HashMap<String, FeedInMemoria<NotiziaMobilita>>()

    /** Tutte le notizie con [parola] uscite dopo [dal] ("2026-11-24T00:00:00"), anche quelle in archivio. */
    suspend fun cerca(parola: String, dal: String): List<NotiziaMobilita>? {
        val url = BASE + "infomobilita?search=" + parola + "&after=" + dal + "&per_page=100" + CAMPI
        return leggi(url, ricerche.getOrPut(url) { memoria(url, 60) })
    }

    /** Metro, ferrovie, tram e scioperi come gli altri avvisi. Se il sito e' lento non si aspetta: vuoto. */
    suspend fun avvisi(adesso: Long = adessoMs() / 1000): List<AvvisoServizio> = coroutineScope {
        val scioperi = async { withTimeoutOrNull(ATTESA_MS) { annunciScioperi() }.orEmpty() }
        val valide = ancoraValide(withTimeoutOrNull(ATTESA_MS) { inCorso() }.orEmpty())
        valide.mapNotNull { it.comeAvviso() } + scioperiDalleNotizie(scioperi.await() + valide, adesso)
    }

    /** Le fermate dei bus sospese secondo le notizie (vedi [comeAvvisoFermate]). */
    suspend fun avvisiFermate(): List<AvvisoServizio> =
        withTimeoutOrNull(ATTESA_MS) { inCorso() }.orEmpty().filter { !it.archiviata }.mapNotNull { it.comeAvvisoFermate() }

    private const val ATTESA_MS = 8_000L
}
