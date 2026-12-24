package it.palinaroma.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material3.Icon
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import it.palinaroma.dati.Archivio
import it.palinaroma.dati.Orario
import it.palinaroma.dati.campanella
import it.palinaroma.dati.conCampanella
import it.palinaroma.dati.conVoce
import it.palinaroma.dati.lineeFrequenti
import it.palinaroma.dati.testoLineeConAvvisi
import it.palinaroma.dati.testoQuandoArrivano
import it.palinaroma.dati.vociAvvisi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/*
 * Di cosa avvisare: gli interruttori nelle Impostazioni e la campanella nella
 * schermata di una linea. Testi e regole nel motore (SceltaAvvisi.kt).
 */

/** Chiede il permesso per le notifiche (Android 13+), se manca. */
@Composable
fun rememberChiediNotifiche(): () -> Unit {
    val context = LocalContext.current
    val permesso = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    return remember(context, permesso) {
        {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                permesso.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}

/** Gli interruttori degli avvisi, le linee di adesso e quando arrivano. */
@Composable
fun InterruttoriAvvisi() {
    val scelta by Archivio.sceltaAvvisi.collectAsStateWithLifecycle()
    val orario by Archivio.orario.collectAsStateWithLifecycle()
    val chiediNotifiche = rememberChiediNotifiche()
    val adesso by produceState<String?>(initialValue = null, scelta, orario) {
        value = withContext(Dispatchers.IO) {
            testoLineeConAvvisi(scelta, Archivio.leMieLinee(), lineeFrequenti(Archivio.lineeUsate.value, System.currentTimeMillis()), orario)
        }
    }
    vociAvvisi(scelta).forEach { voce ->
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .toggleable(
                    value = voce.accesa,
                    onValueChange = { accesa ->
                        Archivio.impostaSceltaAvvisi(scelta.conVoce(voce.chiave, accesa))
                        if (accesa) chiediNotifiche()
                    },
                    role = Role.Switch,
                )
                .testTag("avvisi-" + voce.chiave)
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text(voce.titolo)
                Text(voce.testo, style = MaterialTheme.typography.bodySmall, color = Secondario)
            }
            Switch(checked = voce.accesa, onCheckedChange = null)
        }
    }
    if (scelta.attiva) {
        listOfNotNull(adesso, testoQuandoArrivano(android = true)).forEach {
            Text(it, style = MaterialTheme.typography.bodySmall, color = Secondario, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        }
    }
}

/** La campanella di una linea: piena se arrivano gli avvisi. Niente per le linee che non ne hanno. */
@Composable
fun CampanellaLinea(lineaId: String, orario: Orario?) {
    val scelta by Archivio.sceltaAvvisi.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val chiediNotifiche = rememberChiediNotifiche()
    val attive by produceState<Set<String>?>(initialValue = null, scelta, orario, lineaId) {
        value = withContext(Dispatchers.IO) { Archivio.lineeConAvvisiAdesso().linee }
    }
    val c = attive?.let { campanella(lineaId, it, orario) } ?: return
    IconToggleButton(
        checked = c.accesa,
        onCheckedChange = { accesa ->
            Archivio.impostaSceltaAvvisi(scelta.conCampanella(lineaId, accesa))
            Toast.makeText(context, c.messaggio, Toast.LENGTH_SHORT).show()
            if (accesa) chiediNotifiche()
        },
        modifier = Modifier.testTag("campanella-linea"),
    ) {
        Icon(
            if (c.accesa) Icons.Filled.Notifications else Icons.Outlined.Notifications,
            contentDescription = c.etichetta,
            tint = if (c.accesa) Oro else Testo,
        )
    }
}
