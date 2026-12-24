package it.palinaroma.dati

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext

/*
 * Le linee e le fermate dei tragitti trovati che Roma Mobilita' dice sospese o
 * chiuse adesso (la Metro A ferma per sciopero, la stazione Barberini chiusa per
 * lavori): in cima ai risultati, con "Evitala" per ricalcolare senza. Si propone
 * soltanto: l'avviso puo' riguardare un pezzo della linea, decide chi viaggia.
 */

/** Una linea o una fermata dei tragitti interrotta adesso, da poter evitare con un tocco. */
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
    fun chiusa(fermata: String): String = tx("{0}: fermata chiusa", fermata)
}

/** Effetti di GTFS-Realtime che non fermano il servizio: ridotto, ritardi, deviazione, aggiunto, fermata spostata, accessibilita'. */
private val EFFETTI_NON_INTERRUZIONE = setOf(2, 3, 4, 5, 9, 11)

/** Le parole di un avviso che dice che una linea o una fermata non funziona. */
private val PAROLE_INTERRUZIONE = Regex(
    "\\b(sospes[oaie]|sospensione|interrott[oaie]|interruzione|chius[oaie]|chiusura|soppress[oaie]|" +
        "non effettua|non ferma|suspended|closed|closure|interrupted)\\b",
    RegexOption.IGNORE_CASE,
)

/** L'avviso dice che il servizio e' sospeso: per l'effetto (1 = NO_SERVICE) o, se l'effetto non lo dice, per le parole. */
fun eUnaInterruzione(a: AvvisoServizio): Boolean {
    if (a.effetto == 1) return true
    if (a.effetto in EFFETTI_NON_INTERRUZIONE) return false
    val testo = a.titolo.values.joinToString(" ") + " " + a.testo.values.joinToString(" ")
    return PAROLE_INTERRUZIONE.containsMatchIn(testo)
}

/** Il nome della fermata compare nel testo dell'avviso ("chiusa la stazione Barberini"). */
private fun nominaFermata(testoNormalizzato: String, nome: String): Boolean {
    val n = normalizza(nome)
    return n.length >= 4 && " $testoNormalizzato ".contains(" $n ")
}

/**
 * Le interruzioni che toccano i [tragitti]: per ogni mezzo, un avviso attivo che lo
 * interrompe sulla sua linea ([lineaApp]: l'id della linea nell'app) o sulle fermate
 * dove si sale e si scende ([fermataApp]). Se l'avviso nomina fermate (o le dice nel
 * testo) si propone di evitare la fermata, altrimenti tutta la linea. Senza quelle
 * gia' [evitate], al massimo 3. [adesso] in secondi.
 */
fun interruzioniDeiTragitti(
    avvisi: List<AvvisoServizio>,
    tragitti: List<Tragitto>,
    evitate: List<LineaEvitata>,
    adesso: Long,
    lineaApp: (Tratto) -> String?,
    fermataApp: (Tappa) -> String?,
): List<Interruzione> {
    val attivi = avvisi.filter { it.attivo(adesso) && !it.generale && eUnaInterruzione(it) }
    if (attivi.isEmpty()) return emptyList()
    val gia = evitate.map { it.chiave }.toSet()
    val trovate = LinkedHashMap<String, Interruzione>()
    for (t in tragitti) {
        if (usaLineeEvitate(t, evitate)) continue
        for (m in t.mezzi) {
            val linea = lineaApp(m)
            val salita = fermataApp(m.da)
            val discesa = fermataApp(m.a)
            for (a in attivi) {
                val sullaLinea = linea != null && linea in a.linee
                val dettaglio = pulisciTestoAvviso(testoInLingua(a.titolo)).ifEmpty {
                    pulisciTestoAvviso(testoInLingua(a.testo)).lineSequence().firstOrNull().orEmpty()
                }.let { if (it.length > 200) it.take(199).trimEnd() + "…" else it }
                val testo = normalizza(a.titolo.values.joinToString(" ") + " " + a.testo.values.joinToString(" "))
                val fermate = buildList {
                    if (salita != null && salita in a.fermate && (a.linee.isEmpty() || sullaLinea)) add(m.da)
                    if (discesa != null && discesa in a.fermate && (a.linee.isEmpty() || sullaLinea)) add(m.a)
                    // l'avviso e' sulla linea ma dice la fermata solo nel testo
                    if (isEmpty() && sullaLinea) {
                        if (nominaFermata(testo, m.da.nome)) add(m.da)
                        if (nominaFermata(testo, m.a.nome)) add(m.a)
                    }
                }
                if (fermate.isNotEmpty()) {
                    for (tappa in fermate) {
                        val f = fermataDelTratto(tappa, m)
                        if (f.chiave in gia || f.chiave in trovate) continue
                        val titolo = TestiInterruzioni.chiusa(f.nome)
                        trovate[f.chiave] = Interruzione(f, titolo, dettaglio, "$titolo. $dettaglio")
                    }
                } else if (sullaLinea && a.fermate.isEmpty()) {
                    val l = lineaDelTratto(m)
                    if (l.chiave in gia || l.chiave in trovate) continue
                    val titolo = TestiInterruzioni.sospesa(l.nome)
                    trovate[l.chiave] = Interruzione(l, titolo, dettaglio, "$titolo. $dettaglio")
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

/** Le interruzioni dei tragitti trovati (vuoto senza rete o con un errore: non devono fermare i risultati). */
suspend fun interruzioniPerTragitti(orario: Orario?, tragitti: List<Tragitto>, evitate: List<LineaEvitata>): List<Interruzione> = try {
    if (tragitti.isEmpty()) {
        emptyList()
    } else {
        val avvisi = AvvisiRoma.tutti()
        if (avvisi.isEmpty()) {
            emptyList()
        } else {
            withContext(dispatcherDati) {
                interruzioniDeiTragitti(
                    avvisi, tragitti.take(10), evitate, adessoMs() / 1000,
                    { lineaAppDelTratto(it, orario) }, { fermataAppDellaTappa(it, orario) },
                )
            }
        }
    }
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    emptyList()
}
