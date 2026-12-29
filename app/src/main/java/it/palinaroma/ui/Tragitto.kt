@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class, ExperimentalComposeUiApi::class)

package it.palinaroma.ui

import it.palinaroma.dati.Affidabilita
import it.palinaroma.dati.cambiDeiTragitti
import it.palinaroma.dati.CambioTragitto
import it.palinaroma.dati.OpzioniTragitti
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import it.palinaroma.dati.TestiLineeEvitate
import it.palinaroma.dati.etaMs
import it.palinaroma.dati.lineeDaEvitare
import it.palinaroma.dati.fermateDaEvitare
import it.palinaroma.dati.Interruzione
import it.palinaroma.dati.TestiInterruzioni
import it.palinaroma.dati.interruzioniPerTragitti
import it.palinaroma.dati.ScioperoViaggio
import it.palinaroma.dati.scioperoPerTragitti
import it.palinaroma.dati.lineeEvitateAttive
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import it.palinaroma.dati.Archivio
import it.palinaroma.dati.nomeTragittoSalvato
import it.palinaroma.dati.ordinaTragitti
import it.palinaroma.dati.ordiniTragitti
import it.palinaroma.dati.tragittoGiaSalvato
import androidx.compose.material.icons.filled.Star
import it.palinaroma.dati.tx
import it.palinaroma.dati.EsitoRicercaTragitti
import it.palinaroma.dati.altriTragitti
import it.palinaroma.dati.attribuzioneTransitous
import it.palinaroma.dati.avvisoPermessoTragitti
import it.palinaroma.dati.cartaTragitto
import it.palinaroma.dati.cercaPerSchermata
import it.palinaroma.dati.luoghiPerCasa
import it.palinaroma.dati.casaQui
import it.palinaroma.dati.minutiSosta
import it.palinaroma.dati.noteRicerca
import it.palinaroma.dati.RichiestaVai
import it.palinaroma.dati.SostaRichiesta
import it.palinaroma.dati.TestiAuto
import it.palinaroma.dati.TestiIncontro
import it.palinaroma.dati.TestiSosta
import it.palinaroma.dati.TestiPrimoAvvio
import it.palinaroma.dati.TestiPunti
import it.palinaroma.dati.TestiUltimoMezzo
import it.palinaroma.dati.ultimeCorseTragitti
import it.palinaroma.dati.suggerimentiCondivisione
import it.palinaroma.dati.giornoEOra
import it.palinaroma.dati.luogoDaFermata
import it.palinaroma.dati.ErroreTransitous
import it.palinaroma.dati.Fermata
import it.palinaroma.dati.Luogo
import it.palinaroma.dati.TipoLuogo
import it.palinaroma.dati.Tragitto
import it.palinaroma.dati.Tratto
import it.palinaroma.dati.Transitous
import it.palinaroma.dati.distanzaMetri
import it.palinaroma.dati.inRiga
import it.palinaroma.dati.Punto
import it.palinaroma.dati.posizioneAttuale
import it.palinaroma.dati.precisione
import it.palinaroma.dati.ultimaPosizioneNota
import it.palinaroma.dati.testoDurata
import it.palinaroma.dati.testoMetri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll

sealed interface Quando {
    data object Adesso : Quando
    data class Partenza(val istante: Long) : Quando
    data class Arrivo(val istante: Long) : Quando
}

sealed interface EsitoTragitti {
    data object Vuoto : EsitoTragitti
    data object InCorso : EsitoTragitti
    data class Errore(val messaggio: String) : EsitoTragitti
    /** I risultati; la ricerca e i suoi errori sono nel motore condiviso con l'iPhone. */
    data class Pronto(val risultato: EsitoRicercaTragitti) : EsitoTragitti {
        val tragitti: List<Tragitto> get() = risultato.tragitti
        val soloAPiedi: Tragitto? get() = risultato.soloAPiedi
        val cursorePrima: String? get() = risultato.cursorePrima
        val cursoreDopo: String? get() = risultato.cursoreDopo
        val calcolatoAlle: Long get() = risultato.calcolatoAlle
    }
}

/** La ricerca in corso: resta viva passando dall'elenco al dettaglio. */
object StatoTragitto {
    var da by mutableStateOf<Luogo?>(Luogo.posizione())
    var a by mutableStateOf<Luogo?>(null)
    var quando by mutableStateOf<Quando>(Quando.Adesso)
    /** "Passa per...": dove fermarsi lungo il tragitto, o null. */
    var sosta by mutableStateOf<SostaRichiesta?>(null)
    var esito by mutableStateOf<EsitoTragitti>(EsitoTragitti.Vuoto)
    var caricandoAltri by mutableStateOf(false)
    /** L'ordine dei risultati: "" (prima le partenze piu' vicine), "cambi", "piedi". */
    var ordine by mutableStateOf("")
    /** Dalla sera: per ogni tragitto ([Tragitto.chiave]) "64: ultima corsa" (si aggiungono dopo i risultati). */
    var ultime by mutableStateOf<Map<String, String>>(emptyMap())
    /** Monopattini o bici vicino alla partenza, quando il primo tratto a piedi e' lungo. */
    var condivisione by mutableStateOf<Map<String, String>>(emptyMap())
    /** I cambi stretti o a rischio di ogni tragitto. */
    var cambi by mutableStateOf<Map<String, List<CambioTragitto>>>(emptyMap())
    /** Le linee e le fermate dei risultati sospese o chiuse adesso (avvisi di Roma Mobilita'). */
    var interruzioni by mutableStateOf<List<Interruzione>>(emptyList())
    /** Lo sciopero nel giorno del viaggio, o null. */
    var sciopero by mutableStateOf<ScioperoViaggio?>(null)

    /** I tragitti nell'ordine scelto: l'elenco e il dettaglio usano questo. */
    fun ordinati(): List<Tragitto> = (esito as? EsitoTragitti.Pronto)?.let { ordinaTragitti(it.tragitti, ordine, it.risultato.piove) }.orEmpty()

    private data class Richiesta(val da: Luogo, val a: Luogo, val istante: Long?, val arrivaEntro: Boolean)

    private var richiesta: Richiesta? = null

    /** L'arrivo dei risultati, con le coordinate anche quando era "La mia posizione". */
    val arrivoTrovato: Luogo? get() = richiesta?.a

    /** La partenza dei risultati, con le coordinate. */
    val partenzaTrovata: Luogo? get() = richiesta?.da
    private var chiaveUltima: String? = null

