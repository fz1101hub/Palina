package it.palinaroma.dati

import kotlinx.browser.window
import kotlinx.coroutines.await
import org.khronos.webgl.ArrayBuffer
import org.khronos.webgl.Int8Array
import org.w3c.fetch.RequestInit
import org.w3c.fetch.Response

/*
 * La rete nel browser: fetch. Il browser legge solo le fonti che lo permettono
 * (CORS): Transitous, BusOne e Bird si'; Roma Mobilita', Cooltra, ASTRAL e le
 * release di GitHub no. Per quelle serve un ponte ([ponte]): senza, la
 * richiesta non parte nemmeno e il motore usa le altre fonti (i tempi di
 * Transitous comprendono anche il tempo reale di Roma).
 */
object HttpWeb : Http {
    /** L'indirizzo del ponte ("https://ponte.example.workers.dev/?u="), vuoto se non c'e'. */
    var ponte: String = ""

    private val senzaCors = listOf(
        "https://romamobilita.it/",
        "https://maas.zeus.cooltra.com/",
        "https://gestionecorse.astralspa.it/",
        "https://github.com/",
        "https://www.atac.roma.it/",
    )

    override fun puoLeggere(url: String): Boolean = ponte.isNotEmpty() || senzaCors.none { url.startsWith(it) }

    /** Le sole intestazioni che non fanno partire la richiesta di permesso del browser (preflight). */
    private val semplici = setOf("accept", "accept-language", "content-type")

    override suspend fun richiedi(
        url: String,
        intestazioni: Map<String, String>,
        attesa: Attesa,
        corpo: ByteArray?,
        tipoCorpo: String?,
    ): RispostaHttp {
        val bloccata = senzaCors.any { url.startsWith(it) }
        if (!puoLeggere(url)) throw ErroreRete(tx("Il browser non può leggere questa fonte."))
        val indirizzo = if (bloccata) ponte + encodeURIComponent(url) else url
        val testate: dynamic = js("({})")
        intestazioni.filterKeys { it.lowercase() in semplici }.forEach { (k, v) -> testate[k] = v }
        if (tipoCorpo != null) testate["Content-Type"] = tipoCorpo
        val init: dynamic = js("({})")
        init.method = if (corpo != null) "POST" else "GET"
        init.headers = testate
        // un ByteArray nel browser e' gia' un Int8Array: fetch lo manda cosi' com'e'
        if (corpo != null) init.body = corpo
        val controllo: dynamic = js("new AbortController()")
        init.signal = controllo.signal
        val secondi = when (attesa) {
            Attesa.BREVE -> 20
            Attesa.MEDIA -> 45
            Attesa.LUNGA -> 300
        }
        val timer = window.setTimeout({ controllo.abort() }, secondi * 1000)
        try {
            val risposta: Response = window.fetch(indirizzo, init.unsafeCast<RequestInit>()).await()
            val buffer: ArrayBuffer = risposta.arrayBuffer().await()
            val mappa = HashMap<String, String>()
            val voci: dynamic = risposta.headers
            voci.forEach { valore: String, nome: String -> mappa[nome] = valore }
            return RispostaHttp(risposta.status.toInt(), Int8Array(buffer).unsafeCast<ByteArray>(), mappa)
        } catch (e: Throwable) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            // un errore del browser (rete, CORS, tempo scaduto) non e' una Exception di Kotlin
            throw ErroreRete(e.message ?: tx("Rete non disponibile"))
        } finally {
            window.clearTimeout(timer)
        }
    }
}

private external fun encodeURIComponent(testo: String): String
