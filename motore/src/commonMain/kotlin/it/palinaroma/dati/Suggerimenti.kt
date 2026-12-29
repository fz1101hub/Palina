package it.palinaroma.dati

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/*
 * I suggerimenti alla fermata: "Fai prima a piedi" (a pochi minuti c'e' una linea che va dalla stessa parte
 * e arriva prima) e "Aspetta il prossimo" (questo e' pieno, quello dopo e' vicino e piu' vuoto). Si
 * spengono dalle Impostazioni.
 */

/** La scelta delle Impostazioni: l'app la salva e la rimette all'avvio. */
object OpzioniFermata {
    var suggerimenti: Boolean = true

    /** Per le prove delle schermate: consigli finti, perche' quelli veri dipendono dal traffico. */
    var prova: Boolean = false
}

object TestiSuggerimenti {
    val TITOLO: String get() = tx("Suggerimenti alla fermata")
    val SPIEGAZIONE: String get() = tx("Quando conviene camminare fino a un'altra fermata, o lasciar passare un mezzo pieno perché il prossimo è vicino.")
    val A_PIEDI: String get() = tx("Fai prima a piedi")
}

// --- questo e' pieno

/** Quanto puo' farsi aspettare quello dopo (minuti). */
private const val PROSSIMO_SE_PIENO = 10
private const val PROSSIMO_SE_IN_PIEDI = 6

/** Senza sapere quanto e' pieno quello dopo, deve essere proprio vicino. */
private const val PROSSIMO_IGNOTO = 5

/** "Questo è pieno: il prossimo, 4 min dopo, ha posti liberi." Null se conviene salire (o non si sa). [adesso] in secondi. */
fun aspettaIlProssimo(a: Arrivo, adesso: Long): String? {
    val primo = a.passaggi.getOrNull(0) ?: return null
    val dopo = a.passaggi.getOrNull(1) ?: return null
    if (OpzioniFermata.prova && primo.avviso == null) return tx("Questo è pieno: il prossimo passa {0} min dopo ({1}).", minutiAttesa(dopo.orario, primo.orario).coerceAtLeast(1), tx("posti liberi"))
    if (primo.avviso != null || dopo.avviso != null || !primo.tracciato || !dopo.tracciato || primo.orario - adesso > 15 * 60) return null
    val qui = livelloAffollamento(primo.affollamento)
    val poi = livelloAffollamento(dopo.affollamento)
    val minuti = ((dopo.orario - primo.orario) / 60.0).let { kotlin.math.round(it).toInt() }.coerceAtLeast(1)
    val comeE = testoAffollamento(dopo.affollamento)
    val nonSale = primo.affollamento == 6 || primo.affollamento == 8
    return when {
        qui == 4 && poi in 1..3 && minuti <= PROSSIMO_SE_PIENO ->
            if (nonSale) tx("Questo non fa salire: il prossimo passa {0} min dopo ({1}).", minuti, comeE.orEmpty()) else tx("Questo è pieno: il prossimo passa {0} min dopo ({1}).", minuti, comeE.orEmpty())
        qui == 4 && poi == 0 && minuti <= PROSSIMO_IGNOTO ->
            if (nonSale) tx("Questo non fa salire: il prossimo passa {0} min dopo.", minuti) else tx("Questo è pieno: il prossimo passa {0} min dopo.", minuti)
        qui == 3 && poi in 1..2 && minuti <= PROSSIMO_SE_IN_PIEDI -> tx("Qui si sta in piedi: il prossimo passa {0} min dopo ({1}).", minuti, comeE.orEmpty())
        else -> null
    }
}

// --- fai prima a piedi

/** Il consiglio, pronto da mostrare. */
data class ConsiglioPiedi(
    /** La riga del tabellone a cui si riferisce ([chiaveArrivo]). */
    val riga: String,
    /** "Qui aspetti 18 min (64). A 5 min a piedi, da Argentina, parti tra 7 min (40): a Termini arrivi 9 min prima." */
    val testo: String,
    /** La fermata da raggiungere, e la linea da prendere li'. */
    val fermataId: String,
    val fermata: String,
    val lineaId: String,
    val lat: Double,
    val lon: Double,
    /** Quanti minuti si guadagnano. */
    val guadagno: Int,
)

/** Solo se l'attesa e' lunga vale la pena guardare intorno. */
private const val ATTESA_LUNGA_S = 10 * 60
private const val ATTESA_MASSIMA_S = 60 * 60

/** Se intanto passa altro, non si sa cosa si sta aspettando: si parla solo delle linee fissate. */
private const val QUALCOSA_PASSA_S = 8 * 60
private const val METRI_INTORNO = 450.0
private const val GUADAGNO_MINIMO_S = 5 * 60
private const val FERMATE_IN_COMUNE = 4

/** Dove si arriva dev'essere piu' in la' di una passeggiata. */
private const val LONTANO_ALMENO = 900.0

