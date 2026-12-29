package it.palinaroma.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import it.palinaroma.dati.Archivio
import it.palinaroma.dati.OrariNotifiche
import it.palinaroma.dati.MotoreZtl
import it.palinaroma.dati.Punto
import it.palinaroma.dati.SchedaZtl
import it.palinaroma.dati.SchermataZtl
import it.palinaroma.dati.TestiZtl
import it.palinaroma.dati.Ztl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.overlay.Polygon

/*
 * "ZTL e blocchi del traffico": quali ZTL sono attive adesso, dove sono, e la prossima
 * domenica ecologica. Gli orari e i testi vengono dal motore (Ztl.kt).
 */

private val ROSSO = Color(0xFFC62828)
private val VERDE = Color(0xFF2E7D32)

/** Il rosso e il verde dello stato, leggibili anche sul tema scuro. */
@Composable
private fun coloreZtl(attiva: Boolean): Color = if (LocalTavolozza.current === TavolozzaScura) {
    if (attiva) Color(0xFFEF9A9A) else Color(0xFF81C784)
} else {
    if (attiva) ROSSO else VERDE
}

@Composable
fun ZtlSchermo(indietro: () -> Unit) {
    val densita = LocalDensity.current.density
    val pagine = LocalUriHandler.current
    val seiQui = rememberSeiQui()
    val motore = remember { MotoreZtl() }
    var s by remember { mutableStateOf<SchermataZtl?>(null) }
    val qui = seiQui.posizione
    val chiave = qui?.let { Math.round(it.latitude * 2000) to Math.round(it.longitude * 2000) }
    val ciclo = LocalLifecycleOwner.current
    LaunchedEffect(chiave) {
        // l'ora passa: una ZTL si accende o si spegne mentre si guarda
        ciclo.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                s = withContext(Dispatchers.IO) { motore.schermata(qui?.latitude ?: Double.NaN, qui?.longitude ?: Double.NaN, System.currentTimeMillis()) }
                delay(60_000)
            }
        }
    }
    // senza un browser (profili di lavoro, telefoni aziendali) non deve chiudersi l'app
    val apriPagina: (String) -> Unit = { u -> runCatching { pagine.openUri(u) } }
    val avviso by Archivio.avvisoBlocco.collectAsStateWithLifecycle()
    val chiediNotifiche = rememberChiediNotifiche()
    Scaffold(topBar = { BarraSuperiore(TestiZtl.TITOLO, indietro = indietro) }) { margini ->
        LazyColumn(
            Modifier.padding(margini).fillMaxSize().testTag("schermo-ztl"),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val v = s
            if (v == null) {
                item { LinearProgressIndicator(color = Accento, trackColor = AccentoFondo, modifier = Modifier.fillMaxWidth()) }
                return@LazyColumn
            }
            v.qui?.let { q -> item(key = "qui") { Text(q, fontWeight = FontWeight.Medium, modifier = Modifier.testTag("qui-ztl")) } }
            if (v.bloccoVicino) item(key = "blocco") { SchedaBlocco(v, true) { apriPagina(it) } }
            v.smog?.let { t -> item(key = "smog") { RiquadroZtl(t, null, true, v.smogUrl?.let { u -> { apriPagina(u) } }) } }
            v.straordinario?.let { t -> item(key = "straordinario") { RiquadroZtl(t, null, true, null) } }
            item(key = "mappa") {
                Box(Modifier.fillMaxWidth().height(260.dp).testTag("mappa-ztl")) {
                    MappaServizi(Punto(41.8955, 12.4830), 13.6, seiQui, chiave = v.contorni.map { it.attiva } to densita, modifier = Modifier.fillMaxSize()) { mappa ->
                        v.contorni.map { c ->
                            val colore = if (c.attiva) ROSSO else VERDE
                            Polygon(mappa).apply {
                                points = c.punti.map { GeoPoint(it.lat, it.lon) }
                                fillPaint.color = colore.copy(alpha = if (c.attiva) 0.28f else 0.10f).toArgb()
                                outlinePaint.color = colore.toArgb()
                                outlinePaint.strokeWidth = 2 * densita
                                setOnClickListener { _, _, _ -> false }
                            }
                        }
                    }
                    ComandiSeiQui(seiQui)
                }
            }
            items(v.schede, key = { it.codice }) { z -> RigaZtl(z) }
            item(key = "nota") { Text(TestiZtl.NOTA, style = MaterialTheme.typography.bodySmall, color = Secondario) }
            item(key = "verde") { RiquadroZtl("Fascia Verde", v.fasciaVerde, false, { apriPagina(Ztl.PAGINA_FASCIA_VERDE) }) }
            if (!v.bloccoVicino && v.bloccoTitolo != null) item(key = "blocco") { SchedaBlocco(v, false) { apriPagina(it) } }
            item(key = "avviso") {
                Card(colors = CardDefaults.cardColors(containerColor = Superficie), modifier = Modifier.fillMaxWidth()) {
                    RigaInterruttore(TestiZtl.SERA_PRIMA, TestiZtl.SERA_PRIMA_NOTA, avviso, "avviso-blocco") { si ->
                        if (si) chiediNotifiche()
                        Archivio.impostaAvvisoBlocco(si)
                    }
                    if (avviso) RigaOraNotifica(OrariNotifiche.BLOCCO, Modifier.padding(start = 16.dp, end = 8.dp))
                }
            }
            item(key = "fonte") {
                Column {
                    Text(v.fonte, style = MaterialTheme.typography.bodySmall, color = Secondario)
                    TextButton(onClick = { apriPagina(Ztl.PAGINA) }) { Text(TestiZtl.PAGINA, color = Accento) }
                }
            }
        }
    }
}

@Composable
private fun SchedaBlocco(v: SchermataZtl, vicino: Boolean, apri: (String) -> Unit) {
    RiquadroZtl(v.bloccoTitolo.orEmpty(), v.bloccoTesto, vicino, v.bloccoUrl?.let { u -> { apri(u) } }, TestiZtl.DETTAGLI)
}

@Composable
private fun RiquadroZtl(titolo: String, testo: String?, evidenza: Boolean, apri: (() -> Unit)?, pulsante: String = TestiZtl.PAGINA) {
    Card(
        colors = CardDefaults.cardColors(containerColor = if (evidenza) AccentoFondo else Superficie),
        border = BorderStroke(1.dp, if (evidenza) Accento else Bordo),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(titolo, fontWeight = FontWeight.Bold)
            if (testo != null) Text(testo, style = MaterialTheme.typography.bodyMedium)
            if (apri != null) TextButton(onClick = apri) { Text(pulsante, color = Accento) }
        }
    }
}

@Composable
private fun RigaZtl(z: SchedaZtl) {
    val colore = coloreZtl(z.attiva)
    Card(
        colors = CardDefaults.cardColors(containerColor = Superficie),
        border = BorderStroke(if (z.dentro) 2.dp else 1.dp, if (z.dentro) Accento else Bordo),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth().testTag("ztl-" + z.codice),
    ) {
        Column(Modifier.padding(12.dp).semantics(mergeDescendants = true) { contentDescription = z.perVoce }, verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(12.dp).background(colore, CircleShape))
                Text(z.nome, fontWeight = FontWeight.Bold)
            }
            Text(z.stato, color = colore, fontWeight = FontWeight.Bold)
            z.orari.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
            Text(z.chi, style = MaterialTheme.typography.bodySmall, color = Secondario)
        }
    }
}
