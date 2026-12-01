package it.palinaroma.dati

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlin.js.Date

/*
 * Il motore nel browser (la PWA): ora, accenti, fusi orari e rete. Il browser
 * ha un solo thread: i dati si leggono sul ciclo degli eventi.
 */

actual fun senzaAccenti(testo: String): String {
    val t = testo
    return js("t.normalize('NFD').replace(/[\\u0300-\\u036f]/g, '')") as String
}

actual fun adessoMs(): Long = Date.now().toLong()

actual val dispatcherDati: CoroutineDispatcher = Dispatchers.Default

/** I fusi orari (Europe/Rome) per kotlinx-datetime nel browser: basta caricarli. */
@JsModule("@js-joda/timezone")
@JsNonModule
external object JsJodaTimeZoneModule

/** Da chiamare all'avvio della pagina: rete, nome dell'app e lingua del browser (o quella scelta). */
fun preparaMotoreWeb(agenteUtente: String, linguaBrowser: String?, scelta: String?) {
    // si usa il modulo dei fusi orari, cosi' il bundler non lo toglie
    val fusi: dynamic = JsJodaTimeZoneModule
    if (fusi == undefined) println("Palina: fusi orari non caricati")
    Collegamento.http = HttpWeb
    Collegamento.sistema = Sistema.WEB
    Collegamento.agenteUtente = agenteUtente
    Lingue.imposta(linguaBrowser, scelta)
}
