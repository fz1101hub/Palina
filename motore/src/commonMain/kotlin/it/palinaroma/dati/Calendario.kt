package it.palinaroma.dati

import kotlinx.coroutines.CancellationException

/*
 * "Quando uscire" dagli appuntamenti del calendario (Impostazioni, spento finche' non lo
 * si accende: serve il permesso di leggere il calendario). Se un appuntamento delle prossime
 * ore ha un indirizzo, Palina cerca il tragitto e dice a che ora uscire, in Home e con una
 * notifica. Il titolo e le note restano nel telefono: a Transitous va solo l'indirizzo, come
 * quando lo si scrive in "Come arrivo".
 */

/** Un appuntamento letto dal calendario del telefono. Orari in millisecondi. */
data class Appuntamento(val id: String, val titolo: String, val luogo: String, val inizio: Long, val fine: Long, val tuttoIlGiorno: Boolean)

/** Quanto avanti si guarda. */
const val ORE_CALENDARIO = 18

/** Indirizzi che non sono posti dove andare: riunioni in linea, telefonate. */
private val IN_LINEA = Regex("https?:|www\\.|\\bzoom\\b|\\bmeet\\b|\\bteams\\b|\\bskype\\b|\\bwebex\\b|\\bonline\\b|\\bda remoto\\b|\\btelefon|\\bcall\\b|@", RegexOption.IGNORE_CASE)

/** Gli appuntamenti delle prossime ore con un posto dove andare, dal primo. */
fun appuntamentiUtili(tutti: List<Appuntamento>, adessoMs: Long): List<Appuntamento> =
    tutti.filter { a ->
        !a.tuttoIlGiorno && a.luogo.trim().length >= 4 && !IN_LINEA.containsMatchIn(a.luogo) &&
            a.inizio > adessoMs && a.inizio - adessoMs <= ORE_CALENDARIO * 3600_000L
    }.sortedBy { it.inizio }.distinctBy { it.inizio.toString() + "|" + it.titolo }.take(3)

/** Quando uscire per un appuntamento. */
data class PartenzaAppuntamento(
    val id: String,
    /** "Dentista · 15:00". */
    val titolo: String,
    /** "Esci alle 14:22". */
    val esci: String,
    /** "64 → Metro B · 1 cambio · 32 min · arrivi 14:54". */
    val viaggio: String,
    val partenza: Long,
    val inizio: Long,
    /** Quando mandare la notifica (0: ormai e' tardi). */
    val avvisoAlle: Long,
    val avvisoTitolo: String,
    val avvisoTesto: String,
    /** "Come arrivo" verso l'appuntamento, arrivando in tempo (vedi [leggiVai]). */
    val apri: String,
    val perVoce: String,
)

object TestiCalendario {
    val TITOLO: String get() = tx("Quando uscire per gli appuntamenti")
    val SPIEGAZIONE: String get() = tx("Se un appuntamento del calendario ha un indirizzo, Palina ti dice a che ora uscire. Il titolo e le note restano nel telefono: per cercare il tragitto va a Transitous solo l'indirizzo.")
    val SEZIONE: String get() = tx("Dal calendario")
    val NEGATO: String get() = tx("Serve il permesso di leggere il calendario: puoi darlo dalle impostazioni del telefono.")
    fun codice(id: String): String = "calendario-$id"
}

/** Le partenze calcolate, da salvare: la notifica arriva anche senza rete. */
object CodificaAppuntamenti {
    fun scrivi(elenco: List<PartenzaAppuntamento>): String = ScriviJson.testo(
        elenco.map {
            mapOf(
                "id" to it.id, "titolo" to it.titolo, "esci" to it.esci, "viaggio" to it.viaggio, "partenza" to it.partenza, "inizio" to it.inizio,
                "avvisoAlle" to it.avvisoAlle, "avvisoTitolo" to it.avvisoTitolo, "avvisoTesto" to it.avvisoTesto, "apri" to it.apri, "voce" to it.perVoce,
            )
        },
    )

    fun leggi(testo: String?): List<PartenzaAppuntamento> = runCatching {
        (Json.leggi(testo?.takeIf { it.isNotBlank() } ?: return emptyList()) as? List<*>).orEmpty().mapNotNull { v ->
            val o = v.comeOggetto()
            PartenzaAppuntamento(
                o.testo("id") ?: return@mapNotNull null, o.testo("titolo").orEmpty(), o.testo("esci").orEmpty(), o.testo("viaggio").orEmpty(),
                o.numero("partenza")?.toLong() ?: 0L, o.numero("inizio")?.toLong() ?: 0L, o.numero("avvisoAlle")?.toLong() ?: 0L,
                o.testo("avvisoTitolo").orEmpty(), o.testo("avvisoTesto").orEmpty(), o.testo("apri").orEmpty(), o.testo("voce").orEmpty(),
            )
        }
    }.getOrDefault(emptyList())
}

