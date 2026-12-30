package it.palinaroma.sfondo

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PersistableBundle
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import it.palinaroma.MainActivity
import it.palinaroma.Richieste
import it.palinaroma.R
import it.palinaroma.dati.Archivio
import it.palinaroma.dati.Sincronia
import it.palinaroma.dati.NotificaAvviso
import it.palinaroma.dati.NotificaPromemoria
import it.palinaroma.dati.SceltaAvvisi
import it.palinaroma.dati.conPianiB
import it.palinaroma.dati.controllaAvvisi
import it.palinaroma.dati.lineeConAvvisi
import it.palinaroma.dati.lineeFrequenti
import it.palinaroma.dati.minutiTraControlli
import it.palinaroma.dati.notificaPromemoria
import it.palinaroma.dati.notificaSenzaTempi
import it.palinaroma.dati.promemoriaTra
import it.palinaroma.dati.promemoriaValidi
import it.palinaroma.dati.prossimoPromemoria
import it.palinaroma.dati.tx
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/*
 * Il lavoro in sottofondo: i promemoria ricorrenti (all'ora scelta una notifica
 * con i tempi veri, da li' "Avvisami") e il controllo degli avvisi di Roma
 * Mobilita' sulle tue linee. Le regole e i testi sono nel motore, uguali
 * sull'iPhone.
 */

object Promemorie {
    const val CANALE = "promemoria"
    const val SCATTA = "it.palinaroma.promemoria.SCATTA"
    private const val LAVORO = 4712

    fun preparaCanale(context: Context) {
        context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(
            NotificationChannel(CANALE, tx("Promemoria ricorrenti"), NotificationManager.IMPORTANCE_HIGH).apply {
                description = tx("All'ora che hai scelto: quando passa la tua linea o quando uscire")
                setShowBadge(false)
            },
        )
    }

