package it.palinaroma.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import it.palinaroma.dati.Archivio
import it.palinaroma.dati.MotoreSettimana
import it.palinaroma.dati.RiepilogoSettimana
import it.palinaroma.dati.SceltaPulsanti
import it.palinaroma.dati.TastiHome
import it.palinaroma.dati.TestiBuongiorno
import it.palinaroma.dati.TestiPulsantiHome
import it.palinaroma.dati.TestiSettimana
import it.palinaroma.dati.VoceSettimana
import it.palinaroma.dati.nomeGiornoSettimana
import it.palinaroma.dati.tx
import it.palinaroma.sfondo.Sveglie
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/* "La tua settimana" (la schermata e le sue scelte) e quali pulsanti stanno in Home. */

private val SEGNI_SETTIMANA = mapOf("sciopero" to "✊", "chiusura" to "⛔️", "avviso" to "🚧", "festivo" to "📅", "blocco" to "🚗")

@Composable
fun SettimanaSchermo(indietro: () -> Unit, apri: (String) -> Unit, scegli: () -> Unit) {
    val scelta by Archivio.settimana.collectAsStateWithLifecycle()
    var giro by remember { mutableIntStateOf(0) }
    var riepilogo by remember { mutableStateOf<RiepilogoSettimana?>(null) }
    LaunchedEffect(giro) {
        riepilogo = null
        withTimeoutOrNull(20_000) { Archivio.pronto.first { it } }
        riepilogo = try {
            withContext(Dispatchers.IO) {
                MotoreSettimana().riepilogo(Archivio.orario.value, Archivio.sceltaAvvisi.value, Archivio.leMieLinee(), Archivio.lineeSpesso(), System.currentTimeMillis())
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            RiepilogoSettimana("", emptyList(), TestiSettimana.SENZA_RETE, null, letto = false)
        }
    }
    Scaffold(
        containerColor = Sfondo,
        topBar = {
            BarraSuperiore(
                titolo = TestiSettimana.TITOLO, sottotitolo = riepilogo?.periodo?.takeIf { it.isNotEmpty() }, indietro = indietro,
                azioni = { IconButton(onClick = { giro++ }) { Icon(Icons.Filled.Refresh, contentDescription = tx("Aggiorna")) } },
            )
        },
    ) { margini ->
        LazyColumn(Modifier.padding(margini).fillMaxSize().testTag("schermo-settimana")) {
            val r = riepilogo
            if (r == null) {
                item { LinearProgressIndicator(Modifier.fillMaxWidth(), color = Oro, trackColor = Divisore) }
                return@LazyColumn
            }
            r.messaggio?.let { m -> item(key = "messaggio") { Text(m, Modifier.padding(16.dp).testTag("settimana-messaggio")) } }
            r.giorni.forEachIndexed { i, g ->
                item(key = "giorno-$i") { Intestazione(g.titolo) }
                items(g.voci) { v -> RigaSettimana(v, apri) }
            }
            r.suggerimento?.let { s -> item(key = "suggerimento") { Text(s, color = Secondario, modifier = Modifier.padding(16.dp)) } }
            item(key = "nota") { Text(TestiSettimana.NOTA, style = MaterialTheme.typography.bodySmall, color = Secondario, modifier = Modifier.padding(16.dp)) }
            if (!scelta.attivo) item(key = "scegli") {
                TextButton(onClick = scegli, modifier = Modifier.padding(horizontal = 8.dp).testTag("settimana-scegli")) { Text(TestiSettimana.AVVISAMI, color = Accento, fontWeight = FontWeight.Bold) }
            }
        }
    }
}

@Composable
private fun RigaSettimana(v: VoceSettimana, apri: (String) -> Unit) {
    // lo sciopero si legge qui: non c'e' un'altra schermata
    val dove = v.apri.takeIf { it.startsWith("linea:") || it == "ztl" }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).then(if (dove != null) Modifier.clickable { apri(dove) } else Modifier)
            .semantics(mergeDescendants = true) { contentDescription = v.perVoce }.padding(horizontal = 16.dp, vertical = 8.dp).testTag("settimana-" + v.tipo),
    ) {
        Text(SEGNI_SETTIMANA[v.tipo].orEmpty(), Modifier.width(34.dp).clearAndSetSemantics { })
        Column(Modifier.weight(1f).clearAndSetSemantics { }) {
            Text(v.titolo, fontWeight = if (v.testo.isEmpty()) null else FontWeight.Bold)
            if (v.testo.isNotEmpty()) Text(v.testo, style = MaterialTheme.typography.bodyMedium, color = Secondario)
        }
    }
}

