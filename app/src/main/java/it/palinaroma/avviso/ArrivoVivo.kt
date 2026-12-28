package it.palinaroma.avviso

import android.content.Context
import android.content.Intent
import android.util.Base64
import it.palinaroma.dati.Archivio
import it.palinaroma.dati.aggiornamentiPosizione
import it.palinaroma.dati.etaMs
import it.palinaroma.dati.haPermessoPosizione
import it.palinaroma.dati.posizioneAttuale
import it.palinaroma.dati.precisione
import it.palinaroma.ponte.ArrivoCondiviso
import it.palinaroma.ponte.ArrivoDalVivo
import it.palinaroma.ponte.Cifrario
import it.palinaroma.ponte.PuntoVivo
import it.palinaroma.ponte.StatoSegui
import it.palinaroma.ponte.TestiArrivo
import it.palinaroma.ponte.arrivoDelViaggio
import it.palinaroma.ponte.messaggioArrivo
import it.palinaroma.ponte.viaggioArrivato
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** AES-GCM con le librerie di Android. */
object CifrarioAndroid : Cifrario {
    private const val FORMATO = Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP
    private val caso = SecureRandom()

    override fun chiaveNuova(): String = Base64.encodeToString(ByteArray(16).also { caso.nextBytes(it) }, FORMATO)

    override fun cifra(testo: String, chiave: String): String {
        val iv = ByteArray(12).also { caso.nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(Base64.decode(chiave, FORMATO), "AES"), GCMParameterSpec(128, iv))
        return Base64.encodeToString(iv + c.doFinal(testo.encodeToByteArray()), FORMATO)
    }
}

/**
 * "Arrivo dal vivo": la condivisione in corso. Cosa si manda, e quando, lo decide il motore
 * (ArrivoDalVivo.kt); qui la posizione, il messaggio da mandare e la memoria per riprenderla.
 */
object ArrivoVivo {
    private val ambito = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _attivo = MutableStateFlow<ArrivoCondiviso?>(null)
    val attivo: StateFlow<ArrivoCondiviso?> = _attivo.asStateFlow()

    private var dove: PuntoVivo? = null
    private var ascolto: Job? = null
    private var ripresa = false

    private fun memoria(context: Context) = Archivio.soloQui(context)

    private fun imposta(context: Context, c: ArrivoCondiviso?) {
        _attivo.value = c
        memoria(context).edit().putString("arrivo_condiviso", ArrivoDalVivo.scrivi(c)).apply()
    }

    /** Prepara il link e apre la scelta di a chi mandarlo; il testo e' cosa non va, o null. */
    suspend fun comincia(context: Context, s: StatoSegui): String? {
        val app = context.applicationContext
        if (_attivo.value == null) {
            posizioneAttuale(app, 5_000)?.let { p -> dove = PuntoVivo(p.latitude, p.longitude, p.precisione().toDouble(), System.currentTimeMillis() - p.etaMs()) }
            val e = ArrivoDalVivo.comincia(CifrarioAndroid, s, dove)
            val c = e.condiviso ?: return e.messaggio
            // "Fine viaggio" toccato mentre si preparava: il link non serve piu'
            if (Avvisatore.stato.value?.viaggio == null) {
                chiudi(app, c, "", false)
                return null
            }
            imposta(app, c)
            // il servizio riparte con il permesso di usare la posizione anche a schermo spento
            Avvisatore.riavviaServizio(app)
        }
        manda(context, s)
        return null
    }

    /** Di nuovo la scelta di a chi mandarlo. */
    fun manda(context: Context, s: StatoSegui) {
        val c = _attivo.value ?: return
        val invio = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, messaggioArrivo(s, c))
        runCatching { context.startActivity(Intent.createChooser(invio, TestiArrivo.TITOLO)) }
    }

    fun smetti(context: Context) = finisci(context.applicationContext, Avvisatore.stato.value, arrivato = false)

    private fun finisci(app: Context, s: StatoSegui?, arrivato: Boolean) {
        val c = _attivo.value ?: return
        imposta(app, null)
        fermaAscolto()
        chiudi(app, c, arrivoDelViaggio(s), arrivato)
    }

    private fun chiudi(app: Context, c: ArrivoCondiviso, nome: String, arrivato: Boolean) {
        ambito.launch { runCatching { ArrivoDalVivo.finisci(CifrarioAndroid, c, nome, arrivato) } }
    }

    /** Android ha chiuso Palina durante il viaggio: la condivisione di prima riprende col servizio. */
    fun riprendi(context: Context) {
        if (ripresa) return
        ripresa = true
        if (_attivo.value == null) _attivo.value = ArrivoDalVivo.leggi(memoria(context).getString("arrivo_condiviso", null))
    }

    /** Un giro del servizio, con lo stato del viaggio di adesso. */
    suspend fun giro(context: Context, s: StatoSegui) {
        val c = _attivo.value ?: return
        val app = context.applicationContext
        if (s.viaggio == null || viaggioArrivato(s)) {
            finisci(app, s, arrivato = s.viaggio != null)
            return
        }
        ascolta(app)
        // il server non la tiene piu' (dura al massimo sei ore)
        if (!ArrivoDalVivo.aggiorna(CifrarioAndroid, c, s, dove)) {
            imposta(app, null)
            fermaAscolto()
        }
    }

    /** Il viaggio e' finito, o si segue altro. [ultimo]: l'ultimo stato mostrato. */
    fun viaggioFinito(context: Context, ultimo: StatoSegui?) {
        riprendi(context)
        finisci(context.applicationContext, ultimo, viaggioArrivato(ultimo))
    }

    /** La posizione solo mentre si condivide. */
    private fun ascolta(app: Context) {
        if (ascolto?.isActive == true || !haPermessoPosizione(app)) return
        ascolto = ambito.launch {
            runCatching {
                aggiornamentiPosizione(app, 12_000).collect { p ->
                    dove = PuntoVivo(p.latitude, p.longitude, p.precisione().toDouble(), System.currentTimeMillis() - p.etaMs())
                }
            }
        }
    }

    private fun fermaAscolto() {
        ascolto?.cancel()
        ascolto = null
        dove = null
    }
}
