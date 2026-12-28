package it.palinaroma.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import it.palinaroma.dati.Archivio
import it.palinaroma.dati.Inquadratura
import it.palinaroma.dati.PalinaLetta
import it.palinaroma.dati.TestiInquadra
import it.palinaroma.dati.tx
import it.palinaroma.dati.ultimaPosizioneNota
import java.util.concurrent.Executors

/*
 * "Inquadra la palina": la fotocamera legge il numero della fermata (con i servizi di Google, nel
 * telefono) e il motore dice quale fermata e' (Inquadra.kt). Le immagini non si salvano.
 */

private fun haFotocamera(context: Context): Boolean = context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)

private fun permessoFotocamera(context: Context): Boolean = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

@Composable
fun InquadraSchermo(indietro: () -> Unit, apriFermata: (String) -> Unit, scriviNumero: () -> Unit) {
    val context = LocalContext.current
    val orario by Archivio.orario.collectAsStateWithLifecycle()
    var permesso by remember { mutableStateOf(permessoFotocamera(context)) }
    var negato by remember { mutableStateOf(false) }
    val chiedi = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { si ->
        permesso = si
        // la seconda volta Android non chiede piu': si puo' dare solo dalle impostazioni
        if (!si && negato) apriImpostazioniApp(context)
        negato = !si
    }
    var letta by remember { mutableStateOf<PalinaLetta?>(null) }
    // aperta la fermata, i fotogrammi ancora in arrivo non la aprono di nuovo
    var aperta by remember { mutableStateOf(false) }
    var guasta by remember { mutableStateOf(!haFotocamera(context)) }
    val inquadratura = remember(orario) { orario?.let { Inquadratura(it) } }
    Scaffold(containerColor = Sfondo, topBar = { BarraSuperiore(TestiInquadra.TITOLO, indietro = indietro) }) { margini ->
        Column(Modifier.padding(margini).fillMaxSize().padding(16.dp).testTag("schermo-inquadra"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(TestiInquadra.SPIEGAZIONE)
            val i = inquadratura
            when {
                guasta -> Text(TestiInquadra.NON_DISPONIBILE, color = Secondario, modifier = Modifier.testTag("senza-fotocamera"))
                !permesso -> {
                    Text(TestiInquadra.PERMESSO, color = Secondario)
                    Button(
                        onClick = { chiedi.launch(Manifest.permission.CAMERA) },
                        colors = ButtonDefaults.buttonColors(containerColor = Oro, contentColor = Inchiostro),
                        modifier = Modifier.testTag("consenti-fotocamera"),
                    ) { Text(TestiInquadra.CONSENTI, fontWeight = FontWeight.Bold) }
                }
                i != null -> Box(Modifier.fillMaxWidth().weight(1f)) {
                    Fotocamera(
                        guarda = { testi ->
                            if (letta == null && !aperta) {
                                val p = ultimaPosizioneNota()
                                val l = i.guarda(testi, p?.latitude ?: Double.NaN, p?.longitude ?: Double.NaN)
                                if (l != null && l.sicura) {
                                    aperta = true
                                    apriFermata(l.fermataId)
                                } else {
                                    letta = l
                                }
                            }
                        },
                        guasta = { guasta = true },
                        modifier = Modifier.fillMaxSize(),
                    )
                    // dove mettere il numero
                    Box(Modifier.align(Alignment.Center).width(240.dp).height(96.dp).border(3.dp, Oro, RoundedCornerShape(16.dp)))
                }
            }
            letta?.let { l ->
                Card(colors = CardDefaults.cardColors(containerColor = Superficie), modifier = Modifier.fillMaxWidth().testTag("palina-letta")) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(TestiInquadra.LONTANA, color = Secondario, style = MaterialTheme.typography.bodySmall)
                        Text(l.nome, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                        Text(tx("Palina {0}", l.numero), color = Secondario)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = { apriFermata(l.fermataId) }) { Text(TestiInquadra.APRI, color = Accento, fontWeight = FontWeight.Bold) }
                            TextButton(onClick = {
                                inquadratura?.ricomincia()
                                letta = null
                            }) { Text(tx("No"), color = Secondario) }
                        }
                    }
                }
            }
            TextButton(onClick = scriviNumero, modifier = Modifier.testTag("scrivi-numero")) { Text(TestiInquadra.SCRIVI, color = Accento) }
            Text(TestiInquadra.PRIVACY, style = MaterialTheme.typography.bodySmall, color = Secondario)
        }
    }
}

/** L'anteprima e la lettura dei testi: un fotogramma per volta, l'ultimo disponibile. */
@Composable
private fun Fotocamera(guarda: (List<String>) -> Unit, guasta: () -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    val ciclo = LocalLifecycleOwner.current
    val guardaAdesso by rememberUpdatedState(guarda)
    val guastaAdesso by rememberUpdatedState(guasta)
    val vista = remember { PreviewView(context).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE } }
    DisposableEffect(ciclo) {
        val lettore = LettoreFotogrammi({ guardaAdesso(it) })
        accendi(context, ciclo, vista, lettore) { guastaAdesso() }
        onDispose {
            lettore.chiudi()
            runCatching { ProcessCameraProvider.getInstance(context).let { if (it.isDone) it.get().unbindAll() } }
        }
    }
    AndroidView(
        factory = { vista },
        modifier = modifier.background(Color.Black, RoundedCornerShape(16.dp)).semantics { contentDescription = TestiInquadra.SPIEGAZIONE },
    )
}

private fun accendi(context: Context, ciclo: LifecycleOwner, vista: PreviewView, lettore: LettoreFotogrammi, guasta: () -> Unit) {
    val futuro = ProcessCameraProvider.getInstance(context)
    futuro.addListener({
        try {
            val fotocamere = futuro.get()
            val anteprima = Preview.Builder().build().also { it.surfaceProvider = vista.surfaceProvider }
            val analisi = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
            analisi.setAnalyzer(lettore.esecutore) { lettore.leggi(it) }
            val quale = if (fotocamere.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)) CameraSelector.DEFAULT_BACK_CAMERA else CameraSelector.DEFAULT_FRONT_CAMERA
            fotocamere.unbindAll()
            fotocamere.bindToLifecycle(ciclo, quale, anteprima, analisi)
        } catch (e: Exception) {
            Log.w("Inquadra", "fotocamera non disponibile", e)
            guasta()
        }
    }, ContextCompat.getMainExecutor(context))
}

/** Riconosce i testi di un fotogramma; quello dopo solo quando ha finito. */
private class LettoreFotogrammi(private val trovati: (List<String>) -> Unit) {
    val esecutore = Executors.newSingleThreadExecutor()
    private val riconosce = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    @Volatile
    private var chiuso = false

    @OptIn(ExperimentalGetImage::class)
    fun leggi(fotogramma: ImageProxy) {
        val immagine = fotogramma.image
        if (chiuso || immagine == null) {
            fotogramma.close()
            return
        }
        // le risposte arrivano sul thread dell'interfaccia; la prima volta Google scarica il lettore e fino ad allora risponde con un errore
        riconosce.process(InputImage.fromMediaImage(immagine, fotogramma.imageInfo.rotationDegrees))
            .addOnSuccessListener { t -> if (!chiuso) trovati(t.textBlocks.flatMap { b -> b.lines.map { it.text } }) }
            .addOnFailureListener { Log.d("Inquadra", "non letto", it) }
            .addOnCompleteListener { fotogramma.close() }
    }

    fun chiudi() {
        chiuso = true
        esecutore.shutdown()
        runCatching { riconosce.close() }
    }
}
