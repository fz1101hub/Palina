package it.palinaroma.dati

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import android.util.Log
import it.palinaroma.sfondo.LavoroSfondo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/*
 * Backup e sincronizzazione su Android: la cartella dei dati dell'utente
 * (files/utente, nel backup automatico) e il collegamento con Archivio. La
 * logica e' nel motore ([MotoreSincronia]), uguale sull'iPhone.
 */

/** Una cartella di file di testo, scritti per intero (prima in un file temporaneo). */
class CartellaFile(private val cartella: File) : CartellaUtente {
    init {
        cartella.mkdirs()
    }

    override fun leggi(nome: String): String? = runCatching { File(cartella, nome).takeIf { it.isFile }?.readText() }.getOrNull()

    override fun scrivi(nome: String, testo: String) {
        runCatching {
            val temporaneo = File(cartella, "$nome.tmp")
            temporaneo.writeText(testo)
            if (!temporaneo.renameTo(File(cartella, nome))) {
                File(cartella, nome).writeText(testo)
                temporaneo.delete()
            }
        }.onFailure { Log.e("Sincronia", "non salvato $nome", it) }
    }

    override fun elenco(): List<String> = cartella.list()?.filter { !it.endsWith(".tmp") }.orEmpty()

    override fun cancella(nome: String) {
        File(cartella, nome).delete()
    }
}

object Sincronia {
    private var motore: MotoreSincronia? = null
    private lateinit var app: Context

    /** Cambia a ogni modifica, unione o copia: la schermata del backup si ridisegna. */
    private val _versione = MutableStateFlow(0)
    val versione: StateFlow<Int> = _versione.asStateFlow()

    /** L'identificativo di questo telefono: fuori dal backup (un telefono ripristinato e' un altro dispositivo). */
    private fun idDispositivo(context: Context): String {
        val prefs = context.getSharedPreferences("dispositivo", Context.MODE_PRIVATE)
        return prefs.getString("id", null) ?: nuovoIdDispositivo().also { prefs.edit().putString("id", it).apply() }
    }

    /** All'avvio, dopo che Archivio ha letto le chiavi: la prima volta le importa tutte. */
    fun inizializza(context: Context) {
        app = context.applicationContext
        val dispositivo = InfoDispositivo(idDispositivo(app), Build.MODEL.orEmpty().ifBlank { "Android" }, "android")
        val m = MotoreSincronia(CartellaFile(File(app.filesDir, "utente")), dispositivo)
        motore = m
        runCatching {
            // dati uniti l'ultima volta ma non ancora scritti nelle impostazioni (app chiusa in quel momento)
            m.avvia(Archivio.vistaUtente(), System.currentTimeMillis())?.let { Archivio.applicaVistaUtente(it) }
        }.onFailure { Log.e("Sincronia", "avvio", it) }
        _versione.value++
    }

    val pronta: Boolean get() = motore != null

    /** Le impostazioni contengono la vista unita. */
    fun applicata() {
        runCatching { motore?.applicata() }.onFailure { Log.e("Sincronia", "applicata", it) }
    }

    /** Dopo ogni modifica di preferite, nomi, tragitti, luoghi, promemoria o "senza gradini". */
    fun cambiati() {
        val m = motore ?: return
        runCatching {
            if (m.registra(Archivio.vistaUtente(), System.currentTimeMillis())) {
                _versione.value++
                inviaTraPoco()
            }
        }.onFailure { Log.e("Sincronia", "registra", it) }
    }

    // --- Google Drive

    private val ambito = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val drive by lazy { CanaleDrive({ GoogleAndroid.token(app) }, { GoogleAndroid.scaduto(app, it) }) }
    private val unGiroAllaVolta = Mutex()
    private var invio: Job? = null
    // non 4714: e' del calendario (Sveglie), e due lavori con lo stesso numero si scacciano
    private const val LAVORO = 4718

    /** L'ultimo problema con Google Drive (null se l'ultimo giro e' andato bene). */
    private val _erroreGoogle = MutableStateFlow<String?>(null)
    val erroreGoogle: StateFlow<String?> = _erroreGoogle.asStateFlow()

