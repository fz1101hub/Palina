@file:OptIn(ExperimentalLayoutApi::class)

package it.palinaroma.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import it.palinaroma.dati.Abbonamento
import it.palinaroma.dati.Archivio
import it.palinaroma.dati.CartaAbbonamento
import it.palinaroma.dati.TestiAbbonamento
import it.palinaroma.dati.TestiMappaRete
import it.palinaroma.dati.TestiConto
import it.palinaroma.dati.TestiMezziVicini
import it.palinaroma.dati.TastiHome
import it.palinaroma.dati.TestiPulsantiHome
import it.palinaroma.dati.TestiSemplice
import it.palinaroma.dati.abbonamentoNuovo
import it.palinaroma.dati.abbonamentoRinnovato
import it.palinaroma.dati.cartaAbbonamento
import it.palinaroma.dati.conScadenzaUtc
import it.palinaroma.dati.tipiAbbonamento
import it.palinaroma.dati.BarraMese
import it.palinaroma.dati.BigliettoTragitto
import it.palinaroma.dati.CartaBiglietto
import it.palinaroma.dati.Orario
import it.palinaroma.dati.PartenzaAppuntamento
import it.palinaroma.dati.StatoFerro
import it.palinaroma.dati.StatoLineaFerro
import it.palinaroma.dati.TestiBiglietto
import it.palinaroma.dati.OrariNotifiche
import it.palinaroma.dati.TestiCalendario
import it.palinaroma.dati.TestiOrari
import it.palinaroma.dati.TestiDiario
import it.palinaroma.dati.TestiPioggia
import it.palinaroma.dati.TestiStatoMetro
import it.palinaroma.dati.TestiUltimoMezzo
import it.palinaroma.dati.avvisoUltimoMezzo
import it.palinaroma.dati.cartaBiglietto
import it.palinaroma.dati.conPartenzeProgrammate
import it.palinaroma.dati.mesiDelDiario
import it.palinaroma.dati.riassuntoMese
import it.palinaroma.dati.statoFerroAdesso
import it.palinaroma.dati.tipiBiglietto
import it.palinaroma.dati.tx
import it.palinaroma.sfondo.Promemorie
import it.palinaroma.sfondo.Sveglie
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/*
 * Lo stato della metro, il biglietto, l'ultimo mezzo per casa, gli appuntamenti e "Il tuo
 * mese": le schermate e gli interruttori. Testi e calcoli sono nel motore, uguali
 * sull'iPhone.
 */

// --- lo stato della metro

/** Lo stato della metro, ogni cinque minuti finche' la schermata si vede. [giro] cambia per rifarlo subito. */
@Composable
fun rememberStatoFerro(orario: Orario?, giro: Int = 0): StatoFerro? {
    val ciclo = LocalLifecycleOwner.current
    val stato by produceState<StatoFerro?>(initialValue = null, orario, giro) {
        ciclo.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                seRiesce { withContext(Dispatchers.IO) { statoFerroAdesso(orario, System.currentTimeMillis()) } }?.let { value = it }
                delay(5 * 60_000L)
            }
        }
    }
    return stato
}

/** Il bollino di una linea ("A", "MM") con il suo colore. */
@Composable
private fun Bollino(l: StatoLineaFerro, grande: Boolean = false) {
    Box(
        Modifier
            .heightIn(min = if (grande) 34.dp else 22.dp)
            .widthIn(min = if (grande) 46.dp else 26.dp)
            .background(Color(l.colore), RoundedCornerShape(7.dp))
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(l.sigla, color = Color.White, fontWeight = FontWeight.Bold, fontSize = if (grande) 17.sp else 13.sp, maxLines = 1)
    }
}

/**
 * Sotto la ricerca della Home: i pulsanti scelti nelle Impostazioni, nell'ordine scelto, e "Altro" con
 * quelli che restano. Una riga sola, che scorre se non ci sta. [assenti]: quelli che adesso non servono.
 */
