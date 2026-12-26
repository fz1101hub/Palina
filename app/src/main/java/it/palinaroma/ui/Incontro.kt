package it.palinaroma.ui

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import it.palinaroma.dati.Archivio
import it.palinaroma.dati.EsitoIncontro
import it.palinaroma.dati.Luogo
import it.palinaroma.dati.TestiIncontro
import it.palinaroma.dati.TipoLuogo
import it.palinaroma.dati.doveCiVediamo
import it.palinaroma.dati.giornoEOra
import it.palinaroma.dati.tx

/* "Dove ci vediamo": due partenze, e le fermate comode per tutti e due. Tutto nel telefono. */

object SceltaIncontro {
    var mio by mutableStateOf<Luogo?>(Luogo.posizione())
        private set
    var suo by mutableStateOf<Luogo?>(null)
        private set
    /** Quando si parte; null: adesso. */
    var istante by mutableStateOf<Long?>(null)
        private set
    var esito by mutableStateOf<EsitoIncontro?>(null)

    fun scegliMio(l: Luogo) {
        mio = l
        esito = null
    }

    fun scegliSuo(l: Luogo) {
        suo = l
        esito = null
    }

    fun scegliQuando(ms: Long?) {
        istante = ms
        esito = null
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun IncontroSchermo(indietro: () -> Unit, scegliLuogo: (String) -> Unit, apriTragitto: () -> Unit) {
    val context = LocalContext.current
    val orario by Archivio.orario.collectAsStateWithLifecycle()
    val permesso by rememberPermessoPosizione()
    val s = SceltaIncontro
    var scegliOra by remember { mutableStateOf(false) }
    LaunchedEffect(s.mio, s.suo, s.istante, orario, permesso) {
        val mio = s.mio ?: return@LaunchedEffect
        val suo = s.suo ?: return@LaunchedEffect
        val o = orario ?: return@LaunchedEffect
        if (s.esito?.posti?.isNotEmpty() == true) return@LaunchedEffect
        s.esito = null
        val risolto = if (mio.tipo == TipoLuogo.POSIZIONE && !permesso) mio else StatoTragitto.risolvi(context, mio) ?: mio
        s.esito = doveCiVediamo(o, risolto, suo, s.istante?.takeIf { it > System.currentTimeMillis() })
    }
    if (scegliOra) {
        DialogoOrario(false, s.istante ?: System.currentTimeMillis(), chiudi = { scegliOra = false }) { ms ->
            s.scegliQuando(ms)
            scegliOra = false
        }
    }
    Scaffold(topBar = { BarraSuperiore(TestiIncontro.TITOLO, indietro = indietro) }) { margini ->
        LazyColumn(
            Modifier.padding(margini).fillMaxSize().testTag("schermo-incontro"),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item { Text(TestiIncontro.SPIEGAZIONE, color = Secondario, modifier = Modifier.padding(horizontal = 4.dp)) }
            item {
                Card(colors = CardDefaults.cardColors(containerColor = Superficie), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                    CampoLuogo(TestiIncontro.TU, s.mio, tx("Scegli la partenza"), partenza = true) { scegliLuogo("incontro-mio") }
                    HorizontalDivider(color = Divisore, modifier = Modifier.padding(start = 44.dp))
                    CampoLuogo(TestiIncontro.ALTRO, s.suo, tx("Scegli la partenza"), partenza = false) { scegliLuogo("incontro-suo") }
                }
            }
            item {
                val colori = FilterChipDefaults.filterChipColors(selectedContainerColor = Oro, selectedLabelColor = Inchiostro, containerColor = Superficie)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = s.istante == null, onClick = { s.scegliQuando(null) }, label = { Text(tx("Adesso")) }, colors = colori)
                    FilterChip(
                        selected = s.istante != null,
                        onClick = { scegliOra = true },
                        label = { Text(s.istante?.let { tx("Parti {0}", giornoEOra(it)) } ?: tx("Parti alle…")) },
                        colors = colori,
                    )
                }
            }
            if (s.mio == null || s.suo == null) return@LazyColumn
            val esito = s.esito
            if (esito == null) {
                item { LinearProgressIndicator(color = Accento, trackColor = AccentoFondo, modifier = Modifier.fillMaxWidth()) }
                return@LazyColumn
            }
            esito.messaggio?.let { m -> item { Avviso(m) } }
            items(esito.posti, key = { it.nome + it.luogo.lat }) { p ->
                Card(colors = CardDefaults.cardColors(containerColor = Superficie), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().testTag("posto-incontro")) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(p.nome, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                        Text(p.testo)
                        Text(p.ora, color = Accento, fontWeight = FontWeight.Medium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(onClick = {
                                val invio = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, p.messaggio)
                                runCatching { context.startActivity(Intent.createChooser(invio, TestiIncontro.MANDA)) }
                            }) { Text(TestiIncontro.MANDA, color = Accento) }
                            TextButton(onClick = {
                                StatoTragitto.da = s.mio
                                StatoTragitto.a = p.luogo
                                StatoTragitto.sosta = null
                                StatoTragitto.quando = s.istante?.takeIf { it > System.currentTimeMillis() }?.let { Quando.Partenza(it) } ?: Quando.Adesso
                                apriTragitto()
                            }) { Text(TestiIncontro.TRAGITTO, color = Accento) }
                        }
                    }
                }
            }
        }
    }
}
