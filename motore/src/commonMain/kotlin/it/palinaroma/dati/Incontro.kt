package it.palinaroma.dati

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.max

/*
 * "Dove ci vediamo": due persone partono da due posti, e Palina propone le stazioni e i nodi
 * comodi per tutte e due. Si calcola nel telefono con l'orario programmato (nessuno sa dove
 * sono le due persone): dai due punti si guarda quando si arriva a ogni fermata di Roma.
 */

/** Un posto dove vedersi. */
data class PostoIncontro(
    val luogo: Luogo,
    /** "Piramide". */
    val nome: String,
    /** "Tu 24 min con Metro B · l'altra persona 22 min con 3". */
    val testo: String,
    /** Quando ci sono tutti e due ("entro le 18:52"). */
    val ora: String,
    /** Il messaggio da mandare all'altra persona. */
    val messaggio: String,
    val minutiMiei: Int,
    val minutiSuoi: Int,
    /** L'istante di partenza, per aprire il tragitto. */
    val partenza: Long,
)

/** [messaggio]: perche' non c'e' niente (allora [posti] e' vuoto). */
data class EsitoIncontro(val posti: List<PostoIncontro>, val messaggio: String?)

object TestiIncontro {
    val TITOLO: String get() = tx("Dove ci vediamo")
    val SPIEGAZIONE: String get() = tx("Due punti di partenza: Palina propone le fermate comode per tutti e due. Si calcola nel telefono, con gli orari programmati.")
    val TU: String get() = tx("Tu parti da")
    val ALTRO: String get() = tx("L'altra persona parte da")
    val CERCA: String get() = tx("Trova un posto")
    val MANDA: String get() = tx("Mandalo all'altra persona")
    val TRAGITTO: String get() = tx("Il tuo tragitto")
}

/** Due posti da proporre distano almeno cosi': se no sono lo stesso posto. */
private const val DISTANZA_POSTI = 900.0

/** Un nodo: una stazione, o una fermata da cui passano almeno tante linee. */
private const val LINEE_DI_UN_NODO = 7

private const val VICINI_DAVVERO = 900.0

/** Una fermata di bus vale come una stazione solo se fa guadagnare almeno sei minuti: "alla metro" si capisce al volo. */
private const val COSTO_FERMATA_S = 6 * 60

/** Le fermate dove ha senso vedersi, e quanto costano in piu': stazioni di metro e ferrovie, e i nodi dei bus. */
private fun nodi(rete: ReteOraria): List<Pair<Int, Int>> = rete.fermate.indices.mapNotNull { f ->
    val linee = rete.passanoDa[f].map { rete.schemi[it / ReteOraria.PASSO].linea }.distinctBy { it.id }
    when {
        linee.any { it.tipo in 1..2 } -> f to 0
        linee.count { !eNotturno("BUS", it.nome) } >= LINEE_DI_UN_NODO -> f to COSTO_FERMATA_S
        else -> null
    }
}

/** Quanto pesa un posto: chi arriva dopo, e un po' la differenza tra i due (meglio 25 e 25 che 10 e 28). */
private fun peso(mio: Int, suo: Int): Int = max(mio, suo) + abs(mio - suo) / 3