@Composable
fun PulsantiHome(stato: StatoFerro?, assenti: Set<String>, apri: (String) -> Unit, scegli: () -> Unit) {
    val scelta by Archivio.pulsanti.collectAsStateWithLifecycle()
    // "Altro" resta fermo a destra: gli altri scorrono
    Row(Modifier.fillMaxWidth().padding(end = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).horizontalScroll(rememberScrollState()).padding(start = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TastiHome.inHome(scelta, assenti).forEach { codice ->
                when (codice) {
                    TastiHome.STATO -> PulsanteStato(stato) { apri(codice) }
                    TastiHome.TIMBRA -> PulsanteTimbra()
                    else -> Pulsante(TastiHome.breve(codice), codice) { apri(codice) }
                }
            }
        }
        PulsanteAltro(TastiHome.inAltro(scelta, assenti), stato, apri, scegli)
    }
}

/** "Metro ✓", o le linee che non vanno. */
@Composable
private fun PulsanteStato(stato: StatoFerro?, apri: () -> Unit) {
    FilterChip(
        selected = false,
        onClick = apri,
        label = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                val brevi = stato?.inBreve.orEmpty()
                Text(TestiStatoMetro.BREVE)
                if (stato != null && brevi.isEmpty()) stato.linee.firstOrNull()?.let { Text(stato.segno, color = coloreStato(it), fontWeight = FontWeight.Bold) }
                brevi.forEach { l ->
                    Bollino(l)
                    Text(l.segno, color = coloreStato(l), fontWeight = FontWeight.Bold)
                }
            }
        },
        colors = FilterChipDefaults.filterChipColors(containerColor = Superficie),
        modifier = Modifier
            .testTag("stato-metro")
            .semantics { contentDescription = listOfNotNull(TestiStatoMetro.TITOLO, stato?.riassunto).joinToString(". ") },
    )
}

/** Quelli che non stanno in Home, e dove si scelgono. "Ho timbrato" chiede quale biglietto nello stesso menu. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun PulsanteAltro(altri: List<String>, stato: StatoFerro?, apri: (String) -> Unit, scegli: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    var timbra by remember { mutableStateOf(false) }
    val chiediNotifiche = rememberChiediNotifiche()
    Box {
        FilterChip(
            selected = false,
            onClick = {
                timbra = false
                menu = true
            },
            label = { Text(TestiPulsantiHome.ALTRO) },
            trailingIcon = { Icon(Icons.Filled.ArrowDropDown, contentDescription = null) },
            colors = FilterChipDefaults.filterChipColors(containerColor = Superficie),
            modifier = Modifier.testTag("altro"),
        )
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, modifier = Modifier.semantics { testTagsAsResourceId = true }) {
            if (timbra) {
                tipiBiglietto().forEach { t ->
                    DropdownMenuItem(
                        text = {
                            Column(Modifier.padding(vertical = 4.dp)) {
                                Text(t.nome, fontWeight = FontWeight.Bold)
                                Text(t.spiegazione, style = MaterialTheme.typography.bodySmall, color = Secondario)
                            }
                        },
                        onClick = {
                            menu = false
                            chiediNotifiche()
                            Archivio.timbra(t.codice)
                        },
                    )
                }
            } else {
                altri.forEach { codice ->
                    DropdownMenuItem(
                        text = { Text(TastiHome.titolo(codice)) },
                        // anche da qui si vede se la metro non va
                        trailingIcon = if (codice != TastiHome.STATO || stato == null) null else ({ stato.inBreve.firstOrNull()?.let { Bollino(it) } ?: Text(stato.segno) }),
                        onClick = {
                            if (codice == TastiHome.TIMBRA) {
                                timbra = true
                            } else {
                                menu = false
                                apri(codice)
                            }
                        },
                        modifier = Modifier.testTag(codice),
                    )
                }
                if (altri.isNotEmpty()) HorizontalDivider(color = Divisore)
                DropdownMenuItem(
                    text = { Text(TestiPulsantiHome.SCEGLI, color = Accento) },
                    onClick = {
                        menu = false
                        scegli()
                    },
                    modifier = Modifier.testTag("scegli-pulsanti"),
                )
            }
        }
    }
}

@Composable
private fun Pulsante(testo: String, tag: String, onClick: () -> Unit) {
    FilterChip(
        selected = false,
        onClick = onClick,
        label = { Text(testo) },
        colors = FilterChipDefaults.filterChipColors(containerColor = Superficie),
        modifier = Modifier.testTag(tag),
    )
}

/** Sul tema scuro i colori dello stato si schiariscono, se no non si leggono. */
@Composable
private fun coloreStato(l: StatoLineaFerro): Color = if (LocalTavolozza.current === TavolozzaScura) {
    when (l.codice) {
        "regolare" -> Color(0xFF81C784)
        "avviso", "stazione" -> Oro
        "ferma" -> Color(0xFFEF9A9A)
        else -> Secondario
    }
} else {
    Color(l.coloreStato)
}