    /** "Come arrivare" da una fermata: la sosta e l'ora della ricerca di prima non c'entrano. */
    fun verso(luogo: Luogo) {
        a = luogo
        if (da == null) da = Luogo.posizione()
        sosta = null
        quando = Quando.Adesso
    }

    /** Un tragitto salvato, il suo ritorno, un piano B: da capo, adesso. */
    fun nuovo(partenza: Luogo, arrivo: Luogo) {
        da = partenza
        a = arrivo
        sosta = null
        quando = Quando.Adesso
    }

    /** Dall'ultimo mezzo per casa o da un appuntamento: da qui fin li', per l'ora detta. */
    fun vai(richiesta: RichiestaVai) {
        da = Luogo.posizione()
        a = richiesta.arrivo
        sosta = null
        quando = richiesta.entro?.takeIf { it > System.currentTimeMillis() }?.let { Quando.Arrivo(it) } ?: Quando.Adesso
    }

    fun inverti() {
        val vecchioDa = da
        da = a
        a = vecchioDa
    }

    private fun chiave(): String =
        listOf(
            da?.inRiga(), a?.inRiga(), sosta?.let { it.luogo.inRiga() + it.minuti }, quando.toString(), OpzioniTragitti.conPioggia.toString(), OpzioniTragitti.senzaGradini.toString(),
            lineeEvitateAttive(OpzioniTragitti.lineeEvitate, System.currentTimeMillis()).joinToString(",") { it.chiave },
        ).joinToString("#")

    /** Cerca solo se e' cambiato qualcosa o se i risultati hanno piu' di due minuti. */
    suspend fun cercaSeServe(context: Context) {
        val pronto = esito as? EsitoTragitti.Pronto
        if (chiave() == chiaveUltima && pronto != null && System.currentTimeMillis() - pronto.calcolatoAlle < 120_000) {
            // aperto subito un tragitto, gli avvisi dell'elenco si erano fermati a meta': si completano adesso
            if (segnati !== pronto.tragitti) segnaUltime(pronto.tragitti)
            return
        }
        cerca(context)
    }

    /** Ogni ricerca ha il suo numero: una vecchia che finisce dopo non copre quella nuova. */
    private var ricerca = 0

    /** I risultati a cui sono gia' stati aggiunti ultime corse, avvisi e mezzi in condivisione. */
    private var segnati: List<Tragitto>? = null

    suspend fun cerca(context: Context) {
        val daScelto = da ?: return
        val aScelto = a ?: return
        chiaveUltima = chiave()
        val questa = ++ricerca
        esito = EsitoTragitti.InCorso
        ultime = emptyMap()
        condivisione = emptyMap()
        cambi = emptyMap()
        interruzioni = emptyList()
        sciopero = null
        val partenza = risolvi(context, daScelto)
        val arrivo = risolvi(context, aScelto)
        val (istante, arrivaEntro) = when (val q = quando) {
            Quando.Adesso -> null to false
            is Quando.Partenza -> q.istante to false
            is Quando.Arrivo -> q.istante to true
        }
        val r = cercaPerSchermata(partenza, arrivo, sosta, istante, arrivaEntro, Archivio.orario.value)
        if (questa != ricerca) return
        if (r.errore == null) Archivio.registraRicerca()
        val errore = r.errore
        if (errore != null) {
            esito = EsitoTragitti.Errore(errore)
            return
        }
        richiesta = Richiesta(partenza!!, arrivo!!, istante, arrivaEntro)
        esito = EsitoTragitti.Pronto(r)
        segnaUltime(r.tragitti)
    }

    /** Dopo i risultati (che si vedono subito): quali mezzi sono l'ultima o la penultima corsa. */
    private suspend fun segnaUltime(tragitti: List<Tragitto>) {
        val interrotte = interruzioniPerTragitti(Archivio.orario.value, tragitti, lineeEvitateAttive(OpzioniTragitti.lineeEvitate, System.currentTimeMillis()))
        val sciopera = scioperoPerTragitti(tragitti)
        // nel frattempo e' partita un'altra ricerca: questi avvisi sono di quella vecchia
        if ((esito as? EsitoTragitti.Pronto)?.tragitti !== tragitti) return
        interruzioni = interrotte
        sciopero = sciopera
        seRiesce { suggerimentiCondivisione(tragitti) }?.let { condivisione = condivisione + it }
        // calcolati nel telefono: Transitous non risponde
        val trovate = if ((esito as? EsitoTragitti.Pronto)?.risultato?.senzaRete == true) emptyMap() else seRiesce { ultimeCorseTragitti(tragitti) }
        if ((esito as? EsitoTragitti.Pronto)?.tragitti !== tragitti) return
        if (trovate != null) ultime = ultime + trovate
        val stretti = Archivio.orario.value?.let { cambiDeiTragitti(it, tragitti, Affidabilita.dati()) }.orEmpty()
        if ((esito as? EsitoTragitti.Pronto)?.tragitti !== tragitti) return
        cambi = cambi + stretti
        segnati = tragitti
    }

    /** Partenze precedenti o successive, aggiunte all'elenco. */
    suspend fun altri(dopo: Boolean) {
        val attuale = esito as? EsitoTragitti.Pronto ?: return
        val r0 = richiesta ?: return
        val cursore = (if (dopo) attuale.cursoreDopo else attuale.cursorePrima) ?: return
        if (caricandoAltri) return
        if (cursore.isEmpty()) return
        caricandoAltri = true
        try {
            // senza rete restano i risultati gia' trovati
            val nuovi = altriTragitti(attuale.risultato, r0.da, r0.a, r0.istante, r0.arrivaEntro, dopo, Archivio.orario.value)
            // nel frattempo e' partita un'altra ricerca: queste partenze sono di quella vecchia
            if (esito !== attuale) return
            esito = EsitoTragitti.Pronto(nuovi)
        } finally {
            caricandoAltri = false
        }
        (esito as? EsitoTragitti.Pronto)?.let { segnaUltime(it.tragitti) }
    }

    suspend fun risolvi(context: Context, luogo: Luogo): Luogo? {
        if (luogo.tipo != TipoLuogo.POSIZIONE) return luogo
        val posizione = posizioneAttuale(context) ?: return null
        return luogo.copy(lat = posizione.latitude, lon = posizione.longitude)
    }
}

