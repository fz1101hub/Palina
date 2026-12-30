package it.palinaroma.dati

import kotlinx.datetime.isoDayNumber

/*
 * Di cosa avvisare, scelto nelle Impostazioni e con la campanella sulla
 * schermata di una linea. Valgono su questo dispositivo: su un altro si
 * sceglie di nuovo, cosi' lo stesso avviso non suona dappertutto.
 */

/** Un pezzo della giornata, in minuti dalla mezzanotte; se finisce prima di cominciare passa la mezzanotte. */
data class FasciaAvvisi(val inizio: Int, val fine: Int) {
    operator fun contains(minuti: Int): Boolean = if (inizio <= fine) minuti in inizio until fine else minuti >= inizio || minuti < fine
}

/** Quando far arrivare gli avvisi: i giorni (1 = lunedi') e una o due fasce ("andata" e "ritorno"). */
data class OrariAvvisi(
    val giorni: Set<Int> = setOf(1, 2, 3, 4, 5),
    val fasce: List<FasciaAvvisi> = listOf(FasciaAvvisi(7 * 60, 9 * 60 + 30), FasciaAvvisi(17 * 60, 19 * 60 + 30)),
) {
    /** Nessun giorno, o fasce che finiscono quando cominciano: non arriverebbe niente. */
    val vuoti: Boolean get() = giorni.isEmpty() || fasce.all { it.inizio == it.fine }
}

data class SceltaAvvisi(
    /** Le linee fissate, dei tragitti salvati e dei promemoria, e le fermate preferite. */
    val tue: Boolean = true,
    /** Le linee usate in almeno tre giorni nelle ultime quattro settimane. */
    val frequenti: Boolean = true,
    /** Tutta la metro e le ferrovie urbane, anche quelle che non si usano. */
    val metro: Boolean = false,
    /** Gli scioperi, il giorno prima all'ora [oraScioperi]. */
    val scioperi: Boolean = true,
    /** Cortei, lavori e deviazioni annunciati per il giorno dopo sulle linee scelte, all'ora [oraDomani]. */
    val domani: Boolean = true,
    /** Da che ora del giorno prima, in minuti dalla mezzanotte. */
    val oraScioperi: Int = 17 * 60,
    val oraDomani: Int = 18 * 60,
    /** Solo in certi orari ([orari]): fuori, le chiusure e le deviazioni aspettano. */
    val soloOrari: Boolean = false,
    val orari: OrariAvvisi = OrariAvvisi(),
    /** La campanella di una linea: accesa (sempre) o spenta (mai), qualunque cosa dicano le altre scelte. */
    val linee: Map<String, Boolean> = emptyMap(),
) {
    /** C'e' qualcosa da controllare in sottofondo. */
    val attiva: Boolean get() = tue || frequenti || metro || scioperi || linee.values.any { it }

    /** Adesso si puo' avvisare (gli scioperi e gli avvisi per domani hanno la loro ora). */
    fun inOrario(ms: Long): Boolean {
        if (!soloOrari) return true
        val minuti = minutiDelGiornoARoma(ms)
        val oggi = giornoARoma(ms).dayOfWeek.isoDayNumber
        // dopo mezzanotte vale la fascia cominciata la sera prima
        return orari.fasce.any { f -> minuti in f && (if (f.inizio > f.fine && minuti < f.fine) (oggi + 5) % 7 + 1 else oggi) in orari.giorni }
    }
}

object CodificaSceltaAvvisi {
    fun scrivi(s: SceltaAvvisi): String = ScriviJson.testo(
        mapOf("tue" to s.tue, "frequenti" to s.frequenti, "metro" to s.metro, "scioperi" to s.scioperi, "domani" to s.domani, "linee" to s.linee,
            "oraScioperi" to s.oraScioperi, "oraDomani" to s.oraDomani,
            "soloOrari" to s.soloOrari, "giorni" to s.orari.giorni.sorted(), "fasce" to s.orari.fasce.map { listOf(it.inizio, it.fine) },
        ),
    )