@Composable
fun StatoMetroSchermo(indietro: () -> Unit, apriLinea: (String) -> Unit, apriRete: () -> Unit = {}) {
    val orario by Archivio.orario.collectAsStateWithLifecycle()
    var giro by remember { mutableIntStateOf(0) }
    val stato = rememberStatoFerro(orario, giro)
    Scaffold(
        topBar = {
            BarraSuperiore(
                titolo = TestiStatoMetro.TITOLO,
                sottotitolo = stato?.riassunto,
                indietro = indietro,
                azioni = { IconButton(onClick = { giro++ }) { Icon(Icons.Filled.Refresh, contentDescription = tx("Aggiorna")) } },
            )
        },
    ) { margini ->
        LazyColumn(Modifier.padding(margini).fillMaxSize().testTag("schermo-stato"), verticalArrangement = Arrangement.spacedBy(0.dp)) {
            if (stato == null) {
                item { Text(tx("Controllo gli avvisi…"), color = Secondario, modifier = Modifier.padding(16.dp)) }
                return@LazyColumn
            }
            item(key = "mappa-rete") { TextButton(onClick = apriRete, modifier = Modifier.padding(horizontal = 8.dp).testTag("apri-rete")) { Text(TestiMappaRete.TITOLO, color = Accento, fontWeight = FontWeight.Bold) } }
            items(stato.linee, key = { it.lineaId }) { l ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 64.dp)
                        .clickable { apriLinea(l.lineaId) }
                        .semantics(mergeDescendants = true) { contentDescription = l.perVoce }
                        .testTag("stato-" + l.lineaId)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Bollino(l, grande = true)
                    Column(Modifier.weight(1f).clearAndSetSemantics { }) {
                        Text(l.nome, fontWeight = FontWeight.Bold)
                        Text(l.stato, color = coloreStato(l), fontWeight = FontWeight.Medium)
                        if (l.dettaglio.isNotEmpty()) Text(l.dettaglio, style = MaterialTheme.typography.bodySmall, color = Secondario)
                    }
                    Text(l.segno, color = coloreStato(l), fontWeight = FontWeight.Bold, fontSize = 22.sp, modifier = Modifier.clearAndSetSemantics { })
                }
                HorizontalDivider(color = Divisore, modifier = Modifier.padding(horizontal = 16.dp))
            }
            item {
                Text(
                    TestiStatoMetro.aggiornato(stato.calcolato) + ". " + TestiStatoMetro.FONTE,
                    style = MaterialTheme.typography.bodySmall,
                    color = Secondario,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
    }
}

// --- il biglietto

/** Il biglietto in corso, che scorre da solo; vuoto se non c'e' o e' scaduto. */
@Composable
fun BigliettoInCorso(adessoMs: Long, modifier: Modifier = Modifier) {
    val biglietto by Archivio.biglietto.collectAsStateWithLifecycle()
    biglietto?.let { cartaBiglietto(it, adessoMs) }?.let { SchedaBiglietto(it, modifier) }
}

/** Il biglietto in corso: quanto resta e fino a quando. Toccandolo si puo' togliere. */
@Composable
fun SchedaBiglietto(c: CartaBiglietto, modifier: Modifier = Modifier) {
    var menu by remember { mutableStateOf(false) }
    Box(modifier) {
        Card(
            onClick = { menu = true },
            colors = CardDefaults.cardColors(containerColor = if (c.quasi) AccentoFondo else Superficie),
            border = BorderStroke(1.dp, if (c.quasi) Oro else Bordo),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth().testTag("biglietto").semantics(mergeDescendants = true) { contentDescription = c.perVoce },
        ) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp).clearAndSetSemantics { }, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(c.titolo, fontWeight = FontWeight.Bold)
                        Text(c.sotto, style = MaterialTheme.typography.bodySmall, color = Secondario)
                    }
                    Text(c.resta, fontWeight = FontWeight.Bold, fontSize = 20.sp, color = Accento)
                }
                LinearProgressIndicator(
                    progress = { c.parte.toFloat() },
                    color = if (c.quasi) Porpora else Oro,
                    trackColor = Divisore,
                    drawStopIndicator = {},
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(
                text = { Text(TestiBiglietto.DI_NUOVO) },
                onClick = {
                    menu = false
                    Archivio.biglietto.value?.let { Archivio.timbra(it.tipo) }
                },
            )
            DropdownMenuItem(
                text = { Text(TestiBiglietto.TOGLI) },
                onClick = {
                    menu = false
                    Archivio.timbra(null)
                },
            )
        }
    }
}

