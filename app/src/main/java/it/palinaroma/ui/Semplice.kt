package it.palinaroma.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import it.palinaroma.avviso.Avvisatore
import it.palinaroma.dati.Archivio
import it.palinaroma.dati.Luogo
import it.palinaroma.dati.PercorsoSemplice
import it.palinaroma.dati.TestiSemplice
import it.palinaroma.dati.posizioneAttuale
import it.palinaroma.dati.percorsoSemplice
import it.palinaroma.dati.tx
import it.palinaroma.ponte.TestiViaggio

/*
 * La modalita' semplice: al posto della Home pochi pulsanti grandi. Il percorso piu' facile
 * lo sceglie il motore, poi parte il viaggio guidato.
 */

/** Dove si vuole andare: scelto con un pulsante, o con "Voglio andare a...". */
object SceltaSemplice {
    /** Dalla scelta del luogo, da aprire appena si torna in Home. */
    var scelta by mutableStateOf<Luogo?>(null)
    var meta by mutableStateOf<Luogo?>(null)
}

@Composable
private fun Grande(testo: String, tag: String, primo: Boolean = false, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        shape = RoundedCornerShape(24.dp),
        colors = ButtonDefaults.buttonColors(containerColor = if (primo) Oro else Porpora, contentColor = if (primo) Inchiostro else Color.White),
        contentPadding = PaddingValues(20.dp),
        modifier = Modifier.fillMaxWidth().heightIn(min = 96.dp).testTag(tag),
    ) { Text(testo, fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center) }
}

@Composable
fun HomeSempliceSchermo(
    apriMeta: () -> Unit,
    scegliLuogo: (String) -> Unit,
    apriVicina: () -> Unit,
    apriViaggio: () -> Unit,
    apriScendi: () -> Unit,
    apriImpostazioni: () -> Unit,
) {
    val ultimo by Archivio.ultimoMezzo.collectAsStateWithLifecycle()
    val salvati by Archivio.salvati.collectAsStateWithLifecycle()
    val inCorso by Avvisatore.stato.collectAsStateWithLifecycle()
    var chiedi by remember { mutableStateOf(false) }
    LaunchedEffect(SceltaSemplice.scelta) {
        val l = SceltaSemplice.scelta ?: return@LaunchedEffect
        SceltaSemplice.scelta = null
        SceltaSemplice.meta = l
        apriMeta()
    }
    if (chiedi) {
        AlertDialog(
            onDismissRequest = { chiedi = false },
            text = { Text(TestiSemplice.ESCI_DOMANDA) },
            confirmButton = { TextButton(onClick = { chiedi = false; Archivio.impostaSemplice(false) }, modifier = Modifier.testTag("conferma-completa")) { Text(tx("Conferma"), color = Accento) } },
            dismissButton = { TextButton(onClick = { chiedi = false }) { Text(tx("Annulla"), color = Secondario) } },
        )
    }
    TestoGrande {
        Scaffold(
            containerColor = Sfondo,
            topBar = {
                BarraSuperiore("Palina Roma", azioni = {
                    IconButton(onClick = apriImpostazioni) { Icon(Icons.Filled.Settings, contentDescription = tx("Impostazioni")) }
                })
            },
        ) { margini ->
            LazyColumn(
                Modifier.padding(margini).fillMaxSize().testTag("home-semplice"),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                inCorso?.let { s -> item(key = "avviso") { SchedaAvvisoInCorso(s, apriScendi, apriViaggio = apriViaggio) } }
                item(key = "casa") {
                    val casa = ultimo.casa
                    Grande(if (casa == null) TestiSemplice.CASA_DA_DIRE else TestiSemplice.A_CASA, "a-casa", primo = true) {
                        if (casa == null) scegliLuogo("casa") else SceltaSemplice.scelta = casa
                    }
                }
                item(key = "bus") { Grande(TestiSemplice.BUS, "bus-vicino", onClick = apriVicina) }
                // le destinazioni dei tragitti salvati, una volta sola
                items(salvati.map { it.arrivo }.filter { it.haCoordinate }.distinctBy { it.nome }.take(4), key = { "m-" + it.nome }) { l ->
                    Grande(TestiSemplice.verso(l.nome), "meta") { SceltaSemplice.scelta = l }
                }
                item(key = "dove") { Grande(TestiSemplice.DOVE, "voglio-andare") { scegliLuogo("semplice") } }
                item(key = "esci") {
                    TextButton(onClick = { chiedi = true }, modifier = Modifier.fillMaxWidth().testTag("palina-completa")) { Text(TestiSemplice.ESCI, color = Secondario) }
                }
            }
        }
    }
}

