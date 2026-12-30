package it.palinaroma.dati

/*
 * "Cosa c'e' di nuovo": dopo un aggiornamento, una volta sola, le novita' con un pulsante per
 * provarle subito. E il primo avvio: tre passi per chi installa Palina per la prima volta.
 */

/** [versione]: il numero di build in cui e' arrivata. [prova]: cosa apre "Provala" (vedi le richieste delle app), vuoto se non c'e' niente da aprire. */
data class Novita(val versione: Int, val segno: String, val titolo: String, val testo: String, val prova: String)

object TestiNovita {
    val TITOLO: String get() = tx("Cosa c'è di nuovo")
    val PROVA: String get() = tx("Provala")
    val AVANTI: String get() = tx("Ho capito")
    val DOVE: String get() = tx("La ritrovi nelle Impostazioni, in «{0}».", SezioniImpostazioni.titolo(SezioniImpostazioni.DATI))
    val PRIMA: String get() = tx("E dalle versioni di prima")
}

/** Tutte le novita', dalla piu' recente. */
fun novita(): List<Novita> {
    val iphone = Collegamento.sistema == Sistema.IOS
    return listOf(
        Novita(41, "🏠", tx("La Home come vuoi tu"), tx("Scegli quali pulsanti stanno in cima e in che ordine. Gli altri li trovi in «Altro»."), "impostazioni:aspetto:pulsanti-home"),
        Novita(41, "🚶", TestiSuggerimenti.A_PIEDI, tx("Alla fermata Palina ti dice se a due passi c'è una linea che arriva prima, o se il prossimo mezzo è più vuoto."), "impostazioni:viaggio:suggerimenti"),
        Novita(41, "⏱", tx("I cambi stretti"), tx("Nei tragitti, un segno sui cambi che un ritardo può farti perdere, e quando passa la corsa dopo."), "tragitto"),
        Novita(41, "🗓", TestiSettimana.TITOLO, tx("Scioperi, chiusure e lavori sulle tue linee nei prossimi sette giorni. Se vuoi arriva da sola, la domenica sera."), "settimana"),
        Novita(41, "🚆", tx("Il tuo treno a colpo d'occhio"), tx("Un widget, e l'orologio, dicono se è in orario senza aprire l'app."), "impostazioni:notifiche:treno"),
        Novita(41, "⌚️", tx("«Portami a casa» dal polso"), tx("Dall'orologio: la strada per casa da dove sei, e una vibrazione a ogni passo."), ""),
        Novita(40, "🚇", TestiMappaRete.TITOLO, tx("Metro, treni e tram in un solo disegno: tocca una stazione per i tempi. Tratteggiato quello che oggi è fermo."), "rete"),
        Novita(40, "🚆", TestiMioTreno.TITOLO, tx("Il treno che prendi ogni giorno: Palina ti avvisa prima di uscire se è in ritardo, soppresso o cambia binario."), "impostazioni:notifiche:treno"),
        Novita(40, "🏛", TestiDaVedere.TITOLO, TestiDaVedere.SPIEGAZIONE, "vedere"),
        Novita(40, "🎟", TestiConto.TITOLO, tx("Biglietti, mensile o annuale: quanto spendi con i viaggi che fai."), "conviene"),
        Novita(40, "🏪", TestiPunti.DOVE_BIGLIETTI, tx("Macchinette, tabaccai ed edicole vicino a te, anche senza rete."), "acqua:biglietti"),
        Novita(40, "🕐", tx("Il momento giusto, l'uscita giusta"), tx("Nei tragitti: quanto dura lo stesso viaggio partendo prima o dopo, e su quale strada uscire dalla metro."), "tragitto"),
        Novita(
            40, "🗣", tx("«Portami a casa» a voce"),
            if (iphone) tx("Di' a Siri «Portami a casa con Palina». C'è anche tenendo premuta l'icona.") else tx("Tocca il microfono nella ricerca e di' «Portami a casa», «Quanto manca a Lavoro» o dove vuoi andare."), "",
        ),
        Novita(39, "🎧", tx("La guida a voce"), tx("Durante «Guidami», con le cuffie, Palina ti dice quando uscire, cosa prendere e dove scendere. Si spegne quando vuoi."), "impostazioni:viaggio:voce"),
        Novita(39, "🗺", tx("Fin dove arrivo"), tx("La mappa di dove arrivi in 15, 30 e 45 minuti con i mezzi, da te o da un punto qualsiasi."), "raggio"),
        Novita(39, "📷", tx("Inquadra la palina"), tx("Punta la fotocamera sul numero della fermata: i tempi si aprono da soli."), "inquadra"),
        Novita(39, "🚕", tx("Taxi"), tx("Il posteggio più vicino, su una mappa, e il numero unico da chiamare."), "acqua:taxi"),
        // "Arrivo dal vivo" si annuncia quando il server che gli serve e' acceso (ponte.json nella release)
        Novita(39, "🔔", tx("Avvisi ricevuti"), tx("Hai chiuso una notifica senza leggerla? Le ultime due settimane sono qui."), "storico"),
        Novita(39, "⚡️", TestiPulsanti.TITOLO, TestiPulsanti.breve(iphone), "impostazioni:aspetto:pulsanti"),
        Novita(39, "🔎", tx("Impostazioni in ordine"), tx("Divise per argomento, con la ricerca: scrivi «sciopero» o «casa» e ci arrivi."), "impostazioni"),
        Novita(38, "☀️", tx("Il buongiorno"), tx("Al mattino una notifica dice se il tuo tragitto è regolare, quando uscire, se piove e se c'è sciopero. L'ora la scegli tu."), "impostazioni:notifiche:buongiorno"),
        Novita(38, "⏰", tx("Svegliami alla fermata"), tx("Una vera sveglia prima di scendere, se ti addormenti."), "impostazioni:viaggio:svegliami"),
        Novita(38, "🚗", tx("ZTL"), tx("Quali sono attive adesso, dove sono, e le domeniche ecologiche."), "ztl"),
        Novita(38, "💧", tx("Nasoni e bagni"), tx("I più vicini, anche senza rete."), "acqua"),
        Novita(37, "🧭", tx("Guidami"), tx("Il viaggio passo passo, cambi compresi, e un altro percorso se perdi una coincidenza. Parte da un tragitto."), "tragitto"),
        Novita(37, "🚌", tx("La mappa dal vivo"), tx("I bus e i tram che si muovono intorno a te."), "mappa"),
        Novita(37, "✈️", tx("Ho un volo"), tx("A che ora uscire per Fiumicino o Ciampino."), "volo"),
        Novita(37, "🤝", tx("Dove ci vediamo"), tx("Una fermata comoda per due persone che partono da posti diversi."), "incontro"),
        Novita(36, "🌙", tx("L'ultimo mezzo per casa"), tx("La sera ti avvisa quando uscire, prima che restino solo i notturni."), "impostazioni:notifiche:ultimo-mezzo"),
        Novita(35, "🚧", tx("Gli avvisi sulle tue linee"), tx("Metro ferma, deviazioni e scioperi, solo per le linee che usi."), "impostazioni:notifiche:avvisi"),
    )
}

