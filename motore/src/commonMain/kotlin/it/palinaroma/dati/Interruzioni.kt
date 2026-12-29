package it.palinaroma.dati

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext

/*
 * Le linee e le fermate dei tragitti trovati che Roma Mobilita' dice sospese o
 * chiuse all'ora del viaggio (la Metro A ferma per sciopero, la stazione Barberini chiusa per
 * lavori): in cima ai risultati, con "Evitala" per ricalcolare senza. Si propone
 * soltanto: l'avviso puo' riguardare un pezzo della linea, decide chi viaggia.
 */

/** Una linea o una fermata dei tragitti interrotta, da poter evitare con un tocco. */
data class Interruzione(
    /** Cosa evitare toccando "Evitala" (una linea o una fermata). */
    val evitata: LineaEvitata,
    /** "Metro A: servizio sospeso", "Barberini: fermata chiusa". */
    val titolo: String,
    /** Il titolo dell'avviso di Roma Mobilita' (o l'inizio del testo). */
    val dettaglio: String,
    val perVoce: String,
)

object TestiInterruzioni {
    val EVITALA: String get() = tx("Evitala")
    fun sospesa(linea: String): String = tx("{0}: servizio sospeso", linea)
    fun interrotta(linea: String): String = tx("{0}: servizio interrotto in parte", linea)
    fun chiusa(fermata: String): String = tx("{0}: fermata chiusa", fermata)
}

/** Effetti di GTFS-Realtime che non fermano il servizio: ridotto, ritardi, deviazione, aggiunto, fermata spostata, accessibilita'. */
private val EFFETTI_NON_INTERRUZIONE = setOf(2, 3, 4, 5, 9, 11)

// Le parole vengono dagli avvisi veri di Roma Mobilita': quasi nessuno usa l'effetto "servizio
// sospeso", e "chiusa"/"chiusura" di solito e' di una strada ("chiusa al traffico via ..."): conta
// solo se si parla del servizio, della linea o della metro.
private const val SERVIZIO = "(servizio|linea|metro|metropolitana|tratta|circolazione|corse|tram)"
private val SERVIZIO_FERMO = listOf(
    Regex("\\b$SERVIZIO\\b[^.\\n]{0,40}\\b(sospes[oaie]|interrott[oaie]|soppress[oaie]|chius[oa](?! al t)|non attiv[oa])\\b", RegexOption.IGNORE_CASE),
    Regex("\\b(sospensione|interruzione|sospes[oa]|interrott[oa]|soppress[oa])\\b[^.\\n]{0,30}\\b$SERVIZIO\\b", RegexOption.IGNORE_CASE),
)

/** Dopo "riprende" un'ora o un giorno: la linea e' ancora ferma. */
private const val PIU_AVANTI = "(?!\\s+(alle|dalle|dal|da|il \\d|il giorno|l['’]\\d|domani|previst|luned|marted|mercoled|gioved|venerd|sabato|domenica))"

/**
 * Non e' una linea ferma: il servizio e' gia' ripreso ("riprende alle 15" no), mancano solo alcune
 * corse, e' sospesa la deviazione, manca l'acqua in una via.
 */
private val NON_E_FERMA = Regex(
    "\\b((ripres[oa]|riprende|ripristinat[oa]|riattivat[oa])$PIU_AVANTI|" +
        "(servizio|circolazione|linea)( e'| è)?( di nuovo| tornat[oa]| torna| nuovamente)? regolare|tornat[oa] regolare|" +
        "deviazion[ei]|limitazion[ei]|alcune|parzialmente|possibili (sospension|interruzion|soppression)\\w*|" +
        "interruzion[ei] (idric|elettric|strad|del traffico|della strada|di corrente)\\w*)",
    RegexOption.IGNORE_CASE,
)

/** Un avviso di una fermata, di un ascensore o di un accesso: non ferma tutta la linea. */
private val SOLO_UN_POSTO = Regex("\\b(fermat[ae]|stazion[ei]|ascensor[ei]|scal[ae]|montascale|servoscala|access[oi]|ingress[oi]|uscit[ae])\\b", RegexOption.IGNORE_CASE)

