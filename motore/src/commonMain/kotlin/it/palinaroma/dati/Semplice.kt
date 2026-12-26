package it.palinaroma.dati

import it.palinaroma.ponte.PassoViaggio
import it.palinaroma.ponte.VIAGGIO_ENTRO_MS
import it.palinaroma.ponte.statoViaggio
import it.palinaroma.ponte.testoJson
import it.palinaroma.ponte.viaggioDaTragitto
import kotlinx.coroutines.CancellationException

/*
 * La modalita' semplice: al posto della Home pochi pulsanti grandi ("Portami a casa", "I bus
 * qui vicino", i posti salvati). Il tragitto lo sceglie Palina: il piu' facile, non per forza
 * il piu' veloce; poi parte il viaggio guidato.
 */

object TestiSemplice {
    val TITOLO: String get() = tx("Modalità semplice")
    val SPIEGAZIONE: String get() = tx("Pochi pulsanti grandi al posto della schermata di sempre: «Portami a casa», i bus qui vicino, i tuoi posti. Il percorso più facile lo sceglie Palina e poi ti guida passo passo.")
    val A_CASA: String get() = tx("Portami a casa")
    val CASA_DA_DIRE: String get() = tx("Prima dimmi dov'è casa")
    val BUS: String get() = tx("I bus qui vicino")
    val DOVE: String get() = tx("Voglio andare a…")
    val COMINCIA: String get() = tx("Comincia")
    val ALTRI: String get() = tx("Altri percorsi")
    val CERCO: String get() = tx("Cerco il percorso più facile…")
    val ESCI: String get() = tx("Torna a Palina completa")
    val ESCI_DOMANDA: String get() = tx("Vuoi tornare alla schermata completa? Puoi rimettere quella semplice dalle Impostazioni.")
    fun verso(nome: String): String = tx("Verso {0}", nome)
}

/** Cambiare mezzo costa fatica: ogni cambio vale otto minuti, ogni minuto a piedi oltre i cinque vale doppio. */
private const val COSTO_CAMBIO = 8

/** Il tragitto piu' facile tra quelli trovati: pochi cambi e poca strada a piedi, senza aspettare troppo. */
fun tragittoSemplice(elenco: List<Tragitto>): Tragitto? {
    val primo = elenco.minOfOrNull { it.arrivo } ?: return null
    return elenco.minByOrNull { t -> (t.arrivo - primo) / 60_000 + t.cambi * COSTO_CAMBIO + maxOf(0, t.minutiAPiedi - 5) }
}

/** Oltre questa attesa si guarda anche la strada a piedi. */
private const val ATTESA_LUNGA_MS = 45 * 60_000L

/** [mezzi] o [aPiedi]: a piedi se i mezzi non ci sono, o se fanno aspettare tanto e a piedi si arriva prima (la notte). */
fun oAPiedi(mezzi: Tragitto?, aPiedi: Tragitto?, daMs: Long): Tragitto? = when {
    mezzi == null -> aPiedi
    aPiedi != null && mezzi.partenza - daMs > ATTESA_LUNGA_MS && aPiedi.arrivo < mezzi.arrivo -> aPiedi
    else -> mezzi
}

/** [viaggio]: da dare a MotoreSegui.avviaViaggio (vuoto se e' troppo presto o non c'e' niente). */
data class PercorsoSemplice(
    /** "Esci alle 14:22" o "Esci ora". */
    val titolo: String,
    /** "Arrivi alle 14:58, senza cambi". */
    val sotto: String,
    val passi: List<PassoViaggio>,
    val viaggio: String,
    val messaggio: String?,
)

/** Il percorso piu' facile da [da] ad [a], adesso. */
suspend fun percorsoSemplice(orario: Orario?, da: Luogo, a: Luogo): PercorsoSemplice {
    fun niente(m: String) = PercorsoSemplice("", "", emptyList(), "", m)
    return try {
        val r = cercaTragitti(da, a, null, false, orario)
        r.errore?.let { return niente(it) }
        val t = oAPiedi(tragittoSemplice(r.tragitti), r.soloAPiedi, adessoMs()) ?: return niente(tx("Nessun tragitto con i mezzi in questo orario. Prova a cambiare l'ora o il luogo."))
        val adesso = adessoMs()
        val v = viaggioDaTragitto(t, a, adesso)
        val s = statoViaggio(v, adesso) ?: return niente(tx("Non riesco a calcolarlo: riprova."))
        val cambi = if (t.cambi == 0) tx("senza cambi") else txn("{0} cambio", "{0} cambi", t.cambi)
        PercorsoSemplice(
            s.titoloScheda, tx("Arrivi alle {0}", oraARoma(t.arrivo)) + ", " + cambi, s.viaggio?.passi.orEmpty(),
            if (t.partenza - adesso < VIAGGIO_ENTRO_MS) v.testoJson() else "", r.nota,
        )
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        niente(tx("Non riesco a calcolarlo: riprova."))
    }
}