fun Fermata.comeLuogo() = luogoDaFermata(this)

// ---------------------------------------------------------------------------
// Schermata principale dei tragitti
// ---------------------------------------------------------------------------

@Composable
fun TragittoSchermo(indietro: () -> Unit, scegliLuogo: (String) -> Unit, apriDettaglio: (Int) -> Unit, apriAuto: () -> Unit = {}, apriTaxi: () -> Unit = {}) {
    val context = LocalContext.current
    val ambito = rememberCoroutineScope()
    val stato = StatoTragitto
    var permesso by rememberPermessoPosizione()
    var negatoPerSempre by remember { mutableStateOf(false) }
    val richiestaPermesso = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { esiti ->
        permesso = esiti.values.any { it }
        if (!permesso) negatoPerSempre = permessoNegatoPerSempre(context)
    }
    var sceltaOrario by remember { mutableStateOf<Boolean?>(null) } // false = partenza, true = arrivo
    var daSalvare by remember { mutableStateOf(false) }
    val salvati by Archivio.salvati.collectAsStateWithLifecycle()
    var adesso by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val serveLaPosizione = stato.da?.tipo == TipoLuogo.POSIZIONE || stato.a?.tipo == TipoLuogo.POSIZIONE

    LaunchedEffect(Unit) {
        while (true) {
            delay(20_000)
            adesso = System.currentTimeMillis()
        }
    }
    // la posizione si cerca subito, mentre si sceglie la destinazione
    LaunchedEffect(permesso) {
        if (permesso && serveLaPosizione && stato.a == null) posizioneAttuale(context)
    }
    val senzaGradini by Archivio.senzaGradini.collectAsStateWithLifecycle()
    val tutteEvitate by Archivio.lineeEvitate.collectAsStateWithLifecycle()
    val evitate = lineeEvitateAttive(tutteEvitate, adesso)
    LaunchedEffect(stato.da, stato.a, stato.quando, stato.sosta, permesso, senzaGradini, evitate.map { it.chiave }) {
        if (stato.da == null || stato.a == null) return@LaunchedEffect
        if (serveLaPosizione && !permesso) return@LaunchedEffect
        stato.cercaSeServe(context)
    }

    Scaffold(
        topBar = {
            BarraSuperiore(
                titolo = tx("Tragitto"),
                sottotitolo = tx("Bus, tram, metro e treni"),
                indietro = indietro,
                azioni = {
                    val da = stato.da
                    val a = stato.a
                    if (da != null && a != null) {
                        val salvato = tragittoGiaSalvato(salvati, da, a)
                        IconButton(
                            onClick = { if (salvato != null) Archivio.rimuoviTragitto(salvato.id) else daSalvare = true },
                            modifier = Modifier.testTag("salva-tragitto"),
                        ) {
                            Icon(
                                Icons.Filled.Star,
                                contentDescription = if (salvato != null) tx("Togli dai tragitti salvati") else tx("Salva il tragitto"),
                                tint = if (salvato != null) Accento else Secondario,
                            )
                        }
                        IconButton(onClick = { ambito.launch { stato.cerca(context) } }) {
                            Icon(Icons.Filled.Refresh, contentDescription = tx("Calcola di nuovo"))
                        }
                    }
                },
            )
        },
    ) { margini ->
        LazyColumn(
            modifier = Modifier
                .padding(margini)
                .fillMaxSize(),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                ModuloLuoghi(
                    da = stato.da,
                    a = stato.a,
                    scegli = scegliLuogo,
                    inverti = { stato.inverti() },
                )
            }
            item {
                SceltaQuando(stato.quando, scegli = { arrivo ->
                    if (arrivo == null) stato.quando = Quando.Adesso else sceltaOrario = arrivo
                })
            }
            item {
                val daEvitare = (stato.esito as? EsitoTragitti.Pronto)?.let { lineeDaEvitare(it.tragitti, evitate) }.orEmpty()
                val fermateDaEvitare = (stato.esito as? EsitoTragitti.Pronto)?.let { fermateDaEvitare(it.tragitti, evitate) }.orEmpty()
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    // senza scale, con mezzi accessibili (sedia a rotelle, passeggino): resta scelto
                    FilterChip(
                        selected = senzaGradini,
                        onClick = { Archivio.impostaSenzaGradini(!senzaGradini) },
                        label = { Text(tx("Senza gradini")) },
                        leadingIcon = { Icon(SediaARotelle, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = Oro,
                            selectedLabelColor = Inchiostro,
                            selectedLeadingIconColor = Inchiostro,
                            containerColor = Superficie,
                        ),
                        modifier = Modifier.testTag("senza-gradini"),
                    )
                    // "Passa per...": una sosta lungo la strada
                    SceltaSosta(stato.sosta, scegliLuogo = { scegliLuogo("sosta") }, cambia = { stato.sosta = it })
                    // in macchina fino a un parcheggio di scambio, poi coi mezzi: gli stessi posti e la stessa ora
                    if (stato.da != null && stato.a != null) {
                        FilterChip(
                            selected = false,
                            onClick = apriAuto,
                            label = { Text(TestiAuto.TITOLO) },
                            colors = FilterChipDefaults.filterChipColors(containerColor = Superficie),
                            modifier = Modifier.testTag("auto-metro"),
                        )
                    }
                    // le linee e le fermate evitate (per 24 ore): tocca per usarle di nuovo
                    evitate.forEach { l ->
                        FilterChip(
                            selected = true,
                            onClick = { Archivio.evitaLinea(l) },
                            label = { Text(l.etichetta) },
                            trailingIcon = {
                                Icon(Icons.Default.Clear, contentDescription = TestiLineeEvitate.togli(l.nome), modifier = Modifier.size(18.dp))
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = Oro,
                                selectedLabelColor = Inchiostro,
                                selectedTrailingIconColor = Inchiostro,
                            ),
                            modifier = Modifier.testTag("linea-evitata"),
                        )
                    }
                    if (daEvitare.isNotEmpty() || fermateDaEvitare.isNotEmpty()) {
                        Box {
                            var aperto by remember { mutableStateOf(false) }
                            FilterChip(
                                selected = false,
                                onClick = { aperto = true },
                                label = { Text(TestiLineeEvitate.EVITA) },
                                colors = FilterChipDefaults.filterChipColors(containerColor = Superficie),
                                modifier = Modifier.testTag("evita-linea"),
                            )
                            // il menu e' una finestra a parte: anche qui i testTag come id, per le prove
                            DropdownMenu(
                                expanded = aperto,
                                onDismissRequest = { aperto = false },
                                modifier = Modifier.semantics { testTagsAsResourceId = true },
                            ) {
                                if (daEvitare.isNotEmpty()) TitoloMenu(TestiLineeEvitate.LINEE)
                                daEvitare.forEach { l ->
                                    DropdownMenuItem(
                                        text = { Text(l.nome, fontWeight = FontWeight.Bold) },
                                        leadingIcon = {
                                            Box(Modifier.size(14.dp).background(Color(l.colore.toInt()), CircleShape))
                                        },
                                        onClick = {
                                            aperto = false
                                            Archivio.evitaLinea(l)
                                        },
                                        modifier = Modifier.testTag("evita-" + l.nome),
                                    )
                                }
                                if (fermateDaEvitare.isNotEmpty()) TitoloMenu(TestiLineeEvitate.FERMATE)
                                fermateDaEvitare.forEach { f ->
                                    DropdownMenuItem(
                                        text = { Text(f.nomeNelMenu) },
                                        leadingIcon = {
                                            Box(Modifier.size(14.dp).border(3.dp, Color(f.colore.toInt()), CircleShape))
                                        },
                                        onClick = {
                                            aperto = false
                                            Archivio.evitaLinea(f)
                                        },
                                        modifier = Modifier.testTag("evita-fermata-" + f.nome),
                                    )
                                }
                            }
                        }
                    }
                }
                if (evitate.isNotEmpty()) {
                    Text(TestiLineeEvitate.SPIEGAZIONE, style = MaterialTheme.typography.bodySmall, color = Secondario, modifier = Modifier.padding(top = 4.dp))
                }
            }
            if (serveLaPosizione && !permesso) {
                item {
                    Avviso(
                        avvisoPermessoTragitti(negatoPerSempre),
                    ) {
                        Button(
                            onClick = {
                                if (negatoPerSempre) apriImpostazioniApp(context) else richiestaPermesso.launch(PERMESSI_POSIZIONE)
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Oro, contentColor = Inchiostro),
                        ) { Text(if (negatoPerSempre) tx("Apri le impostazioni") else tx("Usa la mia posizione")) }
                    }
                }
            }
            when (val esito = stato.esito) {
                EsitoTragitti.Vuoto -> if (stato.a == null) {
                    item {
                        Text(
                            tx("Scegli dove vuoi andare: cerca un indirizzo, un luogo o una fermata."),
                            color = Secondario,
                            modifier = Modifier.padding(8.dp),
                        )
                    }
                }
                EsitoTragitti.InCorso -> item {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(8.dp)) {
                        CircularProgressIndicator(color = Accento, modifier = Modifier.size(22.dp), strokeWidth = 3.dp)
                        Text(tx("Calcolo i tragitti…"), color = Secondario, modifier = Modifier.padding(start = 12.dp))
                    }
                }
                is EsitoTragitti.Errore -> item {
                    Avviso(esito.messaggio) {
                        TextButton(onClick = { ambito.launch { stato.cerca(context) } }) { Text(tx("Riprova"), color = Accento) }
                    }
                }
                is EsitoTragitti.Pronto -> {
                    stato.sciopero?.let { s -> item(key = "sciopero") { CartaAvvisoTragitti(s.titolo, s.dettaglio, s.perVoce, "sciopero-tragitti") } }
                    // linee e fermate sospese secondo gli avvisi: "Evitala" ricalcola senza
                    val gia = evitate.map { it.chiave }.toSet()
                    stato.interruzioni.filter { it.evitata.chiave !in gia }.forEach { i ->
                        item(key = "interruzione-" + i.evitata.chiave) { 
                            CartaAvvisoTragitti(i.titolo, i.dettaglio, i.perVoce, "interruzione") { Archivio.evitaLinea(i.evitata) }
                         }
                    }
                    // senza rete, pioggia: come sono stati calcolati e ordinati
                    noteRicerca(esito.risultato, stato.ordine).forEach { nota ->
                        item(key = "nota-" + nota.hashCode()) {
                            Text(
                                nota,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.fillMaxWidth().background(AccentoFondo, RoundedCornerShape(12.dp)).padding(12.dp).testTag("nota-tragitti"),
                            )
                        }
                    }
                    if (esito.cursorePrima != null) {
                        item {
                            TextButton(
                                onClick = { ambito.launch { stato.altri(dopo = false) } },
                                enabled = !stato.caricandoAltri,
                            ) { Text(tx("Partenze precedenti"), color = Accento) }
                        }
                    }
                    if (esito.tragitti.isEmpty()) {
                        item {
                            Text(
                                if (evitate.isNotEmpty()) TestiLineeEvitate.NESSUN_TRAGITTO
                                else tx("Nessun tragitto con i mezzi in questo orario. Prova a cambiare l'ora o il luogo."),
                                color = Secondario,
                                modifier = Modifier.padding(8.dp),
                            )
                            TextButton(onClick = apriTaxi, modifier = Modifier.testTag("taxi-vicino")) { Text(TestiPunti.TAXI_VICINO, color = Accento) }
                        }
                    }
                    if (esito.tragitti.size > 1) {
                        item {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                ordiniTragitti().forEach { (codice, nome) ->
                                    FilterChip(
                                        selected = stato.ordine == codice,
                                        onClick = { stato.ordine = codice },
                                        label = { Text(nome) },
                                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = AccentoFondo, selectedLabelColor = Accento),
                                    )
                                }
                            }
                        }
                    }
                    // quanto cambia partendo un po' prima o un po' dopo (non con un'ora di arrivo o una sosta)
                    if (esito.tragitti.isNotEmpty() && stato.quando !is Quando.Arrivo && stato.sosta == null) {
                        item(key = "quando-partire") {
                            PannelloQuandoPartire(stato.partenzaTrovata, stato.arrivoTrovato, (stato.quando as? Quando.Partenza)?.istante) { parte ->
                                stato.quando = Quando.Partenza(parte)
                                ambito.launch { stato.cerca(context) }
                            }
                        }
                    }
                    itemsIndexed(stato.ordinati(), key = { _, t -> t.chiave }) { i, t ->
                        CartaTragitto(t, adesso, stato.ultime, stato.condivisione, stato.cambi) { apriDettaglio(i) }
                    }
                    if (esito.cursoreDopo != null && esito.tragitti.isNotEmpty()) {
                        item {
                            TextButton(
                                onClick = { ambito.launch { stato.altri(dopo = true) } },
                                enabled = !stato.caricandoAltri,
                            ) { Text(if (stato.caricandoAltri) tx("Cerco…") else tx("Partenze successive"), color = Accento) }
                        }
                    }
                    esito.soloAPiedi?.let { piedi ->
                        item { CartaAPiedi(piedi) { apriDettaglio(-1) } }
                    }
                    item {
                        Text(
                            tx("Calcolato alle {0}. Tocca un tragitto per la mappa e le fermate.", ora(esito.calcolatoAlle)),
                            style = MaterialTheme.typography.bodySmall,
                            color = Secondario,
                            modifier = Modifier.padding(horizontal = 8.dp),
                        )
                    }
                }
            }
            item { Attribuzione() }
        }
    }

    if (daSalvare) {
        val da = stato.da
        val a = stato.a
        if (da != null && a != null) {
            DialogoSalvaTragitto(
                nomeIniziale = nomeTragittoSalvato(da, a),
                chiudi = { daSalvare = false },
                salva = { nome ->
                    Archivio.salvaTragitto(da, a, nome)
                    daSalvare = false
                },
            )
        } else {
            daSalvare = false
        }
    }

    sceltaOrario?.let { arrivo ->
        DialogoOrario(
            arrivo = arrivo,
            iniziale = when (val q = stato.quando) {
                is Quando.Partenza -> q.istante
                is Quando.Arrivo -> q.istante
                Quando.Adesso -> System.currentTimeMillis()
            },
            chiudi = { sceltaOrario = null },
            conferma = { istante ->
                stato.quando = if (arrivo) Quando.Arrivo(istante) else Quando.Partenza(istante)
                sceltaOrario = null
            },
        )
    }
}

