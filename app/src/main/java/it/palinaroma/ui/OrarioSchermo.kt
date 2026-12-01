package it.palinaroma.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.testTag
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import it.palinaroma.BuildConfig
import it.palinaroma.dati.Archivio
import it.palinaroma.dati.Aspetto
import it.palinaroma.dati.ORIGINE_INCLUSA
import it.palinaroma.dati.StatoAggiornamento
import it.palinaroma.dati.TestiImpostazioni
import it.palinaroma.dati.TestiBackup
import it.palinaroma.dati.Sincronia
import androidx.compose.foundation.clickable
import it.palinaroma.dati.vociPromemoria
import it.palinaroma.dati.titoloPromemoria
import it.palinaroma.dati.Promemoria
import it.palinaroma.dati.tx
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.ui.platform.LocalContext

@Composable
fun OrarioSchermo(indietro: () -> Unit, apriBackup: () -> Unit = {}) {
    Scaffold(containerColor = Sfondo, topBar = { BarraSuperiore(TestiImpostazioni.TITOLO, indietro = indietro) }) { margini ->
        Column(
            Modifier
                .padding(margini)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            PannelloAspetto()
            PannelloBackup(apriBackup)
            PannelloNotifiche()
            PannelloLingua()
            PannelloOrario(Modifier.fillMaxWidth(), primaVolta = false)
            // i testi sono nel motore, uguali sull'iPhone
            TestiImpostazioni.schede.forEach { Scheda(it.titolo, it.testo) }
            Text(
                TestiImpostazioni.versione(BuildConfig.VERSION_NAME),
                style = MaterialTheme.typography.bodySmall,
                color = Secondario,
            )
        }
    }
}

/** "Backup e sincronizzazione": lo stato in una riga, il resto nella sua schermata. */
@Composable
private fun PannelloBackup(apri: () -> Unit) {
    val versione by Sincronia.versione.collectAsStateWithLifecycle()
    val stato = remember(versione) { Sincronia.stato() }
    Card(
        colors = CardDefaults.cardColors(containerColor = Superficie),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = apri)
            .testTag("apri-backup"),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(TestiBackup.TITOLO, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(stato, style = MaterialTheme.typography.bodySmall, color = Secondario)
        }
    }
}

/** Chiaro, scuro o come il telefono; e le cifre a punti delle paline. */
@Composable
private fun PannelloAspetto() {
    val aspetto by Archivio.aspetto.collectAsStateWithLifecycle()
    val cifreLed by Archivio.cifreLed.collectAsStateWithLifecycle()
    Card(colors = CardDefaults.cardColors(containerColor = Superficie), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(vertical = 12.dp)) {
            Text(
                TestiImpostazioni.ASPETTO,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            Column(Modifier.selectableGroup()) {
                TestiImpostazioni.aspetti.map { Triple(Aspetto.valueOf(it.chiave), it.nome, it.descrizione) }.forEach { (valore, nome, descrizione) ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .selectable(
                                selected = aspetto == valore,
                                onClick = { Archivio.scegliAspetto(valore) },
                                role = Role.RadioButton,
                            )
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = aspetto == valore, onClick = null)
                        Column(Modifier.padding(start = 12.dp)) {
                            Text(nome)
                            Text(descrizione, style = MaterialTheme.typography.bodySmall, color = Secondario)
                        }
                    }
                }
            }
            HorizontalDivider(color = Divisore, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .toggleable(value = cifreLed, onValueChange = { Archivio.scegliCifreLed(it) }, role = Role.Switch)
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(TestiImpostazioni.CIFRE)
                    Text(TestiImpostazioni.CIFRE_SOTTO, style = MaterialTheme.typography.bodySmall, color = Secondario)
                }
                Switch(checked = cifreLed, onCheckedChange = null)
            }
            Text(
                TestiImpostazioni.grandezzaTesto("Android"),
                style = MaterialTheme.typography.bodySmall,
                color = Secondario,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }
    }
}

