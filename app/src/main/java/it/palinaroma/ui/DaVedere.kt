package it.palinaroma.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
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
import it.palinaroma.dati.DaVedere
import it.palinaroma.dati.EsitoQuandoPartire
import it.palinaroma.dati.FermataComoda
import it.palinaroma.dati.Luogo
import it.palinaroma.dati.LuogoDaVedere
import it.palinaroma.dati.OpzioniTragitti
import it.palinaroma.dati.PartenzaPossibile
import it.palinaroma.dati.TestiDaVedere
import it.palinaroma.dati.TestiQuandoPartire
import it.palinaroma.dati.lineeEvitateAttive
import it.palinaroma.dati.quandoPartire
import it.palinaroma.dati.tx
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/*
 * "Roma da vedere": i luoghi piu' visitati con la fermata comoda, e "Prima o dopo?" tra i risultati di un
 * tragitto. Testi e calcoli sono nel motore.
 */

@Composable
fun DaVedereSchermo(indietro: () -> Unit, apriFermata: (String) -> Unit, portami: (Luogo) -> Unit) {
    var tipo by rememberSaveable { mutableStateOf("") }
    val orario by Archivio.orario.collectAsStateWithLifecycle()
    // dall'ultima posizione nota: qui non serve chiederla
    val qui = remember { Archivio.posizioneRicordata(6 * 3600_000L) }
    val luoghi = remember(tipo) { DaVedere.elenco(tipo.ifEmpty { null }, qui) }
    val fermate by produceState(emptyMap<String, FermataComoda>(), orario) {
        val o = orario ?: return@produceState
        value = withContext(Dispatchers.IO) { DaVedere.luoghi().mapNotNull { l -> runCatching { DaVedere.fermataComoda(o, l) }.getOrNull()?.let { l.id to it } }.toMap() }
    }
    Scaffold(topBar = { BarraSuperiore(TestiDaVedere.TITOLO, indietro = indietro) }) { margini ->
        Column(Modifier.padding(margini).fillMaxSize()) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                (listOf("" to TestiDaVedere.TUTTI) + DaVedere.TIPI.map { it to TestiDaVedere.tipo(it) }).forEach { (t, nome) ->
                    FilterChip(
                        selected = tipo == t, onClick = { tipo = t }, label = { Text(nome) },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Oro, selectedLabelColor = Inchiostro, containerColor = Superficie),
                        modifier = Modifier.testTag("tipo-$t"),
                    )
                }
            }
            LazyColumn(Modifier.fillMaxSize().testTag("da-vedere"), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item { Text(TestiDaVedere.SPIEGAZIONE, style = MaterialTheme.typography.bodySmall, color = Secondario) }
                items(luoghi, key = { it.id }) { l -> SchedaLuogo(l, fermate[l.id], apriFermata) { portami(l.luogo()) } }
                item { Text(TestiDaVedere.FONTE, style = MaterialTheme.typography.bodySmall, color = Secondario) }
            }
        }
    }
}

@Composable
private fun SchedaLuogo(l: LuogoDaVedere, f: FermataComoda?, apriFermata: (String) -> Unit, portami: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Superficie), border = BorderStroke(1.dp, Bordo), shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth().testTag("luogo-" + l.id),
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(l.nome, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
            Text(l.testo, style = MaterialTheme.typography.bodyMedium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (f != null) {
                    Column(Modifier.weight(1f).heightIn(min = 48.dp).clickable { apriFermata(f.fermataId) }.padding(vertical = 4.dp)) {
                        Text(f.testo, color = Accento, fontWeight = FontWeight.SemiBold)
                        Text(f.aPiedi, style = MaterialTheme.typography.bodySmall, color = Secondario)
                    }
                } else {
                    Column(Modifier.weight(1f)) { }
                }
                TextButton(onClick = portami, modifier = Modifier.testTag("portami-" + l.id)) { Text(TestiDaVedere.PORTAMI, color = Accento, fontWeight = FontWeight.Bold) }
            }
        }
    }
}

/** Chiuso e' un pulsante; aperto, le partenze intorno con quanto dura il viaggio. Toccandone una si cerca a quell'ora. */
@Composable
fun PannelloQuandoPartire(da: Luogo?, a: Luogo?, istante: Long?, scegli: (Long) -> Unit) {
    val orario by Archivio.orario.collectAsStateWithLifecycle()
    var aperto by remember(da, a) { mutableStateOf(false) }
    var esito by remember(da, a, istante) { mutableStateOf<EsitoQuandoPartire?>(null) }
    val o = orario ?: return
    if (da == null || a == null || da.lat.isNaN() || a.lat.isNaN()) return
    if (!aperto) {
        TextButton(onClick = { aperto = true }, modifier = Modifier.testTag("prima-o-dopo")) { Text(TestiQuandoPartire.APRI, color = Accento) }
        return
    }
    LaunchedEffect(da, a, istante) {
        if (esito == null) esito = seRiesce { quandoPartire(o, da, a, istante, lineeEvitateAttive(OpzioniTragitti.lineeEvitate, System.currentTimeMillis())) } ?: EsitoQuandoPartire("", emptyList(), TestiQuandoPartire.NIENTE)
    }
    Card(colors = CardDefaults.cardColors(containerColor = Superficie), border = BorderStroke(1.dp, Bordo), shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().testTag("quando-partire")) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(TestiQuandoPartire.TITOLO, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                TextButton(onClick = { aperto = false }) { Text(tx("Chiudi"), color = Accento) }
            }
            val e = esito
            if (e == null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CircularProgressIndicator(color = Accento, strokeWidth = 3.dp, modifier = Modifier.heightIn(max = 22.dp))
                    Text(TestiQuandoPartire.CALCOLO, color = Secondario)
                }
            } else if (e.errore != null) {
                Text(e.errore!!, color = Secondario)
            } else {
                Text(e.risposta, fontWeight = FontWeight.SemiBold, color = Accento, modifier = Modifier.testTag("quando-risposta"))
                e.partenze.forEach { RigaPartenza(it) { scegli(it.parte) } }
                Text(TestiQuandoPartire.FONTE, style = MaterialTheme.typography.bodySmall, color = Secondario)
            }
        }
    }
}

@Composable
private fun RigaPartenza(p: PartenzaPossibile, scegli: () -> Unit) {
    Column(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClick = scegli).semantics(mergeDescendants = true) { contentDescription = p.perVoce }.padding(vertical = 4.dp).testTag("partenza-possibile")) {
        Row(Modifier.clearAndSetSemantics { }, verticalAlignment = Alignment.CenterVertically) {
            Text(p.ora, fontWeight = FontWeight.Bold, color = if (p.migliore) Accento else Testo)
            LinearProgressIndicator(
                progress = { p.quanto.toFloat() }, color = if (p.migliore) Oro else Porpora, trackColor = Divisore, drawStopIndicator = {},
                modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
            )
            Text(p.durata, fontWeight = if (p.migliore || p.scelta) FontWeight.Bold else null)
        }
        Text(p.nota, style = MaterialTheme.typography.bodySmall, color = Secondario, modifier = Modifier.clearAndSetSemantics { })
    }
}
