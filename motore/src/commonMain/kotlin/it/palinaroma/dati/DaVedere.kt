package it.palinaroma.dati

import it.palinaroma.ponte.minutiAPiedi

/*
 * "Roma da vedere": i luoghi piu' visitati con due righe su cosa sono e la fermata piu' comoda. I testi
 * sono di Palina, le posizioni di OpenStreetMap. Orari e prezzi dei musei non ci sono: cambiano spesso.
 */

/** [tipo]: "antica" (la Roma antica), "piazza", "museo", "chiesa", "parco" (parchi e panorami), "quartiere". */
data class LuogoDaVedere(val id: String, val tipo: String, val nome: String, val testo: String, val lat: Double, val lon: Double) {
    fun luogo(): Luogo = Luogo(nome, "Roma", lat, lon, TipoLuogo.LUOGO)
}

/** La fermata piu' comoda per un luogo. */
data class FermataComoda(
    val fermataId: String,
    /** "Metro A · Ottaviano", "Bus 64, 40, 62 · Argentina". */
    val testo: String,
    /** "8 min a piedi". */
    val aPiedi: String,
    val metro: Boolean,
)

object TestiDaVedere {
    val TITOLO: String get() = tx("Roma da vedere")
    val SPIEGAZIONE: String get() = tx("I luoghi più visitati e la fermata più comoda per arrivarci.")
    val PORTAMI: String get() = tx("Portami lì")
    val FONTE: String get() = tx("Testi di Palina, posizioni di OpenStreetMap. Orari e biglietti cambiano: controllali sul sito del luogo.")
    val TUTTI: String get() = tx("Tutti")

    fun tipo(t: String): String = when (t) {
        "antica" -> tx("Roma antica")
        "piazza" -> tx("Piazze e fontane")
        "museo" -> tx("Musei")
        "chiesa" -> tx("Chiese")
        "parco" -> tx("Parchi e panorami")
        else -> tx("Quartieri")
    }
}

object DaVedere {
    val TIPI = listOf("antica", "piazza", "chiesa", "museo", "parco", "quartiere")

