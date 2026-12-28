package it.palinaroma.avviso

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.PowerManager
import android.graphics.drawable.Icon
import android.os.Build
import androidx.annotation.RequiresApi
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import it.palinaroma.MainActivity
import it.palinaroma.R
import it.palinaroma.dati.Archivio
import it.palinaroma.dati.haPermessoPosizione
import it.palinaroma.dati.tx
import it.palinaroma.ponte.AvvisoOra
import it.palinaroma.ponte.DURATA_MASSIMA_VIAGGIO_MS
import it.palinaroma.ponte.StatoSegui
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Le notifiche di "Avvisami": quella in corso (schermata di blocco) e gli avvisi con suono. */
object NotificheAvviso {
    const val CANALE_IN_CORSO = "avviso_in_corso"
    const val CANALE_AVVISO = "avviso"
    /** "Seguilo sulla schermata di blocco" spento: una notifica discreta, nascosta sulla schermata di blocco. */
    const val CANALE_DISCRETO = "avviso_discreto"
    const val ID = 21
    private const val ID_AVVISO = 22

    fun preparaCanali(context: Context) {
        val gestore = context.getSystemService(NotificationManager::class.java) ?: return
        gestore.createNotificationChannel(
            NotificationChannel(CANALE_IN_CORSO, tx("Avviso in corso"), NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = tx("Quanto manca al bus o al treno, sulla schermata di blocco")
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
            },
        )
        gestore.createNotificationChannel(
            NotificationChannel(CANALE_DISCRETO, tx("Avviso in corso, discreto"), NotificationManager.IMPORTANCE_LOW).apply {
                description = tx("Quando non lo segui sulla schermata di blocco: solo gli avvisi")
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
                lockscreenVisibility = Notification.VISIBILITY_SECRET
            },
        )
        gestore.createNotificationChannel(
            NotificationChannel(CANALE_AVVISO, tx("Avvisi per uscire e scendere"), NotificationManager.IMPORTANCE_HIGH).apply {
                description = tx("«Esci ora», il mezzo in arrivo e «Scendi alla prossima»")
                enableVibration(true)
                setShowBadge(false)
            },
        )
    }

