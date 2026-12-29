@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package it.palinaroma.ui

import android.speech.RecognizerIntent
import it.palinaroma.dati.indirizzoSegnalazione
import it.palinaroma.dati.TestiSegnalazione
import it.palinaroma.dati.Segnalazioni
import android.net.Uri
import android.content.Intent
import it.palinaroma.dati.TestiVersione
import it.palinaroma.dati.AvvisoVersione
import it.palinaroma.dati.NuovaVersione
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import it.palinaroma.Richieste
import it.palinaroma.avviso.Avvisatore
import it.palinaroma.dati.Luogo
import it.palinaroma.dati.condivisioneVicino
import it.palinaroma.dati.RiquadroCondivisione
import it.palinaroma.dati.titoloSciopero
import it.palinaroma.dati.scioperoInVista
import it.palinaroma.dati.SchedaAvviso
import it.palinaroma.dati.chiusureInVista
import it.palinaroma.dati.PianoB
import it.palinaroma.dati.pianiBInVista
import it.palinaroma.dati.Sciopero
import it.palinaroma.dati.titoloSeiVicino
import it.palinaroma.dati.avvisoNotte
import it.palinaroma.dati.titoloAbituale
import it.palinaroma.dati.fermataAbituale
import it.palinaroma.dati.cartaTragittoSalvato
import it.palinaroma.dati.tragittoDiRitorno
import it.palinaroma.dati.Archivio
import it.palinaroma.dati.treniDaControllare
import it.palinaroma.dati.TestiCalendario
import it.palinaroma.dati.TestiVolo
import it.palinaroma.dati.cartaAbbonamento
import it.palinaroma.dati.voloInVista
import it.palinaroma.dati.appuntamentiInVista
import it.palinaroma.sfondo.Sveglie
import it.palinaroma.dati.tx
import it.palinaroma.dati.Arrivo
import it.palinaroma.dati.ArriviFermate
import it.palinaroma.dati.CaricatoreArrivi
import it.palinaroma.dati.richiestaHome
import it.palinaroma.dati.Fermata
import it.palinaroma.dati.Linea
import it.palinaroma.dati.Orario
import it.palinaroma.dati.Rete
import it.palinaroma.dati.StatoAggiornamento
import it.palinaroma.dati.ancoraAttesi
import it.palinaroma.dati.distanzaMetri
import it.palinaroma.dati.dividiArrivi
import it.palinaroma.dati.fraseArrivo
import it.palinaroma.dati.lineeFissate
import it.palinaroma.dati.minutiAttesa
import it.palinaroma.dati.posizioni
import it.palinaroma.dati.precisione
import it.palinaroma.dati.fermatePreferite
import it.palinaroma.dati.ordinaPreferite
import it.palinaroma.dati.schedaPreferita
import it.palinaroma.dati.testoAggiornato
import it.palinaroma.dati.testoMetri
import it.palinaroma.dati.dettagliArrivo
import it.palinaroma.dati.testoAffollamento
import it.palinaroma.dati.Lingua
import it.palinaroma.dati.Lingue
import it.palinaroma.dati.TestiVoce
import it.palinaroma.dati.comandoAVoce
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

data class FermataConLinee(val fermata: Fermata, val distanza: Double?, val linee: List<String>)

private fun Orario.conLinee(fermata: Fermata, distanza: Double?) =
    FermataConLinee(fermata, distanza, stazioneUnita(fermata.id).flatMap { lineeAllaFermata(it) }.map { it.linea.nome }.distinct())

/** Spazio in fondo agli elenchi, perche' il pulsante tx("Come arrivo…") non copra le ultime righe. */
private val SOTTO_IL_PULSANTE = PaddingValues(bottom = 96.dp)