    /**
     * [avvisiLinee] e' l'unico interruttore delle versioni fino alla 0.33: chi lo
     * aveva spento non si ritrova altri avvisi accesi.
     */
    fun leggi(json: String?, avvisiLinee: Boolean): SceltaAvvisi {
        val m = json?.takeIf { it.isNotBlank() }?.let { runCatching { Json.leggi(it) }.getOrNull() }.comeOggetto()
        fun vero(chiave: String, altrimenti: Boolean) = m[chiave] as? Boolean ?: altrimenti
        fun ora(chiave: String, altrimenti: Int) = m.numero(chiave)?.toInt()?.takeIf { it in 0..1439 } ?: altrimenti
        return SceltaAvvisi(
            tue = vero("tue", avvisiLinee),
            frequenti = vero("frequenti", avvisiLinee),
            metro = vero("metro", false),
            scioperi = vero("scioperi", avvisiLinee),
            domani = vero("domani", avvisiLinee),
            oraScioperi = ora("oraScioperi", SceltaAvvisi().oraScioperi),
            oraDomani = ora("oraDomani", SceltaAvvisi().oraDomani),
            soloOrari = vero("soloOrari", false),
            orari = OrariAvvisi(
                giorni = (m["giorni"] as? List<*>)?.mapNotNull { (it as? Number)?.toInt() }?.filter { it in 1..7 }?.toSet() ?: OrariAvvisi().giorni,
                fasce = (m["fasce"] as? List<*>)?.mapNotNull { f ->
                    val (a, b) = (f as? List<*>)?.mapNotNull { (it as? Number)?.toInt() }?.takeIf { it.size == 2 } ?: return@mapNotNull null
                    FasciaAvvisi(a.coerceIn(0, 1439), b.coerceIn(0, 1439))
                }?.takeIf { it.isNotEmpty() } ?: OrariAvvisi().fasce,
            ),
            linee = m["linee"].comeOggetto().mapNotNull { (id, v) -> (v as? Boolean)?.let { id to it } }.toMap(),
        )
    }
}

/** Una voce delle Impostazioni. */
data class VoceAvvisi(val chiave: String, val titolo: String, val testo: String, val accesa: Boolean, /** A che ora arriva (minuti dalla mezzanotte), se si sceglie; -1: quando succede. */ val ora: Int = -1)

/** Gli interruttori delle Impostazioni, nell'ordine in cui si mostrano. */
fun vociAvvisi(s: SceltaAvvisi): List<VoceAvvisi> = listOf(
    VoceAvvisi(
        "tue", tx("Le tue linee e fermate"),
        tx("Chiusure, deviazioni e lavori sulle linee fissate, dei tragitti salvati e dei promemoria, e sulle fermate preferite."), s.tue,
    ),
    VoceAvvisi(
        "frequenti", tx("Le linee che usi spesso"),
        tx("Quelle che apri, segui o prendi in almeno tre giorni in quattro settimane. Palina se lo ricorda solo su questo dispositivo."), s.frequenti,
    ),
    VoceAvvisi(
        "metro", tx("Tutta la metro e le ferrovie"),
        tx("Linee interrotte e stazioni chiuse di Metro A, B, B1 e C, Metromare, Roma Nord, Termini-Centocelle e FL, anche se non le usi; e quando il servizio riprende."), s.metro,
    ),
    VoceAvvisi("scioperi", tx("Scioperi"), tx("Il giorno prima, con le fasce garantite."), s.scioperi, s.oraScioperi),
    VoceAvvisi(
        "domani", tx("Avvisi per domani"),
        tx("Il giorno prima: cortei, lavori e deviazioni già annunciati sulle linee scelte qui sopra."), s.domani, s.oraDomani,
    ),
)

/** L'interruttore degli orari, sotto gli altri. */
fun voceOrariAvvisi(s: SceltaAvvisi): VoceAvvisi = VoceAvvisi(
    "orari", tx("Solo in certi orari"),
    if (s.soloOrari && s.orari.vuoti) {
        tx("Così non arriva nessun avviso: scegli almeno un giorno e una fascia.")
    } else if (s.soloOrari) {
        tx("Fuori orario gli avvisi aspettano: se all'inizio della fascia la linea è ancora ferma, lo sai allora. Scioperi e avvisi per domani arrivano comunque, alla loro ora.")
    } else {
        tx("Per esempio nei giorni feriali, quando vai al lavoro e quando torni.")
    },
    s.soloOrari,
)

/** "Andata", "Ritorno": le due fasce. */
fun nomeFasciaAvvisi(indice: Int): String = if (indice == 0) tx("Andata") else tx("Ritorno")