    private fun allarme(context: Context): PendingIntent =
        PendingIntent.getBroadcast(
            context, 5, Intent(context, RicevitoreSfondo::class.java).setAction(SCATTA),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    /** Si possono usare le sveglie esatte (Android 12+ le fa consentire)? */
    fun oraEsatta(context: Context): Boolean {
        val allarmi = context.getSystemService(AlarmManager::class.java) ?: return false
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.S || allarmi.canScheduleExactAlarms()
    }

    /** Fin dove si sono gia' guardati i promemoria (la sveglia puo' arrivare in ritardo o in anticipo). */
    private fun guardatiFino(context: Context): Long =
        // mai oltre un minuto da adesso (l'ora del telefono messa avanti e poi corretta)
        minOf(context.getSharedPreferences("sfondo", Context.MODE_PRIVATE).getLong("promemoria_fino", 0L), System.currentTimeMillis() + 60_000)

    private fun salvaGuardatiFino(context: Context, ms: Long) {
        context.getSharedPreferences("sfondo", Context.MODE_PRIVATE).edit().putLong("promemoria_fino", ms).apply()
    }

    /** Quelli da guardare: dall'ultima volta, al massimo da un'ora fa (uno di ieri non serve piu'). */
    private fun daGuardare(context: Context, adesso: Long): Long = maxOf(guardatiFino(context), adesso - 60 * 60_000)

    /** L'ora della sveglia programmata (0: nessuna). */
    private fun sveglia(context: Context): Long = context.getSharedPreferences("sfondo", Context.MODE_PRIVATE).getLong("promemoria_sveglia", 0L)

    private fun salvaSveglia(context: Context, ms: Long) {
        context.getSharedPreferences("sfondo", Context.MODE_PRIVATE).edit().putLong("promemoria_sveglia", ms).apply()
    }

    /**
     * I promemoria sono cambiati: valgono da adesso (uno nuovo con l'ora di poco fa non suona subito),
     * ma se la sveglia di prima e' in ritardo quello che aspettava suona lo stesso.
     */
    fun cambiati(context: Context) {
        val adesso = System.currentTimeMillis()
        val inRitardo = sveglia(context) in maxOf(guardatiFino(context) + 1, adesso - 60 * 60_000)..adesso
        // o e' gia' in coda il lavoro che lo mostra
        val inCoda = context.getSystemService(JobScheduler::class.java)?.getPendingJob(LAVORO) != null
        if (!inRitardo && !inCoda) salvaGuardatiFino(context, maxOf(guardatiFino(context), adesso))
        programma(context)
    }

    /**
     * Programma la prossima volta (una sola sveglia per tutti i promemoria). Con [recupera], se
     * ne e' rimasto indietro uno (telefono spento a quell'ora, o sveglia persa) suona adesso.
     */
    fun programma(context: Context, recupera: Boolean = true) {
        val allarmi = context.getSystemService(AlarmManager::class.java) ?: return
        // i promemoria sono su tutti i dispositivi: suonano solo dove l'utente lo ha scelto
        val elenco = if (Archivio.promemoriaQui.value) promemoriaValidi(Archivio.promemoria.value, Archivio.salvati.value) else emptyList()
        val adesso = System.currentTimeMillis()
        if (recupera && promemoriaTra(elenco, daGuardare(context, adesso), adesso).isNotEmpty()) scatta(context)
        val prossima = prossimoPromemoria(elenco, maxOf(adesso, guardatiFino(context)))
        val intento = allarme(context)
        salvaSveglia(context, prossima ?: 0L)
        if (prossima == null) {
            allarmi.cancel(intento)
            return
        }
        runCatching {
            if (oraEsatta(context)) {
                allarmi.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, prossima, intento)
            } else {
                allarmi.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, prossima, intento)
            }
        }
    }

    /** All'ora del promemoria: i tempi si chiedono in un lavoro con la rete (il ricevitore ha pochi secondi). */
    fun scatta(context: Context) {
        val pianificatore = context.getSystemService(JobScheduler::class.java) ?: return
        // gia' in coda o in corso: un secondo lo fermerebbe a meta' (e prima di finire riguarda l'ora: [esegui])
        if (pianificatore.getPendingJob(LAVORO) != null) return
        fun lavoro() = JobInfo.Builder(LAVORO, ComponentName(context, LavoroSfondo::class.java))
            .setExtras(PersistableBundle().apply { putString("cosa", "promemoria") })
        // subito (un lavoro "urgente" non puo' avere una scadenza); se Android lo rifiuta, appena puo'
        val urgente = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            runCatching { pianificatore.schedule(lavoro().setExpedited(true).build()) }.getOrDefault(JobScheduler.RESULT_FAILURE) == JobScheduler.RESULT_SUCCESS
        if (!urgente) runCatching { pianificatore.schedule(lavoro().setOverrideDeadline(0).build()) }
    }

    fun mostra(context: Context, n: NotificaPromemoria) {
        val apri = PendingIntent.getActivity(
            context, n.id.hashCode(),
            Intent(context, MainActivity::class.java)
                .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(MainActivity.APRI, n.apri),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val b = NotificationCompat.Builder(context, CANALE)
            .setSmallIcon(R.drawable.ic_notifica)
            .setContentTitle(n.titolo)
            .setContentText(n.testo)
            .setStyle(NotificationCompat.BigTextStyle().bigText(n.testo))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setTimeoutAfter(45 * 60_000L)
            .setContentIntent(apri)
        if (n.avvisami.isNotEmpty()) {
            val avvisa = PendingIntent.getActivity(
                context, n.id.hashCode() + 1,
                Intent(context, MainActivity::class.java)
                    .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    .putExtra(MainActivity.APRI, n.avvisami)
                    // viene da Palina (le altre app non possono far partire un avviso) e la notifica si toglie
                    .putExtra(Richieste.CHIAVE, Richieste.chiaveInterna(context))
                    .putExtra(Richieste.NOTIFICA, "promemoria")
                    .putExtra(Richieste.NOTIFICA_ID, n.id.hashCode()),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            b.addAction(NotificationCompat.Action.Builder(null, tx("Avvisami"), avvisa).build())
        }
        runCatching { NotificationManagerCompat.from(context).notify("promemoria", n.id.hashCode(), b.build()) }
        if (NotificationManagerCompat.from(context).areNotificationsEnabled()) Archivio.ricordaAvviso("promemoria:" + n.id, n.titolo, n.testo, n.apri)
    }

    /** Il lavoro: le notifiche dei promemoria di adesso, poi la prossima sveglia. */
    suspend fun esegui(context: Context, attesaMs: Long = 25_000) {
        withTimeoutOrNull(20_000) { Archivio.pronto.first { it } }
        // uno alla volta: la sveglia e il lavoro in coda non mostrano due volte lo stesso
        unoAllaVolta.withLock {
            // con la rete lenta il lavoro dura: se intanto e' arrivata l'ora di un altro, tocca a lui
            var giri = 0
            while (mostraQuelliDiAdesso(context, attesaMs) && ++giri < 5) Unit
        }
        programma(context, recupera = false)
    }

    private val unoAllaVolta = Mutex()

    /** Le notifiche dei promemoria scaduti; falso se non ce n'erano. */
    /** Quelli gia' mostrati di un giro interrotto. */
    private val fatti = HashSet<String>()

    private suspend fun mostraQuelliDiAdesso(context: Context, attesaMs: Long): Boolean {
        val orario = Archivio.orario.value ?: return false
        val adesso = System.currentTimeMillis()
        // da dove si era arrivati (al massimo un'ora fa: un promemoria di ieri non serve piu')
        // fino a un minuto da adesso (la sveglia puo' arrivare un po' prima): ognuno una volta
        val fino = adesso + 60_000
        val dal = daGuardare(context, adesso)
        val daMostrare = if (!Archivio.promemoriaQui.value) emptyList()
        else promemoriaTra(promemoriaValidi(Archivio.promemoria.value, Archivio.salvati.value), dal, fino).filter { it.id !in fatti }
        for (p in daMostrare) {
            val n = withTimeoutOrNull(attesaMs) {
                withContext(Dispatchers.IO) {
                    notificaPromemoria(p, orario, Archivio.nomi.value, Archivio.salvati.value, Archivio.posizioneRicordata())
                }
            }
            mostra(context, n ?: notificaSenzaTempi(p, adesso, Archivio.salvati.value, Archivio.nomi.value[p.fermataId]))
            // se ci si ferma a meta' (i pochi secondi della sveglia di notte) questo non si ripete
            fatti += p.id
        }
        fatti.clear()
        salvaGuardatiFino(context, fino)
        return daMostrare.isNotEmpty()
    }
}

/** Le sveglie dei promemoria e il riavvio del telefono (o l'ora cambiata): si riprogramma. */
class RicevitoreSfondo : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Promemorie.SCATTA -> {
                Promemorie.scatta(context)
                if (dormeSuiVecchi(context)) {
                    val inSospeso = goAsync()
                    val app = context.applicationContext
                    ambito.launch {
                        try {
                            subito { Promemorie.esegui(app, attesaMs = 6_000) }
                        } finally {
                            inSospeso.finish()
                        }
                    }
                }
            }
            // si calcola tutto nel telefono: di solito bastano i secondi del ricevitore
            Sveglie.SCATTA -> sveglie(context) { Sveglie.diBuongiorno(it) }
            Sveglie.SPEGNI_BUONGIORNO -> Sveglie.spegniBuongiorno(context)
            else -> {
                Promemorie.programma(context)
                AvvisiLinee.programma(context)
                sveglie(context)
            }
        }
    }

    /** [intanto]: quello che si prova a fare subito dove un lavoro aspetterebbe troppo (vedi [dormeSuiVecchi]). */
    private fun sveglie(context: Context, intanto: (suspend (Context) -> Unit)? = null) {
        val app = context.applicationContext
        val inSospeso = goAsync()
        val anche = intanto?.takeIf { dormeSuiVecchi(app) }
        ambito.launch {
            try {
                anche?.let { cosa -> subito { cosa(app) } }
                withTimeoutOrNull(8_000) { Sveglie.aggiorna(app).join() } ?: Sveglie.finisciDopo(app)
            } finally {
                inSospeso.finish()
            }
        }
    }

    /**
     * Android 8-11, telefono fermo da un po' (Doze): un lavoro aspetta anche un'ora, mentre per i pochi
     * secondi della sveglia la rete c'e'. Si prova qui; se non si fa in tempo resta il lavoro in coda.
     */
    private fun dormeSuiVecchi(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S && context.getSystemService(PowerManager::class.java)?.isDeviceIdleMode == true

    private suspend fun subito(cosa: suspend () -> Unit) {
        withTimeoutOrNull(9_000) { runCatching { cosa() } }
    }

    private companion object {
        val ambito = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    }
}