@Composable
fun HomeSchermo(
    apriFermata: (String) -> Unit,
    apriLinea: (String) -> Unit,
    apriOrario: () -> Unit,
    apriTragitto: () -> Unit,
    apriTragittoVerso: (String) -> Unit,
    apriScendi: () -> Unit = {},
    apriStato: () -> Unit = {},
    apriMese: () -> Unit = {},
    apriRichiesta: (String) -> Unit = {},
    apriViaggio: () -> Unit = {},
    apriMappa: () -> Unit = {},
    apriIncontro: () -> Unit = {},
    apriVolo: () -> Unit = {},
    apriAcqua: () -> Unit = {},
    apriZtl: () -> Unit = {},
    apriInquadra: () -> Unit = {},
    apriRaggio: () -> Unit = {},
    apriRete: () -> Unit = {},
    apriVedere: () -> Unit = {},
) {
    val orario by Archivio.orario.collectAsStateWithLifecycle()
    val pronto by Archivio.pronto.collectAsStateWithLifecycle()
    var cercando by rememberSaveable { mutableStateOf(false) }
    // dalla scorciatoia "Numero della palina": la ricerca con la tastiera dei numeri
    val cercaPalina by Richieste.cercaPalina.collectAsStateWithLifecycle()
    LaunchedEffect(cercaPalina) { if (cercaPalina) cercando = true }
    // dal microfono: la ricerca con quello che si e' detto
    val daCercare by Richieste.daCercare.collectAsStateWithLifecycle()
    LaunchedEffect(daCercare) { if (daCercare != null) cercando = true }
    val chiudiRicerca = {
        cercando = false
        Richieste.cercaPalina(false)
        Richieste.cerca(null)
    }
    BackHandler(enabled = cercando) { chiudiRicerca() }

    Scaffold(
        containerColor = Sfondo,
        topBar = {
            BarraSuperiore("Palina Roma", azioni = {
                IconButton(onClick = apriOrario) {
                    Icon(Icons.Filled.Settings, contentDescription = tx("Impostazioni"))
                }
            })
        },
        floatingActionButton = {
            if (!cercando) {
                ExtendedFloatingActionButton(
                    onClick = apriTragitto,
                    containerColor = Oro,
                    contentColor = Inchiostro,
                    icon = { Icon(Icons.Filled.Place, contentDescription = null) },
                    text = { Text(tx("Come arrivo…"), fontWeight = FontWeight.Bold) },
                    // il testo del pulsante non arriva al lettore di schermo: lo si dice qui
                    modifier = Modifier
                        .testTag("come-arrivo")
                        .semantics { contentDescription = tx("Come arrivo") },
                )
            }
        },
    ) { margini ->
        Column(
            Modifier
                .padding(margini)
                .consumeWindowInsets(margini)
                .imePadding() // con la tastiera aperta l'elenco finisce sopra la tastiera, non sotto
                .fillMaxSize(),
        ) {
            val o = orario
            if (o == null) {
                if (pronto) {
                    PannelloOrario(Modifier.padding(16.dp), primaVolta = true)
                } else {
                    // primo avvio: si sta copiando l'orario incluso nell'app (un paio di secondi)
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(tx("Preparo l'orario…"), color = Secondario)
                        LinearProgressIndicator(color = Accento, trackColor = AccentoFondo, modifier = Modifier.fillMaxWidth())
                    }
                }
                return@Column
            }
            if (cercando) {
                SchedaCerca(o, apriFermata, apriLinea, apriTragittoVerso, chiudi = chiudiRicerca, numeri = cercaPalina, detto = daCercare)
            } else {
                Tabellone(
                    o, apriFermata, apriCerca = { cercando = true }, apriOrario = apriOrario, apriTragitto = apriTragitto, apriScendi = apriScendi,
                    apriStato = apriStato, apriMese = apriMese, apriRichiesta = apriRichiesta,
                    apriViaggio = apriViaggio, apriMappa = apriMappa, apriIncontro = apriIncontro, apriVolo = apriVolo, apriAcqua = apriAcqua, apriZtl = apriZtl,
                    apriInquadra = apriInquadra, apriRaggio = apriRaggio, apriRete = apriRete, apriVedere = apriVedere,
                )
            }
        }
    }
}

/**
 * Tiene aggiornati i passaggi delle fermate in Home, ogni 30 secondi e solo
 * mentre la Home si vede (il calcolo e' nel motore condiviso: [CaricatoreArrivi]).
 */
@Composable
private fun rememberArriviHome(orario: Orario, complete: List<Fermata>, soloTempoReale: List<String>, riprova: Int): ArriviFermate {
    var stato by remember { mutableStateOf(ArriviFermate()) }
    val ciclo = LocalLifecycleOwner.current
    val caricatore = remember { CaricatoreArrivi() }
    val idComplete = complete.map { it.id }
    LaunchedEffect(orario, idComplete, soloTempoReale, riprova) {
        ciclo.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                stato = caricatore.aggiorna(orario, complete, soloTempoReale, stato)
                delay(30_000)
            }
        }
    }
    return stato
}

/** La posizione e le fermate vicine, con il permesso che serve per averle. */
@Stable
private class StatoVicino {
    var negatoPerSempre by mutableStateOf(false)
    var messaggio by mutableStateOf<String?>(null)
    var fermate by mutableStateOf<List<FermataConLinee>>(emptyList())
    var precisione by mutableStateOf<Float?>(null)
    var affinando by mutableStateOf(false)
    var lat by mutableStateOf<Double?>(null)
    var lon by mutableStateOf<Double?>(null)
    var tentativo by mutableIntStateOf(0)
}

@Composable
private fun rememberVicine(orario: Orario): Triple<StatoVicino, Boolean, () -> Unit> {
    val context = LocalContext.current
    val stato = remember { StatoVicino() }
    var permesso by rememberPermessoPosizione()
    val richiesta = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { esiti ->
        permesso = esiti.values.any { it }
        if (permesso) stato.tentativo++ else stato.negatoPerSempre = permessoNegatoPerSempre(context)
    }
    // le fermate compaiono con la prima posizione (anche approssimativa) e si
    // aggiornano man mano che arriva una posizione piu' precisa
    // solo con Palina davanti: in sottofondo (anche con un "Avvisami" in corso) il GPS resta spento
    val cicloVita = LocalLifecycleOwner.current
    suspend fun segui() {
        if (stato.fermate.isEmpty()) stato.messaggio = tx("Cerco la tua posizione…")
        stato.affinando = true
        var usataLat = Double.NaN
        var usataLon = Double.NaN
        var usataPrecisione = Float.MAX_VALUE
        try {
            posizioni(context).collect { p ->
                stato.precisione = p.precisione()
                val spostamento = if (usataLat.isNaN()) Double.MAX_VALUE
                else distanzaMetri(usataLat, usataLon, p.latitude, p.longitude)
                if (spostamento > 15 || p.precisione() < usataPrecisione / 2) {
                    usataLat = p.latitude
                    usataLon = p.longitude
                    usataPrecisione = p.precisione()
                    val trovate = withContext(Dispatchers.IO) {
                        orario.fermateVicineUnite(p.latitude, p.longitude)
                            .map { (fermata, distanza) -> orario.conLinee(fermata, distanza) }
                    }
                    stato.lat = p.latitude
                    stato.lon = p.longitude
                    stato.fermate = trovate
                    stato.messaggio = if (trovate.isEmpty()) tx("Nessuna fermata entro 700 metri.") else null
                }
            }
        } finally {
            stato.affinando = false
        }
        if (usataLat.isNaN()) stato.messaggio = tx("Posizione non disponibile: attiva la localizzazione e riprova.")
    }
    LaunchedEffect(permesso, stato.tentativo, orario) {
        if (permesso) cicloVita.repeatOnLifecycle(Lifecycle.State.RESUMED) { segui() }
    }
    val chiedi: () -> Unit = { richiesta.launch(PERMESSI_POSIZIONE) }
    return Triple(stato, permesso, chiedi)
}

