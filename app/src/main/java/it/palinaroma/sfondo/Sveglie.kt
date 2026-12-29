package it.palinaroma.sfondo

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.os.Build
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
import it.palinaroma.dati.Buongiorno
import it.palinaroma.dati.MotoreSettimana
import it.palinaroma.dati.NotificaAvviso
import it.palinaroma.dati.NotificaBuongiorno
import it.palinaroma.dati.StatoTreno
import it.palinaroma.dati.TestiBuongiorno
import it.palinaroma.dati.Ztl
import it.palinaroma.dati.conNotizia
import it.palinaroma.dati.controllaTreno
import it.palinaroma.dati.daDireTreno
import it.palinaroma.dati.prossimoControlloTreni
import it.palinaroma.dati.treniDaControllare
import it.palinaroma.dati.avvisiBlocco
import it.palinaroma.dati.prossimeSettimane
import it.palinaroma.dati.prossimiBuongiorno
import it.palinaroma.dati.ID_BIGLIETTO
import it.palinaroma.dati.ID_ULTIMO_MEZZO
import it.palinaroma.dati.ORE_CALENDARIO
import it.palinaroma.dati.POSIZIONE_APPUNTAMENTI_MS
import it.palinaroma.dati.Punto
import it.palinaroma.dati.TestiCalendario
import it.palinaroma.dati.TestiUltimoMezzo
import it.palinaroma.dati.appuntamentiInVista
import it.palinaroma.dati.avvisoBiglietto
import it.palinaroma.dati.avvisiAbbonamento
import it.palinaroma.dati.avvisoUltimoMezzo
import it.palinaroma.dati.ID_ABBONAMENTO
import it.palinaroma.dati.partenzaPerVolo
import it.palinaroma.dati.metriVicini
import it.palinaroma.dati.partenzeAppuntamenti
import it.palinaroma.dati.prossimoControlloUltimoMezzo
import it.palinaroma.dati.prossimaOraAvvisi
import it.palinaroma.dati.seraDi
import it.palinaroma.dati.ultimaOraAvvisi
import it.palinaroma.ponte.TestiCasaPolso
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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
    const val CANALE = "sveglie"
    private const val LAVORO = 4714
    private const val LAVORO_SUBITO = 4715
    private const val LAVORO_BUONGIORNO = 4716
    // 4717 e' degli avvisi all'ora scelta, 4718 della sincronia: due lavori con lo stesso numero si scacciano
    private const val LAVORO_TRENI = 4719
    private const val LAVORO_SETTIMANA = 4720
    private const val ID_BUONGIORNO = "buongiorno"
    private const val ID_TRENO = "treno-"
    private const val ID_BLOCCO = "blocco"
    private const val ID_SETTIMANA = "settimana"
    const val SPEGNI_BUONGIORNO = "it.palinaroma.sveglie.SPEGNI_BUONGIORNO"

    /** Se un giro si interrompe (il sistema chiude Palina a meta') si riprova: la catena non si spezza. */
    private const val RISERVA_MS = 10 * 60_000L

    /** Senza il permesso per le sveglie esatte Android puo' tardare di dieci minuti: si parte prima. */
    private const val ANTICIPO_INESATTE_MS = 10 * 60_000L

    /** Il calendario riletto da poco, uguale e dallo stesso posto, non si ricalcola: ogni volta sono richieste a Transitous. */
    private const val RILEGGI_MS = 10 * 60_000L
    private val ambito = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val unaAllaVolta = Mutex()
    private val unCalendario = Mutex()

    private fun memoria(context: Context) = context.getSharedPreferences("sfondo", Context.MODE_PRIVATE)

    fun preparaCanale(context: Context) {
        context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(
            NotificationChannel(CANALE, TestiUltimoMezzo.CANALE, NotificationManager.IMPORTANCE_HIGH).apply {
                description = TestiUltimoMezzo.CANALE_NOTA
                setShowBadge(false)
            },
        )
    }

    /** Una scelta e' cambiata, l'app si apre o si chiude, il telefono si riavvia. */
    fun aggiorna(context: Context): Job {
        val app = context.applicationContext
        programmaCalendario(app)
        return ambito.launch { giro(app) }
    }

    /** Dice quello che e' ora di dire e mette la prossima sveglia. */
    suspend fun giro(context: Context) = unaAllaVolta.withLock {
        val serve = Archivio.biglietto.value != null || Archivio.ultimoMezzo.value.pronto || Archivio.conCalendario.value || Archivio.volo.value != null || Archivio.abbonamento.value != null || Archivio.buongiorno.value.attivo || Archivio.settimana.value.attivo || Archivio.avvisoBlocco.value || Archivio.mieiTreni.value.any { it.attivo } ||
            Archivio.sceltaAvvisi.value.let { it.scioperi || it.domani }
        if (serve) programma(context, System.currentTimeMillis() + RISERVA_MS)
        // il biglietto e gli appuntamenti sono gia' pronti; l'ultimo mezzo aspetta l'orario
        val subito = listOfNotNull(biglietto(context), abbonamento(context), appuntamenti(context), buongiorno(context), settimana(context), blocco(context), avvisiAllOra(context), treni(context))
        if (Archivio.ultimoMezzo.value.pronto) withTimeoutOrNull(20_000) { Archivio.pronto.first { it } }
        programma(context, (subito + listOfNotNull(ultimoMezzo(context))).minOrNull())
    }

    /** Il ricevitore ha pochi secondi: se non bastano (un telefono lento, l'orario da aprire) finisce un lavoro. */
    fun finisciDopo(context: Context) {
        val pianificatore = context.getSystemService(JobScheduler::class.java) ?: return
        val lavoro = JobInfo.Builder(LAVORO_SUBITO, ComponentName(context, LavoroSfondo::class.java))
            .setExtras(PersistableBundle().apply { putString("cosa", "sveglie") })
            .setOverrideDeadline(60_000L)
        runCatching { pianificatore.schedule(lavoro.build()) }
    }

    /** Quanto prima si puo' dire: con le sveglie inesatte aspettare la prossima vorrebbe dire arrivare tardi. */
    private fun margine(context: Context): Long = if (Promemorie.oraEsatta(context)) 30_000L else ANTICIPO_INESATTE_MS

    /** Quando mettere la sveglia per qualcosa da dire a [quando]. */
    private fun svegliaPer(context: Context, quando: Long, adesso: Long): Long =
        if (Promemorie.oraEsatta(context)) quando else maxOf(quando - ANTICIPO_INESATTE_MS, adesso + 60_000L)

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

    /**
     * Gli scioperi e gli avvisi per domani, all'ora scelta: qui solo la sveglia, il controllo lo fa
     * un lavoro con la rete. Quello periodico ci passerebbe con ore di ritardo.
     */
    private fun avvisiAllOra(context: Context): Long? {
        val s = Archivio.sceltaAvvisi.value
        val adesso = System.currentTimeMillis()
        val ora = ultimaOraAvvisi(s, adesso + margine(context)) ?: return null
        // il telefono era spento: dopo un'ora ci pensa il controllo periodico
        if (ora > adesso - 3600_000L && ora > memoria(context).getLong("avvisi_ora", 0L) && puoDire(context)) {
            memoria(context).edit().putLong("avvisi_ora", ora).apply()
            AvvisiLinee.allOra(context, ora)
        }
        return prossimaOraAvvisi(s, adesso + margine(context))?.let { svegliaPer(context, it, adesso) }
    }

    /** Il biglietto: la notifica prima della scadenza. */
    private fun biglietto(context: Context): Long? {
        val b = Archivio.biglietto.value
        val chiave = b?.dal?.toString()
        // tolto, o timbrato di nuovo: la notifica di quello di prima non vale piu'
        if (memoria(context).contains("detta_$ID_BIGLIETTO") && (chiave == null || !giaDetta(context, ID_BIGLIETTO, chiave))) nonServePiu(context, ID_BIGLIETTO)
        if (b == null || chiave == null) return null
        val a = avvisoBiglietto(b, b.dal, Archivio.orariNotifiche.value.biglietto) ?: return null
        val adesso = System.currentTimeMillis()
        if (a.quando > adesso + margine(context)) return svegliaPer(context, a.quando, adesso)
        // la sveglia puo' tardare: finche' il biglietto vale serve ancora
        if (b.valido(adesso) && !giaDetta(context, ID_BIGLIETTO, chiave) && puoDire(context)) {
            segnaDetta(context, ID_BIGLIETTO, chiave)
            mostra(context, ID_BIGLIETTO, a.titolo, a.testo, "home", b.scade - adesso)
        }
        return null
    }

    /** L'ultimo mezzo per casa: si ricalcola ogni volta, dall'ultima posizione nota. */
    private suspend fun ultimoMezzo(context: Context): Long? {
        val scelta = Archivio.ultimoMezzo.value
        if (!scelta.pronto) {
            if (memoria(context).contains("detta_$ID_ULTIMO_MEZZO")) nonServePiu(context, ID_ULTIMO_MEZZO)
            return null
        }
        val adesso = System.currentTimeMillis()
        val sera = seraDi(adesso)
        var detto = giaDetta(context, ID_ULTIMO_MEZZO, sera)
        val avviso = if (detto) null else withContext(Dispatchers.IO) {
            runCatching {
                avvisoUltimoMezzo(Archivio.orario.value, scelta, Archivio.posizioneRicordata(8 * 3600_000L), Archivio.posizioneRicordataMs(), adesso, presto = false)
            }.getOrNull()
        }
        // mentre si calcolava la scelta e' cambiata: il giro di quel cambio aspetta gia'
        if (Archivio.ultimoMezzo.value != scelta) return adesso + RISERVA_MS
        if (avviso != null && avviso.quando <= adesso + margine(context) && puoDire(context)) {
            segnaDetta(context, ID_ULTIMO_MEZZO, sera)
            detto = true
            mostra(context, ID_ULTIMO_MEZZO, avviso.titolo, avviso.testo, avviso.apri, avviso.esci - adesso + 10 * 60_000L)
        }
        val prossimo = prossimoControlloUltimoMezzo(avviso, detto, adesso)
        return if (!detto && avviso != null && prossimo == avviso.quando) svegliaPer(context, prossimo, adesso) else prossimo
    }

    // --- gli appuntamenti del calendario

    fun puoLeggereCalendario(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    /** Ogni ora, con la rete: le partenze cambiano con la posizione, gli orari e gli appuntamenti. */
    private fun programmaCalendario(context: Context) {
        val pianificatore = context.getSystemService(JobScheduler::class.java) ?: return
        // anche il volo salvato si ricalcola una volta l'ora
        if ((!Archivio.conCalendario.value || !puoLeggereCalendario(context)) && Archivio.volo.value == null) {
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

    /** L'abbonamento: qualche giorno prima e l'ultimo giorno, all'ora scelta. */
    private fun abbonamento(context: Context): Long? {
        val a = Archivio.abbonamento.value
        val avvisi = avvisiAbbonamento(a, Archivio.orariNotifiche.value)
        val adesso = System.currentTimeMillis()
        // rinnovato o tolto: quella gia' uscita non vale piu'
        val chiave = a?.scade.orEmpty()
        val detta = memoria(context).getString("detta_$ID_ABBONAMENTO", null)
        if (detta != null && detta.substringBefore('|') != chiave) nonServePiu(context, ID_ABBONAMENTO)
        for (x in avvisi) {
            // vale tutto il giorno: a quell'ora il telefono puo' essere spento
            if (adesso < x.quando - margine(context) || adesso >= x.fino || giaDetta(context, ID_ABBONAMENTO, "$chiave|g${x.giorniPrima}") || !puoDire(context)) continue
            segnaDetta(context, ID_ABBONAMENTO, "$chiave|g${x.giorniPrima}")
            mostra(context, ID_ABBONAMENTO, x.titolo, x.testo, "home", x.fino - adesso)
        }
        return avvisi.map { it.quando }.filter { it > adesso + margine(context) }.minOrNull()?.let { svegliaPer(context, it, adesso) }
    }

    // --- il buongiorno

    /** Un telefono spento all'ora scelta lo dice alla riaccensione, ma non a mattina finita. */
    private const val BUONGIORNO_ENTRO_MS = 90 * 60_000L

    /** Quello di stamattina non ancora detto (l'ora scelta), o null. */
    private fun buongiornoDaDire(context: Context, adesso: Long): Long? {
        val s = Archivio.buongiorno.value
        val alle = prossimiBuongiorno(s, adesso - BUONGIORNO_ENTRO_MS).firstOrNull() ?: return null
        if (alle > adesso + margine(context) || alle < Archivio.buongiornoDal()) return null
        return alle.takeIf { !giaDetta(context, ID_BUONGIORNO, alle.toString()) && puoDire(context) }
    }

    /** All'ora scelta parte un lavoro con la rete (i tempi, il meteo, gli avvisi); qui solo la sveglia dopo. */
    private fun buongiorno(context: Context): Long? {
        val s = Archivio.buongiorno.value
        val adesso = System.currentTimeMillis()
        if (!s.attivo) {
            if (memoria(context).contains("detta_$ID_BUONGIORNO")) nonServePiu(context, ID_BUONGIORNO)
            return null
        }
        // la prima volta si segna da quando vale
        Archivio.buongiornoDal()
        if (buongiornoDaDire(context, adesso) != null) scattaBuongiorno(context)
        return prossimiBuongiorno(s, adesso + margine(context)).firstOrNull()?.let { svegliaPer(context, it, adesso) }
    }

    private fun scattaBuongiorno(context: Context) {
        val pianificatore = context.getSystemService(JobScheduler::class.java) ?: return
        if (pianificatore.getPendingJob(LAVORO_BUONGIORNO) != null) return
        fun lavoro() = JobInfo.Builder(LAVORO_BUONGIORNO, ComponentName(context, LavoroSfondo::class.java))
            .setExtras(PersistableBundle().apply { putString("cosa", "buongiorno") })
        val urgente = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            runCatching { pianificatore.schedule(lavoro().setExpedited(true).build()) }.getOrDefault(JobScheduler.RESULT_FAILURE) == JobScheduler.RESULT_SUCCESS
        if (!urgente) runCatching { pianificatore.schedule(lavoro().setOverrideDeadline(0).build()) }
    }

    private val unBuongiorno = Mutex()

    /** Prepara e mostra il buongiorno di adesso (il lavoro di [scattaBuongiorno]). */
    suspend fun diBuongiorno(context: Context) = unBuongiorno.withLock {
        withTimeoutOrNull(30_000) { Archivio.pronto.first { it } }
        val alle = buongiornoDaDire(context, System.currentTimeMillis()) ?: return@withLock
        val n = preparaBuongiorno(alle)
        // spento mentre si preparava
        if (!Archivio.buongiorno.value.attivo) return@withLock
        segnaDetta(context, ID_BUONGIORNO, alle.toString())
        if (n != null) mostra(context, ID_BUONGIORNO, n.titolo, n.testo, n.apri, 6 * 3600_000L, spegniBuongiorno = true)
    }

    /** Il buongiorno delle [alle], con quello che si sa adesso (anche per "Prova adesso"). */
    suspend fun preparaBuongiorno(alle: Long): NotificaBuongiorno? = withContext(Dispatchers.IO) {
        runCatching {
            withTimeoutOrNull(45_000) {
                Buongiorno.notifica(Archivio.buongiorno.value, Archivio.salvati.value, Archivio.orario.value, Archivio.posizioneRicordata(24 * 3600_000L), maxOf(alle, System.currentTimeMillis()))
            }
        }.getOrNull()
    }

    fun mostraBuongiorno(context: Context, n: NotificaBuongiorno) = mostra(context, ID_BUONGIORNO, n.titolo, n.testo, n.apri, 6 * 3600_000L, spegniBuongiorno = true)

    /** "Non mandarmelo piu'", dalla notifica. */
    fun spegniBuongiorno(context: Context) {
        Archivio.impostaBuongiorno(Archivio.buongiorno.value.copy(attivo = false))
        nonServePiu(context, ID_BUONGIORNO)
    }

    // --- la tua settimana

    /** Un telefono spento all'ora scelta la dice alla riaccensione, anche la mattina dopo. */
    private const val SETTIMANA_ENTRO_MS = 14 * 3600_000L

    private fun settimanaDaDire(context: Context, adesso: Long): Long? {
        val alle = prossimeSettimane(Archivio.settimana.value, adesso - SETTIMANA_ENTRO_MS).firstOrNull() ?: return null
        if (alle > adesso + margine(context) || alle < Archivio.settimanaDal()) return null
        return alle.takeIf { !giaDetta(context, ID_SETTIMANA, alle.toString()) && puoDire(context) }
    }

    /** All'ora scelta parte un lavoro con la rete; qui solo la sveglia dopo. */
    private fun settimana(context: Context): Long? {
        val s = Archivio.settimana.value
        val adesso = System.currentTimeMillis()
        if (!s.attivo) {
            if (memoria(context).contains("detta_$ID_SETTIMANA")) nonServePiu(context, ID_SETTIMANA)
            return null
        }
        val pianificatore = context.getSystemService(JobScheduler::class.java)
        val daDire = settimanaDaDire(context, adesso) != null
        if (daDire && pianificatore != null && pianificatore.getPendingJob(LAVORO_SETTIMANA) == null) {
            val lavoro = JobInfo.Builder(LAVORO_SETTIMANA, ComponentName(context, LavoroSfondo::class.java))
                .setExtras(PersistableBundle().apply { putString("cosa", "settimana") })
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            runCatching { pianificatore.schedule(lavoro.build()) }
        }
        // se gli avvisi non rispondono si riprova tra mezz'ora
        if (daDire) return adesso + 30 * 60_000L
        return prossimeSettimane(s, adesso + margine(context)).firstOrNull()?.let { svegliaPer(context, it, adesso) }
    }

    /** Prepara e mostra il riepilogo di adesso. Senza gli avvisi non dice niente: si riprova al prossimo giro. */
    suspend fun diSettimana(context: Context) {
        withTimeoutOrNull(30_000) { Archivio.pronto.first { it } }
        val alle = settimanaDaDire(context, System.currentTimeMillis()) ?: return
        val n = preparaSettimana(alle) ?: return
        // spenta mentre si preparava
        if (!Archivio.settimana.value.attivo) return
        segnaDetta(context, ID_SETTIMANA, alle.toString())
        mostraSettimana(context, n)
    }

    /** Il riepilogo delle [alle], con quello che si sa adesso (anche per "Prova adesso"). */
    suspend fun preparaSettimana(alle: Long): NotificaAvviso? = withContext(Dispatchers.IO) {
        MotoreSettimana().notifica(Archivio.orario.value, Archivio.sceltaAvvisi.value, Archivio.leMieLinee(), Archivio.lineeSpesso(), alle, System.currentTimeMillis())
    }

    fun mostraSettimana(context: Context, n: NotificaAvviso) = mostra(context, ID_SETTIMANA, n.titolo, n.testo, n.apri, 24 * 3600_000L)

    // --- il tuo treno

    /** Due controlli non si fanno piu' vicini di cosi': il giro passa anche quando si apre l'app. */
    private const val TRENI_OGNI_MS = 4 * 60_000L

    /** Quando e' ora parte un lavoro con la rete; qui solo la sveglia dopo. */
    private fun treni(context: Context): Long? {
        val elenco = Archivio.mieiTreni.value
        val adesso = System.currentTimeMillis()
        // tolti o spenti: la notifica gia' uscita non vale piu'
        for (chiave in memoria(context).all.keys.toList()) {
            val id = chiave.removePrefix("detta_$ID_TRENO").takeIf { it != chiave } ?: continue
            if (elenco.none { it.id == id && it.attivo }) nonServePiu(context, ID_TRENO + id)
        }
        if (treniDaControllare(elenco, adesso, margine(context)).isNotEmpty() && puoDire(context) && adesso - memoria(context).getLong("treni_visti", 0L) !in 0 until TRENI_OGNI_MS) {
            val pianificatore = context.getSystemService(JobScheduler::class.java)
            if (pianificatore != null && pianificatore.getPendingJob(LAVORO_TRENI) == null) {
                fun lavoro() = JobInfo.Builder(LAVORO_TRENI, ComponentName(context, LavoroSfondo::class.java))
                    .setExtras(PersistableBundle().apply { putString("cosa", "treni") })
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                val urgente = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    runCatching { pianificatore.schedule(lavoro().setExpedited(true).build()) }.getOrDefault(JobScheduler.RESULT_FAILURE) == JobScheduler.RESULT_SUCCESS
                if (!urgente) runCatching { pianificatore.schedule(lavoro().build()) }
            }
        }
        return prossimoControlloTreni(elenco, adesso + margine(context))?.let { svegliaPer(context, it, adesso) }
    }

    /** Va a vedere come vanno i treni che partono fra poco e dice quello che c'e' da dire. */
    suspend fun controllaTreni(context: Context) {
        withTimeoutOrNull(30_000) { Archivio.pronto.first { it } }
        val orario = Archivio.orario.value ?: return
        memoria(context).edit().putLong("treni_visti", System.currentTimeMillis()).apply()
        for ((t, parte) in treniDaControllare(Archivio.mieiTreni.value, System.currentTimeMillis(), margine(context))) {
            val n = withTimeoutOrNull(40_000) { controllaTreno(orario, t, parte) } ?: continue
            // il widget e l'orologio dicono la stessa cosa della notifica
            if (n.stato != StatoTreno.NON_SO) Archivio.salvaVociTreno(conNotizia(Archivio.mieiTreni.value, Archivio.vociTreno(), n, System.currentTimeMillis()))
            val cosa = ID_TRENO + t.id
            // cambiato o tolto mentre si guardava
            if (t !in Archivio.mieiTreni.value || !daDireTreno(n, memoria(context).getString("detta_$cosa", null)) || !puoDire(context)) continue
            segnaDetta(context, cosa, n.chiave)
            mostra(context, cosa, n.titolo, n.testo, "fermata:" + t.fermataId, parte + 30 * 60_000L - System.currentTimeMillis())
        }
    }

    /** Il giorno prima di una domenica ecologica, all'ora scelta; le date si rileggono al piu' una volta al giorno. */
    private suspend fun blocco(context: Context): Long? {
        if (!Archivio.avvisoBlocco.value) {
            if (memoria(context).contains("detta_$ID_BLOCCO")) nonServePiu(context, ID_BLOCCO)
            return null
        }
        val adesso = System.currentTimeMillis()
        // fino a mezzanotte: poi "domani" non sarebbe piu' vero
        val avvisi = withTimeoutOrNull(6_000) { withContext(Dispatchers.IO) { avvisiBlocco(Ztl.situazione(adesso).blocchi, adesso, Archivio.orariNotifiche.value.blocco) } } ?: return adesso + 3600_000L
        for (a in avvisi) {
            if (adesso < a.alleMs - margine(context) || giaDetta(context, ID_BLOCCO, a.giorno) || !puoDire(context)) continue
            segnaDetta(context, ID_BLOCCO, a.giorno)
            // resta fino alla mattina dopo, quando serve
            mostra(context, ID_BLOCCO, a.titolo, a.testo, "ztl", a.fino + 8 * 3600_000L - adesso)
        }
        // gli orari di quel giorno li dice l'ordinanza, di solito uscita la settimana stessa
        val prossimo = avvisi.map { it.alleMs }.filter { it > adesso + margine(context) }.minOrNull()
        return minOf(prossimo?.let { svegliaPer(context, it, adesso) } ?: Long.MAX_VALUE, adesso + 24 * 3600_000L)
    }

    private val unVolo = Mutex()
    private var ultimoVolo = 0L

    /**
     * Ricalcola quando uscire per il volo salvato: ogni ora nel giorno del volo, ogni sei prima
     * ([subito] quando lo si e' appena salvato). Dopo il decollo si toglie da solo.
     */
    suspend fun leggiVolo(context: Context, subito: Boolean = false) = unVolo.withLock {
        val v = Archivio.volo.value ?: return@withLock
        val adesso = System.currentTimeMillis()
        if (v.decollo < adesso) {
            Archivio.salvaVolo(null)
            return@withLock
        }
        val ogni = if (v.decollo - adesso < 24 * 3600_000L) 3600_000L else 6 * 3600_000L
        if (!subito && adesso - ultimoVolo in 0 until ogni) return@withLock
        withTimeoutOrNull(20_000) { Archivio.pronto.first { it } }
        val p = withContext(Dispatchers.IO) { partenzaPerVolo(Archivio.orario.value, v, Archivio.posizioneRicordata(POSIZIONE_APPUNTAMENTI_MS), adesso, Archivio.partenzaVolo.value) }
        if (Archivio.volo.value != v) return@withLock
        ultimoVolo = adesso
        Archivio.salvaPartenzaVolo(p)
        giro(context)
    }

    /** Quello da cui si e' calcolato l'ultima volta. */
    private class Lettura(val quando: Long, val trovati: List<Appuntamento>, val posizione: Punto?)

    private var ultimaLettura: Lettura? = null

    /** Rilegge il calendario e ricalcola quando uscire. */
    suspend fun leggiCalendario(context: Context) = unCalendario.withLock {
        if (!Archivio.conCalendario.value) {
            ultimaLettura = null
            return@withLock
        }
        if (!puoLeggereCalendario(context)) {
            // il permesso tolto dalle impostazioni del telefono: niente deve restare
            ultimaLettura = null
            if (Archivio.appuntamenti.value.isNotEmpty()) Archivio.salvaAppuntamenti(emptyList())
            giro(context)
            return@withLock
        }
        withTimeoutOrNull(20_000) { Archivio.pronto.first { it } }
        val adesso = System.currentTimeMillis()
        val posizione = Archivio.posizioneRicordata(POSIZIONE_APPUNTAMENTI_MS)
        val trovati = try {
            withContext(Dispatchers.IO) { appuntamentiDelCalendario(context, adesso) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // il calendario non risponde: resta quello che si sapeva
            return@withLock
        }
        val prima = ultimaLettura
        if (prima != null && prima.trovati == trovati && adesso - prima.quando in 0 until RILEGGI_MS && vicine(prima.posizione, posizione)) return@withLock
        val partenze = withContext(Dispatchers.IO) { partenzeAppuntamenti(Archivio.orario.value, trovati, posizione, adesso, Archivio.appuntamenti.value) }
        if (!Archivio.conCalendario.value) return@withLock
        ultimaLettura = Lettura(adesso, trovati, posizione)
        Archivio.salvaAppuntamenti(partenze)
        giro(context)
    }

    private fun vicine(a: Punto?, b: Punto?): Boolean = if (a == null || b == null) a == b else metriVicini(a.lat, a.lon, b.lat, b.lon) < 250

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

    /** "Esci alle 14:22", quanto prima lo dice la scelta; dalle partenze gia' calcolate. */
    private fun appuntamenti(context: Context): Long? {
        val adesso = System.currentTimeMillis()
        val orari = Archivio.orariNotifiche.value
        val tutti = (if (Archivio.conCalendario.value && puoLeggereCalendario(context)) Archivio.appuntamenti.value else emptyList()) +
            listOfNotNull(Archivio.partenzaVolo.value)
        // spostato, cancellato, o spento tutto: la notifica gia' uscita non vale piu'; le tracce degli appuntamenti passati si tolgono
        val validi = tutti.associate { "detta_" + TestiCalendario.codice(it.id) to it.inizio.toString() }
        for ((chiave, valore) in memoria(context).all) {
            if (!chiave.startsWith("detta_calendario-") || validi[chiave] == valore) continue
            nonServePiu(context, chiave.removePrefix("detta_"))
        }
        val inVista = appuntamentiInVista(tutti, adesso)
        for (a in inVista.filter { it.quandoAvvisare(orari) <= adesso + margine(context) }) {
            // l'ora di uscire puo' cambiare: si ridice solo se cambia l'appuntamento
            val cosa = TestiCalendario.codice(a.id)
            if (giaDetta(context, cosa, a.inizio.toString()) || !puoDire(context)) continue
            segnaDetta(context, cosa, a.inizio.toString())
            mostra(context, cosa, a.avvisoTitolo, a.avvisoTesto, a.apri, a.inizio - adesso)
        }
        return inVista.map { it.quandoAvvisare(orari) }.filter { it > adesso + margine(context) }.minOrNull()?.let { svegliaPer(context, it, adesso) }
    }

    /** Il viaggio per casa cominciato dall'orologio, con Palina chiusa: toccando si riparte davvero. */
    fun invitaAGuidare(context: Context) = mostra(context, "casa-polso", TestiCasaPolso.TITOLO, TestiCasaPolso.APRI_TELEFONO, "viaggio", 30 * 60_000L)

    // --- la notifica

    /** Via la notifica e la traccia di averla detta. */
    private fun nonServePiu(context: Context, cosa: String) {
        memoria(context).edit().remove("detta_$cosa").apply()
        runCatching { NotificationManagerCompat.from(context).cancel("sveglie", cosa.hashCode()) }
    }

    private fun mostra(context: Context, cosa: String, titolo: String, testo: String, apri: String, durataMs: Long, spegniBuongiorno: Boolean = false) {
        val tocco = PendingIntent.getActivity(
            context, cosa.hashCode(),
            Intent(context, MainActivity::class.java)
                .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(MainActivity.APRI, apri),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val b = NotificationCompat.Builder(context, CANALE)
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
        if (spegniBuongiorno) {
            val spegni = PendingIntent.getBroadcast(
                context, 7, Intent(context, RicevitoreSfondo::class.java).setAction(SPEGNI_BUONGIORNO),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            b.addAction(NotificationCompat.Action.Builder(null, TestiBuongiorno.SPEGNI, spegni).build())
        }
        runCatching { NotificationManagerCompat.from(context).notify("sveglie", cosa.hashCode(), b.build()) }
        if (puoDire(context)) Archivio.ricordaAvviso("sveglie:$cosa", titolo, testo, apri)
    }
}