    /** I luoghi, dal piu' visitato. */
    fun luoghi(): List<LuogoDaVedere> = listOf(
        LuogoDaVedere("colosseo", "antica", tx("Colosseo"), tx("L'anfiteatro più grande del mondo antico, finito nell'80 d.C.: poteva ospitare decine di migliaia di persone. Conviene prenotare."), 41.89026, 12.49238),
        LuogoDaVedere("sanpietro", "chiesa", tx("Basilica di San Pietro"), tx("La chiesa più grande del mondo, con la cupola di Michelangelo e la Pietà. Si entra dai controlli nella piazza del Bernini."), 41.90224, 12.45736),
        LuogoDaVedere("trevi", "piazza", tx("Fontana di Trevi"), tx("La fontana barocca più grande di Roma, del 1762. Chi lancia una moneta, si dice, tornerà. La mattina presto c'è meno gente."), 41.90098, 12.48328),
        LuogoDaVedere("pantheon", "antica", tx("Pantheon"), tx("Il tempio romano meglio conservato, con una cupola aperta al centro: quando piove, piove anche dentro."), 41.89862, 12.47683),
        LuogoDaVedere("vaticani", "museo", tx("Musei Vaticani"), tx("Chilometri di sale fino alla Cappella Sistina. L'ingresso è sulle mura, non da piazza San Pietro. Conviene prenotare."), 41.90652, 12.45360),
        LuogoDaVedere("spagna", "piazza", tx("Piazza di Spagna"), tx("La scalinata di Trinità dei Monti e la fontana della Barcaccia, tra le vie dello shopping."), 41.90575, 12.48212),
        LuogoDaVedere("foro", "antica", tx("Foro Romano"), tx("Il centro della vita pubblica dell'antica Roma: templi, archi e la via Sacra, accanto al Palatino."), 41.89164, 12.48673),
        LuogoDaVedere("navona", "piazza", tx("Piazza Navona"), tx("Ha la forma dello stadio di Domiziano che c'è sotto. Al centro la fontana dei Quattro Fiumi del Bernini."), 41.89893, 12.47312),
        LuogoDaVedere("castello", "museo", tx("Castel Sant'Angelo"), tx("Nato come tomba dell'imperatore Adriano, poi fortezza dei papi. Dalla terrazza si vede tutto il centro."), 41.90312, 12.46634),
        LuogoDaVedere("vittoriano", "piazza", tx("Piazza Venezia e Vittoriano"), tx("Il grande monumento bianco con la tomba del Milite Ignoto. Dalle terrazze si vedono i Fori."), 41.89469, 12.48307),
        LuogoDaVedere("campidoglio", "museo", tx("Musei Capitolini"), tx("Sulla piazza disegnata da Michelangelo: la Lupa, il Marco Aurelio e un affaccio sul Foro Romano."), 41.89267, 12.48220),
        LuogoDaVedere("popolo", "piazza", tx("Piazza del Popolo"), tx("L'obelisco, le chiese gemelle e la salita al Pincio, uno dei tramonti più belli di Roma."), 41.91075, 12.47636),
        LuogoDaVedere("borghese", "museo", tx("Galleria Borghese"), tx("Le sculture del Bernini e i quadri di Caravaggio, nel parco di Villa Borghese. Si entra solo con la prenotazione."), 41.91411, 12.49211),
        LuogoDaVedere("trastevere", "quartiere", tx("Trastevere"), tx("Vicoli, trattorie e la basilica di Santa Maria con i suoi mosaici del Duecento. Vivo soprattutto la sera."), 41.88942, 12.46950),
        LuogoDaVedere("campofiori", "piazza", tx("Campo de' Fiori"), tx("La mattina il mercato, la sera i locali. Al centro la statua di Giordano Bruno."), 41.89558, 12.47216),
        LuogoDaVedere("verita", "antica", tx("Bocca della Verità"), tx("Il mascherone di pietra che, secondo la leggenda, morde la mano ai bugiardi. È nel portico di Santa Maria in Cosmedin."), 41.88826, 12.48154),
        LuogoDaVedere("circo", "antica", tx("Circo Massimo"), tx("Qui correvano le bighe. Oggi è un grande prato sotto il Palatino, usato anche per i concerti."), 41.88616, 12.48531),
        LuogoDaVedere("caracalla", "antica", tx("Terme di Caracalla"), tx("Le rovine altissime di uno dei più grandi stabilimenti termali dell'antica Roma."), 41.87883, 12.49247),
        LuogoDaVedere("maggiore", "chiesa", tx("Santa Maria Maggiore"), tx("Una delle quattro basiliche papali, con i mosaici del quinto secolo. È a pochi passi da Termini."), 41.89763, 12.49847),
        LuogoDaVedere("laterano", "chiesa", tx("San Giovanni in Laterano"), tx("La cattedrale di Roma. Di fronte c'è la Scala Santa."), 41.88585, 12.50559),
        LuogoDaVedere("clemente", "chiesa", tx("San Clemente"), tx("Tre edifici uno sopra l'altro: sotto la basilica una chiesa più antica, e sotto ancora un tempio di Mitra."), 41.88931, 12.49747),
        LuogoDaVedere("gianicolo", "parco", tx("Gianicolo"), tx("La terrazza con la vista più ampia sul centro. A mezzogiorno spara il cannone."), 41.89142, 12.46078),
        LuogoDaVedere("aranci", "parco", tx("Giardino degli Aranci"), tx("Un balcone sul Tevere e su San Pietro, sull'Aventino. Poco più in là c'è il buco della serratura con la cupola."), 41.88493, 12.48045),
        LuogoDaVedere("piramide", "antica", tx("Piramide Cestia"), tx("Una vera piramide, tomba di un magistrato romano, costruita in meno di un anno poco prima di Cristo."), 41.87645, 12.48085),
        LuogoDaVedere("sanpaolo", "chiesa", tx("San Paolo fuori le Mura"), tx("La seconda chiesa di Roma per grandezza, con i ritratti di tutti i papi e un chiostro del Duecento."), 41.85870, 12.47678),
        LuogoDaVedere("arapacis", "museo", tx("Ara Pacis"), tx("L'altare che Augusto dedicò alla pace, nel 9 a.C., dentro un edificio moderno di Richard Meier."), 41.90614, 12.47546),
        LuogoDaVedere("maxxi", "museo", tx("MAXXI"), tx("Il museo delle arti del ventunesimo secolo, nell'edificio di Zaha Hadid."), 41.92882, 12.46667),
        LuogoDaVedere("montemartini", "museo", tx("Centrale Montemartini"), tx("Statue antiche in mezzo alle macchine di una vecchia centrale elettrica. Di solito c'è poca gente."), 41.86655, 12.47801),
        LuogoDaVedere("coppede", "quartiere", tx("Quartiere Coppedè"), tx("Un angolo di palazzi fiabeschi degli anni Venti, tra torri, archi e una fontana con le rane."), 41.91836, 12.50219),
        LuogoDaVedere("appia", "antica", tx("Appia Antica"), tx("La strada romana più famosa, con le catacombe e la tomba di Cecilia Metella. La domenica si gira bene a piedi e in bici."), 41.85593, 12.51580),
        LuogoDaVedere("acquedotti", "parco", tx("Parco degli Acquedotti"), tx("Un prato immenso attraversato dagli acquedotti romani, a sud-est della città. La domenica è pieno di romani."), 41.85062, 12.56074),
        LuogoDaVedere("eur", "quartiere", tx("Palazzo della Civiltà Italiana"), tx("Il «Colosseo quadrato» dell'EUR, con i suoi 216 archi: il simbolo della Roma del Novecento."), 41.83671, 12.46512),
        LuogoDaVedere("ostia", "antica", tx("Ostia Antica"), tx("Il porto dell'antica Roma: strade, case, un teatro e le terme. Ci si arriva con la Metromare."), 41.75832, 12.29774),
    )

