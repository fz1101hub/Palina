package it.palinaroma.dati

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

/*
 * Il piano B: la metro di un tragitto salvato si ferma, e nella notifica (e in
 * Home) c'e' gia' come andarci lo stesso: "Casa → Lavoro: 70 → 23 · 48 min, arrivi
 * 14 min dopo". Si cerca due volte, com'e' adesso e senza la linea ferma.
 */

data class PianoB(
    val tragitto: TragittoSalvato,
    /** Cosa si evita: la linea ferma o la stazione chiusa. */
    val evitate: List<LineaEvitata>,
    /** "70 → 23 · 1 cambio · 48 min". */
    val viaggio: String,
    /** Quanti minuti dopo si arriva rispetto a com'era (0: uguale o prima). */
    val minutiInPiu: Int,
    /** Quando uscire, in millisecondi. */
    val partenza: Long,
) {
    /** "70 → 23 · 1 cambio · 48 min (arrivi 14 min dopo)". */
    val dettaglio: String get() = viaggio + if (minutiInPiu > 0) " (" + tx("arrivi {0} min dopo", minutiInPiu) + ")" else ""

    /** "Piano B per Casa → Lavoro: 70 → 23 · 1 cambio · 48 min (arrivi 14 min dopo)", nella notifica. */
    val testo: String get() = tx("Piano B per {0}: {1}", tragitto.nome, dettaglio)

    /** "Piano B · Casa → Lavoro", in Home. */
    val titolo: String get() = tx("Piano B") + " · " + tragitto.nome

    /** "Senza Metro A · esci alle 21:31": sotto il titolo in Home. */
    val senza: String get() = evitate.joinToString(" · ") { it.etichetta } + " · " + tx("esci alle {0}", oraARoma(partenza))

    /** Cosa aprire: il tragitto salvato, senza la linea ferma (vedi [leggiPianoB]). */
    val apri: String get() = PIANO_B + tragitto.id + "|" + CodificaLineeEvitate.scrivi(evitate)
}

const val PIANO_B = "pianob:"

/** Il tragitto salvato e cosa evitare, da quello che apre una notifica del piano B; null se non lo e'. */
data class RichiestaPianoB(val tragittoId: String, val evitate: List<LineaEvitata>)

fun leggiPianoB(testo: String): RichiestaPianoB? {
    if (!testo.startsWith(PIANO_B)) return null
    val resto = testo.removePrefix(PIANO_B)
    val id = resto.substringBefore('|').ifEmpty { return null }
    return RichiestaPianoB(id, CodificaLineeEvitate.leggi(resto.substringAfter('|', "")))
}

/** Un guasto dura poco: la linea del piano B si evita per tre ore, non per 24. */
private const val ORE_PIANO_B = 3

/** Le linee evitate con in piu' quelle del piano B, che tornano da sole dopo tre ore (quelle gia' evitate restano come sono). */
fun conPianoB(evitate: List<LineaEvitata>, piano: List<LineaEvitata>, adessoMs: Long): List<LineaEvitata> {
    val attive = lineeEvitateAttive(evitate, adessoMs)
    val gia = attive.map { it.chiave }.toSet()
    return attive + piano.filter { it.chiave !in gia }.map { it.copy(dalMs = adessoMs - DURATA_LINEE_EVITATE_MS + ORE_PIANO_B * 3_600_000L) }
}

/** Il tragitto salvato usa una di queste linee (dalle ultime partenze calcolate)? Se non si e' mai calcolato, forse. */
private fun puoUsare(t: TragittoSalvato, partenze: Map<String, PartenzeTragitto>, nomi: Set<String>): Boolean {
    val linee = partenze[t.id]?.partenze?.flatMap { it.linee }.orEmpty()
    return linee.isEmpty() || linee.any { it in nomi }
}

/** Quanti tragitti salvati al massimo: sono due ricerche per ognuno. */
private const val PIANI_AL_MASSIMO = 2

/**
 * I piani B per i tragitti salvati che adesso usano una linea di [chiuse] (id
 * dell'app) sulla tratta ferma. [posizione] serve a quelli che partono da "La mia
 * posizione". Vuoto se nessuno, senza rete o se ci vuole piu' di [attesaMs].
 */
