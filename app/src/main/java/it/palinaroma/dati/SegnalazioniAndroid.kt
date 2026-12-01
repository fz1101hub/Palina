package it.palinaroma.dati

import android.content.Context
import android.os.Build
import it.palinaroma.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/**
 * Se Palina si chiude per un errore, il resoconto resta in files/errore.txt e alla
 * riapertura la Home chiede se mandarlo (GitHub o condivisione). Testi nel motore.
 */
object Segnalazioni {
    private val _resoconto = MutableStateFlow<String?>(null)
    val resoconto: StateFlow<String?> = _resoconto.asStateFlow()

    private fun file(context: Context) = File(context.filesDir, FILE_SEGNALAZIONE)

    /** All'avvio dell'app: legge l'errore dell'ultima volta e si prepara per il prossimo. */
    fun prepara(context: Context) {
        val app = context.applicationContext
        _resoconto.value = runCatching { file(app).takeIf { it.isFile }?.readText()?.takeIf { it.isNotBlank() } }.getOrNull()
        val prima = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { filo, errore ->
            runCatching {
                file(app).writeText(
                    testoSegnalazione(
                        errore.stackTraceToString(),
                        BuildConfig.VERSION_NAME + " (" + BuildConfig.VERSION_CODE + ")",
                        "Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")",
                        Build.MANUFACTURER + " " + Build.MODEL,
                        System.currentTimeMillis(),
                    ),
                )
            }
            prima?.uncaughtException(filo, errore)
        }
    }

    /** Dopo "Segnala", "Condividi" o "Chiudi": l'avviso sparisce. */
    fun chiudi(context: Context) {
        runCatching { file(context).delete() }
        _resoconto.value = null
    }
}
