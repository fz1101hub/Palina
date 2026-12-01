package it.palinaroma.dati

/*
 * "Palina si e' chiusa per un errore": senza server ne' strumenti di statistica.
 * L'app salva l'errore in un file sul dispositivo; alla riapertura chiede se
 * mandarlo, aprendo una segnalazione su GitHub gia' compilata o con la
 * condivisione del telefono. Dentro ci sono solo errore, versione, sistema e
 * modello del telefono: nessun dato dell'utente.
 */

const val FILE_SEGNALAZIONE = "errore.txt"
private const val INDIRIZZO_SEGNALAZIONI = "https://github.com/fz1101hub/Palina/issues/new"

object TestiSegnalazione {
    val TITOLO: String get() = tx("Palina si è chiusa per un errore")
    val TESTO: String get() = tx("Se vuoi, manda il resoconto: contiene solo l'errore, la versione di Palina e il modello del telefono, nessun tuo dato.")
    val SEGNALA: String get() = tx("Segnala su GitHub")
    val CONDIVIDI: String get() = tx("Condividi")
    val CHIUDI: String get() = tx("Chiudi")
}

/** Il resoconto: intestazione leggibile e poi l'errore (pila delle chiamate). */
fun testoSegnalazione(errore: String, versione: String, sistema: String, dispositivo: String, quandoMs: Long): String = buildString {
    appendLine("Palina $versione · $sistema · $dispositivo")
    appendLine("Quando: ${giornoLungo(quandoMs)} (" + quandoMs + ")")
    appendLine()
    append(errore.trim())
    appendLine()
}

/** Una segnalazione su GitHub gia' compilata (il testo si accorcia: l'indirizzo ha un limite). */
fun indirizzoSegnalazione(resoconto: String): String {
    val titolo = "Errore: " + resoconto.lineSequence().drop(3).firstOrNull { it.isNotBlank() }.orEmpty().trim().take(80)
    val corpo = "```\n" + resoconto.take(4000) + "\n```\n"
    return INDIRIZZO_SEGNALAZIONI + "?title=" + codificaUrl(titolo) + "&body=" + codificaUrl(corpo)
}
