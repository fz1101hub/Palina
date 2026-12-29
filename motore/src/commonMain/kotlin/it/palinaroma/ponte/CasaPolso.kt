package it.palinaroma.ponte

import it.palinaroma.dati.Json
import it.palinaroma.dati.Luogo
import it.palinaroma.dati.Orario
import it.palinaroma.dati.Punto
import it.palinaroma.dati.ScriviJson
import it.palinaroma.dati.TipoLuogo
import it.palinaroma.dati.Tragitto
import it.palinaroma.dati.adessoMs
import it.palinaroma.dati.cartaTragitto
import it.palinaroma.dati.cercaTragitti
import it.palinaroma.dati.distanzaMetri
import it.palinaroma.dati.oraARoma
import it.palinaroma.dati.testoDurata
import it.palinaroma.dati.tx
import kotlinx.coroutines.CancellationException

/*
 * "Portami a casa" dal polso: l'orologio chiede, il telefono cerca da dove sei fino a casa e manda i primi
 * viaggi; scelto uno, il telefono guida e l'orologio vibra a ogni passo (Polso.kt). Lo stesso per Wear OS e
 * Apple Watch.
 */

/** Un mezzo, o un pezzo a piedi, del viaggio. */
data class PezzoCasa(val nome: String, val colore: Long, val aPiedi: Boolean)

data class ViaggioCasa(
    /** "Esci alle 18:42", "Esci adesso". */
    val esci: String,
    /** "a casa alle 19:21 · 39 min". */
    val arrivo: String,
    /** "64 tra 7 min da Argentina". */
    val primo: String,
    val pezzi: List<PezzoCasa>,
    val perVoce: String,
)

/** La risposta del telefono. [messaggio]: perche' non ci sono viaggi, o da quando e' la posizione. */
data class CasaPolso(val creato: Long, val viaggi: List<ViaggioCasa>, val messaggio: String?)

object TestiCasaPolso {
    val TITOLO: String get() = tx("Portami a casa")
    val CERCO: String get() = tx("Cerco la strada…")
    val GUIDAMI: String get() = tx("Guidami")
    val SCEGLI: String get() = tx("Scegli dov'è casa da Palina sul telefono: Impostazioni, Notifiche, «L'ultimo mezzo per casa».")
    val SENZA_POSIZIONE: String get() = tx("Il telefono non sa dove sei: apri Palina sul telefono e riprova.")
    val GIA_A_CASA: String get() = tx("Sei già a casa, o quasi.")
    val NIENTE: String get() = tx("Non trovo una strada per casa adesso.")
    val NON_RISPONDE: String get() = tx("Il telefono non risponde: avvicinalo e riprova.")
    val PARTITO: String get() = tx("Ti guido io: segui i passi qui o sul telefono.")
    val APRI_TELEFONO: String get() = tx("Verso casa: tocca per farti guidare")
}

object CodificaCasa {
    fun scrivi(c: CasaPolso): String = ScriviJson.testo(
        mapOf(
            "creato" to c.creato, "messaggio" to c.messaggio,
            "viaggi" to c.viaggi.map { v ->
                mapOf(
                    "esci" to v.esci, "arrivo" to v.arrivo, "primo" to v.primo, "voce" to v.perVoce,
                    "pezzi" to v.pezzi.map { mapOf("nome" to it.nome, "colore" to it.colore, "piedi" to it.aPiedi) },
                )
            },
        ),
    )

    fun leggi(json: String?): CasaPolso? = runCatching {
        val o = oggetto(Json.leggi(json?.takeIf { it.isNotBlank() } ?: return null))
        CasaPolso(
            o.lungo("creato") ?: 0L,
            oggetti(o["viaggi"]).map { v ->
                ViaggioCasa(v.testoO("esci"), v.testoO("arrivo"), v.testoO("primo"), oggetti(v["pezzi"]).map { PezzoCasa(it.testoO("nome"), it.lungo("colore") ?: 0L, it["piedi"] == true) }, v.testoO("voce"))
            },
            o.testoO("messaggio").ifEmpty { null },
        )
    }.getOrNull()
}

/** Quanti viaggi bastano su uno schermo piccolo. */
private const val VIAGGI = 3

/** Piu' vicino di cosi' non serve nessun mezzo. */
private const val METRI_CASA = 150.0

/** Una posizione piu' vecchia di questa si dice. */
private const val POSIZIONE_VECCHIA_MS = 5 * 60_000L