/** Due fermate cosi' vicine servono lo stesso posto. */
private const val STESSO_POSTO = 150.0

/** Le righe per cui ha senso cercare di meglio: attesa lunga, e le fissate se ce ne sono. */
fun attesePerConsiglio(arrivi: List<Arrivo>, fissate: Set<String>, adesso: Long): List<Arrivo> {
    val buoni = arrivi.filter { a ->
        a.direzione != null && Rete.di(a.lineaId) in listOf(Rete.ROMA, Rete.COTRAL_TRENI) && a.passaggi.firstOrNull()?.let { it.avviso == null && it.orario - adesso in ATTESA_LUNGA_S..ATTESA_MASSIMA_S } == true
    }
    val sue = buoni.filter { it.lineaId in fissate }
    if (fissate.isNotEmpty()) return sue
    val passaAltro = arrivi.any { a -> a.passaggi.any { it.orario - adesso in 0 until QUALCOSA_PASSA_S && it.avviso == null } }
    return if (passaAltro) emptyList() else buoni.sortedBy { it.passaggi.first().orario }.take(3)
}

/** Le fermate da guardare intorno a [fermata]: gli id, dalla piu' vicina. */
fun fermateIntorno(rete: ReteOraria, fermata: Fermata, stesse: Collection<String>): List<String> =
    rete.vicinoA(fermata.lat, fermata.lon, METRI_INTORNO).map { rete.fermate[it.first].id }.filter { it !in stesse }.take(25)

/**
 * Il miglior consiglio per le [attese] alla [fermata]. [vicine]: i passaggi in tempo reale delle fermate intorno;
 * la metro, che in tempo reale non c'e', si prende dall'orario. [stesse]: gli id della fermata (nelle stazioni unite piu' d'uno).
 */
fun consiglioPiedi(
    rete: ReteOraria,
    fermata: Fermata,
    stesse: Collection<String>,
    attese: List<Arrivo>,
    vicine: Map<String, List<Arrivo>>,
    adessoMs: Long,
    /** Le linee interrotte adesso e quelle evitate: non si propongono. */
    ferme: List<LineaEvitata> = emptyList(),
): ConsiglioPiedi? {
    val adesso = adessoMs / 1000
    val intorno = rete.vicinoA(fermata.lat, fermata.lon, METRI_INTORNO).filter { rete.fermate[it.first].id !in stesse }
    if (intorno.isEmpty()) return null
    var migliore: Pair<Int, ConsiglioPiedi>? = null
    for (a in attese) {
        val primo = a.passaggi.first().orario
        val inRete = rete.secondi(primo * 1000)
        // lo schema della linea che passa di qui, con piu' partenze
        val (schema, qui) = rete.schemi.asSequence().filter { it.linea.id == a.lineaId && it.direzione == a.direzione }
            .mapNotNull { s -> s.fermate.indexOfFirst { rete.fermate[it].id in stesse }.takeIf { it >= 0 && it < s.fermate.size - 1 }?.let { s to it } }
            .maxByOrNull { (s, _) -> s.partenze.size + if (s.capolinea == a.capolinea) 10_000 else 0 } ?: continue
        val corsa = corsaVicina(schema, qui, inRete) ?: continue
        val inizio = schema.passaggio(corsa, qui)
        /** Per ogni fermata vicina a una delle prossime della linea: quale, e quando ci si arriva (secondi epoch). */
        val dopo = HashMap<Int, Int>()
        for (j in qui + 1 until schema.fermate.size) {
            val f = rete.fermate[schema.fermate[j]]
            if (metriVicini(fermata.lat, fermata.lon, f.lat, f.lon) < LONTANO_ALMENO) continue
            for ((i, _) in rete.vicinoA(f.lat, f.lon, STESSO_POSTO)) dopo[i] = j
        }
        for ((vicina, metri) in intorno) {
            val v = rete.fermate[vicina]
            val aPiedi = secondiAPiedi(metri)
            for (codice in rete.passanoDa[vicina]) {
                val s = rete.schemi[codice / ReteOraria.PASSO]
                val pos = codice % ReteOraria.PASSO
                if (s.linea.id == a.lineaId || pos >= s.fermate.size - 1 || ferme.any { stessaLinea(s.linea, it) }) continue
                val m = (s.fermate.size - 1 downTo pos + 1).firstOrNull { s.fermate[it] in dopo } ?: continue
                val j = dopo.getValue(s.fermate[m])
                // un pezzo in comune di una o due fermate non aiuta chi va piu' in la'
                if (j - qui < FERMATE_IN_COMUNE && j < schema.fermate.size - 1) continue
                val metro = s.modo == "SUBWAY"
                val pronto = adesso + aPiedi + if (metro) 150 else 60
                val parte = if (metro) {
                    val da = rete.secondi(pronto * 1000)
                    s.primaCorsa(pos, da).takeIf { it >= 0 }?.let { rete.istante(s.passaggio(s.partenze[it], pos)) / 1000 }
                } else {
                    vicine[v.id].orEmpty().filter { it.lineaId == s.linea.id && it.direzione == s.direzione }
                        .flatMap { it.passaggi }.filter { it.tracciato && it.avviso == null && it.orario >= pronto }.minOfOrNull { it.orario }
                } ?: continue
                val sua = corsaVicina(s, pos, rete.secondi(parte * 1000)) ?: continue
                val suoViaggio = s.passaggio(sua, m) - s.passaggio(sua, pos)
                val viaggio = schema.passaggio(corsa, j) - inizio
                // una linea che gira in tondo torna vicino a dove si e': chi la prende li' non ci va cosi'
                if (viaggio > 1.8 * (suoViaggio + aPiedi) + 8 * 60) continue
                val arrivaCosi = parte + suoViaggio
                val arrivaPrima = primo + viaggio
                val guadagno = (arrivaPrima - arrivaCosi).toInt()
                if (guadagno < GUADAGNO_MINIMO_S) continue
                // a parita' si cammina meno
                val punti = guadagno - aPiedi / 3
                if (migliore != null && migliore.first >= punti) continue
                val nome = nomeCortoLinea(s.linea)
                migliore = punti to ConsiglioPiedi(
                    chiaveArrivo(a),
                    tx(
                        "Qui aspetti {1} min ({0}). A {2} min a piedi, da {3}, parti tra {5} min ({4}): a {6} arrivi {7} min prima.",
                        nomeCortoArrivo(a), minutiAttesa(primo, adesso), (aPiedi + 59) / 60, v.nome, nome, minutiAttesa(parte, adesso), rete.fermate[schema.fermate[j]].nome, guadagno / 60,
                    ),
                    v.id, v.nome, s.linea.id, v.lat, v.lon, guadagno / 60,
                )
            }
        }
    }
    return migliore?.second
}