/** "Ho timbrato": si sceglie quale biglietto e parte il conto alla rovescia. */
@Composable
fun PulsanteTimbra(modifier: Modifier = Modifier) {
    var menu by remember { mutableStateOf(false) }
    val chiediNotifiche = rememberChiediNotifiche()
    Box(modifier) {
        FilterChip(
            selected = false,
            onClick = { menu = true },
            label = { Text(TestiBiglietto.TIMBRATO) },
            colors = FilterChipDefaults.filterChipColors(containerColor = Superficie),
            modifier = Modifier.testTag("timbra"),
        )
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            tipiBiglietto().forEach { t ->
                DropdownMenuItem(
                    text = {
                        Column(Modifier.padding(vertical = 4.dp)) {
                            Text(t.nome, fontWeight = FontWeight.Bold)
                            Text(t.spiegazione, style = MaterialTheme.typography.bodySmall, color = Secondario)
                        }
                    },
                    onClick = {
                        menu = false
                        // l'avviso prima che scada
                        chiediNotifiche()
                        Archivio.timbra(t.codice)
                    },
                )
            }
        }
    }
}

/** Nel dettaglio di un tragitto: che biglietto serve, con "Ho timbrato" quando si sale. */
@Composable
fun RigaBiglietto(b: BigliettoTragitto) {
    val chiediNotifiche = rememberChiediNotifiche()
    Row(
        Modifier.fillMaxWidth().padding(start = 52.dp, end = 16.dp, top = 4.dp, bottom = 4.dp).testTag("biglietto-tragitto"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(b.testo, style = MaterialTheme.typography.bodySmall, color = Secondario, modifier = Modifier.weight(1f))
        if (b.codice == "bit" || b.codice == "due") {
            TextButton(
                onClick = {
                    chiediNotifiche()
                    Archivio.timbra("BIT")
                },
            ) { Text(TestiBiglietto.TIMBRATO, color = Accento) }
        }
    }
}

// --- l'abbonamento

/** In Home, quando sta per scadere o e' scaduto da poco. */
@Composable
fun SchedaAbbonamento(a: Abbonamento, c: CartaAbbonamento, modifier: Modifier = Modifier) {
    Card(
        colors = CardDefaults.cardColors(containerColor = AccentoFondo),
        border = BorderStroke(1.dp, Oro),
        shape = RoundedCornerShape(16.dp),
        modifier = modifier.fillMaxWidth().testTag("scheda-abbonamento"),
    ) {
        Row(Modifier.padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(c.titolo, fontWeight = FontWeight.Bold)
                Text(c.sotto, style = MaterialTheme.typography.bodySmall)
            }
            TextButton(onClick = { Archivio.impostaAbbonamento(abbonamentoRinnovato(a, System.currentTimeMillis())) }) { Text(TestiAbbonamento.RINNOVATO, color = Accento) }
        }
    }
}