/** Il titolo di un gruppo nel menu "Evita" (Linee, Fermate). */
@Composable
private fun TitoloMenu(testo: String) {
    Text(
        testo,
        style = MaterialTheme.typography.labelMedium,
        color = Secondario,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp).semantics { heading() },
    )
}

/** Un avviso di Roma Mobilita' in cima ai tragitti: lo sciopero, o una linea o fermata sospesa con "Evitala" ([evita]). */
@Composable
private fun CartaAvvisoTragitti(titolo: String, dettaglio: String, perVoce: String, tag: String, evita: (() -> Unit)? = null) {
    Card(
        colors = CardDefaults.cardColors(containerColor = AccentoFondo),
        modifier = Modifier.fillMaxWidth().testTag(tag),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Warning, contentDescription = null, tint = Accento, modifier = Modifier.size(22.dp))
            Column(
                Modifier.weight(1f).padding(horizontal = 10.dp).semantics(mergeDescendants = true) { contentDescription = perVoce },
            ) {
                Text(titolo, fontWeight = FontWeight.Bold, color = Accento)
                if (dettaglio.isNotEmpty()) Text(dettaglio, style = MaterialTheme.typography.bodySmall, maxLines = 4, overflow = TextOverflow.Ellipsis)
            }
            if (evita != null) {
                Button(
                    onClick = evita,
                    colors = ButtonDefaults.buttonColors(containerColor = Oro, contentColor = Inchiostro),
                    modifier = Modifier.testTag("evita-interruzione"),
                ) { Text(TestiInterruzioni.EVITALA) }
            }
        }
    }
}

