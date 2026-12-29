package it.palinaroma.ui

import it.palinaroma.dati.TestiPunti
import it.palinaroma.dati.TestiConto
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import it.palinaroma.BuildConfig
import it.palinaroma.PulsanteCasa
import it.palinaroma.PulsanteVicina
import it.palinaroma.PulsantiRapidi
import it.palinaroma.avviso.ArrivoVivo
import it.palinaroma.avviso.VoceGuida
import it.palinaroma.dati.Archivio
import it.palinaroma.dati.SezioniImpostazioni
import it.palinaroma.dati.TestiImpostazioni
import it.palinaroma.dati.TestiNovita
import it.palinaroma.dati.TestiPrimoAvvio
import it.palinaroma.dati.TestiPulsanti
import it.palinaroma.dati.TestiStorico
import it.palinaroma.dati.TestiSuggerimenti
import it.palinaroma.dati.TestiZtl
import it.palinaroma.dati.tx
import it.palinaroma.ponte.ModoVoce
import it.palinaroma.ponte.StatoSegui
import it.palinaroma.ponte.TestiArrivo
import it.palinaroma.ponte.ArrivoDalVivo
import it.palinaroma.ponte.TestiGuidaVoce
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/*
 * Le Impostazioni: cinque sezioni e la ricerca. Nomi, ordine e parole da cercare sono nel motore
 * (SezioniImpostazioni.kt), uguali sull'iPhone; qui cosa c'e' in ogni sezione.
 */

private val SEGNI = mapOf(
    SezioniImpostazioni.NOTIFICHE to "🔔", SezioniImpostazioni.VIAGGIO to "🧭", SezioniImpostazioni.BIGLIETTI to "🎫",
    SezioniImpostazioni.ASPETTO to "🎨", SezioniImpostazioni.DATI to "🗂",
)

/** [apriSezione]: la sezione e la voce dove scorrere (vuota: in cima); [apri]: le altre schermate ("storico", "ztl", "backup"...). */
@Composable
fun ImpostazioniSchermo(indietro: () -> Unit, apriSezione: (String, String) -> Unit, apri: (String) -> Unit) {
    var testo by rememberSaveable { mutableStateOf("") }
    Scaffold(containerColor = Sfondo, topBar = { BarraSuperiore(TestiImpostazioni.TITOLO, indietro = indietro) }) { margini ->
        Column(
            Modifier.padding(margini).consumeWindowInsets(margini).imePadding().fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp).testTag("impostazioni"),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(
                value = testo,
                onValueChange = { testo = it },
                placeholder = { Text(SezioniImpostazioni.CERCA) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    if (testo.isNotEmpty()) IconButton(onClick = { testo = "" }) { Icon(Icons.Filled.Clear, contentDescription = tx("Cancella")) }
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("cerca-impostazioni"),
            )
            if (testo.isNotBlank()) {
                val trovate = remember(testo) { SezioniImpostazioni.cerca(testo, iphone = false) }
                if (trovate.isEmpty()) Text(SezioniImpostazioni.nessuna(testo), color = Secondario)
                else Riquadro {
                    trovate.forEachIndexed { i, v ->
                        if (i > 0) Riga()
                        RigaApri(v.titolo, v.dove, "trovata") { if (v.apri.isNotEmpty()) apri(v.apri) else apriSezione(v.sezione, v.ancora) }
                    }
                }
                return@Column
            }
            Riquadro {
                SezioniImpostazioni.tutte().forEachIndexed { i, s ->
                    if (i > 0) Riga()
                    RigaApri(s.titolo, s.sotto, "sezione-" + s.codice, SEGNI[s.codice]) { apriSezione(s.codice, "") }
                }
            }
            Text(TestiImpostazioni.versione(BuildConfig.VERSION_NAME), style = MaterialTheme.typography.bodySmall, color = Secondario)
        }
    }
}

@Composable
private fun Riga() = HorizontalDivider(color = Divisore, modifier = Modifier.padding(horizontal = 16.dp))

