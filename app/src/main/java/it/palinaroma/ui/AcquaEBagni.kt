package it.palinaroma.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.palinaroma.dati.Archivio
import it.palinaroma.dati.Punto
import it.palinaroma.dati.PuntiUtili
import it.palinaroma.dati.TestiPunti
import it.palinaroma.dati.VocePunto
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.overlay.Marker

/*
 * "Acqua e bagni": nasoni, fontanelle e bagni pubblici piu' vicini, a te o alla fermata da cui
 * si arriva. Elenco e mappa; i dati sono dentro l'app (motore, PuntiUtili.kt).
 */

private val AZZURRO = 0xFF1976D2.toInt()
private val VIOLA = 0xFF6A1B9A.toInt()

private fun segno(tipo: String) = if (tipo == "bagno") "WC" else "💧"

/** A piedi col navigatore del telefono: Google Maps se c'e', se no quello che si ha. */
fun navigaAPiedi(context: Context, lat: Double, lon: Double, nome: String) {
    val punto = "$lat,$lon"
    val google = Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=$punto&mode=w")).setPackage("com.google.android.apps.maps")
    if (runCatching { context.startActivity(google) }.isSuccess) return
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:$punto?q=$punto(" + Uri.encode(nome) + ")"))) }
}

/** [da]: la fermata da cui si e' aperta (null: dove sei), col suo [nome]. */
@Composable
fun AcquaEBagniSchermo(da: Punto?, nome: String?, indietro: () -> Unit) {
    val context = LocalContext.current
    val densita = LocalDensity.current.density
    var cosa by rememberSaveable { mutableStateOf("acqua") }
    val seiQui = rememberSeiQui()
    val qui = da ?: seiQui.posizione?.let { Punto(it.latitude, it.longitude) }
    // la posizione cambia di pochi metri di continuo: l'elenco si rifa' ogni 20 metri circa
    val chiave = qui?.let { Math.round(it.lat * 5000) to Math.round(it.lon * 5000) }
    val vicini = remember(cosa, chiave) { qui?.let { PuntiUtili.vicini(cosa, it.lat, it.lon) } }
    var scelto by remember(cosa) { mutableStateOf<VocePunto?>(null) }
    var zona by remember { mutableStateOf<BoundingBox?>(null) }
    val inVista = remember(cosa, zona) {
        zona?.let { PuntiUtili.visibili(cosa, it.latNorth, it.lonWest, it.latSouth, it.lonEast) }.orEmpty()
    }
    val centro = remember(chiave == null) { qui ?: Archivio.posizioneRicordata() ?: Punto(41.8992, 12.4767) }
    Scaffold(
        topBar = { BarraSuperiore(TestiPunti.TITOLO, sottotitolo = nome, indietro = indietro) },
    ) { margini ->
        Column(Modifier.padding(margini).fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("acqua" to TestiPunti.ACQUA, "bagni" to TestiPunti.BAGNI).forEach { (c, t) ->
                    FilterChip(
                        selected = cosa == c, onClick = { cosa = c }, label = { Text(t) },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Oro, selectedLabelColor = Inchiostro, containerColor = Superficie),
                        modifier = Modifier.testTag("scelta-$c"),
                    )
                }
            }
            Box(Modifier.fillMaxWidth().weight(0.9f).testTag("mappa-punti")) {
                MappaServizi(
                    centro, 16.5, seiQui, chiave = listOf(inVista, scelto), modifier = Modifier.fillMaxSize(), sposta = { zona = it },
                ) { mappa ->
                    val s = scelto
                    inVista.asReversed().sortedBy { s != null && it.lat == s.lat && it.lon == s.lon }.map { p ->
                        Marker(mappa).apply {
                            position = GeoPoint(p.lat, p.lon)
                            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                            icon = iconaPunto(context.resources, segno(p.tipo), if (p.tipo == "bagno") VIOLA else AZZURRO, s != null && p.lat == s.lat && p.lon == s.lon, densita)
                            setOnMarkerClickListener { _, _ ->
                                val dove = qui ?: Punto(p.lat, p.lon)
                                scelto = PuntiUtili.voce(p, dove.lat, dove.lon)
                                true
                            }
                        }
                    }
                }
                ComandiSeiQui(seiQui)
            }
            LazyColumn(
                Modifier.fillMaxWidth().weight(1.1f).testTag("elenco-punti"),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                scelto?.let { s -> item(key = "scelto") { RigaPunto(s, true, {}) { navigaAPiedi(context, s.lat, s.lon, s.titolo) } } }
                if (vicini == null) item { Text(TestiPunti.SENZA_POSIZIONE, color = Secondario) }
                if (vicini?.isEmpty() == true) item { Text(TestiPunti.NESSUNO, color = Secondario) }
                val altri = vicini.orEmpty().filter { v -> scelto?.let { it.lat == v.lat && it.lon == v.lon } != true }
                itemsIndexed(altri, key = { i, v -> "$i-${v.lat}-${v.lon}" }) { _, v ->
                    RigaPunto(v, false, { scelto = v }) { navigaAPiedi(context, v.lat, v.lon, v.titolo) }
                }
                item { Text(TestiPunti.FONTE, style = MaterialTheme.typography.bodySmall, color = Secondario) }
            }
        }
    }
}

@Composable
private fun RigaPunto(v: VocePunto, evidenza: Boolean, tocca: () -> Unit, vai: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Superficie),
        border = BorderStroke(if (evidenza) 2.dp else 1.dp, if (evidenza) Accento else Bordo),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth().testTag("punto"),
    ) {
        Row(Modifier.clickable(onClick = tocca).padding(start = 12.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(if (v.tipo == "bagno") "🚻" else "💧", fontSize = 22.sp, modifier = Modifier.clearAndSetSemantics { })
            Column(Modifier.weight(1f).semantics(mergeDescendants = true) { contentDescription = v.perVoce }) {
                Text(v.titolo, fontWeight = FontWeight.Bold)
                Text(v.distanza, style = MaterialTheme.typography.bodyMedium)
                if (v.note.isNotEmpty()) Text(v.note, style = MaterialTheme.typography.bodySmall, color = Secondario)
            }
            TextButton(onClick = vai) { Text(TestiPunti.NAVIGA, color = Accento) }
        }
    }
}
