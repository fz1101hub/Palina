package it.palinaroma

import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import it.palinaroma.dati.Archivio
import it.palinaroma.dati.PIANO_B
import it.palinaroma.dati.leggiRichiestaAvvisami
import it.palinaroma.dati.tx
import it.palinaroma.ponte.scorciatoie
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Le scorciatoie tenendo premuta l'icona: fermata piu' vicina, i tragitti
 * salvati, numero della palina (i testi dal motore, come sull'iPhone).
 */
object Scorciatoie {
    /** Le icone del disegno: segnaposto, percorso, tastierino. */
    private fun icona(id: String): Int = when {
        id == "casa" -> R.drawable.ic_scorciatoia_tragitto
        id == "vicina" -> R.drawable.ic_scorciatoia_vicina
        id.startsWith("tragitto:") -> R.drawable.ic_scorciatoia_tragitto
        else -> R.drawable.ic_scorciatoia_palina
    }

    fun aggiorna(context: Context) {
        val elenco = scorciatoie(Archivio.salvati.value, Archivio.ultimoMezzo.value.casa != null).mapIndexed { i, s ->
            ShortcutInfoCompat.Builder(context, s.id)
                .setShortLabel(s.breve)
                .setLongLabel(s.titolo)
                .setRank(i)
                .setIcon(IconCompat.createWithResource(context, icona(s.id)))
                .setIntent(
                    Intent(context, MainActivity::class.java)
                        .setAction(Intent.ACTION_VIEW)
                        .putExtra(MainActivity.APRI, s.id),
                )
                .build()
        }
        runCatching {
            val massimo = ShortcutManagerCompat.getMaxShortcutCountPerActivity(context)
            ShortcutManagerCompat.setDynamicShortcuts(context, elenco.take(massimo))
        }
        // "Quanto manca a Lavoro": le preferite con un nome, anche per l'assistente (OPEN_APP_FEATURE)
        Archivio.nomi.value.entries.take(3).forEachIndexed { i, (id, nome) ->
            val voce = ShortcutInfoCompat.Builder(context, "voce:$id")
                .setShortLabel(nome.take(24))
                .setLongLabel(tx("Quanto manca a {0}", nome))
                .setRank(10 + i)
                .setIcon(IconCompat.createWithResource(context, R.drawable.ic_scorciatoia_vicina))
                .setIntent(Intent(context, MainActivity::class.java).setAction(Intent.ACTION_VIEW).putExtra(MainActivity.APRI, "voce:$id"))
                .addCapabilityBinding("actions.intent.OPEN_APP_FEATURE", "feature", listOf(nome))
                .build()
            runCatching { ShortcutManagerCompat.pushDynamicShortcut(context, voce) }
        }
    }
}

/**
 * Cosa aprire appena l'app parte o torna in primo piano: da una scorciatoia,
 * da un widget o da una notifica ("vicina", "palina", "tragitto:<id>",
 * "fermata:<id>", "scendi", "home").
 */
object Richieste {
    private val _apri = MutableStateFlow<String?>(null)
    val apri: StateFlow<String?> = _apri.asStateFlow()

    fun da(intent: Intent?, context: Context) {
        // riaperta dalle app recenti (Android 8-11): l'intent e' quello di allora, non va ripetuto
        if (intent != null && intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        // dall'assistente ("Apri Lavoro su Palina"): la fermata detta a voce, con i tempi letti
        intent?.getStringExtra(FUNZIONE)?.takeIf { it.isNotBlank() }?.let { funzione ->
            intent.removeExtra(FUNZIONE)
            _apri.value = "voce:$funzione"
            return
        }
        var cosa = intent?.getStringExtra(MainActivity.APRI) ?: return
        intent.removeExtra(MainActivity.APRI)
        // "avvisami:" fa partire un avviso con le notifiche: solo dalle notifiche di Palina (con la
        // chiave dell'app); da un'altra app si apre soltanto la fermata
        if (cosa.startsWith("avvisami:") && intent.getStringExtra(CHIAVE) != chiaveInterna(context)) {
            cosa = leggiRichiestaAvvisami(cosa)?.let { "fermata:" + it[0] } ?: return
        }
        // "pianob:" toglie delle linee dai tragitti: lo stesso; da un'altra app si aprono i tragitti e basta
        if (cosa.startsWith(PIANO_B) && intent.getStringExtra(CHIAVE) != chiaveInterna(context)) cosa = "tragitto"
        intent.removeExtra(CHIAVE)
        // la notifica del promemoria da cui si e' toccato "Avvisami" non serve piu'
        intent.getStringExtra(NOTIFICA)?.let { tag ->
            NotificationManagerCompat.from(context).cancel(tag, intent.getIntExtra(NOTIFICA_ID, 0))
            intent.removeExtra(NOTIFICA)
        }
        _apri.value = cosa
    }

    /** Una richiesta dall'interno dell'app (la carta di un appuntamento). */
    fun vai(cosa: String) {
        _apri.value = cosa
    }

    /** La chiave delle richieste che vengono da Palina stessa (notifiche dei promemoria). */
    const val CHIAVE = "chiave"

    /** La notifica da togliere quando si apre la richiesta (tag e numero). */
    const val NOTIFICA = "notifica"
    const val NOTIFICA_ID = "notifica_id"

    /** Una chiave a caso per questa installazione, che le altre app non conoscono. */
    fun chiaveInterna(context: Context): String {
        val impostazioni = context.getSharedPreferences("palina", Context.MODE_PRIVATE)
        return impostazioni.getString("chiave_interna", null) ?: java.util.UUID.randomUUID().toString().also {
            impostazioni.edit().putString("chiave_interna", it).apply()
        }
    }

    /** Il parametro dell'assistente (shortcuts.xml): il nome della fermata. */
    const val FUNZIONE = "funzione"

    fun fatta() {
        _apri.value = null
    }

    /** "palina": la Home apre la ricerca con la tastiera dei numeri. */
    private val _cercaPalina = MutableStateFlow(false)
    val cercaPalina: StateFlow<Boolean> = _cercaPalina.asStateFlow()

    fun cercaPalina(si: Boolean) {
        _cercaPalina.value = si
    }

    /** Detto a voce e non capito come un comando: la Home apre la ricerca con questo testo. */
    private val _daCercare = MutableStateFlow<String?>(null)
    val daCercare: StateFlow<String?> = _daCercare.asStateFlow()

    fun cerca(testo: String?) {
        _daCercare.value = testo
    }
}
