package it.palinaroma.dati

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/*
 * "Passando per...": un tragitto con una sosta in mezzo (la farmacia, la scuola). Transitous
 * sa passare solo per una fermata, non per un indirizzo: si cercano i due pezzi, il secondo
 * da quando si riparte, e si uniscono.
 */

/** Dove fermarsi lungo il tragitto e per quanti minuti. */
data class SostaRichiesta(val luogo: Luogo, val minuti: Int)

/** La sosta di un tragitto trovato: tra il tratto [tratto] - 1 e il tratto [tratto]. */
data class SostaTragitto(val nome: String, val arrivo: Long, val partenza: Long, val tratto: Int)

/** Quanto fermarsi: si riparte subito, o dopo un po'. */
fun minutiSosta(): List<Int> = listOf(0, 5, 10, 15, 30, 45, 60, 90, 120)

object TestiSosta {
    val AGGIUNGI: String get() = tx("Passa per…")
    val DURATA: String get() = tx("Quanto ti fermi")
    val TOGLI: String get() = tx("Togli la sosta")
    fun minuti(m: Int): String = when {
        m == 0 -> tx("Riparti subito")
        m < 60 -> tx("{0} min di sosta", m)
        m % 60 == 0 -> txn("{0} ora di sosta", "{0} ore di sosta", m / 60)
        else -> tx("{0} di sosta", testoDurata(m * 60))
    }

    /** "Passa per Farmacia · 15 min di sosta" (la scelta in cima ai tragitti). */
    fun etichetta(s: SostaRichiesta): String = tx("Passa per {0}", nomeBreve(s.luogo.nome)) + " · " + minuti(s.minuti)
}

private fun nomeBreve(nome: String): String = primiCaratteri(nome.substringBefore(",").trim(), 28)

/** "Sosta a Farmacia: 10:12 – 10:30". */
fun testoSosta(s: SostaTragitto): String = tx("Sosta a {0}: {1}", nomeBreve(s.nome), oraARoma(s.arrivo) + " – " + oraARoma(s.partenza))

/** I due pezzi in un tragitto solo. */
fun unisciConSosta(prima: Tragitto, dopo: Tragitto, sosta: SostaRichiesta): Tragitto = Tragitto(
    partenza = prima.partenza,
    arrivo = dopo.arrivo,
    durata = ((dopo.arrivo - prima.partenza) / 1000).toInt(),
    cambi = prima.cambi + dopo.cambi,
    tratti = prima.tratti + dopo.tratti,
    sosta = SostaTragitto(sosta.luogo.nome, prima.arrivo, dopo.partenza, prima.tratti.size),
)

/** Quanti primi pezzi si completano: una ricerca per ognuno. */
private const val PEZZI = 3

/** Un pezzo a piedi vale come gli altri se e' breve, o se non c'e' altro. */
private fun conPasseggiata(e: EsitoRicercaTragitti): List<Tragitto> {
    val piedi = e.soloAPiedi ?: return e.tragitti
    return if (e.tragitti.isEmpty() || piedi.durata <= 20 * 60) e.tragitti + piedi else e.tragitti
}

suspend fun cercaConSosta(
    partenza: Luogo?,
    arrivo: Luogo?,
    sosta: SostaRichiesta,
    istante: Long?,
    arrivaEntro: Boolean,
    orario: Orario?,
): EsitoRicercaTragitti = coroutineScope {
    val fermo = sosta.minuti * 60_000L
    // il pezzo da cui si comincia: il primo, o l'ultimo se conta l'ora d'arrivo
    val base = if (arrivaEntro) cercaTragitti(sosta.luogo, arrivo, istante, true, orario) else cercaTragitti(partenza, sosta.luogo, istante, false, orario)
    if (base.errore != null) return@coroutineScope base
    val pezzi = conPasseggiata(base).let { t ->
        if (arrivaEntro) t.sortedByDescending { it.partenza } else t.sortedBy { it.arrivo }
    }.take(PEZZI)
    val uniti = pezzi.map { p ->
        async {
            if (arrivaEntro) {
                val altro = cercaTragitti(partenza, sosta.luogo, p.partenza - fermo, true, orario)
                altro to conPasseggiata(altro).filter { it.arrivo <= p.partenza - fermo + 60_000 }.maxByOrNull { it.partenza }?.let { unisciConSosta(it, p, sosta) }
            } else {
                val altro = cercaTragitti(sosta.luogo, arrivo, p.arrivo + fermo, false, orario)
                altro to conPasseggiata(altro).filter { it.partenza >= p.arrivo + fermo - 60_000 }.minByOrNull { it.arrivo }?.let { unisciConSosta(p, it, sosta) }
            }
        }
    }.awaitAll()
    val tragitti = senzaPeggiori(uniti.mapNotNull { it.second })
    if (tragitti.isEmpty()) uniti.firstOrNull { it.first.errore != null }?.let { return@coroutineScope it.first }
    val altri = uniti.map { it.first }
    EsitoRicercaTragitti(
        tragitti = tragitti,
        soloAPiedi = null,
        cursorePrima = null,
        cursoreDopo = null,
        calcolatoAlle = adessoMs(),
        errore = null,
        evitateUsate = (base.evitateUsate + altri.flatMap { it.evitateUsate }).distinctBy { it.chiave },
        nota = base.nota ?: altri.firstNotNullOfOrNull { it.nota },
    )
}

/** Due primi pezzi possono portare allo stesso secondo: resta chi parte piu' tardi. */
private fun senzaPeggiori(tragitti: List<Tragitto>): List<Tragitto> =
    tragitti.distinctBy { it.chiave }.filter { t ->
        tragitti.none { a -> a !== t && a.partenza >= t.partenza && a.arrivo <= t.arrivo && (a.partenza > t.partenza || a.arrivo < t.arrivo) }
    }.sortedBy { it.partenza }

/**
 * La ricerca della schermata "Come arrivo": con la sosta, se c'e', e con il meteo (se
 * piove i tragitti con meno strada a piedi vengono per primi).
 */
suspend fun cercaPerSchermata(
    partenza: Luogo?,
    arrivo: Luogo?,
    sosta: SostaRichiesta?,
    istante: Long?,
    arrivaEntro: Boolean,
    orario: Orario?,
): EsitoRicercaTragitti = coroutineScope {
    val pioggia = async { OpzioniTragitti.conPioggia && Meteo.piove(istante ?: adessoMs()) }
    val esito = if (sosta == null || !sosta.luogo.haCoordinate) cercaTragitti(partenza, arrivo, istante, arrivaEntro, orario)
    else cercaConSosta(partenza, arrivo, sosta, istante, arrivaEntro, orario)
    // se gli orari sono gia' pronti il meteo non li fa aspettare: al massimo un paio di secondi (vedi Meteo)
    if (esito.errore == null && pioggia.await()) esito.copy(piove = true) else esito.also { pioggia.cancel() }
}

/** Le note da leggere sopra i risultati: senza rete, pioggia. */
fun noteRicerca(e: EsitoRicercaTragitti, ordine: String): List<String> =
    listOfNotNull(e.nota, TestiPioggia.NOTA.takeIf { e.piove && ordine.isEmpty() && e.tragitti.size > 1 })
