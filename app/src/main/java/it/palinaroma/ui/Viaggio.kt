package it.palinaroma.ui

import android.content.Context
import android.widget.Toast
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import it.palinaroma.avviso.Avvisatore
import it.palinaroma.dati.Archivio
import it.palinaroma.dati.Luogo
import it.palinaroma.dati.Tragitto
import it.palinaroma.dati.precisione
import it.palinaroma.dati.tx
import it.palinaroma.dati.txn
import it.palinaroma.ponte.PassoViaggio
import it.palinaroma.ponte.TestiViaggio
import it.palinaroma.ponte.testoJson
import it.palinaroma.ponte.viaggioDaTragitto
import it.palinaroma.ponte.viaggioPossibile
import kotlinx.coroutines.delay

/*
 * Il viaggio guidato: il pulsante "Guidami" nel dettaglio di un tragitto e la schermata con
 * tutti i passi, quello di adesso in evidenza. Cosa dire e quando lo decide il motore
 * (ponte/Viaggio.kt), uguale sull'iPhone; qui si disegna soltanto.
 */

/** Il testo di un quarto piu' grande: per la modalita' semplice, oltre alla grandezza scelta nel telefono. */
@Composable
fun TestoGrande(si: Boolean = true, contenuto: @Composable () -> Unit) {
    if (!si) return contenuto()
    val d = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(d.density, d.fontScale * 1.25f), content = contenuto)
}

/** Fa partire il viaggio; se non si puo' piu' lo dice. True se e' partito. */
fun cominciaViaggio(context: Context, json: String): Boolean {
    val partito = try {
        Avvisatore.avviaViaggio(context, json) != null
    } catch (_: Exception) {
        false
    }
    if (!partito) Toast.makeText(context, tx("Questo tragitto non è più disponibile: torna indietro e cercalo di nuovo."), Toast.LENGTH_LONG).show()
    return partito
}

/** "Guidami", in cima ai passi di un tragitto. */
@Composable
fun PulsanteGuidami(t: Tragitto, arrivo: Luogo, adessoMs: Long, apriViaggio: () -> Unit) {
    val context = LocalContext.current
    val chiediNotifiche = rememberChiediNotifiche()
    val possibile = viaggioPossibile(t, adessoMs)
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Button(
            onClick = {
                chiediNotifiche()
                if (cominciaViaggio(context, viaggioDaTragitto(t, arrivo, System.currentTimeMillis()).testoJson())) apriViaggio()
            },
            enabled = possibile,
            colors = ButtonDefaults.buttonColors(containerColor = Oro, contentColor = Inchiostro),
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("guidami"),
        ) { Text(TestiViaggio.PARTI, fontWeight = FontWeight.Bold) }
        Text(
            if (possibile) TestiViaggio.PARTI_NOTA else TestiViaggio.TROPPO_PRESTO,
            style = MaterialTheme.typography.bodySmall,
            color = Secondario,
        )
    }
}