private val FERMATA_O_STAZIONE = Regex("\\b(fermat[ae]|stazion[ei])\\b", RegexOption.IGNORE_CASE)
private val CHIUSA = Regex("\\b(chius[ae]|chiusura|sospes[ae]|soppress[ae]|non attiv[ae]|non ferma(no)?)\\b", RegexOption.IGNORE_CASE)
private val ACCESSO = Regex("\\b(ascensor[ei]|scal[ae]|montascale|servoscala|access[oi]|ingress[oi]|uscit[ae]|bigliett\\w+)\\b", RegexOption.IGNORE_CASE)

/** "non fa la fermata 80610", "sospese fermate 70583-70584", "saltano la fermata ...". */
private val SALTA = Regex("\\b(sospes[ae]|soppress[ae]|disattivat[ae]|non (fa|fanno|faranno|effettua|effettuano|effettueranno|ferma|fermano|fermeranno)|salta(no)?)\\b", RegexOption.IGNORE_CASE)

/** "la fermata 75966 e' al momento soppressa": il codice prima. */
private val PRIMA_IL_CODICE = Regex("\\bfermata (\\d{5})\\b[^.\\d]{0,40}\\b(sospesa|soppressa|disattivata|non attiva)\\b", RegexOption.IGNORE_CASE)

/** Dopo queste parole si parla della fermata da usare al suo posto. */
private val INVECE = Regex("\\b(e fa|e fanno|effettua|effettuano|utilizzare|in alternativa|provvisori[ae]|anche)\\b", RegexOption.IGNORE_CASE)

/** Il testo dell'avviso in italiano (titolo e testo), a frasi: "8.30" resta intero. */
private fun frasi(a: AvvisoServizio): List<String> =
    listOf(testoInLingua(a.titolo, "it"), testoInLingua(a.testo, "it"))
        .flatMap { pulisciTestoAvviso(it).split(Regex("\\.\\s+|\\n")) }
        .map { it.trim() }.filter { it.isNotEmpty() }

/** L'avviso dice che la linea e' ferma: per l'effetto (1 = NO_SERVICE) o, se l'effetto non lo dice, per il titolo. */
fun fermaLaLinea(a: AvvisoServizio): Boolean {
    if (a.effetto == 1) return true
    if (a.effetto in EFFETTI_NON_INTERRUZIONE) return false
    val titolo = pulisciTestoAvviso(testoInLingua(a.titolo, "it"))
    return !SOLO_UN_POSTO.containsMatchIn(titolo) && !NON_E_FERMA.containsMatchIn(titolo) && SERVIZIO_FERMO.any { it.containsMatchIn(titolo) }
}

/** I codici delle fermate che l'avviso dice saltate o sospese ("non fa la fermata 80610"). */
fun fermateSaltate(a: AvvisoServizio): Set<String> = fermateSaltateIn(frasi(a))

/** Lo stesso per una notizia del sito; non quelle di una notte sola o di una certa ora ("dalle 22 alle 5"): di giorno sono buone. */
internal fun fermateSospeseNelTesto(titolo: String, testo: String): Set<String> {
    if (Regex("\\b(notte|notturn[oi]|dalle \\d{1,2}|dalle ore)\\b", RegexOption.IGNORE_CASE).containsMatchIn("$titolo. $testo")) return emptySet()
    return fermateSaltateIn((listOf(titolo) + testo.split(Regex("\\.\\s+|\\n"))).map { it.trim() }.filter { it.isNotEmpty() })
}

private fun fermateSaltateIn(frasi: List<String>): Set<String> = frasi.flatMap { f ->
    PRIMA_IL_CODICE.findAll(f).map { it.groupValues[1] }.toList() + SALTA.findAll(f).flatMap { m ->
        val dopo = f.substring(m.range.last + 1).take(160)
        val fino = INVECE.find(dopo)?.range?.first ?: dopo.length
        Regex("\\d{5,}").findAll(dopo.substring(0, fino)).flatMap { c ->
            // "7058678881": due codici attaccati
            if (c.value.length % 5 == 0) c.value.chunked(5) else emptyList()
        }
    }
}.toSet()

