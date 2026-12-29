package it.palinaroma.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import it.palinaroma.dati.Archivio
import it.palinaroma.dati.GoogleAndroid
import it.palinaroma.dati.Sincronia
import it.palinaroma.dati.TestiBackup
import it.palinaroma.dati.VoceCopia
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File
import kotlinx.coroutines.withContext

/**
 * "Backup e sincronizzazione": stato, dispositivi, promemoria su questo telefono,
 * esporta e importa, copie di sicurezza. Testi e regole nel motore, come sull'iPhone.
 */
@Composable
fun BackupSchermo(indietro: () -> Unit) {
    val context = LocalContext.current
    // ogni modifica, unione o copia fa ridisegnare
    val versione by Sincronia.versione.collectAsStateWithLifecycle()
    val promemoriaQui by Archivio.promemoriaQui.collectAsStateWithLifecycle()
    val ambito = rememberCoroutineScope()
    var messaggio by remember { mutableStateOf<String?>(null) }
    var daRipristinare by remember { mutableStateOf<VoceCopia?>(null) }
    val scegliFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        ambito.launch {
            // il file puo' stare su un disco in rete: si legge fuori dal thread dell'interfaccia
            val testo = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() } }.getOrNull()
            }
            messaggio = Sincronia.importa(testo.orEmpty()).messaggio
        }
    }

    Scaffold(containerColor = Sfondo, topBar = { BarraSuperiore(TestiBackup.TITOLO, indietro = indietro) }) { margini ->
        Column(
            Modifier
                .padding(margini)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
                .testTag("backup"),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // versione nella chiave: lo stato si rilegge dopo ogni cambiamento
            val stato = remember(versione) { Sincronia.stato() }
            val dispositivi = remember(versione) { Sincronia.dispositivi() }
            val copie = remember(versione) { Sincronia.copie() }
            Text(TestiBackup.SOTTO, color = Secondario)
            Text(stato, fontWeight = FontWeight.Bold, modifier = Modifier.testTag("stato-backup"))
            messaggio?.let { Text(it, color = Accento, fontWeight = FontWeight.Bold, modifier = Modifier.testTag("messaggio-backup")) }

            Riquadro(TestiBackup.DISPOSITIVI) {
                dispositivi.forEach { d ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(d.nome, fontWeight = if (d.questo) FontWeight.Bold else FontWeight.Normal)
                            Text(d.sotto, style = MaterialTheme.typography.bodySmall, color = Secondario)
                            d.avviso?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Accento) }
                        }
                        if (!d.questo) TextButton(onClick = { Sincronia.rimuoviDispositivo(d.id) }) { Text(TestiBackup.RIMUOVI, color = Accento) }
                    }
                }
                if (dispositivi.size > 1) {
                    Text(
                        TestiBackup.NOTA_RIMUOVI,
                        style = MaterialTheme.typography.bodySmall,
                        color = Secondario,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
                HorizontalDivider(color = Divisore, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
                Voce(TestiBackup.BACKUP_ANDROID, TestiBackup.BACKUP_ANDROID_SOTTO)
                RigaGoogle(versione) { messaggio = it }
            }

            Riquadro(null) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .toggleable(value = promemoriaQui, onValueChange = { Archivio.impostaPromemoriaQui(it) }, role = Role.Switch)
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(TestiBackup.PROMEMORIA_QUI)
                        Text(TestiBackup.PROMEMORIA_QUI_SOTTO, style = MaterialTheme.typography.bodySmall, color = Secondario)
                    }
                    Switch(checked = promemoriaQui, onCheckedChange = null)
                }
            }

            Riquadro(null) {
                Voce(TestiBackup.ESPORTA, TestiBackup.ESPORTA_SOTTO)
                Button(
                    onClick = { esporta(context) },
                    colors = ButtonDefaults.buttonColors(containerColor = Oro, contentColor = Inchiostro),
                    modifier = Modifier.padding(horizontal = 16.dp).testTag("esporta"),
                ) { Text(TestiBackup.ESPORTA, fontWeight = FontWeight.Bold) }
                HorizontalDivider(color = Divisore, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                Voce(TestiBackup.IMPORTA, TestiBackup.IMPORTA_SOTTO)
                OutlinedButton(
                    onClick = { runCatching { scegliFile.launch(arrayOf("application/json", "text/plain", "application/octet-stream", "*/*")) } },
                    modifier = Modifier.padding(horizontal = 16.dp).testTag("importa"),
                ) { Text(TestiBackup.IMPORTA, color = Accento) }
            }

            Riquadro(TestiBackup.COPIE) {
                Text(TestiBackup.COPIE_SOTTO, style = MaterialTheme.typography.bodySmall, color = Secondario, modifier = Modifier.padding(horizontal = 16.dp))
                if (copie.isEmpty()) Text(TestiBackup.NESSUNA_COPIA, color = Secondario, modifier = Modifier.padding(16.dp))
                copie.forEach { c ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(c.titolo)
                            Text(c.sotto, style = MaterialTheme.typography.bodySmall, color = Secondario)
                        }
                        TextButton(onClick = { daRipristinare = c }) { Text(TestiBackup.RIPRISTINA, color = Accento) }
                    }
                }
            }
        }
    }

    daRipristinare?.let { c ->
        AlertDialog(
            onDismissRequest = { daRipristinare = null },
            title = { Text(TestiBackup.RIPRISTINA + " · " + c.titolo) },
            text = { Text(TestiBackup.CONFERMA_RIPRISTINO) },
            confirmButton = {
                TextButton(onClick = {
                    daRipristinare = null
                    if (Sincronia.ripristina(c.nome)) messaggio = TestiBackup.RIPRISTINATA
                }) { Text(TestiBackup.RIPRISTINA, color = Accento) }
            },
            dismissButton = { TextButton(onClick = { daRipristinare = null }) { Text(TestiBackup.ANNULLA, color = Secondario) } },
        )
    }
}

