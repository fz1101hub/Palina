package it.palinaroma.avviso

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import it.palinaroma.dati.Archivio
import it.palinaroma.dati.Orario
import it.palinaroma.dati.haPermessoPosizione
import it.palinaroma.dati.posizioneAttuale
import it.palinaroma.ponte.FermataDiscesa
import it.palinaroma.ponte.MotoreSegui
import it.palinaroma.ponte.PropostaAvviso
import it.palinaroma.ponte.StatoSegui
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * "Avvisami" sul telefono Android: il calcolo e' nel motore condiviso con
 * l'iPhone ([MotoreSegui]); qui si tiene lo stato per le schermate, lo si
 * salva (per riprenderlo se Android chiude l'app) e si avvia il servizio che
 * aggiorna la notifica sulla schermata di blocco.
 */
object Avvisatore {
    private val _stato = MutableStateFlow<StatoSegui?>(null)
    val stato: StateFlow<StatoSegui?> = _stato.asStateFlow()

    private var motore: MotoreSegui? = null
    private var orarioDelMotore: Orario? = null

    private fun memoria(context: Context) = Archivio.soloQui(context)

    /** Il motore per l'orario aperto (un seguimento salvato si riprende). */
    fun motore(context: Context): MotoreSegui? {
        val orario = Archivio.orario.value ?: return null
        if (orarioDelMotore !== orario || motore == null) {
            val nuovo = MotoreSegui(orario)
            nuovo.impostaSveglia(Archivio.svegliami.value)
            val prima = motore?.testoAttuale()
            motore = nuovo
            orarioDelMotore = orario
            val json = prima ?: memoria(context).getString("avviso", null)
            if (json != null) pubblica(context, nuovo.riprendi(json))
        }
        return motore
    }

    /** Lo stato nuovo: lo si salva e lo vedono schermate e notifica. */
    fun pubblica(context: Context, s: StatoSegui?) {
        // finito il viaggio, o si segue altro: chi aveva il link non vede piu' dove si e'
        if (s?.viaggio == null) ArrivoVivo.viaggioFinito(context, _stato.value)
        _stato.value = s
        // finito (o smesso) un viaggio seguito: se il mezzo e' passato conta per "Il tuo mese"
        if (s == null) memoria(context).getString("avviso", null)?.let { Archivio.registraViaggio(it) }
        memoria(context).edit().apply {
            if (s == null) remove("avviso") else putString("avviso", s.json)
        }.apply()
    }

    /** Se c'era un avviso in corso quando Android ha chiuso l'app, il servizio riparte. */
    fun riprendiSeServe(context: Context) {
        if (memoria(context).getString("avviso", null) == null) return
        val s = motore(context)?.stato()
        pubblica(context, s)
        if (s != null) avviaServizio(context)
    }

    suspend fun proposta(context: Context, fermataId: String, lineaId: String, capolinea: String, quando: String): PropostaAvviso? {
        val m = motore(context) ?: return null
        val posizione = if (haPermessoPosizione(context)) posizioneAttuale(context, 5_000) else null
        return m.proposta(fermataId, lineaId, capolinea, quando, posizione != null, posizione?.latitude ?: 0.0, posizione?.longitude ?: 0.0)
    }

    /** Attiva "Avvisami" ([quando] "" = "Segui" con avviso 2 minuti prima). Null se non c'e' un passaggio da seguire. */
    suspend fun avvia(context: Context, fermataId: String, lineaId: String, capolinea: String, quando: String, scendi: Boolean, blocco: Boolean = true): StatoSegui? {
        val m = motore(context) ?: return null
        val posizione = if (quando == "uscire" && haPermessoPosizione(context)) posizioneAttuale(context, 5_000) else null
        val s = m.avvisami(fermataId, lineaId, capolinea, quando, posizione != null, posizione?.latitude ?: 0.0, posizione?.longitude ?: 0.0, scendi, blocco)
        // non si puo' (senza rete, nessun passaggio): se si seguiva gia' qualcosa, continua
        if (s != null) {
            Archivio.registraLinee(listOf(lineaId))
            pubblica(context, s)
            avviaServizio(context)
        }
        return s
    }

    /** Il viaggio guidato [json] (dal motore): prende il posto di quello che si seguiva. Null se non si puo' piu' fare. */
    fun avviaViaggio(context: Context, json: String): StatoSegui? {
        val m = motore(context) ?: return null
        val s = m.avviaViaggio(json) ?: return null
        // il link mandato per il viaggio di prima non deve mostrare questo
        if (_stato.value?.viaggio != null) ArrivoVivo.viaggioFinito(context, _stato.value)
        pubblica(context, s)
        avviaServizio(context)
        return s
    }

    /** Con la schermata del viaggio aperta: se si e' ancora alla fermata col mezzo gia' passato, lo si chiede. */
    fun posizioneViaggio(context: Context, lat: Double, lon: Double, precisione: Double) {
        val s = motore(context)?.posizioneViaggio(lat, lon, precisione) ?: return
        if (s.viaggio != null) _stato.value = s
    }

    suspend fun prendiSuccessivo(context: Context) {
        val m = motore(context) ?: return
        pubblica(context, m.prendiSuccessivo())
        aggiornaServizio(context)
    }

    fun stoUscendo(context: Context) {
        val m = motore(context) ?: return
        pubblica(context, m.stoUscendo())
        aggiornaServizio(context)
    }

    suspend fun fermateDiscesa(context: Context): List<FermataDiscesa> = motore(context)?.fermateDiscesa().orEmpty()

    suspend fun scendiA(context: Context, fermataId: String) {
        val m = motore(context) ?: return
        pubblica(context, m.scendiA(fermataId))
        aggiornaServizio(context)
    }

    private val ambito = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** Come [scendiA], senza aspettare: la schermata si chiude subito e la scelta non si perde. */
    fun scegliDiscesa(context: Context, fermataId: String) {
        val app = context.applicationContext
        ambito.launch { runCatching { scendiA(app, fermataId) }.onFailure { Log.w("Avvisatore", "discesa", it) } }
    }

    /** "Svegliami alla fermata" acceso, spento o spostato: vale subito, anche a viaggio cominciato. */
    fun svegliaCambiata(context: Context) {
        val m = motore ?: return
        m.impostaSveglia(Archivio.svegliami.value)
        if (_stato.value != null) pubblica(context, m.stato())
    }

    fun smetti(context: Context) {
        smettiQui(context)
        daAvviare = false
        runCatching { context.startService(Intent(context, ServizioAvviso::class.java).setAction(ServizioAvviso.FERMA)) }
            .onFailure { context.stopService(Intent(context, ServizioAvviso::class.java)) }
    }

    /** Smette senza fermare il servizio (lo chiama il servizio stesso). */
    fun smettiQui(context: Context) {
        motore?.smetti()
        pubblica(context, null)
    }

    /** Le notifiche si possono mostrare (da Android 13 serve il permesso). */
    fun notificheConsentite(context: Context): Boolean = NotificationManagerCompat.from(context).areNotificationsEnabled()

    /**
     * Da Android 12 un servizio in primo piano non parte con l'app in sottofondo (per esempio se la
     * si lascia mentre arrivano i tempi): resta da avviare, e si riprova quando si torna nell'app.
     */
    private var daAvviare = false

    /** Il servizio che aggiorna i passi non e' potuto partire: serve aprire Palina. */
    val fermoInSottofondo: Boolean get() = daAvviare

    private fun avviaServizio(context: Context) {
        daAvviare = runCatching { ContextCompat.startForegroundService(context, Intent(context, ServizioAvviso::class.java)) }
            .onFailure { Log.w("Avvisatore", "servizio non avviato", it) }
            .isFailure
    }

    /** L'app e' in primo piano: se il servizio non era potuto partire, adesso puo'. */
    fun appInPrimoPiano(context: Context) {
        if (daAvviare && _stato.value != null) avviaServizio(context)
    }

    private fun aggiornaServizio(context: Context) {
        if (_stato.value != null) avviaServizio(context)
    }

    /** Il servizio rifa' la sua notifica: con "Arrivo dal vivo" serve anche il permesso di usare la posizione. */
    fun riavviaServizio(context: Context) = aggiornaServizio(context)
}
