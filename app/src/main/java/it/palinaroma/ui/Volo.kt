package it.palinaroma.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import it.palinaroma.dati.Archivio
import it.palinaroma.dati.EsitoVolo
import it.palinaroma.dati.Luogo
import it.palinaroma.dati.Punto
import it.palinaroma.dati.TestiVolo
import it.palinaroma.dati.TipoLuogo
import it.palinaroma.dati.Volo
import it.palinaroma.dati.aeroporti
import it.palinaroma.dati.OrariNotifiche
import it.palinaroma.dati.marginiVolo
import it.palinaroma.dati.modiVolo
import it.palinaroma.dati.posizioneAttuale
import it.palinaroma.dati.testoGiorno
import it.palinaroma.dati.testoMargine
import it.palinaroma.dati.tx
import it.palinaroma.dati.voloNuovo
import it.palinaroma.sfondo.Sveglie
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/* "Ho un volo": quando uscire per Fiumicino o Ciampino. I calcoli e i testi sono nel motore. */

/** Il volo che si sta guardando: quello salvato, o uno nuovo. */
object SceltaVolo {
    var volo by mutableStateOf<Volo?>(null)
    var esito by mutableStateOf<EsitoVolo?>(null)
    /** Per quale volo e' [esito], e da quando: tornando sulla schermata non si ricalcola. */
    internal var calcolato: Pair<Volo, Long>? = null

    fun apri() {
        val salvato = Archivio.volo.value?.takeIf { it.decollo > System.currentTimeMillis() }
        if (volo == null || (salvato != null && volo != salvato)) volo = salvato ?: voloNuovo(System.currentTimeMillis())
    }

