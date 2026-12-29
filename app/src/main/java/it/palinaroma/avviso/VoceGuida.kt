package it.palinaroma.avviso

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import it.palinaroma.dati.Archivio
import it.palinaroma.dati.Lingua
import it.palinaroma.dati.Lingue
import it.palinaroma.ponte.parlaAdesso
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

/** La lingua della voce: quella dei testi di Palina. */
fun localeDellaVoce(): Locale = when (Lingue.attuale) {
    Lingua.IT -> Locale.ITALIAN
    Lingua.EN -> Locale.UK
    Lingua.FR -> Locale.FRENCH
    Lingua.ES -> Locale.forLanguageTag("es-ES")
    Lingua.DE -> Locale.GERMAN
    Lingua.PT -> Locale.forLanguageTag("pt-BR")
}

/**
 * La guida a voce: legge le frasi del motore (GuidaVoce.kt) come un navigatore, abbassando la
 * musica mentre parla. Di solito solo con le cuffie; la voce e' quella installata nel telefono.
 */
object VoceGuida {
    /** Le uscite che sente solo chi viaggia (il Bluetooth puo' essere anche una cassa: non si puo' sapere). */
    private val CUFFIE = setOf(
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_USB_HEADSET,
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_HEARING_AID,
        AudioDeviceInfo.TYPE_BLE_HEADSET,
    )

    private val AUDIO = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    private var voce: TextToSpeech? = null
    private var pronta = false
    private var inAttesa: String? = null
    private var fuoco: AudioFocusRequest? = null
    private var numero = 0

    private val _senzaVoce = MutableStateFlow(false)

    /** Sul telefono manca la sintesi vocale: lo si dice nelle Impostazioni. */
    val senzaVoce: StateFlow<Boolean> = _senzaVoce.asStateFlow()

    /** L'ultima frase detta (le prove sull'emulatore). */
    @Volatile
    var ultima: String? = null
        private set

    private fun audio(context: Context) = context.getSystemService(AudioManager::class.java)

    fun conCuffie(context: Context): Boolean =
        runCatching { audio(context)?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)?.any { it.type in CUFFIE } == true }.getOrDefault(false)

    /** Dice la [frase], se la scelta e le cuffie lo permettono e non sta suonando la sveglia. */
    fun diSeServe(context: Context, frase: String) {
        if (Suoneria.suona.value != null || !parlaAdesso(Archivio.voceGuida.value, conCuffie(context))) return
        di(context, frase)
    }

    fun di(context: Context, frase: String) {
        val app = context.applicationContext
        ultima = frase
        val v = voce
        if (v != null && pronta) {
            parla(app, v, frase)
            return
        }
        inAttesa = frase
        if (v != null) return
        voce = TextToSpeech(app) { stato ->
            val t = voce
            pronta = stato == TextToSpeech.SUCCESS && t != null
            _senzaVoce.value = !pronta
            if (!pronta || t == null) {
                // la prossima frase riprova da capo
                runCatching { t?.shutdown() }
                voce = null
                inAttesa = null
                return@TextToSpeech
            }
            t.setAudioAttributes(AUDIO)
            t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) = Unit
                override fun onDone(id: String?) = finita(app, id)

                @Deprecated("Lo chiama Android 8")
                override fun onError(id: String?) = finita(app, id)
                override fun onError(id: String?, errore: Int) = finita(app, id)
                override fun onStop(id: String?, interrotta: Boolean) = finita(app, id)
            })
            inAttesa?.let {
                inAttesa = null
                parla(app, t, it)
            }
        }
    }

    private fun parla(context: Context, v: TextToSpeech, frase: String) {
        val lingua = localeDellaVoce()
        val esito = runCatching { v.setLanguage(lingua) }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
        _senzaVoce.value = esito == TextToSpeech.LANG_MISSING_DATA || esito == TextToSpeech.LANG_NOT_SUPPORTED
        // con un'altra lingua leggerebbe male i nomi delle fermate, ma e' meglio di niente
        val f = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(AUDIO).build()
        lascia(context)
        // al telefono non si parla sopra
        if (audio(context)?.requestAudioFocus(f) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return
        fuoco = f
        numero++
        if (v.speak(frase, TextToSpeech.QUEUE_FLUSH, null, "guida-$numero") != TextToSpeech.SUCCESS) lascia(context)
    }

    /** La musica torna al suo volume; se intanto e' partita un'altra frase ci pensa quella. */
    private fun finita(context: Context, id: String?) {
        if (id == "guida-$numero") lascia(context)
    }

    private fun lascia(context: Context) {
        fuoco?.let { f -> runCatching { audio(context)?.abandonAudioFocusRequest(f) } }
        fuoco = null
    }

    /** Toccato "Fine viaggio": si smette anche a meta' frase. */
    fun zitta(context: Context) {
        inAttesa = null
        runCatching { voce?.stop() }
        // finito il viaggio la sintesi vocale del telefono non resta accesa per Palina
        runCatching { voce?.shutdown() }
        voce = null
        pronta = false
        lascia(context.applicationContext)
    }
}
