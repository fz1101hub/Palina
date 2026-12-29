@file:OptIn(ExperimentalLayoutApi::class)

package it.palinaroma.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.palinaroma.dati.GiornoPagella
import it.palinaroma.dati.OraPagella
import it.palinaroma.dati.Pagella
import it.palinaroma.dati.PagellaLinea
import it.palinaroma.dati.TestiPagella
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/*
 * La pagella di una linea, nella sua schermata: chiusa e' una riga; aperta, i voti e il grafico
 * ora per ora. I conti sono del motore (Pagella.kt).
 */

/** Verde se quasi sempre in orario, oro a meta', rosso se di rado. */
@Composable
private fun coloreVoto(percento: Int): Color {
    val scuro = LocalTavolozza.current === TavolozzaScura
    return when {
        percento < 0 -> Divisore
        percento >= 75 -> if (scuro) Color(0xFF81C784) else Color(0xFF2E7D32)
        percento >= 50 -> Accento
        else -> if (scuro) Color(0xFFEF9A9A) else Color(0xFFC62828)
    }
}

@Composable
fun SchedaPagella(lineaId: String, nome: String, modifier: Modifier = Modifier) {
    var aperta by rememberSaveable(lineaId) { mutableStateOf(false) }
    Card(colors = CardDefaults.cardColors(containerColor = Superficie), shape = RoundedCornerShape(14.dp), modifier = modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable { aperta = !aperta }.testTag("pagella").padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(TestiPagella.TITOLO, fontWeight = FontWeight.Bold)
                Text(TestiPagella.APRI, style = MaterialTheme.typography.bodySmall, color = Secondario)
            }
            Icon(if (aperta) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown, contentDescription = null, tint = Accento)
        }
        if (aperta) PagellaAperta(lineaId, nome)
    }
}

private class Letta(val pagella: PagellaLinea?)

@Composable
private fun PagellaAperta(lineaId: String, nome: String) {
    // si scarica solo quando la si apre
    val letta by produceState<Letta?>(initialValue = null, lineaId) { value = Letta(withContext(Dispatchers.IO) { Pagella.linea(lineaId, nome) }) }
    val p = letta?.pagella
    Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (letta == null) {
            LinearProgressIndicator(color = Accento, trackColor = AccentoFondo, modifier = Modifier.fillMaxWidth())
            return@Column
        }
        if (p == null || p.giorni.isEmpty()) {
            Text(TestiPagella.NESSUNO, color = Secondario)
            return@Column
        }
        var quale by remember(p) { mutableIntStateOf(p.giorni.indexOfFirst { it.oggi }.coerceAtLeast(0)) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            p.giorni.forEachIndexed { i, g ->
                FilterChip(
                    selected = i == quale, onClick = { quale = i }, label = { Text(g.nome) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Oro, selectedLabelColor = Inchiostro),
                    modifier = Modifier.testTag("pagella-" + g.codice),
                )
            }
        }
        GiornoAperto(p.giorni[quale])
        if (p.postiInArrivo) Text(TestiPagella.IN_ARRIVO, style = MaterialTheme.typography.bodySmall, color = Secondario)
        Text(TestiPagella.LEGENDA + " " + p.fonte.replaceFirstChar { it.uppercase() } + ".", style = MaterialTheme.typography.labelSmall, color = Secondario)
    }
}

@Composable
private fun GiornoAperto(g: GiornoPagella) {
    var scelta by remember(g) { mutableStateOf(g.ore.firstOrNull { it.adesso }) }
    Row(Modifier.fillMaxWidth().testTag("voti"), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        if (g.puntualita > 0) Voto(g.puntualita, TestiPagella.PUNTUALITA)
        if (g.posti > 0) Voto(g.posti, TestiPagella.POSTI)
    }
    g.consiglio?.let { Text(it) }
    Colonne(TestiPagella.PUNTUALITA, g.ore, { it.puntuali }, scelta) { scelta = it }
    if (g.ore.any { it.posti >= 0 }) Colonne(TestiPagella.POSTI, g.ore, { it.posti }, scelta) { scelta = it }
    scelta?.let { o -> Text(o.perVoce, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, modifier = Modifier.testTag("ora-scelta")) }
}

@Composable
private fun Voto(voto: Int, etichetta: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.semantics(mergeDescendants = true) { contentDescription = "$etichetta: $voto/10" }) {
        Text("$voto", fontFamily = CarattereCifre, fontSize = 38.sp, fontWeight = FontWeight.Black, color = coloreVoto(voto * 10))
        Text(etichetta, style = MaterialTheme.typography.bodySmall)
    }
}

/** Le colonne, una per ora: si toccano per leggere i numeri. */
@Composable
private fun Colonne(titolo: String, ore: List<OraPagella>, valore: (OraPagella) -> Int, scelta: OraPagella?, scegli: (OraPagella) -> Unit) {
    Text(titolo, style = MaterialTheme.typography.labelMedium, color = Secondario)
    Row(Modifier.fillMaxWidth().height(84.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        ore.forEachIndexed { i, o ->
            val v = valore(o)
            Column(
                Modifier.weight(1f).fillMaxHeight().clickable { scegli(o) }
                    .then(if (o === scelta) Modifier.background(AccentoFondo, RoundedCornerShape(4.dp)) else Modifier)
                    .semantics(mergeDescendants = true) { contentDescription = o.perVoce },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 1.dp), contentAlignment = Alignment.BottomCenter) {
                    Box(Modifier.fillMaxWidth().fillMaxHeight(if (v < 0) 0.03f else (v / 100f).coerceIn(0.05f, 1f)).background(coloreVoto(v), RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp)))
                }
                // venti etichette non ci stanno: una ogni tre
                val conEtichetta = ore.size <= 8 || i % 3 == 0
                Text(if (conEtichetta) o.etichetta else "", fontSize = 10.sp, maxLines = 1, softWrap = false, fontWeight = if (o.adesso) FontWeight.Bold else FontWeight.Normal, color = if (o.adesso) Accento else Secondario)
            }
        }
    }
}