/** Il lavoro con la rete: i promemoria di adesso o il controllo degli avvisi. */
class LavoroSfondo : JobService() {
    private val ambito = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onStartJob(params: JobParameters): Boolean {
        ambito.launch {
            try {
                when (params.extras.getString("cosa")) {
                    "promemoria" -> Promemorie.esegui(applicationContext)
                    "avvisi" -> AvvisiLinee.esegui(applicationContext)
                    "avvisi-ora" -> AvvisiLinee.esegui(applicationContext, params.extras.getLong("alle"))
                    "calendario" -> {
                        Sveglie.leggiVolo(applicationContext)
                        Sveglie.leggiCalendario(applicationContext)
                    }
                    "sveglie" -> Sveglie.giro(applicationContext)
                    "buongiorno" -> Sveglie.diBuongiorno(applicationContext)
                    "treni" -> Sveglie.controllaTreni(applicationContext)
                    "settimana" -> Sveglie.diSettimana(applicationContext)
                    "sincronia" -> Sincronia.sincronizzaGoogle()
                }
            } finally {
                jobFinished(params, false)
            }
        }
        return true
    }

    // la rete e' caduta (o Android si e' ripreso il tempo): quelli che si fanno una volta sola si rimettono
    // in coda; quelli periodici tornano da soli
    override fun onStopJob(params: JobParameters): Boolean = params.extras.getString("cosa") in UNA_VOLTA

