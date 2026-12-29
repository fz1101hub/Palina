package it.palinaroma.ponte

import it.palinaroma.dati.Attesa
import it.palinaroma.dati.Collegamento
import it.palinaroma.dati.INDIRIZZO_ULTIMA
import it.palinaroma.dati.Json
import it.palinaroma.dati.Lingue
import it.palinaroma.dati.ScriviJson
import it.palinaroma.dati.adessoMs
import it.palinaroma.dati.comeOggetto
import it.palinaroma.dati.numero
import it.palinaroma.dati.oraARoma
import it.palinaroma.dati.testo
import it.palinaroma.dati.tx
import kotlinx.coroutines.CancellationException

/*
 * "Arrivo dal vivo": durante il viaggio guidato un link fa vedere a chi ti aspetta dove sei e a
 * che ora arrivi, finche' non arrivi. Parte solo se lo si accende nelle Impostazioni e poi, ogni
 * volta, dal pulsante del viaggio.
 *
 * Quello che si manda e' cifrato nel telefono (AES-GCM) con una chiave che sta solo nel link, dopo
 * il cancelletto: il browser non la manda al server, che quindi tiene dati che non sa leggere. Il
 * server e' il ponte di Palina (ponte/worker.js); alla fine del viaggio cancella tutto.
 */

/** Chi sa cifrare, su ogni piattaforma. */
interface Cifrario {
    /** Sedici byte a caso, in base64url senza "=". */
    fun chiaveNuova(): String

    /** [testo] cifrato con AES-GCM: base64url di 12 byte a caso, il cifrato e il sigillo di 16. */
    fun cifra(testo: String, chiave: String): String
}

/** Una condivisione in corso. [scrivi]: il permesso di aggiornarla (resta nel telefono, non e' nel link). */
data class ArrivoCondiviso(val ponte: String, val id: String, val scrivi: String, val chiave: String, val iniziato: Long) {
    val link: String get() = "$ponte/arrivo/$id#$chiave"
}

/** [messaggio]: perche' non e' partita. */
data class EsitoArrivo(val condiviso: ArrivoCondiviso?, val messaggio: String?)

/** Dove si e': [quando] in millisecondi, [precisione] in metri. */
data class PuntoVivo(val lat: Double, val lon: Double, val precisione: Double, val quando: Long)

object TestiArrivo {
    val TITOLO: String get() = tx("Arrivo dal vivo")
    val SPIEGAZIONE: String get() = tx("Durante «Guidami» puoi mandare un link a chi ti aspetta: vede su una mappa dove sei e a che ora arrivi.")
    val PRIVACY: String get() = tx("La posizione parte cifrata: la legge solo chi ha il link. Quando arrivi, o smetti, si cancella dal server.")
    val MANDA: String get() = tx("Manda dove sono")
    val DI_NUOVO: String get() = tx("Manda di nuovo il link")
    val ATTIVO: String get() = tx("Chi ha il link vede dove sei, finché non arrivi.")
    val SMETTI: String get() = tx("Smetti di condividere")
    val PREPARO: String get() = tx("Preparo il link…")
    val NON_PRONTO: String get() = tx("Non è ancora attivo: il server di Palina che serve per il link non è stato acceso.")
    val SENZA_RETE: String get() = tx("Non riesco a preparare il link: controlla la connessione e riprova.")
    val SERVE_POSIZIONE: String get() = tx("Per far vedere dove sei permetti la posizione.")
    /** Sull'iPhone a schermo spento si aggiorna solo se Palina resta sveglia. */
    val SCHERMO_SPENTO: String get() = tx("Per aggiornarsi anche a schermo spento serve «{0}».", TestiVeglia.TITOLO)
}

/** Il viaggio di [s] e' arrivato in fondo ("Sei arrivato"). */
fun viaggioArrivato(s: StatoSegui?): Boolean = s?.viaggio?.passi?.lastOrNull()?.stato == "adesso"

/** Dove va il viaggio di [s], per l'ultimo messaggio. */
fun arrivoDelViaggio(s: StatoSegui?): String = s?.viaggio?.passi?.lastOrNull()?.titolo.orEmpty()

