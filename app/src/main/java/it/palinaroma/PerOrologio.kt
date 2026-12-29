package it.palinaroma

import android.content.Context
import android.net.Uri
import com.google.android.gms.wearable.MessageClient
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import it.palinaroma.dati.Archivio
import it.palinaroma.dati.tx
import it.palinaroma.dati.Punto
import it.palinaroma.dati.haPermessoPosizione
import it.palinaroma.dati.posizioneAttuale
import it.palinaroma.dati.ultimaPosizioneNota
import it.palinaroma.ponte.CasaAlPolso
import it.palinaroma.ponte.CasaPolso
import it.palinaroma.ponte.CodificaCasa
import it.palinaroma.ponte.CodificaCorsa
import it.palinaroma.ponte.CodificaOrologio
import it.palinaroma.ponte.CorsaOrologio
import it.palinaroma.ponte.LineaSeguita
import it.palinaroma.ponte.Ponte
import it.palinaroma.ponte.RichiestaOrologio
import it.palinaroma.ponte.TabelloneOrologio
import it.palinaroma.ponte.TestiCasaPolso
import it.palinaroma.ponte.TrenoOrologio
import it.palinaroma.ponte.CodificaPartenzeOrologio
import it.palinaroma.ponte.PartenzeOrologio
import it.palinaroma.ponte.RichiestaPartenze
import it.palinaroma.ponte.calcolaPartenzeOrologio
import it.palinaroma.ponte.schedaConMessaggio
import it.palinaroma.ponte.calcolaCorsaOrologio
import it.palinaroma.ponte.calcolaTabelloneOrologio
import it.palinaroma.avviso.Avvisatore
import it.palinaroma.avviso.InviaPolso
import it.palinaroma.avviso.Suoneria
import it.palinaroma.sfondo.Sveglie
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Il servizio che risponde all'orologio: quando l'app Wear OS chiede un
 * tabellone ([Ponte.RICHIESTA]), lo calcola qui con le stesse fonti della Home
 * e lo pubblica come dato condiviso ([Ponte.TABELLONE]), che arriva all'orologio
 * anche per il riquadro e la complicazione.
 */
class ServizioOrologio : WearableListenerService() {
    /**
     * I messaggi al servizio arrivano uno alla volta: un tabellone che aspetta la rete terrebbe fermo anche
     * un «Sono sveglio» toccato al polso. Mentre il servizio e' vivo le azioni si ascoltano anche qui.
     */
    private val azioniSubito = MessageClient.OnMessageReceivedListener { evento ->
        if (evento.path == Ponte.AZIONE_VIAGGIO && nuova(evento)) ambito.launch { runCatching { azione(evento) } }
    }

    override fun onCreate() {
        super.onCreate()
        runCatching {
            Wearable.getMessageClient(this).addListener(azioniSubito, Uri.parse("wear://*" + Ponte.AZIONE_VIAGGIO), MessageClient.FILTER_LITERAL)
        }
    }

    override fun onDestroy() {
        runCatching { Wearable.getMessageClient(this).removeListener(azioniSubito) }
        super.onDestroy()
    }

    override fun onMessageReceived(evento: MessageEvent) {
        // qui siamo gia' fuori dal thread principale: si puo' aspettare il calcolo. Un errore
        // (per esempio l'orario chiuso perche' appena aggiornato) non deve far chiudere l'app
        try {
            rispondi(evento)
        } catch (e: Exception) {
            android.util.Log.w("ServizioOrologio", "Richiesta dell'orologio non riuscita", e)
        }
    }

