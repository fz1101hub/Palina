package it.palinaroma.ui

import android.content.Intent
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import it.palinaroma.dati.Archivio
import it.palinaroma.dati.DisegnoMappa
import it.palinaroma.dati.MappaRete
import it.palinaroma.dati.PuntoMappa
import it.palinaroma.dati.ScrittaMappa
import it.palinaroma.dati.StazioneMappa
import it.palinaroma.dati.TestiMappaRete
import it.palinaroma.dati.coloreSulFoglio
import it.palinaroma.dati.tx
import kotlinx.coroutines.delay

/*
 * "Mappa della metro": lo schema della rete su ferro disegnato per Palina (motore, MappaRete.kt). Si
 * ingrandisce con le dita, si tocca una stazione per i tempi, e quello che non passa e' tratteggiato.
 */

private val ROSSO = Color(0xFFC62828)
private val ROSSO_SCURO = Color(0xFFFF8A80)

/** I colori del foglio: con il tema dell'app. */
private class FoglioMappa(val scuro: Boolean) {
    val fondo = if (scuro) Color(0xFF15131A) else Color.White
    val testo = if (scuro) Color(0xFFF1EEF5) else Color(0xFF1D1B20)
    val tenue = if (scuro) Color(0xFFA8A3B0) else Color(0xFF6B6670)
    val acqua = if (scuro) Color(0xFF22384A) else Color(0xFFD6E8F5)
    val rosso = if (scuro) ROSSO_SCURO else ROSSO
}

@Composable
fun MappaReteSchermo(indietro: () -> Unit, apriFermata: (String) -> Unit) {
    val context = LocalContext.current
    val orario by Archivio.orario.collectAsStateWithLifecycle()
    var disegno by remember { mutableStateOf(MappaRete.vuota()) }
    var scelta by remember { mutableStateOf<StazioneMappa?>(null) }
    val ciclo = LocalLifecycleOwner.current
    LaunchedEffect(orario) {
        ciclo.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                seRiesce { MappaRete.carica(orario) }?.let { disegno = it }
                delay(5 * 60_000L)
            }
        }
    }
    fun apri(s: StazioneMappa) {
        val scelte = MappaRete.scelte(s)
        if (scelte.size == 1) apriFermata(scelte.first().first) else if (scelte.isNotEmpty()) scelta = s
    }
    scelta?.let { s ->
        AlertDialog(
            onDismissRequest = { scelta = null },
            title = { Text(s.nome) },
            text = {
                Column {
                    MappaRete.scelte(s).forEach { (id, nome) ->
                        TextButton(
                            onClick = {
                                scelta = null
                                apriFermata(id)
                            },
                            modifier = Modifier.fillMaxWidth().testTag("scelta-stazione"),
                        ) { Text(nome, color = Accento) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { scelta = null }) { Text(tx("Annulla"), color = Accento) } },
        )
    }
    Scaffold(topBar = { BarraSuperiore(TestiMappaRete.TITOLO, sottotitolo = disegno.stato?.riassunto ?: TestiMappaRete.SOTTO, indietro = indietro) }) { margini ->
        Column(Modifier.padding(margini).fillMaxSize()) {
            FoglioRete(disegno, Modifier.fillMaxWidth().weight(1.7f)) { apri(it) }
            HorizontalDivider(color = Divisore)
            LazyColumn(Modifier.fillMaxWidth().weight(1f).testTag("elenco-rete"), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item { Text(TestiMappaRete.TOCCA, style = MaterialTheme.typography.bodySmall, color = Secondario) }
                // prima quello che non va
                items(disegno.stato?.linee.orEmpty().filter { it.codice == "ferma" || it.codice == "stazione" || it.codice == "avviso" }, key = { it.lineaId }) { l ->
                    RigaRete(l.nome, l.stato + if (l.dettaglio.isEmpty()) "" else ". " + l.dettaglio, l.codice == "ferma")
                }
                if (disegno.senzaCorse.isNotEmpty()) item(key = "titolo-senza") { Text(TestiMappaRete.SENZA_CORSE, fontWeight = FontWeight.Bold) }
                items(disegno.senzaCorse, key = { "senza-" + it.id }) { l -> RigaRete(l.nome, l.testo, true) }
                item(key = "ufficiale") {
                    TextButton(
                        onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(TestiMappaRete.PAGINA_ATAC))) } },
                        modifier = Modifier.testTag("mappa-ufficiale"),
                    ) { Text(TestiMappaRete.UFFICIALE, color = Accento, fontWeight = FontWeight.Bold) }
                }
                item(key = "nota") { Text(TestiMappaRete.NOTA, style = MaterialTheme.typography.bodySmall, color = Secondario) }
                // le stazioni anche in elenco: chi usa TalkBack non puo' toccare un disegno
                item(key = "titolo-stazioni") { Text(TestiMappaRete.STAZIONI, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp)) }
                items(MappaRete.inElenco(disegno), key = { "s-" + it.nome + it.x + "-" + it.y }) { s ->
                    Text(
                        s.nome + if (s.chiusa) " · " + tx("chiusa") else "",
                        color = if (s.chiusa) Accento else Testo,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable { apri(s) }.semantics { contentDescription = s.perVoce }.padding(vertical = 10.dp).testTag("stazione-rete"),
                    )
                }
            }
        }
    }
}

