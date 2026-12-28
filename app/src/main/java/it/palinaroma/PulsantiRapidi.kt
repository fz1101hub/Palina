package it.palinaroma

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import it.palinaroma.dati.TestiPulsanti

/*
 * "Portami a casa" e "Fermata piu' vicina" nella tendina delle impostazioni rapide: aprono Palina
 * come le scorciatoie dell'icona.
 */

object PulsantiRapidi {
    /** Da Android 13 un'app puo' proporre il suo pulsante; prima lo si trascina a mano. */
    val siAggiungonoDaQui: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    fun aggiungi(context: Context, quale: Class<*>, nome: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val icona = if (quale == PulsanteCasa::class.java) R.drawable.ic_pulsante_casa else R.drawable.ic_pulsante_vicina
        runCatching {
            context.getSystemService(StatusBarManager::class.java)
                ?.requestAddTileService(ComponentName(context, quale), nome, Icon.createWithResource(context, icona), context.mainExecutor) { }
        }
    }
}

abstract class PulsanteRapido(private val apri: String) : TileService() {
    protected abstract val nome: String

    override fun onStartListening() {
        val t = qsTile ?: return
        // non e' un interruttore: sempre spento, si tocca e si apre Palina
        t.state = Tile.STATE_INACTIVE
        t.label = nome
        t.contentDescription = nome
        t.updateTile()
    }

    override fun onClick() {
        if (isLocked) unlockAndRun { vai() } else vai()
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun vai() {
        val intento = Intent(this, MainActivity::class.java)
            .setAction(Intent.ACTION_VIEW)
            .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(MainActivity.APRI, apri)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startActivityAndCollapse(PendingIntent.getActivity(this, 60 + apri.length, intento, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(intento)
            }
        }
    }
}

class PulsanteCasa : PulsanteRapido("casa") {
    override val nome: String get() = TestiPulsanti.A_CASA
}

class PulsanteVicina : PulsanteRapido("vicina") {
    override val nome: String get() = TestiPulsanti.VICINA
}
