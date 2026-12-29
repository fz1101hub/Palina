package it.palinaroma.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import it.palinaroma.dati.Archivio
import it.palinaroma.dati.DettaglioCorsa
import it.palinaroma.dati.MioTreno
import it.palinaroma.dati.NotiziaTreno
import it.palinaroma.dati.PrezziAtac
import it.palinaroma.dati.RichiestaCorsa
import it.palinaroma.dati.StatoTreno
import it.palinaroma.dati.TestiConto
import it.palinaroma.dati.TestiMioTreno
import it.palinaroma.dati.VIAGGI_MASSIMI
import it.palinaroma.dati.conNotizia
import it.palinaroma.dati.contoAbbonamento
import it.palinaroma.dati.controllaTreno
import it.palinaroma.dati.mioTrenoDi
import it.palinaroma.dati.nuovoMioTreno
import it.palinaroma.dati.sottoMioTreno
import it.palinaroma.dati.titoloMioTreno
import it.palinaroma.dati.tx
import it.palinaroma.dati.viaggiProposti
import kotlinx.coroutines.delay

/*
 * "Il tuo treno" (dal dettaglio di un treno, in Home e nelle Impostazioni) e "Ti conviene
 * l'abbonamento?". Regole e testi sono nel motore, uguali sull'iPhone.
 */

/** Nel dettaglio di un treno: "Seguilo ogni giorno", o le sue scelte se lo si segue gia'. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun SeguiOgniGiorno(richiesta: RichiestaCorsa, d: DettaglioCorsa, nomeLinea: String, stazione: String) {
    val treni by Archivio.mieiTreni.collectAsStateWithLifecycle()
    val chiediNotifiche = rememberChiediNotifiche()
    val mio = mioTrenoDi(treni, richiesta)
    var aperto by remember { mutableStateOf(false) }
    // dall'ultima fermata non parte: seguirlo non avrebbe senso
    if (mio == null && (stazione.isEmpty() || d.qui == null || d.qui == d.fermate.lastIndex)) return
    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
        when {
            mio != null -> {
                TextButton(onClick = { aperto = true }, modifier = Modifier.testTag("mio-treno-scelte")) { Text("★ " + TestiMioTreno.SEGUITO + " · " + sottoMioTreno(mio), color = Accento) }
                if (aperto) AlertDialog(
                    onDismissRequest = { aperto = false },
                    title = { Text(titoloMioTreno(mio)) },
                    text = { Column(Modifier.semantics { testTagsAsResourceId = true }.verticalScroll(rememberScrollState())) { ScelteMioTreno(mio) } },
                    confirmButton = { TextButton(onClick = { aperto = false }) { Text(tx("Chiudi"), color = Accento) } },
                    containerColor = Superficie,
                )
            }
            treni.size >= MioTreno.MASSIMO -> Text(TestiMioTreno.TROPPI, style = MaterialTheme.typography.bodySmall, color = Secondario)
            else -> OutlinedButton(
                onClick = {
                    chiediNotifiche()
                    Archivio.salvaMioTreno(nuovoMioTreno(richiesta, stazione, nomeLinea, d.tratto.direzione))
                    aperto = true
                },
                modifier = Modifier.testTag("segui-treno"),
            ) { Text("☆ " + TestiMioTreno.SEGUI, color = Accento) }
        }
    }
}

/** Giorni, quanto prima, se dirlo sempre; "Non seguirlo piu'". */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ScelteMioTreno(t: MioTreno) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp).testTag("scelte-treno"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(TestiMioTreno.SPIEGAZIONE, style = MaterialTheme.typography.bodySmall, color = Secondario)
        Text(TestiMioTreno.GIORNI, fontWeight = FontWeight.Medium)
        RigaGiorni(t.giorni) { g, si -> Archivio.salvaMioTreno(t.copy(giorni = if (si) t.giorni + g else t.giorni - g)) }
        Text(TestiMioTreno.PRIMA, fontWeight = FontWeight.Medium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MioTreno.SCELTE_PRIMA.forEach { m ->
                FilterChip(
                    selected = t.prima == m, onClick = { Archivio.salvaMioTreno(t.copy(prima = m)) }, label = { Text("$m min") },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Oro, selectedLabelColor = Inchiostro),
                    modifier = Modifier.testTag("prima-$m"),
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(TestiMioTreno.SEMPRE, modifier = Modifier.weight(1f))
            Switch(checked = t.sempre, onCheckedChange = { Archivio.salvaMioTreno(t.copy(sempre = it)) }, modifier = Modifier.testTag("sempre").semantics { contentDescription = TestiMioTreno.SEMPRE })
        }
        TextButton(onClick = { Archivio.togliMioTreno(t.id) }, modifier = Modifier.testTag("togli-treno")) { Text(TestiMioTreno.TOGLI, color = Accento) }
    }
}

/** Nelle Impostazioni, tra le notifiche. */
@Composable
fun PannelloMieiTreni() {
    val treni by Archivio.mieiTreni.collectAsStateWithLifecycle()
    var aperto by rememberSaveable { mutableStateOf("") }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp).testTag("miei-treni"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(TestiMioTreno.TITOLO, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        if (treni.isEmpty()) Text(TestiMioTreno.NESSUNO, style = MaterialTheme.typography.bodySmall, color = Secondario)
        treni.forEach { t ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).heightIn(min = 48.dp).clickable { aperto = if (aperto == t.id) "" else t.id }.padding(vertical = 4.dp)) {
                    Text(titoloMioTreno(t))
                    Text(sottoMioTreno(t), style = MaterialTheme.typography.bodySmall, color = Secondario)
                }
                Switch(checked = t.attivo, onCheckedChange = { Archivio.salvaMioTreno(t.copy(attivo = it)) }, modifier = Modifier.semantics { contentDescription = titoloMioTreno(t) })
            }
            if (aperto == t.id) ScelteMioTreno(t)
        }
    }
}

