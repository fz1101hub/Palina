package it.palinaroma.ui

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import it.palinaroma.dati.Punto
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import org.osmdroid.events.MapListener
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.CopyrightOverlay
import org.osmdroid.views.overlay.Overlay

/** Una mappa per le schermate dei servizi (nasoni, bagni, ZTL): cosa disegnarci lo dice [segni]. */
@Composable
fun MappaServizi(
    centro: Punto,
    zoom: Double,
    seiQui: SeiQui?,
    /** I segni si rifanno quando cambia. */
    chiave: Any?,
    modifier: Modifier,
    sposta: ((BoundingBox) -> Unit)? = null,
    segni: (MapView) -> List<Overlay>,
) {
    val context = LocalContext.current
    val densita = LocalDensity.current.density
    val mosse = remember { MutableStateFlow(0) }
    val mappa = remember {
        MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            isTilesScaledToDpi = true
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            controller.setZoom(zoom)
            controller.setCenter(GeoPoint(centro.lat, centro.lon))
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
    val spostaAttuale by rememberUpdatedState(sposta)
    LaunchedEffect(mosse) {
        mosse.collectLatest {
            delay(250)
            if (mappa.width > 0 && mappa.height > 0) spostaAttuale?.invoke(mappa.boundingBox)
        }
    }
    // il centro cambia (arriva la posizione): la mappa ci va
    LaunchedEffect(centro) { mappa.controller.setCenter(GeoPoint(centro.lat, centro.lon)) }
    val disegni = remember(mappa, chiave) { segni(mappa) }
    AndroidView(factory = { mappa }, modifier = modifier.clipToBounds(), update = { m ->
        m.overlays.clear()
        m.overlays.addAll(disegni)
        seiQui?.posizione?.let { disegnaMiaPosizione(m, it, densita) }
        m.overlays.add(diritti)
        m.invalidate()
    })
    if (seiQui != null) {
        var centrataPer by remember { mutableIntStateOf(0) }
        LaunchedEffect(seiQui.richiestaCentra, seiQui.posizione != null) {
            val p = seiQui.posizione ?: return@LaunchedEffect
            if (seiQui.richiestaCentra > centrataPer) {
                centrataPer = seiQui.richiestaCentra
                mappa.controller.animateTo(GeoPoint(p.latitude, p.longitude), maxOf(mappa.zoomLevelDouble, 16.0), 600L)
            }
        }
    }
}

private val cachePunti = HashMap<String, Drawable>()

/** Un tondo col suo segno ("💧", "WC"), per un punto sulla mappa. */
fun iconaPunto(risorse: Resources, segno: String, colore: Int, scelto: Boolean, densita: Float): Drawable =
    cachePunti.getOrPut("$segno|$colore|$scelto|$densita") {
        val lato = ((if (scelto) 40 else 28) * densita).toInt()
        val immagine = Bitmap.createBitmap(lato, lato, Bitmap.Config.ARGB_8888)
        val tela = Canvas(immagine)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val c = lato / 2f
        p.color = android.graphics.Color.WHITE
        tela.drawCircle(c, c, c, p)
        p.color = colore
        tela.drawCircle(c, c, c - 2 * densita, p)
        p.color = android.graphics.Color.WHITE
        p.textAlign = Paint.Align.CENTER
        p.isFakeBoldText = true
        p.textSize = (if (segno.length > 1 && segno.all { it.code < 128 }) 0.36f else 0.5f) * lato
        tela.drawText(segno, c, c - (p.ascent() + p.descent()) / 2, p)
        BitmapDrawable(risorse, immagine)
    }
