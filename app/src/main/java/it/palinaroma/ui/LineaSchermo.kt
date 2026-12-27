@file:OptIn(ExperimentalMaterial3Api::class)

package it.palinaroma.ui

import android.graphics.DashPathEffect
import android.graphics.Paint
import android.location.Location
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.PaddingValues
import it.palinaroma.dati.TestiPartenze
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import it.palinaroma.dati.SchedaAvviso
import it.palinaroma.dati.affidabilitaLinea
import it.palinaroma.dati.AffidabilitaLinea
import it.palinaroma.dati.avvisiPerLinea
import it.palinaroma.dati.FermataSospesa
import it.palinaroma.dati.StoricoLinea
import it.palinaroma.dati.fermateSospese
import it.palinaroma.dati.storicoPerLinea
import it.palinaroma.dati.titoloLinea
import androidx.compose.ui.text.style.TextDecoration
import it.palinaroma.dati.Archivio
import it.palinaroma.dati.tx
import it.palinaroma.dati.METRI_FUORI_PERCORSO
import it.palinaroma.dati.VettureLette
import it.palinaroma.dati.chiaveMezzo
import it.palinaroma.dati.fermatePerDirezione
import it.palinaroma.dati.leggiVettureLinea
import it.palinaroma.dati.lineaConVetture
import it.palinaroma.dati.lontananzeVetture
import it.palinaroma.dati.schedaVettura
import it.palinaroma.dati.testoFermataVicinaLinea
import it.palinaroma.dati.testoSenzaGps
import it.palinaroma.dati.testoVetture
import it.palinaroma.dati.BusOne
import it.palinaroma.dati.conDirezione
import it.palinaroma.dati.Rete
import it.palinaroma.dati.Fermata
import it.palinaroma.dati.MezzoRT
import it.palinaroma.dati.Punto
import it.palinaroma.dati.TempoReale
import it.palinaroma.dati.distanzaDalTracciato
import it.palinaroma.dati.distanzaMetri
import it.palinaroma.dati.etaRilevamento
import it.palinaroma.dati.completaMezzi
import it.palinaroma.dati.vettureDellaLinea
import it.palinaroma.dati.mezzoDellaCorsa
import it.palinaroma.dati.stessoCodice
import it.palinaroma.dati.testoMetri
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
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.heightIn

/**
 * Linea sulla mappa con le vetture rilevate via GPS. Se si arriva da una fermata,
 * [corsaEvidenziata] e' la corsa attesa: la sua vettura e' in evidenza.
 */
