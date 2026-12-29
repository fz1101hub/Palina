package it.palinaroma.dati

import kotlinx.coroutines.CancellationException

/*
 * "Quanto manca al 64 a Lavoro?" con Siri e, su Android, col microfono nella ricerca: la
 * risposta a voce (la stessa frase dei lettori di schermo), dal motore.
 */

private fun normalizzaNome(testo: String): String =
    testo.lowercase().map { if (it.isLetterOrDigit()) it else ' ' }.joinToString("").split(' ').filter { it.isNotEmpty() }.joinToString(" ")

/** Il microfono nella ricerca di Android (dove l'assistente non apre piu' le funzioni delle app). */
object TestiVoce {
    val PARLA: String get() = tx("Dillo a voce")
    /** Nella finestra che ascolta. */
    val INVITO: String get() = tx("«Portami a casa», «Quanto manca a Lavoro», o dove vuoi andare")
}

// le frasi intere e gli inizi delle altre, in tutte le lingue di Palina: minuscole e senza accenti
private val A_CASA = """
portami a casa|torna a casa|torno a casa|come torno a casa|vai a casa|voglio andare a casa
take me home|go home|how do i get home
ramene moi a la maison|ramenez moi a la maison|rentrer a la maison|comment rentrer a la maison
llevame a casa|volver a casa|como vuelvo a casa
bring mich nach hause|nach hause|wie komme ich nach hause
me leve para casa|leve me para casa|me leva para casa|voltar para casa|como volto para casa
""".trim().split('\n', '|').toSet()

private val QUANTO_MANCA = """
quanto manca alla fermata|quanto manca a|quanto manca al|quanto manca alla|quanto manca per|quando passa il bus a|quando passa a|tempi di|tempi a|fermata
how long until the bus at|when is the bus at|when is the next bus at|times for|times at|stop
quand passe le bus a|dans combien de temps a|temps a|temps de|arret
cuanto falta en|cuanto falta para|cuando pasa el autobus en|tiempos de|tiempos en|parada
wann kommt der bus an|wie lange noch bis|zeiten an|zeiten fur|haltestelle
quanto falta em|quanto falta para|quando passa o onibus em|tempos de|tempos em|ponto
""".trim().split('\n', '|').map { it.split(' ') }.sortedByDescending { it.size }

private val VERSO = """
portami a|portami al|portami alla|portami allo|portami all|portami ai|portami agli|portami in|portami da|come arrivo a|come arrivo al|come arrivo alla|come arrivo all|come arrivo in|come vado a|come vado al|come vado alla|come vado all|come vado in|voglio andare a|voglio andare al|voglio andare alla|voglio andare all|voglio andare in|vai a|vai al|vai alla|vai all
take me to|how do i get to|directions to|go to|i want to go to
emmene moi a|emmene moi au|emmenez moi a|emmenez moi au|comment aller a|comment aller au|aller a|aller au|je veux aller a|je veux aller au
llevame a|llevame al|como llego a|como llego al|como ir a|como ir al|quiero ir a|quiero ir al|ir a|ir al
bring mich zu|bring mich zum|bring mich zur|bring mich nach|wie komme ich zu|wie komme ich zum|wie komme ich zur|wie komme ich nach
me leve para|me leve a|me leve ao|me leva para|como chego a|como chego ao|como chego em|como chegar a|como chegar ao|como chegar em|quero ir para|ir para
""".trim().split('\n', '|').map { it.split(' ') }.sortedByDescending { it.size }

/**
 * Cosa si e' chiesto parlando a Palina: "casa", "voce:Lavoro" (quanto manca: i tempi, letti ad alta
 * voce), "verso:Colosseo" (come arrivarci) o "cerca:..." per tutto il resto. "" se non si e' detto niente.
 */