    fun luogo(id: String): LuogoDaVedere? = luoghi().firstOrNull { it.id == id }

    /** Dal piu' vicino a [qui], o nell'ordine di [luoghi] se la posizione non si sa. */
    fun elenco(tipo: String?, qui: Punto?): List<LuogoDaVedere> {
        val scelti = luoghi().filter { tipo == null || it.tipo == tipo }
        return if (qui == null || qui.lat.isNaN()) scelti else scelti.sortedBy { metriVicini(qui.lat, qui.lon, it.lat, it.lon) }
    }

    /** Fin dove la metro vale piu' di un bus sotto casa. */
    private const val METRO = 850.0
    private const val ALTRE = 560.0

    /** Nei parchi si cammina di piu': vale anche una metro lontana. */
    private const val METRO_PARCHI = 1_500.0

    /** La fermata piu' comoda: la metro se e' vicina, altrimenti quella con piu' linee. Legge l'orario: fuori dall'interfaccia. */
    fun fermataComoda(orario: Orario, l: LuogoDaVedere): FermataComoda? {
        val fino = if (l.tipo == "parco") METRO_PARCHI else METRO
        val vicine = orario.fermateVicineUnite(l.lat, l.lon, fino + 250).map { (f, m) -> Triple(f, m, orario.stazioneUnita(f.id).flatMap { orario.lineeAllaFermata(it) }.map { it.linea }.distinctBy { it.nome }) }
        fun treno(linee: List<Linea>) = linee.any { it.tipo == 1 || it.tipo == 2 }
        // dove c'e' la metro accanto a un treno si dice la metro
        val stazioni = vicine.filter { treno(it.third) && it.second <= fino }.sortedBy { it.second }
        val binari = stazioni.firstOrNull { x -> x.third.any { Rete.di(it.id) == Rete.ROMA } && x.second <= stazioni.first().second + 300 } ?: stazioni.firstOrNull()
        // un tram vale quanto tre bus: passa spesso e si riconosce
        val strada = vicine.filter { !treno(it.third) && it.third.isNotEmpty() && it.second <= ALTRE }.maxByOrNull { x -> x.third.sumOf { if (it.tipo == 0) 120.0 else 40.0 } - x.second }
        // un treno a dieci minuti a piedi non vale una fermata davanti con tante linee
        val scelta = if (binari != null && (strada == null || binari.second < (if (l.tipo == "parco") 1_200 else 600) || strada.third.size < 3)) binari else strada ?: vicine.filter { it.third.isNotEmpty() }.minByOrNull { it.second }
        val (f, metri, linee) = scelta ?: return null
        val suBinari = treno(linee)
        val mostrate = when {
            // "Metro B, Metro B1" e' la stessa banchina
            suBinari -> linee.filter { it.tipo == 1 || it.tipo == 2 }.sortedBy { Rete.di(it.id) != Rete.ROMA }.let { t -> t.filter { x -> t.none { it !== x && x.nome.startsWith(it.nome) } } }
            linee.any { it.tipo == 0 } -> linee.filter { it.tipo == 0 }
            else -> linee.sortedBy { eNotturno(modoDaTipo(it.tipo), it.nome) }
        }.take(4)
        val quali = if (suBinari) mostrate.joinToString(", ") { titoloLinea(it.id, it.nome) } else (if (mostrate.all { it.tipo == 0 }) "Tram " else "Bus ") + mostrate.joinToString(", ") { it.nome }
        return FermataComoda(f.id, quali + " · " + f.nome, tx("{0} min a piedi", minutiAPiedi(metri)), suBinari)
    }
}