/** Quelli ancora da dire o da vedere: non si e' ancora usciti. */
fun appuntamentiInVista(elenco: List<PartenzaAppuntamento>, adessoMs: Long): List<PartenzaAppuntamento> =
    elenco.filter { it.partenza > adessoMs - 5 * 60_000 }

/** Si arriva cinque minuti prima, e la notifica arriva dieci minuti prima di uscire. */
private const val MARGINE_ARRIVO_MS = 5 * 60_000L
private const val ANTICIPO_USCITA_MS = 10 * 60_000L

/** Oltre 80 km da Roma l'indirizzo e' di un'altra citta' (o e' stato capito male). */
private const val LONTANO_DA_ROMA = 80_000.0

/** Gli indirizzi gia' cercati: lo stesso appuntamento si guarda tante volte in un giorno. */
private val indirizzi = HashMap<String, Luogo?>()

/** Il posto di un appuntamento: "Studio Rossi, Via Nazionale 10" -> le coordinate. Null se Transitous non lo trova. */
private suspend fun luogoDaIndirizzo(testo: String): Luogo? {
    val chiave = testo.replace('\n', ' ').trim()
    if (chiave in indirizzi) return indirizzi[chiave]
    // prima tutto, poi senza quello che viene prima della virgola (il nome dello studio)
    val prove = listOf(chiave, chiave.substringAfter(',', "").trim()).filter { it.length >= 4 }.distinct()
    var trovato: Luogo? = null
    for (p in prove) {
        trovato = Transitous.cerca(p.take(120), null).firstOrNull { distanzaMetri(it.lat, it.lon, Transitous.ROMA.lat, Transitous.ROMA.lon) < LONTANO_DA_ROMA }
        if (trovato != null) break
    }
    if (indirizzi.size > 40) indirizzi.clear()
    indirizzi[chiave] = trovato
    return trovato
}

/** La carta di un appuntamento dal suo tragitto. */
fun partenzaAppuntamento(a: Appuntamento, luogo: Luogo, t: Tragitto): PartenzaAppuntamento {
    val p = partenzeDaTragitti(a.id, listOf(t), t.partenza).first()
    val esci = tx("Esci alle {0}", oraARoma(t.partenza))
    val titolo = primiCaratteri(a.titolo.trim().ifEmpty { tx("Appuntamento") }, 60) + " · " + oraARoma(a.inizio)
    val viaggio = testoViaggio(p) + " · " + tx("arrivi {0}", oraARoma(t.arrivo))
    return PartenzaAppuntamento(
        id = a.id, titolo = titolo, esci = esci, viaggio = viaggio, partenza = t.partenza, inizio = a.inizio,
        avvisoAlle = t.partenza - ANTICIPO_USCITA_MS,
        avvisoTitolo = titolo, avvisoTesto = "$esci: $viaggio",
        apri = scriviVai(luogo, a.inizio - MARGINE_ARRIVO_MS),
        perVoce = "$titolo. $esci. $viaggio.",
    )
}

/**
 * Quando uscire per i prossimi appuntamenti, da [posizione]. Quelli di cui non si trova
 * l'indirizzo, o a due passi, non ci sono; senza posizione nessuno.
 */
suspend fun partenzeAppuntamenti(orario: Orario?, appuntamenti: List<Appuntamento>, posizione: Punto?, adessoMs: Long): List<PartenzaAppuntamento> {
    if (posizione == null) return emptyList()
    val da = Luogo(tx("La mia posizione"), "", posizione.lat, posizione.lon, TipoLuogo.POSIZIONE)
    val trovate = ArrayList<PartenzaAppuntamento>()
    for (a in appuntamentiUtili(appuntamenti, adessoMs)) {
        try {
            val luogo = luogoDaIndirizzo(a.luogo) ?: continue
            if (metriVicini(da.lat, da.lon, luogo.lat, luogo.lon) < 400) continue
            val esito = cercaTragitti(da, luogo, a.inizio - MARGINE_ARRIVO_MS, true, orario)
            val t = esito.tragitti.filter { it.arrivo <= a.inizio && it.partenza >= adessoMs - 60_000 }.maxByOrNull { it.partenza }
                ?: esito.soloAPiedi?.takeIf { it.partenza >= adessoMs - 60_000 } ?: continue
            trovate += partenzaAppuntamento(a, luogo, t)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // senza rete questo appuntamento si salta: si riprova la volta dopo
        }
    }
    return trovate
}
