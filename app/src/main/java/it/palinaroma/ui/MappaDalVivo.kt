package it.palinaroma.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import it.palinaroma.dati.Archivio
import it.palinaroma.dati.MezzoVicino
import it.palinaroma.dati.MotoreMezzi
import it.palinaroma.dati.StatoMezziVicini
import it.palinaroma.dati.TestiMezziVicini
import it.palinaroma.dati.tx
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import org.osmdroid.events.MapListener
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.CopyrightOverlay
import org.osmdroid.views.overlay.Marker

/*
 * La mappa dal vivo: tutti i bus e i tram col GPS nel pezzo di mappa che si guarda. Quali
 * sono e cosa dire lo decide il motore ([MotoreMezzi]); qui si disegnano. Si spegne dalle
 * impostazioni.
 */

/** Il pezzo di mappa che si vede. */
private data class Zona(val latSu: Double, val lonSinistra: Double, val latGiu: Double, val lonDestra: Double)

/** Circa un chilometro: abbastanza vicino da leggere le strade, abbastanza largo da vedere chi arriva. */
private const val ZOOM = 15.5

@Composable
fun MappaDalVivoSchermo(indietro: () -> Unit, apriLinea: (String, Int?) -> Unit) {
    val orario by Archivio.orario.collectAsStateWithLifecycle()
    val seiQui = rememberSeiQui()
    val ciclo = LocalLifecycleOwner.current
    val motore = remember(orario) { orario?.let { MotoreMezzi(it) } }
    var zona by remember { mutableStateOf<Zona?>(null) }
    var giro by remember { mutableIntStateOf(0) }
    var linea by rememberSaveable { mutableStateOf("") }
    var stato by remember { mutableStateOf<StatoMezziVicini?>(null) }
    var scelto by rememberSaveable { mutableStateOf("") }

    LaunchedEffect(motore) {
        val m = motore ?: return@LaunchedEffect
        ciclo.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                m.aggiorna()
                giro++
                delay(15_000)
            }
        }
    }
    val qui = seiQui.posizione
    LaunchedEffect(motore, zona, giro, linea, qui?.latitude, qui?.longitude) {
        val m = motore ?: return@LaunchedEffect
        val z = zona ?: return@LaunchedEffect
        stato = m.visibili(z.latSu, z.lonSinistra, z.latGiu, z.lonDestra, qui?.latitude ?: Double.NaN, qui?.longitude ?: Double.NaN, linea)
    }

    Scaffold(
        topBar = { BarraSuperiore(TestiMezziVicini.TITOLO, sottotitolo = stato?.testo, indietro = indietro) },
    ) { margini ->
        Column(Modifier.padding(margini).fillMaxSize()) {
            if (stato == null) LinearProgressIndicator(color = Accento, trackColor = AccentoFondo, modifier = Modifier.fillMaxWidth())
            // il filtro: le linee che ci sono adesso; quella scelta resta anche se in questo momento non c'e'
            val linee = stato?.linee.orEmpty().take(40)
            if (linee.isNotEmpty() || linea.isNotEmpty()) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val colori = FilterChipDefaults.filterChipColors(selectedContainerColor = Oro, selectedLabelColor = Inchiostro, containerColor = Superficie)
                    FilterChip(selected = linea.isEmpty(), onClick = { linea = "" }, label = { Text(TestiMezziVicini.TUTTE) }, colors = colori)
                    (listOf(linea).filter { it.isNotEmpty() } + linee).distinct().forEach { l ->
                        FilterChip(selected = l == linea, onClick = { linea = if (l == linea) "" else l }, label = { Text(l) }, colors = colori, modifier = Modifier.testTag("linea-mappa"))
                    }
                }
            }
            Box(Modifier.fillMaxWidth().weight(1f).testTag("mappa-aperta")) {
                MappaMezzi(stato?.mezzi.orEmpty(), scelto, seiQui, sposta = { zona = it }, tocca = { scelto = it.id }, Modifier.fillMaxSize())
                ComandiSeiQui(seiQui)
            }
            stato?.mezzi?.firstOrNull { it.id == scelto }?.let { m ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = Superficie),
                    border = BorderStroke(1.dp, Bordo),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth().padding(12.dp).testTag("mezzo-scelto"),
                ) {
                    Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        BadgeLinea(m.linea, grande = true, colore = Color(m.colore))
                        Column(Modifier.weight(1f).semantics(mergeDescendants = true) { contentDescription = m.perVoce }) {
                            Text(m.titolo, fontWeight = FontWeight.Bold)
                            if (m.sotto.isNotEmpty()) Text(m.sotto, style = MaterialTheme.typography.bodySmall, color = Secondario)
                        }
                        TextButton(onClick = { apriLinea(m.lineaId, m.direzione.takeIf { it >= 0 }) }) { Text(TestiMezziVicini.APRI, color = Accento) }
                    }
                }
            }
        }
    }
}