    fun parti(luogo: Luogo) {
        volo = volo?.copy(da = luogo)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VoloSchermo(indietro: () -> Unit, scegliLuogo: (String) -> Unit, apriTragitto: () -> Unit) {
    val context = LocalContext.current
    val ambito = rememberCoroutineScope()
    val chiediNotifiche = rememberChiediNotifiche()
    val salvato by Archivio.volo.collectAsStateWithLifecycle()
    val permesso by rememberPermessoPosizione()
    var giorno by remember { mutableStateOf(false) }
    var oraScelta by remember { mutableStateOf(false) }
    remember { if (SceltaVolo.volo == null) SceltaVolo.apri() }
    val v = SceltaVolo.volo ?: return
    fun cambia(nuovo: Volo) {
        SceltaVolo.volo = nuovo
    }
    LaunchedEffect(v, permesso) {
        val adesso = System.currentTimeMillis()
        SceltaVolo.calcolato?.let { (quale, quando) -> if (quale == v && SceltaVolo.esito != null && adesso - quando in 0 until 2 * 60_000L) return@LaunchedEffect }
        SceltaVolo.esito = null
        delay(400)
        val qui = if (v.da.tipo == TipoLuogo.POSIZIONE && permesso) posizioneAttuale(context)?.let { Punto(it.latitude, it.longitude) } else null
        val trovato = modiVolo(v, qui, Archivio.orario.value)
        SceltaVolo.esito = trovato
        // un errore si riprova tornando qui
        SceltaVolo.calcolato = if (trovato.modi.isEmpty()) null else v to adesso
    }
    if (giorno) DialogoGiorno(v.decollo, chiudi = { giorno = false }) { utc -> cambia(v.copy(decollo = conGiorno(v.decollo, utc))) }
    if (oraScelta) DialogoOra(TestiVolo.DECOLLO, v.decollo, chiudi = { oraScelta = false }) { h, m -> cambia(v.copy(decollo = conOra(v.decollo, h, m))) }

    Scaffold(topBar = { BarraSuperiore(TestiVolo.TITOLO, indietro = indietro) }) { margini ->
        LazyColumn(
            Modifier.padding(margini).fillMaxSize().testTag("schermo-volo"),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item { Text(TestiVolo.SPIEGAZIONE, color = Secondario, modifier = Modifier.padding(horizontal = 4.dp)) }
            item {
                val colori = FilterChipDefaults.filterChipColors(selectedContainerColor = Oro, selectedLabelColor = Inchiostro, containerColor = Superficie)
                Card(colors = CardDefaults.cardColors(containerColor = Superficie), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                    CampoLuogo(tx("Da§partenza"), v.da, tx("Scegli la partenza"), partenza = true) { scegliLuogo("volo") }
                    Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            aeroporti().forEach { a ->
                                FilterChip(selected = v.aeroporto == a.codice, onClick = { cambia(v.copy(aeroporto = a.codice)) }, label = { Text(a.nome) }, colors = colori, modifier = Modifier.testTag("aeroporto-" + a.codice))
                            }
                        }
                        Text(TestiVolo.DECOLLO, style = MaterialTheme.typography.labelMedium, color = Secondario)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { giorno = true }, modifier = Modifier.testTag("giorno-volo")) { Text(testoGiorno(v.decollo, System.currentTimeMillis()), color = Accento, fontWeight = FontWeight.Bold) }
                            OutlinedButton(onClick = { oraScelta = true }, modifier = Modifier.testTag("ora-volo")) { Text(ora(v.decollo), color = Accento, fontWeight = FontWeight.Bold) }
                        }
                        Text(TestiVolo.MARGINE, style = MaterialTheme.typography.labelMedium, color = Secondario)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            marginiVolo().forEach { m ->
                                FilterChip(selected = v.margine == m, onClick = { cambia(v.copy(margine = m)) }, label = { Text(testoMargine(m)) }, colors = colori)
                            }
                        }
                        Text(TestiVolo.MARGINE_NOTA, style = MaterialTheme.typography.bodySmall, color = Secondario)
                        RigaAnticipoNotifica(OrariNotifiche.VOLO, titolo = TestiVolo.SALVA)
                    }
                }
            }
            val esito = SceltaVolo.esito
            if (esito == null) {
                item { LinearProgressIndicator(color = Accento, trackColor = AccentoFondo, modifier = Modifier.fillMaxWidth()) }
                return@LazyColumn
            }
            esito.messaggio?.let { m -> item { Avviso(m) } }
            if (esito.modi.isNotEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (salvato == v) {
                            Text(TestiVolo.SALVATO, fontWeight = FontWeight.Medium, modifier = Modifier.padding(horizontal = 4.dp))
                            TextButton(onClick = { Archivio.salvaVolo(null) }, modifier = Modifier.testTag("togli-volo")) { Text(TestiVolo.TOGLI, color = Secondario) }
                        } else {
                            Button(
                                onClick = {
                                    chiediNotifiche()
                                    Archivio.salvaVolo(v)
                                    ambito.launch { seRiesce { Sveglie.leggiVolo(context.applicationContext, subito = true) } }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = Oro, contentColor = Inchiostro),
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("salva-volo"),
                            ) { Text(TestiVolo.SALVA, fontWeight = FontWeight.Bold) }
                        }
                    }
                }
            } else if (salvato != null) {
                item { TextButton(onClick = { Archivio.salvaVolo(null) }) { Text(TestiVolo.TOGLI, color = Secondario) } }
            }
            items(esito.modi, key = { it.nome }) { m ->
                Card(
                    onClick = {
                        StatoTragitto.da = v.da
                        StatoTragitto.a = v.dove.luogo
                        StatoTragitto.sosta = null
                        StatoTragitto.quando = Quando.Arrivo(v.entro)
                        apriTragitto()
                    },
                    colors = CardDefaults.cardColors(containerColor = Superficie),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().testTag("modo-volo"),
                ) {
                    Column(Modifier.padding(14.dp).semantics(mergeDescendants = true) { contentDescription = m.perVoce }, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(m.esci, color = Accento, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                        Text(m.nome, fontWeight = FontWeight.Bold)
                        Text(m.testo)
                        if (m.prima.isNotEmpty()) Text(m.prima, style = MaterialTheme.typography.bodySmall, color = Secondario)
                    }
                }
            }
            if (esito.modi.isNotEmpty()) item { Attribuzione() }
        }
    }
}