    private fun rispondi(evento: MessageEvent) {
        when (evento.path) {
            Ponte.RICHIESTA -> runBlocking {
                val seguite = RichiestaOrologio.leggi(evento.data)
                val leggera = RichiestaOrologio.leggera(evento.data)
                val tabellone = withTimeoutOrNull(40_000) { tabelloneOrologio(applicationContext, seguite = seguite, leggero = leggera) } ?: return@runBlocking
                pubblica(Ponte.TABELLONE, CodificaOrologio.scrivi(tabellone))
            }
            Ponte.RICHIESTA_CORSA -> runBlocking {
                val treno = TrenoOrologio.leggi(String(evento.data, Charsets.UTF_8)) ?: return@runBlocking
                val corsa = withTimeoutOrNull(40_000) { corsaOrologio(treno) }
                    ?: CorsaOrologio(treno.chiave, System.currentTimeMillis(), tx("Treno"), null, null, emptyList(), null, tx("Il telefono non ha trovato il treno in tempo: riprova."))
                pubblica(Ponte.CORSA, CodificaCorsa.scrivi(corsa))
            }
            Ponte.RICHIESTA_CASA -> runBlocking { pubblica(Ponte.CASA, casaPerOrologio(applicationContext)) }
            Ponte.AZIONE_VIAGGIO -> if (nuova(evento)) runBlocking(Dispatchers.Main) { azione(evento) }
            Ponte.RICHIESTA_PARTENZE -> runBlocking {
                val richiesta = RichiestaPartenze.leggi(String(evento.data, Charsets.UTF_8)) ?: return@runBlocking
                val partenze = withTimeoutOrNull(40_000) {
                    val orario = withTimeoutOrNull(20_000) { Archivio.orario.filterNotNull().first() }
                    calcolaPartenzeOrologio(orario, richiesta)
                } ?: PartenzeOrologio(richiesta.chiave, System.currentTimeMillis(), schedaConMessaggio(tx("Il telefono non ha trovato le partenze in tempo: riprova.")))
                pubblica(Ponte.PARTENZE, CodificaPartenzeOrologio.scrivi(partenze))
            }
        }
    }

    /** Un tocco al polso durante il viaggio. */
    private suspend fun azione(evento: MessageEvent) {
        val azione = String(evento.data, Charsets.UTF_8)
        if (CasaAlPolso.eAzione(azione)) {
            guidaACasa(azione)
            return
        }
        when (azione) {
            "uscito" -> Avvisatore.stoUscendo(applicationContext)
            "successivo" -> Avvisatore.prendiSuccessivo(applicationContext)
            "sveglio" -> {
                Suoneria.ferma(applicationContext)
                InviaPolso.sveglio(applicationContext)
            }
            "fine" -> Avvisatore.smetti(applicationContext)
        }
    }

    /**
     * Il viaggio per casa scelto al polso. Con Palina chiusa Android puo' non lasciar partire il servizio
     * che aggiorna i passi: l'orologio li ha comunque, e sul telefono una notifica invita ad aprirlo.
     */
    private suspend fun guidaACasa(azione: String) {
        val app = applicationContext
        // il motore che guida ha bisogno dell'orario: con Palina appena svegliata si sta ancora aprendo
        withTimeoutOrNull(20_000) { Archivio.orario.filterNotNull().first() }
        val s = CasaAlPolso.viaggio(azione)?.let { Avvisatore.avviaViaggio(app, it) }
        if (s == null) {
            // la richiesta e' vecchia: si cerca di nuovo e l'orologio mostra i viaggi di adesso
            pubblica(Ponte.CASA, casaPerOrologio(app))
            return
        }
        InviaPolso.prepara(app)
        InviaPolso.aggiorna(app, s, emptyList())
        if (Avvisatore.fermoInSottofondo) Sveglie.invitaAGuidare(app)
    }

    private suspend fun pubblica(percorso: String, json: String) {
        val dato = PutDataMapRequest.create(percorso).apply {
            dataMap.putString(Ponte.CAMPO_JSON, json)
            // il dato cambia sempre, cosi' l'orologio lo riceve anche se il contenuto e' uguale
            dataMap.putLong("chiesto", System.currentTimeMillis())
        }.asPutDataRequest().setUrgent()
        runCatching { withTimeoutOrNull(15_000) { Wearable.getDataClient(applicationContext).putDataItem(dato).await() } }
    }

