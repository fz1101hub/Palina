package it.palinaroma.orologio

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.foundation.lazy.ScalingLazyListScope
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import it.palinaroma.dati.TestiTreno
import it.palinaroma.dati.VistaTreno
import it.palinaroma.dati.VoceTreno
import it.palinaroma.dati.tx
import it.palinaroma.ponte.TestiCasaPolso
import it.palinaroma.ponte.ViaggioCasa
import kotlinx.coroutines.delay

/* "Il tuo treno" e "Portami a casa" al polso: i conti li fa il telefono (TrenoAdesso.kt e CasaPolso.kt nel motore). */

private val Verde = Color(0xFF81C784)
private val Rosso = Color(0xFFEF9A9A)

/** Se manca meno di cosi' il treno sta in cima, se no dopo le fermate. */
internal const val TRENO_IN_CIMA_MS = 3 * 3600_000L

/** Il prossimo treno seguito: toccandolo si vedono le sue fermate. */
@Composable
internal fun SchedaTreno(t: VistaTreno, apri: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().background(Color(0xFF1E1C1A), RoundedCornerShape(18.dp))
            .semantics(mergeDescendants = true) { contentDescription = TestiTreno.TITOLO + ". " + t.perVoce }
            .clickable(onClickLabel = tx("vedi i treni e le loro fermate"), onClick = apri)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Text((TestiTreno.TITOLO + " · " + t.giorno).uppercase(), color = OroOrologio, fontWeight = FontWeight.Bold, fontSize = 11.sp, letterSpacing = 1.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(t.titolo, color = Color.White, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
        Text(
            t.stato,
            color = when (t.codice) {
                "orario" -> Verde
                "ritardo" -> OroOrologio
                "problema" -> Rosso
                else -> GrigioOrologio
            },
            fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium,
        )
        if (t.testo.isNotEmpty()) Text(t.testo, color = GrigioOrologio, maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
    }
}

/** La voce che si vede adesso, per aprirne le fermate. */
internal fun voceAdesso(voci: List<VoceTreno>, adessoMs: Long): VoceTreno? = voci.filter { it.finoA > adessoMs }.minByOrNull { it.parte }

/** Il pulsante in cima all'elenco, quando sul telefono si e' scelta la casa. */
@Composable
internal fun PulsanteCasa(apri: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().heightIn(min = 44.dp).background(OroFondo, RoundedCornerShape(22.dp)).clickable(onClick = apri).padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) { Text("⌂ " + TestiCasaPolso.TITOLO, color = OroOrologio, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 2) }
}

/** I primi viaggi per casa, da dov'e' il telefono; toccandone uno il telefono guida e l'orologio vibra a ogni passo. */
@Composable
internal fun ContenutoCasa(apriViaggio: () -> Unit, schermo: @Composable (ScalingLazyListScope.() -> Unit) -> Unit) {
    val context = LocalContext.current
    val ricevuta by ArchivioOrologio.casa.collectAsStateWithLifecycle()
    val viaggio by ViaggioAlPolso.viaggio.collectAsStateWithLifecycle()
    var chiestaMs by remember { mutableLongStateOf(Long.MAX_VALUE) }
    var senzaRisposta by remember { mutableStateOf(false) }
    var tentativo by remember { mutableIntStateOf(0) }
    var scelto by remember { mutableIntStateOf(-1) }
    // il viaggio che c'era gia' prima di scegliere non conta
    var viaggioPrima by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(tentativo) {
        senzaRisposta = false
        chiestaMs = System.currentTimeMillis()
        if (ArchivioOrologio.richiediCasa(context)) delay(40_000)
        senzaRisposta = true
    }
    LaunchedEffect(viaggio?.inviatoMs, scelto) {
        if (scelto >= 0 && viaggio != null && viaggio?.inviatoMs != viaggioPrima) apriViaggio()
    }
    // il viaggio scelto non c'era piu': il telefono ne ha mandati di nuovi
    LaunchedEffect(ricevuta?.creato) { scelto = -1 }
    // la risposta a una richiesta di prima non dice dove sei adesso (gli orologi dei due possono differire di poco)
    val c = ricevuta?.takeIf { it.creato >= chiestaMs - 60_000 }
    schermo {
        item { Text(TestiCasaPolso.TITOLO, color = OroOrologio, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium) }
        val messaggio = when {
            c != null -> c.messaggio
            senzaRisposta -> TestiCasaPolso.NON_RISPONDE
            else -> TestiCasaPolso.CERCO
        }
        if (messaggio != null) item { Text(messaggio, color = GrigioOrologio, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall, modifier = Modifier.fillMaxWidth()) }
        c?.viaggi?.forEachIndexed { i, v ->
            item {
                SchedaViaggioCasa(v, inCorso = scelto == i) {
                    viaggioPrima = viaggio?.inviatoMs
                    scelto = i
                    ViaggioAlPolso.azione(context, "casa:$i")
                }
            }
        }
        if ((c == null && senzaRisposta) || (c != null && c.viaggi.isEmpty())) {
            item { Button(onClick = { tentativo++ }, modifier = Modifier.fillMaxWidth()) { Text(tx("Riprova"), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()) } }
        }
    }
}

@Composable
private fun SchedaViaggioCasa(v: ViaggioCasa, inCorso: Boolean, guidami: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().background(if (inCorso) OroFondo else Color(0xFF1E1C1A), RoundedCornerShape(18.dp))
            .semantics(mergeDescendants = true) { contentDescription = v.esci + ", " + v.arrivo + ". " + v.perVoce }
            .clickable(onClickLabel = TestiCasaPolso.GUIDAMI, onClick = guidami)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(v.esci, color = OroOrologio, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
        Text(v.arrivo, color = Color.White, style = MaterialTheme.typography.bodySmall)
        // al massimo quattro pezzi per riga: oltre, lo dice il testo sotto
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
            v.pezzi.take(4).forEach { p ->
                if (p.aPiedi) {
                    Text("🚶" + p.nome, color = GrigioOrologio, maxLines = 1, style = MaterialTheme.typography.bodySmall)
                } else {
                    Box(Modifier.background(Color(p.colore), RoundedCornerShape(6.dp)).padding(horizontal = 5.dp, vertical = 1.dp)) {
                        Text(p.nome, color = Color.White, fontWeight = FontWeight.Bold, maxLines = 1, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
        if (v.primo.isNotEmpty()) Text(v.primo, color = GrigioOrologio, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
        Text(if (inCorso) TestiCasaPolso.PARTITO else TestiCasaPolso.GUIDAMI + " ›", color = OroOrologio, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall)
    }
}
