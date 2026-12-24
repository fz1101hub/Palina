@file:OptIn(ExperimentalLayoutApi::class)

package it.palinaroma.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import it.palinaroma.dati.Archivio
import it.palinaroma.dati.OraPartenze
import it.palinaroma.dati.SchedaPartenze
import it.palinaroma.dati.TestiPartenze
import it.palinaroma.dati.partenzeDalCapolinea
import it.palinaroma.dati.tx
import androidx.compose.runtime.mutableLongStateOf
import kotlinx.coroutines.delay

/**
 * "Partenze dal capolinea": l'orario programmato di tutte le partenze della linea
 * in un giorno, ora per ora, come la tabella alla palina. Il calcolo e i testi sono
 * nel motore (PartenzeCapolinea.kt), uguali sull'iPhone e sul web.
 */
@Composable
fun PartenzeSchermo(lineaId: String, direzioneIniziale: Int, indietro: () -> Unit) {
    val orario by Archivio.orario.collectAsStateWithLifecycle()
    var direzione by rememberSaveable { mutableIntStateOf(direzioneIniziale) }
    var domani by rememberSaveable { mutableStateOf(false) }
    var tentativo by remember { mutableIntStateOf(0) }
    var letta by remember { mutableStateOf<SchedaPartenze?>(null) }
    // la tabella resta aperta: le partenze passate e la prossima seguono l'ora
    var adesso by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            adesso = System.currentTimeMillis()
        }
    }
    LaunchedEffect(orario, lineaId, direzione, domani, tentativo) {
        val o = orario ?: return@LaunchedEffect
        letta = null
        letta = partenzeDalCapolinea(o, lineaId, direzione, domani)
    }
    val s = remember(letta, adesso) { letta?.aggiornata(adesso) }
    Scaffold(
        topBar = {
            BarraSuperiore(
                titolo = s?.titolo ?: TestiPartenze.DAL_CAPOLINEA,
                sottotitolo = s?.percorso?.takeIf { it.isNotEmpty() },
                indietro = indietro,
                azioni = {
                    val altra = s?.altraDirezione
                    if (altra != null) {
                        IconButton(
                            onClick = { direzione = altra },
                            modifier = Modifier
                                .semantics { contentDescription = TestiPartenze.CAMBIA_DIREZIONE }
                                .testTag("partenze-direzione"),
                        ) {
                            Text("⇄", color = Testo, style = MaterialTheme.typography.titleLarge, modifier = Modifier.clearAndSetSemantics { })
                        }
                    }
                },
            )
        },
    ) { margini ->
        LazyColumn(
            Modifier
                .padding(margini)
                .fillMaxSize()
                .testTag("partenze"),
        ) {
            item {
                FlowRow(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val colori = FilterChipDefaults.filterChipColors(selectedContainerColor = Oro, selectedLabelColor = Inchiostro)
                    FilterChip(selected = !domani, onClick = { domani = false }, label = { Text(TestiPartenze.OGGI) }, colors = colori)
                    FilterChip(selected = domani, onClick = { domani = true }, label = { Text(TestiPartenze.DOMANI) }, colors = colori)
                }
            }
            if (s == null) {
                item {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(color = Accento, modifier = Modifier.size(22.dp), strokeWidth = 3.dp)
                        Text(TestiPartenze.CARICO, color = Secondario, modifier = Modifier.padding(start = 12.dp))
                    }
                }
            } else {
                item {
                    Column16 {
                        Text(s.giorno, fontWeight = FontWeight.Bold, color = Testo)
                        s.riepilogo?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Secondario) }
                    }
                }
                s.messaggio?.let { m ->
                    item {
                        Column16 {
                            Text(m, color = Accento)
                            if (s.riprova) TextButton(onClick = { tentativo++ }) { Text(tx("Riprova"), color = Accento) }
                        }
                    }
                }
                items(s.ore) { ora ->
                    RigaOra(ora)
                    HorizontalDivider(color = Divisore)
                }
                item {
                    Text(
                        s.nota,
                        style = MaterialTheme.typography.bodySmall,
                        color = Secondario,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun Column16(contenuto: @Composable () -> Unit) {
    androidx.compose.foundation.layout.Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) { contenuto() }
}

/** Un'ora della tabella: l'ora a sinistra, i minuti accanto (passati in grigio, il prossimo in evidenza). */
@Composable
private fun RigaOra(ora: OraPartenze) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clearAndSetSemantics { contentDescription = ora.perVoce },
        verticalAlignment = Alignment.Top,
    ) {
        Text(ora.ora, fontWeight = FontWeight.Bold, color = Testo, style = MaterialTheme.typography.titleMedium, modifier = Modifier.width(44.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            ora.minuti.forEach { m ->
                Text(
                    m.minuti,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = if (m.prossima) FontWeight.Bold else FontWeight.Normal,
                    color = when {
                        m.prossima -> Inchiostro
                        m.passata -> Secondario
                        else -> Testo
                    },
                    modifier = if (m.prossima) {
                        Modifier
                            .background(Oro, RoundedCornerShape(6.dp))
                            .padding(horizontal = 6.dp)
                            .testTag("prossima-partenza")
                    } else {
                        Modifier.padding(horizontal = 6.dp)
                    },
                )
            }
        }
    }
}