@Composable
fun LineaSchermo(
    lineaId: String,
    direzioneIniziale: Int?,
    corsaEvidenziata: String?,
    fermataEvidenziata: String?,
    indietro: () -> Unit,
    apriFermata: (String) -> Unit,
    apriPartenze: (String, Int) -> Unit = { _, _ -> },
) {
    val orario by Archivio.orario.collectAsStateWithLifecycle()
    val o = orario
    val linea = remember(o, lineaId) { o?.linea(lineaId) }
    val avvisiRoma by produceState(initialValue = emptyList<SchedaAvviso>(), lineaId) { value = avvisiPerLinea(lineaId) }
    // di solito a quest'ora: quante corse in orario e il ritardo medio (dal tempo reale delle ultime settimane)
    val affidabilita by produceState<AffidabilitaLinea?>(initialValue = null, lineaId) { value = affidabilitaLinea(lineaId) }
    // il telefono si ricorda le linee che apri: se sono tante volte, arrivano gli avvisi
    LaunchedEffect(lineaId) { Archivio.registraLinee(listOf(lineaId)) }
    val percorsi = remember(o, lineaId) { o?.percorsi(lineaId).orEmpty() }
    var direzione by rememberSaveable { mutableStateOf(direzioneIniziale) }
    val percorso = percorsi.firstOrNull { it.direzione == direzione } ?: percorsi.firstOrNull()
    // le fermate dove adesso non ferma (deviata, o la stazione chiusa), con la piu' vicina buona
    val sospese by produceState(initialValue = emptyMap<String, FermataSospesa>(), o, lineaId, percorso?.direzione) {
        val orarioAperto = o ?: return@produceState
        val dir = percorso?.direzione ?: return@produceState
        value = fermateSospese(orarioAperto, lineaId, dir, System.currentTimeMillis()).associateBy { it.fermataId }
    }
    // metro, ferrovie e tram: quante volte si sono fermati nell'ultimo mese
    val storico by produceState<StoricoLinea?>(initialValue = null, lineaId) { value = storicoPerLinea(lineaId, System.currentTimeMillis()) }
    val fermate = remember(o, lineaId, percorso) {
        if (o != null && percorso != null) o.fermateDelPercorso(lineaId, percorso.direzione) else emptyList()
    }
    val forma = remember(o, percorso, fermate) {
        val tracciato = if (o != null && percorso != null) o.forma(percorso.forma) else emptyList()
        if (tracciato.size >= 2) tracciato else fermate.map { Punto(it.lat, it.lon) }
    }
    // il tracciato dell'altra direzione: spesso passa per strade diverse
    val formaAltra = remember(o, lineaId, percorsi, percorso) {
        val altro = percorsi.firstOrNull { it.direzione != percorso?.direzione }
        if (o == null || altro == null) {
            emptyList()
        } else {
            o.forma(altro.forma).takeIf { it.size >= 2 }
                ?: o.fermateDelPercorso(lineaId, altro.direzione).map { Punto(it.lat, it.lon) }
        }
    }
    val fermataAttesa = remember(o, fermataEvidenziata) { fermataEvidenziata?.let { o?.fermata(it) } }

    // "sei qui": la posizione del telefono sulla mappa
    val seiQui = rememberSeiQui()
    val miaPosizione = seiQui.posizione
    val fermataVicina = remember(miaPosizione, fermate) {
        miaPosizione?.let { p ->
            fermate.map { it to distanzaMetri(p.latitude, p.longitude, it.lat, it.lon) }.minByOrNull { it.second }
        }
    }

    // le vetture lette (il calcolo e' nel motore condiviso con l'iPhone)
    var vetture by remember { mutableStateOf(VettureLette()) }
    val mezzi = vetture.inDirezione
    val altre = vetture.altre
    val evidenziato = vetture.evidenziato
    val arrivoAtteso = vetture.arrivoAtteso
    val aggiornatoAlle = vetture.aggiornatoAlle
    // Roma: il feed di Roma Mobilita' si legge ma non ha nessuna corsa (o e' fermo)
    val romaFerma = vetture.romaFerma
    var caricato by remember { mutableStateOf(false) }
    var adesso by remember { mutableLongStateOf(System.currentTimeMillis() / 1000) }
    var selezionato by remember { mutableStateOf<String?>(null) }

    val ciclo = LocalLifecycleOwner.current
    // le vetture con il GPS: Roma da Roma Mobilita', i bus Cotral da BusOne; per i treni solo il percorso
    val conVetture = lineaConVetture(lineaId)
    // Cotral non ha le corse nell'orario dell'app: la direzione dei bus si ricava dalle fermate
    val perDirezione = remember(o, lineaId, percorsi) {
        if (o == null) emptyMap() else fermatePerDirezione(o, lineaId, percorsi)
    }
    LaunchedEffect(lineaId, percorso?.direzione, o) {
        if (!conVetture) {
            caricato = true
            return@LaunchedEffect
        }
        ciclo.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                try {
                    vetture = leggiVettureLinea(
                        o, lineaId, linea?.nome, percorso?.direzione, perDirezione,
                        corsaEvidenziata, fermataEvidenziata, vetture,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // senza rete restano gli ultimi mezzi noti
                }
                caricato = true
                delay(15_000)
            }
        }
    }
    LaunchedEffect(Unit) {
        while (true) {
            adesso = System.currentTimeMillis() / 1000
            delay(5_000)
        }
    }

    val cambiaDirezione: () -> Unit = {
        val i = percorsi.indexOfFirst { it.direzione == percorso?.direzione }
        if (percorsi.size > 1) {
            direzione = percorsi[(i + 1) % percorsi.size].direzione
            selezionato = null
        }
    }

    // quanto dista ogni vettura dal tracciato piu' vicino tra le due direzioni.
    // Non per Cotral: i bus non hanno il tracciato stradale e la linea unisce le
    // fermate in linea retta, da cui un bus extraurbano si allontana di continuo
    val lontananze: Map<String, Double> = remember(mezzi, altre, evidenziato, forma, formaAltra) {
        lontananzeVetture(lineaId, mezzi + altre + listOfNotNull(evidenziato), forma, formaAltra)
    }
    val fuoriPercorso: Set<String> = lontananze.filterValues { it > METRI_FUORI_PERCORSO }.keys

    // la vettura mostrata nella scheda: quella toccata, altrimenti quella attesa
    val inScheda = selezionato?.let { id -> (mezzi + altre + listOfNotNull(evidenziato)).firstOrNull { it.chiave() == id } }
        ?: evidenziato

    Scaffold(
        topBar = {
            BarraSuperiore(
                titolo = titoloLinea(lineaId, linea?.nome ?: lineaId),
                sottotitolo = percorso?.capolinea?.takeIf { it.isNotEmpty() }?.let { tx("verso {0}", it) }
                    ?: linea?.descrizione,
                indietro = indietro,
                azioni = {
                    CampanellaLinea(lineaId, o)
                    if (percorsi.size > 1) {
                        IconButton(
                            onClick = cambiaDirezione,
                            modifier = Modifier.semantics { contentDescription = tx("Cambia direzione") },
                        ) {
                            Text(
                                "⇄",
                                color = Testo,
                                style = MaterialTheme.typography.titleLarge,
                                modifier = Modifier.clearAndSetSemantics { },
                            )
                        }
                    }
                },
            )
        },
    ) { margini ->
        Column(
            Modifier
                .padding(margini)
                .fillMaxSize(),
        ) {
            if (percorso != null) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(Superficie)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(tx("Direzione").uppercase(), style = MaterialTheme.typography.labelSmall, color = Secondario)
                        Text(
                            "→ " + percorso.capolinea.ifEmpty { tx("Direzione {0}", percorso.direzione + 1) },
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (percorsi.size == 1) {
                            Text(
                                tx("Nell'orario questa linea ha una sola direzione (per esempio è circolare)."),
                                style = MaterialTheme.typography.bodySmall,
                                color = Secondario,
                            )
                        }
                        // l'orario di tutte le partenze dal capolinea, ora per ora
                        TextButton(
                            onClick = { apriPartenze(lineaId, percorso.direzione) },
                            contentPadding = PaddingValues(0.dp),
                            modifier = Modifier.testTag("apri-partenze"),
                        ) { Text(TestiPartenze.DAL_CAPOLINEA, color = Accento) }
                    }
                    if (percorsi.size > 1) {
                        Button(
                            onClick = cambiaDirezione,
                            colors = ButtonDefaults.buttonColors(containerColor = Oro, contentColor = Inchiostro),
                            modifier = Modifier.padding(start = 12.dp),
                        ) {
                            Text("⇄ ", modifier = Modifier.clearAndSetSemantics { })
                            Text(tx("Cambia"))
                        }
                    }
                }
                HorizontalDivider(color = Divisore)
            }
            if (percorsi.size > 2) {
                Row(
                    Modifier
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    percorsi.forEach { p ->
                        FilterChip(
                            selected = p.direzione == percorso?.direzione,
                            onClick = {
                                direzione = p.direzione
                                selezionato = null
                            },
                            label = {
                                Text(
                                    "→ " + p.capolinea.ifEmpty { tx("Direzione {0}", p.direzione + 1) },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = Oro,
                                selectedLabelColor = Inchiostro,
                            ),
                        )
                    }
                }
            }
            if (percorso == null) {
                Text(
                    tx("Per questa linea l'orario non ha un percorso."),
                    color = Secondario,
                    modifier = Modifier.padding(16.dp),
                )
                return@Column
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .weight(1.25f),
            ) {
                MappaLinea(
                    nomeLinea = linea?.nome ?: lineaId,
                    forma = forma,
                    formaAltra = formaAltra,
                    fuoriPercorso = fuoriPercorso,
                    fermate = fermate,
                    mezzi = mezzi,
                    altre = altre,
                    evidenziato = evidenziato,
                    fermataAttesa = fermataAttesa,
                    adesso = adesso,
                    apriFermata = apriFermata,
                    seleziona = { selezionato = it.chiave() },
                    miaPosizione = miaPosizione,
                    richiestaCentra = seiQui.richiestaCentra,
                    modifier = Modifier.fillMaxSize(),
                )
                ComandiSeiQui(seiQui)
                when {
                    inScheda != null -> SchedaVettura(
                        mezzo = inScheda,
                        nomeLinea = linea?.nome ?: lineaId,
                        attesa = inScheda.chiave() == evidenziato?.chiave(),
                        altraDirezione = altre.any { it.chiave() == inScheda.chiave() },
                        mostraQuellaDirezione = cambiaDirezione,
                        distanzaPercorso = lontananze[inScheda.chiave()]?.takeIf { it > METRI_FUORI_PERCORSO },
                        fermata = fermataAttesa,
                        arrivo = arrivoAtteso,
                        adesso = adesso,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(10.dp),
                    )
                    corsaEvidenziata != null && caricato && conVetture -> SchedaSenzaGps(
                        fermata = fermataAttesa,
                        arrivo = arrivoAtteso,
                        adesso = adesso,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(10.dp),
                    )
                }
            }
            Row(
                Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(10.dp)
                        .background(Oro, CircleShape),
                )
                Text(
                    testoVetture(lineaId, mezzi.size, altre.size, caricato, romaFerma, aggiornatoAlle),
                    style = MaterialTheme.typography.bodySmall,
                    color = Secondario,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
            fermataVicina?.let { (f, metri) ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { apriFermata(f.id) }
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier
                            .size(10.dp)
                            .background(BluPosizione, CircleShape),
                    )
                    Text(
                        testoFermataVicinaLinea(f.nome, metri),
                        style = MaterialTheme.typography.bodySmall,
                        color = BluPosizioneTesto,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }
            LazyColumn(
                Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                // quello che arriva dopo dalla rete va sotto questa riga: senza, l'elenco resterebbe
                // fermo sulla prima fermata e lo si vedrebbe solo scorrendo in su
                item(key = "cima") { Spacer(Modifier.height(1.dp)) }
                // la linea ferma o una stazione chiusa adesso: prima di tutto
                val ferme = avvisiRoma.filter { it.ferma }
                if (ferme.isNotEmpty()) {
                    item(key = "ferma") { SchedaAvvisiRoma(ferme, Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) }
                }
                affidabilita?.let { a ->
                    item(key = "affidabilita") {
                        Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp).testTag("affidabilita")) {
                            Text(a.testo, style = MaterialTheme.typography.bodySmall, color = Testo)
                            Text(a.fonte, style = MaterialTheme.typography.labelSmall, color = Secondario)
                        }
                    }
                }
                if (Rete.di(lineaId) == Rete.ROMA) item(key = "pagella") { SchedaPagella(lineaId, linea?.nome ?: lineaId, Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) }
                storico?.let { s -> item(key = "storico") { SchedaStorico(s) } }
                itemsIndexed(fermate, key = { i, f -> "$i-${f.id}" }) { i, f ->
                    RigaPercorso(
                        f,
                        sospesa = sospese[f.id]?.testo,
                        prima = i == 0,
                        ultima = i == fermate.lastIndex,
                        attesa = fermataAttesa?.id == f.id,
                    ) { apriFermata(f.id) }
                }
                // gli altri avvisi di Roma Mobilita' dopo il percorso, che resta in cima
                val altri = avvisiRoma.filter { !it.ferma }
                if (altri.isNotEmpty()) {
                    item(key = "avvisi") { SchedaAvvisiRoma(altri, Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) }
                }
            }
        }
    }
}