@Composable
internal fun Avviso(testo: String, azione: @Composable () -> Unit = {}) {
    Card(colors = CardDefaults.cardColors(containerColor = AccentoFondo), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(testo, color = Accento)
            azione()
        }
    }
}

@Composable
internal fun ModuloLuoghi(da: Luogo?, a: Luogo?, scegli: (String) -> Unit, inverti: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Superficie),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                CampoLuogo(tx("Da§partenza"), da, tx("Scegli la partenza"), partenza = true) { scegli("da") }
                HorizontalDivider(color = Divisore, modifier = Modifier.padding(start = 44.dp))
                CampoLuogo(tx("A§arrivo"), a, tx("Dove vuoi andare?"), partenza = false) { scegli("a") }
            }
            IconButton(
                onClick = inverti,
                modifier = Modifier.semantics { contentDescription = tx("Scambia partenza e arrivo") },
            ) {
                Text(
                    "⇅",
                    fontSize = 24.sp,
                    color = Accento,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.clearAndSetSemantics { },
                )
            }
        }
    }
}

@Composable
internal fun CampoLuogo(etichetta: String, luogo: Luogo?, vuoto: String, partenza: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .testTag(if (partenza) "campo-da" else "campo-a")
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PallinoTappa(partenza)
        Column(Modifier.padding(start = 14.dp)) {
            Text(etichetta, style = MaterialTheme.typography.labelSmall, color = Secondario)
            Text(
                luogo?.nome ?: vuoto,
                color = if (luogo == null) Secondario else Testo,
                fontWeight = if (luogo == null) FontWeight.Normal else FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (luogo != null && luogo.dettaglio.isNotBlank()) {
                Text(
                    luogo.dettaglio,
                    style = MaterialTheme.typography.bodySmall,
                    color = Secondario,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Cerchio bianco bordato di porpora per la partenza, pieno d'oro per l'arrivo. */
@Composable
fun PallinoTappa(partenza: Boolean, lato: Dp = 16.dp) {
    Box(
        Modifier
            .size(lato)
            .background(if (partenza) Color.White else Oro, CircleShape)
            .border(3.dp, if (partenza) Porpora else Inchiostro, CircleShape),
    )
}

@Composable
private fun SceltaQuando(quando: Quando, scegli: (Boolean?) -> Unit) {
    val colori = FilterChipDefaults.filterChipColors(
        selectedContainerColor = Oro,
        selectedLabelColor = Inchiostro,
        containerColor = Superficie,
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(
            selected = quando == Quando.Adesso,
            onClick = { scegli(null) },
            label = { Text(tx("Adesso")) },
            colors = colori,
        )
        FilterChip(
            selected = quando is Quando.Partenza,
            onClick = { scegli(false) },
            label = { Text(if (quando is Quando.Partenza) tx("Parti {0}", giornoEOra(quando.istante)) else tx("Parti alle…")) },
            colors = colori,
        )
        FilterChip(
            selected = quando is Quando.Arrivo,
            onClick = { scegli(true) },
            label = { Text(if (quando is Quando.Arrivo) tx("Arriva {0}", giornoEOra(quando.istante)) else tx("Arriva entro…")) },
            colors = colori,
        )
    }
}

@Composable
internal fun DialogoOrario(arrivo: Boolean, iniziale: Long, chiudi: () -> Unit, conferma: (Long) -> Unit) {
    // gli orari sono di Roma, anche con il telefono impostato su un altro fuso
    val zona = ZoneId.of("Europe/Rome")
    val inizio = Instant.ofEpochMilli(iniziale).atZone(zona)
    val statoOra = rememberTimePickerState(initialHour = inizio.hour, initialMinute = inizio.minute, is24Hour = true)
    var domani by remember { mutableStateOf(inizio.toLocalDate() == LocalDate.now(zona).plusDays(1)) }

    Dialog(onDismissRequest = chiudi) {
        Surface(shape = RoundedCornerShape(20.dp), color = Superficie) {
            Column(
                // in orizzontale l'orologio e' piu' alto dello schermo: la finestra scorre
                Modifier.verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    if (arrivo) tx("Vuoi arrivare entro le…") else tx("Vuoi partire alle…"),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    val colori = FilterChipDefaults.filterChipColors(selectedContainerColor = Oro, selectedLabelColor = Inchiostro)
                    FilterChip(selected = !domani, onClick = { domani = false }, label = { Text(tx("Oggi")) }, colors = colori)
                    FilterChip(selected = domani, onClick = { domani = true }, label = { Text(tx("Domani")) }, colors = colori)
                }
                TimePicker(state = statoOra)
                Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                    TextButton(onClick = chiudi) { Text(tx("Annulla"), color = Secondario) }
                    TextButton(onClick = {
                        val giorno = LocalDate.now(zona).plusDays(if (domani) 1 else 0)
                        conferma(giorno.atTime(statoOra.hour, statoOra.minute).atZone(zona).toInstant().toEpochMilli())
                    }) { Text(tx("Conferma"), color = Accento, fontWeight = FontWeight.Bold) }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Risultati
// ---------------------------------------------------------------------------

@Composable
private fun CartaTragitto(t: Tragitto, adesso: Long, ultime: Map<String, String>, condivisione: Map<String, String>, cambi: Map<String, List<CambioTragitto>>, onClick: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Superficie),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("tragitto")
            .clickable(onClick = onClick),
    ) {
        // i testi della carta vengono dal motore, uguali sull'iPhone
        val carta = cartaTragitto(t, adesso, ultime, condivisione, cambi)
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // ultima o penultima corsa della giornata: in cima, perche' cambia la scelta
            carta.ultimaCorsa?.let {
                Text(
                    it.uppercase(),
                    color = Accento,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp,
                    letterSpacing = 1.sp,
                    modifier = Modifier.testTag("ultima-corsa"),
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    carta.orari,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                    modifier = Modifier.weight(1f),
                )
                Text(carta.durata, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            }
            carta.partiTra?.let { Text(it, color = Accento, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium) }
            SequenzaTratti(t.tratti)
            carta.sosta?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Accento, fontWeight = FontWeight.Bold, modifier = Modifier.testTag("sosta")) }
            carta.cambio?.let { Text("⚠️ " + it, style = MaterialTheme.typography.bodySmall, color = Accento, fontWeight = if (carta.cambioARischio) FontWeight.Bold else null, modifier = Modifier.testTag("cambio-stretto")) }
            carta.condivisione?.let { Text("🛴 " + it, style = MaterialTheme.typography.bodySmall, color = Accento) }
            carta.primoMezzo?.let { testo ->
                Text(
                    testo,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    carta.cambiEPiedi,
                    style = MaterialTheme.typography.bodySmall,
                    color = Secondario,
                    modifier = Modifier.weight(1f),
                )
                when {
                    t.mezzi.any { it.cancellato } -> Text(tx("Corsa soppressa"), style = MaterialTheme.typography.bodySmall, color = Accento, fontWeight = FontWeight.Bold)
                    t.mezzi.any { it.tempoReale } -> Row(verticalAlignment = Alignment.CenterVertically) {
                        FonteTempo(true)
                        Text(" " + tx("tempo reale"), style = MaterialTheme.typography.labelSmall, color = Accento)
                    }
                    else -> FonteTempo(false)
                }
            }
        }
    }
}

@Composable
private fun CartaAPiedi(t: Tragitto, onClick: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Superficie),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("tragitto-a-piedi")
            .clickable(onClick = onClick),
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            IconaPiedi(lato = 22.dp)
            Column(Modifier.padding(start = 12.dp)) {
                Text(tx("Tutto a piedi: {0}", testoDurata(t.durata)), fontWeight = FontWeight.SemiBold)
                if (t.metriAPiedi > 0) {
                    Text(testoMetri(t.metriAPiedi), style = MaterialTheme.typography.bodySmall, color = Secondario)
                }
            }
        }
    }
}

/** [a piedi 5] › [714] › [Metro B] */
@Composable
fun SequenzaTratti(tratti: List<Tratto>) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        tratti.forEachIndexed { i, tratto ->
            if (i > 0) {
                Box(Modifier.height(24.dp), contentAlignment = Alignment.Center) {
                    Text("›", color = Secondario, fontWeight = FontWeight.Bold)
                }
            }
            Box(Modifier.height(24.dp), contentAlignment = Alignment.Center) {
                if (tratto.aPiedi) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconaPiedi(lato = 16.dp)
                        Text(
                            "${(tratto.durata + 59) / 60}",
                            style = MaterialTheme.typography.bodySmall,
                            color = Secondario,
                        )
                    }
                } else {
                    BadgeLinea(tratto.linea.ifEmpty { tratto.nomeMezzo })
                }
            }
        }
    }
}