/** Le notifiche anche ad app chiusa: avvisi sulle tue linee (e scioperi), i promemoria ricorrenti. */
@Composable
private fun PannelloNotifiche() {
    val avvisi by Archivio.avvisiLinee.collectAsStateWithLifecycle()
    val promemoria by Archivio.promemoria.collectAsStateWithLifecycle()
    val salvati by Archivio.salvati.collectAsStateWithLifecycle()
    val nomi by Archivio.nomi.collectAsStateWithLifecycle()
    val orario by Archivio.orario.collectAsStateWithLifecycle()
    var aperto by remember { mutableStateOf<Promemoria?>(null) }
    val context = LocalContext.current
    // accendendo gli avvisi si chiede il permesso per le notifiche (Android 13+), come per «Avvisami»
    val permessoNotifiche = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    val accendiAvvisi: (Boolean) -> Unit = { acceso ->
        Archivio.impostaAvvisiLinee(acceso)
        if (acceso && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            permessoNotifiche.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    aperto?.let { p ->
        FoglioPromemoria(
            iniziale = p,
            titolo = titoloPromemoria(p, nomi[p.fermataId] ?: orario?.fermata(p.fermataId)?.nome, salvati),
            esistente = true,
            chiudi = { aperto = null },
        )
    }
    Card(colors = CardDefaults.cardColors(containerColor = Superficie), modifier = Modifier.fillMaxWidth().testTag("notifiche")) {
        Column(Modifier.padding(vertical = 12.dp)) {
            Text(
                tx("Notifiche"),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .toggleable(value = avvisi, onValueChange = accendiAvvisi, role = Role.Switch)
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(tx("Avvisi sulle tue linee"))
                    Text(
                        tx("Deviazioni e lavori sulle linee fissate, dei tragitti salvati e dei promemoria; gli scioperi la sera prima."),
                        style = MaterialTheme.typography.bodySmall,
                        color = Secondario,
                    )
                }
                Switch(checked = avvisi, onCheckedChange = null)
            }
            HorizontalDivider(color = Divisore, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            Text(
                tx("Promemoria ricorrenti"),
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            val voci = vociPromemoria(promemoria, orario, nomi, salvati)
            if (voci.isEmpty()) {
                Text(
                    tx("Nessuno: li aggiungi da «Avvisami» su una linea («Ripeti ogni settimana…») o dal menu di un tragitto salvato."),
                    style = MaterialTheme.typography.bodySmall,
                    color = Secondario,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
            voci.forEach { v ->
                RigaPromemoria(
                    v,
                    apri = { aperto = promemoria.firstOrNull { it.id == v.id } },
                    accendi = { acceso -> promemoria.firstOrNull { it.id == v.id }?.let { Archivio.salvaPromemoria(it.copy(attivo = acceso)) } },
                )
            }
        }
    }
}

/** La lingua dei testi: come il telefono o una delle sei; i nomi sono ognuno nella sua lingua. */
@Composable
private fun PannelloLingua() {
    val lingua by Archivio.lingua.collectAsStateWithLifecycle()
    val attivita = LocalActivity.current
    Card(colors = CardDefaults.cardColors(containerColor = Superficie), modifier = Modifier.fillMaxWidth().testTag("lingue")) {
        Column(Modifier.padding(vertical = 12.dp).selectableGroup()) {
            Text(
                TestiImpostazioni.LINGUA,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            TestiImpostazioni.lingue.forEach { scelta ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .selectable(
                            selected = lingua == scelta.chiave,
                            onClick = {
                                if (lingua != scelta.chiave) {
                                    Archivio.impostaLinguaScelta(scelta.chiave)
                                    // tutti i testi vengono dal motore: si ridisegna lo schermo
                                    attivita?.recreate()
                                }
                            },
                            role = Role.RadioButton,
                        )
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = lingua == scelta.chiave, onClick = null)
                    Column(Modifier.padding(start = 12.dp)) {
                        Text(scelta.nome)
                        if (scelta.descrizione.isNotEmpty()) {
                            Text(scelta.descrizione, style = MaterialTheme.typography.bodySmall, color = Secondario)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Scheda(titolo: String, testo: String) {
    Card(colors = CardDefaults.cardColors(containerColor = Superficie), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(titolo, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(testo, color = Secondario)
        }
    }
}

/** Stato dell'orario statico, con il pulsante per scaricarlo o aggiornarlo. */
@Composable
fun PannelloOrario(modifier: Modifier = Modifier, primaVolta: Boolean) {
    val stato by Archivio.aggiornamento.collectAsStateWithLifecycle()
    val orario by Archivio.orario.collectAsStateWithLifecycle()
    Card(colors = CardDefaults.cardColors(containerColor = Superficie), modifier = modifier) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                if (primaVolta) tx("Benvenuto in Palina Roma") else TestiImpostazioni.ORARIO,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            val o = orario
            Text(
                if (o == null) {
                    tx("Per iniziare scarico l'orario di Roma Mobilità: serve per i nomi delle fermate, le direzioni e i tracciati delle linee. Sono circa 50 MB, meglio in Wi-Fi; poi lo trasformo in un piccolo database, ci vuole qualche minuto.")
                } else {
                    val incluso = o.info("origine") == ORIGINE_INCLUSA
                    TestiImpostazioni.statoOrario(o, Archivio.ultimoAggiornamento(), incluso) +
                        TestiImpostazioni.AGGIORNAMENTO_ANDROID
                },
                color = Secondario,
            )
            when (val s = stato) {
                is StatoAggiornamento.InCorso -> {
                    Text(s.fase, style = MaterialTheme.typography.bodyMedium)
                    LinearProgressIndicator(
                        progress = { s.frazione },
                        color = Accento,
                        trackColor = AccentoFondo,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                is StatoAggiornamento.Errore ->
                    Text(TestiImpostazioni.nonRiuscito(s.messaggio), color = Accento)
                StatoAggiornamento.Completato ->
                    Text(TestiImpostazioni.AGGIORNATO, color = Secondario)
                StatoAggiornamento.Fermo -> Unit
            }
            Button(
                onClick = { Archivio.aggiorna() },
                enabled = stato !is StatoAggiornamento.InCorso,
            ) {
                Text(if (o == null) tx("Scarica l'orario") else TestiImpostazioni.AGGIORNA)
            }
        }
    }
}