fun incontri(rete: ReteOraria, evitate: List<LineaEvitata>, mio: Luogo, suo: Luogo, istante: Long, quanti: Int = 4): List<PostoIncontro> {
    val cerca = CercaLocale(rete, evitate)
    val dalMio = cerca.arriviOvunque(Punto(mio.lat, mio.lon), istante)
    val dalSuo = cerca.arriviOvunque(Punto(suo.lat, suo.lon), istante)
    val parte = rete.secondi(istante)
    val scelti = ArrayList<PostoIncontro>()
    val candidati = nodi(rete).filter { (f, _) -> dalMio[f] < Int.MAX_VALUE / 4 && dalSuo[f] < Int.MAX_VALUE / 4 }
        .map { (f, costo) -> f to peso(dalMio[f] - parte, dalSuo[f] - parte) + costo }.sortedBy { it.second }
    val migliore = candidati.firstOrNull()?.second ?: return emptyList()
    for ((f, p) in candidati) {
        // oltre un quarto d'ora in piu' del migliore non e' una proposta
        if (scelti.size >= quanti || p > migliore + 15 * 60) break
        val x = rete.fermate[f]
        if (scelti.any { metriVicini(it.luogo.lat, it.luogo.lon, x.lat, x.lon) < DISTANZA_POSTI }) continue
        val luogo = Luogo(x.nome, "", x.lat, x.lon, TipoLuogo.FERMATA)
        val io = come(cerca, mio, luogo, istante) ?: continue
        val lui = come(cerca, suo, luogo, istante) ?: continue
        val nome = x.nome
        val ora = oraARoma(istante + max(io.second, lui.second) * 60_000L)
        scelti += PostoIncontro(
            luogo, nome,
            tx("Tu {0} min{1} · l'altra persona {2} min{3}", io.second, con(io.first), lui.second, con(lui.first)),
            tx("ci siete tutti e due per le {0}", ora),
            tx("Ci vediamo a {0} verso le {1}? Tu ci metti {2} minuti{3}, io {4}.", nome, ora, lui.second, con(lui.first), io.second),
            io.second, lui.second, istante,
        )
    }
    return scelti
}

private fun con(mezzi: String): String = if (mezzi.isEmpty()) " " + tx("a piedi") else " " + tx("con {0}", mezzi)

/** I mezzi e i minuti (attesa compresa) per arrivare a [a]; null se non ci si arriva. */
private fun come(cerca: CercaLocale, da: Luogo, a: Luogo, istante: Long): Pair<String, Int>? {
    val metri = metriVicini(da.lat, da.lon, a.lat, a.lon)
    val aPiedi = if (metri < 1_500) minutiDaMetri(metri) else null
    val t = cerca.tragitti(da, a, istante, false, quanti = 3).minByOrNull { it.arrivo }
    val col = t?.let { it.mezzi.joinToString(" + ") { m -> m.linea.ifEmpty { m.nomeMezzo } } to (((it.arrivo - istante) + 59_999) / 60_000).toInt() }
    return if (aPiedi != null && (col == null || aPiedi <= col.second)) "" to aPiedi else col
}

private fun minutiDaMetri(metri: Double): Int = max(1, (secondiAPiedi(metri) + 59) / 60)

/** "Dove ci vediamo" tra [mio] e [suo], partendo a [istante] (null: adesso). */
suspend fun doveCiVediamo(orario: Orario, mio: Luogo, suo: Luogo, istante: Long?): EsitoIncontro = withContext(dispatcherDati) {
    try {
        if (!mio.haCoordinate || !suo.haCoordinate) return@withContext EsitoIncontro(emptyList(), tx("Non riesco a leggere la tua posizione: attiva la localizzazione e riprova."))
        val quando = istante ?: adessoMs()
        if (metriVicini(mio.lat, mio.lon, suo.lat, suo.lon) < VICINI_DAVVERO) {
            return@withContext EsitoIncontro(emptyList(), tx("Siete già vicini: a piedi bastano {0} minuti.", minutiDaMetri(metriVicini(mio.lat, mio.lon, suo.lat, suo.lon))))
        }
        val rete = orario.caricaReteOraria(giornoDiServizio(quando)) ?: return@withContext EsitoIncontro(emptyList(), TestiUltimoMezzo.ORARIO_VECCHIO)
        val posti = incontri(rete, lineeEvitateAttive(OpzioniTragitti.lineeEvitate, adessoMs()), mio, suo, quando)
        EsitoIncontro(posti, if (posti.isEmpty()) tx("A quest'ora non trovo un posto dove arrivate tutti e due con i mezzi di Roma.") else null)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        EsitoIncontro(emptyList(), tx("Non riesco a calcolarlo: riprova."))
    }
}