@Composable
private fun Riquadro(evidenza: Boolean = false, modifier: Modifier = Modifier, contenuto: @Composable () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Superficie),
        border = if (evidenza) BorderStroke(2.dp, Accento) else null,
        modifier = modifier.fillMaxWidth(),
    ) { Column(Modifier.padding(vertical = 8.dp)) { contenuto() } }
}

@Composable
private fun RigaApri(titolo: String, sotto: String, tag: String, segno: String? = null, apri: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(role = Role.Button, onClick = apri).testTag(tag).padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (segno != null) Text(segno, fontSize = 22.sp, modifier = Modifier.width(38.dp).clearAndSetSemantics { })
        Column(Modifier.weight(1f)) {
            Text(titolo, fontWeight = if (segno != null) FontWeight.Medium else null)
            if (sotto.isNotEmpty()) Text(sotto, style = MaterialTheme.typography.bodySmall, color = Secondario)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = Secondario)
    }
}

/** Una sezione; [ancora]: la voce cercata, a cui si scorre e che si mette in evidenza per un momento. */
@Composable
fun SezioneImpostazioniSchermo(sezione: String, ancora: String, indietro: () -> Unit, scegliCasa: () -> Unit, apri: (String) -> Unit) {
    val scorri = rememberScrollState()
    val posti = remember { mutableStateMapOf<String, Int>() }
    var evidenza by remember { mutableStateOf(ancora) }
    // quello del biglietto sta con l'abbonamento
    val quale = if (ancora == "biglietto") "abbonamento" else ancora
    LaunchedEffect(quale) {
        if (quale.isEmpty()) return@LaunchedEffect
        // si aspetta di sapere dov'e' (le voci sopra possono ancora crescere)
        repeat(20) {
            if (posti[quale] == null) delay(50)
        }
        delay(150)
        posti[quale]?.let { scorri.animateScrollTo(maxOf(0, it - 24)) }
        delay(2_500)
        evidenza = ""
    }

    @Composable
    fun voce(nome: String, contenuto: @Composable () -> Unit) = Riquadro(
        evidenza = evidenza.isNotEmpty() && quale == nome,
        modifier = Modifier.onGloballyPositioned { posti[nome] = it.positionInParent().y.toInt() },
        contenuto = contenuto,
    )

    Scaffold(containerColor = Sfondo, topBar = { BarraSuperiore(SezioniImpostazioni.titolo(sezione), indietro = indietro) }) { margini ->
        Column(
            Modifier.padding(margini).fillMaxSize().verticalScroll(scorri).padding(16.dp).testTag("sezione"),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            when (sezione) {
                SezioniImpostazioni.NOTIFICHE -> {
                    voce("storico") { RigaApri(TestiStorico.TITOLO, TestiStorico.SPIEGAZIONE, "apri-storico") { apri("storico") } }
                    voce("avvisi") { InterruttoriAvvisi() }
                    voce("buongiorno") { SceltaBuongiornoVista() }
                    voce("settimana") { SceltaSettimanaVista { apri("settimana") } }
                    voce("ultimo-mezzo") { SceltaUltimoMezzoCasa(scegliCasa) }
                    voce("calendario") { SceltaCalendario() }
                    voce("promemoria") { PannelloPromemoria() }
                    voce("treno") { PannelloMieiTreni() }
                    voce("ztl") { RigaApri(TestiZtl.SERA_PRIMA, TestiZtl.TITOLO, "apri-ztl") { apri("ztl") } }
                }
                SezioniImpostazioni.VIAGGIO -> {
                    voce("voce") { SceltaVoceGuida() }
                    voce("svegliami") { SceltaSvegliami() }
                    if (rememberArrivoDisponibile()) voce("arrivo") { SceltaArrivoVivo() }
                    voce("suggerimenti") {
                        val suggerimenti by Archivio.suggerimenti.collectAsStateWithLifecycle()
                        RigaInterruttore(TestiSuggerimenti.TITOLO, TestiSuggerimenti.SPIEGAZIONE, suggerimenti, "suggerimenti") { Archivio.impostaSuggerimenti(it) }
                    }
                    voce("pioggia") { SceltaPioggia() }
                    voce("mappa") { SceltaMappaDalVivo() }
                }
                SezioniImpostazioni.BIGLIETTI -> {
                    voce("abbonamento") { SceltaAbbonamento() }
                    voce("conviene") {
                        RigaApri(TestiConto.TITOLO, "", "apri-conviene") { apri("conviene") }
                        Riga()
                        RigaApri(TestiPunti.DOVE_BIGLIETTI, "", "apri-rivendite") { apri("acqua?inizio=biglietti") }
                    }
                }
                SezioniImpostazioni.ASPETTO -> {
                    Box(Modifier.onGloballyPositioned { posti["aspetto"] = it.positionInParent().y.toInt() }) { PannelloAspetto() }
                    voce("pulsanti-home") { SceltaPulsantiHome() }
                    voce("semplice") { SceltaModalitaSemplice() }
                    voce("pulsanti") { PannelloPulsanti() }
                    Box(Modifier.onGloballyPositioned { posti["lingua"] = it.positionInParent().y.toInt() }) { PannelloLingua() }
                }
                else -> {
                    PannelloBackup { apri("backup") }
                    voce("mese") { SceltaMese() }
                    Box(Modifier.onGloballyPositioned { posti["orario"] = it.positionInParent().y.toInt() }) { PannelloOrario(Modifier.fillMaxWidth(), primaVolta = false) }
                    voce("novita") {
                        RigaApri(TestiNovita.TITOLO, TestiImpostazioni.versione(BuildConfig.VERSION_NAME), "apri-novita") { apri("novita") }
                        Riga()
                        RigaApri(TestiPrimoAvvio.RIVEDI, "", "apri-primo-avvio") { apri("primo-avvio") }
                    }
                    // i testi sono nel motore, uguali sull'iPhone
                    TestiImpostazioni.schede.forEachIndexed { i, s ->
                        Box(Modifier.onGloballyPositioned { posti["scheda-$i"] = it.positionInParent().y.toInt() }) { Scheda(s.titolo, s.testo) }
                    }
                }
            }
        }
    }
}