fun comandoAVoce(testo: String): String {
    val parole = testo.trim().trimEnd('.', '?', '!').replace('\'', ' ').replace('\u2019', ' ').replace('-', ' ').split(' ').filter { it.isNotBlank() }
    if (parole.isEmpty()) return ""
    val dette = parole.map { normalizzaNome(senzaAccenti(it)) }
    if (dette.joinToString(" ") in A_CASA) return "casa"
    fun resto(inizi: List<List<String>>): String? =
        inizi.firstOrNull { dette.size > it.size && dette.subList(0, it.size) == it }?.let { parole.drop(it.size).joinToString(" ") }
    resto(QUANTO_MANCA)?.let { return "voce:$it" }
    resto(VERSO)?.let { return "verso:$it" }
    return "cerca:" + parole.joinToString(" ")
}

/** La fermata a cui hai dato proprio questo nome ("Portami a Lavoro"); null se non c'e'. */
fun fermataConNome(testo: String, nomi: Map<String, String>): String? =
    normalizza(testo).takeIf { it.isNotEmpty() }?.let { t -> nomi.entries.firstOrNull { normalizza(it.value) == t }?.key }

/**
 * La fermata detta a voce ([testo]): tra le preferite, per il nome che le hai
 * dato ("Lavoro") o per il suo nome ("piazza Venezia"). Null se non si trova.
 */
fun fermataDaNome(testo: String, preferiti: Collection<String>, nomi: Map<String, String>, orario: Orario?): String? {
    val cercato = normalizzaNome(testo).removePrefix("la ").removePrefix("il ").trim()
    if (cercato.isEmpty()) return null
    // un nome fatto solo di simboli ("🏠") non si puo' dire: non deve prendere ogni richiesta
    val nomiDetti = nomi.mapValues { normalizzaNome(it.value) }.filterValues { it.isNotEmpty() }
    nomiDetti.entries.firstOrNull { it.value == cercato }?.let { return it.key }
    val conNome = preferiti.mapNotNull { id -> orario?.fermata(id)?.let { id to normalizzaNome(it.nome) } }.filter { it.second.isNotEmpty() }
    conNome.firstOrNull { it.second == cercato }?.let { return it.first }
    nomiDetti.entries.firstOrNull { it.value.contains(cercato) || cercato.contains(it.value) }?.let { return it.key }
    return conNome.firstOrNull { it.second.contains(cercato) || cercato.contains(it.second) }?.first
}

/**
 * La risposta a voce per la fermata [fermataId] (chiamata [nome], quello dato o
 * il suo): le prime [quante] linee, prima quelle fissate; con [linea] solo quella.
 */
suspend fun rispostaQuantoManca(
    orario: Orario,
    fermataId: String,
    nome: String?,
    fissate: Set<String> = emptySet(),
    linea: String? = null,
    quante: Int = 3,
): String {
    val fermata = orario.fermata(fermataId) ?: return tx("Non trovo questa fermata.")
    val chi = nome?.takeIf { it.isNotBlank() } ?: fermata.nome
    return try {
        val arrivi = CaricatoreArrivi().aggiorna(orario, listOf(fermata), emptyList(), ArriviFermate())
        val adesso = adessoMs() / 1000
        val fisse = lineeFissate(fermataId, fissate)
        val tutte = arrivi.perFermata[fermataId].orEmpty().filter { it.passaggi.isNotEmpty() }
            .filter { linea == null || it.nomeLinea.equals(linea, ignoreCase = true) }
            .sortedWith(compareBy({ it.lineaId !in fisse }, { it.passaggi.first().orario }))
        when {
            (arrivi.errore || fermataId in arrivi.senzaOrario) && tutte.isEmpty() -> tx("Non riesco a leggere i tempi di {0}. Controlla la connessione.", daLeggere(chi))
            tutte.isEmpty() && linea != null -> tx("A {0} il {1} non passa nei prossimi 90 minuti.", daLeggere(chi), linea)
            tutte.isEmpty() -> tx("A {0} non passa niente nei prossimi 90 minuti.", daLeggere(chi))
            else -> daLeggere(chi) + ". " + tutte.take(quante).joinToString(" ") { fraseArrivo(it, adesso) }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        tx("Non riesco a leggere i tempi di {0}. Controlla la connessione.", daLeggere(chi))
    }
}
