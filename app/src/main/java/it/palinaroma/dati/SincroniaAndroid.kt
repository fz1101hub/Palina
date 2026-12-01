package it.palinaroma.dati

import android.content.Context
import android.os.Build
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
        runCatching { m.avvia(Archivio.vistaUtente(), System.currentTimeMillis()) }
            .onFailure { Log.e("Sincronia", "avvio", it) }
        motore = m
        _versione.value++
    }

    val pronta: Boolean get() = motore != null

    /** Dopo ogni modifica di preferite, nomi, tragitti, luoghi, promemoria o "senza gradini". */
    fun cambiati() {
        val m = motore ?: return
        runCatching { if (m.registra(Archivio.vistaUtente(), System.currentTimeMillis())) _versione.value++ }
            .onFailure { Log.e("Sincronia", "registra", it) }
    }

    fun stato(): String = motore?.stato(System.currentTimeMillis()).orEmpty()

    fun dispositivi(): List<VoceDispositivo> = motore?.dispositivi(System.currentTimeMillis()).orEmpty()

    fun rimuoviDispositivo(id: String) {
        motore?.rimuoviDispositivo(id)
        _versione.value++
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

    /** Il file di questo telefono per i canali (tutti i dati gia' uniti). */
    fun fileDaInviare(): String? = motore?.fileDaInviare(System.currentTimeMillis())

    val daInviare: Boolean get() = motore?.daInviare == true

    fun inviato() {
        motore?.inviato(System.currentTimeMillis())
        _versione.value++
    }

    val idQuestoDispositivo: String? get() = motore?.dispositivo?.id
}
