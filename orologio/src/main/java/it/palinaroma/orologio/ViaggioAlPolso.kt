package it.palinaroma.orologio

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibratorManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.foundation.lazy.ScalingLazyListScope
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.OutlinedButton
import androidx.wear.compose.material3.Text
import androidx.wear.ongoing.OngoingActivity
import androidx.wear.ongoing.Status
import it.palinaroma.dati.tx
import it.palinaroma.ponte.CodificaPolso
import it.palinaroma.ponte.Ponte
import it.palinaroma.ponte.TestiPolso
import it.palinaroma.ponte.TestiSveglia
import it.palinaroma.ponte.ViaggioPolso
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Il viaggio in corso sul telefono ("Guidami", "Avvisami"), al polso: il passo di adesso con il
 * conto alla rovescia, i passi dopo, e la vibrazione quando c'e' da uscire, scendere o cambiare.
 * I conti li fa il telefono; qui arriva gia' tutto scritto ([ViaggioPolso]).
 */
object ViaggioAlPolso {
    private const val PREFERENZE = "orologio"
    private const val CANALE = "viaggio"
    private const val CANALE_AVVISO = "viaggio_avviso"
    private const val ID = 9
    private const val ID_AVVISO = 10
    const val VIAGGIO = "viaggio"

    private val sfondo = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _viaggio = MutableStateFlow<ViaggioPolso?>(null)
    val viaggio: StateFlow<ViaggioPolso?> = _viaggio.asStateFlow()

    private fun preferenze(context: Context) = context.getSharedPreferences(PREFERENZE, Context.MODE_PRIVATE)

    /** Quello salvato, all'apertura: se il telefono tace da troppo non e' piu' un viaggio in corso. */
    fun carica(context: Context) {
        if (_viaggio.value == null) {
            _viaggio.value = CodificaPolso.leggi(preferenze(context).getString("viaggio", null))?.takeIf { System.currentTimeMillis() - it.inviatoMs < 60 * 60_000L }
        }
    }

    /** Un passo arrivato dal telefono (vuoto: il viaggio e' finito). */
    fun salva(context: Context, json: String) {
        val app = context.applicationContext
        val nuovo = CodificaPolso.leggi(json)
        val prima = _viaggio.value
        // due arrivi in ordine inverso: vale l'ultimo mandato
        if (nuovo != null && prima != null && nuovo.inviatoMs < prima.inviatoMs) return
        _viaggio.value = nuovo
        preferenze(app).edit().putString("viaggio", json).apply()
        val gestore = NotificationManagerCompat.from(app)
        if (nuovo == null) {
            smettiDiVibrare(app)
            runCatching { gestore.cancel(ID) }
            runCatching { gestore.cancel(ID_AVVISO) }
            return
        }
        preparaCanali(app)
        runCatching { gestore.notify(ID, notifica(app, nuovo)) }
        val visto = preferenze(app).getString("viaggio_evento", "")
        if (nuovo.evento != visto) {
            preferenze(app).edit().putString("viaggio_evento", nuovo.evento).apply()
            if (nuovo.evento.isEmpty()) {
                // "Sono sveglio" toccato sul telefono
                smettiDiVibrare(app)
                runCatching { gestore.cancel(ID_AVVISO) }
            } else if (System.currentTimeMillis() - nuovo.eventoMs < ViaggioPolso.EVENTO_VALIDO_MS) {
                avvisa(app, nuovo)
            }
        }
    }

    private fun preparaCanali(context: Context) {
        val gestore = context.getSystemService(NotificationManager::class.java) ?: return
        gestore.createNotificationChannel(
            NotificationChannel(CANALE, TestiPolso.IN_VIAGGIO, NotificationManager.IMPORTANCE_DEFAULT).apply {
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
            },
        )
        gestore.createNotificationChannel(
            NotificationChannel(CANALE_AVVISO, tx("Avvisi per uscire e scendere"), NotificationManager.IMPORTANCE_HIGH).apply {
                // la vibrazione la fa [vibra]: piu' lunga di quella delle notifiche
                enableVibration(false)
                setShowBadge(false)
            },
        )
    }