/** Scheda sopra la mappa: quale vettura, da quanto e' stata rilevata, quando arriva. */
@Composable
private fun SchedaVettura(
    mezzo: MezzoRT,
    nomeLinea: String,
    attesa: Boolean,
    altraDirezione: Boolean,
    mostraQuellaDirezione: () -> Unit,
    distanzaPercorso: Double?,
    fermata: Fermata?,
    arrivo: Long?,
    adesso: Long,
    modifier: Modifier,
) {
    val scheda = schedaVettura(mezzo, attesa, altraDirezione, distanzaPercorso, fermata, arrivo, adesso)
    Card(
        colors = CardDefaults.cardColors(containerColor = Superficie),
        shape = RoundedCornerShape(14.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 6.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(40.dp)
                    .background(if (attesa) Porpora else Oro, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    nomeLinea,
                    color = if (attesa) Color.White else Inchiostro,
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                )
            }
            Column(Modifier.padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(scheda.titolo, fontWeight = FontWeight.Bold)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FonteTempo(tracciato = true)
                    Text(
                        " " + scheda.rilevata,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (scheda.vecchia) Accento else Secondario,
                    )
                }
                scheda.avvisi.forEach { avviso ->
                    Text(avviso, style = MaterialTheme.typography.bodySmall, color = Accento)
                }
                scheda.altraDirezione?.let { testo ->
                    Text(
                        testo,
                        style = MaterialTheme.typography.bodySmall,
                        color = Accento,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clickable(onClick = mostraQuellaDirezione),
                    )
                }
                scheda.arrivo?.let { testo ->
                    Text(
                        testo,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** La corsa attesa non ha una vettura con il GPS: il tempo e' quello dell'orario. */
@Composable
private fun SchedaSenzaGps(fermata: Fermata?, arrivo: Long?, adesso: Long, modifier: Modifier) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Superficie),
        shape = RoundedCornerShape(14.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 6.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                FonteTempo(tracciato = false)
                Text(
                    "  " + tx("La tua corsa non ha una posizione GPS"),
                    fontWeight = FontWeight.Bold,
                )
            }
            Text(
                testoSenzaGps(fermata, arrivo, adesso),
                style = MaterialTheme.typography.bodySmall,
                color = Secondario,
            )
        }
    }
}

