package it.palinaroma.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import it.palinaroma.dati.Archivio
import it.palinaroma.dati.EsitoRaggio
import it.palinaroma.dati.Luogo
import it.palinaroma.dati.Punto
import it.palinaroma.dati.TestiRaggio
import it.palinaroma.dati.TipoLuogo
import it.palinaroma.dati.finDoveArrivo
import it.palinaroma.dati.giornoEOra
import it.palinaroma.dati.tx
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polygon

/*
 * "Fin dove arrivo": le zone dove si arriva in 15, 30 e 45 minuti. Il calcolo e' nel motore
 * (FinDove.kt), nel telefono e senza rete; la mappa sotto e' di OpenStreetMap.
 */

/** Da dove e quando: resta scelto passando alla ricerca di un luogo e tornando. */
object SceltaRaggio {
    var da by mutableStateOf<Luogo?>(Luogo.posizione())
    var istante by mutableStateOf<Long?>(null)
    var esito by mutableStateOf<EsitoRaggio?>(null)

    fun parti(l: Luogo) {
        da = l
        esito = null
    }

    fun quando(ms: Long?) {
        istante = ms
        esito = null
    }
}

/** Dalla fascia piu' vicina: porpora, oro, sabbia; gli stessi sull'iPhone. */
internal val COLORI_FASCE = mapOf(15 to Color(0xFF862633), 30 to Color(0xFFF2A900), 45 to Color(0xFFE3C27A))

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FinDoveSchermo(indietro: () -> Unit, scegliLuogo: (String) -> Unit, apriTragitto: () -> Unit) {
    val context = LocalContext.current
    val densita = LocalDensity.current.density
    val orario by Archivio.orario.collectAsStateWithLifecycle()
    val permesso by rememberPermessoPosizione()
    val s = SceltaRaggio
    var scegliOra by remember { mutableStateOf(false) }
    // da dove si parte davvero (la posizione di quando si e' calcolato)
    var partenza by remember { mutableStateOf<Luogo?>(null) }
    LaunchedEffect(s.da, s.istante, orario, permesso) {
        val da = s.da ?: return@LaunchedEffect
        val o = orario ?: return@LaunchedEffect
        val risolto = if (da.tipo == TipoLuogo.POSIZIONE && !permesso) da else StatoTragitto.risolvi(context, da) ?: da
        partenza = risolto
        if (s.esito?.fasce?.isNotEmpty() == true) return@LaunchedEffect
        s.esito = null
        s.esito = finDoveArrivo(o, risolto, s.istante?.takeIf { it > System.currentTimeMillis() })
    }
    if (scegliOra) {
        DialogoOrario(false, s.istante ?: System.currentTimeMillis(), chiudi = { scegliOra = false }) { ms ->
            s.quando(ms)
            scegliOra = false
        }
    }
    Scaffold(topBar = { BarraSuperiore(TestiRaggio.TITOLO, indietro = indietro) }) { margini ->
        LazyColumn(
            Modifier.padding(margini).fillMaxSize().testTag("schermo-raggio"),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "da") {
                Card(colors = CardDefaults.cardColors(containerColor = Superficie), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                    CampoLuogo(TestiRaggio.DA, s.da, tx("Scegli la partenza"), partenza = true) { scegliLuogo("raggio") }
                }
            }
            item(key = "quando") {
                val colori = FilterChipDefaults.filterChipColors(selectedContainerColor = Oro, selectedLabelColor = Inchiostro, containerColor = Superficie)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = s.istante == null, onClick = { s.quando(null) }, label = { Text(tx("Adesso")) }, colors = colori)
                    FilterChip(
                        selected = s.istante != null, onClick = { scegliOra = true },
                        label = { Text(s.istante?.let { tx("Parti {0}", giornoEOra(it)) } ?: tx("Parti alle…")) }, colors = colori,
                    )
                }
            }
            val esito = s.esito
            if (esito == null) {
                item(key = "attesa") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(TestiRaggio.CALCOLO, color = Secondario)
                        LinearProgressIndicator(color = Accento, trackColor = AccentoFondo, modifier = Modifier.fillMaxWidth())
                    }
                }
                return@LazyColumn
            }
            esito.messaggio?.let { m -> item(key = "messaggio") { Avviso(m) } }
            if (esito.fasce.isEmpty()) return@LazyColumn
            item(key = "mappa") {
                val centro = partenza?.takeIf { it.haCoordinate }?.let { Punto(it.lat, it.lon) } ?: Punto(41.8992, 12.4767)
                Box(Modifier.fillMaxWidth().height(380.dp).testTag("mappa-raggio").semantics { contentDescription = esito.fasce.joinToString(". ") { it.testo } }) {
                    MappaServizi(centro, 11.6, null, chiave = esito to centro, modifier = Modifier.fillMaxSize()) { mappa ->
                        // la piu' larga sotto
                        esito.fasce.asReversed().flatMap { f ->
                            val colore = COLORI_FASCE.getValue(f.minuti)
                            f.parti.map { z ->
                                Polygon(mappa).apply {
                                    points = z.fuori.map { GeoPoint(it.lat, it.lon) }
                                    holes = z.buchi.map { b -> b.map { GeoPoint(it.lat, it.lon) } }
                                    fillPaint.color = colore.copy(alpha = 0.38f).toArgb()
                                    outlinePaint.color = colore.toArgb()
                                    outlinePaint.strokeWidth = 1.5f * densita
                                    setOnClickListener { _, _, _ -> false }
                                }
                            }
                        } + Marker(mappa).apply {
                            position = GeoPoint(centro.lat, centro.lon)
                            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                            icon = iconaPunto(context.resources, "●", 0xFF1A73E8.toInt(), false, densita)
                            setOnMarkerClickListener { _, _ -> true }
                        }
                    }
                }
            }
            items(esito.fasce, key = { "f" + it.minuti }) { f ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.testTag("fascia-" + f.minuti)) {
                    Box(Modifier.size(18.dp).background(COLORI_FASCE.getValue(f.minuti), RoundedCornerShape(5.dp)))
                    Text(f.testo, fontWeight = FontWeight.Medium)
                }
            }
            if (esito.mete.isNotEmpty()) {
                item(key = "titolo-mete") { Text(TestiRaggio.METE, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 6.dp)) }
                items(esito.fasce.filter { f -> esito.mete.any { it.fascia == f.minuti } }, key = { "m" + it.minuti }) { f ->
                    Card(colors = CardDefaults.cardColors(containerColor = Superficie), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                        Text(TestiRaggio.entro(f.minuti), color = Secondario, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 14.dp, top = 10.dp))
                        esito.meteDi(f.minuti).forEach { m ->
                            Row(
                                Modifier
                                    .fillMaxWidth().heightIn(min = 48.dp)
                                    .clickable(onClickLabel = TestiRaggio.TRAGITTO, role = Role.Button) {
                                        StatoTragitto.da = s.da
                                        StatoTragitto.a = m.luogo
                                        StatoTragitto.sosta = null
                                        StatoTragitto.quando = s.istante?.takeIf { it > System.currentTimeMillis() }?.let { Quando.Partenza(it) } ?: Quando.Adesso
                                        apriTragitto()
                                    }
                                    .padding(horizontal = 14.dp)
                                    .testTag("meta-raggio"),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(m.nome, Modifier.weight(1f))
                                Text(m.testo, color = Accento, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
            item(key = "nota") { Text(esito.nota, style = MaterialTheme.typography.bodySmall, color = Secondario) }
        }
    }
}