suspend fun pianiB(
    orario: Orario?,
    salvati: List<TragittoSalvato>,
    partenze: Map<String, PartenzeTragitto>,
    posizione: Punto?,
    chiuse: Set<String>,
    attesaMs: Long = 20_000,
): List<PianoB> {
    val nomi = chiuse.map { nomeLineaPerTe(it, orario) }.toSet()
    val possibili = salvati.filter { puoUsare(it, partenze, nomi) }.take(PIANI_AL_MASSIMO)
    if (possibili.isEmpty() || chiuse.isEmpty()) return emptyList()
    val piani = ArrayList<PianoB>()
    withTimeoutOrNull(attesaMs) {
        for (t in possibili) {
            try {
                pianoB(orario, t, posizione)?.let { piani += it }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // senza un tragitto la notifica dice solo cosa e' chiuso
            }
        }
    }
    return piani
}

private suspend fun pianoB(orario: Orario?, t: TragittoSalvato, posizione: Punto?): PianoB? {
    val partenza = if (t.partenza.tipo == TipoLuogo.POSIZIONE) {
        posizione?.let { Luogo(tx("La mia posizione"), "", it.lat, it.lon, TipoLuogo.POSIZIONE) } ?: return null
    } else {
        t.partenza
    }
    val adesso = cercaTragitti(partenza, t.arrivo, null, false, orario).tragitti
    if (adesso.isEmpty()) return null
    val evitate = interruzioniPerTragitti(orario, adesso, lineeEvitateAttive(OpzioniTragitti.lineeEvitate, adessoMs())).map { it.evitata }
    // conta solo se il tragitto migliore passa di li': gli altri vanno gia' bene
    val migliore = adesso.minBy { it.arrivo }
    val sue = evitate.filter { usaLineeEvitate(migliore, listOf(it)) }
    if (sue.isEmpty()) return null
    val senza = cercaTragitti(partenza, t.arrivo, null, false, orario, sue).tragitti
    return scegliPianoB(t, sue, migliore, senza)
}

/** Un cambio in piu' vale se fa arrivare almeno cinque minuti prima: con la metro ferma i bus sono pieni e lenti. */
private const val MINUTI_PER_CAMBIO = 5

/** Il migliore tra quelli [senza] la linea ferma (il primo ad arrivare, ma con pochi cambi), confrontato con [com] era. */
fun scegliPianoB(t: TragittoSalvato, evitate: List<LineaEvitata>, com: Tragitto, senza: List<Tragitto>): PianoB? {
    val b = senza.filter { !usaLineeEvitate(it, evitate) }.minByOrNull { it.arrivo + it.cambi * MINUTI_PER_CAMBIO * 60_000L } ?: return null
    val p = partenzeDaTragitti(t.id, listOf(b), b.partenza).firstOrNull() ?: return null
    return PianoB(t, evitate, testoViaggio(p), ((b.arrivo - com.arrivo) / 60_000).toInt().coerceAtLeast(0), b.partenza)
}

/** Aggiunge i piani B alle notifiche delle linee ferme: toccandole si apre il tragitto gia' senza quella linea. */
suspend fun conPianiB(
    notifiche: List<NotificaAvviso>,
    orario: Orario?,
    salvati: List<TragittoSalvato>,
    partenze: Map<String, PartenzeTragitto>,
    posizione: Punto?,
): List<NotificaAvviso> {
    val chiuse = notifiche.flatMap { it.chiuse }.toSet()
    if (chiuse.isEmpty() || salvati.isEmpty()) return notifiche
    val piani = pianiB(orario, salvati, partenze, posizione, chiuse)
    if (piani.isEmpty()) return notifiche
    // una notifica sola per linea ferma ne parla: la prima
    var dati = false
    return notifiche.map { n ->
        if (n.chiuse.isEmpty() || dati) n
        else {
            dati = true
            n.copy(testo = n.testo + "\n" + piani.joinToString("\n") { it.testo }, apri = piani.first().apri)
        }
    }
}

/** [Punto] da due numeri, o null (iPhone). */
fun puntoOppureNiente(c: Boolean, lat: Double, lon: Double): Punto? = if (c) Punto(lat, lon) else null

/** I piani B in Home, finche' una linea dei tragitti salvati e' ferma. */
suspend fun pianiBInVista(
    orario: Orario?,
    salvati: List<TragittoSalvato>,
    partenze: Map<String, PartenzeTragitto>,
    posizione: Punto?,
    adessoMs: Long,
): List<PianoB> = try {
    val oggi = giornoARoma(adessoMs).toString()
    val chiuse = if (salvati.isEmpty()) emptySet() else {
        ancoraValide(Infomobilita.inCorso().orEmpty()).filter { !it.annunciata(oggi) }.flatMap { n -> n.stati.keys.filter { n.chiude(it) } }.toSet()
    }
    if (chiuse.isEmpty()) emptyList() else pianiB(orario, salvati, partenze, posizione, chiuse)
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    emptyList()
}
