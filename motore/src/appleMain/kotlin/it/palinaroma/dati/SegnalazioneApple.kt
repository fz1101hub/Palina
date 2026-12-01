package it.palinaroma.dati

import kotlinx.cinterop.ExperimentalForeignApi
import platform.posix.fclose
import platform.posix.fopen
import platform.posix.fputs
import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.setUnhandledExceptionHook

/**
 * Un errore del motore che chiuderebbe l'app (eccezione di Kotlin non gestita):
 * prima di chiudere si scrive il resoconto in [percorso]. Gli altri errori
 * dell'iPhone li porta MetricKit alla riapertura.
 */
@OptIn(ExperimentalNativeApi::class)
fun preparaSegnalazioni(percorso: String, versione: String, sistema: String, dispositivo: String) {
    var prima: ((Throwable) -> Unit)? = null
    prima = setUnhandledExceptionHook { e ->
        runCatching {
            scriviTesto(percorso, testoSegnalazione(e.stackTraceToString(), versione, sistema, dispositivo, adessoMs()))
        }
        prima?.invoke(e)
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun scriviTesto(percorso: String, testo: String) {
    val f = fopen(percorso, "w") ?: return
    try {
        fputs(testo, f)
    } finally {
        fclose(f)
    }
}
