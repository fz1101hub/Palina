package it.palinaroma.avviso

import android.content.Context
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import it.palinaroma.ponte.AvvisoOra
import it.palinaroma.ponte.Ponte
import it.palinaroma.ponte.SpedizionePolso
import it.palinaroma.ponte.StatoSegui
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Il viaggio in corso all'orologio Wear OS con Palina: a ogni passo parte il testo da mostrare, e
 * quando c'e' da scendere vibra lui. Le notifiche del telefono allora restano sul telefono, se no
 * al polso arriverebbero due volte.
 */
object InviaPolso {
    private val ambito = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val spedizione = SpedizionePolso()
    private var guardatoMs = 0L

    /** C'e' un orologio con Palina, raggiungibile adesso. */
    @Volatile
    var collegato = false
        private set

    private suspend fun guarda(context: Context) {
        val adesso = System.currentTimeMillis()
        if (adesso - guardatoMs < 60_000) return
        guardatoMs = adesso
        collegato = runCatching {
            withTimeoutOrNull(4_000) {
                Wearable.getCapabilityClient(context).getCapability(Ponte.CAPACITA_OROLOGIO, CapabilityClient.FILTER_REACHABLE).await().nodes.isNotEmpty()
            }
        }.getOrNull() ?: false
    }

    /** Prima di mostrare la prima notifica: si sa gia' se c'e' l'orologio. */
    fun prepara(context: Context) {
        val app = context.applicationContext
        guardatoMs = 0L
        ambito.launch { guarda(app) }
    }

    fun aggiorna(context: Context, s: StatoSegui?, avvisi: List<AvvisoOra>) {
        val app = context.applicationContext
        val json = spedizione.aggiorna(s, avvisi, System.currentTimeMillis())
        ambito.launch {
            guarda(app)
            // finito il viaggio lo si dice anche a un orologio che adesso non risponde: lo leggera'
            if (json != null && (collegato || json.isEmpty())) manda(app, json)
        }
    }

    /** "Sono sveglio" sul telefono: smette anche il polso. */
    fun sveglio(context: Context) {
        val app = context.applicationContext
        val json = spedizione.sveglio(Avvisatore.stato.value, System.currentTimeMillis()) ?: return
        ambito.launch { if (collegato) manda(app, json) }
    }

    private suspend fun manda(context: Context, json: String) {
        val dato = PutDataMapRequest.create(Ponte.VIAGGIO).apply {
            dataMap.putString(Ponte.CAMPO_JSON, json)
            dataMap.putLong("quando", System.currentTimeMillis())
        }.asPutDataRequest().setUrgent()
        runCatching { withTimeoutOrNull(10_000) { Wearable.getDataClient(context).putDataItem(dato).await() } }
    }
}