/** Una via chiusa al traffico, o una fermata gia' riaperta ("riapertura prevista il 10" no: e' ancora chiusa). */
private val NON_E_CHIUSA = Regex("\\b(al traffico|al transito|riapert[aeo]|ripristinat[aeo]|riattivat[aeo]|(riapre|riaprono)$PIU_AVANTI)", RegexOption.IGNORE_CASE)

/** Da qui la frase parla della fermata messa al posto di quella chiusa ("istituita fermata provvisoria in via ..."). */
private val AL_SUO_POSTO = Regex("\\b(istituit\\w+|attivat\\w+|(fermat[ae]|stazion[ei]) provvisori\\w+|provvisoriamente)\\b", RegexOption.IGNORE_CASE)

/** L'avviso dice chiusa la fermata o stazione [nome] (non solo un ascensore o un'uscita). */
fun diceChiusa(a: AvvisoServizio, nome: String): Boolean {
    // "Barberini (MA)": senza le sigle
    val n = normalizza(nome.substringBefore('('))
    if (n.length < 4) return false
    return frasi(a).any { frase ->
        val f = AL_SUO_POSTO.find(frase)?.let { frase.substring(0, it.range.first) } ?: frase
        FERMATA_O_STAZIONE.containsMatchIn(f) && CHIUSA.containsMatchIn(f) && !ACCESSO.containsMatchIn(f) && !NON_E_CHIUSA.containsMatchIn(f) &&
            " ${normalizza(f)} ".contains(" $n ")
    }
}

/** I modi di scrivere una stazione: "Ottaviano - S. Pietro" -> "ottaviano s pietro", "ottaviano"; "S. Giovanni" -> "san giovanni". */
internal fun nomiStazione(nome: String): Set<String> {
    val senzaSigla = nome.substringBefore('(').replace(Regex("\\s(MA|MB1?|MC)\\s*$"), "")
    return listOf(senzaSigla, senzaSigla.split(Regex("\\s+-\\s+|/"))[0])
        .map { normalizza(it).replace(Regex("^s "), "san ") }.filter { it.length >= 4 }.toSet()
}

/** Le stazioni della linea (in ordine) nominate nelle frasi di chiusura: la prima e l'ultima, o null se non dicono una tratta. */
fun trattaChiusa(chiusura: String, stazioni: List<String>): Pair<Int, Int>? {
    val t = " ${normalizza(chiusura)} "
    val nominate = stazioni.indices.filter { i -> nomiStazione(stazioni[i]).any { " $it " in t } }
    return if (nominate.size < 2) null else nominate.first() to nominate.last()
}

/** Il viaggio passa per la tratta chiusa? Se non si sa quale sia, si'. */
fun passaDallaTratta(m: Tratto, chiusura: String, stazioni: List<String>): Boolean {
    val (inizio, fine) = trattaChiusa(chiusura, stazioni) ?: return true
    val nomi = stazioni.map { nomiStazione(it) }
    val viaggio = (listOf(m.da) + m.intermedie + m.a).map { t -> nomiStazione(t.nome).let { suoi -> nomi.indexOfFirst { n -> n.any { it in suoi } } } }.filter { it >= 0 }
    if (viaggio.size < 2) return true
    return maxOf(viaggio.min(), inizio) < minOf(viaggio.max(), fine)
}

internal val IN_PARTE = Regex("\\b(tra|tratta|limitat\\w*|limita|limitano)\\b")

/** Ferma solo in parte ("tra Termini e Ottaviano"). */
private fun inParte(a: AvvisoServizio, stazioni: List<String>): Boolean {
    if (a.chiusura.isEmpty()) return false
    val (inizio, fine) = trattaChiusa(a.chiusura, stazioni) ?: return stazioni.isEmpty() && IN_PARTE.containsMatchIn(normalizza(a.chiusura))
    return inizio > 0 || fine < stazioni.lastIndex
}