/** I pulsanti nella tendina: da Android 13 li si aggiunge da qui. */
@Composable
private fun PannelloPulsanti() {
    val context = LocalContext.current
    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(TestiPulsanti.TITOLO)
        Text(TestiPulsanti.spiegazione(iphone = false), style = MaterialTheme.typography.bodySmall, color = Secondario)
        if (PulsantiRapidi.siAggiungonoDaQui) {
            listOf(PulsanteCasa::class.java to TestiPulsanti.A_CASA, PulsanteVicina::class.java to TestiPulsanti.VICINA).forEach { (quale, nome) ->
                TextButton(onClick = { PulsantiRapidi.aggiungi(context, quale, nome) }) { Text(TestiPulsanti.aggiungi(nome), color = Accento) }
            }
        }
    }
}

// --- la guida a voce

/** Spenta, con le cuffie o sempre; [breve]: nel viaggio, senza la prova. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SceltaVoceGuida(breve: Boolean = false) {
    val context = LocalContext.current
    val scelta by Archivio.voceGuida.collectAsStateWithLifecycle()
    val senza by VoceGuida.senzaVoce.collectAsStateWithLifecycle()
    val modo = ModoVoce.da(scelta).codice
    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp).testTag("guida-voce"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(TestiGuidaVoce.TITOLO)
        Text(TestiGuidaVoce.SPIEGAZIONE, style = MaterialTheme.typography.bodySmall, color = Secondario)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TestiGuidaVoce.scelte().forEach { (codice, etichetta) ->
                FilterChip(
                    selected = modo == codice,
                    onClick = {
                        Archivio.impostaVoceGuida(codice)
                        if (codice == ModoVoce.SPENTA.codice) VoceGuida.zitta(context)
                    },
                    label = { Text(etichetta) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Oro, selectedLabelColor = Inchiostro),
                    modifier = Modifier.testTag("voce-$codice"),
                )
            }
        }
        if (!breve && modo != ModoVoce.SPENTA.codice) {
            TextButton(onClick = { VoceGuida.di(context, TestiGuidaVoce.PROVA_FRASE) }, modifier = Modifier.testTag("prova-voce")) { Text(TestiGuidaVoce.PROVA, color = Accento) }
        }
        if (senza) Text(TestiGuidaVoce.SENZA_VOCE, style = MaterialTheme.typography.bodySmall, color = Accento)
    }
}

// --- l'arrivo dal vivo

/** Si mostra solo se il server che serve per il link e' acceso. */
@Composable
fun rememberArrivoDisponibile(): Boolean {
    var disponibile by remember { mutableStateOf(ArrivoDalVivo.acceso) }
    LaunchedEffect(Unit) { disponibile = ArrivoDalVivo.disponibile() }
    return disponibile
}