    override fun onDestroy() {
        ambito.cancel()
        super.onDestroy()
    }

    private companion object {
        val UNA_VOLTA = setOf("promemoria", "avvisi-ora", "buongiorno", "settimana")
    }
}

/**
 * Gli avvisi: circa ogni quarto d'ora (quando c'e' rete) si guarda se la metro,
 * le ferrovie o i tram che ti interessano si fermano, una stazione chiude o il
 * servizio riprende; ogni due ore le deviazioni dei bus e gli scioperi. Chi non
 * segue niente su ferro si controlla ogni due ore e basta.
 */
object AvvisiLinee {
    const val CANALE = "avvisi_linee"
    private const val LAVORO = 4713
    private const val LAVORO_ORA = 4717
    private const val MINUTI_FITTO = 15
    private val unoAllaVolta = Mutex()

    /** Ogni quanti minuti si controlla: lo dice l'ultimo controllo, che sa quali linee hai. */
    private fun minuti(context: Context): Int = memoria(context).getInt("avvisi_minuti", MINUTI_FITTO)

    private fun memoria(context: Context) = context.getSharedPreferences("sfondo", Context.MODE_PRIVATE)

    fun preparaCanale(context: Context) {
        context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(
            NotificationChannel(CANALE, tx("Avvisi di servizio"), NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = tx("Chiusure, deviazioni, lavori e scioperi sulle tue linee, sulla metro e sulle ferrovie")
                setShowBadge(true)
            },
        )
    }

    /** Il controllo periodico, se c'e' qualcosa da controllare (altrimenti si toglie). */
    fun programma(context: Context) {
        val pianificatore = context.getSystemService(JobScheduler::class.java) ?: return
        if (!Archivio.sceltaAvvisi.value.attiva) {
            pianificatore.cancel(LAVORO)
            return
        }
        val ogni = minuti(context) * 60_000L
        if (pianificatore.getPendingJob(LAVORO)?.intervalMillis == ogni) return
        val lavoro = JobInfo.Builder(LAVORO, ComponentName(context, LavoroSfondo::class.java))
            .setExtras(PersistableBundle().apply { putString("cosa", "avvisi") })
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setPeriodic(ogni, maxOf(JobInfo.getMinFlexMillis(), ogni / 4))
            .setPersisted(true)
        runCatching { pianificatore.schedule(lavoro.build()) }
    }

    /** Sono cambiate le scelte: si ricomincia fitto, poi il controllo dice se basta ogni due ore. */
    fun cambiati(context: Context) {
        memoria(context).edit().putInt("avvisi_minuti", MINUTI_FITTO).apply()
        programma(context)
        subito(context)
    }

    /** Un controllo adesso (aprendo l'app o cambiando le scelte), al massimo uno ogni cinque minuti con le stesse scelte. */
    fun subito(context: Context) {
        val app = context.applicationContext
        val scelta = Archivio.sceltaAvvisi.value
        val adesso = System.currentTimeMillis()
        if (scelta == ultimaScelta && adesso - ultimoControllo in 0 until 5 * 60_000L) return
        ultimaScelta = scelta
        ambito.launch { esegui(app) }
    }