/** Google Drive: collega (con la schermata di Google se serve), stato, scollega. */
@Composable
private fun RigaGoogle(versione: Int, avvisa: (String) -> Unit) {
    val context = LocalContext.current
    val ambito = rememberCoroutineScope()
    val errore by Sincronia.erroreGoogle.collectAsStateWithLifecycle()
    val collegato = remember(versione) { Sincronia.googleCollegato }
    val schermataGoogle = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { esito ->
        if (GoogleAndroid.risposta(context, esito.data) != null) Sincronia.googleCollegato(true) else avvisa(TestiBackup.GOOGLE_NEGATO)
    }
    if (!GoogleAndroid.disponibile) {
        Voce(TestiBackup.GOOGLE, TestiBackup.GOOGLE_NON_DISPONIBILE)
        return
    }
    Voce(TestiBackup.GOOGLE, if (collegato) TestiBackup.GOOGLE_COLLEGATO else TestiBackup.GOOGLE_SOTTO)
    if (collegato) errore?.let {
        Text(it, style = MaterialTheme.typography.bodySmall, color = Accento, modifier = Modifier.padding(horizontal = 16.dp))
    }
    Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!collegato || errore == TestiBackup.GOOGLE_PERMESSO) {
            Button(
                onClick = {
                    ambito.launch {
                        val (token, schermata) = GoogleAndroid.chiedi(context)
                        when {
                            token != null -> Sincronia.googleCollegato(true)
                            schermata != null -> runCatching { schermataGoogle.launch(IntentSenderRequest.Builder(schermata.intentSender).build()) }
                            else -> avvisa(TestiBackup.GOOGLE_NON_RISPONDE)
                        }
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = Oro, contentColor = Inchiostro),
                modifier = Modifier.testTag("collega-google"),
            ) { Text(TestiBackup.GOOGLE_COLLEGA, fontWeight = FontWeight.Bold) }
        }
        if (collegato) {
            OutlinedButton(onClick = { ambito.launch { Sincronia.sincronizzaGoogle()?.errore?.let(avvisa) } }) {
                Text(TestiBackup.SINCRONIZZA_ORA, color = Accento)
            }
            TextButton(onClick = { Sincronia.googleCollegato(false) }) { Text(TestiBackup.GOOGLE_SCOLLEGA, color = Secondario) }
        }
    }
}

/** Condivide il file dei dati (Quick Share, messaggi, e-mail, Drive...). */
private fun esporta(context: Context) {
    val (nome, testo) = Sincronia.esporta() ?: return
    val cartella = File(context.cacheDir, "condivisi").apply {
        mkdirs()
        listFiles()?.forEach { it.delete() }
    }
    val file = File(cartella, nome).apply { writeText(testo) }
    val uri = FileProvider.getUriForFile(context, context.packageName + ".file", file)
    val invia = Intent(Intent.ACTION_SEND)
        .setType("application/json")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .putExtra(Intent.EXTRA_SUBJECT, nome)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    try {
        context.startActivity(Intent.createChooser(invia, TestiBackup.ESPORTA))
    } catch (_: ActivityNotFoundException) {
    }
}

@Composable
private fun Riquadro(titolo: String?, contenuto: @Composable ColumnScope.() -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = Superficie), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            titolo?.let {
                Text(it, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            }
            contenuto()
        }
    }
}

@Composable
private fun Voce(titolo: String, sotto: String) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
        Text(titolo)
        Text(sotto, style = MaterialTheme.typography.bodySmall, color = Secondario)
    }
}