/** Nelle impostazioni: quale abbonamento e fino a quando. */
@Composable
fun SceltaAbbonamento() {
    val a by Archivio.abbonamento.collectAsStateWithLifecycle()
    val chiediNotifiche = rememberChiediNotifiche()
    var menu by remember { mutableStateOf(false) }
    var data by remember { mutableStateOf(false) }
    val adesso = System.currentTimeMillis()
    val carta = cartaAbbonamento(a, adesso)
    a?.let { x ->
        if (data) DialogoGiorno(maxOf(x.mezzogiorno(), adesso), chiudi = { data = false }) { utc -> Archivio.impostaAbbonamento(conScadenzaUtc(x, utc)) }
    }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp).testTag("abbonamento"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(TestiAbbonamento.TITOLO, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text(TestiAbbonamento.SPIEGAZIONE, style = MaterialTheme.typography.bodySmall, color = Secondario)
        Box {
            TextButton(onClick = { menu = true }, modifier = Modifier.testTag("tipo-abbonamento")) {
                Text(carta?.titolo ?: TestiAbbonamento.NESSUNO, color = Accento, fontWeight = FontWeight.Bold)
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text(TestiAbbonamento.NESSUNO) }, onClick = {
                    menu = false
                    Archivio.impostaAbbonamento(null)
                })
                tipiAbbonamento().forEach { t ->
                    DropdownMenuItem(
                        text = {
                            Column(Modifier.padding(vertical = 4.dp)) {
                                Text(t.nome, fontWeight = FontWeight.Bold)
                                Text(t.spiegazione, style = MaterialTheme.typography.bodySmall, color = Secondario)
                            }
                        },
                        onClick = {
                            menu = false
                            chiediNotifiche()
                            if (a?.tipo != t.codice) Archivio.impostaAbbonamento(abbonamentoNuovo(t.codice, System.currentTimeMillis()))
                        },
                    )
                }
            }
        }
        if (a != null && carta != null) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(carta.sotto, Modifier.weight(1f), color = if (carta.valido) Testo else Accento)
                TextButton(onClick = { data = true }, modifier = Modifier.testTag("scadenza-abbonamento")) { Text(TestiAbbonamento.SCADE, color = Accento) }
            }
            RigaAnticipoNotifica(OrariNotifiche.ABBONAMENTO_GIORNI)
            RigaOraNotifica(OrariNotifiche.ABBONAMENTO)
        }
        // con l'abbonamento valido non c'e' niente da timbrare
        if (a?.valido(adesso) != true) {
            RigaAnticipoNotifica(OrariNotifiche.BIGLIETTO, titolo = TestiOrari.BIGLIETTO)
            Text(TestiOrari.BIGLIETTO_NOTA, style = MaterialTheme.typography.bodySmall, color = Secondario)
        }
    }
}

// --- la mappa dal vivo e la modalita' semplice

@Composable
fun SceltaMappaDalVivo() {
    val acceso by Archivio.mappaDalVivo.collectAsStateWithLifecycle()
    RigaInterruttore(TestiMezziVicini.INTERRUTTORE, TestiMezziVicini.SPIEGAZIONE, acceso, "mappa-dal-vivo") { Archivio.impostaMappaDalVivo(it) }
}

