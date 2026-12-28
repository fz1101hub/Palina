package it.palinaroma.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import it.palinaroma.dati.Archivio
import it.palinaroma.dati.TestiStorico
import it.palinaroma.dati.tx
import it.palinaroma.dati.vistaStorico

/** "Avvisi ricevuti": le notifiche degli ultimi giorni; toccandone una si apre quello che apriva. */
@Composable
fun StoricoSchermo(indietro: () -> Unit, apri: (String) -> Unit) {
    val storico by Archivio.storico.collectAsStateWithLifecycle()
    val giorni = remember(storico) { vistaStorico(storico, System.currentTimeMillis()) }
    var chiedi by remember { mutableStateOf(false) }
    if (chiedi) {
        AlertDialog(
            onDismissRequest = { chiedi = false },
            text = { Text(TestiStorico.SVUOTA_DOMANDA) },
            confirmButton = { TextButton(onClick = { chiedi = false; Archivio.svuotaStorico() }) { Text(TestiStorico.SVUOTA, color = Accento) } },
            dismissButton = { TextButton(onClick = { chiedi = false }) { Text(tx("Annulla"), color = Secondario) } },
        )
    }
    Scaffold(containerColor = Sfondo, topBar = { BarraSuperiore(TestiStorico.TITOLO, indietro = indietro) }) { margini ->
        LazyColumn(
            Modifier.padding(margini).fillMaxSize().testTag("schermo-storico"),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (giorni.isEmpty()) {
                item { Text(TestiStorico.NESSUNO, color = Secondario, modifier = Modifier.padding(4.dp)) }
                return@LazyColumn
            }
            giorni.forEach { g ->
                item { Intestazione(g.titolo, rientro = 4.dp) }
                items(g.voci) { v ->
                    Card(colors = CardDefaults.cardColors(containerColor = Superficie), shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().testTag("avviso-ricevuto")) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable(enabled = v.apri.isNotEmpty(), role = Role.Button) { apri(v.apri) }
                                .padding(12.dp)
                                .semantics(mergeDescendants = true) { contentDescription = v.perVoce },
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(v.ora, color = Accento, fontWeight = FontWeight.Bold)
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(v.titolo, fontWeight = FontWeight.Bold)
                                Text(v.testo, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            }
            item {
                Column {
                    TextButton(onClick = { chiedi = true }, modifier = Modifier.testTag("svuota-storico")) { Text(TestiStorico.SVUOTA, color = Accento) }
                    Text(TestiStorico.SPIEGAZIONE, style = MaterialTheme.typography.bodySmall, color = Secondario)
                }
            }
        }
    }
}