/** Il percorso piu' facile, in pochi passi, e "Comincia". */
@Composable
fun PercorsoSempliceSchermo(indietro: () -> Unit, apriViaggio: () -> Unit, apriTragitto: () -> Unit) {
    val context = LocalContext.current
    val orario by Archivio.orario.collectAsStateWithLifecycle()
    val chiediNotifiche = rememberChiediNotifiche()
    val meta = SceltaSemplice.meta
    var permesso by rememberPermessoPosizione()
    val richiesta = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { esiti ->
        permesso = esiti.values.any { it }
        if (!permesso && permessoNegatoPerSempre(context)) apriImpostazioniApp(context)
    }
    var giro by remember { mutableIntStateOf(0) }
    var percorso by remember { mutableStateOf<PercorsoSemplice?>(null) }
    var senzaPosizione by remember { mutableStateOf(false) }
    // l'app e' ripartita da zero su questa schermata: la meta non si sa piu'
    LaunchedEffect(meta == null) { if (meta == null) indietro() }
    LaunchedEffect(meta, orario, permesso, giro) {
        percorso = null
        senzaPosizione = false
        if (meta == null || orario == null || !permesso) return@LaunchedEffect
        val p = posizioneAttuale(context)
        if (p == null) {
            senzaPosizione = true
            return@LaunchedEffect
        }
        percorso = percorsoSemplice(orario, Luogo.posizione().copy(lat = p.latitude, lon = p.longitude), meta)
    }
    TestoGrande {
        Scaffold(topBar = { BarraSuperiore(meta?.nome ?: TestiSemplice.TITOLO, indietro = indietro) }) { margini ->
            LazyColumn(
                Modifier.padding(margini).fillMaxSize().testTag("percorso-semplice"),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val p = percorso
                when {
                    !permesso -> {
                        item { Text(tx("Per mostrarti le fermate qui intorno serve la tua posizione. Resta sul telefono."), fontSize = 18.sp, lineHeight = 26.sp) }
                        item { Grande(tx("Usa la mia posizione"), "posizione", primo = true) { richiesta.launch(PERMESSI_POSIZIONE) } }
                    }
                    senzaPosizione -> {
                        item { Text(tx("Posizione non disponibile: attiva la localizzazione e riprova."), fontSize = 18.sp, lineHeight = 26.sp) }
                        item { Grande(tx("Riprova"), "riprova", primo = true) { giro++ } }
                    }
                    p == null -> item {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(TestiSemplice.CERCO, fontSize = 20.sp, lineHeight = 28.sp)
                            LinearProgressIndicator(color = Accento, trackColor = AccentoFondo, modifier = Modifier.fillMaxWidth())
                        }
                    }
                    else -> {
                        if (p.titolo.isNotEmpty()) item {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(p.titolo, fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold, color = Accento)
                                Text(p.sotto, fontSize = 18.sp, lineHeight = 25.sp)
                            }
                        }
                        p.messaggio?.let { m -> item { Text(m, color = Secondario, style = MaterialTheme.typography.bodyLarge) } }
                        if (p.passi.isNotEmpty()) {
                            item {
                                if (p.viaggio.isEmpty()) {
                                    Text(TestiViaggio.TROPPO_PRESTO, color = Secondario)
                                } else {
                                    Grande(TestiSemplice.COMINCIA, "comincia", primo = true) {
                                        chiediNotifiche()
                                        if (cominciaViaggio(context, p.viaggio)) apriViaggio()
                                    }
                                }
                            }
                            items(p.passi) { x -> RigaPasso(x, aperto = false, grande = true) }
                        } else {
                            item { Grande(tx("Riprova"), "riprova", primo = true) { giro++ } }
                        }
                        item {
                            OutlinedButton(onClick = {
                                meta?.let { StatoTragitto.nuovo(Luogo.posizione(), it) }
                                apriTragitto()
                            }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text(TestiSemplice.ALTRI, color = Accento) }
                        }
                    }
                }
            }
        }
    }
}