/**
 * Le interruzioni che toccano i [tragitti]: per ogni mezzo, un avviso che vale all'ora
 * della sua partenza e ferma la sua linea ([lineaApp]: l'id della linea nell'app) o una
 * fermata dove si sale o si scende ([fermataApp]). Se riguarda una fermata si propone di
 * evitare quella, altrimenti tutta la linea; se l'avviso dice una tratta e il viaggio non
 * ci passa ([stazioniLinea]: i nomi delle stazioni di una linea, in ordine), niente.
 * Senza quelle gia' [evitate], al massimo 3.
 */
fun interruzioniDeiTragitti(
    avvisi: List<AvvisoServizio>,
    tragitti: List<Tragitto>,
    evitate: List<LineaEvitata>,
    lineaApp: (Tratto) -> String?,
    fermataApp: (Tappa) -> String?,
    stazioniLinea: (String) -> List<String> = { emptyList() },
): List<Interruzione> {
    // cosa dice ogni avviso si legge una volta sola
    data class Letto(val a: AvvisoServizio, val linea: Boolean, val saltate: Set<String>)
    val letti = avvisi.filter { !it.generale }.map { Letto(it, fermaLaLinea(it), fermateSaltate(it)) }
    if (letti.isEmpty()) return emptyList()
    val gia = evitate.map { it.chiave }.toSet()
    val trovate = LinkedHashMap<String, Interruzione>()
    fun aggiungi(e: LineaEvitata, titolo: String, a: AvvisoServizio) {
        if (e.chiave in gia || e.chiave in trovate) return
        val dettaglio = pulisciTestoAvviso(testoInLingua(a.titolo)).ifEmpty {
            pulisciTestoAvviso(testoInLingua(a.testo)).lineSequence().firstOrNull().orEmpty()
        }.replace('\n', ' ').let { if (it.length > 200) it.take(199).trimEnd() + "…" else it }
        trovate[e.chiave] = Interruzione(e, titolo, dettaglio, listOf(titolo, dettaglio).filter { it.isNotEmpty() }.joinToString(". "))
    }
    for (t in tragitti) {
        for (m in t.mezzi) {
            val linea = lineaApp(m)
            val tappe = listOf(m.da, m.a).map { it to fermataApp(it) }
            for ((a, ferma, saltate) in letti) {
                val sullaLinea = linea != null && linea in a.linee
                if (!sullaLinea && a.linee.isNotEmpty()) continue
                if (!a.attivo(m.partenza / 1000)) continue
                val chiuse = tappe.filter { (tappa, id) ->
                    (id != null && (id in saltate || (id in a.fermate && (a.effetto == 1 || diceChiusa(a, tappa.nome))))) ||
                        (sullaLinea && a.effetto !in EFFETTI_NON_INTERRUZIONE && diceChiusa(a, tappa.nome))
                }
                if (chiuse.isNotEmpty()) {
                    chiuse.forEach { (tappa, _) -> fermataDelTratto(tappa, m).let { aggiungi(it, TestiInterruzioni.chiusa(it.nome), a) } }
                } else if (sullaLinea && ferma && a.fermate.isEmpty()) {
                    val stazioni = if (a.chiusura.isEmpty()) emptyList() else stazioniLinea(linea!!)
                    if (!passaDallaTratta(m, a.chiusura, stazioni)) continue
                    val e = lineaDelTratto(m)
                    aggiungi(e, if (inParte(a, stazioni)) TestiInterruzioni.interrotta(e.nome) else TestiInterruzioni.sospesa(e.nome), a)
                }
            }
        }
    }
    return trovate.values.take(3)
}

/** La linea dell'app di un tratto di Transitous ("it-Lazio-Rome_MEA" -> "MEA"), o dalla corsa con l'orario. */
fun lineaAppDelTratto(t: Tratto, orario: Orario?): String? {
    val rete = Rete.daTransitous(t.lineaId)
    val codice = t.lineaId.substringAfter('_', "")
    if (rete != null && codice.isNotEmpty()) return rete.prefisso + codice
    val o = orario ?: return null
    val corsa = corsaApp(t.corsaId) ?: return null
    return o.corse(listOf(corsa))[corsa]?.lineaId
}

