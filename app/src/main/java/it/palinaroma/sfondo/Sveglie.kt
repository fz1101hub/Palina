package it.palinaroma.sfondo

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.PersistableBundle
import android.provider.CalendarContract
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import it.palinaroma.MainActivity
import it.palinaroma.R
import it.palinaroma.dati.Appuntamento
import it.palinaroma.dati.Archivio
import it.palinaroma.dati.ID_BIGLIETTO
import it.palinaroma.dati.ID_ULTIMO_MEZZO
import it.palinaroma.dati.ORE_CALENDARIO
import it.palinaroma.dati.TestiCalendario
import it.palinaroma.dati.appuntamentiInVista
import it.palinaroma.dati.avvisoBiglietto
import it.palinaroma.dati.avvisoUltimoMezzo
import it.palinaroma.dati.partenzeAppuntamenti
import it.palinaroma.dati.prossimoControlloUltimoMezzo
import it.palinaroma.dati.seraDi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Le notifiche che si calcolano nel telefono e hanno un'ora precisa: l'ultimo mezzo per
 * casa, il biglietto che scade, quando uscire per un appuntamento. Una sveglia sola per
 * tutte: quando suona si guarda cosa c'e' da dire e si mette la prossima. Le regole e i
 * testi sono nel motore, uguali sull'iPhone.
 */
object Sveglie {
    const val SCATTA = "it.palinaroma.sveglie.SCATTA"
    private const val LAVORO = 4714
    private val ambito = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val unaAllaVolta = Mutex()

    private fun memoria(context: Context) = context.getSharedPreferences("sfondo", Context.MODE_PRIVATE)

    /** Una scelta e' cambiata, l'app si apre o si chiude, il telefono si riavvia. */
    fun aggiorna(context: Context) {
        val app = context.applicationContext
        programmaCalendario(app)
        ambito.launch { giro(app) }
    }

    /** Dice quello che e' ora di dire e mette la prossima sveglia. */
    suspend fun giro(context: Context) = unaAllaVolta.withLock {
        withTimeoutOrNull(20_000) { Archivio.pronto.first { it } }
        val prossime = listOfNotNull(biglietto(context), appuntamenti(context), ultimoMezzo(context))
        programma(context, prossime.minOrNull())
    }