@Composable
private fun RigaRete(nome: String, testo: String, ferma: Boolean) {
    Card(colors = CardDefaults.cardColors(containerColor = if (ferma) AccentoFondo else Superficie), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().testTag("linea-rete")) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp).semantics(mergeDescendants = true) { }) {
            Text(nome, fontWeight = FontWeight.Bold)
            Text(testo, style = MaterialTheme.typography.bodySmall, color = Secondario)
        }
    }
}

/** Quanto si puo' ingrandire rispetto al foglio intero. */
private const val INGRANDIMENTO = 6f

/** Aprendola si vede il centro, con le scritte gia' leggibili. */
private const val ALL_INIZIO = 2.6f

@Composable
private fun FoglioRete(d: DisegnoMappa, modifier: Modifier, tocca: (StazioneMappa) -> Unit) {
    val scura = LocalTavolozza.current === TavolozzaScura
    val foglio = remember(scura) { FoglioMappa(scura) }
    val densita = LocalDensity.current.density
    var spazio by remember { mutableStateOf(IntSize.Zero) }
    var zoom by rememberSaveable { mutableFloatStateOf(ALL_INIZIO) }
    // il punto del foglio che sta al centro dello schermo
    var cx by rememberSaveable { mutableFloatStateOf(600f) }
    var cy by rememberSaveable { mutableFloatStateOf(590f) }
    val larghezza = d.larghezza.toFloat()
    val altezza = d.altezza.toFloat()
    fun scala(z: Float = zoom): Float = if (spazio == IntSize.Zero) 1f else minOf(spazio.width / larghezza, spazio.height / altezza) * z
    fun ferma() {
        val s = scala()
        val mx = (spazio.width / 2f / s).coerceAtMost(larghezza / 2)
        val my = (spazio.height / 2f / s).coerceAtMost(altezza / 2)
        cx = cx.coerceIn(mx, larghezza - mx)
        cy = cy.coerceIn(my, altezza - my)
    }
    val disegno by androidx.compose.runtime.rememberUpdatedState(d)
    Box(
        modifier
            .background(foglio.fondo)
            .clipToBounds()
            .onSizeChanged {
                spazio = it
                ferma()
            }
            .testTag("mappa-rete")
            .semantics { contentDescription = TestiMappaRete.TITOLO + ". " + TestiMappaRete.TOCCA }
            .pointerInput(Unit) {
                detectTransformGestures { centro, spostamento, ingrandisci, _ ->
                    val s0 = scala()
                    val prima = zoom
                    zoom = (zoom * ingrandisci).coerceIn(1f, INGRANDIMENTO)
                    val s1 = scala()
                    // il punto sotto le dita resta sotto le dita
                    val dx = centro.x - spazio.width / 2f
                    val dy = centro.y - spazio.height / 2f
                    if (prima != zoom) {
                        cx += dx / s0 - dx / s1
                        cy += dy / s0 - dy / s1
                    }
                    cx -= spostamento.x / s1
                    cy -= spostamento.y / s1
                    ferma()
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = { p ->
                        val s0 = scala()
                        val x = cx + (p.x - spazio.width / 2f) / s0
                        val y = cy + (p.y - spazio.height / 2f) / s0
                        zoom = if (zoom >= INGRANDIMENTO * 0.8f) 1f else (zoom * 1.8f).coerceAtMost(INGRANDIMENTO)
                        val s1 = scala()
                        cx = x - (p.x - spazio.width / 2f) / s1
                        cy = y - (p.y - spazio.height / 2f) / s1
                        ferma()
                    },
                ) { p ->
                    val s = scala()
                    val x = cx + (p.x - spazio.width / 2f) / s
                    val y = cy + (p.y - spazio.height / 2f) / s
                    // un polpastrello: 26 dp intorno
                    MappaRete.tocca(disegno, x.toDouble(), y.toDouble(), (26 * densita / s).toDouble())?.let(tocca)
                }
            },
    ) {
        val pennello = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
        val forme = remember(d) { d.tracce.map { via(it.punti) } }
        val tevere = remember(d) { via(d.tevere) }
        Canvas(Modifier.fillMaxSize()) {
            val s = scala()
            withTransform({
                translate(size.width / 2 - cx * s, size.height / 2 - cy * s)
                scale(s, s, Offset.Zero)
            }) {
                drawPath(tevere, foglio.acqua, style = Stroke(16f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                d.tracce.forEachIndexed { i, t ->
                    drawPath(
                        forme[i], Color(coloreSulFoglio(t.colore, foglio.scuro)),
                        style = Stroke(t.spessore.toFloat(), cap = if (t.ferma) StrokeCap.Butt else StrokeCap.Round, join = StrokeJoin.Round, pathEffect = if (t.ferma) PathEffect.dashPathEffect(floatArrayOf(6f, 5f)) else null),
                    )
                }
                for (st in d.stazioni) if (!st.tram && st.colore != 0L) {
                    drawCircle(foglio.fondo, st.raggio.toFloat(), Offset(st.x.toFloat(), st.y.toFloat()))
                    drawCircle(Color(coloreSulFoglio(st.colore, foglio.scuro)), st.raggio.toFloat(), Offset(st.x.toFloat(), st.y.toFloat()), style = Stroke(1.7f))
                }
                for (c in d.scambi) {
                    // una riga lunga zero non si disegna
                    val a = Offset(c.x1.toFloat(), c.y1.toFloat())
                    val b = Offset(c.x2.toFloat(), c.y2.toFloat() + 0.01f)
                    drawLine(foglio.testo, a, b, 17f, StrokeCap.Round)
                    drawLine(foglio.fondo, a, b, 12f, StrokeCap.Round)
                }
                for (st in d.stazioni) if (st.tram) {
                    val r = st.raggio.toFloat()
                    val angolo = Offset(st.x.toFloat() - r, st.y.toFloat() - r)
                    drawRect(foglio.fondo, angolo, Size(2 * r, 2 * r))
                    drawRect(Color(coloreSulFoglio(st.colore, foglio.scuro)), angolo, Size(2 * r, 2 * r), style = Stroke(1.6f))
                }
                for (st in d.stazioni) if (st.chiusa) {
                    val x = st.x.toFloat()
                    val y = st.y.toFloat()
                    drawLine(foglio.rosso, Offset(x - 7, y - 7), Offset(x + 7, y + 7), 3.4f, StrokeCap.Round)
                    drawLine(foglio.rosso, Offset(x - 7, y + 7), Offset(x + 7, y - 7), 3.4f, StrokeCap.Round)
                }
                for (st in d.stazioni) st.scritta?.let { scrivi(it, foglio, pennello) }
                for (t in d.scritte) scrivi(t, foglio, pennello)
                for (t in d.targhe) {
                    val angolo = Offset((t.x - t.larghezza / 2).toFloat(), t.y.toFloat() - 10)
                    val misura = Size(t.larghezza.toFloat(), 20f)
                    drawRoundRect(if (t.ferma) foglio.fondo else Color(coloreSulFoglio(t.colore, foglio.scuro)), angolo, misura, CornerRadius(5f))
                    if (t.ferma) drawRoundRect(foglio.rosso, angolo, misura, CornerRadius(5f), style = Stroke(2f))
                    pennello.reset()
                    pennello.isAntiAlias = true
                    pennello.typeface = Typeface.DEFAULT_BOLD
                    pennello.textSize = 12.5f
                    pennello.textAlign = Paint.Align.CENTER
                    pennello.color = (if (t.ferma) foglio.rosso else Color(t.coloreTesto)).toArgb()
                    drawIntoCanvas { it.nativeCanvas.drawText(t.testo, t.x.toFloat(), t.y.toFloat() + 4.5f, pennello) }
                }
            }
        }
    }
}

private fun via(p: List<PuntoMappa>): Path = Path().apply {
    p.forEachIndexed { i, q -> if (i == 0) moveTo(q.x.toFloat(), q.y.toFloat()) else lineTo(q.x.toFloat(), q.y.toFloat()) }
}

private fun DrawScope.scrivi(t: ScrittaMappa, foglio: FoglioMappa, p: Paint) {
    p.reset()
    p.isAntiAlias = true
    p.typeface = if (t.peso >= 600) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
    p.textSize = t.corpo.toFloat()
    p.textAlign = when (t.lato) { "d" -> Paint.Align.LEFT; "s" -> Paint.Align.RIGHT; else -> Paint.Align.CENTER }
    drawIntoCanvas { tela ->
        t.righe.forEachIndexed { i, r ->
            val y = (t.y + i * (t.corpo + 0.5)).toFloat()
            // un alone del colore del foglio: la scritta si legge anche sopra una linea
            p.style = Paint.Style.STROKE
            p.strokeWidth = 3f
            p.strokeJoin = Paint.Join.ROUND
            p.color = foglio.fondo.toArgb()
            tela.nativeCanvas.drawText(r, t.x.toFloat(), y, p)
            p.style = Paint.Style.FILL
            p.color = (if (t.tenue) foglio.tenue else foglio.testo).toArgb()
            tela.nativeCanvas.drawText(r, t.x.toFloat(), y, p)
        }
    }
}
