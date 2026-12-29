package it.palinaroma.dati

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import it.palinaroma.BuildConfig
import it.palinaroma.ponte.CodificaWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.zip.ZipFile

sealed interface StatoAggiornamento {
    data object Fermo : StatoAggiornamento
    data class InCorso(val fase: String, val frazione: Float) : StatoAggiornamento
    data object Completato : StatoAggiornamento
    data class Errore(val messaggio: String) : StatoAggiornamento
}

/** Chiaro o scuro: automatico segue il telefono. */
enum class Aspetto { AUTOMATICO, CHIARO, SCURO }

/** Tiene l'orario aperto, lo aggiorna e conserva i preferiti. */
object Archivio {
    const val URL_ORARIO = "https://romamobilita.it/sites/default/files/rome_static_gtfs.zip"
    private const val GIORNI_VALIDITA = 7

    private lateinit var app: Context
    private val ambito = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            // le richieste vanno in coda (enqueue): in Home ne partono molte insieme a Transitous,
            // il limite di serie (5 per server) le farebbe aspettare
            .dispatcher(okhttp3.Dispatcher().apply { maxRequestsPerHost = 16 })
            .build()
    }

    /** Per le risposte piccole (partenze di una fermata, ricerca di indirizzi): al massimo 20 secondi in tutto. */
    val httpBreve: OkHttpClient by lazy { http.newBuilder().callTimeout(20, TimeUnit.SECONDS).build() }

    /** Per i feed in tempo reale (alcuni MB) e il calcolo dei tragitti: al massimo 45 secondi in tutto. */
    val httpMedio: OkHttpClient by lazy { http.newBuilder().callTimeout(45, TimeUnit.SECONDS).build() }

    val agenteUtente = "PalinaRoma-Android/" + BuildConfig.VERSION_NAME

    private val _orario = MutableStateFlow<Orario?>(null)
    val orario: StateFlow<Orario?> = _orario.asStateFlow()

    /** Diventa true quando l'orario salvato (o quello incluso nell'APK) e' stato aperto. */
    private val _pronto = MutableStateFlow(false)
    val pronto: StateFlow<Boolean> = _pronto.asStateFlow()

    private val _aggiornamento = MutableStateFlow<StatoAggiornamento>(StatoAggiornamento.Fermo)
    val aggiornamento: StateFlow<StatoAggiornamento> = _aggiornamento.asStateFlow()

    private val _preferiti = MutableStateFlow<Set<String>>(emptySet())
    val preferiti: StateFlow<Set<String>> = _preferiti.asStateFlow()

    /** Linee fissate in cima alle fermate: chiavi "fermata|linea" (vedi [chiaveFissata]). */
    private val _fissate = MutableStateFlow<Set<String>>(emptySet())
    val fissate: StateFlow<Set<String>> = _fissate.asStateFlow()

    private val _aspetto = MutableStateFlow(Aspetto.AUTOMATICO)
    val aspetto: StateFlow<Aspetto> = _aspetto.asStateFlow()

    /** Cifre dei tempi con il carattere a punti delle paline elettroniche. */
    private val _cifreLed = MutableStateFlow(true)
    val cifreLed: StateFlow<Boolean> = _cifreLed.asStateFlow()

    /** Di cosa avvisare (Impostazioni e campanella di una linea): il controllo in sottofondo degli avvisi. */
    private val _sceltaAvvisi = MutableStateFlow(SceltaAvvisi())
    val sceltaAvvisi: StateFlow<SceltaAvvisi> = _sceltaAvvisi.asStateFlow()

    /** Quando si sono usate le linee (solo sul telefono): per gli avvisi sulle linee che usi spesso. */
    private val _lineeUsate = MutableStateFlow<Map<String, List<Long>>>(emptyMap())
    val lineeUsate: StateFlow<Map<String, List<Long>>> = _lineeUsate.asStateFlow()

    /** La lingua scelta nelle impostazioni di Palina: "" segue il telefono. */
    private val _lingua = MutableStateFlow("")
    val lingua: StateFlow<String> = _lingua.asStateFlow()

    /** I tragitti salvati ("Lavoro → Casa"), per la Home, i widget e le scorciatoie. */
    private val _salvati = MutableStateFlow<List<TragittoSalvato>>(emptyList())
    val salvati: StateFlow<List<TragittoSalvato>> = _salvati.asStateFlow()

    /** Le partenze calcolate dei tragitti salvati (id -> partenze), in memoria. */
    private val _partenze = MutableStateFlow<Map<String, PartenzeTragitto>>(emptyMap())
    val partenze: StateFlow<Map<String, PartenzeTragitto>> = _partenze.asStateFlow()

    /** I promemoria ricorrenti ("nei giorni feriali alle 8:10, il 64 a Lavoro"). */
    private val _promemoria = MutableStateFlow<List<Promemoria>>(emptyList())
    val promemoria: StateFlow<List<Promemoria>> = _promemoria.asStateFlow()

    /** Chi deve riprogrammare le notifiche quando cambiano i promemoria. */
    var quandoCambianoPromemoria: ((Context) -> Unit)? = null

    /** Chi deve ricontrollare gli avvisi quando cambiano le scelte. */
    var quandoCambianoAvvisi: ((Context) -> Unit)? = null

    /** I nomi dati alle fermate preferite ("Casa", "Lavoro"). */
    private val _nomi = MutableStateFlow<Map<String, String>>(emptyMap())
    val nomi: StateFlow<Map<String, String>> = _nomi.asStateFlow()

    /** Quando si aprono le fermate (solo sul telefono): per "Di solito a quest'ora" in Home. */
    private val _abitudini = MutableStateFlow<Map<String, List<Long>>>(emptyMap())
    val abitudini: StateFlow<Map<String, List<Long>>> = _abitudini.asStateFlow()

    /** I promemoria suonano su questo telefono (si sincronizzano: ogni dispositivo sceglie). */
    private val _promemoriaQui = MutableStateFlow(true)
    val promemoriaQui: StateFlow<Boolean> = _promemoriaQui.asStateFlow()

    /** Le scelte dei tragitti: senza gradini (sedia a rotelle, passeggino). */
    private val _senzaGradini = MutableStateFlow(false)
    val senzaGradini: StateFlow<Boolean> = _senzaGradini.asStateFlow()

    /** Le linee da evitare nei tragitti ("Metro A" chiusa per sciopero): valgono 24 ore, solo su questo telefono. */
    private val _lineeEvitate = MutableStateFlow<List<LineaEvitata>>(emptyList())
    val lineeEvitate: StateFlow<List<LineaEvitata>> = _lineeEvitate.asStateFlow()

    /** "L'ultimo mezzo per casa": spento finche' non lo si accende. */
    private val _ultimoMezzo = MutableStateFlow(SceltaUltimoMezzo())
    val ultimoMezzo: StateFlow<SceltaUltimoMezzo> = _ultimoMezzo.asStateFlow()

    /** Il biglietto timbrato, o null. */
    private val _biglietto = MutableStateFlow<BigliettoTimbrato?>(null)
    val biglietto: StateFlow<BigliettoTimbrato?> = _biglietto.asStateFlow()

    /** L'abbonamento Metrebus, scritto da chi lo ha, o null. */
    private val _abbonamento = MutableStateFlow<Abbonamento?>(null)
    val abbonamento: StateFlow<Abbonamento?> = _abbonamento.asStateFlow()

    /** La mappa dal vivo in Home: accesa, si puo' spegnere. */
    private val _mappaDalVivo = MutableStateFlow(true)
    val mappaDalVivo: StateFlow<Boolean> = _mappaDalVivo.asStateFlow()

    /** "Svegliami alla fermata": quanto prima ("prima", "due", "cinque"), vuoto se e' spenta. */
    private val _svegliami = MutableStateFlow("")
    val svegliami: StateFlow<String> = _svegliami.asStateFlow()

    /** "Il tuo treno": quelli da controllare prima che partano. Restano su questo telefono, che li controlla. */
    private val _mieiTreni = MutableStateFlow<List<MioTreno>>(emptyList())
    val mieiTreni: StateFlow<List<MioTreno>> = _mieiTreni.asStateFlow()

    /** I pulsanti in cima alla Home: quali e in che ordine. Vale per questo telefono. */
    private val _pulsanti = MutableStateFlow(SceltaPulsanti())
    val pulsanti: StateFlow<SceltaPulsanti> = _pulsanti.asStateFlow()

    /** "Fai prima a piedi" e "aspetta il prossimo" alla fermata: accesi finche' non li si spegne. */
    private val _suggerimenti = MutableStateFlow(true)
    val suggerimenti: StateFlow<Boolean> = _suggerimenti.asStateFlow()

    /** "La tua settimana": spenta finche' non la si accende. */
    private val _settimana = MutableStateFlow(SceltaSettimana())
    val settimana: StateFlow<SceltaSettimana> = _settimana.asStateFlow()

    /** Il buongiorno: acceso finche' non lo si spegne. */
    private val _buongiorno = MutableStateFlow(SceltaBuongiorno())
    val buongiorno: StateFlow<SceltaBuongiorno> = _buongiorno.asStateFlow()

    /** L'avviso il giorno prima di un blocco del traffico. */
    private val _avvisoBlocco = MutableStateFlow(false)
    val avvisoBlocco: StateFlow<Boolean> = _avvisoBlocco.asStateFlow()

    /** A che ora, e quanto prima, arrivano le notifiche. */
    private val _orariNotifiche = MutableStateFlow(OrariNotifiche())
    val orariNotifiche: StateFlow<OrariNotifiche> = _orariNotifiche.asStateFlow()

    /** La modalita' semplice al posto della Home. */
    private val _semplice = MutableStateFlow(false)
    val semplice: StateFlow<Boolean> = _semplice.asStateFlow()

    /** La guida a voce: "spenta", "cuffie" (se non si sceglie niente) o "sempre". */
    private val _voceGuida = MutableStateFlow("")
    val voceGuida: StateFlow<String> = _voceGuida.asStateFlow()

    /** "Arrivo dal vivo" si puo' usare: spento finche' non lo si accende. */
    private val _arrivoVivo = MutableStateFlow(false)
    val arrivoVivo: StateFlow<Boolean> = _arrivoVivo.asStateFlow()

    /** Le notifiche arrivate negli ultimi giorni. Solo su questo telefono. */
    private val _storico = MutableStateFlow<List<AvvisoRicevuto>>(emptyList())
    val storico: StateFlow<List<AvvisoRicevuto>> = _storico.asStateFlow()

    /** Il volo salvato, e quando uscire per prenderlo. */
    private val _volo = MutableStateFlow<Volo?>(null)
    val volo: StateFlow<Volo?> = _volo.asStateFlow()
    private val _partenzaVolo = MutableStateFlow<PartenzaAppuntamento?>(null)
    val partenzaVolo: StateFlow<PartenzaAppuntamento?> = _partenzaVolo.asStateFlow()

    /** Se piove, prima i tragitti con meno strada a piedi. */
    private val _conPioggia = MutableStateFlow(true)
    val conPioggia: StateFlow<Boolean> = _conPioggia.asStateFlow()

    /** Quando uscire per gli appuntamenti del calendario (serve il permesso: spento finche' non lo si accende). */
    private val _conCalendario = MutableStateFlow(false)
    val conCalendario: StateFlow<Boolean> = _conCalendario.asStateFlow()

    /** Le partenze calcolate per gli appuntamenti. */
    private val _appuntamenti = MutableStateFlow<List<PartenzaAppuntamento>>(emptyList())
    val appuntamenti: StateFlow<List<PartenzaAppuntamento>> = _appuntamenti.asStateFlow()

    /** "Il tuo mese": acceso, si puo' spegnere (e si cancella tutto). Solo su questo telefono. */
    private val _contaMese = MutableStateFlow(true)
    val contaMese: StateFlow<Boolean> = _contaMese.asStateFlow()
    private val _diario = MutableStateFlow<Diario>(emptyMap())
    val diario: StateFlow<Diario> = _diario.asStateFlow()

    /** Chi deve rimettere le sveglie (ultimo mezzo, biglietto, appuntamenti) quando cambia una scelta. */
    var quandoCambianoSveglie: ((Context) -> Unit)? = null

    /** Chi ridisegna il widget "Il tuo treno". */
    var quandoCambiaTreno: ((Context) -> Unit)? = null

    /** "Svegliami alla fermata" cambiata. */
    var quandoCambiaSveglia: ((Context) -> Unit)? = null

    /** Chi deve sapere che preferiti, linee fissate o tragitti sono cambiati (widget e scorciatoie). */
    var quandoCambia: ((Context) -> Unit)? = null

    private val impostazioni by lazy { app.getSharedPreferences("palina", Context.MODE_PRIVATE) }

    /**
     * Quello che riguarda dove sei e cosa fai (l'ultima posizione, le fermate aperte, i dati dei
     * widget, l'avviso in corso) sta in un file a parte, escluso dal backup di Android: non lascia
     * il telefono (vedi res/xml/regole_*.xml).
     */
    fun soloQui(context: Context): android.content.SharedPreferences = context.getSharedPreferences("solo_qui", Context.MODE_PRIVATE)

    private val memoriaQui by lazy { soloQui(app) }

    /** Le versioni fino alla 0.32 li tenevano con le impostazioni: si spostano una volta. */
    private fun spostaSoloQui() {
        val chiavi = listOf("posizione", "abitudini", "widget", "avviso").filter { impostazioni.contains(it) }
        if (chiavi.isEmpty() && !impostazioni.contains("posizione_ms")) return
        runCatching {
            val verso = memoriaQui.edit()
            chiavi.forEach { k -> impostazioni.getString(k, null)?.let { verso.putString(k, it) } }
            verso.putLong("posizione_ms", impostazioni.getLong("posizione_ms", 0L))
            if (verso.commit()) impostazioni.edit().apply { (chiavi + "posizione_ms").forEach { remove(it) } }.apply()
        }.onFailure { Log.e("Archivio", "dati solo di questo telefono", it) }
    }

    fun inizializza(context: Context) {
        app = context.applicationContext
        spostaSoloQui()
        _preferiti.value = impostazioni.getStringSet("preferiti", emptySet())?.toSet() ?: emptySet()
        _fissate.value = impostazioni.getStringSet("linee_fissate", emptySet())?.toSet() ?: emptySet()
        _aspetto.value = impostazioni.getString("aspetto", null)
            ?.let { nome -> Aspetto.entries.firstOrNull { it.name == nome } } ?: Aspetto.AUTOMATICO
        _cifreLed.value = impostazioni.getBoolean("cifre_led", true)
        // "avvisi_linee" era l'unico interruttore fino alla 0.33
        _sceltaAvvisi.value = CodificaSceltaAvvisi.leggi(impostazioni.getString("avvisi_scelte", null), impostazioni.getBoolean("avvisi_linee", true))
        _lineeUsate.value = CodificaAbitudini.leggi(memoriaQui.getString("linee_usate", null))
        _lingua.value = impostazioni.getString("lingua", "").orEmpty()
        _salvati.value = CodificaTragittiSalvati.leggi(impostazioni.getString("tragitti_salvati", null))
        _nomi.value = CodificaNomi.leggi(impostazioni.getString("nomi_fermate", null))
        _promemoria.value = CodificaPromemoria.leggi(impostazioni.getString("promemoria", null))
        _abitudini.value = CodificaAbitudini.leggi(memoriaQui.getString("abitudini", null))
        _senzaGradini.value = impostazioni.getBoolean("tragitti_senza_gradini", false)
        OpzioniTragitti.senzaGradini = _senzaGradini.value
        _lineeEvitate.value = lineeEvitateAttive(
            CodificaLineeEvitate.leggi(impostazioni.getString("tragitti_linee_evitate", null)),
            System.currentTimeMillis(),
        )
        OpzioniTragitti.lineeEvitate = _lineeEvitate.value
        _promemoriaQui.value = impostazioni.getBoolean("promemoria_qui", true)
        _ultimoMezzo.value = CodificaUltimoMezzo.leggi(memoriaQui.getString("ultimo_mezzo", null))
        _biglietto.value = CodificaBiglietto.leggi(memoriaQui.getString("biglietto", null))
        _abbonamento.value = CodificaAbbonamento.leggi(impostazioni.getString("abbonamento", null))
        _mappaDalVivo.value = impostazioni.getBoolean("mappa_dal_vivo", true)
        _semplice.value = impostazioni.getBoolean("semplice", false)
        _svegliami.value = impostazioni.getString("svegliami", null).orEmpty()
        _pulsanti.value = CodificaPulsanti.leggi(memoriaQui.getString("pulsanti_home", null))
        _suggerimenti.value = impostazioni.getBoolean("suggerimenti", true)
        OpzioniFermata.suggerimenti = _suggerimenti.value
        _settimana.value = CodificaSettimana.leggi(memoriaQui.getString("settimana", null))
        _buongiorno.value = CodificaBuongiorno.leggi(memoriaQui.getString("buongiorno", null))
        _mieiTreni.value = CodificaMioTreno.leggi(memoriaQui.getString("miei_treni", null))
        _avvisoBlocco.value = memoriaQui.getBoolean("avviso_blocco", false)
        _orariNotifiche.value = CodificaOrariNotifiche.leggi(impostazioni.getString("orari_notifiche", null))
        _voceGuida.value = impostazioni.getString("voce_guida", null).orEmpty()
        _arrivoVivo.value = impostazioni.getBoolean("arrivo_dal_vivo", false)
        _storico.value = StoricoAvvisi.leggi(memoriaQui.getString("storico_avvisi", null))
        _volo.value = CodificaVolo.leggi(memoriaQui.getString("volo", null))
        _partenzaVolo.value = CodificaAppuntamenti.leggi(memoriaQui.getString("partenza_volo", null)).firstOrNull()
        _conPioggia.value = impostazioni.getBoolean("tragitti_pioggia", true)
        OpzioniTragitti.conPioggia = _conPioggia.value
        _conCalendario.value = impostazioni.getBoolean("calendario", false)
        _appuntamenti.value = CodificaAppuntamenti.leggi(memoriaQui.getString("appuntamenti", null))
        _contaMese.value = impostazioni.getBoolean("conta_mese", true)
        _diario.value = CodificaDiario.leggi(memoriaQui.getString("diario", null))
        impostaLingua(app, _lingua.value)
        // backup e sincronizzazione: la prima volta i dati di oggi diventano voci
        Sincronia.inizializza(app)
        ambito.launch {
            pulisciAvanzi()
            try {
                installaOrarioIncluso()
            } catch (e: Exception) {
                Log.e("Archivio", "Orario incluso non installato", e)
            }
            try {
                installaReti()
            } catch (e: Exception) {
                Log.e("Archivio", "Reti Cotral e Trenitalia non installate", e)
            }
            apri()
            _pronto.value = true
            aggiornaInWiFi()
        }
    }

    private fun fileDb() = File(app.filesDir, "orario.db")

    /** File lasciati a meta' da un aggiornamento interrotto (app chiusa mentre lavorava). */
    private fun pulisciAvanzi() {
        listOf(
            File(app.filesDir, "orario-nuovo.db"),
            File(app.filesDir, "orario-nuovo.db-journal"),
            File(app.filesDir, "orario-nuovo.db-wal"),
            File(app.filesDir, "orario-nuovo.db-shm"),
            File(app.filesDir, "orario-incluso.tmp"),
            File(app.filesDir, "reti-incluse.tmp"),
            File(app.cacheDir, "orario.zip"),
        ).forEach { runCatching { it.delete() } }
    }

    /** Quando e' stato creato l'orario incluso nell'APK, o null se l'APK non lo contiene. */
    private fun dataOrarioIncluso(): Long? =
        runCatching {
            app.assets.open("orario-incluso.txt").bufferedReader().use { it.readText().trim().toLong() }
        }.getOrNull()

    /**
     * Al primo avvio (o se l'APK ha un orario piu' recente di quello salvato)
     * copia l'orario incluso nell'APK: l'app funziona subito, senza scaricare nulla.
     */
    private fun installaOrarioIncluso() {
        val data = dataOrarioIncluso() ?: return
        if (fileDb().exists() && ultimoAggiornamento() >= data) return
        val copia = File(app.filesDir, "orario-incluso.tmp")
        try {
            app.assets.open("orario.db").use { ingresso ->
                copia.outputStream().use { ingresso.copyTo(it, 1 shl 16) }
            }
            // prima di sostituire quello salvato controlla che si apra
            SQLiteDatabase.openDatabase(copia.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                db.rawQuery("SELECT count(*) FROM fermate", null).use { c ->
                    if (!c.moveToFirst() || c.getInt(0) == 0) throw IOException("Orario incluso vuoto")
                }
            }
            if (!copia.renameTo(fileDb())) throw IOException("Impossibile salvare l'orario incluso")
        } finally {
            copia.delete()
        }
        impostazioni.edit().putLong("orario_aggiornato", data).apply()
    }

    private fun fileReti() = File(app.filesDir, "reti.db")

    /**
     * Fermate e linee di Cotral (bus e treni) e le stazioni Trenitalia del Lazio:
     * sono nell'APK (reti.db) e si aggiornano con l'app, non dal telefono. Si
     * copiano al primo avvio e quando l'APK ne porta una versione diversa.
     */
    private fun installaReti() {
        val creato = runCatching {
            app.assets.open("reti-incluse.txt").bufferedReader().use { it.readText().trim().toLong() }
        }.getOrNull() ?: return
        if (fileReti().exists() && impostazioni.getLong("reti_create", 0L) == creato) return
        val copia = File(app.filesDir, "reti-incluse.tmp")
        try {
            app.assets.open("reti.db").use { ingresso ->
                copia.outputStream().use { ingresso.copyTo(it, 1 shl 16) }
            }
            SQLiteDatabase.openDatabase(copia.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                db.rawQuery("SELECT count(*) FROM fermate", null).use { c ->
                    if (!c.moveToFirst() || c.getInt(0) == 0) throw IOException("Reti incluse vuote")
                }
            }
            if (!copia.renameTo(fileReti())) throw IOException("Impossibile salvare le reti incluse")
        } finally {
            copia.delete()
        }
        impostazioni.edit().putLong("reti_create", creato).apply()
    }

    /** Senza costi: rete Wi-Fi o comunque non a consumo. */
    private fun reteSenzaCosti(): Boolean = runCatching {
        // runCatching copre anche i telefoni senza il servizio di rete
        val gestore = app.getSystemService(ConnectivityManager::class.java)
        val rete = gestore.getNetworkCapabilities(gestore.activeNetwork)
        rete != null && rete.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) && !gestore.isActiveNetworkMetered
    }.getOrDefault(false)

    /** Se l'orario ha piu' di una settimana lo aggiorna da solo, ma solo in Wi-Fi. */
    private fun aggiornaInWiFi() {
        if (_orario.value != null && daAggiornare() && reteSenzaCosti()) {
            ultimoTentativoMs = System.currentTimeMillis()
            aggiorna()
        }
    }

    @Volatile
    private var ultimoTentativoMs = 0L

    /** Tornando in Palina: se l'orario e' vecchio e c'e' il Wi-Fi si aggiorna (se non riesce si riprova dopo sei ore). */
    fun aggiornaSeVecchio() {
        val adesso = System.currentTimeMillis()
        if (!_pronto.value || adesso - ultimoTentativoMs in 0 until 6 * 3600_000L) return
        ambito.launch {
            if (_orario.value == null || !daAggiornare() || !reteSenzaCosti()) return@launch
            ultimoTentativoMs = adesso
            aggiorna()
        }
    }

    private fun apri() {
        val file = fileDb()
        if (!file.exists()) return
        try {
            val db = SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY)
            // le altre reti sono un di piu': se mancano o non si aprono l'app funziona con Roma
            val reti = fileReti().takeIf { it.exists() }?.let { f ->
                runCatching { SQLiteDatabase.openDatabase(f.path, null, SQLiteDatabase.OPEN_READONLY) }
                    .onFailure { Log.e("Archivio", "Reti non leggibili", it) }
                    .getOrNull()
            }
            val vecchio = _orario.value
            // le stazioni di scambio si calcolano qui, fuori dal thread dell'interfaccia
            _orario.value = Orario(db, reti).also { it.preparaScambi() }
            // chiude il vecchio quando le schermate hanno finito di usarlo: dopo piu' del tempo della
            // richiesta piu' lunga che lo puo' avere in mano (rete fino a 45 s, poi il calcolo)
            if (vecchio != null) ambito.launch { delay(120_000); vecchio.chiudi() }
        } catch (e: Exception) {
            Log.e("Archivio", "Orario non leggibile", e)
            file.delete()
        }
    }

    fun ultimoAggiornamento(): Long = impostazioni.getLong("orario_aggiornato", 0L)

    /** Ogni settimana, o subito se quello scaricato e' di una versione dell'app che non teneva le partenze. */
    fun daAggiornare(): Boolean =
        System.currentTimeMillis() - ultimoAggiornamento() > GIORNI_VALIDITA * 24L * 3600 * 1000 || _orario.value?.conPartenze == false

    /** Scarica e prepara l'orario nuovo. Una sola volta per volta, e solo dopo l'avvio. */
    @Synchronized
    fun aggiorna() {
        if (!_pronto.value || _aggiornamento.value is StatoAggiornamento.InCorso) return
        _aggiornamento.value = StatoAggiornamento.InCorso(tx("Avvio"), 0f)
        ambito.launch {
            try {
                esegui()
                _aggiornamento.value = StatoAggiornamento.Completato
            } catch (e: Throwable) {
                Log.e("Archivio", "Aggiornamento fallito", e)
                _aggiornamento.value = StatoAggiornamento.Errore(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    private fun stato(fase: String, frazione: Float) {
        _aggiornamento.value = StatoAggiornamento.InCorso(fase, frazione.coerceIn(0f, 1f))
    }

    private fun esegui() {
        val zip = File(app.cacheDir, "orario.zip")
        val nuovo = File(app.filesDir, "orario-nuovo.db")
        try {
            scarica(zip) { stato(tx("Scarico l'orario di Roma Mobilità"), 0.4f * it) }
            nuovo.delete()
            File(nuovo.path + "-journal").delete()
            val scrittore = ScrittoreDb(nuovo)
            try {
                ZipFile(zip).use { z ->
                    CostruttoreOrario(z, scrittore) { fase, p -> stato(fase, 0.4f + 0.6f * p) }.costruisci()
                }
                scrittore.completa()
            } catch (e: Throwable) {
                runCatching { scrittore.annulla() }
                throw e
            }
            if (!nuovo.renameTo(fileDb())) throw IOException(tx("Impossibile salvare l'orario"))
        } finally {
            // riuscito o no, non restano 45 MB di zip ne' un database a meta'
            zip.delete()
            nuovo.delete()
        }
        impostazioni.edit().putLong("orario_aggiornato", System.currentTimeMillis()).apply()
        apri()
    }

    private fun scarica(destinazione: File, progresso: (Float) -> Unit) {
        val richiesta = Request.Builder().url(URL_ORARIO).header("User-Agent", agenteUtente).build()
        http.newCall(richiesta).execute().use { risposta ->
            if (!risposta.isSuccessful) throw IOException(tx("Il server ha risposto {0}", risposta.code))
            val corpo = risposta.body
            val totale = corpo.contentLength()
            corpo.byteStream().use { ingresso ->
                destinazione.outputStream().use { uscita ->
                    val buffer = ByteArray(1 shl 16)
                    var letti = 0L
                    var ultimo = 0L
                    while (true) {
                        val n = ingresso.read(buffer)
                        if (n < 0) break
                        uscita.write(buffer, 0, n)
                        letti += n
                        if (totale > 0 && letti - ultimo > 500_000) {
                            ultimo = letti
                            progresso(letti.toFloat() / totale)
                        }
                    }
                }
            }
        }
    }

    fun alternaPreferito(fermataId: String) {
        val nuovi = _preferiti.value.toMutableSet()
        if (!nuovi.add(fermataId)) nuovi.remove(fermataId)
        _preferiti.value = nuovi
        impostazioni.edit().putStringSet("preferiti", nuovi).apply()
        quandoCambia?.invoke(app)
        Sincronia.cambiati()
    }

    fun alternaLineaFissata(fermataId: String, lineaId: String) {
        val chiave = chiaveFissata(fermataId, lineaId)
        val nuove = _fissate.value.toMutableSet()
        if (!nuove.add(chiave)) nuove.remove(chiave)
        _fissate.value = nuove
        impostazioni.edit().putStringSet("linee_fissate", nuove).apply()
        quandoCambia?.invoke(app)
        Sincronia.cambiati()
    }

    // --- tragitti salvati

    fun salvaTragitto(partenza: Luogo, arrivo: Luogo, nome: String) {
        // l'id viene da partenza e arrivo: lo stesso tragitto salvato su due telefoni e' uno solo
        val nuovi = aggiungiTragittoSalvato(_salvati.value, partenza, arrivo, nome, idTragittoSalvato(partenza, arrivo))
        scriviSalvati(nuovi)
    }

    fun rinominaTragitto(id: String, nome: String) {
        scriviSalvati(rinominaTragittoSalvato(_salvati.value, id, nome))
    }

    fun impostaSceltaAvvisi(scelta: SceltaAvvisi) {
        _sceltaAvvisi.value = scelta
        impostazioni.edit().putString("avvisi_scelte", CodificaSceltaAvvisi.scrivi(scelta)).apply()
        quandoCambianoAvvisi?.invoke(app)
    }

    /** Si sono aperte, seguite o prese le [linee]: il telefono lo ricorda (le ultime 4 settimane), se servono per gli avvisi. */
    fun registraLinee(linee: Collection<String>) {
        scriviDiario { diarioConLinee(it, linee.toList(), System.currentTimeMillis()) }
        val nuove = conUsoLinee(_lineeUsate.value, linee, System.currentTimeMillis())
        if (nuove == _lineeUsate.value) return
        impostaLineeUsate(nuove)
    }

    /** Sostituisce l'uso ricordato delle linee (le prove; [registraLinee] lo aggiunge una volta per volta). */
    fun impostaLineeUsate(storico: Map<String, List<Long>>) {
        _lineeUsate.value = storico
        memoriaQui.edit().putString("linee_usate", CodificaAbitudini.scrivi(storico)).apply()
    }

    /** Le tue linee e fermate, per gli avvisi (legge il database: fuori dal thread dell'interfaccia). */
    fun leMieLinee(): LeTueLinee =
        leTueLinee(orario.value, preferiti.value, fissate.value, partenzeNote().values.toList(), promemoria.value)

    /** Le ultime partenze dei tragitti salvati: in memoria, o quelle salvate per i widget. */
    fun partenzeNote(): Map<String, PartenzeTragitto> = partenze.value.ifEmpty { CodificaWidget.leggi(datiWidget())?.partenze.orEmpty() }

    /** Le linee e le fermate di cui arrivano gli avvisi, con le scelte di adesso. */
    fun lineeConAvvisiAdesso(): LeTueLinee = lineeConAvvisi(sceltaAvvisi.value, leMieLinee(), lineeSpesso())

    /** Le linee usate spesso nelle ultime settimane. */
    fun lineeSpesso(): Set<String> = lineeFrequenti(lineeUsate.value, System.currentTimeMillis())

    /** Quando si e' letto l'ultima volta il feed dei bus per gli avvisi (0: mai). */
    var avvisiFeedMs: Long
        get() = impostazioni.getLong("avvisi_feed_ms", 0L)
        set(v) = impostazioni.edit().putLong("avvisi_feed_ms", v).apply()

    /** Gli avvisi gia' notificati (null: mai controllato). */
    fun avvisiVisti(): Set<String>? = CodificaVisti.leggi(impostazioni.getString("avvisi_visti", null))

    fun salvaAvvisiVisti(visti: Set<String>) {
        impostazioni.edit().putString("avvisi_visti", CodificaVisti.scrivi(visti)).apply()
    }

    fun salvaPromemoria(p: Promemoria) = scriviPromemoria(conPromemoria(_promemoria.value, p))

    fun togliPromemoria(id: String) = scriviPromemoria(senzaPromemoria(_promemoria.value, id))

    private fun scriviPromemoria(nuovi: List<Promemoria>) {
        _promemoria.value = nuovi
        impostazioni.edit().putString("promemoria", CodificaPromemoria.scrivi(nuovi)).apply()
        quandoCambianoPromemoria?.invoke(app)
        Sincronia.cambiati()
    }

    /** I promemoria suonano su questo telefono o no (la scelta resta qui). */
    fun impostaPromemoriaQui(si: Boolean) {
        _promemoriaQui.value = si
        impostazioni.edit().putBoolean("promemoria_qui", si).apply()
        quandoCambianoPromemoria?.invoke(app)
    }

    /** Si e' aperta la fermata [id]: il telefono lo ricorda (le ultime 4 settimane). */
    fun registraApertura(id: String) {
        scriviDiario { diarioConFermata(it, id, System.currentTimeMillis()) }
        val nuove = conApertura(_abitudini.value, id, System.currentTimeMillis())
        if (nuove == _abitudini.value) return
        _abitudini.value = nuove
        memoriaQui.edit().putString("abitudini", CodificaAbitudini.scrivi(nuove)).apply()
    }

    /** Sostituisce le aperture ricordate (le prove; [registraApertura] le aggiunge una per volta). */
    fun impostaAbitudini(storico: Map<String, List<Long>>) {
        _abitudini.value = storico
        memoriaQui.edit().putString("abitudini", CodificaAbitudini.scrivi(storico)).apply()
    }

    // --- ultimo mezzo per casa, biglietto, pioggia, calendario, il tuo mese

    fun impostaUltimoMezzo(scelta: SceltaUltimoMezzo) {
        val casaCambiata = (ultimoMezzo.value.casa != null) != (scelta.casa != null)
        _ultimoMezzo.value = scelta
        // dove torni la sera non finisce nel backup di Google
        memoriaQui.edit().putString("ultimo_mezzo", CodificaUltimoMezzo.scrivi(scelta)).apply()
        quandoCambianoSveglie?.invoke(app)
        // "Portami a casa" tra le scorciatoie dell'icona
        if (casaCambiata) quandoCambia?.invoke(app)
    }

    /** "Ho timbrato": il conto alla rovescia parte adesso ([tipo] null: via il biglietto). */
    fun timbra(tipo: String?, quando: Long = System.currentTimeMillis()) {
        val b = tipo?.let { BigliettoTimbrato(it, quando) }
        _biglietto.value = b
        memoriaQui.edit().putString("biglietto", CodificaBiglietto.scrivi(b)).apply()
        quandoCambianoSveglie?.invoke(app)
    }

    fun impostaAbbonamento(a: Abbonamento?) {
        _abbonamento.value = a
        impostazioni.edit().putString("abbonamento", CodificaAbbonamento.scrivi(a)).apply()
        quandoCambianoSveglie?.invoke(app)
    }

    fun impostaMappaDalVivo(si: Boolean) {
        _mappaDalVivo.value = si
        impostazioni.edit().putBoolean("mappa_dal_vivo", si).apply()
    }

    fun impostaPulsanti(scelta: SceltaPulsanti) {
        _pulsanti.value = scelta
        memoriaQui.edit().putString("pulsanti_home", CodificaPulsanti.scrivi(scelta)).apply()
    }

    fun impostaSuggerimenti(si: Boolean) {
        _suggerimenti.value = si
        OpzioniFermata.suggerimenti = si
        impostazioni.edit().putBoolean("suggerimenti", si).apply()
    }

    /** Come il buongiorno: arriva da questo telefono, la scelta resta qui. */
    fun impostaSettimana(scelta: SceltaSettimana) {
        _settimana.value = scelta
        memoriaQui.edit().putString("settimana", CodificaSettimana.scrivi(scelta)).putLong("settimana_dal", System.currentTimeMillis()).apply()
        quandoCambianoSveglie?.invoke(app)
    }

    /** Da quando vale: spostando giorno e ora non arriva subito quella di prima. */
    fun settimanaDal(): Long = memoriaQui.getLong("settimana_dal", 0L)

    fun impostaSvegliami(codice: String) {
        _svegliami.value = codice
        impostazioni.edit().putString("svegliami", codice).apply()
        quandoCambiaSveglia?.invoke(app)
    }

    fun salvaMioTreno(t: MioTreno) = scriviMieiTreni(conMioTreno(_mieiTreni.value, t))

    fun togliMioTreno(id: String) = scriviMieiTreni(senzaMioTreno(_mieiTreni.value, id))

    private fun scriviMieiTreni(nuovi: List<MioTreno>) {
        _mieiTreni.value = nuovi
        memoriaQui.edit().putString("miei_treni", CodificaMioTreno.scrivi(nuovi)).apply()
        // il widget cambia subito; come va il treno lo guarda il prossimo aggiornamento
        salvaVociTreno(prossimeVociTreno(nuovi, vociTreno(), System.currentTimeMillis()))
        quandoCambianoSveglie?.invoke(app)
    }

    /** Il buongiorno arriva da questo telefono: la scelta resta qui, non passa sugli altri. */
    fun impostaBuongiorno(scelta: SceltaBuongiorno) {
        _buongiorno.value = scelta
        // da adesso: spostando l'ora indietro non arriva subito quello di stamattina
        memoriaQui.edit().putString("buongiorno", CodificaBuongiorno.scrivi(scelta)).putLong("buongiorno_dal", System.currentTimeMillis()).apply()
        quandoCambianoSveglie?.invoke(app)
    }

    /** Da quando vale il buongiorno: appena installata, l'app non manda quello di un'ora fa. */
    fun buongiornoDal(): Long {
        val dal = memoriaQui.getLong("buongiorno_dal", 0L)
        if (dal > 0) return dal
        return System.currentTimeMillis().also { memoriaQui.edit().putLong("buongiorno_dal", it).apply() }
    }

    fun impostaAvvisoBlocco(si: Boolean) {
        _avvisoBlocco.value = si
        memoriaQui.edit().putBoolean("avviso_blocco", si).apply()
        quandoCambianoSveglie?.invoke(app)
    }

    fun impostaOrariNotifiche(o: OrariNotifiche) {
        _orariNotifiche.value = o
        impostazioni.edit().putString("orari_notifiche", CodificaOrariNotifiche.scrivi(o)).apply()
        quandoCambianoSveglie?.invoke(app)
    }

    fun impostaSemplice(si: Boolean) {
        _semplice.value = si
        impostazioni.edit().putBoolean("semplice", si).apply()
    }

    fun impostaVoceGuida(codice: String) {
        _voceGuida.value = codice
        impostazioni.edit().putString("voce_guida", codice).apply()
    }

    fun impostaArrivoVivo(si: Boolean) {
        _arrivoVivo.value = si
        impostazioni.edit().putBoolean("arrivo_dal_vivo", si).apply()
    }

    /** E' arrivata una notifica: si ritrova in "Avvisi ricevuti". [aggiorna]: completa quella di prima con lo stesso [id]. */
    fun ricordaAvviso(id: String, titolo: String, testo: String, apri: String, aggiorna: Boolean = false) {
        val adesso = System.currentTimeMillis()
        val a = AvvisoRicevuto(id, adesso, titolo, testo, apri)
        scriviStorico(if (aggiorna) StoricoAvvisi.aggiornata(_storico.value, a, adesso) else StoricoAvvisi.con(_storico.value, a, adesso))
    }

    fun svuotaStorico() = scriviStorico(emptyList())

    private fun scriviStorico(nuovo: List<AvvisoRicevuto>) {
        _storico.value = nuovo
        memoriaQui.edit().putString("storico_avvisi", StoricoAvvisi.scrivi(nuovo)).apply()
    }

    // --- il primo avvio e le novita'

    /** La build delle ultime novita' viste (0: mai). */
    var novitaViste: Int
        get() = impostazioni.getInt("novita_viste", 0)
        set(v) = impostazioni.edit().putInt("novita_viste", v).apply()

    /** Cosa mostrare aprendo Palina: i tre passi, le novita' o niente. */
    fun allAvvio(): AllAvvio {
        val nuova = runCatching { app.packageManager.getPackageInfo(app.packageName, 0).let { it.firstInstallTime == it.lastUpdateTime } }.getOrDefault(true)
        val conDati = preferiti.value.isNotEmpty() || salvati.value.isNotEmpty() || ultimoMezzo.value.casa != null || luoghiRecenti().isNotEmpty()
        return allAvvio(novitaViste, BuildConfig.VERSION_CODE, nuova, conDati)
    }

    /** Il volo da non perdere (null: si toglie), con la partenza gia' calcolata se c'e'. */
    fun salvaVolo(v: Volo?, partenza: PartenzaAppuntamento? = null) {
        _volo.value = v
        memoriaQui.edit().putString("volo", CodificaVolo.scrivi(v)).apply()
        salvaPartenzaVolo(partenza)
        quandoCambianoSveglie?.invoke(app)
    }

    fun salvaPartenzaVolo(p: PartenzaAppuntamento?) {
        _partenzaVolo.value = p
        memoriaQui.edit().putString("partenza_volo", CodificaAppuntamenti.scrivi(listOfNotNull(p))).apply()
    }

    fun impostaConPioggia(si: Boolean) {
        _conPioggia.value = si
        OpzioniTragitti.conPioggia = si
        impostazioni.edit().putBoolean("tragitti_pioggia", si).apply()
    }

    fun impostaConCalendario(si: Boolean) {
        _conCalendario.value = si
        impostazioni.edit().putBoolean("calendario", si).apply()
        if (!si) salvaAppuntamenti(emptyList())
        quandoCambianoSveglie?.invoke(app)
    }

    fun salvaAppuntamenti(elenco: List<PartenzaAppuntamento>) {
        _appuntamenti.value = elenco
        memoriaQui.edit().putString("appuntamenti", CodificaAppuntamenti.scrivi(elenco)).apply()
    }

    /** Spegnendolo si cancella quello che c'era. */
    fun impostaContaMese(si: Boolean) {
        _contaMese.value = si
        impostazioni.edit().putBoolean("conta_mese", si).apply()
        if (!si) {
            _diario.value = emptyMap()
            memoriaQui.edit().remove("diario").apply()
        }
    }

    private fun scriviDiario(cambia: (Diario) -> Diario) {
        if (!_contaMese.value) return
        val nuovo = cambia(_diario.value)
        if (nuovo == _diario.value) return
        _diario.value = nuovo
        memoriaQui.edit().putString("diario", CodificaDiario.scrivi(nuovo)).apply()
    }

    fun registraRicerca() = scriviDiario { diarioConRicerca(it, System.currentTimeMillis()) }

    /** Un viaggio seguito con Avvisami e' finito ([json]: il seguimento salvato). */
    fun registraViaggio(json: String?) {
        scriviDiario { diarioDaSalvato(it, json, System.currentTimeMillis()) }
    }

    /** L'ultimo stato della metro, per il widget. */
    fun statoFerro(): StatoFerro? = if (::app.isInitialized) CodificaStatoFerro.leggi(memoriaQui.getString("stato_ferro", null)) else null

    fun salvaStatoFerro(s: StatoFerro) {
        memoriaQui.edit().putString("stato_ferro", CodificaStatoFerro.scrivi(s)).apply()
    }

    /** Le prossime partenze dei treni seguiti, per il widget e l'orologio. */
    fun vociTreno(): List<VoceTreno> = if (::app.isInitialized) CodificaVociTreno.leggi(memoriaQui.getString("voci_treno", null)) else emptyList()

    fun salvaVociTreno(voci: List<VoceTreno>) {
        val testo = CodificaVociTreno.scrivi(voci)
        if (testo == memoriaQui.getString("voci_treno", null)) return
        memoriaQui.edit().putString("voci_treno", testo).apply()
        quandoCambiaTreno?.invoke(app)
    }

    private val unTreno = Mutex()

    /** Guarda come vanno i treni che partono tra poco (se non lo si e' appena fatto). */
    suspend fun guardaTreni(ogniMs: Long = 4 * 60_000L, attesaMs: Long = 12_000L): List<VoceTreno> = unTreno.withLock {
        val elenco = _mieiTreni.value
        val o = orario.value
        val voci = if (elenco.isEmpty() || o == null) prossimeVociTreno(elenco, vociTreno(), System.currentTimeMillis())
        else aggiornaVociTreno(o, elenco, vociTreno(), System.currentTimeMillis(), ogniMs, attesaMs)
        // cambiati mentre si guardava: si tengono solo quelli di adesso
        val buone = if (elenco == _mieiTreni.value) voci else prossimeVociTreno(_mieiTreni.value, voci, System.currentTimeMillis())
        salvaVociTreno(buone)
        buone
    }

    /** "Evita una linea" nei tragitti, o "Usa di nuovo" se e' gia' evitata. */
    fun evitaLinea(linea: LineaEvitata) {
        val adesso = System.currentTimeMillis()
        impostaLineeEvitate(cambiaLineaEvitata(lineeEvitateAttive(_lineeEvitate.value, adesso), linea, adesso))
    }

    /** Il piano B: i tragitti senza la linea ferma, per tre ore. */
    fun applicaPianoB(evitate: List<LineaEvitata>) =
        impostaLineeEvitate(conPianoB(_lineeEvitate.value, evitate, System.currentTimeMillis()))

    private fun impostaLineeEvitate(nuove: List<LineaEvitata>) {
        _lineeEvitate.value = nuove
        OpzioniTragitti.lineeEvitate = nuove
        impostazioni.edit().putString("tragitti_linee_evitate", CodificaLineeEvitate.scrivi(nuove)).apply()
        // i widget dei tragitti salvati si rifanno senza (o di nuovo con) quella linea
        quandoCambia?.invoke(app)
    }

    fun impostaSenzaGradini(si: Boolean) {
        _senzaGradini.value = si
        OpzioniTragitti.senzaGradini = si
        impostazioni.edit().putBoolean("tragitti_senza_gradini", si).apply()
        Sincronia.cambiati()
    }

    /** Il nome della fermata [id] ("Lavoro"); vuoto lo toglie. */
    fun rinominaFermata(id: String, nome: String) {
        val nuovi = conNomeFermata(_nomi.value, id, nome)
        _nomi.value = nuovi
        impostazioni.edit().putString("nomi_fermate", CodificaNomi.scrivi(nuovi)).apply()
        quandoCambia?.invoke(app)
        Sincronia.cambiati()
    }

    fun rimuoviTragitto(id: String) {
        scriviSalvati(rimuoviTragittoSalvato(_salvati.value, id))
        _partenze.value = _partenze.value - id
        val restano = senzaPromemoriaDelTragitto(_promemoria.value, id)
        if (restano.size != _promemoria.value.size) scriviPromemoria(restano)
    }

    private fun scriviSalvati(nuovi: List<TragittoSalvato>) {
        _salvati.value = nuovi
        impostazioni.edit().putString("tragitti_salvati", CodificaTragittiSalvati.scrivi(nuovi)).apply()
        quandoCambia?.invoke(app)
        Sincronia.cambiati()
    }

    /**
     * Le partenze del tragitto salvato [t] (Transitous): si richiedono solo se
     * sono vecchie di 2 minuti o non ce ne sono piu' di future.
     */
    suspend fun aggiornaPartenze(t: TragittoSalvato, forza: Boolean = false) {
        val prima = _partenze.value[t.id]
        val adesso = System.currentTimeMillis()
        if (!forza && partenzeAncoraBuone(prima, adesso)) return
        val posizione = if (t.partenza.tipo == TipoLuogo.POSIZIONE) posizioneAttuale(app)?.let { Punto(it.latitude, it.longitude) } else null
        val nuove = partenzeTragittoSalvato(t, posizione, _orario.value)
        // senza rete restano quelle di prima
        _partenze.value = _partenze.value + (t.id to partenzeDaTenere(prima, nuove, adesso))
    }

    // --- l'ultima posizione, anche dopo che l'app si e' chiusa (per i widget)

    /** [precisione] in metri: una stima larga non prende il posto di una buona di poco fa, una migliore si salva subito. */
    fun ricordaPosizione(lat: Double, lon: Double, precisione: Float) {
        if (!::app.isInitialized) return
        val adesso = System.currentTimeMillis()
        val passati = adesso - memoriaQui.getLong("posizione_ms", 0L)
        val di = memoriaQui.getFloat("posizione_precisione", 5_000f)
        if (passati in 0 until 30_000 && precisione > di / 2) return
        if (passati in 0 until 5 * 60_000 && precisione > 500f && precisione > di * 2) return
        memoriaQui.edit()
            .putString("posizione", "$lat,$lon")
            .putLong("posizione_ms", adesso)
            .putFloat("posizione_precisione", precisione)
            .apply()
    }

    /** L'ultima posizione salvata, se di meno di [etaMassimaMs]. */
    fun posizioneRicordata(etaMassimaMs: Long = 6 * 3600_000L): Punto? {
        if (!::app.isInitialized) return null
        if (System.currentTimeMillis() - memoriaQui.getLong("posizione_ms", 0L) > etaMassimaMs) return null
        val parti = memoriaQui.getString("posizione", null)?.split(',') ?: return null
        val lat = parti.getOrNull(0)?.toDoubleOrNull() ?: return null
        val lon = parti.getOrNull(1)?.toDoubleOrNull() ?: return null
        return Punto(lat, lon)
    }

    /** Quando si e' saputa l'ultima posizione (0: mai). */
    fun posizioneRicordataMs(): Long = if (::app.isInitialized) memoriaQui.getLong("posizione_ms", 0L) else 0L

    /** I dati dei widget, salvati in JSON: si ridisegnano ogni minuto anche se l'app e' stata chiusa. */
    fun datiWidget(): String? = if (::app.isInitialized) memoriaQui.getString("widget", null) else null

    fun salvaDatiWidget(json: String) {
        memoriaQui.edit().putString("widget", json).apply()
    }

    fun scegliAspetto(aspetto: Aspetto) {
        _aspetto.value = aspetto
        impostazioni.edit().putString("aspetto", aspetto.name).apply()
    }

    fun scegliCifreLed(attive: Boolean) {
        _cifreLed.value = attive
        impostazioni.edit().putBoolean("cifre_led", attive).apply()
    }

    /** Sceglie la lingua dei testi ("" per seguire il telefono): poi le schermate vanno ridisegnate. */
    fun impostaLinguaScelta(codice: String) {
        _lingua.value = codice
        impostazioni.edit().putString("lingua", codice).apply()
        impostaLingua(app, codice)
    }

    /** La lingua del telefono e' cambiata (o quella scelta per l'app in Android 13). */
    fun linguaDelSistemaCambiata(context: Context) {
        impostaLingua(context, _lingua.value)
    }

    /** Ultimi luoghi scelti per i tragitti, dal piu' recente. */
    fun luoghiRecenti(): List<Luogo> =
        impostazioni.getString("luoghi_recenti", "").orEmpty().lines().mapNotNull { luogoDaRiga(it) }

    fun ricordaLuogo(luogo: Luogo) {
        if (luogo.tipo == TipoLuogo.POSIZIONE || !luogo.haCoordinate) return
        val elenco = listOf(luogo) + luoghiRecenti().filter { it.nome != luogo.nome || it.dettaglio != luogo.dettaglio }
        impostazioni.edit().putString("luoghi_recenti", elenco.take(8).joinToString("\n") { it.inRiga() }).apply()
        Sincronia.cambiati()
    }

    // --- backup e sincronizzazione

    /** I dati dell'utente come sono adesso (le stesse chiavi dell'iPhone). */
    fun vistaUtente(): VistaUtente = vistaDaChiavi(
        preferiti = _preferiti.value.toList(),
        fissate = _fissate.value.toList(),
        nomi = CodificaNomi.scrivi(_nomi.value),
        tragitti = CodificaTragittiSalvati.scrivi(_salvati.value),
        luoghi = impostazioni.getString("luoghi_recenti", "").orEmpty(),
        promemoria = CodificaPromemoria.scrivi(_promemoria.value),
        senzaGradini = _senzaGradini.value,
    )

    /** I dati arrivati da un altro dispositivo, da un file o da una copia: si riscrivono le chiavi. */
    fun applicaVistaUtente(v: VistaUtente) {
        val c = chiaviDaVista(v)
        val cambiano = v.promemoria != _promemoria.value || v.tragitti != _salvati.value
        val scritte = impostazioni.edit()
            .putStringSet("preferiti", c.preferiti.toSet())
            .putStringSet("linee_fissate", c.fissate.toSet())
            .putString("nomi_fermate", c.nomi)
            .putString("tragitti_salvati", c.tragitti)
            .putString("luoghi_recenti", c.luoghi)
            .putString("promemoria", c.promemoria)
            .putBoolean("tragitti_senza_gradini", c.senzaGradini)
            // subito su disco: se Android chiude l'app qui, alla riapertura ci sono gia' (vedi [Sincronia.applicata])
            .commit()
        _preferiti.value = v.preferiti
        _fissate.value = v.fissate
        _nomi.value = v.nomi
        _salvati.value = v.tragitti
        _promemoria.value = v.promemoria
        _senzaGradini.value = v.senzaGradini
        OpzioniTragitti.senzaGradini = v.senzaGradini
        if (scritte) Sincronia.applicata()
        quandoCambia?.invoke(app)
        // solo se e' cambiato qualcosa che suona: Drive porta spesso altro (un luogo recente)
        if (cambiano) quandoCambianoPromemoria?.invoke(app)
    }
}