    private val ambito = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var ultimaScelta: SceltaAvvisi? = null
    private var ultimoControllo = 0L

    /** All'ora scelta per gli scioperi o per gli avvisi di domani ([alle]): si guarda tutto subito, appena c'e' rete. */
    fun allOra(context: Context, alle: Long) {
        val pianificatore = context.getSystemService(JobScheduler::class.java) ?: return
        fun lavoro() = JobInfo.Builder(LAVORO_ORA, ComponentName(context, LavoroSfondo::class.java))
            .setExtras(PersistableBundle().apply { putString("cosa", "avvisi-ora"); putLong("alle", alle) })
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
        val urgente = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            runCatching { pianificatore.schedule(lavoro().setExpedited(true).build()) }.getOrDefault(JobScheduler.RESULT_FAILURE) == JobScheduler.RESULT_SUCCESS
        if (!urgente) runCatching { pianificatore.schedule(lavoro().build()) }
    }

    /** [alle]: l'ora scelta per cui si controlla (0: un controllo come gli altri). La sveglia puo' suonare un po' prima. */
    suspend fun esegui(context: Context, alle: Long = 0L) = unoAllaVolta.withLock {
        val scelta = Archivio.sceltaAvvisi.value
        if (!scelta.attiva) return@withLock
        // senza il permesso per le notifiche non si legge niente (e niente diventa "gia' visto"):
        // gli avvisi arriveranno quando il permesso c'e'
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return@withLock
        withTimeoutOrNull(20_000) { Archivio.pronto.first { it } }
        ultimoControllo = System.currentTimeMillis()
        val esito = withContext(Dispatchers.IO) {
            val orario = Archivio.orario.value
            val adesso = maxOf(System.currentTimeMillis(), alle)
            val tue = Archivio.leMieLinee()
            val frequenti = lineeFrequenti(Archivio.lineeUsate.value, adesso)
            memoria(context).edit().putInt("avvisi_minuti", minutiTraControlli(scelta, lineeConAvvisi(scelta, tue, frequenti))).apply()
            controllaAvvisi(orario, scelta, tue, frequenti, Archivio.nomi.value, Archivio.avvisiVisti(), if (alle > 0) 0L else Archivio.avvisiFeedMs, adesso)
        }
        if (esito != null) {
            Archivio.salvaAvvisiVisti(esito.visti)
            if (esito.completo) Archivio.avvisiFeedMs = System.currentTimeMillis()
            esito.notifiche.forEach { mostra(context, it) }
            // la metro di un tragitto salvato e' ferma: poco dopo, nella stessa notifica (senza
            // suonare di nuovo), anche come andarci lo stesso
            val conPiani = withContext(Dispatchers.IO) {
                conPianiB(esito.notifiche, Archivio.orario.value, Archivio.salvati.value, Archivio.partenzeNote(), Archivio.posizioneRicordata())
            }
            conPiani.filter { it !in esito.notifiche }.forEach { mostra(context, it, aggiornata = true) }
        }
        // per ultimo: riprogrammare un lavoro ferma quello in corso, che puo' essere proprio questo
        programma(context)
    }

    fun mostra(context: Context, n: NotificaAvviso, aggiornata: Boolean = false) {
        val apri = PendingIntent.getActivity(
            context, n.id.hashCode(),
            Intent(context, MainActivity::class.java)
                .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(MainActivity.APRI, n.apri)
                // il piano B toglie una linea dai tragitti: si applica solo se lo chiede Palina stessa
                .putExtra(Richieste.CHIAVE, Richieste.chiaveInterna(context)),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val b = NotificationCompat.Builder(context, CANALE)
            .setSmallIcon(R.drawable.ic_notifica)
            .setContentTitle(n.titolo)
            .setContentText(n.testo)
            .setStyle(NotificationCompat.BigTextStyle().bigText(n.testo))
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setAutoCancel(true)
            .setOnlyAlertOnce(aggiornata)
            .setContentIntent(apri)
        runCatching { NotificationManagerCompat.from(context).notify("avvisi", n.id.hashCode(), b.build()) }
        if (NotificationManagerCompat.from(context).areNotificationsEnabled()) Archivio.ricordaAvviso("avvisi:" + n.id, n.titolo, n.testo, n.apri, aggiorna = aggiornata)
    }
}