fun SceltaAvvisi.conGiorno(giorno: Int, acceso: Boolean): SceltaAvvisi =
    copy(orari = orari.copy(giorni = if (acceso) orari.giorni + giorno else orari.giorni - giorno))

fun SceltaAvvisi.conFascia(indice: Int, inizio: Int, fine: Int): SceltaAvvisi =
    copy(orari = orari.copy(fasce = orari.fasce.mapIndexed { i, f -> if (i == indice) FasciaAvvisi(inizio, fine) else f }))

/** I giorni scelti, come elenco (iPhone). */
fun giorniAvvisi(s: SceltaAvvisi): List<Int> = s.orari.giorni.sorted()

fun SceltaAvvisi.conVoce(chiave: String, accesa: Boolean): SceltaAvvisi = when (chiave) {
    "tue" -> copy(tue = accesa)
    "frequenti" -> copy(frequenti = accesa)
    "metro" -> copy(metro = accesa)
    "scioperi" -> copy(scioperi = accesa)
    "domani" -> copy(domani = accesa)
    "orari" -> copy(soloOrari = accesa)
    else -> this
}

/** L'ora di una voce ([VoceAvvisi.ora]), in minuti dalla mezzanotte. */
fun SceltaAvvisi.conOra(chiave: String, minuti: Int): SceltaAvvisi = when (chiave) {
    "scioperi" -> copy(oraScioperi = minuti.coerceIn(0, 1439))
    "domani" -> copy(oraDomani = minuti.coerceIn(0, 1439))
    else -> this
}

/** Le ore scelte per gli scioperi e gli avvisi per domani (quelli accesi), dei giorni intorno a [ms]. */
private fun oreScelte(s: SceltaAvvisi, ms: Long, giorni: IntRange): List<Long> {
    val oggi = giornoARoma(ms)
    return listOfNotNull(s.oraScioperi.takeIf { s.scioperi }, s.oraDomani.takeIf { s.domani }).distinct()
        .flatMap { m -> giorni.map { secondiARoma(oggi, m / 60, m % 60, giorniDopo = it) * 1000 } }.sorted()
}

/** La prossima ora in cui guardare scioperi e avvisi per domani, dopo [ms]; null se sono spenti. */
fun prossimaOraAvvisi(s: SceltaAvvisi, ms: Long): Long? = oreScelte(s, ms, 0..1).firstOrNull { it > ms }

/** L'ultima passata, fino a [ms] compreso. */
fun ultimaOraAvvisi(s: SceltaAvvisi, ms: Long): Long? = oreScelte(s, ms, -1..0).lastOrNull { it <= ms }

/** Le linee e le fermate da controllare: quelle delle scelte accese, piu' le campanelle accese, meno quelle spente. */
fun lineeConAvvisi(s: SceltaAvvisi, tue: LeTueLinee, frequenti: Set<String>): LeTueLinee {
    val linee = HashSet<String>()
    if (s.tue) linee += tue.linee
    if (s.frequenti) linee += frequenti
    if (s.metro) linee += LineeFerro.TUTTE
    s.linee.forEach { (id, accesa) -> if (accesa) linee += id else linee -= id }
    return LeTueLinee(linee, if (s.tue) tue.fermate else emptySet())
}

// --- la campanella sulla schermata di una linea

/** La campanella di una linea: [accesa] se arrivano gli avvisi. */
data class Campanella(val accesa: Boolean, val etichetta: String, val messaggio: String)

/** Null per le linee di cui non ci sono avvisi (bus Cotral, treni Trenitalia). [attive]: le linee di [lineeConAvvisi]. */
fun campanella(lineaId: String, attive: Set<String>, orario: Orario?): Campanella? {
    if (!conAvvisi(lineaId)) return null
    val accesa = lineaId in attive
    val nome = nomeLineaPerTe(lineaId, orario).let { if (it.firstOrNull()?.isDigit() == true || it.length <= 3) tx("linea {0}", it) else it }
    return Campanella(
        accesa,
        if (accesa) tx("Avvisi accesi: {0}", nome) else tx("Avvisi spenti: {0}", nome),
        // quello che si dice dopo averla toccata: cambia rispetto ad adesso
        if (accesa) tx("Niente più avvisi: {0}.", nome) else tx("Ti avviso se ci sono chiusure, deviazioni o lavori: {0}.", nome),
    )
}

