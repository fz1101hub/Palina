@file:OptIn(ExperimentalMaterial3Api::class)

package it.palinaroma.ui

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import it.palinaroma.dati.uscitaDelTratto
import it.palinaroma.dati.UscitaConsigliata
import it.palinaroma.dati.OpzioniTragitti
import android.graphics.DashPathEffect
import android.location.Location
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import android.content.Intent
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.IconButton
import it.palinaroma.dati.DatiAffidabilita
import it.palinaroma.dati.Affidabilita
import it.palinaroma.dati.noteTratto
import it.palinaroma.dati.Archivio
import it.palinaroma.dati.SchedaAvviso
import it.palinaroma.dati.avvisiPerTragitto
import it.palinaroma.dati.lineeUsateNelTragitto
import it.palinaroma.dati.testoCondivisione
import it.palinaroma.dati.testoSosta
import it.palinaroma.dati.BigliettoTragitto
import it.palinaroma.dati.bigliettoDelTragitto
import it.palinaroma.dati.BusOne
import it.palinaroma.dati.Rete
import it.palinaroma.dati.corsaApp
import it.palinaroma.dati.Fermata
import it.palinaroma.dati.MezzoRT
import it.palinaroma.dati.Luogo
import it.palinaroma.dati.Orario
import it.palinaroma.dati.TempoReale
import it.palinaroma.dati.Tappa
import it.palinaroma.dati.Tragitto
import it.palinaroma.dati.Tratto
import it.palinaroma.dati.completaMezzi
import it.palinaroma.dati.distanzaMetri
import it.palinaroma.dati.etaRilevamento
import it.palinaroma.dati.mezzoDellaCorsa
import it.palinaroma.dati.testoDurata
import it.palinaroma.dati.testoMetri
import it.palinaroma.dati.dettaglioTragitto
import it.palinaroma.dati.tx
import it.palinaroma.dati.txn
import it.palinaroma.dati.fermataLocale
import it.palinaroma.dati.testoVetturaTragitto
import it.palinaroma.dati.vettureTragitto
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.CopyrightOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Overlay
import org.osmdroid.views.overlay.Polyline