    private fun programma(context: Context, quando: Long?) {
        val allarmi = context.getSystemService(AlarmManager::class.java) ?: return
        val intento = PendingIntent.getBroadcast(
            context, 6, Intent(context, RicevitoreSfondo::class.java).setAction(SCATTA),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        if (quando == null) {
            allarmi.cancel(intento)
            return
        }
        runCatching {
            if (Promemorie.oraEsatta(context)) allarmi.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, quando, intento)
            else allarmi.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, quando, intento)
        }
    }

    /** Senza il permesso per le notifiche niente diventa "gia' detto", come sull'iPhone. */
    private fun puoDire(context: Context): Boolean = NotificationManagerCompat.from(context).areNotificationsEnabled()

    /** Una notifica si dice una volta: [chiave] cambia quando cambia la cosa da dire. */
    private fun giaDetta(context: Context, cosa: String, chiave: String): Boolean = memoria(context).getString("detta_$cosa", null) == chiave

    private fun segnaDetta(context: Context, cosa: String, chiave: String) = memoria(context).edit().putString("detta_$cosa", chiave).apply()

    /** Il biglietto: la notifica prima della scadenza. */
    private fun biglietto(context: Context): Long? {
        val b = Archivio.biglietto.value ?: return null
        val a = avvisoBiglietto(b, b.dal) ?: return null
        val adesso = System.currentTimeMillis()
        if (a.quando > adesso + 30_000) return a.quando
        // la sveglia puo' tardare: finche' il biglietto vale serve ancora
        val chiave = b.dal.toString()
        if (b.valido(adesso) && !giaDetta(context, ID_BIGLIETTO, chiave) && puoDire(context)) {
            segnaDetta(context, ID_BIGLIETTO, chiave)
            mostra(context, ID_BIGLIETTO, a.titolo, a.testo, "home", b.scade - adesso)
        }
        return null
    }

    /** L'ultimo mezzo per casa: si ricalcola ogni volta, dall'ultima posizione nota. */
    private suspend fun ultimoMezzo(context: Context): Long? {
        val scelta = Archivio.ultimoMezzo.value
        if (!scelta.pronto) return null
        val adesso = System.currentTimeMillis()
        val sera = seraDi(adesso)
        var detto = giaDetta(context, ID_ULTIMO_MEZZO, sera)
        val avviso = if (detto) null else withContext(Dispatchers.IO) {
            runCatching {
                avvisoUltimoMezzo(Archivio.orario.value, scelta, Archivio.posizioneRicordata(8 * 3600_000L), Archivio.posizioneRicordataMs(), adesso, presto = false)
            }.getOrNull()
        }
        if (avviso != null && avviso.quando <= adesso + 30_000 && puoDire(context)) {
            segnaDetta(context, ID_ULTIMO_MEZZO, sera)
            detto = true
            mostra(context, ID_ULTIMO_MEZZO, avviso.titolo, avviso.testo, avviso.apri, avviso.esci - adesso + 10 * 60_000L)
        }
        return prossimoControlloUltimoMezzo(avviso, detto, adesso)
    }

    // --- gli appuntamenti del calendario

    fun puoLeggereCalendario(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    /** Ogni ora, con la rete: le partenze cambiano con la posizione, gli orari e gli appuntamenti. */
    private fun programmaCalendario(context: Context) {
        val pianificatore = context.getSystemService(JobScheduler::class.java) ?: return
        if (!Archivio.conCalendario.value || !puoLeggereCalendario(context)) {
            pianificatore.cancel(LAVORO)
            return
        }
        if (pianificatore.getPendingJob(LAVORO) != null) return
        val lavoro = JobInfo.Builder(LAVORO, ComponentName(context, LavoroSfondo::class.java))
            .setExtras(PersistableBundle().apply { putString("cosa", "calendario") })
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setPeriodic(60 * 60_000L)
            .setPersisted(true)
        runCatching { pianificatore.schedule(lavoro.build()) }
    }

    /** Rilegge il calendario e ricalcola quando uscire. */
    suspend fun leggiCalendario(context: Context) {
        if (!Archivio.conCalendario.value || !puoLeggereCalendario(context)) return
        withTimeoutOrNull(20_000) { Archivio.pronto.first { it } }
        val adesso = System.currentTimeMillis()
        val partenze = withContext(Dispatchers.IO) {
            val trovati = runCatching { appuntamentiDelCalendario(context, adesso) }.getOrDefault(emptyList())
            partenzeAppuntamenti(Archivio.orario.value, trovati, Archivio.posizioneRicordata(), adesso)
        }
        if (!Archivio.conCalendario.value) return
        Archivio.salvaAppuntamenti(partenze)
        giro(context)
    }

    private fun appuntamentiDelCalendario(context: Context, adesso: Long): List<Appuntamento> {
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
            ContentUris.appendId(it, adesso)
            ContentUris.appendId(it, adesso + ORE_CALENDARIO * 3600_000L)
        }.build()
        val colonne = arrayOf(
            CalendarContract.Instances.EVENT_ID, CalendarContract.Instances.TITLE, CalendarContract.Instances.EVENT_LOCATION,
            CalendarContract.Instances.BEGIN, CalendarContract.Instances.END, CalendarContract.Instances.ALL_DAY,
        )
        val trovati = ArrayList<Appuntamento>()
        // non quelli annullati o a cui si e' detto di no
        val scelta = CalendarContract.Instances.VISIBLE + " = 1 AND (" + CalendarContract.Instances.STATUS + " IS NULL OR " +
            CalendarContract.Instances.STATUS + " != " + CalendarContract.Instances.STATUS_CANCELED + ") AND " +
            CalendarContract.Instances.SELF_ATTENDEE_STATUS + " != " + CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED
        context.contentResolver.query(uri, colonne, scelta, null, CalendarContract.Instances.BEGIN + " ASC")?.use { c ->
            while (c.moveToNext()) {
                trovati += Appuntamento(
                    id = c.getLong(0).toString() + "-" + c.getLong(3), titolo = c.getString(1).orEmpty(), luogo = c.getString(2).orEmpty(),
                    inizio = c.getLong(3), fine = c.getLong(4), tuttoIlGiorno = c.getInt(5) != 0,
                )
            }
        }
        return trovati
    }

    /** "Esci alle 14:22" dieci minuti prima, dalle partenze gia' calcolate. */
    private fun appuntamenti(context: Context): Long? {
        if (!Archivio.conCalendario.value) return null
        val adesso = System.currentTimeMillis()
        val inVista = appuntamentiInVista(Archivio.appuntamenti.value, adesso)
        for (a in inVista.filter { it.avvisoAlle <= adesso + 30_000 }) {
            // l'ora di uscire puo' cambiare: si ridice solo se cambia l'appuntamento
            val cosa = TestiCalendario.codice(a.id)
            if (giaDetta(context, cosa, a.inizio.toString()) || !puoDire(context)) continue
            segnaDetta(context, cosa, a.inizio.toString())
            mostra(context, cosa, a.avvisoTitolo, a.avvisoTesto, a.apri, a.inizio - adesso)
        }
        // le tracce degli appuntamenti passati non servono piu'
        val tenute = inVista.map { "detta_" + TestiCalendario.codice(it.id) }.toSet()
        val vecchie = memoria(context).all.keys.filter { it.startsWith("detta_calendario-") && it !in tenute }
        if (vecchie.isNotEmpty()) memoria(context).edit().apply { vecchie.forEach { remove(it) } }.apply()
        return inVista.map { it.avvisoAlle }.filter { it > adesso + 30_000 }.minOrNull()
    }

    // --- la notifica

    private fun mostra(context: Context, cosa: String, titolo: String, testo: String, apri: String, durataMs: Long) {
        val tocco = PendingIntent.getActivity(
            context, cosa.hashCode(),
            Intent(context, MainActivity::class.java)
                .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(MainActivity.APRI, apri),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val b = NotificationCompat.Builder(context, Promemorie.CANALE)
            .setSmallIcon(R.drawable.ic_notifica)
            .setContentTitle(titolo)
            .setContentText(testo)
            .setStyle(NotificationCompat.BigTextStyle().bigText(testo))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            // passata l'ora non serve piu'
            .setTimeoutAfter(durataMs.coerceAtLeast(60_000L))
            .setContentIntent(tocco)
        runCatching { NotificationManagerCompat.from(context).notify("sveglie", cosa.hashCode(), b.build()) }
    }
}