/** Una fermata nell'elenco del percorso, con la linea porpora a sinistra. */
@Composable
private fun RigaPercorso(fermata: Fermata, sospesa: String?, prima: Boolean, ultima: Boolean, attesa: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            // con i caratteri grandi la riga cresce (e la linea a sinistra con lei)
            .heightIn(min = 52.dp)
            .height(IntrinsicSize.Min)
            .background(if (attesa) AccentoFondo else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(start = 16.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .width(24.dp)
                .fillMaxHeight(),
            contentAlignment = Alignment.Center,
        ) {
            Column(Modifier.fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier
                        .width(4.dp)
                        .weight(1f)
                        .background(if (prima) Color.Transparent else Accento),
                )
                Box(
                    Modifier
                        .weight(1f)
                        .width(4.dp)
                        .background(if (ultima) Color.Transparent else Accento),
                )
            }
            Box(
                Modifier
                    .size(if (attesa) 18.dp else 14.dp)
                    .background(Superficie, CircleShape)
                    .padding(3.dp)
                    .background(if (attesa) Oro else Accento, CircleShape),
            )
        }
        Column(Modifier.padding(start = 12.dp)) {
            Text(
                fermata.nome,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontWeight = if (attesa) FontWeight.Bold else FontWeight.Normal,
                color = if (sospesa != null) Secondario else Testo,
                textDecoration = if (sospesa != null) TextDecoration.LineThrough else null,
            )
            if (sospesa != null) {
                Text(sospesa, style = MaterialTheme.typography.bodySmall, color = Accento, modifier = Modifier.testTag("fermata-sospesa"))
            }
            Text(
                tx("Palina {0}", fermata.codice) + if (attesa) " · " + tx("la tua fermata") else "",
                style = MaterialTheme.typography.bodySmall,
                color = Secondario,
            )
        }
    }
}