    /** Apre Palina (sulla scelta della fermata dove scendere, se serve). */
    fun apri(context: Context, scendi: Boolean, viaggio: Boolean = false): PendingIntent =
        PendingIntent.getActivity(
            context, if (scendi) 31 else if (viaggio) 32 else 30,
            Intent(context, MainActivity::class.java)
                .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(MainActivity.APRI, if (scendi) "scendi" else if (viaggio) "viaggio" else "home"),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    private fun azione(context: Context, codice: Int, azione: String): PendingIntent =
        PendingIntent.getService(
            context, codice,
            Intent(context, ServizioAvviso::class.java).setAction(azione),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    /**
     * La notifica in corso: titolo ("Esci ora", "64 tra 3 minuti", "Scendi alla
     * prossima"), il testo, la barra fino al passaggio e il conto alla rovescia.
     * Da Android 16 e' un Live Update in evidenza (anche nella barra di stato).
     */
    fun inCorso(context: Context, s: StatoSegui): Notification {
        val adesso = System.currentTimeMillis()
        val progresso = if (s.fineMs > s.inizioMs) {
            (((adesso - s.inizioMs).toDouble() / (s.fineMs - s.inizioMs)) * 100).toInt().coerceIn(0, 100)
        } else {
            100
        }
        if (s.blocco && Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) return inCorso16(context, s, adesso, progresso)
        val b = NotificationCompat.Builder(context, if (s.blocco) CANALE_IN_CORSO else CANALE_DISCRETO)
            .setSmallIcon(R.drawable.ic_notifica)
            .setContentTitle(s.titoloScheda)
            .setContentText(s.testoScheda)
            .setSubText(listOf(s.linea, s.dettaglio).filter { it.isNotBlank() }.joinToString(" · "))
            .setStyle(NotificationCompat.BigTextStyle().bigText(s.testoScheda))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
            .setVisibility(if (s.blocco) NotificationCompat.VISIBILITY_PUBLIC else NotificationCompat.VISIBILITY_SECRET)
            .setColor(s.colore.toInt())
            .setRequestPromotedOngoing(s.blocco)
            .setContentIntent(apri(context, s.mostraScegli, s.viaggio != null))
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        if (s.contoMs > adesso) {
            b.setWhen(s.contoMs).setShowWhen(true).setUsesChronometer(true).setChronometerCountDown(true)
            b.setShortCriticalText(if (s.numero.isNotEmpty()) s.numero + " " + s.unita else s.unita)
        } else if (s.unita.isNotEmpty()) {
            b.setShortCriticalText(s.unita)
        }
        if (s.fineMs > s.inizioMs) b.setProgress(100, progresso, false)
        if (s.mostraUscito) b.addAction(NotificationCompat.Action.Builder(null, tx("Sto uscendo"), azione(context, 41, ServizioAvviso.USCITO)).build())
        if (s.mostraSuccessivo) b.addAction(NotificationCompat.Action.Builder(null, s.testoSuccessivo, azione(context, 42, ServizioAvviso.SUCCESSIVO)).build())
        if (s.mostraScegli) b.addAction(NotificationCompat.Action.Builder(null, tx("Scegli dove scendi"), apri(context, true)).build())
        b.addAction(
            NotificationCompat.Action.Builder(null, if (s.mostraFine) tx("Fine viaggio") else tx("Smetti"), azione(context, 43, ServizioAvviso.FERMA)).build(),
        )
        return b.build()
    }

    /**
     * Android 16, come la tavola "Blocco" del disegno: un Live Update con la
     * barra d'oro, il bus che avanza, i pallini delle fermate che mancano e il
     * cerchio dell'arrivo; nella barra di stato i minuti.
     */
    @RequiresApi(Build.VERSION_CODES.BAKLAVA)
    private fun inCorso16(context: Context, s: StatoSegui, adesso: Long, progresso: Int): Notification {
        val oro = 0xFFF2A900.toInt()
        val stile = Notification.ProgressStyle()
            .setStyledByProgress(true)
            .setProgressSegments(listOf(Notification.ProgressStyle.Segment(100).setColor(oro)))
            .setProgressTrackerIcon(Icon.createWithResource(context, R.drawable.ic_avanza_bus))
            .setProgressEndIcon(Icon.createWithResource(context, R.drawable.ic_avanza_arrivo))
            .setProgress(if (s.fineMs > s.inizioMs) progresso else 100)
        // le fermate che mancano, tra il mezzo e la tua fermata
        val fermate = s.fermateMancanti.coerceAtMost(6)
        if (fermate > 0 && progresso < 95) {
            stile.setProgressPoints(
                (1..fermate).map { i ->
                    Notification.ProgressStyle.Point(progresso + (100 - progresso) * i / (fermate + 1)).setColor(0xFF8E8580.toInt())
                },
            )
        }
        val b = Notification.Builder(context, CANALE_IN_CORSO)
            .setSmallIcon(R.drawable.ic_notifica)
            .setContentTitle(s.titoloScheda)
            .setContentText(s.testoScheda)
            .setSubText(listOf(s.linea, s.dettaglio).filter { it.isNotBlank() }.joinToString(" · "))
            .setStyle(stile)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_NAVIGATION)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setColor(s.colore.toInt())
            .setContentIntent(apri(context, s.mostraScegli, s.viaggio != null))
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        // il Live Update in evidenza (anche nella barra di stato)
        b.extras.putBoolean(Notification.EXTRA_REQUEST_PROMOTED_ONGOING, true)
        if (s.contoMs > adesso) {
            b.setWhen(s.contoMs).setShowWhen(true).setUsesChronometer(true).setChronometerCountDown(true)
            b.setShortCriticalText(if (s.numero.isNotEmpty()) s.numero + " " + s.unita else s.unita)
        } else if (s.unita.isNotEmpty()) {
            b.setShortCriticalText(s.unita)
        }
        fun azione16(testo: String, intento: PendingIntent) = Notification.Action.Builder(null as Icon?, testo, intento).build()
        if (s.mostraSuccessivo) b.addAction(azione16(s.testoSuccessivo, azione(context, 42, ServizioAvviso.SUCCESSIVO)))
        if (s.mostraUscito) b.addAction(azione16(tx("Sto uscendo"), azione(context, 41, ServizioAvviso.USCITO)))
        if (s.mostraScegli) b.addAction(azione16(tx("Scegli dove scendi"), apri(context, true)))
        b.addAction(azione16(if (s.mostraFine) tx("Fine viaggio") else tx("Smetti"), azione(context, 43, ServizioAvviso.FERMA)))
        return b.build()
    }

    /** L'avviso con suono e vibrazione. */
    fun avviso(context: Context, a: AvvisoOra, scendi: Boolean, viaggio: Boolean): Notification =
        NotificationCompat.Builder(context, CANALE_AVVISO)
            .setSmallIcon(R.drawable.ic_notifica)
            .setContentTitle(a.titolo)
            .setContentText(a.testo)
            .setStyle(NotificationCompat.BigTextStyle().bigText(a.testo))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setTimeoutAfter(10 * 60_000L)
            // con Palina al polso vibra l'orologio, col suo testo
            .setLocalOnly(InviaPolso.collegato)
            .setContentIntent(apri(context, scendi, viaggio))
            .build()

    fun mostra(context: Context, a: AvvisoOra, scendi: Boolean, viaggio: Boolean = false) {
        runCatching { NotificationManagerCompat.from(context).notify(ID_AVVISO, avviso(context, a, scendi, viaggio)) }
    }
}

/**
 * Tiene aggiornato "Avvisami": i tempi ogni 30 secondi (il mezzo seguito si
 * sposta col tempo reale), la notifica sulla schermata di blocco, gli avvisi
 * all'ora giusta. Servizio in primo piano solo finche' dura l'attesa o il viaggio.
 */
class ServizioAvviso : Service() {
    private val ambito = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var lavoro: Job? = null
    private var ultimaNotifica: String? = null
    private var invio: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        NotificheAvviso.preparaCanali(this)
        val app = applicationContext
        when (intent?.action) {
            FERMA -> {
                Avvisatore.smettiQui(app)
                Suoneria.ferma(app)
                VoceGuida.zitta(app)
                InviaPolso.aggiorna(app, null, emptyList())
                chiudi()
                return START_NOT_STICKY
            }
            USCITO -> Avvisatore.stoUscendo(app)
            SUCCESSIVO -> ambito.launch { Avvisatore.prendiSuccessivo(app) }
        }
        val s = Avvisatore.motore(app)?.stato() ?: Avvisatore.stato.value
        if (s == null) {
            chiudi()
            return START_NOT_STICKY
        }
        ultimaNotifica = null
        InviaPolso.prepara(app)
        ArrivoVivo.riprendi(app)
        inPrimoPiano(s)
        if (lavoro?.isActive != true) lavoro = ambito.launch { segui() }
        return START_NOT_STICKY
    }

