package it.palinaroma.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import it.palinaroma.dati.Archivio
import it.palinaroma.dati.EsitoAuto
import it.palinaroma.dati.Luogo
import it.palinaroma.dati.TestiAuto
import it.palinaroma.dati.ViaggioAuto
import it.palinaroma.dati.autoPiuMetro
import it.palinaroma.dati.luogoParcheggio
import it.palinaroma.dati.tx
import kotlinx.coroutines.launch

/*
 * Auto piu' metro: in macchina fino a un parcheggio di scambio, poi coi mezzi. Parte dai
 * posti e dall'ora scelti nei tragitti; per la strada in auto apre il navigatore del telefono.
 */

/** La ricerca, che resta tornando indietro dal tragitto dopo il parcheggio. */
object SceltaAuto {
    var da by mutableStateOf<Luogo?>(null)
        private set
    var a by mutableStateOf<Luogo?>(null)
        private set
    private var quando: Quando = Quando.Adesso
    var esito by mutableStateOf<EsitoAuto?>(null)
        private set
    private var ricerca = 0

    /** Dai tragitti: gli stessi posti e la stessa ora. */
    fun apri() {
        da = StatoTragitto.da
        a = StatoTragitto.a
        quando = StatoTragitto.quando
        esito = null
    }

    suspend fun cerca(context: Context) {
        val questa = ++ricerca
        esito = null
        val dal = da?.let { StatoTragitto.risolvi(context, it) }
        val al = a?.let { StatoTragitto.risolvi(context, it) }
        val trovato = if (dal == null || al == null) {
            EsitoAuto(emptyList(), null, tx("Posizione non disponibile: attiva la localizzazione e riprova."))
        } else {
            val q = quando
            autoPiuMetro(dal, al, (q as? Quando.Partenza)?.istante ?: (q as? Quando.Arrivo)?.istante, q is Quando.Arrivo, Archivio.orario.value)
        }
        if (questa == ricerca) esito = trovato
    }

    /** I tragitti dal parcheggio, all'ora in cui ci si arriva. */
    fun dalParcheggio(v: ViaggioAuto) {
        StatoTragitto.da = luogoParcheggio(v.parcheggio)
        StatoTragitto.a = a
        StatoTragitto.sosta = null
        StatoTragitto.quando = if (v.partenzaMezzi > System.currentTimeMillis()) Quando.Partenza(v.partenzaMezzi) else Quando.Adesso
    }

    /** Tornando qui, i tragitti riprendono i posti scelti all'inizio. */
    fun rimetti() {
        if (da == null || a == null) return
        StatoTragitto.da = da
        StatoTragitto.a = a
        StatoTragitto.quando = quando
    }
}

/** Il navigatore del telefono fino al parcheggio: Google Maps se c'e', se no quello che si ha. */
private fun naviga(context: Context, v: ViaggioAuto) {
    val punto = "${v.lat},${v.lon}"
    val google = Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=$punto&mode=d")).setPackage("com.google.android.apps.maps")
    if (runCatching { context.startActivity(google) }.isSuccess) return
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:$punto?q=$punto(" + Uri.encode(v.parcheggio.nome) + ")"))) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AutoMetroSchermo(indietro: () -> Unit, apriTragitto: () -> Unit) {
    val context = LocalContext.current
    val ambito = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        SceltaAuto.rimetti()
        if (SceltaAuto.esito == null) SceltaAuto.cerca(context)
    }
    val esito = SceltaAuto.esito
    Scaffold(
        topBar = {
            val posti = listOfNotNull(SceltaAuto.da?.nome, SceltaAuto.a?.nome).joinToString(" → ")
            BarraSuperiore(TestiAuto.TITOLO, sottotitolo = posti, indietro = indietro)
        },
    ) { margini ->
        LazyColumn(
            Modifier.padding(margini).fillMaxSize().testTag("schermo-auto"),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item { Text(TestiAuto.SPIEGAZIONE, color = Secondario, modifier = Modifier.padding(horizontal = 4.dp)) }
            if (esito == null) {
                item { LinearProgressIndicator(color = Accento, trackColor = AccentoFondo, modifier = Modifier.fillMaxWidth()) }
                return@LazyColumn
            }
            esito.messaggio?.let { m ->
                item {
                    Avviso(m) { TextButton(onClick = { ambito.launch { SceltaAuto.cerca(context) } }) { Text(tx("Riprova"), color = Accento) } }
                }
            }
            items(esito.avvisi) { a ->
                Card(colors = CardDefaults.cardColors(containerColor = AccentoFondo), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().testTag("avviso-auto")) {
                    Text(a, Modifier.padding(12.dp))
                }
            }
            if (esito.meglioSenza) esito.soloMezzi?.let { t -> item(key = "senza") { Text(t, fontWeight = FontWeight.Bold, color = Testo, modifier = Modifier.padding(horizontal = 4.dp).testTag("solo-mezzi")) } }
            items(esito.viaggi, key = { it.parcheggio.nome }) { v ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = Superficie),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().testTag("viaggio-auto"),
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Column(Modifier.semantics(mergeDescendants = true) { contentDescription = v.perVoce }, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(v.titolo, fontWeight = FontWeight.Bold)
                            Text(v.quando, color = Accento, fontWeight = FontWeight.Bold)
                            Text(v.testo)
                            if (v.posti.isNotEmpty()) Text(v.posti, style = MaterialTheme.typography.bodySmall, color = Secondario)
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(onClick = { naviga(context, v) }) { Text(TestiAuto.NAVIGA, color = Accento) }
                            TextButton(onClick = {
                                SceltaAuto.dalParcheggio(v)
                                apriTragitto()
                            }) { Text(TestiAuto.MEZZI, color = Accento) }
                        }
                    }
                }
            }
            if (!esito.meglioSenza) esito.soloMezzi?.let { t -> item { Text(t, color = Testo, modifier = Modifier.padding(horizontal = 4.dp).testTag("solo-mezzi")) } }
            item { Text(TestiAuto.NOTA, style = MaterialTheme.typography.bodySmall, color = Secondario, modifier = Modifier.padding(horizontal = 4.dp)) }
        }
    }
}