/** La Home: la preferita a cui sei vicino in cima, poi le altre preferite e le fermate vicine, tutte con i minuti. */
@Composable
private fun Tabellone(
    orario: Orario,
    apriFermata: (String) -> Unit,
    apriCerca: () -> Unit,
    apriOrario: () -> Unit,
    apriTragitto: () -> Unit,
    apriScendi: () -> Unit,
    apriStato: () -> Unit,
    apriMese: () -> Unit,
    apriRichiesta: (String) -> Unit,
    apriViaggio: () -> Unit,
    apriMappa: () -> Unit,
    apriIncontro: () -> Unit,
    apriVolo: () -> Unit,
    apriAcqua: () -> Unit,
    apriZtl: () -> Unit,
    apriInquadra: () -> Unit,
    apriRaggio: () -> Unit,
    apriRete: () -> Unit,
    apriVedere: () -> Unit,
) {
    val context = LocalContext.current
    val avvisoInCorso by Avvisatore.stato.collectAsStateWithLifecycle()
    val salvati by Archivio.salvati.collectAsStateWithLifecycle()
    val partenze by Archivio.partenze.collectAsStateWithLifecycle()
    // le partenze dei tragitti salvati: ogni minuto si guarda se servono di nuove (al massimo ogni 2 minuti),
    // solo mentre la Home si vede (a schermo spento, con un "Avvisami" in corso, niente rete inutile)
    val cicloVita = LocalLifecycleOwner.current
    LaunchedEffect(salvati) {
        cicloVita.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                salvati.forEach { t -> seRiesce { Archivio.aggiornaPartenze(t) } }
                delay(60_000)
            }
        }
    }
    val apriSalvato: (Luogo, Luogo) -> Unit = { da, a ->
        StatoTragitto.nuovo(da, a)
        apriTragitto()
    }
    val preferiti by Archivio.preferiti.collectAsStateWithLifecycle()
    val nomi by Archivio.nomi.collectAsStateWithLifecycle()
    // gli scioperi dagli avvisi di Roma Mobilita' (ogni 30 minuti; il feed resta in memoria)
    val sciopero by produceState<Sciopero?>(initialValue = null) {
        cicloVita.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                value = scioperoInVista()
                delay(30 * 60_000L)
            }
        }
    }
    val chiaviFissate by Archivio.fissate.collectAsStateWithLifecycle()
    // la metro (o la ferrovia, o il tram) che ti interessa e' ferma, o una sua stazione e' chiusa
    val sceltaAvvisi by Archivio.sceltaAvvisi.collectAsStateWithLifecycle()
    val chiusure by produceState(initialValue = emptyList<SchedaAvviso>(), orario, sceltaAvvisi, preferiti, chiaviFissate) {
        cicloVita.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                value = withContext(Dispatchers.IO) { chiusureInVista(orario, Archivio.lineeConAvvisiAdesso().linee, System.currentTimeMillis()) }
                delay(5 * 60_000L)
            }
        }
    }
    // la linea ferma e' quella di un tragitto salvato: come andarci lo stesso
    val pianiB by produceState(initialValue = emptyList<PianoB>(), orario, salvati, chiusure.map { it.id }) {
        if (salvati.isEmpty()) {
            value = emptyList()
            return@produceState
        }
        cicloVita.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                value = withContext(Dispatchers.IO) {
                    pianiBInVista(orario, salvati, Archivio.partenzeNote(), Archivio.posizioneRicordata(), System.currentTimeMillis())
                }
                delay(10 * 60_000L)
            }
        }
    }
    val aggiornamento by Archivio.aggiornamento.collectAsStateWithLifecycle()
    val (vicino, permessoPosizione, chiediPermesso) = rememberVicine(orario)
    // i mezzi in condivisione: per la posizione (a passi di circa 100 m), ogni 2 minuti
    val chiaveQui = vicino.lat?.let { la -> vicino.lon?.let { lo -> (la * 1000).toInt() to (lo * 1000).toInt() } }
    val condivisione by produceState<RiquadroCondivisione?>(initialValue = null, chiaveQui) {
        val la = vicino.lat ?: return@produceState
        val lo = vicino.lon ?: return@produceState
        cicloVita.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                value = seRiesce { condivisioneVicino(la, lo) } ?: value
                delay(120_000L)
            }
        }
    }
    val statoFerro = rememberStatoFerro(orario)
    val biglietto by Archivio.biglietto.collectAsStateWithLifecycle()
    val abbonamento by Archivio.abbonamento.collectAsStateWithLifecycle()
    val mappaDalVivo by Archivio.mappaDalVivo.collectAsStateWithLifecycle()
    val partenzaVolo by Archivio.partenzaVolo.collectAsStateWithLifecycle()
    val volo by Archivio.volo.collectAsStateWithLifecycle()
    LaunchedEffect(volo, orario) {
        if (volo != null) cicloVita.repeatOnLifecycle(Lifecycle.State.RESUMED) { seRiesce { Sveglie.leggiVolo(context.applicationContext) } }
    }
    val contaMese by Archivio.contaMese.collectAsStateWithLifecycle()
    val mieiTreni by Archivio.mieiTreni.collectAsStateWithLifecycle()
    val appuntamenti by Archivio.appuntamenti.collectAsStateWithLifecycle()
    // gli appuntamenti si rileggono tornando in Palina: la posizione e il calendario possono essere cambiati
    val conCalendario by Archivio.conCalendario.collectAsStateWithLifecycle()
    // e quando ci si e' spostati (mezzo chilometro circa); se non e' cambiato niente non si ricalcola
    LaunchedEffect(conCalendario, orario, vicino.lat?.let { (it * 200).toInt() }, vicino.lon?.let { (it * 200).toInt() }) {
        if (conCalendario) cicloVita.repeatOnLifecycle(Lifecycle.State.RESUMED) { seRiesce { Sveglie.leggiCalendario(context.applicationContext) } }
    }
    var riprova by remember { mutableIntStateOf(0) }
    var adessoMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            adessoMs = System.currentTimeMillis()
            delay(5_000)
        }
    }
    val adesso = adessoMs / 1000

    val fermatePreferite by produceState(initialValue = emptyList<Fermata>(), preferiti, orario) {
        value = withContext(Dispatchers.IO) { fermatePreferite(orario, preferiti) }
    }
    val lat = vicino.lat
    val lon = vicino.lon
    // la preferita a cui sei vicino in cima, le altre dalla piu' vicina; senza posizione in ordine di nome
    val ordine = remember(fermatePreferite, lat, lon) { ordinaPreferite(fermatePreferite, lat, lon) }
    val inEvidenza = ordine.evidenza
    val preferiteOrdinate: List<Pair<Fermata, Double?>> = ordine.ordinate
    // la fermata che di solito apri a quest'ora (si riguarda ogni minuto), come sull'iPhone
    val abitudini by Archivio.abitudini.collectAsStateWithLifecycle()
    val nuovaVersione by NuovaVersione.avviso.collectAsStateWithLifecycle()
    val resoconto by Segnalazioni.resoconto.collectAsStateWithLifecycle()
    val minuto = adessoMs / 60_000
    val idAbituale = remember(abitudini, inEvidenza, minuto) {
        fermataAbituale(abitudini, adessoMs, setOfNotNull(inEvidenza?.first?.id))
    }
    val abituale by produceState<Pair<Fermata, Double?>?>(null, idAbituale, orario, lat, lon) {
        value = idAbituale?.let { id ->
            withContext(Dispatchers.IO) { orario.fermata(id) }?.let { f ->
                f to if (lat != null && lon != null) distanzaMetri(lat, lon, f.lat, f.lon) else null
            }
        }
    }
    // quali fermate chiedere (preferite e vicine): la regola e' nel motore, uguale sull'iPhone
    val richiesta = remember(preferiteOrdinate, vicino.fermate, abituale) {
        richiestaHome(preferiteOrdinate.map { it.first }, vicino.fermate.map { it.fermata }, conFeedRoma = true, abituale = abituale?.first)
    }
    val arrivi = rememberArriviHome(
        orario,
        complete = richiesta.complete,
        soloTempoReale = richiesta.soloTempoReale,
        riprova = riprova,
    )
    val lineePerFermata = remember(vicino.fermate) { vicino.fermate.associate { it.fermata.id to it.linee } }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = SOTTO_IL_PULSANTE) {
        item { CampoCerca(apriCerca) }
        item(key = "pulsanti") {
            PulsantiHome(
                statoFerro, conBiglietto = biglietto?.valido(adessoMs) == true || abbonamento?.valido(adessoMs) == true, conMese = contaMese, conMappa = mappaDalVivo,
                apriStato = apriStato, apriMese = apriMese, apriMappa = apriMappa, apriIncontro = apriIncontro, apriVolo = apriVolo, apriAcqua = apriAcqua, apriZtl = apriZtl,
                apriInquadra = apriInquadra, apriRaggio = apriRaggio, apriRete = apriRete, apriVedere = apriVedere,
            )
        }
        avvisoInCorso?.let { s ->
            item(key = "avviso") { SchedaAvvisoInCorso(s, apriScendi, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), apriViaggio) }
        }
        // il treno di ogni giorno, quando sta per partire
        items(treniDaControllare(mieiTreni, adessoMs), key = { "treno-" + it.first.id }) { (t, parte) ->
            CartaMioTreno(t, parte, Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) { apriFermata(t.fermataId) }
        }
        if (biglietto?.valido(adessoMs) == true) {
            item(key = "biglietto") { BigliettoInCorso(adessoMs, Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
        }
        // l'abbonamento che sta per scadere, o scaduto da poco
        abbonamento?.let { a ->
            cartaAbbonamento(a, adessoMs)?.takeIf { it.inHome }?.let { c ->
                item(key = "abbonamento") { SchedaAbbonamento(a, c, Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
            }
        }
        // il volo salvato: quando uscire per l'aeroporto
        voloInVista(partenzaVolo, adessoMs)?.let { p ->
            item(key = "titolo-volo") { Intestazione(TestiVolo.SEZIONE) }
            item(key = "volo") { CartaAppuntamento(p, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), apriVolo) }
        }
        // "Dal calendario": quando uscire per gli appuntamenti
        val inVista = appuntamentiInVista(appuntamenti, adessoMs)
        if (inVista.isNotEmpty()) {
            item(key = "titolo-calendario") { Intestazione(TestiCalendario.SEZIONE) }
            items(inVista, key = { "c-" + it.id }) { a ->
                CartaAppuntamento(a, Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) { apriRichiesta(a.apri) }
            }
        }
        if (salvati.isNotEmpty()) {
            item(key = "titolo-tragitti") { Intestazione(tx("I tuoi tragitti")) }
            items(salvati, key = { "t-" + it.id }) { t ->
                Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    CartaTragittoSalvato(
                        t,
                        cartaTragittoSalvato(t, partenze[t.id], adessoMs),
                        apri = { apriSalvato(t.partenza, t.arrivo) },
                        ritorno = tragittoDiRitorno(t)?.let { (da, a) -> { apriSalvato(da, a) } },
                        rimuovi = { Archivio.rimuoviTragitto(t.id) },
                    )
                }
            }
        }
        // la metro di un tragitto salvato e' ferma: subito sotto, come andarci lo stesso
        items(pianiB, key = { "pianob-" + it.tragitto.id }) { p ->
            CartaPianoB(p, Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                Archivio.applicaPianoB(p.evitate)
                apriSalvato(p.tragitto.partenza, p.tragitto.arrivo)
            }
        }
        if (Archivio.daAggiornare() && aggiornamento !is StatoAggiornamento.InCorso) {
            item {
                Text(
                    tx("L'orario ha più di una settimana: tocca qui per aggiornarlo."),
                    color = Testo,
                    modifier = Modifier
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .fillMaxWidth()
                        .background(AccentoFondo, RoundedCornerShape(14.dp))
                        .clickable(onClick = apriOrario)
                        .padding(12.dp),
                )
            }
        }
        if (arrivi.errore) {
            item {
                AvvisoRete(
                    if (arrivi.aggiornatoAlle > 0) tx("Non riesco ad aggiornare: i tempi sono quelli delle {0}.", ora(arrivi.aggiornatoAlle))
                    else tx("Non riesco a leggere i tempi d'attesa. Controlla la connessione."),
                    riprova = { riprova++ },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
        }

        // la metro ferma o una stazione chiusa, sulle linee di cui vuoi gli avvisi
        if (chiusure.isNotEmpty()) {
            item(key = "chiusure") { SchedaAvvisiRoma(chiusure, Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
        }

        // uno sciopero oggi o nei prossimi giorni, con le fasce garantite
        sciopero?.let { sc ->
            item(key = "sciopero") { SchedaSciopero(sc, Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
        }

        if (arrivi.romaFerma && !arrivi.errore && preferiteOrdinate.any { Rete.di(it.first.id) == Rete.ROMA }) {
            item {
                AvvisoFonte(
                    tx("Roma Mobilità ora non pubblica il tempo reale: i tempi di Roma sono calcolati sull'orario."),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
        }

        // "Palina si e' chiusa per un errore": segnalarlo?
        resoconto?.let { r ->
            item(key = "segnalazione") { SchedaSegnalazione(r, Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
        }

        // "E' uscita Palina 0.30" (APK installato a mano)
        nuovaVersione?.let { v ->
            item(key = "versione-" + v.codice) { SchedaNuovaVersione(v, Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
        }

        // la notte: la metro chiude, poi i notturni
        avvisoNotte(adessoMs, statoFerro)?.let { testo ->
            item(key = "notte") { AvvisoFonte(testo, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
        }

        // "DI SOLITO A QUEST'ORA · LAVORO": la fermata che apri di solito adesso
        abituale?.let { (f, d) ->
            item(key = "titolo-abituale") { TitoloConAggiornamento(titoloAbituale(nomi[f.id]), arrivi.aggiornatoAlle, adessoMs) }
            item(key = "abituale-" + f.id) {
                SchedaPreferita(f, null, d, arrivi.perFermata[f.id], lineeFissate(f.id, chiaviFissate), adesso) { apriFermata(f.id) }
            }
        }

        if (preferiteOrdinate.isNotEmpty()) {
            val evidenza = inEvidenza?.first
            val primaRiga: List<Pair<Fermata, Double?>> = inEvidenza?.let { listOf(it.first to it.second) } ?: emptyList()
            // la fermata abituale non si ripete tra le preferite
            val resto = preferiteOrdinate.filter { it.first.id != evidenza?.id && it.first.id != abituale?.first?.id }
            if (primaRiga.isNotEmpty()) {
                // come nel disegno: "SEI VICINO A · LAVORO" col nome che hai dato alla fermata
                item { TitoloConAggiornamento(titoloSeiVicino(evidenza?.let { nomi[it.id] }), arrivi.aggiornatoAlle, adessoMs) }
                items(primaRiga, key = { "e-" + it.first.id }) { (f, d) ->
                    SchedaPreferita(f, null, d, arrivi.perFermata[f.id], lineeFissate(f.id, chiaviFissate), adesso) { apriFermata(f.id) }
                }
            }
            if (resto.isNotEmpty()) {
                item {
                    if (primaRiga.isEmpty()) TitoloConAggiornamento(tx("Preferiti"), arrivi.aggiornatoAlle, adessoMs)
                    else Intestazione(tx("Altri preferiti"))
                }
                items(resto, key = { "p-" + it.first.id }) { (f, d) ->
                    SchedaPreferita(f, nomi[f.id], d, arrivi.perFermata[f.id], lineeFissate(f.id, chiaviFissate), adesso) { apriFermata(f.id) }
                }
            }
        }

        item {
            Row(verticalAlignment = Alignment.Bottom) {
                Intestazione(tx("Vicino a te"), Modifier.weight(1f))
                vicino.precisione?.let { metri ->
                    Text(
                        when {
                            vicino.affinando && metri > 30 -> tx("posizione approssimativa (±{0} m)", metri.toInt())
                            metri > 150 -> tx("posizione poco precisa (±{0} m)", metri.toInt())
                            else -> tx("posizione precisa a {0} m", metri.toInt())
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = Secondario,
                        modifier = Modifier.padding(end = 20.dp, bottom = 8.dp),
                    )
                }
            }
        }
        if (!permessoPosizione) {
            item {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(tx("Per mostrarti le fermate qui intorno serve la tua posizione. Resta sul telefono."))
                    if (vicino.negatoPerSempre) {
                        // Android non mostra piu' la richiesta: il permesso si da' solo dalle impostazioni
                        Text(
                            tx("Il permesso è stato negato: puoi darlo dalle impostazioni dell'app, alla voce Autorizzazioni."),
                            color = Secondario,
                        )
                        Button(onClick = { apriImpostazioniApp(context) }, colors = pulsanteOro()) { Text(tx("Apri le impostazioni")) }
                    } else {
                        Button(onClick = chiediPermesso, colors = pulsanteOro()) { Text(tx("Usa la mia posizione")) }
                    }
                }
            }
        } else {
            if (vicino.affinando && vicino.fermate.isEmpty()) {
                item { LinearProgressIndicator(color = Accento, trackColor = AccentoFondo, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)) }
            }
            vicino.messaggio?.let { testo ->
                item { Text(testo, color = Secondario, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) }
            }
            items(vicino.fermate, key = { "v-" + it.fermata.id }) { f ->
                val elenco = arrivi.perFermata[f.fermata.id]?.let { ancoraAttesi(it, adesso) }
                RigaFermata(
                    f.fermata,
                    f.distanza,
                    lineePerFermata[f.fermata.id].orEmpty(),
                    onClick = { apriFermata(f.fermata.id) },
                    arrivi = elenco,
                    adesso = adesso,
                )
            }
            // monopattini, bici e scooter in condivisione qui intorno (dati aperti degli operatori)
            condivisione?.let { c ->
                item(key = "condivisione") { SchedaCondivisione(c, Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) }
            }
            item {
                TextButton(onClick = { vicino.tentativo++ }, modifier = Modifier.padding(horizontal = 8.dp)) {
                    Text(tx("Aggiorna la posizione"), color = Accento)
                }
            }
        }
        if (preferiti.isEmpty()) {
            item {
                Text(
                    tx("Tocca il cuore in una fermata: la ritrovi qui in cima, con i suoi tempi."),
                    style = MaterialTheme.typography.bodySmall,
                    color = Secondario,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun pulsanteOro() = ButtonDefaults.buttonColors(containerColor = Oro, contentColor = Inchiostro)

/** Il titoletto di una sezione, con "aggiornato 20 s fa" a destra. */
@Composable
private fun TitoloConAggiornamento(titolo: String, aggiornatoAlle: Long, adessoMs: Long) {
    Row(verticalAlignment = Alignment.Bottom) {
        Intestazione(titolo, Modifier.weight(1f))
        if (aggiornatoAlle > 0) {
            Text(
                tx("aggiornato {0}", testoAggiornato(aggiornatoAlle, adessoMs)),
                style = MaterialTheme.typography.bodySmall,
                color = Secondario,
                modifier = Modifier.padding(end = 20.dp, bottom = 8.dp),
            )
        }
    }
}

/** Il campo di ricerca in cima: un tocco apre la ricerca. */
@Composable
private fun CampoCerca(apri: () -> Unit) {
    Row(
        Modifier
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .fillMaxWidth()
            .heightIn(min = 50.dp)
            .background(Superficie, RoundedCornerShape(14.dp))
            .border(1.dp, Bordo, RoundedCornerShape(14.dp))
            .clickable(onClickLabel = tx("cerca"), onClick = apri)
            .testTag("cerca")
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Icons.Filled.Search, contentDescription = null, tint = Secondario)
        Text(tx("Fermata, palina, linea o luogo"), color = Secondario, modifier = Modifier.weight(1f))
        PulsanteVoce()
    }
}

/**
 * "Portami a casa", "Quanto manca a Lavoro", "Come arrivo al Colosseo": ascolta il riconoscimento
 * vocale del telefono (Palina non usa il microfono, riceve le parole). Dove non c'e', niente pulsante.
 */
@Composable
private fun PulsanteVoce() {
    val context = LocalContext.current
    val intento = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE, if (Lingue.attuale == Lingua.PT) "pt-BR" else Lingue.attuale.codice)
        .putExtra(RecognizerIntent.EXTRA_PROMPT, TestiVoce.INVITO)
    val ascolta = remember { context.packageManager.resolveActivity(intento, 0) != null }
    if (!ascolta) return
    val lancia = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { esito ->
        esito.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { comandoAVoce(it) }?.takeIf { it.isNotEmpty() }?.let { Richieste.vai(it) }
    }
    IconButton(onClick = { runCatching { lancia.launch(intento) } }, modifier = Modifier.testTag("parla")) {
        Icon(Microfono, contentDescription = TestiVoce.PARLA, tint = Accento)
    }
}

/** Una preferita come piccolo tabellone: le linee fissate (o le prime tre) grandi, le altre in breve. */
@Composable
private fun SchedaPreferita(
    fermata: Fermata,
    /** Il nome che le hai dato ("Casa"), sopra il nome vero. */
    nome: String?,
    distanza: Double?,
    arrivi: List<Arrivo>?,
    fissate: Set<String>,
    adesso: Long,
    apri: () -> Unit,
) {
    val scheda = schedaPreferita(Archivio.orario.value, fermata, distanza, arrivi, fissate, adesso)
    Column(
        Modifier
            .padding(horizontal = 16.dp, vertical = 5.dp)
            .fillMaxWidth()
            .riquadroTabellone(FondoTabellone, Bordo)
            .testTag("preferita")
            .clickable(onClickLabel = tx("apri la fermata"), onClick = apri)
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        if (nome != null) {
            Text(
                nome.uppercase(),
                color = Accento,
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp,
                letterSpacing = 1.4.sp,
                maxLines = 1,
            )
        }
        Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.padding(bottom = 6.dp)) {
            Text(
                fermata.nome,
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                scheda.sotto,
                style = MaterialTheme.typography.bodySmall,
                color = Secondario,
            )
        }
        HorizontalDivider(color = Bordo)
        when {
            scheda.principali.isEmpty() && scheda.altre.isEmpty() -> Text(
                scheda.messaggio.orEmpty(),
                color = Secondario,
                modifier = Modifier.padding(vertical = 10.dp),
            )
            else -> {
                val principali = scheda.principali
                val resto = scheda.altre
                principali.forEach { RigaCompatta(it, adesso) }
                if (principali.isEmpty()) {
                    Text(
                        scheda.messaggio.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = Secondario,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                }
                if (resto.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        itemVerticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(top = 8.dp),
                    ) {
                        Text(tx("Altre:"), style = MaterialTheme.typography.bodySmall, color = Secondario)
                        resto.take(4).forEach { PillolaAttesa(it, adesso) }
                        if (resto.size > 4) Text("+${resto.size - 4}", style = MaterialTheme.typography.bodySmall, color = Secondario)
                    }
                }
            }
        }
    }
}

/** Una linea in una preferita: numero, direzione, i minuti grandi. */
@Composable
private fun RigaCompatta(arrivo: Arrivo, adesso: Long) {
    val primo = arrivo.passaggi.first()
    val frase = fraseArrivo(arrivo, adesso) + (testoAffollamento(arrivo.passaggi.first().affollamento)?.let { " ($it)." } ?: "")
    Column {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .clearAndSetSemantics { contentDescription = frase }
                .padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            BadgeLinea(arrivo.nomeLinea, grande = true, colore = coloreRete(arrivo.lineaId))
            Column(Modifier.weight(1f)) {
                Text(
                    arrivo.capolinea.ifEmpty { tx("Direzione non indicata") },
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                // "poi 9 · 17 min · pochi posti"
                val poi = dettagliArrivo(arrivo, adesso)
                if (poi.isNotEmpty()) {
                    Text(poi, style = MaterialTheme.typography.bodySmall, color = Secondario)
                }
            }
            if (primo.avviso == "soppresso") {
                Text(tx("soppresso"), color = Accento, fontWeight = FontWeight.Bold)
            } else {
                CifreAttesa(minutiAttesa(primo.orario, adesso), primo.tracciato, grandezza = 30)
            }
        }
        HorizontalDivider(color = Divisore)
    }
}

/** La ricerca: fermate, numeri di palina e linee dall'orario; per un luogo si passa a tx("Come arrivo"). */
@Composable
private fun SchedaCerca(
    orario: Orario,
    apriFermata: (String) -> Unit,
    apriLinea: (String) -> Unit,
    apriTragittoVerso: (String) -> Unit,
    chiudi: () -> Unit,
    numeri: Boolean = false,
    /** Quello che si e' detto al microfono. */
    detto: String? = null,
) {
    var testo by rememberSaveable(detto) { mutableStateOf(detto.orEmpty()) }
    var linee by remember { mutableStateOf<List<Linea>>(emptyList()) }
    var fermate by remember { mutableStateOf<List<FermataConLinee>>(emptyList()) }
    val fuoco = remember { FocusRequester() }
    // la tastiera si apre solo la prima volta: tornando da una fermata non ricompare
    var giaAperta by rememberSaveable { mutableStateOf(detto != null) }
    LaunchedEffect(Unit) {
        if (!giaAperta) runCatching { fuoco.requestFocus() }
        giaAperta = true
    }

    LaunchedEffect(testo, orario) {
        delay(250)
        val risultati = withContext(Dispatchers.IO) {
            orario.cercaLinee(testo) to orario.cercaFermate(testo).take(40).map { orario.conLinee(it, null) }
        }
        linee = risultati.first
        fermate = risultati.second
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.padding(start = 4.dp, end = 16.dp, top = 4.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = chiudi) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = tx("Chiudi la ricerca"))
            }
            OutlinedTextField(
                value = testo,
                onValueChange = { testo = it },
                placeholder = { Text(tx("Fermata, palina, linea o luogo")) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    if (testo.isNotEmpty()) {
                        IconButton(onClick = { testo = "" }) { Icon(Icons.Filled.Clear, contentDescription = tx("Cancella")) }
                    }
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = if (numeri) KeyboardType.Number else KeyboardType.Text),
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(fuoco),
            )
        }
        if (testo.isBlank()) {
            Text(
                tx("Scrivi il nome di una fermata, il numero della palina (è sul cartello, per esempio 70078), il numero di una linea o un indirizzo."),
                style = MaterialTheme.typography.bodyMedium,
                color = Secondario,
                modifier = Modifier.padding(horizontal = 20.dp),
            )
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            if (testo.trim().length >= 3) {
                item {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .testTag("cerca-luogo")
                            .clickable { apriTragittoVerso(testo.trim()) }
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(Icons.Filled.Place, contentDescription = null, tint = Accento)
                        Column(Modifier.weight(1f)) {
                            Text(tx("Come arrivo a «{0}»", testo.trim()), fontWeight = FontWeight.Medium)
                            Text(tx("cerca anche tra indirizzi e luoghi"), style = MaterialTheme.typography.bodySmall, color = Secondario)
                        }
                    }
                    HorizontalDivider(color = Divisore, modifier = Modifier.padding(horizontal = 20.dp))
                }
            }
            if (linee.isNotEmpty()) {
                item { Intestazione(tx("Linee")) }
                item {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(horizontal = 20.dp),
                    ) {
                        linee.forEach { l ->
                            BadgeLinea(
                                l.nome,
                                Modifier
                                    .testTag("linea")
                                    .clickable(onClickLabel = tx("apri la linea")) { apriLinea(l.id) },
                                grande = true,
                                colore = coloreRete(l.id),
                            )
                        }
                    }
                }
            }
            if (fermate.isNotEmpty()) {
                item { Intestazione(tx("Fermate")) }
                items(fermate, key = { "f-" + it.fermata.id }) { f ->
                    RigaFermata(f.fermata, null, f.linee, onClick = { apriFermata(f.fermata.id) })
                }
            }
            if (testo.isNotBlank() && linee.isEmpty() && fermate.isEmpty()) {
                item {
                    Text(
                        tx("Nessuna fermata o linea per \"{0}\".", testo),
                        color = Secondario,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                    )
                }
            }
        }
    }
}


/** Uno sciopero in Home: "SCIOPERO DOMANI", cosa dice l'avviso e le fasce garantite. */
@Composable
private fun SchedaSciopero(s: Sciopero, modifier: Modifier = Modifier) {
    val uri = androidx.compose.ui.platform.LocalUriHandler.current
    var aperta by remember { mutableStateOf(false) }
    Column(
        modifier
            .fillMaxWidth()
            .background(AccentoFondo, RoundedCornerShape(16.dp))
            .clickable(onClickLabel = tx("dettagli")) { aperta = !aperta }
            .semantics(mergeDescendants = true) { contentDescription = s.perVoce }
            .testTag("sciopero")
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(titoloSciopero(s).uppercase(), color = Accento, fontWeight = FontWeight.Bold, fontSize = 12.sp, letterSpacing = 1.4.sp)
        Text(s.titolo, fontWeight = FontWeight.Medium, maxLines = if (aperta) 6 else 2, overflow = TextOverflow.Ellipsis)
        s.fasce?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        if (aperta) {
            if (s.testo.isNotEmpty()) Text(s.testo, style = MaterialTheme.typography.bodySmall, color = Secondario)
            s.url?.let { indirizzo ->
                TextButton(onClick = { runCatching { uri.openUri(indirizzo) } }) {
                    Text(tx("Dettagli su Roma Mobilità"), color = Accento, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}


/** "In condivisione qui vicino": il riassunto e i mezzi piu' vicini; un tocco apre l'app dell'operatore. */
@Composable
private fun SchedaCondivisione(c: RiquadroCondivisione, modifier: Modifier = Modifier) {
    val uri = androidx.compose.ui.platform.LocalUriHandler.current
    var aperta by remember { mutableStateOf(false) }
    Column(
        modifier
            .fillMaxWidth()
            .riquadroTabellone(Superficie, Bordo)
            .testTag("condivisione")
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(onClickLabel = if (aperta) tx("chiudi") else tx("mostra")) { aperta = !aperta },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(tx("In condivisione qui vicino").uppercase(), color = Accento, fontWeight = FontWeight.Bold, fontSize = 12.sp, letterSpacing = 1.4.sp)
                Text(c.riassunto, style = MaterialTheme.typography.bodyMedium)
            }
            Text(if (aperta) "▴" else "▾", color = Secondario)
        }
        if (aperta) {
            c.voci.forEach { v ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 44.dp)
                        .then(if (v.apri != null) Modifier.clickable(onClickLabel = tx("apri l'app per noleggiarlo")) { runCatching { uri.openUri(v.apri!!) } } else Modifier)
                        .semantics(mergeDescendants = true) { contentDescription = v.perVoce },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(v.titolo, fontWeight = FontWeight.Medium)
                        Text(v.sotto, style = MaterialTheme.typography.bodySmall, color = Secondario)
                    }
                    if (v.apri != null) Text("›", color = Accento, fontWeight = FontWeight.Bold)
                }
            }
            Text(c.fonti, style = MaterialTheme.typography.labelSmall, color = Secondario)
        }
    }
}

/** La nuova versione: scarica l'APK (dal browser) o chiudi l'avviso fino alla prossima. */
@Composable
private fun SchedaNuovaVersione(v: AvvisoVersione, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Column(
        modifier
            .fillMaxWidth()
            .background(AccentoFondo, RoundedCornerShape(16.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .testTag("nuova-versione"),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(v.titolo, fontWeight = FontWeight.Bold, color = Testo)
        Text(v.testo, style = MaterialTheme.typography.bodyMedium, color = Testo)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(v.indirizzo))) } },
                colors = ButtonDefaults.buttonColors(containerColor = Oro, contentColor = Inchiostro),
            ) { Text(v.azione, fontWeight = FontWeight.Bold) }
            TextButton(onClick = { NuovaVersione.chiudi(context) }) { Text(TestiVersione.CHIUDI, color = Secondario) }
        }
    }
}

/** L'errore dell'ultima volta: segnalarlo su GitHub (gia' compilato), condividerlo o chiudere. */
@Composable
private fun SchedaSegnalazione(resoconto: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Column(
        modifier
            .fillMaxWidth()
            .background(AccentoFondo, RoundedCornerShape(16.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .testTag("segnalazione"),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(TestiSegnalazione.TITOLO, fontWeight = FontWeight.Bold, color = Testo)
        Text(TestiSegnalazione.TESTO, style = MaterialTheme.typography.bodyMedium, color = Testo)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(indirizzoSegnalazione(resoconto)))) }
                    Segnalazioni.chiudi(context)
                },
                colors = ButtonDefaults.buttonColors(containerColor = Oro, contentColor = Inchiostro),
            ) { Text(TestiSegnalazione.SEGNALA, fontWeight = FontWeight.Bold) }
            TextButton(onClick = {
                val invia = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, resoconto).putExtra(Intent.EXTRA_SUBJECT, TestiSegnalazione.TITOLO)
                runCatching { context.startActivity(Intent.createChooser(invia, TestiSegnalazione.CONDIVIDI)) }
                Segnalazioni.chiudi(context)
            }) { Text(TestiSegnalazione.CONDIVIDI, color = Accento) }
            TextButton(onClick = { Segnalazioni.chiudi(context) }) { Text(TestiSegnalazione.CHIUDI, color = Secondario) }
        }
    }
}