@Composable
fun DettaglioTragittoSchermo(indice: Int, indietro: () -> Unit, apriFermata: (String) -> Unit, apriViaggio: () -> Unit = {}) {
    val esito = StatoTragitto.esito as? EsitoTragitti.Pronto
    val tragitto = esito?.let { if (indice < 0) it.soloAPiedi else StatoTragitto.ordinati().getOrNull(indice) }
    val context = LocalContext.current
    val orarioAperto by Archivio.orario.collectAsStateWithLifecycle()
    val avvisiRoma by produceState(initialValue = emptyList<SchedaAvviso>(), tragitto, orarioAperto) {
        val o = orarioAperto
        value = if (tragitto != null && o != null && tragitto.mezzi.isNotEmpty()) avvisiPerTragitto(o, tragitto) else emptyList()
    }

    // che biglietto serve, e se basta quello gia' timbrato
    val timbrato by Archivio.biglietto.collectAsStateWithLifecycle()
    val abbonamento by Archivio.abbonamento.collectAsStateWithLifecycle()
    val bigliettoServe by produceState<BigliettoTragitto?>(initialValue = null, tragitto, orarioAperto, timbrato, abbonamento) {
        val o = orarioAperto
        value = if (tragitto == null || o == null) null else bigliettoDelTragitto(tragitto, o, timbrato, abbonamento)
    }

    // il tragitto scelto: le sue linee sono tra quelle che usi
    LaunchedEffect(tragitto, orarioAperto) {
        val t = tragitto ?: return@LaunchedEffect
        val o = orarioAperto ?: return@LaunchedEffect
        Archivio.registraLinee(withContext(Dispatchers.IO) { runCatching { lineeUsateNelTragitto(o, t) }.getOrDefault(emptyList()) })
    }

    // le vetture dei bus e tram del tragitto, se Roma Mobilita' (o BusOne per Cotral) le segue via GPS
    var vetture by remember { mutableStateOf<Map<Int, MezzoRT>>(emptyMap()) }
    var adesso by remember { mutableLongStateOf(System.currentTimeMillis() / 1000) }
    val ciclo = LocalLifecycleOwner.current
    LaunchedEffect(tragitto) {
        if (tragitto == null || tragitto.mezzi.isEmpty()) return@LaunchedEffect
        ciclo.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                try {
                    // stessa ricerca delle vetture dell'iPhone, nel motore
                    vetture = vettureTragitto(tragitto)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // senza rete restano le ultime posizioni
                }
                adesso = System.currentTimeMillis() / 1000
                delay(15_000)
            }
        }
    }
    // "sei qui" sulla mappa del tragitto
    val seiQui = rememberSeiQui()

    Scaffold(
        topBar = {
            BarraSuperiore(
                titolo = tragitto?.let { "${ora(it.partenza)} – ${ora(it.arrivo)}" } ?: tx("Tragitto"),
                // gli stessi testi del dettaglio sull'iPhone, dal motore
                sottotitolo = tragitto?.let { dettaglioTragitto(it).sottotitolo },
                indietro = indietro,
                azioni = {
                    if (tragitto != null) {
                        IconButton(onClick = {
                            val testo = testoCondivisione(
                                tragitto,
                                StatoTragitto.da?.nome ?: tragitto.tratti.first().da.nome,
                                StatoTragitto.a?.nome ?: tragitto.tratti.last().a.nome,
                            )
                            val invio = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, testo)
                            runCatching { context.startActivity(Intent.createChooser(invio, tx("Condividi il tragitto"))) }
                        }) {
                            Icon(Icons.Filled.Share, contentDescription = tx("Condividi il tragitto"))
                        }
                    }
                },
            )
        },
    ) { margini ->
        if (tragitto == null) {
            Text(
                tx("Questo tragitto non è più disponibile: torna indietro e cercalo di nuovo."),
                color = Secondario,
                modifier = Modifier
                    .padding(margini)
                    .padding(24.dp),
            )
            return@Scaffold
        }
        Column(
            Modifier
                .padding(margini)
                .fillMaxSize(),
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .weight(0.9f),
            ) {
                MappaTragitto(
                    tragitto,
                    vetture.map { (i, v) -> tragitto.tratti[i] to v },
                    adesso,
                    seiQui.posizione,
                    seiQui.richiestaCentra,
                    Modifier.fillMaxSize(),
                )
                ComandiSeiQui(seiQui)
            }
            LazyColumn(
                Modifier
                    .fillMaxWidth()
                    .weight(1.1f),
                contentPadding = PaddingValues(vertical = 8.dp),
            ) {
                item(key = "guidami") {
                    PulsanteGuidami(tragitto, StatoTragitto.arrivoTrovato ?: StatoTragitto.a ?: Luogo.posizione(), adesso * 1000, apriViaggio)
                }
                item { RigaEstremo(true, tragitto.tratti.first().da.nome, tragitto.partenza) }
                tragitto.tratti.forEachIndexed { i, tratto ->
                    // "Passa per...": la sosta tra i due pezzi del viaggio
                    if (tragitto.sosta?.tratto == i) {
                        item(key = "sosta") {
                            Text(
                                testoSosta(tragitto.sosta!!),
                                fontWeight = FontWeight.Bold,
                                color = Accento,
                                modifier = Modifier.padding(start = 52.dp, end = 16.dp, top = 8.dp, bottom = 8.dp).testTag("sosta-dettaglio"),
                            )
                        }
                    }
                    // il cambio stretto o a rischio, prima del mezzo che si puo' perdere
                    StatoTragitto.cambi[tragitto.chiave]?.firstOrNull { it.tratto == i }?.let { c ->
                        item(key = "cambio-$i") {
                            Text(
                                "⚠️ " + c.testo, style = MaterialTheme.typography.bodySmall, color = Accento, fontWeight = if (c.aRischio) FontWeight.Bold else null,
                                modifier = Modifier.padding(start = 52.dp, end = 16.dp, top = 4.dp, bottom = 4.dp).testTag("cambio-dettaglio"),
                            )
                        }
                    }
                    item(key = "tratto-$i") {
                        if (tratto.aPiedi) BloccoAPiedi(tratto) else BloccoMezzo(tratto, vetture[i], adesso, apriFermata, remember(tragitto, i) { uscitaDelTratto(tragitto, i, OpzioniTragitti.senzaGradini) })
                    }
                }
                item { RigaEstremo(false, tragitto.tratti.last().a.nome, tragitto.arrivo) }
                bigliettoServe?.let { b -> item(key = "biglietto") { RigaBiglietto(b) } }
                // gli avvisi di Roma Mobilita' dopo il viaggio, che resta in cima
                if (avvisiRoma.isNotEmpty()) item { SchedaAvvisiRoma(avvisiRoma) }
                item { Attribuzione() }
            }
        }
    }
}