/** "Portami a casa" e "Fermata piu' vicina" fuori dall'app: impostazioni rapide di Android, Centro di Controllo di iOS. */
object TestiPulsanti {
    val TITOLO: String get() = tx("Pulsanti rapidi")
    val A_CASA: String get() = TestiSemplice.A_CASA
    val VICINA: String get() = tx("Fermata più vicina")
    fun breve(iphone: Boolean): String =
        if (iphone) tx("«Portami a casa» e «Fermata più vicina» nel Centro di Controllo.") else tx("«Portami a casa» e «Fermata più vicina» nella tendina delle impostazioni rapide.")
    fun spiegazione(iphone: Boolean): String =
        if (iphone) tx("«Portami a casa» e «Fermata più vicina» nel Centro di Controllo: aprilo, tocca + in alto, poi «Aggiungi un controllo» e cerca Palina. Da iOS 18.")
        else tx("«Portami a casa» e «Fermata più vicina» nella tendina delle impostazioni rapide: abbassala, tocca la matita e trascina i pulsanti di Palina.")
    fun aggiungi(nome: String): String = tx("Aggiungi «{0}»", nome)
}

/** Cosa mostrare aprendo Palina. */
enum class AllAvvio { NIENTE, PRIMO_AVVIO, NOVITA }

/**
 * [vistaFino]: il numero di build delle ultime novita' viste (0: mai). [nuova]: l'app e' stata appena
 * installata, non aggiornata (se non si sa: vero). [conDati]: ci sono gia' preferite, tragitti o scelte
 * (l'app di prima, o dati rimessi da una copia): allora non e' la prima volta.
 */
fun allAvvio(vistaFino: Int, attuale: Int, nuova: Boolean, conDati: Boolean): AllAvvio = when {
    vistaFino >= attuale -> AllAvvio.NIENTE
    vistaFino == 0 && nuova && !conDati -> AllAvvio.PRIMO_AVVIO
    novitaDopo(vistaFino).isEmpty() -> AllAvvio.NIENTE
    else -> AllAvvio.NOVITA
}

