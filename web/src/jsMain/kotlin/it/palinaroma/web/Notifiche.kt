package it.palinaroma.web

import it.palinaroma.dati.HttpWeb
import it.palinaroma.dati.ScriviJson
import it.palinaroma.dati.promemoriaWeb
import it.palinaroma.dati.tx
import kotlinx.browser.localStorage
import kotlinx.browser.window
import kotlinx.coroutines.await
import org.khronos.webgl.Uint8Array
import org.w3c.fetch.Response
import kotlin.js.Promise

/*
 * Il ponte del sito (Cloudflare Worker, ponte/worker.js): legge per il browser
 * le fonti senza CORS e manda i promemoria con Web Push. Il suo indirizzo e'
 * in ponte.json, scritto dalla pubblicazione solo quando il ponte risponde:
 * senza, il sito funziona come prima e i promemoria non ci sono.
 */
object Ponte {
    /** "https://palina-ponte.xxx.workers.dev", vuoto se non c'e'. */
    var indirizzo: String = ""
        private set

    suspend fun leggi() {
        val init: dynamic = js("({ cache: 'no-cache' })")
        val testo = runCatching {
            val r = window.fetch("ponte.json", init).await()
            if (r.ok) r.text().await() else null
        }.getOrNull() ?: return
        val base = runCatching { JSON.parse<dynamic>(testo).ponte as? String }.getOrNull()?.trimEnd('/').orEmpty()
        if (!base.startsWith("https://")) return
        indirizzo = base
        HttpWeb.ponte = "$base/?u="
    }
}

object Notifiche {
    /** Il browser sa ricevere notifiche (su iPhone: solo con Palina aggiunta alla schermata Home). */
    val possibili: Boolean
        get() = Ponte.indirizzo.isNotEmpty() &&
            js("('serviceWorker' in navigator) && ('PushManager' in window) && ('Notification' in window)") as Boolean

    val negate: Boolean get() = possibili && js("Notification.permission") == "denied"

    /**
     * Manda al ponte i promemoria salvati (nessuno: si tolgono). [chiedi] chiede il
     * permesso se serve. Null se e' andato bene, altrimenti cosa dire.
     */
    /**
     * Il permesso delle notifiche si chiede subito, nel tocco (Safari lo vuole cosi'):
     * la risposta si aspetta poi in [sincronizza].
     */
    fun chiediPermesso(): Promise<String>? =
        if (possibili && js("Notification.permission") == "default") js("Notification.requestPermission()").unsafeCast<Promise<String>>() else null

    suspend fun sincronizza(chiedi: Boolean, permesso: Promise<String>? = null): String? {
        if (!possibili) return tx("Le notifiche non sono disponibili in questo browser.")
        val voci = promemoriaWeb(PromemoriaSalvati.elenco, App.orario, Memoria.nomi)
        return try {
            val lavoratori: dynamic = window.navigator.asDynamic().serviceWorker
            val registrazione: dynamic = lavoratori.ready.unsafeCast<Promise<dynamic>>().await()
            var sottoscrizione: dynamic = registrazione.pushManager.getSubscription().unsafeCast<Promise<dynamic>>().await()
            if (sottoscrizione == null) {
                if (voci.isEmpty()) return null
                if (chiedi) {
                    val risposta = (permesso ?: js("Notification.requestPermission()").unsafeCast<Promise<String>>()).await()
                    if (risposta != "granted") return tx("Le notifiche non sono permesse: puoi permetterle nelle impostazioni del browser.")
                }
                val chiave = chiaveVapid()
                val opzioni: dynamic = js("({ userVisibleOnly: true })")
                opzioni.applicationServerKey = chiave
                sottoscrizione = registrazione.pushManager.subscribe(opzioni).unsafeCast<Promise<dynamic>>().await()
            }
            val corpo = "{\"sub\":" + JSON.stringify(sottoscrizione.toJSON()) + ",\"voci\":" + ScriviJson.testo(
                voci.map { mapOf("id" to it.id, "giorni" to it.giorni, "minuti" to it.minuti, "titolo" to it.titolo, "testo" to it.testo, "apri" to it.apri) },
            ) + "}"
            val init: dynamic = js("({ method: 'POST', headers: { 'Content-Type': 'application/json' } })")
            init.body = corpo
            val r: Response = window.fetch(Ponte.indirizzo + "/promemoria", init).await()
            if (r.ok) null else tx("Non riesco a salvare i promemoria: riprova più tardi.")
        } catch (e: Throwable) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            tx("Non riesco a salvare i promemoria: riprova più tardi.")
        }
    }

    /** All'avvio, una volta al giorno: il ponte ha ancora i promemoria di questo browser? (senza chiedere niente). */
    suspend fun riallinea() {
        if (!possibili || PromemoriaSalvati.elenco.isEmpty() || js("Notification.permission") != "granted") return
        val oggi = js("new Date().toISOString().slice(0, 10)").unsafeCast<String>()
        if (runCatching { localStorage.getItem("promemoria_riallineati") }.getOrNull() == oggi) return
        if (sincronizza(chiedi = false) == null) runCatching { localStorage.setItem("promemoria_riallineati", oggi) }
    }

    private suspend fun chiaveVapid(): Uint8Array {
        val r: Response = window.fetch(Ponte.indirizzo + "/vapid").await()
        val j: dynamic = r.json().await()
        val testo = (j.chiave as String).replace('-', '+').replace('_', '/')
        val completo = testo + "===".take((4 - testo.length % 4) % 4)
        val binario = window.atob(completo)
        val byte = Uint8Array(binario.length)
        for (i in binario.indices) byte.asDynamic()[i] = binario[i].code
        return byte
    }
}