@Composable
fun SceltaModalitaSemplice() {
    val acceso by Archivio.semplice.collectAsStateWithLifecycle()
    RigaInterruttore(TestiSemplice.TITOLO, TestiSemplice.SPIEGAZIONE, acceso, "modalita-semplice") { Archivio.impostaSemplice(it) }
}

// --- gli appuntamenti

@Composable
fun CartaAppuntamento(a: PartenzaAppuntamento, modifier: Modifier = Modifier, apri: () -> Unit) {
    Card(
        onClick = apri,
        colors = CardDefaults.cardColors(containerColor = Superficie),
        border = BorderStroke(1.dp, Bordo),
        shape = RoundedCornerShape(16.dp),
        modifier = modifier.fillMaxWidth().testTag("appuntamento").semantics(mergeDescendants = true) { contentDescription = a.perVoce },
    ) {
        Column(Modifier.padding(14.dp).clearAndSetSemantics { }, verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(a.titolo, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(a.esci, color = Accento, fontWeight = FontWeight.Bold)
            Text(a.viaggio, style = MaterialTheme.typography.bodySmall, color = Secondario)
            if (a.dove.isNotEmpty()) Text(a.dove, style = MaterialTheme.typography.bodySmall, color = Secondario, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

// --- gli interruttori nelle Impostazioni

@Composable
fun RigaInterruttore(titolo: String, testo: String, acceso: Boolean, tag: String, cambia: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .toggleable(value = acceso, onValueChange = cambia, role = Role.Switch)
            .testTag(tag)
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(titolo)
            Text(testo, style = MaterialTheme.typography.bodySmall, color = Secondario)
        }
        Switch(checked = acceso, onCheckedChange = null)
    }
}

/** Quello che manca per una notifica all'ora giusta e dal posto giusto: la posizione e le sveglie esatte. */
@Composable
private fun PermessiCheMancano() {
    val context = LocalContext.current
    val posizione by rememberPermessoPosizione()
    val chiediPosizione = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        // rifiutata per sempre: si puo' dare solo dalle impostazioni
        if (it.values.none { si -> si } && permessoNegatoPerSempre(context)) apriImpostazioniApp(context)
    }
    var esatta by remember { mutableStateOf(Promemorie.oraEsatta(context)) }
    val ciclo = LocalLifecycleOwner.current
    LaunchedEffect(ciclo) { ciclo.repeatOnLifecycle(Lifecycle.State.RESUMED) { esatta = Promemorie.oraEsatta(context) } }
    if (!posizione) RigaPermesso(TestiUltimoMezzo.SERVE_POSIZIONE) { chiediPosizione.launch(PERMESSI_POSIZIONE) }
    if (!esatta && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        RigaPermesso(tx("Senza il permesso per sveglie e promemoria la notifica può arrivare qualche minuto dopo.")) {
            runCatching { context.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:" + context.packageName))) }
        }
    }
}

@Composable
internal fun RigaPermesso(testo: String, consenti: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .background(AccentoFondo, RoundedCornerShape(14.dp))
            .padding(start = 12.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(testo, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        TextButton(onClick = consenti) { Text(tx("Consenti"), color = Accento, fontWeight = FontWeight.Bold) }
    }
}

/** "L'ultimo mezzo per casa": spento finche' non lo si accende; poi la casa, quanto prima e cosa direbbe stasera. */
@Composable
fun SceltaUltimoMezzoCasa(scegliCasa: () -> Unit) {
    val scelta by Archivio.ultimoMezzo.collectAsStateWithLifecycle()
    val orario by Archivio.orario.collectAsStateWithLifecycle()
    val chiediNotifiche = rememberChiediNotifiche()
    RigaInterruttore(TestiUltimoMezzo.TITOLO, TestiUltimoMezzo.SPIEGAZIONE, scelta.attivo, "ultimo-mezzo") { acceso ->
        Archivio.impostaUltimoMezzo(scelta.conAttivo(acceso))
        if (acceso) {
            chiediNotifiche()
            if (scelta.casa == null) scegliCasa()
        }
    }
    if (!scelta.attivo) return
    Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(TestiUltimoMezzo.DOVE, Modifier.weight(1f))
        TextButton(onClick = scegliCasa, modifier = Modifier.testTag("scegli-casa")) {
            Text(scelta.casa?.nome ?: TestiUltimoMezzo.SCEGLI, color = Accento, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 220.dp))
        }
    }
    RigaQuantoPrima(scelta.anticipo, TestiOrari.ultimoMezzo(scelta.anticipo), "anticipo-ultimo-mezzo", Modifier.padding(start = 16.dp, end = 8.dp)) { Archivio.impostaUltimoMezzo(scelta.conAnticipo(it)) }
    // cosa direbbe stasera, con quello che Palina sa adesso
    val stasera by produceState<String?>(initialValue = null, scelta, orario) {
        val o = orario
        value = if (!scelta.pronto || o == null) null else withContext(Dispatchers.IO) {
            val adesso = System.currentTimeMillis()
            seRiesce {
                avvisoUltimoMezzo(o, scelta, Archivio.posizioneRicordata(8 * 3600_000L), Archivio.posizioneRicordataMs(), adesso, presto = true)?.let { it.titolo + ". " + it.testo }
                    ?: if (conPartenzeProgrammate(o, adesso)) TestiUltimoMezzo.NIENTE_STASERA else TestiUltimoMezzo.ORARIO_VECCHIO
            }
        }
    }
    stasera?.let {
        Text(it, style = MaterialTheme.typography.bodySmall, color = Secondario, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp).testTag("ultimo-mezzo-stasera"))
    }
    PermessiCheMancano()
}

/** "Quando uscire per gli appuntamenti": accendendolo si chiede il permesso del calendario. */
@Composable
fun SceltaCalendario() {
    val acceso by Archivio.conCalendario.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val ambito = rememberCoroutineScope()
    val chiediNotifiche = rememberChiediNotifiche()
    var negato by remember { mutableStateOf(false) }
    fun accendi() {
        Archivio.impostaConCalendario(true)
        ambito.launch { seRiesce { Sveglie.leggiCalendario(context.applicationContext) } }
        chiediNotifiche()
    }
    val permesso = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { si ->
        negato = !si
        if (si) accendi()
    }
    RigaInterruttore(TestiCalendario.TITOLO, TestiCalendario.SPIEGAZIONE, acceso && Sveglie.puoLeggereCalendario(context), "calendario") { si ->
        when {
            !si -> Archivio.impostaConCalendario(false)
            Sveglie.puoLeggereCalendario(context) -> accendi()
            else -> permesso.launch(Manifest.permission.READ_CALENDAR)
        }
    }
    if (acceso && Sveglie.puoLeggereCalendario(context)) RigaAnticipoNotifica(OrariNotifiche.APPUNTAMENTI, Modifier.padding(start = 16.dp, end = 8.dp))
    if (negato) Text(TestiCalendario.NEGATO, style = MaterialTheme.typography.bodySmall, color = Accento, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
    // lo stesso avviso c'e' gia' sotto l'ultimo mezzo, se e' acceso
    val ultimo by Archivio.ultimoMezzo.collectAsStateWithLifecycle()
    if (acceso && !ultimo.attivo) PermessiCheMancano()
}

@Composable
fun SceltaPioggia() {
    val acceso by Archivio.conPioggia.collectAsStateWithLifecycle()
    RigaInterruttore(TestiPioggia.TITOLO, TestiPioggia.SPIEGAZIONE, acceso, "pioggia") { Archivio.impostaConPioggia(it) }
}

@Composable
fun SceltaMese() {
    val acceso by Archivio.contaMese.collectAsStateWithLifecycle()
    RigaInterruttore(TestiDiario.INTERRUTTORE, TestiDiario.SPIEGAZIONE, acceso, "conta-mese") { Archivio.impostaContaMese(it) }
}

// --- il tuo mese

@Composable
private fun RigaBarra(b: BarraMese) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 5.dp).clearAndSetSemantics { contentDescription = b.nome + ": " + b.valore },
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Row {
            Text(b.nome, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(b.valore, color = Secondario, style = MaterialTheme.typography.bodySmall)
        }
        Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(Divisore)) {
            Box(Modifier.fillMaxWidth(b.parte.toFloat().coerceIn(0.02f, 1f)).fillMaxHeight().background(Color(b.colore), RoundedCornerShape(4.dp)))
        }
    }
}

