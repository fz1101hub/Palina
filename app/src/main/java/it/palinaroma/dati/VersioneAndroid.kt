package it.palinaroma.dati

import android.content.Context
import android.os.Build
import it.palinaroma.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * "E' uscita Palina 0.30": per l'APK installato a mano (non da Google Play, che
 * gli aggiornamenti li fa da se'). Il confronto e i testi sono nel motore.
 */
object NuovaVersione {
    private val _avviso = MutableStateFlow<AvvisoVersione?>(null)
    val avviso: StateFlow<AvvisoVersione?> = _avviso.asStateFlow()

    private fun prefs(context: Context) = context.getSharedPreferences("versione", Context.MODE_PRIVATE)

    /** Installata da Google Play: niente avvisi. */
    private fun daGooglePlay(context: Context): Boolean = runCatching {
        val installatore = if (Build.VERSION.SDK_INT >= 30) {
            context.packageManager.getInstallSourceInfo(context.packageName).installingPackageName
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getInstallerPackageName(context.packageName)
        }
        installatore == "com.android.vending"
    }.getOrDefault(false)

    private fun aggiorna(context: Context) {
        val p = prefs(context)
        _avviso.value = avvisoVersione(versioneDaTesto(p.getString("ultima", null)), BuildConfig.VERSION_CODE, p.getInt("chiusa", 0), iphone = false)
    }

    /** All'apertura: al massimo una lettura al giorno (le compilazioni di prova non controllano). */
    suspend fun controlla(context: Context) {
        if (BuildConfig.DEBUG || daGooglePlay(context)) return
        aggiorna(context)
        val p = prefs(context)
        val adesso = System.currentTimeMillis()
        if (!serveControllareVersione(p.getLong("controllo", 0L), adesso)) return
        val v = leggiVersionePubblicata(iphone = false) ?: return
        p.edit().putLong("controllo", adesso).putString("ultima", testoVersione(v)).apply()
        aggiorna(context)
    }

    /** "Chiudi": l'avviso torna solo con una versione ancora piu' nuova. */
    fun chiudi(context: Context) {
        val codice = _avviso.value?.codice ?: return
        prefs(context).edit().putInt("chiusa", codice).apply()
        aggiorna(context)
    }
}
