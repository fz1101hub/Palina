package it.palinaroma.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import it.palinaroma.dati.PianoB
import it.palinaroma.dati.SceltaAvvisi
import it.palinaroma.dati.StoricoLinea
import it.palinaroma.dati.conFascia
import it.palinaroma.dati.conGiorno
import it.palinaroma.dati.inizialiGiorni
import it.palinaroma.dati.nomeFasciaAvvisi
import it.palinaroma.dati.nomeGiornoSettimana
import it.palinaroma.dati.testoMinutiDelGiorno
import it.palinaroma.dati.tx
import it.palinaroma.dati.conOra
import it.palinaroma.dati.voceOrariAvvisi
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
    (vociAvvisi(scelta) + voceOrariAvvisi(scelta)).forEach { voce ->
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
        if (voce.accesa && voce.ora >= 0) {
            RigaCheOra(voce.ora, "ora-avvisi-" + voce.chiave, Modifier.padding(start = 16.dp, end = 8.dp)) { Archivio.impostaSceltaAvvisi(Archivio.sceltaAvvisi.value.conOra(voce.chiave, it)) }
        }
    }
    if (scelta.soloOrari) SceltaOrari(scelta)
    if (scelta.attiva) {
        listOfNotNull(adesso, testoQuandoArrivano(android = true)).forEach {
            Text(it, style = MaterialTheme.typography.bodySmall, color = Secondario, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        }
    }
}

/** I giorni e le due fasce in cui far arrivare gli avvisi. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SceltaOrari(scelta: SceltaAvvisi) {
    // la fascia (0 andata, 1 ritorno) e l'ora (vero: l'inizio) che si stanno cambiando
    var cambia by remember { mutableStateOf<Pair<Int, Boolean>?>(null) }
    cambia?.let { (indice, inizio) ->
        val f = scelta.orari.fasce[indice]
        val minuti = if (inizio) f.inizio else f.fine
        val orologio = rememberTimePickerState(minuti / 60, minuti % 60, is24Hour = true)
        AlertDialog(
            onDismissRequest = { cambia = null },
            confirmButton = {
                TextButton(onClick = {
                    val nuovi = orologio.hour * 60 + orologio.minute
                    Archivio.impostaSceltaAvvisi(if (inizio) scelta.conFascia(indice, nuovi, f.fine) else scelta.conFascia(indice, f.inizio, nuovi))
                    cambia = null
                }) { Text(tx("Fatto"), color = Accento) }
            },
            dismissButton = { TextButton(onClick = { cambia = null }) { Text(tx("Annulla"), color = Secondario) } },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) { TimePicker(state = orologio) } },
        )
    }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp).testTag("orari-avvisi"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        RigaGiorni(scelta.orari.giorni) { giorno, si -> Archivio.impostaSceltaAvvisi(scelta.conGiorno(giorno, si)) }
        scelta.orari.fasce.forEachIndexed { i, f ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(nomeFasciaAvvisi(i), Modifier.weight(1f))
                listOf(true to f.inizio, false to f.fine).forEach { (inizio, minuti) ->
                    OutlinedButton(onClick = { cambia = i to inizio }, modifier = Modifier.testTag("fascia-$i-" + if (inizio) "da" else "a")) {
                        Text(testoMinutiDelGiorno(minuti), color = Accento)
                    }
                }
            }
        }
    }
}

/** In Home, quando la metro di un tragitto salvato e' ferma: "Piano B · Casa → Lavoro", con che mezzi e quanto ci si mette in piu'. */
@Composable
fun CartaPianoB(p: PianoB, modifier: Modifier = Modifier, apri: () -> Unit) {
    Card(
        onClick = apri,
        colors = CardDefaults.cardColors(containerColor = Superficie),
        border = BorderStroke(1.5.dp, Oro),
        shape = RoundedCornerShape(16.dp),
        modifier = modifier.fillMaxWidth().testTag("piano-b"),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(p.titolo, fontWeight = FontWeight.Bold)
            Text(p.dettaglio)
            Text(p.senza, style = MaterialTheme.typography.bodySmall, color = Accento)
        }
    }
}

/** "Ultimi 30 giorni: 2 interruzioni, 6 stazioni chiuse": toccandola si vedono una per una. */
@Composable
fun SchedaStorico(s: StoricoLinea) {
    var aperto by remember { mutableStateOf(false) }
    Column(
        Modifier
            .fillMaxWidth()
            .then(if (s.stop.isEmpty()) Modifier else Modifier.clickable(onClickLabel = tx("Mostra una per una")) { aperto = !aperto })
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .testTag("storico"),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(s.testo, style = MaterialTheme.typography.bodySmall, color = Testo)
        if (aperto) {
            s.stop.take(20).forEach { v ->
                Column {
                    Text(v.titolo, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                    Text(v.sotto, style = MaterialTheme.typography.labelSmall, color = Secondario)
                }
            }
        } else if (s.stop.isNotEmpty()) {
            Text(tx("Mostra una per una"), style = MaterialTheme.typography.labelSmall, color = Accento)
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
            tint = if (c.accesa) Accento else Testo,
        )
    }
}

/** I sette giorni in una riga sola: L M M G V S D (1 = lunedi'). */
@Composable
internal fun RigaGiorni(giorni: Set<Int>, cambia: (Int, Boolean) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        inizialiGiorni().forEachIndexed { i, lettera ->
            val giorno = i + 1
            val scelto = giorno in giorni
            Box(
                Modifier
                    .weight(1f)
                    .height(44.dp)
                    .clip(CircleShape)
                    .background(if (scelto) Oro else Color.Transparent)
                    .border(1.5.dp, if (scelto) Oro else Bordo, CircleShape)
                    .toggleable(value = scelto, role = Role.Checkbox) { cambia(giorno, it) }
                    .clearAndSetSemantics { contentDescription = nomeGiornoSettimana(giorno) },
                contentAlignment = Alignment.Center,
            ) {
                Text(lettera, color = if (scelto) Inchiostro else Testo, fontWeight = FontWeight.Bold)
            }
        }
    }
}