@Composable
fun MeseSchermo(indietro: () -> Unit, apriConto: () -> Unit = {}) {
    val diario by Archivio.diario.collectAsStateWithLifecycle()
    val orario by Archivio.orario.collectAsStateWithLifecycle()
    val nomi by Archivio.nomi.collectAsStateWithLifecycle()
    val conta by Archivio.contaMese.collectAsStateWithLifecycle()
    val adesso = remember { System.currentTimeMillis() }
    val mesi = remember(diario) { mesiDelDiario(diario, adesso) }
    var sceltoPrima by rememberSaveable { mutableStateOf(mesi.first()) }
    // spento e riacceso, i mesi di prima non ci sono piu'
    val scelto = if (sceltoPrima in mesi) sceltoPrima else mesi.first()
    val r by produceState(riassuntoMese(diario, scelto, null, nomi), diario, scelto, orario, nomi) {
        value = withContext(Dispatchers.IO) { riassuntoMese(diario, scelto, orario, nomi) }
    }
    Scaffold(topBar = { BarraSuperiore(titolo = TestiDiario.TITOLO, sottotitolo = r.titolo, indietro = indietro) }) { margini ->
        Column(
            Modifier.padding(margini).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp).testTag("schermo-mese"),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (mesi.size > 1) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    mesi.take(6).forEach { m ->
                        FilterChip(
                            selected = m == scelto,
                            onClick = { sceltoPrima = m },
                            label = { Text(riassuntoMese(emptyMap(), m, null).titolo) },
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Oro, selectedLabelColor = Inchiostro),
                        )
                    }
                }
            }
            r.vuoto?.takeIf { conta }?.let { Text(it, color = Secondario) }
            if (r.vuoto == null) {
                r.numeri.chunked(2).forEach { coppia ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        coppia.forEach { n ->
                            Card(colors = CardDefaults.cardColors(containerColor = Superficie), modifier = Modifier.weight(1f).semantics(mergeDescendants = true) { }) {
                                Column(Modifier.fillMaxWidth().padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(n.valore, fontSize = 30.sp, fontWeight = FontWeight.Bold, color = Accento)
                                    Text(n.etichetta, style = MaterialTheme.typography.bodySmall, color = Secondario, textAlign = TextAlign.Center)
                                }
                            }
                        }
                    }
                }
                listOf(TestiDiario.LINEE to r.linee, TestiDiario.FERMATE to r.fermate).filter { it.second.isNotEmpty() }.forEach { (titolo, barre) ->
                    Card(colors = CardDefaults.cardColors(containerColor = Superficie), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp)) {
                            Text(titolo, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 4.dp))
                            barre.forEach { RigaBarra(it) }
                        }
                    }
                }
            }
            TextButton(onClick = apriConto, modifier = Modifier.testTag("apri-conto")) { Text(TestiConto.TITOLO, color = Accento, fontWeight = FontWeight.Bold) }
            Card(colors = CardDefaults.cardColors(containerColor = Superficie), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(vertical = 8.dp)) {
                    SceltaMese()
                }
            }
        }
    }
}