/** "Parti da Casa alle 19:12" / "Arrivo a Colosseo alle 19:45". */
@Composable
private fun RigaEstremo(partenza: Boolean, nome: String, istante: Long) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(24.dp), contentAlignment = Alignment.Center) { PallinoTappa(partenza, 18.dp) }
        Text(
            if (partenza) tx("Parti da {0}", nome) else tx("Arrivi a {0}", nome),
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .weight(1f)
                .padding(start = 12.dp),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(ora(istante), fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun BloccoAPiedi(t: Tratto) {
    var aperto by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .padding(horizontal = 16.dp),
    ) {
        // puntini verticali
        Box(
            Modifier
                .width(24.dp)
                .fillMaxHeight(),
            contentAlignment = Alignment.Center,
        ) {
            val puntini = Secondario
            Canvas(
                Modifier
                    .width(4.dp)
                    .fillMaxHeight(),
            ) {
                drawLine(
                    color = puntini,
                    start = Offset(size.width / 2, 0f),
                    end = Offset(size.width / 2, size.height),
                    strokeWidth = size.width,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(size.width, size.width * 1.6f)),
                )
            }
        }
        Column(
            Modifier
                .weight(1f)
                .padding(start = 12.dp, top = 6.dp, bottom = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconaPiedi(lato = 18.dp)
                Text(
                    tx("A piedi") + " · " + testoDurata(t.durata) + (t.metri?.takeIf { it > 0 }?.let { " · " + testoMetri(it) } ?: ""),
                    color = Secondario,
                    modifier = Modifier.padding(start = 6.dp),
                )
            }
            if (t.passi.size > 1) {
                TextButton(onClick = { aperto = !aperto }, contentPadding = PaddingValues(0.dp)) {
                    Text(if (aperto) tx("Nascondi le indicazioni") else tx("Indicazioni a piedi"), color = Accento)
                    Icon(
                        if (aperto) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                        contentDescription = null,
                        tint = Accento,
                    )
                }
                if (aperto) {
                    t.passi.forEach { p ->
                        Text(
                            p.testo + if (p.metri >= 10) " · " + testoMetri(p.metri) else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = Testo,
                            modifier = Modifier.padding(vertical = 2.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BloccoMezzo(t: Tratto, vettura: MezzoRT?, adesso: Long, apriFermata: (String) -> Unit, uscita: UscitaConsigliata? = null) {
    val orario by Archivio.orario.collectAsStateWithLifecycle()
    val salita by produceState<Fermata?>(initialValue = null, orario, t) {
        val o = orario
        value = if (o == null) null else withContext(Dispatchers.IO) { runCatching { fermataLocale(o, t.da) }.getOrNull() }
    }
    var aperto by remember { mutableStateOf(false) }
    val colore = t.colore?.let { Color(it) } ?: Porpora
    val affidabilita by produceState<DatiAffidabilita?>(initialValue = null) { value = Affidabilita.dati() }

    Row(
        Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .padding(horizontal = 16.dp),
    ) {
        Box(
            Modifier
                .width(24.dp)
                .fillMaxHeight(),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .width(6.dp)
                    .fillMaxHeight()
                    .background(colore, RoundedCornerShape(3.dp)),
            )
        }
        Column(
            Modifier
                .weight(1f)
                .padding(start = 12.dp, top = 8.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BadgeLinea(t.linea.ifEmpty { t.nomeMezzo }, grande = true)
                Column(Modifier.padding(start = 10.dp)) {
                    Text(
                        if (t.direzione.isNotEmpty()) tx("{0} per {1}", t.nomeMezzo, t.direzione) else t.nomeMezzo,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (t.gestore.isNotEmpty()) {
                        Text(t.gestore, style = MaterialTheme.typography.bodySmall, color = Secondario)
                    }
                    // "mezzo accessibile · di solito +3′"
                    val note = noteTratto(t, affidabilita)
                    if (note.isNotEmpty()) {
                        Text(note, style = MaterialTheme.typography.bodySmall, color = Secondario)
                    }
                }
            }
            if (t.cancellato) {
                Text(tx("Corsa soppressa"), color = Accento, fontWeight = FontWeight.Bold)
            }
            if (vettura != null) RigaVettura(t, vettura, adesso)
            RigaFermataTragitto(tx("Sali a {0}"), t.da, t.partenza, t.partenzaPrevista, t.tempoReale)
            val fermate = t.intermedie.size + 1
            TextButton(
                onClick = { aperto = !aperto },
                enabled = t.intermedie.isNotEmpty(),
                contentPadding = PaddingValues(0.dp),
            ) {
                Text(
                    txn("{0} fermata", "{0} fermate", fermate) + " · " + testoDurata(t.durata),
                    color = if (t.intermedie.isNotEmpty()) Accento else Secondario,
                )
                if (t.intermedie.isNotEmpty()) {
                    Icon(
                        if (aperto) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                        contentDescription = null,
                        tint = Accento,
                    )
                }
            }
            if (aperto) {
                t.intermedie.forEach { tappa ->
                    Row(Modifier.padding(vertical = 2.dp)) {
                        Text(
                            tappa.nome,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        tappa.orario?.let { Text(ora(it), style = MaterialTheme.typography.bodySmall, color = Secondario) }
                    }
                }
            }
            RigaFermataTragitto(tx("Scendi a {0}"), t.a, t.arrivo, t.arrivoPrevisto, t.tempoReale)
            uscita?.let { u -> Text("↗ " + u.testo, color = Accento, fontWeight = FontWeight.SemiBold, modifier = Modifier.testTag("uscita-metro").semantics { contentDescription = u.testo }) }
            t.avvisi.forEach { avviso ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(AccentoFondo, RoundedCornerShape(8.dp))
                        .padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.Warning, contentDescription = null, tint = Accento, modifier = Modifier.size(18.dp))
                    Text(avviso, color = Accento, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 8.dp))
                }
            }
            salita?.let { f ->
                Text(
                    tx("Tempi d'attesa a {0} ›", f.nome),
                    color = Accento,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clickable { apriFermata(f.id) }
                        .padding(vertical = 6.dp),
                )
            }
        }
    }
}

/** Dove si trova adesso la vettura di questo tratto. */
@Composable
private fun RigaVettura(t: Tratto, vettura: MezzoRT, adesso: Long) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(AccentoFondo, RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FonteTempo(true)
        Text(
            testoVetturaTragitto(t, vettura, adesso),
            style = MaterialTheme.typography.bodySmall,
            color = Accento,
        )
    }
}

@Composable
private fun RigaFermataTragitto(azione: String, tappa: Tappa, istante: Long, previsto: Long, tempoReale: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(tx(azione, tappa.nome), maxLines = 2, overflow = TextOverflow.Ellipsis)
            val dettagli = listOfNotNull(
                tappa.codice?.let { tx("Palina {0}", it) },
                tappa.binario?.let { tx("Binario {0}", it) },
            )
            if (dettagli.isNotEmpty()) {
                Text(dettagli.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = Secondario)
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            val ritardo = ((istante - previsto) / 60_000).toInt()
            Text(ora(istante), fontWeight = FontWeight.Bold, color = if (tempoReale && ritardo != 0) Accento else Testo)
            if (tempoReale) {
                Text(
                    when {
                        ritardo > 0 -> "+$ritardo min"
                        ritardo < 0 -> "$ritardo min"
                        else -> tx("in orario")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (ritardo != 0) Accento else Secondario,
                )
            } else {
                FonteTempo(false)
            }
        }
    }
}

private fun cerchio(riempimento: Int, bordo: Int, lato: Int): Drawable =
    GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(riempimento)
        setStroke(maxOf(2, lato / 5), bordo)
        setSize(lato, lato)
    }

/** Il tragitto sulla mappa: mezzi a tinta piena, tratti a piedi tratteggiati. */
@Composable
internal fun MappaTragitto(
    tragitto: Tragitto,
    vetture: List<Pair<Tratto, MezzoRT>>,
    adesso: Long,
    miaPosizione: Location?,
    richiestaCentra: Int,
    modifier: Modifier,
    /** Altre fermate da segnare (per il dettaglio di una corsa: tutte le sue fermate). */
    fermate: List<Tappa> = emptyList(),
    /** La fermata da cui si guarda, in evidenza. */
    qui: Tappa? = null,
) {
    val context = LocalContext.current
    val densita = LocalDensity.current.density
    val mappa = remember {
        MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            controller.setZoom(13.0)
            controller.setCenter(GeoPoint(41.9028, 12.4964))
        }
    }
    val iconaPartenza = remember { cerchio(android.graphics.Color.WHITE, Porpora.toArgb(), (18 * densita).toInt()) }
    val iconaArrivo = remember { cerchio(Oro.toArgb(), Inchiostro.toArgb(), (20 * densita).toInt()) }
    val iconaFermata = remember { cerchio(android.graphics.Color.WHITE, Inchiostro.toArgb(), (11 * densita).toInt()) }
    val iconaQui = remember { cerchio(Oro.toArgb(), Porpora.toArgb(), (22 * densita).toInt()) }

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
        onDispose {
            ciclo.removeObserver(osservatore)
            mappa.onDetach()
        }
    }

    val tracciati = remember(tragitto) {
        tragitto.tratti.map { t ->
            val punti = if (t.forma.size >= 2) {
                t.forma.map { GeoPoint(it.lat, it.lon) }
            } else {
                (listOf(t.da) + t.intermedie + listOf(t.a))
                    .filter { !it.lat.isNaN() && !it.lon.isNaN() }
                    .map { GeoPoint(it.lat, it.lon) }
            }
            t to punti
        }
    }

    // Il percorso e le fermate non cambiano: si preparano una volta, non a ogni
    // aggiornamento delle vetture o della posizione (ogni pochi secondi).
    val fissi: List<Overlay> = remember(mappa, tragitto, tracciati, fermate, qui) {
        buildList<Overlay> {
            tracciati.forEach { (t, punti) ->
                if (punti.size < 2) return@forEach
                add(Polyline(mappa).apply {
                    setPoints(punti)
                    outlinePaint.strokeCap = Paint.Cap.ROUND
                    if (t.aPiedi) {
                        outlinePaint.color = GrigioMappa.toArgb()
                        outlinePaint.strokeWidth = 4 * densita
                        outlinePaint.pathEffect = DashPathEffect(floatArrayOf(2 * densita, 8 * densita), 0f)
                    } else {
                        outlinePaint.color = t.colore ?: Porpora.toArgb()
                        outlinePaint.strokeWidth = 6 * densita
                    }
                })
            }
            tragitto.mezzi.forEach { t ->
                listOf(t.da, t.a).filter { !it.lat.isNaN() && !it.lon.isNaN() }.forEach { tappa ->
                    add(Marker(mappa).apply {
                        position = GeoPoint(tappa.lat, tappa.lon)
                        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                        icon = iconaFermata
                        title = tappa.nome
                    })
                }
            }
            fermate.filter { !it.lat.isNaN() && !it.lon.isNaN() }.forEach { tappa ->
                add(Marker(mappa).apply {
                    position = GeoPoint(tappa.lat, tappa.lon)
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                    icon = iconaFermata
                    title = tappa.nome
                })
            }
            val inizio = tragitto.tratti.first().da
            val fine = tragitto.tratti.last().a
            (listOf(inizio to iconaPartenza, fine to iconaArrivo) + listOfNotNull(qui?.let { it to iconaQui })).forEach { (tappa, icona) ->
                if (tappa.lat.isNaN() || tappa.lon.isNaN()) return@forEach
                add(Marker(mappa).apply {
                    position = GeoPoint(tappa.lat, tappa.lon)
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                    icon = icona
                    title = tappa.nome
                })
            }
        }
    }
    val diritti = remember(mappa) { CopyrightOverlay(mappa.context) }

    // clipToBounds: la mappa di osmdroid disegna anche fuori dal suo riquadro e
    // copriva la riga della direzione e il conteggio delle vetture
    AndroidView(factory = { mappa }, modifier = modifier.clipToBounds(), update = { m ->
        m.overlays.clear()
        m.overlays.addAll(fissi)
        miaPosizione?.let { disegnaMiaPosizione(m, it, densita) }
        // le vetture in tempo reale, sopra a tutto
        vetture.forEach { (t, v) ->
            val vecchia = v.rilevato > 0 && adesso - v.rilevato > SECONDI_POSIZIONE_VECCHIA
            m.overlays.add(Marker(m).apply {
                position = GeoPoint(v.lat, v.lon)
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                icon = iconaVettura(m.context.resources, t.linea.ifEmpty { t.nomeMezzo }, v.rotta, true, vecchia, densita)
                title = tx("Vettura {0}", v.etichetta)
            })
        }
        m.overlays.add(diritti)
        m.invalidate()
    })

    var centrataPer by remember { mutableIntStateOf(0) }
    LaunchedEffect(richiestaCentra, miaPosizione != null) {
        val p = miaPosizione ?: return@LaunchedEffect
        if (richiestaCentra > centrataPer) {
            centrataPer = richiestaCentra
            centraSu(mappa, p)
        }
    }

    LaunchedEffect(tracciati) {
        val tutti = tracciati.flatMap { it.second }
        if (tutti.isEmpty()) return@LaunchedEffect
        val riquadro = BoundingBox.fromGeoPoints(tutti)
        val margine = (36 * densita).toInt()
        fun inquadra() {
            if (riquadro.latitudeSpan < 0.0005 && riquadro.longitudeSpanWithDateLine < 0.0005) {
                mappa.controller.setZoom(17.0)
                mappa.controller.setCenter(riquadro.centerWithDateLine)
            } else {
                mappa.zoomToBoundingBox(riquadro, false, margine)
            }
        }
        if (mappa.width > 0 && mappa.height > 0) inquadra() else mappa.addOnFirstLayoutListener { _, _, _, _, _ -> inquadra() }
    }
}