private fun cerchio(riempimento: Int, bordo: Int, lato: Int): Drawable =
    GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(riempimento)
        setStroke(maxOf(2, lato / 6), bordo)
        setSize(lato, lato)
    }

/** Mappa OpenStreetMap con tracciato, fermate e vetture in tempo reale. */
@Composable
private fun MappaLinea(
    nomeLinea: String,
    forma: List<Punto>,
    formaAltra: List<Punto>,
    fuoriPercorso: Set<String>,
    fermate: List<Fermata>,
    mezzi: List<MezzoRT>,
    altre: List<MezzoRT>,
    evidenziato: MezzoRT?,
    fermataAttesa: Fermata?,
    adesso: Long,
    apriFermata: (String) -> Unit,
    seleziona: (MezzoRT) -> Unit,
    miaPosizione: Location?,
    richiestaCentra: Int,
    modifier: Modifier,
) {
    val context = LocalContext.current
    val densita = LocalDensity.current.density
    val mappa = remember {
        MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            controller.setZoom(12.0)
            controller.setCenter(GeoPoint(41.9028, 12.4964))
        }
    }
    val iconaFermata = remember { cerchio(android.graphics.Color.WHITE, Porpora.toArgb(), (12 * densita).toInt()) }
    val iconaAttesa = remember { cerchio(Oro.toArgb(), Porpora.toArgb(), (20 * densita).toInt()) }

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

    // Tracciati e fermate cambiano solo con la direzione: si preparano una volta,
    // non a ogni aggiornamento delle vetture o della posizione (ogni pochi secondi).
    val apriFermataAttuale by rememberUpdatedState(apriFermata)
    val fissi: List<Overlay> = remember(mappa, forma, formaAltra, fermate, fermataAttesa?.id) {
        buildList<Overlay> {
            if (formaAltra.size >= 2) {
                add(Polyline(mappa).apply {
                    setPoints(formaAltra.map { GeoPoint(it.lat, it.lon) })
                    outlinePaint.color = GrigioMappa.copy(alpha = 0.55f).toArgb()
                    outlinePaint.strokeWidth = 3 * densita
                    outlinePaint.strokeCap = Paint.Cap.ROUND
                    outlinePaint.pathEffect = DashPathEffect(floatArrayOf(6 * densita, 6 * densita), 0f)
                })
            }
            if (forma.size >= 2) {
                add(Polyline(mappa).apply {
                    setPoints(forma.map { GeoPoint(it.lat, it.lon) })
                    outlinePaint.color = Porpora.copy(alpha = 0.75f).toArgb()
                    outlinePaint.strokeWidth = 5 * densita
                    outlinePaint.strokeCap = Paint.Cap.ROUND
                })
            }
            fermate.forEach { f ->
                add(Marker(mappa).apply {
                    position = GeoPoint(f.lat, f.lon)
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                    icon = if (f.id == fermataAttesa?.id) iconaAttesa else iconaFermata
                    title = f.nome
                    setOnMarkerClickListener { _, _ ->
                        apriFermataAttuale(f.id)
                        true
                    }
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
        // le vetture sopra a tutto; quella attesa per ultima, cosi' resta in cima
        // prima quelle dell'altra direzione, in grigio e sotto alle altre
        altre.filter { it.chiave() != evidenziato?.chiave() }.forEach { v ->
            val vecchia = (v.rilevato > 0 && adesso - v.rilevato > SECONDI_POSIZIONE_VECCHIA) || v.chiave() in fuoriPercorso
            m.overlays.add(Marker(m).apply {
                position = GeoPoint(v.lat, v.lon)
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                icon = iconaVettura(m.context.resources, nomeLinea, v.rotta, false, vecchia, densita, altraDirezione = true)
                setOnMarkerClickListener { _, _ ->
                    seleziona(v)
                    true
                }
            })
        }
        val vetture = mezzi.filter { it.chiave() != evidenziato?.chiave() } + listOfNotNull(evidenziato)
        vetture.forEach { v ->
            val attesa = v.chiave() == evidenziato?.chiave()
            val vecchia = (v.rilevato > 0 && adesso - v.rilevato > SECONDI_POSIZIONE_VECCHIA) || v.chiave() in fuoriPercorso
            m.overlays.add(Marker(m).apply {
                position = GeoPoint(v.lat, v.lon)
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                icon = iconaVettura(m.context.resources, nomeLinea, v.rotta, attesa, vecchia, densita)
                setOnMarkerClickListener { _, _ ->
                    seleziona(v)
                    true
                }
            })
        }
        m.overlays.add(diritti)
        m.invalidate()
    })

    // inquadra il tracciato; quando compare la vettura attesa, inquadra lei e la fermata
    var inquadrataVettura by remember { mutableStateOf(false) }
    // centra su di te quando si preme il pulsante (anche se la posizione arriva dopo)
    var centrataPer by remember { mutableIntStateOf(0) }
    LaunchedEffect(richiestaCentra, miaPosizione != null) {
        val p = miaPosizione ?: return@LaunchedEffect
        if (richiestaCentra > centrataPer) {
            centrataPer = richiestaCentra
            centraSu(mappa, p)
        }
    }

    LaunchedEffect(forma, evidenziato != null) {
        val punti = if (evidenziato != null && fermataAttesa != null && !inquadrataVettura) {
            inquadrataVettura = true
            listOf(GeoPoint(evidenziato.lat, evidenziato.lon), GeoPoint(fermataAttesa.lat, fermataAttesa.lon))
        } else if (!inquadrataVettura) {
            forma.map { GeoPoint(it.lat, it.lon) }
        } else {
            emptyList()
        }
        if (punti.size < 2) return@LaunchedEffect
        val riquadro = BoundingBox.fromGeoPoints(punti)
        fun inquadra() {
            // su una mappa bassa (schermo in orizzontale) un margine fisso non lascerebbe spazio
            val margine = minOf((56 * densita).toInt(), minOf(mappa.width, mappa.height) / 5)
            if (riquadro.latitudeSpan < 0.002 && riquadro.longitudeSpanWithDateLine < 0.002) {
                mappa.controller.setZoom(17.0)
                mappa.controller.setCenter(riquadro.centerWithDateLine)
            } else {
                mappa.zoomToBoundingBox(riquadro, false, margine)
            }
        }
        if (mappa.width > 0 && mappa.height > 0) {
            inquadra()
        } else {
            mappa.addOnFirstLayoutListener { _, _, _, _, _ -> inquadra() }
        }
    }
}

/** Oltre questa distanza dal tracciato una vettura si segnala come fuori percorso. */

/** Per riconoscere una vettura anche quando il feed non ne indica la corsa. */
private fun MezzoRT.chiave(): String = chiaveMezzo(this)