    /** Un giro con Google Drive, se e' collegato: sul thread principale, come le modifiche dell'utente. */
    suspend fun sincronizzaGoogle(): EsitoCanale? {
        val m = motore ?: return null
        if (!GoogleAndroid.collegato(app)) return null
        return unGiroAllaVolta.withLock {
            withContext(Dispatchers.Main) {
                val esito = drive.sincronizza(m, System.currentTimeMillis()) { Archivio.applicaVistaUtente(it) }
                _erroreGoogle.value = esito.errore
                _versione.value++
                esito
            }
        }
    }

    /** Qualche secondo dopo l'ultima modifica: il file si scrive una volta sola. */
    private fun inviaTraPoco() {
        if (!GoogleAndroid.collegato(app)) return
        invio?.cancel()
        invio = ambito.launch {
            delay(4_000)
            sincronizzaGoogle()
        }
    }

    /** Dopo "Collega Google Drive" (o "Scollega"). */
    fun googleCollegato(collegato: Boolean) {
        GoogleAndroid.impostaCollegato(app, collegato)
        if (!collegato) _erroreGoogle.value = null
        programma(app)
        _versione.value++
        if (collegato) ambito.launch { sincronizzaGoogle() }
    }

    /** Ad app chiusa: un giro ogni 15 minuti circa, quando c'e' rete (solo se Google e' collegato). */
    fun programma(context: Context) {
        val pianificatore = context.getSystemService(JobScheduler::class.java) ?: return
        if (!GoogleAndroid.collegato(context)) {
            pianificatore.cancel(LAVORO)
            return
        }
        if (pianificatore.getPendingJob(LAVORO) != null) return
        val lavoro = JobInfo.Builder(LAVORO, ComponentName(context, LavoroSfondo::class.java))
            .setExtras(PersistableBundle().apply { putString("cosa", "sincronia") })
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setPeriodic(15 * 60_000L, 5 * 60_000L)
            .setPersisted(true)
        runCatching { pianificatore.schedule(lavoro.build()) }
    }

    val googleCollegato: Boolean get() = ::app.isInitialized && GoogleAndroid.collegato(app)

    /** I canali di questo telefono, per l'elenco dei dispositivi. */
    private fun canali(): Set<String> = if (googleCollegato) setOf(CANALE_GOOGLE) else emptySet()

    fun stato(): String = motore?.stato(System.currentTimeMillis()).orEmpty()

    fun dispositivi(): List<VoceDispositivo> = motore?.dispositivi(System.currentTimeMillis(), canali()).orEmpty()

    fun rimuoviDispositivo(id: String) {
        motore?.rimuoviDispositivo(id)
        _versione.value++
        if (googleCollegato) ambito.launch { drive.rimuovi(id) }
    }

    fun copie(): List<VoceCopia> = motore?.copie().orEmpty()

    fun ripristina(nome: String): Boolean {
        val v = motore?.ripristinaCopia(nome, System.currentTimeMillis()) ?: return false
        Archivio.applicaVistaUtente(v)
        _versione.value++
        return true
    }

    /** Il file da condividere: nome e contenuto. */
    fun esporta(): Pair<String, String>? {
        val m = motore ?: return null
        val adesso = System.currentTimeMillis()
        return m.nomeEsportazione(adesso) to m.esporta(adesso)
    }

    fun importa(testo: String): EsitoImportazione {
        val m = motore ?: return EsitoImportazione(null, TestiBackup.FILE_NON_VALIDO, false)
        val esito = m.importa(testo, System.currentTimeMillis())
        esito.vista?.let { Archivio.applicaVistaUtente(it) }
        _versione.value++
        return esito
    }

    /** I file degli altri dispositivi arrivati da un canale. */
    fun ricevi(testi: List<String>, canale: String) {
        val m = motore ?: return
        m.riceviTesti(testi, canale, System.currentTimeMillis())?.let { Archivio.applicaVistaUtente(it) }
        _versione.value++
    }

    val idQuestoDispositivo: String? get() = motore?.dispositivo?.id
}