    private fun apri(context: Context): PendingIntent = PendingIntent.getActivity(
        context, 3,
        Intent(context, Principale::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra(VIAGGIO, true),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** In corso: sul quadrante l'icona e il conto alla rovescia (da Wear OS 7 un Live Update). */
    private fun notifica(context: Context, v: ViaggioPolso): android.app.Notification {
        val adesso = System.currentTimeMillis()
        val conto = v.contoMs > adesso + 60_000
        val b = NotificationCompat.Builder(context, CANALE)
            .setSmallIcon(R.drawable.ic_notifica)
            .setContentTitle(v.passo)
            .setContentText(v.testo)
            .setStyle(NotificationCompat.BigTextStyle().bigText(v.testo))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
            .setColor(v.colore.toInt())
            .setRequestPromotedOngoing(true)
            .setContentIntent(apri(context))
            // se il telefono si spegne o si allontana, dopo un po' la notifica se ne va da sola
            .setTimeoutAfter(30 * 60_000L)
        if (conto) b.setWhen(v.contoMs).setShowWhen(true) else b.setShortCriticalText(if (v.contoMs > 0) tx("ora§adesso") else null)
        if (Build.VERSION.SDK_INT < 37) {
            val stato = Status.Builder().addTemplate("#linea# · #tempo#")
                .addPart("linea", Status.TextPart(v.linea.ifEmpty { "Palina" }))
                .addPart("tempo", if (conto) Status.TimerPart(v.contoMs) else Status.TextPart(tx("ora§adesso")))
                .build()
            OngoingActivity.Builder(context, ID, b).setStaticIcon(R.drawable.ic_notifica).setTouchIntent(apri(context)).setStatus(stato)
                .setTitle(v.passo).setCategory(NotificationCompat.CATEGORY_NAVIGATION).build().apply(context)
        }
        return b.build()
    }

    private fun avvisa(context: Context, v: ViaggioPolso) {
        val n = NotificationCompat.Builder(context, CANALE_AVVISO)
            .setSmallIcon(R.drawable.ic_notifica)
            .setContentTitle(v.eventoTitolo)
            .setContentText(v.eventoTesto)
            .setStyle(NotificationCompat.BigTextStyle().bigText(v.eventoTesto))
            .setCategory(if (v.daSvegliare) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setTimeoutAfter(5 * 60_000L)
            .setContentIntent(apri(context))
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(ID_AVVISO, n) }
        vibra(context, v.daSvegliare)
    }

    private fun vibratore(context: Context) = context.getSystemService(VibratorManager::class.java)?.defaultVibrator

    /** [forte]: la sveglia, che va avanti (al massimo tre minuti) finche' non la si ferma. */
    private fun vibra(context: Context, forte: Boolean) {
        val giro = longArrayOf(0, 500, 200, 500, 200, 500)
        // la ripetizione si conta: se l'orologio perde il telefono non vibra per sempre
        val tempi = if (forte) LongArray(1) + (1..90).flatMap { listOf(700L, 1300L) }.toLongArray() else giro
        runCatching {
            vibratore(context)?.vibrate(VibrationEffect.createWaveform(tempi, -1), VibrationAttributes.createForUsage(if (forte) VibrationAttributes.USAGE_ALARM else VibrationAttributes.USAGE_NOTIFICATION))
        }
    }

    private fun smettiDiVibrare(context: Context) {
        runCatching { vibratore(context)?.cancel() }
    }

    /** Un pulsante toccato al polso: lo fa il telefono. */
    fun azione(context: Context, cosa: String) {
        val app = context.applicationContext
        if (cosa == "sveglio") {
            smettiDiVibrare(app)
            _viaggio.value = _viaggio.value?.copy(evento = "")
            preferenze(app).edit().putString("viaggio_evento", "").apply()
            runCatching { NotificationManagerCompat.from(app).cancel(ID_AVVISO) }
        }
        sfondo.launch { ArchivioOrologio.mandaAlTelefono(app, Ponte.AZIONE_VIAGGIO, cosa) }
    }
}

/**
 * Aperta Palina con un viaggio in corso: senza il permesso il polso vibrerebbe senza dire perche'.
 * Android lo chiede al massimo due volte, poi non risponde piu' e non si insiste.
 */
@Composable
internal fun NotifichePerIlViaggio() {
    val context = LocalContext.current
    val viaggio by ViaggioAlPolso.viaggio.collectAsStateWithLifecycle()
    val permesso = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(viaggio != null) {
        if (viaggio == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return@LaunchedEffect
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            permesso.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}

/** Il viaggio in cima all'elenco: si tocca per vedere i passi. */
@Composable
internal fun SchedaViaggioAlPolso(v: ViaggioPolso, adessoMs: Long, apri: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(OroFondo, RoundedCornerShape(18.dp))
            .clickable(onClickLabel = TestiPolso.IN_VIAGGIO, onClick = apri)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Text(v.titolo, color = GrigioOrologio, style = MaterialTheme.typography.bodySmall, maxLines = 1)
        Text(v.passo, color = OroOrologio, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
        val m = ((v.contoMs - adessoMs) / 60_000).toInt()
        if (v.contoMs > 0 && m >= 1) Text("$m min", color = Color.White, style = MaterialTheme.typography.bodySmall)
    }
}

/** La schermata del viaggio: il passo di adesso, grande; sotto i pulsanti e i passi dopo. */
@Composable
internal fun ContenutoViaggio(adessoMs: Long, schermo: @Composable (ScalingLazyListScope.() -> Unit) -> Unit) {
    val context = LocalContext.current
    val viaggio by ViaggioAlPolso.viaggio.collectAsStateWithLifecycle()
    val v = viaggio
    schermo {
        if (v == null) {
            item { Text(tx("Nessun viaggio in corso."), color = GrigioOrologio, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()) }
            return@schermo
        }
        item { Text(v.titolo, color = GrigioOrologio, style = MaterialTheme.typography.bodySmall, maxLines = 1) }
        if (v.daSvegliare) {
            item {
                Button(onClick = { ViaggioAlPolso.azione(context, "sveglio") }, modifier = Modifier.fillMaxWidth()) { Text(TestiSveglia.FERMA, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()) }
            }
        }
        item {
            Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = v.passo + ". " + v.testo }, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(v.passo, color = OroOrologio, fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 23.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                val m = ((v.contoMs - adessoMs) / 60_000).toInt()
                if (v.contoMs > 0) {
                    Text(if (m >= 1) "$m min" else tx("ora§adesso"), color = Color.White, fontWeight = FontWeight.Black, fontSize = 30.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                }
                Text(v.testo, color = Color.White, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                Text(v.dettaglio, color = GrigioOrologio, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            }
        }
        if (v.mostraUscito) item { Button(onClick = { ViaggioAlPolso.azione(context, "uscito") }, modifier = Modifier.fillMaxWidth()) { Text(tx("Sto uscendo"), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()) } }
        if (v.mostraSuccessivo) item { Button(onClick = { ViaggioAlPolso.azione(context, "successivo") }, modifier = Modifier.fillMaxWidth()) { Text(v.testoSuccessivo, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()) } }
        if (v.poi.isNotEmpty()) {
            item { Text(TestiPolso.POI, color = OroOrologio, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall) }
            v.poi.forEach { p -> item { Text(p, color = Color.White, style = MaterialTheme.typography.bodySmall, modifier = Modifier.fillMaxWidth()) } }
        }
        item {
            Text(
                if (v.vecchio(adessoMs)) TestiPolso.VECCHIO else TestiPolso.aggiornato(v.inviatoMs),
                color = GrigioOrologio, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
            )
        }
        item { OutlinedButton(onClick = { ViaggioAlPolso.azione(context, "fine") }, modifier = Modifier.fillMaxWidth()) { Text(tx("Fine viaggio"), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()) } }
    }
}