/** Omino stilizzato per i tratti a piedi. */
@Composable
fun IconaPiedi(colore: Color = Secondario, lato: Dp = 16.dp) {
    Canvas(Modifier.size(lato)) {
        val w = size.width
        val h = size.height
        val tratto = w * 0.13f
        drawCircle(color = colore, radius = w * 0.12f, center = Offset(w * 0.56f, h * 0.13f))
        drawLine(color = colore, start = Offset(w * 0.53f, h * 0.30f), end = Offset(w * 0.46f, h * 0.60f), strokeWidth = tratto, cap = StrokeCap.Round)
        drawLine(color = colore, start = Offset(w * 0.46f, h * 0.60f), end = Offset(w * 0.28f, h * 0.94f), strokeWidth = tratto, cap = StrokeCap.Round)
        drawLine(color = colore, start = Offset(w * 0.46f, h * 0.60f), end = Offset(w * 0.68f, h * 0.94f), strokeWidth = tratto, cap = StrokeCap.Round)
        drawLine(color = colore, start = Offset(w * 0.51f, h * 0.38f), end = Offset(w * 0.27f, h * 0.52f), strokeWidth = tratto, cap = StrokeCap.Round)
        drawLine(color = colore, start = Offset(w * 0.51f, h * 0.38f), end = Offset(w * 0.76f, h * 0.50f), strokeWidth = tratto, cap = StrokeCap.Round)
    }
}