@Composable
fun ViaggioSchermo(indietro: () -> Unit, apriScendi: () -> Unit) {
    val context = LocalContext.current
    val semplice by Archivio.semplice.collectAsStateWithLifecycle()
    val stato by Avvisatore.stato.collectAsStateWithLifecycle()
    val scheda = stato?.viaggio
    var visto by remember { mutableStateOf(false) }
    // finito o fermato: la schermata non serve piu'. Alla riapertura dell'app il viaggio torna dopo un momento.
    LaunchedEffect(scheda == null) {
        if (scheda != null) {
            visto = true
        } else {
            delay(if (visto) 300 else 12_000)
            indietro()
        }
    }
    // dove si e', solo con la schermata aperta e il permesso gia' dato: "Sei ancora a Termini?"
    val permesso by rememberPermessoPosizione()
    val posizione = rememberMiaPosizione(permesso && scheda != null)
    LaunchedEffect(posizione?.time) {
        posizione?.let { p -> runCatching { Avvisatore.posizioneViaggio(context, p.latitude, p.longitude, p.precisione().toDouble()) } }
    }
    TestoGrande(semplice) {
        Scaffold(
            topBar = { BarraSuperiore(scheda?.titolo ?: TestiViaggio.TITOLO, sottotitolo = scheda?.arrivi, indietro = indietro) },
        ) { margini ->
            val s = stato
            if (s == null || scheda == null) {
                Column(Modifier.padding(margini).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (!visto) LinearProgressIndicator(color = Accento, trackColor = AccentoFondo, modifier = Modifier.fillMaxWidth())
                    Text(TestiViaggio.NESSUNO, color = Secondario)
                }
                return@Scaffold
            }
            LazyColumn(
                Modifier.padding(margini).fillMaxSize().testTag("viaggio"),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                item(key = "adesso") { SchedaAvvisoInCorso(s, apriScendi, Modifier.padding(bottom = 8.dp)) }
                scheda.nota?.let { nota ->
                    item(key = "nota") {
                        Text(
                            nota,
                            fontWeight = FontWeight.Medium,
                            color = Testo,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 8.dp)
                                .background(AccentoFondo, RoundedCornerShape(14.dp))
                                .padding(12.dp)
                                .testTag("nota-viaggio"),
                        )
                    }
                }
                itemsIndexed(scheda.passi) { i, p -> RigaPasso(p, aperto = i == scheda.adesso) }
                item(key = "arrivo") { PannelloArrivoVivo(s) }
                item(key = "sveglia") {
                    Card(colors = CardDefaults.cardColors(containerColor = Superficie), modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                        SceltaSvegliami(breve = true)
                        HorizontalDivider(color = Divisore, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                        SceltaVoceGuida(breve = true)
                    }
                }
                item(key = "fonte") { Attribuzione() }
            }
        }
    }
}

/** Un passo: dove si e' adesso ha lo sfondo d'accento, quelli fatti sono sbiaditi con la spunta. */
@Composable
fun RigaPasso(p: PassoViaggio, aperto: Boolean, grande: Boolean = false) {
    // le indicazioni del passo di adesso si vedono subito; toccando si aprono o si chiudono
    var mostra by remember(p.titolo, aperto) { mutableStateOf(aperto && p.tipo == "piedi") }
    val adesso = p.stato == "adesso"
    val fondo = if (adesso) Modifier.background(AccentoFondo, RoundedCornerShape(14.dp)) else Modifier
    Row(
        Modifier
            .fillMaxWidth()
            .then(fondo)
            .alpha(if (p.stato == "fatto") 0.55f else 1f)
            .then(if (p.righe.isEmpty()) Modifier else Modifier.clickable { mostra = !mostra })
            .height(IntrinsicSize.Min)
            .padding(horizontal = 10.dp, vertical = 8.dp)
            .testTag("passo-" + p.stato),
    ) {
        Box(
            Modifier.width(6.dp).fillMaxHeight().background(if (p.tipo == "mezzo") Color(p.colore) else Bordo, RoundedCornerShape(3.dp)),
        )
        Column(Modifier.weight(1f).padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(
                Modifier.semantics(mergeDescendants = true) { contentDescription = p.perVoce },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when {
                    p.stato == "fatto" -> Icon(Icons.Filled.Check, contentDescription = null, tint = Secondario)
                    p.tipo == "piedi" -> IconaPiedi(colore = if (adesso) Accento else Secondario, lato = 22.dp)
                    p.tipo == "arrivo" -> PallinoTappa(false, 18.dp)
                    p.linea.isNotEmpty() -> BadgeLinea(p.linea, colore = Color(p.colore))
                }
                Text(
                    p.titolo,
                    fontWeight = FontWeight.Bold,
                    style = if (grande) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge,
                    color = if (adesso) Accento else Testo,
                    modifier = Modifier.weight(1f).clearAndSetSemantics { },
                )
                Text(p.ora, fontWeight = FontWeight.Bold, modifier = Modifier.clearAndSetSemantics { })
            }
            if (p.testo.isNotEmpty()) Text(p.testo, color = Secondario, modifier = Modifier.clearAndSetSemantics { })
            if (p.righe.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        when {
                            p.tipo == "mezzo" -> txn("{0} fermata", "{0} fermate", p.righe.size)
                            mostra -> tx("Nascondi le indicazioni")
                            else -> tx("Indicazioni a piedi")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = Accento,
                    )
                    Icon(if (mostra) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown, contentDescription = null, tint = Accento)
                }
                if (mostra) p.righe.forEach { r -> Text(r, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 2.dp)) }
            }
        }
    }
}