/** La partenza dal capolinea della corsa che alla fermata [i] passa piu' vicino a [quando]. */
private fun corsaVicina(s: SchemaLinea, i: Int, quando: Int): Int? {
    val k = s.primaCorsa(i, quando)
    val candidati = listOfNotNull(k.takeIf { it >= 0 }, (if (k < 0) s.partenze.size else k).let { it - 1 }.takeIf { it >= 0 })
    return candidati.map { s.partenze[it] }.minByOrNull { kotlin.math.abs(s.passaggio(it, i) - quando) }
}

private fun nomeCortoLinea(l: Linea): String = if (l.id in LineeFerro.TUTTE) nomeLineaPerTe(l.id, null) else l.nome

private fun nomeCortoArrivo(a: Arrivo): String = if (a.lineaId in LineeFerro.TUTTE) nomeLineaPerTe(a.lineaId, null) else a.nomeLinea

/**
 * Cerca il consiglio per la fermata, con il tempo reale delle fermate intorno. Null se non serve o non si
 * riesce: e' un di piu', la schermata non lo aspetta.
 */
suspend fun cercaConsiglioPiedi(orario: Orario, fermataId: String, arrivi: List<Arrivo>, fissate: Set<String>, adessoMs: Long): ConsiglioPiedi? {
    if (OpzioniFermata.prova) return consiglioDiEsempio()
    val attese = attesePerConsiglio(arrivi, fissate, adessoMs / 1000)
    // nel browser leggere tutto l'orario ferma la pagina
    if (attese.isEmpty() || Collegamento.sistema == Sistema.WEB) return null
    return try {
        withContext(dispatcherDati) {
            val fermata = orario.fermata(fermataId)
            val rete = if (fermata == null) null else orario.caricaReteOraria(giornoDiServizio(adessoMs))
            if (fermata == null || rete == null) {
                null
            } else {
                val stesse = orario.stazioneUnita(fermataId)
                val vicine = CaricatoreArrivi().aggiorna(orario, emptyList(), fermateIntorno(rete, fermata, stesse), ArriviFermate()).perFermata
                // la metro viene dall'orario, che non sa se adesso e' ferma
                val ferme = lineeFerme(withTimeoutOrNull(3_000) { Infomobilita.inCorso() }, adessoMs) +
                    lineeEvitateAttive(OpzioniTragitti.lineeEvitate, adessoMs).filter { !it.eFermata }
                consiglioPiedi(rete, fermata, stesse, attese, vicine, adessoMs, ferme)
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
}

private fun consiglioDiEsempio() = ConsiglioPiedi(
    "", tx("Qui aspetti {1} min ({0}). A {2} min a piedi, da {3}, parti tra {5} min ({4}): a {6} arrivi {7} min prima.", "64", 18, 5, "Argentina", "40", 7, "Termini", 9),
    "70240", "Argentina", "40", 41.8955, 12.4769, 9,
)