/** Le novita' dopo la build [vista]; chi arriva da una versione che non lo ricordava (fino alla 0.33) le vede tutte. */
fun novitaDopo(vista: Int): List<Novita> = novita().filter { it.versione > vista }

/** Quelle dell'ultima versione e quelle di prima, per le due parti della schermata. */
fun novitaRecenti(elenco: List<Novita>): List<Novita> = elenco.filter { n -> n.versione == elenco.maxOf { it.versione } }

fun novitaPrecedenti(elenco: List<Novita>): List<Novita> = elenco.filter { n -> n.versione < elenco.maxOf { it.versione } }

/** Il primo avvio: tre passi, tutti da saltare se si vuole. */
object TestiPrimoAvvio {
    val TITOLO: String get() = tx("Benvenuto in Palina Roma")
    val SOTTO: String get() = tx("Tre cose e sei pronto. Puoi saltarle e farle dopo.")
    fun passo(n: Int): String = tx("{0} di {1}", n, 3)
    val AVANTI: String get() = tx("Avanti")
    val SALTA: String get() = tx("Salta")
    val SALTA_TUTTO: String get() = tx("Salta tutto")
    val FINE: String get() = tx("Comincia")
    val RIVEDI: String get() = tx("Rifai la configurazione iniziale")

    val POSTI: String get() = tx("Casa e lavoro")
    val POSTI_NOTA: String get() = tx("Li trovi pronti in Home, con le partenze già calcolate. Restano nel telefono.")
    val CASA: String get() = tx("Casa")
    val LAVORO: String get() = tx("Lavoro o scuola")
    val SCEGLI: String get() = tx("Scegli")

    val NOTIFICHE: String get() = tx("Le notifiche che vuoi")
    val NOTIFICHE_NOTA: String get() = tx("Si cambiano quando vuoi nelle Impostazioni.")
    val CONSENTI: String get() = tx("Consenti le notifiche")

    val POSIZIONE: String get() = tx("La tua posizione")
    val POSIZIONE_NOTA: String get() = tx("Serve per le fermate vicine e per i tragitti da dove sei. Resta sul telefono: va a Transitous solo per calcolare i percorsi che partono da lì, anche ad app chiusa per quelli che hai salvato e per il buongiorno, il volo e gli appuntamenti.")
    val USA_POSIZIONE: String get() = tx("Usa la mia posizione")
    val POSIZIONE_FATTA: String get() = tx("La posizione è attiva.")
    val NOTIFICHE_FATTE: String get() = tx("Le notifiche sono attive.")
}

/** Un interruttore del secondo passo. */
data class SceltaIniziale(val codice: String, val titolo: String, val testo: String)

/** Le notifiche proposte al primo avvio; l'ultimo mezzo solo se si e' scelta la casa. */
fun notificheIniziali(conCasa: Boolean): List<SceltaIniziale> = listOfNotNull(
    SceltaIniziale("avvisi", tx("Metro ferma, deviazioni e scioperi"), tx("Solo sulle linee che usi.")),
    SceltaIniziale("buongiorno", tx("Il buongiorno"), tx("Alle 7:15, nei giorni feriali: se il tuo tragitto è regolare, la pioggia, gli scioperi.")),
    if (conCasa) SceltaIniziale("ultimo-mezzo", TestiUltimoMezzo.TITOLO, tx("La sera ti avvisa quando uscire, prima che restino solo i notturni.")) else null,
)

/** Un tragitto da salvare alla fine del primo avvio. */
data class TragittoIniziale(val da: Luogo, val a: Luogo, val nome: String)

/**
 * I tragitti da salvare con casa e lavoro, nell'ordine in cui salvarli (l'ultimo finisce in cima:
 * l'andata, che serve al buongiorno); con uno solo dei due, "da qui".
 */
fun tragittiIniziali(casa: Luogo?, lavoro: Luogo?): List<TragittoIniziale> {
    val c = TestiPrimoAvvio.CASA
    val l = tx("Lavoro")
    return when {
        casa != null && lavoro != null -> listOf(TragittoIniziale(lavoro, casa, "$l → $c"), TragittoIniziale(casa, lavoro, "$c → $l"))
        casa != null -> listOf(TragittoIniziale(Luogo.posizione(), casa, c))
        lavoro != null -> listOf(TragittoIniziale(Luogo.posizione(), lavoro, l))
        else -> emptyList()
    }
}