    /** Con "Arrivo dal vivo" anche la posizione: si puo' chiedere solo con Palina davanti, se no resta senza. */
    private fun inPrimoPiano(s: StatoSegui) {
        val notifica = NotificheAvviso.inCorso(this, s)
        if (ArrivoVivo.attivo.value != null && haPermessoPosizione(this)) {
            val tipi = ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            if (runCatching { ServiceCompat.startForeground(this, NotificheAvviso.ID, notifica, tipi) }.isSuccess) return
        }
        ServiceCompat.startForeground(this, NotificheAvviso.ID, notifica, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    private suspend fun segui() {
        val app = applicationContext
        val gestore = NotificationManagerCompat.from(app)
        // a schermo spento il telefono si addormenta e le attese si allungano: "Esci ora" e
        // "Scendi alla prossima" arriverebbero tardi. Il processore resta sveglio mentre si
        // segue (quanto dura al massimo un viaggio con "Scendi alla prossima")
        val sveglio = (getSystemService(POWER_SERVICE) as? PowerManager)
            ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "palina:avvisami")
            ?.apply { setReferenceCounted(false) }
        runCatching { sveglio?.acquire(DURATA_MASSIMA_VIAGGIO_MS) }
        try {
            seguiFinche(app, gestore)
        } finally {
            runCatching { if (sveglio?.isHeld == true) sveglio.release() }
        }
        Avvisatore.pubblica(app, null)
        InviaPolso.aggiorna(app, null, emptyList())
        chiudi()
    }

    /** Il ciclo di "Avvisami": tempi ogni 30 secondi, avvisi all'ora giusta; finisce quando non c'e' piu' niente da seguire. */
    private suspend fun seguiFinche(app: Context, gestore: NotificationManagerCompat) {
        var ultimaRichiesta = 0L
        while (true) {
            val motore = Avvisatore.motore(app) ?: break
            val oraMs = System.currentTimeMillis()
            val s = (
                if (oraMs - ultimaRichiesta >= 30_000) {
                    ultimaRichiesta = oraMs
                    motore.aggiorna()
                } else {
                    motore.stato()
                }
                ) ?: break
            motore.impostaSveglia(Archivio.svegliami.value)
            val avvisi = motore.avvisiDaMostrare()
            val sveglia = motore.svegliaAdesso()
            for (a in avvisi) NotificheAvviso.mostra(app, a, scendi = a.id == "scendi", viaggio = s.viaggio != null)
            sveglia?.let { Suoneria.suona(app, it) }
            // la voce, come un navigatore: le frasi si chiedono sempre, si dicono solo se si vuole
            motore.fraseGuida()?.let { VoceGuida.diSeServe(app, it) }
            val dopo = motore.stato() ?: break
            Avvisatore.pubblica(app, dopo)
            // chi ha il link vede dove si e' (in un suo lavoro: con poca rete non deve fermare gli avvisi)
            if (ArrivoVivo.attivo.value != null && invio?.isActive != true) invio = ambito.launch { runCatching { ArrivoVivo.giro(app, dopo) } }
            // la sveglia per ultima: e' quella che al polso vibra finche' non la si ferma
            InviaPolso.aggiorna(app, dopo, avvisi + listOfNotNull(sveglia))
            // si ripubblica solo quando cambia quello che si vede (il conto alla rovescia va da solo)
            val visibile = dopo.titoloScheda + dopo.testoScheda + dopo.dettaglio + dopo.fase + (System.currentTimeMillis() / 60_000)
            if (visibile != ultimaNotifica) {
                ultimaNotifica = visibile
                runCatching { gestore.notify(NotificheAvviso.ID, NotificheAvviso.inCorso(app, dopo)) }
            }
            // fino al prossimo avviso, ma al massimo 15 secondi
            val prossimo = (listOf(dopo.avvisoAlleMs, dopo.discesaAlleMs) + dopo.futuri.map { it.alleMs } + listOfNotNull(dopo.sveglia?.alleMs)).filter { it > System.currentTimeMillis() }.minOrNull()
            val attesa = prossimo?.let { (it - System.currentTimeMillis()).coerceIn(1_000, 15_000) } ?: 15_000
            if (s.fase != dopo.fase) continue
            delay(attesa)
        }
    }

    private fun chiudi() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /** Da Android 15 un servizio di sincronizzazione dura al massimo 6 ore: qui si smette molto prima. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        Avvisatore.smettiQui(applicationContext)
        chiudi()
    }

    override fun onDestroy() {
        ambito.cancel()
        super.onDestroy()
    }

    companion object {
        const val FERMA = "it.palinaroma.avviso.FERMA"
        const val USCITO = "it.palinaroma.avviso.USCITO"
        const val SUCCESSIVO = "it.palinaroma.avviso.SUCCESSIVO"
    }
}