    private companion object {
        val ambito = CoroutineScope(SupervisorJob() + Dispatchers.Main)

        /** Le ultime azioni gia' eseguite: la stessa puo' arrivare dal servizio e da [azioniSubito]. */
        private val fatte = ArrayDeque<String>()

        @Synchronized
        fun nuova(evento: MessageEvent): Boolean {
            val chiave = evento.sourceNodeId + ":" + evento.requestId
            if (chiave in fatte) return false
            fatte.addLast(chiave)
            while (fatte.size > 20) fatte.removeFirst()
            return true
        }
    }
}

/** I viaggi per casa da dov'e' il telefono, in JSON. */
suspend fun casaPerOrologio(context: Context): String {
    val orario = withTimeoutOrNull(20_000) { Archivio.orario.filterNotNull().first() }
    val nota = ultimaPosizioneNota()
    val fresca = nota?.takeIf { System.currentTimeMillis() - it.time < 2 * 60_000L }
        ?: if (haPermessoPosizione(context)) runCatching { posizioneAttuale(context, 6_000) }.getOrNull() else null
    val quale = fresca ?: nota
    // piu' vecchia di un'ora non dice piu' dove sei
    val ricordata = Archivio.posizioneRicordata(3600_000L)
    val (qui, quando) = when {
        quale != null && System.currentTimeMillis() - quale.time < 3600_000L -> Punto(quale.latitude, quale.longitude) to quale.time
        ricordata != null -> ricordata to Archivio.posizioneRicordataMs()
        else -> null to 0L
    }
    return withTimeoutOrNull(35_000) { CasaAlPolso.cerca(orario, Archivio.ultimoMezzo.value.casa, qui, quando) }
        ?: CodificaCasa.scrivi(CasaPolso(System.currentTimeMillis(), emptyList(), TestiCasaPolso.NIENTE))
}

/** Le fermate del [treno] chiesto dall'orologio, come nel dettaglio della corsa sul telefono (calcolo nel motore). */
suspend fun corsaOrologio(treno: TrenoOrologio): CorsaOrologio {
    val orario = withTimeoutOrNull(20_000) { Archivio.orario.filterNotNull().first() }
    return calcolaCorsaOrologio(orario, treno)
}

/**
 * Il tabellone per l'orologio: le fermate preferite (dalla piu' vicina) e
 * qualche fermata vicina, ognuna con le prossime linee (prima quelle fissate).
 * Il calcolo e' nel motore, lo stesso che l'iPhone fa per l'Apple Watch.
 */
suspend fun tabelloneOrologio(
    context: Context,
    adessoMs: Long = System.currentTimeMillis(),
    seguite: List<LineaSeguita> = emptyList(),
    leggero: Boolean = false,
): TabelloneOrologio? {
    val orario = withTimeoutOrNull(20_000) { Archivio.orario.filterNotNull().first() } ?: return null
    // in sottofondo Android non da' la posizione nuova: prima quella che si conosce, poi quella
    // ricordata dall'app (come i widget), solo alla fine si prova a chiederla
    val qui = ultimaPosizioneNota()?.let { Punto(it.latitude, it.longitude) }
        ?: Archivio.posizioneRicordata()
        ?: if (haPermessoPosizione(context)) runCatching { posizioneAttuale(context, 5_000) }.getOrNull()?.let { Punto(it.latitude, it.longitude) } else null
    // il tuo treno insieme al resto: se la fonte e' lenta si manda quello che si sapeva
    return coroutineScope {
        val treni = async { runCatching { withTimeoutOrNull(9_000) { Archivio.guardaTreni(attesaMs = 8_000L) } }.getOrNull() ?: Archivio.vociTreno() }
        val tabellone = calcolaTabelloneOrologio(
            orario,
            Archivio.preferiti.value,
            Archivio.fissate.value,
            qui,
            adessoMs,
            seguite,
            nomi = Archivio.nomi.value,
            abitudini = Archivio.abitudini.value,
            conAvvisi = withContext(Dispatchers.IO) { Archivio.lineeConAvvisiAdesso().linee },
            leggero = leggero,
        )
        tabellone.copy(treni = treni.await(), casa = Archivio.ultimoMezzo.value.casa?.haCoordinate == true)
    }
}