/** La campanella toccata. Spegnendo la Metro B tace anche la B1: le notizie sulla "Metro B" valgono per tutte e due. */
fun SceltaAvvisi.conCampanella(lineaId: String, accesa: Boolean): SceltaAvvisi =
    copy(linee = (if (lineaId == "MEB") linee - "MEB1" else linee) + (lineaId to accesa) + (if (lineaId == "MEB" && !accesa) mapOf("MEB1" to false) else emptyMap()))

/** "Adesso: 64, 70, Metro A", per le Impostazioni; null se non c'e' nessuna linea. Con tutta la metro si elencano solo le altre. */
fun testoLineeConAvvisi(s: SceltaAvvisi, tue: LeTueLinee, frequenti: Set<String>, orario: Orario?): String? {
    val linee = lineeConAvvisi(s.copy(metro = false), tue, frequenti).linee
    val nomi = linee.map { nomeLineaPerTe(it, orario) }.distinct().sortedWith(compareBy({ it.firstOrNull()?.isDigit() != true }, { it.length }, { it }))
    if (nomi.isEmpty()) return null
    val mostrati = nomi.take(12).joinToString(", ") + if (nomi.size > 12) "…" else ""
    return tx("Adesso: {0}. Con la campanella nella schermata di una linea la aggiungi o la togli.", mostrati)
}

/** Sotto gli interruttori: quando arrivano. */
fun testoQuandoArrivano(android: Boolean): String =
    if (android) {
        tx("Palina guarda gli avvisi di Roma Mobilità circa ogni quarto d'ora; se non apri l'app da giorni, Android può farla aspettare di più.")
    } else {
        tx("Palina guarda gli avvisi di Roma Mobilità quando la apri e, da chiusa, quando l'iPhone lo permette: un avviso può arrivare in ritardo.")
    }

// --- le linee usate spesso

/** Quanti giorni diversi servono, nelle quattro settimane che si ricordano. */
private const val GIORNI_FREQUENTE = 3
private const val LINEE_FREQUENTI = 12

/** Le linee di cui vale la pena ricordarsi l'uso: quelle con gli avvisi. */
fun conUsoLinee(storico: Map<String, List<Long>>, linee: Collection<String>, adessoMs: Long): Map<String, List<Long>> =
    linee.filter { conAvvisi(it) }.distinct().fold(storico) { s, id -> conApertura(s, id, adessoMs) }

/** Come [conUsoLinee], sul testo salvato (iPhone). */
fun conUsoLineeTesto(testo: String?, linee: List<String>, adessoMs: Long): String =
    CodificaAbitudini.scrivi(conUsoLinee(CodificaAbitudini.leggi(testo), linee, adessoMs))

/** Le linee usate in almeno tre giorni diversi delle ultime quattro settimane, le piu' usate prima. */
fun lineeFrequenti(storico: Map<String, List<Long>>, adessoMs: Long): Set<String> {
    val limite = adessoMs / 1000 - 28 * 86_400L
    return storico.mapValues { (_, volte) -> volte.filter { it >= limite }.map { giornoARoma(it * 1000) }.toSet().size }
        .filterValues { it >= GIORNI_FREQUENTE }.entries.sortedByDescending { it.value }.take(LINEE_FREQUENTI).map { it.key }.toSet()
}

/** Come [lineeFrequenti], sul testo salvato (iPhone). */
fun lineeFrequentiTesto(testo: String?, adessoMs: Long): Set<String> = lineeFrequenti(CodificaAbitudini.leggi(testo), adessoMs)

/**
 * Le linee "usate" aprendo una fermata: solo se ce ne passano una o due (una
 * stazione della metro). Con dieci bus alla stessa fermata non si sa quale.
 */
fun lineeUsateAprendo(orario: Orario, fermataId: String): List<String> =
    orario.lineeAllaFermata(fermataId).map { it.linea.id }.distinct().takeIf { it.size in 1..2 }.orEmpty()

/** Le linee dell'app di un tragitto scelto (aperto o seguito). */
fun lineeUsateNelTragitto(orario: Orario?, t: Tragitto): List<String> = t.mezzi.mapNotNull { lineaAppDelTratto(it, orario) }.distinct()
