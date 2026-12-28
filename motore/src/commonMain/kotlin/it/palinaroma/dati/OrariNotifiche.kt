package it.palinaroma.dati

/*
 * A che ora, o quanto prima, arrivano le notifiche che hanno un momento preciso: le sceglie chi
 * usa Palina, nelle Impostazioni. Il buongiorno, i promemoria e l'ultimo mezzo per casa hanno la
 * loro ora nella loro scelta; gli scioperi e gli avvisi per domani stanno in [SceltaAvvisi].
 */

data class OrariNotifiche(
    /** L'abbonamento che scade: a che ora (minuti dalla mezzanotte). */
    val abbonamento: Int = 9 * 60,
    /** Quanti giorni prima il primo avviso; 0: solo l'ultimo giorno. */
    val abbonamentoGiorni: Int = 3,
    /** La domenica ecologica: a che ora del giorno prima. */
    val blocco: Int = 19 * 60,
    /** Quanti minuti prima di dover uscire per un appuntamento del calendario. */
    val appuntamenti: Int = 10,
    /** Lo stesso per un volo. */
    val volo: Int = 30,
    /** Quanti minuti prima che scada il biglietto; 0: come sempre, 15 per il BIT e 60 per gli altri. */
    val biglietto: Int = 0,
) {
    // per nome: le app (e Swift, che non vede copy() con i valori predefiniti) hanno una riga sola per tutte
    fun valore(voce: String): Int = when (voce) {
        ABBONAMENTO -> abbonamento
        ABBONAMENTO_GIORNI -> abbonamentoGiorni
        BLOCCO -> blocco
        APPUNTAMENTI -> appuntamenti
        VOLO -> volo
        BIGLIETTO -> biglietto
        else -> 0
    }

    fun con(voce: String, valore: Int): OrariNotifiche = when (voce) {
        ABBONAMENTO -> copy(abbonamento = valore.coerceIn(0, 1439))
        ABBONAMENTO_GIORNI -> copy(abbonamentoGiorni = valore.coerceIn(0, 30))
        BLOCCO -> copy(blocco = valore.coerceIn(0, 1439))
        APPUNTAMENTI -> copy(appuntamenti = valore.coerceIn(0, 240))
        VOLO -> copy(volo = valore.coerceIn(0, 240))
        BIGLIETTO -> copy(biglietto = valore.coerceIn(0, 90))
        else -> this
    }

    companion object {
        const val ABBONAMENTO = "abbonamento"
        const val ABBONAMENTO_GIORNI = "abbonamentoGiorni"
        const val BLOCCO = "blocco"
        const val APPUNTAMENTI = "appuntamenti"
        const val VOLO = "volo"
        const val BIGLIETTO = "biglietto"
        internal val VOCI = listOf(ABBONAMENTO, ABBONAMENTO_GIORNI, BLOCCO, APPUNTAMENTI, VOLO, BIGLIETTO)
    }
}

object CodificaOrariNotifiche {
    fun scrivi(o: OrariNotifiche): String = ScriviJson.testo(OrariNotifiche.VOCI.associateWith { o.valore(it) })

    fun leggi(testo: String?): OrariNotifiche = runCatching {
        val m = Json.leggi(testo?.takeIf { it.isNotBlank() } ?: return OrariNotifiche()).comeOggetto()
        OrariNotifiche.VOCI.fold(OrariNotifiche()) { o, voce -> m.numero(voce)?.let { o.con(voce, it.toInt()) } ?: o }
    }.getOrDefault(OrariNotifiche())
}

/** Una scelta di un menu: [valore] minuti (o giorni) e come si dice. */
data class OpzioneOrario(val valore: Int, val testo: String)

object TestiOrari {
    val A_CHE_ORA: String get() = tx("A che ora")
    val QUANTO_PRIMA: String get() = tx("Quanto prima")
    val BIGLIETTO: String get() = tx("Avviso per il biglietto che scade")
    val BIGLIETTO_NOTA: String get() = tx("Arriva dopo che hai toccato «Ho timbrato».")

    /** Le scelte di una voce di [OrariNotifiche] che non e' un'ora della giornata. Quella di adesso c'e' sempre. */
    fun opzioni(voce: String, adesso: Int): List<OpzioneOrario> = when (voce) {
        OrariNotifiche.ABBONAMENTO_GIORNI -> con(adesso, 0, 1, 2, 3, 5, 7, 10).map { g ->
            OpzioneOrario(g, if (g == 0) tx("Solo l'ultimo giorno") else txn("{0} giorno prima", "{0} giorni prima", g))
        }
        OrariNotifiche.APPUNTAMENTI -> con(adesso, 5, 10, 15, 20, 30, 45, 60, 90).map { OpzioneOrario(it, testoAnticipo(it)) }
        OrariNotifiche.VOLO -> con(adesso, 10, 15, 30, 45, 60, 90, 120).map { OpzioneOrario(it, testoAnticipo(it)) }
        OrariNotifiche.BIGLIETTO -> con(adesso, 0, 5, 10, 15, 20, 30, 45, 60).map {
            OpzioneOrario(it, if (it == 0) tx("15 min prima il BIT, 1 ora gli altri") else testoAnticipo(it))
        }
        else -> emptyList()
    }

    /** Il testo della scelta di adesso. */
    fun scelta(voce: String, adesso: Int): String = opzioni(voce, adesso).firstOrNull { it.valore == adesso }?.testo.orEmpty()

    /** "Quanto prima" dell'ultimo mezzo per casa. */
    fun ultimoMezzo(adesso: Int): List<OpzioneOrario> = con(adesso, 10, 15, 20, 30, 45, 60, 90, 120).map { OpzioneOrario(it, testoAnticipo(it)) }

    private fun con(adesso: Int, vararg scelte: Int): List<Int> = (scelte.toList() + adesso).distinct().sorted()
}

/** "15 min prima", "1 ora prima", "Un'ora e mezza prima". */
fun testoAnticipo(minuti: Int): String = when {
    minuti < 60 || minuti % 30 != 0 || minuti > 240 -> tx("{0} min prima", minuti)
    else -> testoMargine(minuti)
}