/** In Home, da quando e' ora di guardarlo fino alla partenza: come va, aggiornato ogni minuto. */
@Composable
fun CartaMioTreno(t: MioTreno, parte: Long, modifier: Modifier = Modifier, apri: () -> Unit) {
    val orario by Archivio.orario.collectAsStateWithLifecycle()
    var notizia by remember(t.id, parte) { mutableStateOf<NotiziaTreno?>(null) }
    val ciclo = LocalLifecycleOwner.current
    LaunchedEffect(t, parte, orario) {
        val o = orario ?: return@LaunchedEffect
        ciclo.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                seRiesce { controllaTreno(o, t, parte) }?.let {
                    notizia = it
                    // il widget e l'orologio dicono la stessa cosa
                    if (it.stato != StatoTreno.NON_SO) Archivio.salvaVociTreno(conNotizia(Archivio.mieiTreni.value, Archivio.vociTreno(), it, System.currentTimeMillis()))
                }
                delay(60_000)
            }
        }
    }
    val n = notizia
    Card(
        onClick = apri,
        colors = CardDefaults.cardColors(containerColor = if (n?.problema == true) AccentoFondo else Superficie), border = BorderStroke(1.dp, if (n?.problema == true) Oro else Bordo), shape = RoundedCornerShape(16.dp),
        modifier = modifier.fillMaxWidth().testTag("carta-treno").semantics(mergeDescendants = true) { contentDescription = n?.perVoce ?: titoloMioTreno(t) },
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp).clearAndSetSemantics { }, verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text("★ " + titoloMioTreno(t), fontWeight = FontWeight.Bold)
            Text(n?.testo ?: tx("Controllo…"), color = if (n?.problema == true) Accento else Secondario, fontWeight = if (n?.problema == true) FontWeight.Bold else null)
        }
    }
}

// --- ti conviene l'abbonamento?

@Composable
fun ConvieneSchermo(indietro: () -> Unit) {
    val context = LocalContext.current
    val diario by Archivio.diario.collectAsStateWithLifecycle()
    val (proposti, daDiario) = remember(diario) { viaggiProposti(diario, System.currentTimeMillis()) }
    var viaggi by rememberSaveable { mutableIntStateOf(-1) }
    val quanti = if (viaggi < 0) proposti else viaggi
    val conto = remember(quanti) { contoAbbonamento(quanti) }
    Scaffold(topBar = { BarraSuperiore(TestiConto.TITOLO, indietro = indietro) }) { margini ->
        Column(Modifier.padding(margini).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp).testTag("schermo-conviene"), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Card(colors = CardDefaults.cardColors(containerColor = Superficie), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(TestiConto.QUANTI, fontWeight = FontWeight.Bold)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        OutlinedButton(onClick = { viaggi = (quanti - 1).coerceAtLeast(0) }, modifier = Modifier.testTag("meno").semantics { contentDescription = tx("Meno") }) { Text("−", fontSize = 22.sp, color = Accento) }
                        Text(quanti.toString(), fontSize = 34.sp, fontWeight = FontWeight.Bold, modifier = Modifier.testTag("viaggi"))
                        OutlinedButton(onClick = { viaggi = (quanti + 1).coerceAtMost(VIAGGI_MASSIMI) }, modifier = Modifier.testTag("piu").semantics { contentDescription = tx("Di più") }) { Text("+", fontSize = 22.sp, color = Accento) }
                    }
                    Text(TestiConto.QUANTI_NOTA + if (viaggi < 0) " " + TestiConto.proposta(daDiario) else "", style = MaterialTheme.typography.bodySmall, color = Secondario)
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(conto.risposta, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Accento, modifier = Modifier.testTag("risposta-conto"))
                Text(conto.spiegazione)
            }
            Card(colors = CardDefaults.cardColors(containerColor = Superficie), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(TestiConto.AL_MESE, fontWeight = FontWeight.Bold)
                    conto.righe.forEach { r ->
                        Column(Modifier.semantics(mergeDescendants = true) { contentDescription = r.perVoce }) {
                            Row(Modifier.clearAndSetSemantics { }) {
                                Text(r.titolo, fontWeight = if (r.migliore) FontWeight.Bold else null, modifier = Modifier.weight(1f))
                                Text(r.prezzo, fontWeight = FontWeight.Bold, color = if (r.migliore) Accento else Testo)
                            }
                            LinearProgressIndicator(progress = { r.parte.toFloat() }, color = if (r.migliore) Oro else Porpora, trackColor = Divisore, drawStopIndicator = {}, modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp))
                            Text(r.nota, style = MaterialTheme.typography.bodySmall, color = Secondario, modifier = Modifier.clearAndSetSemantics { })
                        }
                    }
                }
            }
            Text(TestiConto.GIOVANI, style = MaterialTheme.typography.bodyMedium)
            Text(TestiConto.FONTE, style = MaterialTheme.typography.bodySmall, color = Secondario)
            TextButton(onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(PrezziAtac.SITO))) } }) { Text(TestiConto.SITO, color = Accento) }
        }
    }
}