@Composable
private fun MappaMezzi(mezzi: List<MezzoVicino>, scelto: String, seiQui: SeiQui, sposta: (Zona) -> Unit, tocca: (MezzoVicino) -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    val densita = LocalDensity.current.density
    // finche' la posizione non arriva: l'ultima ricordata, o il centro di Roma
    val partenza = remember { Archivio.posizioneRicordata() }
    // tornando qui da una linea la mappa e' dove la si era lasciata ("lat,lon,zoom")
    var vista by rememberSaveable { mutableStateOf("") }
    val lasciata = remember { vista.split(',').mapNotNull { it.toDoubleOrNull() }.takeIf { it.size == 3 } }
    // un flusso, non uno stato: spostando la mappa arrivano decine di eventi al secondo e ognuno ridisegnerebbe tutto
    val mosse = remember { MutableStateFlow(0) }
    val mappa = remember {
        MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            // i nomi delle strade grandi come sul resto dello schermo: qui la mappa si legge, non si guarda soltanto
            isTilesScaledToDpi = true
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            controller.setZoom(lasciata?.get(2) ?: ZOOM)
            controller.setCenter(GeoPoint(lasciata?.get(0) ?: partenza?.lat ?: 41.9010, lasciata?.get(1) ?: partenza?.lon ?: 12.5013))
        }
    }
    val diritti = remember(mappa) { CopyrightOverlay(mappa.context) }
    val ciclo = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(ciclo) {
        val osservatore = LifecycleEventObserver { _, evento ->
            when (evento) {
                Lifecycle.Event.ON_RESUME -> mappa.onResume()
                Lifecycle.Event.ON_PAUSE -> mappa.onPause()
                else -> Unit
            }
        }
        ciclo.addObserver(osservatore)
        val ascolta = object : MapListener {
            override fun onScroll(event: ScrollEvent?): Boolean {
                mosse.value++
                return false
            }

            override fun onZoom(event: ZoomEvent?): Boolean {
                mosse.value++
                return false
            }
        }
        mappa.addMapListener(ascolta)
        mappa.addOnFirstLayoutListener { _, _, _, _, _ -> mosse.value++ }
        onDispose {
            ciclo.removeObserver(osservatore)
            mappa.removeMapListener(ascolta)
            mappa.onDetach()
        }
    }
    // quando la mappa sta ferma si guarda quali mezzi ci sono
    val spostaAttuale by rememberUpdatedState(sposta)
    LaunchedEffect(mosse) {
        mosse.collectLatest {
            delay(250)
            if (mappa.width == 0 || mappa.height == 0) return@collectLatest
            val b = mappa.boundingBox
            spostaAttuale(Zona(b.latNorth, b.lonWest, b.latSouth, b.lonEast))
            vista = mappa.mapCenter.let { "${it.latitude},${it.longitude},${mappa.zoomLevelDouble}" }
        }
    }
    // i segni si rifanno solo quando cambiano i mezzi, non a ogni passo di chi guarda
    val toccaAttuale by rememberUpdatedState(tocca)
    val segni = remember(mappa, mezzi, scelto) {
        // i piu' vicini al centro sopra agli altri, quello scelto in cima a tutti
        (mezzi.asReversed().filter { it.id != scelto } + mezzi.filter { it.id == scelto }).map { v ->
            Marker(mappa).apply {
                position = GeoPoint(v.lat, v.lon)
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                icon = iconaVettura(context.resources, v.linea, v.rotta.takeIf { it >= 0 }?.toFloat(), v.id == scelto, v.vecchio, densita, colore = v.colore)
                title = v.titolo
                setOnMarkerClickListener { _, _ ->
                    toccaAttuale(v)
                    true
                }
            }
        }
    }
    AndroidView(factory = { mappa }, modifier = modifier.clipToBounds(), update = { m ->
        m.overlays.clear()
        seiQui.posizione?.let { disegnaMiaPosizione(m, it, densita) }
        m.overlays.addAll(segni)
        m.overlays.add(diritti)
        m.invalidate()
    })
    // la prima posizione porta la mappa li'; poi solo il pulsante col mirino
    var centrataPer by remember { mutableIntStateOf(if (lasciata == null) -1 else seiQui.richiestaCentra) }
    LaunchedEffect(seiQui.richiestaCentra, seiQui.posizione != null) {
        val p = seiQui.posizione ?: return@LaunchedEffect
        if (seiQui.richiestaCentra > centrataPer) {
            centrataPer = seiQui.richiestaCentra
            mappa.controller.animateTo(GeoPoint(p.latitude, p.longitude), maxOf(mappa.zoomLevelDouble, ZOOM), 600L)
        }
    }
}