/** Il messaggio da mandare con il link. */
fun messaggioArrivo(s: StatoSegui, c: ArrivoCondiviso): String =
    (s.condividi.ifEmpty { s.titolo }) + " " + tx("Qui vedi dove sono, finché non arrivo: {0}", c.link)

/** Quanto spesso si manda: ogni venti secondi basta, su un bus. */
private const val OGNI_MS = 20_000L

private const val TIPO = "application/json"

object ArrivoDalVivo {
    /** L'ultimo invio, di quale condivisione. */
    private var ultima = ""
    private var ultimoInvio = 0L
    private var ultimaFase = ""
    private var ponteNoto: String? = null
    private var ponteLetto = 0L

    // --- da salvare, se il telefono chiude Palina durante il viaggio

    fun scrivi(c: ArrivoCondiviso?): String =
        if (c == null) "" else ScriviJson.testo(mapOf("ponte" to c.ponte, "id" to c.id, "scrivi" to c.scrivi, "chiave" to c.chiave, "iniziato" to c.iniziato))

    fun leggi(testo: String?): ArrivoCondiviso? = runCatching {
        val o = Json.leggi(testo?.takeIf { it.isNotBlank() } ?: return null).comeOggetto()
        ArrivoCondiviso(o.testo("ponte") ?: return null, o.testo("id") ?: return null, o.testo("scrivi") ?: return null, o.testo("chiave") ?: return null, o.numero("iniziato")?.toLong() ?: 0L)
    }.getOrNull()

    // --- il server

    private fun intestazioni(c: ArrivoCondiviso?) = buildMap {
        put("User-Agent", Collegamento.agenteUtente)
        put("Accept", TIPO)
        if (c != null) put("X-Palina-Scrivi", c.scrivi)
    }

    /** L'indirizzo del ponte, scritto nella release quando e' acceso; null se non c'e'. Senza rete lancia un'eccezione. */
    private suspend fun ponte(): String? {
        val adesso = adessoMs()
        ponteNoto?.let { if (adesso - ponteLetto < 6 * 3600_000L) return it }
        val r = Collegamento.http.richiedi(INDIRIZZO_ULTIMA + "ponte.json", intestazioni(null), Attesa.BREVE)
        if (r.codice == 404) return null
        if (!r.riuscita) throw IllegalStateException("ponte.json ${r.codice}")
        val indirizzo = Json.leggi(r.testo()).comeOggetto().testo("ponte")?.trimEnd('/')?.takeIf { it.startsWith("https://") }
        ponteNoto = indirizzo
        ponteLetto = adesso
        return indirizzo
    }

    /**
     * Il server c'e'? Finche' non e' acceso la funzione non si mostra (Impostazioni, viaggio). Senza rete
     * vale l'ultima risposta; il "no" si chiede di nuovo dopo un'ora.
     */
    var acceso: Boolean = false
        private set
    private var chiestoAlle = 0L

    suspend fun disponibile(): Boolean {
        val adesso = adessoMs()
        if (!acceso && adesso - chiestoAlle in 0 until 3600_000L) return false
        try {
            acceso = ponte() != null
            chiestoAlle = adesso
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // senza rete: si riprova la prossima volta
        }
        return acceso
    }

    /** Per le prove delle schermate. */
    fun perProva(si: Boolean) {
        acceso = si
        chiestoAlle = adessoMs()
        if (si) {
            ponteNoto = ponteNoto ?: "https://prova.invalid"
            ponteLetto = adessoMs()
        }
    }

    private suspend fun manda(indirizzo: String, c: ArrivoCondiviso?, corpo: String) =
        Collegamento.http.richiedi(indirizzo, intestazioni(c), Attesa.BREVE, corpo.encodeToByteArray(), TIPO)