/** Attribuzione richiesta da Transitous, con il collegamento alle fonti. */
@Composable
fun Attribuzione() {
    val collegamento = LocalUriHandler.current
    Text(
        attribuzioneTransitous(),
        style = MaterialTheme.typography.bodySmall,
        color = Secondario,
        modifier = Modifier
            .fillMaxWidth()
            .clickable { runCatching { collegamento.openUri(Transitous.FONTI) } } // senza un browser non succede nulla
            .padding(horizontal = 8.dp, vertical = 12.dp),
    )
}

// ---------------------------------------------------------------------------
// Scelta di partenza e arrivo
// ---------------------------------------------------------------------------

@Composable
fun SceltaLuogoSchermo(campo: String, indietro: () -> Unit, testoIniziale: String = "") {
    val orario by Archivio.orario.collectAsStateWithLifecycle()
    val preferiti by Archivio.preferiti.collectAsStateWithLifecycle()
    var testo by rememberSaveable { mutableStateOf(testoIniziale) }
    var luoghi by remember { mutableStateOf<List<Luogo>>(emptyList()) }
    var fermate by remember { mutableStateOf<List<Fermata>>(emptyList()) }
    var cercando by remember { mutableStateOf(false) }
    var errore by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val ambito = rememberCoroutineScope()
    val recenti = remember { Archivio.luoghiRecenti() }
    val fermatePreferite by produceState(initialValue = emptyList<Fermata>(), preferiti, orario) {
        value = withContext(Dispatchers.IO) {
            orario?.fermate(preferiti)?.values?.sortedBy { it.nome }.orEmpty()
        }
    }
    val fuoco = remember { FocusRequester() }
    LaunchedEffect(Unit) { fuoco.requestFocus() }

    // la casa e una sosta sono posti fermi: "la mia posizione" non vale
    val perCasa = campo == "casa" || campo == "inizio-casa"
    val fermo = perCasa || campo == "inizio-lavoro" || campo == "sosta" || campo == "incontro-suo" || campo == "semplice"
    val salvati by Archivio.salvati.collectAsStateWithLifecycle()
    // per la casa: i posti dei tragitti salvati, i recenti e le preferite
    val proposte = remember(fermatePreferite, salvati) {
        if (perCasa) luoghiPerCasa(salvati, recenti, fermatePreferite) else emptyList()
    }

    fun scegli(luogo: Luogo) {
        if (!perCasa) Archivio.ricordaLuogo(luogo)
        when (campo) {
            "da" -> StatoTragitto.da = luogo
            "casa" -> Archivio.impostaUltimoMezzo(Archivio.ultimoMezzo.value.conCasa(luogo))
            "sosta" -> StatoTragitto.sosta = SostaRichiesta(luogo, StatoTragitto.sosta?.minuti ?: 15)
            "volo" -> SceltaVolo.parti(luogo)
            "incontro-mio" -> SceltaIncontro.scegliMio(luogo)
            "incontro-suo" -> SceltaIncontro.scegliSuo(luogo)
            "semplice" -> SceltaSemplice.scelta = luogo
            "raggio" -> SceltaRaggio.parti(luogo)
            "inizio-casa" -> SceltaPrimoAvvio.casa = luogo
            "inizio-lavoro" -> SceltaPrimoAvvio.lavoro = luogo
            else -> StatoTragitto.a = luogo
        }
        indietro()
    }

    LaunchedEffect(testo, orario) {
        val t = testo.trim()
        errore = null
        if (t.length < 3) {
            luoghi = emptyList()
            fermate = emptyList()
            cercando = false
            return@LaunchedEffect
        }
        delay(400)
        fermate = withContext(Dispatchers.IO) { orario?.cercaFermate(t)?.take(5).orEmpty() }
        cercando = true
        try {
            luoghi = Transitous.cerca(t, ultimaPosizioneNota()?.let { Punto(it.latitude, it.longitude) })
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            luoghi = emptyList()
            errore = tx("La ricerca degli indirizzi non è disponibile: controlla la connessione.")
        } finally {
            cercando = false
        }
    }

    Scaffold(
        topBar = { BarraSuperiore(titoloCampo(campo), indietro = indietro) },
    ) { margini ->
        Column(
            Modifier
                .padding(margini)
                .consumeWindowInsets(margini)
                .imePadding() // i risultati restano sopra la tastiera
                .fillMaxSize(),
        ) {
            OutlinedTextField(
                value = testo,
                onValueChange = { testo = it },
                placeholder = { Text(tx("Indirizzo, luogo o fermata")) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    if (testo.isNotEmpty()) {
                        IconButton(onClick = { testo = "" }) { Icon(Icons.Filled.Clear, contentDescription = tx("Cancella")) }
                    }
                },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
                    .focusRequester(fuoco),
            )
            if (cercando) {
                LinearProgressIndicator(color = Accento, modifier = Modifier.fillMaxWidth())
            } else {
                Spacer(Modifier.height(4.dp))
            }
            LazyColumn(Modifier.fillMaxSize()) {
                if (testo.trim().length < 3) {
                    if (perCasa) {
                        item {
                            RigaLuogo(
                                icona = { Icon(Icons.Filled.LocationOn, contentDescription = null, tint = Accento) },
                                nome = TestiUltimoMezzo.SONO_QUI,
                                dettaglio = TestiUltimoMezzo.SONO_QUI_NOTA,
                            ) {
                                ambito.launch {
                                    // la casa resta per sempre: solo una posizione di adesso e precisa, mai quella di prima
                                    val p = posizioneAttuale(context)?.takeIf { it.etaMs() < 2 * 60_000L && it.precisione() <= 150f }
                                    if (p != null) scegli(casaQui(p.latitude, p.longitude)) else errore = tx("Posizione non disponibile: attiva la localizzazione e riprova.")
                                }
                            }
                        }
                        errore?.let { e -> item { Text(e, color = Secondario, modifier = Modifier.padding(16.dp)) } }
                        items(proposte) { l -> RigaLuogo(icona = { IconaLuogo(l.tipo) }, nome = l.nome, dettaglio = l.dettaglio) { scegli(l) } }
                        return@LazyColumn
                    }
                    if (!fermo) item {
                        RigaLuogo(
                            icona = { Icon(Icons.Filled.LocationOn, contentDescription = null, tint = Accento) },
                            nome = tx("La mia posizione"),
                            dettaglio = tx("Dal telefono: va a Transitous solo per calcolare il tragitto"),
                        ) { scegli(Luogo.posizione()) }
                    }
                    val conosciuti = if (fermo) recenti.filter { it.haCoordinate } else recenti
                    if (conosciuti.isNotEmpty()) {
                        item { Intestazione(tx("Recenti")) }
                        items(conosciuti) { l -> RigaLuogo(icona = { IconaLuogo(l.tipo) }, nome = l.nome, dettaglio = l.dettaglio) { scegli(l) } }
                    }
                    if (fermatePreferite.isNotEmpty()) {
                        item { Intestazione(tx("Fermate preferite")) }
                        items(fermatePreferite) { f ->
                            RigaLuogo(
                                icona = { Icon(Icons.Filled.Favorite, contentDescription = null, tint = Accento) },
                                nome = f.nome,
                                dettaglio = tx("Palina {0}", f.codice),
                            ) { scegli(f.comeLuogo()) }
                        }
                    }
                } else {
                    if (fermate.isNotEmpty()) {
                        item { Intestazione(tx("Fermate")) }
                        items(fermate) { f ->
                            RigaLuogo(icona = { IconaLuogo(TipoLuogo.FERMATA) }, nome = f.nome, dettaglio = tx("Palina {0}", f.codice)) {
                                scegli(f.comeLuogo())
                            }
                        }
                    }
                    if (luoghi.isNotEmpty()) {
                        item { Intestazione(tx("Indirizzi e luoghi")) }
                        items(luoghi) { l -> RigaLuogo(icona = { IconaLuogo(l.tipo) }, nome = l.nome, dettaglio = l.dettaglio) { scegli(l) } }
                    }
                    errore?.let { e -> item { Text(e, color = Secondario, modifier = Modifier.padding(16.dp)) } }
                    if (!cercando && errore == null && luoghi.isEmpty() && fermate.isEmpty()) {
                        item { Text(tx("Nessun risultato per \"{0}\".", testo.trim()), color = Secondario, modifier = Modifier.padding(16.dp)) }
                    }
                }
            }
        }
    }
}