/** Nelle Impostazioni: accesa o spenta, in che giorno e a che ora. */
@Composable
fun SceltaSettimanaVista(apriSettimana: () -> Unit) {
    val context = LocalContext.current
    val s by Archivio.settimana.collectAsStateWithLifecycle()
    val chiediNotifiche = rememberChiediNotifiche()
    val ambito = rememberCoroutineScope()
    RigaInterruttore(TestiSettimana.TITOLO, TestiSettimana.SPIEGAZIONE, s.attivo, "settimana-attiva") { si ->
        if (si) chiediNotifiche()
        Archivio.impostaSettimana(s.copy(attivo = si))
    }
    Column(Modifier.padding(horizontal = 16.dp)) {
        if (s.attivo) {
            var menu by remember { mutableStateOf(false) }
            Box {
                RigaScelta(TestiSettimana.GIORNO, nomeGiornoSettimana(s.giorno), "settimana-giorno") { menu = true }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    (1..7).forEach { g ->
                        DropdownMenuItem(
                            text = { Text(nomeGiornoSettimana(g), fontWeight = if (g == s.giorno) FontWeight.Bold else FontWeight.Normal) },
                            onClick = {
                                menu = false
                                Archivio.impostaSettimana(s.copy(giorno = g))
                            },
                        )
                    }
                }
            }
            RigaCheOra(s.minuti, "settimana-ora", titolo = TestiSettimana.ORA) { Archivio.impostaSettimana(s.copy(minuti = it)) }
        }
        Row {
            TextButton(onClick = apriSettimana, modifier = Modifier.testTag("apri-settimana")) { Text(TestiSettimana.APRI, color = Accento) }
            if (s.attivo) {
                var preparo by remember { mutableStateOf(false) }
                var fallita by remember { mutableStateOf(false) }
                TextButton(
                    onClick = {
                        chiediNotifiche()
                        preparo = true
                        ambito.launch {
                            val n = Sveglie.preparaSettimana(System.currentTimeMillis())
                            if (n != null) Sveglie.mostraSettimana(context, n)
                            fallita = n == null
                            preparo = false
                        }
                    },
                    enabled = !preparo,
                    modifier = Modifier.testTag("prova-settimana"),
                ) { Text(if (preparo) "…" else if (fallita) TestiBuongiorno.NIENTE else TestiBuongiorno.PROVA, color = Accento) }
            }
        }
    }
}

/** Nelle Impostazioni: quali pulsanti stanno in Home e in che ordine. */
@Composable
fun SceltaPulsantiHome() {
    val s by Archivio.pulsanti.collectAsStateWithLifecycle()
    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp).testTag("pulsanti-home")) {
        Text(TestiPulsantiHome.TITOLO)
        Text(TestiPulsantiHome.SPIEGAZIONE, style = MaterialTheme.typography.bodySmall, color = Secondario, modifier = Modifier.padding(bottom = 6.dp))
        val voci = TastiHome.voci(s)
        voci.forEachIndexed { i, v ->
            if (i > 0 && !v.inHome && voci[i - 1].inHome) HorizontalDivider(color = Divisore, modifier = Modifier.padding(vertical = 4.dp))
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(v.titolo, Modifier.weight(1f), color = if (v.inHome) Testo else Secondario)
                if (v.inHome) {
                    IconButton(onClick = { Archivio.impostaPulsanti(TastiHome.sposta(s, v.codice, su = true)) }, enabled = !v.primo, modifier = Modifier.testTag("su-" + v.codice)) {
                        Icon(Icons.Filled.KeyboardArrowUp, contentDescription = TestiPulsantiHome.prima(v.titolo))
                    }
                    IconButton(onClick = { Archivio.impostaPulsanti(TastiHome.sposta(s, v.codice, su = false)) }, enabled = !v.ultimo) {
                        Icon(Icons.Filled.KeyboardArrowDown, contentDescription = TestiPulsantiHome.dopo(v.titolo))
                    }
                }
                Switch(
                    checked = v.inHome, onCheckedChange = { Archivio.impostaPulsanti(TastiHome.mostra(s, v.codice, it)) },
                    modifier = Modifier.semantics { contentDescription = v.titolo }.testTag("home-" + v.codice),
                )
            }
        }
        if (s != SceltaPulsanti()) TextButton(onClick = { Archivio.impostaPulsanti(SceltaPulsanti()) }) { Text(TestiPulsantiHome.DI_PARTENZA, color = Accento) }
    }
}