    /** Prepara il link e manda subito il primo stato. */
    suspend fun comincia(cifrario: Cifrario, s: StatoSegui, dove: PuntoVivo?): EsitoArrivo = try {
        val base = ponte()
        if (base == null) {
            EsitoArrivo(null, TestiArrivo.NON_PRONTO)
        } else {
            val r = manda("$base/arrivo", null, "{}")
            val o = if (r.riuscita) Json.leggi(r.testo()).comeOggetto() else emptyMap()
            val id = o.testo("id")
            val scrivi = o.testo("scrivi")
            if (id == null || scrivi == null) {
                // un ponte pubblicato prima di questa funzione
                EsitoArrivo(null, if (r.codice == 404 || r.codice == 403) TestiArrivo.NON_PRONTO else TestiArrivo.SENZA_RETE)
            } else {
                val c = ArrivoCondiviso(base, id, scrivi, cifrario.chiaveNuova(), adessoMs())
                aggiorna(cifrario, c, s, dove)
                EsitoArrivo(c, null)
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        EsitoArrivo(null, TestiArrivo.SENZA_RETE)
    }

    /** Manda lo stato di adesso, al massimo ogni venti secondi (o subito, se cambia la fase del viaggio). Falso: il server non lo tiene piu'. */
    suspend fun aggiorna(cifrario: Cifrario, c: ArrivoCondiviso, s: StatoSegui, dove: PuntoVivo?): Boolean {
        val adesso = adessoMs()
        val fase = s.titoloScheda
        if (ultima != c.id) ultimoInvio = 0L
        ultima = c.id
        if (adesso - ultimoInvio < OGNI_MS && (fase == ultimaFase || adesso - ultimoInvio < 3_000)) return true
        ultimoInvio = adesso
        ultimaFase = fase
        return try {
            val r = manda("${c.ponte}/arrivo/${c.id}", c, corpo(cifrario, c, statoArrivo(s, dove, adesso)))
            r.codice != 404 && r.codice != 410
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // senza rete (in metro): il prossimo giro
            true
        }
    }

    /** Il viaggio e' finito ([arrivato]) o si e' smesso di condividere: l'ultimo stato, senza la posizione, poi il server cancella tutto. */
    suspend fun finisci(cifrario: Cifrario, c: ArrivoCondiviso, nome: String, arrivato: Boolean) {
        val adesso = adessoMs()
        val ultimo = mapOf("v" to 1, "lingua" to Lingue.attuale.codice, "nome" to nome, "arrivo" to oraARoma(adesso), "ora" to adesso, "fine" to true, "arrivato" to arrivato)
        repeat(3) {
            try {
                if (manda("${c.ponte}/arrivo/${c.id}/fine", c, corpo(cifrario, c, ultimo)).codice < 500) return
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // si riprova; se non riesce il server cancella comunque da solo dopo qualche ora
            }
            kotlinx.coroutines.delay(3_000)
        }
    }

    private fun corpo(cifrario: Cifrario, c: ArrivoCondiviso, stato: Map<String, Any?>): String =
        ScriviJson.testo(mapOf("dati" to cifrario.cifra(ScriviJson.testo(stato), c.chiave)))
}

/** Quello che vede chi ha il link: dove sei, cosa stai facendo e a che ora arrivi. Niente nomi di chi viaggia. */
internal fun statoArrivo(s: StatoSegui, dove: PuntoVivo?, adessoMs: Long): Map<String, Any?> {
    // l'ultimo passo del viaggio e' l'arrivo: il posto e l'ora
    val arrivo = s.viaggio?.passi?.lastOrNull()
    return mapOf(
        "v" to 1,
        "lingua" to Lingue.attuale.codice,
        "nome" to (arrivo?.titolo ?: s.discesa ?: s.fermata),
        "arrivo" to (arrivo?.ora ?: oraARoma(s.contoMs)),
        "titolo" to s.titoloScheda,
        "testo" to s.testoScheda,
        "linea" to s.linea,
        "colore" to s.colore,
        "lat" to dove?.lat?.let { kotlin.math.round(it * 1e5) / 1e5 },
        "lon" to dove?.lon?.let { kotlin.math.round(it * 1e5) / 1e5 },
        "precisione" to dove?.precisione?.toInt(),
        "pos" to dove?.quando,
        "ora" to adessoMs,
        "fine" to false,
    )
}