private fun titoloCampo(campo: String): String = when (campo) {
    "da" -> tx("Da dove parti?")
    "casa" -> TestiUltimoMezzo.DOVE
    "inizio-casa" -> TestiPrimoAvvio.CASA
    "inizio-lavoro" -> TestiPrimoAvvio.LAVORO
    "sosta" -> TestiSosta.AGGIUNGI
    "volo", "incontro-mio", "raggio" -> tx("Da dove parti?")
    "incontro-suo" -> TestiIncontro.ALTRO
    else -> tx("Dove vai?")
}

/** "Passa per...": senza sosta apre la scelta del posto; con la sosta il menu di quanto fermarsi, e per toglierla. */
@Composable
private fun SceltaSosta(sosta: SostaRichiesta?, scegliLuogo: () -> Unit, cambia: (SostaRichiesta?) -> Unit) {
    var aperto by remember { mutableStateOf(false) }
    Box {
        FilterChip(
            selected = sosta != null,
            onClick = { if (sosta == null) scegliLuogo() else aperto = true },
            label = { Text(sosta?.let { TestiSosta.etichetta(it) } ?: TestiSosta.AGGIUNGI) },
            trailingIcon = if (sosta == null) null else {
                {
                    Icon(
                        Icons.Default.Clear,
                        contentDescription = TestiSosta.TOGLI,
                        modifier = Modifier.size(18.dp).clickable { cambia(null) },
                    )
                }
            },
            colors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = Oro,
                selectedLabelColor = Inchiostro,
                selectedTrailingIconColor = Inchiostro,
                containerColor = Superficie,
            ),
            modifier = Modifier.testTag("passa-per"),
        )
        DropdownMenu(expanded = aperto && sosta != null, onDismissRequest = { aperto = false }, modifier = Modifier.semantics { testTagsAsResourceId = true }) {
            TitoloMenu(TestiSosta.DURATA)
            minutiSosta().forEach { m ->
                DropdownMenuItem(
                    text = { Text(TestiSosta.minuti(m), fontWeight = if (m == sosta?.minuti) FontWeight.Bold else FontWeight.Normal) },
                    onClick = {
                        aperto = false
                        sosta?.let { cambia(it.copy(minuti = m)) }
                    },
                )
            }
            DropdownMenuItem(
                text = { Text(TestiSosta.TOGLI, color = Accento) },
                onClick = {
                    aperto = false
                    cambia(null)
                },
                modifier = Modifier.testTag("togli-sosta"),
            )
        }
    }
}

@Composable
private fun IconaLuogo(tipo: TipoLuogo) {
    when (tipo) {
        TipoLuogo.FERMATA -> Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .size(14.dp)
                    .background(Color.White, CircleShape)
                    .border(3.dp, Porpora, CircleShape),
            )
        }
        TipoLuogo.POSIZIONE -> Icon(Icons.Filled.LocationOn, contentDescription = null, tint = Accento)
        else -> Icon(Icons.Filled.Place, contentDescription = null, tint = Secondario)
    }
}

@Composable
private fun RigaLuogo(icona: @Composable () -> Unit, nome: String, dettaglio: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .testTag("luogo")
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(28.dp), contentAlignment = Alignment.Center) { icona() }
        Column(Modifier.padding(start = 12.dp)) {
            Text(nome, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (dettaglio.isNotBlank()) {
                Text(dettaglio, style = MaterialTheme.typography.bodySmall, color = Secondario, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    HorizontalDivider(color = Divisore)
}