@Composable
fun SceltaArrivoVivo() {
    val context = LocalContext.current
    val acceso by Archivio.arrivoVivo.collectAsStateWithLifecycle()
    RigaInterruttore(TestiArrivo.TITOLO, TestiArrivo.SPIEGAZIONE + " " + TestiArrivo.PRIVACY, acceso, "arrivo-dal-vivo") { si ->
        Archivio.impostaArrivoVivo(si)
        // spegnendolo durante un viaggio chi ha il link non vede piu' niente
        if (!si) ArrivoVivo.smetti(context)
    }
}

/** Nel viaggio: "Manda dove sono", e mentre si condivide "Smetti". Niente, se nelle Impostazioni e' spento. */
@Composable
fun PannelloArrivoVivo(s: StatoSegui) {
    val acceso by Archivio.arrivoVivo.collectAsStateWithLifecycle()
    val attivo by ArrivoVivo.attivo.collectAsStateWithLifecycle()
    // una condivisione in corso si deve poter fermare comunque
    if (!acceso || (attivo == null && !rememberArrivoDisponibile())) return
    val context = LocalContext.current
    val ambito = rememberCoroutineScope()
    var preparo by remember { mutableStateOf(false) }
    var errore by remember { mutableStateOf<String?>(null) }
    fun parti() {
        preparo = true
        errore = null
        ambito.launch {
            errore = ArrivoVivo.comincia(context, s)
            preparo = false
        }
    }
    val chiedi = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { esiti ->
        if (esiti.values.any { it }) parti() else errore = TestiArrivo.SERVE_POSIZIONE
    }
    val permesso by rememberPermessoPosizione()
    Riquadro(evidenza = attivo != null) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 2.dp).testTag("arrivo-vivo"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(TestiArrivo.TITOLO, fontWeight = FontWeight.Bold)
            Text(if (attivo != null) TestiArrivo.ATTIVO else TestiArrivo.PRIVACY, style = MaterialTheme.typography.bodySmall, color = Secondario)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(
                    onClick = {
                        when {
                            attivo != null -> ArrivoVivo.manda(context, s)
                            permesso -> parti()
                            else -> chiedi.launch(PERMESSI_POSIZIONE)
                        }
                    },
                    enabled = !preparo,
                    modifier = Modifier.testTag("manda-arrivo"),
                ) { Text(if (preparo) TestiArrivo.PREPARO else if (attivo != null) TestiArrivo.DI_NUOVO else TestiArrivo.MANDA, color = Accento, fontWeight = FontWeight.Bold) }
                if (attivo != null) TextButton(onClick = { ArrivoVivo.smetti(context) }, modifier = Modifier.testTag("smetti-arrivo")) { Text(TestiArrivo.SMETTI, color = Secondario) }
            }
            errore?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Accento, modifier = Modifier.testTag("errore-arrivo")) }
        }
    }
}