fun viaggioCasa(t: Tragitto, adessoMs: Long): ViaggioCasa {
    val carta = cartaTragitto(t, adessoMs)
    return ViaggioCasa(
        if (t.partenza - adessoMs < 60_000) tx("Esci adesso") else tx("Esci alle {0}", oraARoma(t.partenza)),
        tx("a casa alle {0}", oraARoma(t.arrivo)) + " · " + testoDurata(t.durata),
        carta.primoMezzo.orEmpty(),
        // i pezzi a piedi di un minuto non dicono niente
        carta.pezzi.filter { !it.aPiedi || (it.testo.toIntOrNull() ?: 0) > 1 || carta.pezzi.size == 1 }.map { PezzoCasa(it.testo, it.colore, it.aPiedi) },
        carta.perVoce,
    )
}

/** Sul telefono: l'ultima ricerca, per far partire il viaggio scelto al polso. */
object CasaAlPolso {
    private var casa: Luogo? = null
    private var trovati: List<Tragitto> = emptyList()

    /** La risposta in JSON. [quiMs]: di quando e' la posizione (0: di adesso). */
    suspend fun cerca(orario: Orario?, casa: Luogo?, qui: Punto?, quiMs: Long, adessoMs: Long = adessoMs()): String {
        fun niente(messaggio: String) = CodificaCasa.scrivi(CasaPolso(adessoMs, emptyList(), messaggio))
        this.casa = casa
        trovati = emptyList()
        if (casa == null || !casa.haCoordinate) return niente(TestiCasaPolso.SCEGLI)
        if (qui == null) return niente(TestiCasaPolso.SENZA_POSIZIONE)
        if (distanzaMetri(qui.lat, qui.lon, casa.lat, casa.lon) < METRI_CASA) return niente(TestiCasaPolso.GIA_A_CASA)
        val esito = try {
            cercaTragitti(Luogo(tx("La mia posizione"), "", qui.lat, qui.lon, TipoLuogo.POSIZIONE), casa, null, false, orario)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        val buoni = (esito?.tragitti.orEmpty().filter { t -> t.mezzi.none { it.cancellato } && viaggioPossibile(t, adessoMs) }.sortedBy { it.arrivo } + listOfNotNull(esito?.soloAPiedi?.takeIf { it.durata <= 25 * 60 }))
            .take(VIAGGI)
        if (buoni.isEmpty()) return niente(esito?.errore ?: TestiCasaPolso.NIENTE)
        trovati = buoni
        val eta = if (quiMs > 0) adessoMs - quiMs else 0L
        return CodificaCasa.scrivi(CasaPolso(adessoMs, buoni.map { viaggioCasa(it, adessoMs) }, if (eta > POSIZIONE_VECCHIA_MS) tx("Da dov'eri {0} min fa.", (eta / 60_000).toInt()) else null))
    }

    /** Il viaggio scelto ("casa:0"), da far partire; null se non c'e' piu'. */
    fun viaggio(azione: String, adessoMs: Long = adessoMs()): String? {
        val t = trovati.getOrNull(azione.removePrefix("casa:").toIntOrNull() ?: return null) ?: return null
        val dove = casa ?: return null
        return if (viaggioPossibile(t, adessoMs)) viaggioDaTragitto(t, dove, adessoMs).testoJson() else null
    }

    fun eAzione(azione: String): Boolean = azione.startsWith("casa:")
}

/** Una risposta di esempio, per le prove sugli orologi simulati. */
fun casaDiEsempio(adessoMs: Long): CasaPolso = CasaPolso(
    adessoMs,
    listOf(
        ViaggioCasa(
            tx("Esci alle {0}", oraARoma(adessoMs + 4 * 60_000)), tx("a casa alle {0}", oraARoma(adessoMs + 38 * 60_000)) + " · " + testoDurata(34 * 60), tx("{0} {1} tra {2} min da {3}", "Bus", "64", 9, "Argentina"),
            listOf(PezzoCasa("5", 0, true), PezzoCasa("64", 0xFF862633, false), PezzoCasa("A", 0xFFF26A21, false)), "",
        ),
        ViaggioCasa(
            tx("Esci adesso"), tx("a casa alle {0}", oraARoma(adessoMs + 44 * 60_000)) + " · " + testoDurata(43 * 60), tx("{0} {1} tra {2} min da {3}", "Tram", "8", 6, "Arenula"),
            listOf(PezzoCasa("8", 0xFF862633, false), PezzoCasa("490", 0xFF862633, false)), "",
        ),
    ),
    null,
)
