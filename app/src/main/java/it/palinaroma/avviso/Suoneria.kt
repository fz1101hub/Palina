package it.palinaroma.avviso

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import it.palinaroma.R
import it.palinaroma.ponte.AvvisoOra
import it.palinaroma.ponte.TestiSveglia
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.math.max

/**
 * "Svegliami alla fermata": suona come una sveglia (anche in silenzioso) e vibra finche' non si
 * tocca "Sono sveglio", con la schermata intera sopra al blocco. Quando suonare lo decide il
 * motore; qui il suono, la vibrazione e la notifica.
 */
object Suoneria {
    private const val CANALE = "sveglia_fermata"
    private const val ID = 23

    /** Dopo tre minuti si e' scesi, o la fermata e' passata: suonare ancora non serve. */
    private const val DURATA_MS = 3 * 60_000L

    /** Se il volume delle sveglie e' piu' basso di cosi' (parte del massimo) si alza mentre suona. */
    private const val VOLUME_MINIMO = 0.6

    private val ambito = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _suona = MutableStateFlow<AvvisoOra?>(null)

    /** Cosa sta suonando (null: silenzio). */
    val suona: StateFlow<AvvisoOra?> = _suona.asStateFlow()

    private var suono: MediaPlayer? = null
    private var fuoco: AudioFocusRequest? = null
    private var volumePrima: Int? = null
    private var fine: Job? = null

    private val AUDIO = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()

    fun preparaCanale(context: Context) {
        context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(
            NotificationChannel(CANALE, TestiSveglia.CANALE, NotificationManager.IMPORTANCE_HIGH).apply {
                description = TestiSveglia.CANALE_NOTA
                // il suono e la vibrazione li fa [suona]: la notifica da sola suonerebbe una volta
                setSound(null, null)
                enableVibration(false)
                setBypassDnd(true)
                setShowBadge(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            },
        )
    }

    fun suona(context: Context, a: AvvisoOra) {
        val app = context.applicationContext
        zittisci(app)
        _suona.value = a
        preparaCanale(app)
        runCatching { NotificationManagerCompat.from(app).notify(ID, notifica(app, a)) }
        alzaVolume(app)
        fuoco = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(AUDIO).build().also { f ->
            runCatching { audio(app)?.requestAudioFocus(f) }
        }
        suono = musica(app)
        vibra(app)
        fine = ambito.launch {
            delay(DURATA_MS)
            ferma(app)
        }
    }

    /** "Sono sveglio". */
    fun ferma(context: Context) {
        val app = context.applicationContext
        zittisci(app)
        _suona.value = null
        runCatching { NotificationManagerCompat.from(app).cancel(ID) }
    }

    private fun zittisci(context: Context) {
        fine?.cancel()
        fine = null
        suono?.let { runCatching { it.stop() }; runCatching { it.release() } }
        suono = null
        runCatching { vibratore(context)?.cancel() }
        fuoco?.let { f -> runCatching { audio(context)?.abandonAudioFocusRequest(f) } }
        fuoco = null
        volumePrima?.let { v -> runCatching { audio(context)?.setStreamVolume(AudioManager.STREAM_ALARM, v, 0) } }
        volumePrima = null
    }

    private fun audio(context: Context) = context.getSystemService(AudioManager::class.java)

    private fun alzaVolume(context: Context) {
        val a = audio(context) ?: return
        runCatching {
            val massimo = a.getStreamMaxVolume(AudioManager.STREAM_ALARM)
            val serve = max(1, (massimo * VOLUME_MINIMO).toInt())
            val adesso = a.getStreamVolume(AudioManager.STREAM_ALARM)
            if (adesso < serve) {
                a.setStreamVolume(AudioManager.STREAM_ALARM, serve, 0)
                volumePrima = adesso
            }
        }
    }

    /** La sveglia scelta nel telefono; se non c'e' (o non si apre) quella delle chiamate. */
    private fun musica(context: Context): MediaPlayer? {
        for (tipo in listOf(RingtoneManager.TYPE_ALARM, RingtoneManager.TYPE_RINGTONE, RingtoneManager.TYPE_NOTIFICATION)) {
            val uri = runCatching { RingtoneManager.getActualDefaultRingtoneUri(context, tipo) }.getOrNull() ?: RingtoneManager.getDefaultUri(tipo) ?: continue
            val m = MediaPlayer()
            try {
                m.setAudioAttributes(AUDIO)
                m.setDataSource(context, uri)
                m.isLooping = true
                m.prepare()
                m.start()
                return m
            } catch (e: Exception) {
                Log.w("Suoneria", "suono non disponibile", e)
                runCatching { m.release() }
            }
        }
        return null
    }

    private fun vibratore(context: Context): Vibrator? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        else @Suppress("DEPRECATION") (context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator)

    private fun vibra(context: Context) {
        val v = vibratore(context) ?: return
        val ritmo = VibrationEffect.createWaveform(longArrayOf(0, 700, 300, 700, 900), 0)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) v.vibrate(ritmo, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))
            else @Suppress("DEPRECATION") v.vibrate(ritmo, AUDIO)
        }
    }

    private fun notifica(context: Context, a: AvvisoOra): Notification {
        val apri = PendingIntent.getActivity(
            context, 51, Intent(context, SvegliaActivity::class.java).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val sveglio = PendingIntent.getBroadcast(context, 52, Intent(context, RicevitoreSveglio::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return NotificationCompat.Builder(context, CANALE)
            .setSmallIcon(R.drawable.ic_notifica)
            .setContentTitle(a.titolo)
            .setContentText(a.testo)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setLocalOnly(true)
            .setContentIntent(apri)
            // sopra al blocco schermo; dove Android non lo permette resta la notifica in alto, e suona lo stesso
            .setFullScreenIntent(apri, true)
            // tolta con un gesto vale come "Sono sveglio"
            .setDeleteIntent(sveglio)
            .addAction(NotificationCompat.Action.Builder(null, TestiSveglia.FERMA, sveglio).build())
            .build()
    }
}

/** "Sono sveglio" dalla notifica. */
class RicevitoreSveglio : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Suoneria.ferma(context)
        InviaPolso.sveglio(context)
    }
}