/** La fermata dell'app di una tappa di Transitous ("it-Lazio-Rome_70240" -> "70240"), o la piu' vicina dell'orario. */
fun fermataAppDellaTappa(tappa: Tappa, orario: Orario?): String? {
    val id = tappa.fermataId.orEmpty()
    val rete = Rete.daTransitous(id)
    val codice = id.substringAfter('_', "")
    if (rete != null && codice.isNotEmpty()) return rete.prefisso + codice
    return orario?.let { runCatching { fermataLocale(it, tappa)?.id }.getOrNull() }
}

/** Lo sciopero nel giorno del viaggio, in cima ai tragitti: "Sciopero oggi", cosa dice l'avviso e le fasce garantite. */
data class ScioperoViaggio(val titolo: String, val dettaglio: String, val perVoce: String)

/** Lo sciopero che vale quando si parte ([partenzaMs]), o null. */
fun scioperoAllaPartenza(avvisi: List<AvvisoServizio>, partenzaMs: Long, adessoMs: Long): ScioperoViaggio? {
    val attivi = avvisi.filter { eUnoSciopero(it) && it.attivo(partenzaMs / 1000) }
    // il giorno e' quello del viaggio, non quello in cui lo sciopero comincia
    val s = scioperi(attivi, partenzaMs / 1000).firstOrNull() ?: return null
    val giorno = giornoARoma(partenzaMs)
    val titolo = titoloSciopero(s.copy(oggi = giorno == giornoARoma(adessoMs), domani = giorno == domaniARoma(adessoMs)))
    val dettaglio = listOfNotNull(s.titolo, s.fasce).filter { it.isNotBlank() }.joinToString(". ")
    return ScioperoViaggio(titolo, dettaglio, "$titolo. $dettaglio")
}

/** Lo sciopero per i tragitti trovati, dagli avvisi di Roma Mobilita' (null senza rete o senza scioperi). */
suspend fun scioperoPerTragitti(tragitti: List<Tragitto>): ScioperoViaggio? = try {
    tragitti.minOfOrNull { it.partenza }?.let { scioperoAllaPartenza(AvvisiRoma.tutti(), it, adessoMs()) }
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    null
}

/** Per quante ore si pensa che duri un guasto. */
private const val ORE_MOMENTANEO = 4

/** I nomi delle stazioni di una linea, in ordine (vuoto se non si sanno). */
internal fun stazioniDellaLinea(orario: Orario?, linea: String): List<String> =
    orario?.let { o -> runCatching { o.percorsi(linea).firstOrNull()?.let { p -> o.fermateDelPercorso(linea, p.direzione).map { it.nome } } }.getOrNull() }.orEmpty()

/** Le interruzioni dei tragitti trovati (vuoto senza rete o con un errore: non devono fermare i risultati). */
suspend fun interruzioniPerTragitti(orario: Orario?, tragitti: List<Tragitto>, evitate: List<LineaEvitata>): List<Interruzione> = try {
    if (tragitti.isEmpty()) {
        emptyList()
    } else {
        // un guasto di adesso non conta per un viaggio di stasera o di domani
        val lontano = tragitti.minOf { it.partenza } - adessoMs() > ORE_MOMENTANEO * 3_600_000L
        val avvisi = (AvvisiRoma.tutti() + Infomobilita.avvisiFermate()).filter { !(lontano && it.momentaneo) }
        if (avvisi.isEmpty()) {
            emptyList()
        } else {
            withContext(dispatcherDati) {
                val stazioni = HashMap<String, List<String>>()
                interruzioniDeiTragitti(
                    avvisi, tragitti.take(10), evitate,
                    { lineaAppDelTratto(it, orario) }, { fermataAppDellaTappa(it, orario) },
                    { linea -> stazioni.getOrPut(linea) { stazioniDellaLinea(orario, linea) } },
                )
            }
        }
    }
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    emptyList()
}
