package it.palinaroma

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import it.palinaroma.ui.ConvieneSchermo
import it.palinaroma.ui.CorsaSchermo
import it.palinaroma.ui.DaVedereSchermo
import it.palinaroma.ui.DettaglioTragittoSchermo
import it.palinaroma.ui.FermataSchermo
import it.palinaroma.ui.HomeSchermo
import it.palinaroma.ui.LineaSchermo
import it.palinaroma.ui.PartenzeSchermo
import it.palinaroma.dati.Archivio
import it.palinaroma.dati.Sincronia
import it.palinaroma.dati.NuovaVersione
import it.palinaroma.dati.rispostaQuantoManca
import it.palinaroma.dati.fermataConNome
import it.palinaroma.dati.fermataDaNome
import it.palinaroma.dati.leggiRichiestaAvvisami
import it.palinaroma.dati.Aspetto
import it.palinaroma.dati.Luogo
import it.palinaroma.dati.TastiHome
import it.palinaroma.ui.MeseSchermo
import it.palinaroma.ui.ImpostazioniSchermo
import it.palinaroma.ui.SezioneImpostazioniSchermo
import it.palinaroma.ui.FinDoveSchermo
import it.palinaroma.ui.InquadraSchermo
import it.palinaroma.ui.NovitaSchermo
import it.palinaroma.ui.PrimoAvvioSchermo
import it.palinaroma.ui.SceltaPrimoAvvio
import it.palinaroma.ui.SceltaSemplice
import it.palinaroma.ui.StoricoSchermo
import it.palinaroma.dati.AllAvvio
import it.palinaroma.ui.StatoMetroSchermo
import it.palinaroma.ui.BackupSchermo
import it.palinaroma.ui.SceltaLuogoSchermo
import it.palinaroma.ui.StatoTragitto
import it.palinaroma.ui.TemaPalina
import it.palinaroma.ui.TragittoSchermo
import it.palinaroma.ui.AcquaEBagniSchermo
import it.palinaroma.ui.AutoMetroSchermo
import it.palinaroma.ui.ZtlSchermo
import it.palinaroma.ui.HomeSempliceSchermo
import it.palinaroma.ui.IncontroSchermo
import it.palinaroma.ui.MappaDalVivoSchermo
import it.palinaroma.ui.MappaReteSchermo
import it.palinaroma.ui.PercorsoSempliceSchermo
import it.palinaroma.ui.SceltaAuto
import it.palinaroma.ui.SceltaVolo
import it.palinaroma.ui.SettimanaSchermo
import it.palinaroma.ui.ViaggioSchermo
import it.palinaroma.ui.VoloSchermo
import it.palinaroma.ui.comeLuogo
import it.palinaroma.ui.segnaPausa
import it.palinaroma.ui.rotta
import it.palinaroma.ui.SceltaDiscesaSchermo
import it.palinaroma.avviso.Avvisatore
import it.palinaroma.sfondo.AvvisiLinee
import it.palinaroma.sfondo.Sveglie
import it.palinaroma.dati.PIANO_B
import it.palinaroma.dati.SezioniImpostazioni
import it.palinaroma.dati.leggiPianoB
import it.palinaroma.dati.VAI
import it.palinaroma.dati.leggiVai
import it.palinaroma.dati.Punto
import it.palinaroma.dati.posizioneAttuale
import it.palinaroma.widget.Widget
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // la lingua dei testi (del motore): quella del telefono o quella scelta in Palina
        Archivio.linguaDelSistemaCambiata(this)
        // da una scorciatoia, da un widget o da una notifica
        if (savedInstanceState == null) Richieste.da(intent, this)
        // "E' uscita Palina 0.30" (per l'APK installato a mano)
        lifecycleScope.launch { NuovaVersione.controlla(applicationContext) }
        // Google Drive (se collegato): all'apertura, al ritorno in Palina e ogni minuto
        // (si controlla solo l'elenco dei file: si scarica e si scrive solo cio' che cambia)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    Sincronia.sincronizzaGoogle()
                    delay(60_000)
                }
            }
        }
        enableEdgeToEdge()
        setContent {
            val aspetto by Archivio.aspetto.collectAsStateWithLifecycle()
            val cifreLed by Archivio.cifreLed.collectAsStateWithLifecycle()
            val scuro = when (aspetto) {
                Aspetto.AUTOMATICO -> isSystemInDarkTheme()
                Aspetto.CHIARO -> false
                Aspetto.SCURO -> true
            }
            // icone della barra di stato chiare sul tema scuro, scure su quello chiaro
            DisposableEffect(scuro) {
                val stile = if (scuro) {
                    SystemBarStyle.dark(Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = stile, navigationBarStyle = stile)
                onDispose { }
            }
            // le etichette di prova (testTag) diventano identificativi visibili alla
            // prova automatica sull'emulatore; per chi usa l'app non cambia nulla
            @OptIn(ExperimentalComposeUiApi::class)
            Box(Modifier.semantics { testTagsAsResourceId = true }) {
                TemaPalina(scuro = scuro, cifreLed = cifreLed) { Navigazione() }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        Richieste.da(intent, this)
    }

    override fun onPause() {
        super.onPause()
        // davanti c'e' la richiesta di un permesso? (vedi permessoNegatoPerSempre)
        segnaPausa()
    }

    override fun onResume() {
        super.onResume()
        // "Avvisami" chiesto mentre si lasciava l'app: il servizio puo' partire adesso
        Avvisatore.appInPrimoPiano(applicationContext)
        // la metro si e' fermata mentre l'app era chiusa? (al massimo ogni cinque minuti)
        AvvisiLinee.subito(applicationContext)
        // l'ultimo mezzo per casa si ricalcola da dove sei adesso
        Sveglie.aggiorna(applicationContext)
        // Android tiene viva l'app per giorni: l'orario vecchio si guarda anche qui, non solo all'avvio
        Archivio.aggiornaSeVecchio()
    }

    override fun onStop() {
        super.onStop()
        // uscendo da Palina i widget prendono i dati piu' recenti
        Widget.chiediDati(this, forza = false)
        Sveglie.aggiorna(applicationContext)
    }

    companion object {
        /** Cosa aprire: "vicina", "palina", "tragitto:<id>", "fermata:<id>", "linea:<id>", "avvisami:...", "scendi", "home". */
        const val APRI = "apri"
    }
}

/** Le schermate che una richiesta apre cosi' come sono. */
private val SCHERMATE = setOf("ztl", "acqua", "mappa", "incontro", "mese", "storico", "inquadra", "raggio", "novita", "backup", "rete", "vedere", "conviene", "settimana")

private const val ROTTA_FERMATA = "fermata/{id}"

/** Millisecondi della dissolvenza tra una schermata e l'altra. */
private const val DURATA_PASSAGGIO = 220

@Composable
private fun Navigazione() {
    val nav = rememberNavController()
    // Un doppio tocco veloce non deve aprire due volte la stessa schermata...
    val vai: (String) -> Unit = { rotta -> nav.navigate(rotta) { launchSingleTop = true } }
    // ...ne' chiuderne due insieme o lasciare lo schermo vuoto: si torna indietro
    // solo dalla schermata in primo piano, e mai oltre la prima.
    val indietro: () -> Unit = {
        if (nav.previousBackStackEntry != null &&
            nav.currentBackStackEntry?.lifecycle?.currentState == Lifecycle.State.RESUMED
        ) {
            nav.popBackStack()
        }
    }
    // da una fermata a un'altra ("Fai prima a piedi") serve una schermata nuova: con launchSingleTop
    // resterebbe quella di prima, con i tempi vecchi sotto il nome nuovo, e "indietro" la salterebbe
    val apriFermata: (String) -> Unit = { id ->
        val sopra = nav.currentBackStackEntry
        val giaAperta = sopra?.destination?.route == ROTTA_FERMATA && sopra.arguments?.getString("id") == id
        if (!giaAperta) nav.navigate("fermata/" + Uri.encode(id))
    }
    val apriLinea: (String, Int?) -> Unit = { id, direzione ->
        vai("linea/" + Uri.encode(id) + "?dir=" + (direzione ?: -1))
    }
    val apriTragitto: () -> Unit = { vai("tragitto") }
    // dalla ricerca della Home: "Come arrivo a ..." apre i tragitti e subito la scelta dell'arrivo
    val apriTragittoVerso: (String) -> Unit = { testo ->
        vai("tragitto")
        vai("luogo/a?testo=" + Uri.encode(testo))
    }

    val context = LocalContext.current
    val richiesta by Richieste.apri.collectAsStateWithLifecycle()
    val tornaAllaHome: () -> Unit = { nav.popBackStack("home", inclusive = false) }
    // un "Avvisami" lasciato in corso quando Android ha chiuso l'app riparte
    LaunchedEffect(Unit) {
        withTimeoutOrNull(30_000) { Archivio.orario.first { it != null } }
        runCatching { Avvisatore.riprendiSeServe(context) }
    }
    // la prima volta tre passi per cominciare, dopo un aggiornamento le novita': una volta sola
    LaunchedEffect(Unit) {
        // da una notifica o da un widget si va dove si e' chiesto; la prossima apertura le mostra
        if (richiesta != null || nav.currentDestination?.route != "home") return@LaunchedEffect
        when (Archivio.allAvvio()) {
            AllAvvio.PRIMO_AVVIO -> {
                SceltaPrimoAvvio.ricomincia()
                vai("primo-avvio")
            }
            AllAvvio.NOVITA -> vai("novita?vista=" + Archivio.novitaViste)
            AllAvvio.NIENTE -> Archivio.novitaViste = maxOf(Archivio.novitaViste, BuildConfig.VERSION_CODE)
        }
    }
    // il lavoro di una richiesta va avanti anche dopo Richieste.fatta() (che cambia la chiave
    // dell'effetto e lo fermerebbe alla prima attesa: rete, posizione, orario)
    val ambitoRichieste = rememberCoroutineScope()
    suspend fun eseguiRichiesta(cosa: String) {
        when {
            cosa == "home" -> tornaAllaHome()
            cosa == "palina" -> {
                tornaAllaHome()
                Richieste.cercaPalina(true)
            }
            cosa == "scendi" -> vai("scendi")
            // dalla notifica del viaggio guidato
            cosa == "viaggio" -> {
                tornaAllaHome()
                vai("viaggio")
            }
            cosa == "tragitto" -> {
                tornaAllaHome()
                apriTragitto()
            }
            // dalla notifica della metro ferma: il tragitto salvato, gia' senza quella linea
            cosa.startsWith(PIANO_B) -> {
                val piano = leggiPianoB(cosa)
                tornaAllaHome()
                if (piano != null) {
                    Archivio.applicaPianoB(piano.evitate)
                    Archivio.salvati.value.firstOrNull { it.id == piano.tragittoId }?.let { StatoTragitto.nuovo(it.partenza, it.arrivo) }
                }
                apriTragitto()
            }
            // dall'ultimo mezzo per casa o da un appuntamento: il tragitto fin li'
            cosa.startsWith(VAI) -> {
                tornaAllaHome()
                leggiVai(cosa)?.let { v -> StatoTragitto.vai(v) }
                apriTragitto()
            }
            // dalla notifica del blocco del traffico, da una novita', da un pulsante rapido
            cosa in SCHERMATE -> {
                tornaAllaHome()
                vai(cosa)
            }
            cosa.startsWith("acqua:") -> {
                tornaAllaHome()
                vai("acqua?inizio=" + Uri.encode(cosa.removePrefix("acqua:")))
            }
            cosa == "volo" -> {
                tornaAllaHome()
                SceltaVolo.apri()
                vai("volo")
            }
            // "impostazioni", "impostazioni:viaggio", "impostazioni:viaggio:voce"
            cosa == "impostazioni" || cosa.startsWith("impostazioni:") -> {
                tornaAllaHome()
                val parti = cosa.split(':')
                vai("orario")
                // la richiesta puo' venire da un'altra app: una sezione che non c'e' lascia l'elenco
                parti.getOrNull(1)?.takeIf { sezione -> SezioniImpostazioni.tutte().any { it.codice == sezione } }?.let {
                    vai("impostazioni/$it?ancora=" + Uri.encode(parti.getOrElse(2) { "" }))
                }
            }
            // "Portami a casa": il percorso piu' facile da qui, poi "Comincia"
            cosa == "casa" -> {
                tornaAllaHome()
                val casa = Archivio.ultimoMezzo.value.casa
                if (casa == null) {
                    vai("impostazioni/notifiche?ancora=ultimo-mezzo")
                    vai("luogo/casa")
                } else {
                    SceltaSemplice.meta = casa
                    vai("semplice")
                }
            }
            cosa == "stato" -> {
                tornaAllaHome()
                vai("stato")
            }
            cosa.startsWith("tragitto:") -> {
                val salvato = Archivio.salvati.value.firstOrNull { it.id == cosa.removePrefix("tragitto:") }
                tornaAllaHome()
                if (salvato != null) StatoTragitto.nuovo(salvato.partenza, salvato.arrivo)
                apriTragitto()
            }
            cosa.startsWith("fermata:") -> {
                tornaAllaHome()
                // senza la fermata (un collegamento incompleto) resta la Home
                cosa.removePrefix("fermata:").takeIf { it.isNotBlank() }?.let(apriFermata)
            }
            // "Quanto manca": la fermata e i tempi letti ad alta voce (assistente o scorciatoia)
            cosa.startsWith("voce:") -> {
                val orario = withTimeoutOrNull(20_000) { Archivio.orario.first { it != null } }
                val testo = cosa.removePrefix("voce:")
                val id = if (orario?.fermata(testo) != null) testo else orario?.let {
                    withContext(Dispatchers.IO) { fermataDaNome(testo, Archivio.preferiti.value, Archivio.nomi.value, it) }
                }
                if (orario != null && id != null) {
                    tornaAllaHome()
                    apriFermata(id)
                    val risposta = withContext(Dispatchers.IO) {
                        rispostaQuantoManca(orario, id, Archivio.nomi.value[id], Archivio.fissate.value)
                    }
                    LettoreVoce.leggi(context, risposta)
                } else if (orario != null) {
                    // non e' tra le preferite: si cerca
                    eseguiRichiesta("cerca:$testo")
                }
            }
            // dal microfono: "Portami a Lavoro", "Come arrivo al Colosseo"
            cosa.startsWith("verso:") -> {
                val testo = cosa.removePrefix("verso:")
                val orario = withTimeoutOrNull(20_000) { Archivio.orario.first { it != null } }
                val fermata = fermataConNome(testo, Archivio.nomi.value)?.let { id -> withContext(Dispatchers.IO) { orario?.fermata(id) } }
                tornaAllaHome()
                if (fermata != null) {
                    StatoTragitto.nuovo(Luogo.posizione(), fermata.comeLuogo())
                    apriTragitto()
                } else {
                    apriTragittoVerso(testo)
                }
            }
            cosa.startsWith("cerca:") -> {
                tornaAllaHome()
                Richieste.cerca(cosa.removePrefix("cerca:").takeIf { it.isNotBlank() })
            }
            cosa.startsWith("linea:") -> {
                tornaAllaHome()
                cosa.removePrefix("linea:").takeIf { it.isNotBlank() }?.let { apriLinea(it, null) }
            }
            // dal promemoria: "Avvisami" per il prossimo passaggio, con il conto alla rovescia in Home
            cosa.startsWith("avvisami:") -> {
                tornaAllaHome()
                val parti = leggiRichiestaAvvisami(cosa)
                if (parti != null) {
                    withTimeoutOrNull(30_000) { Archivio.orario.first { it != null } }
                    val s = try {
                        Avvisatore.avvia(context, parti[0], parti[1], parti[2], parti[3], scendi = false)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                    if (s == null) apriFermata(parti[0])
                }
            }
            cosa == "vicina" -> {
                tornaAllaHome()
                val orario = withTimeoutOrNull(20_000) { Archivio.orario.first { it != null } }
                val qui = posizioneAttuale(context)?.let { Punto(it.latitude, it.longitude) } ?: Archivio.posizioneRicordata()
                val vicina = if (orario != null && qui != null) {
                    withContext(Dispatchers.IO) { orario.fermateVicineUnite(qui.lat, qui.lon, 1500.0).firstOrNull()?.first }
                } else {
                    null
                }
                if (vicina != null) apriFermata(vicina.id)
            }
        }
    }
    LaunchedEffect(richiesta) {
        val cosa = richiesta ?: return@LaunchedEffect
        Richieste.fatta()
        ambitoRichieste.launch { eseguiRichiesta(cosa) }
    }

    NavHost(
        navController = nav,
        startDestination = "home",
        // passaggio rapido tra le schermate (di serie dura 0,7 secondi)
        enterTransition = { fadeIn(tween(DURATA_PASSAGGIO)) },
        exitTransition = { fadeOut(tween(DURATA_PASSAGGIO)) },
        popEnterTransition = { fadeIn(tween(DURATA_PASSAGGIO)) },
        popExitTransition = { fadeOut(tween(DURATA_PASSAGGIO)) },
    ) {
        composable("home") {
            val semplice by Archivio.semplice.collectAsStateWithLifecycle()
            // la scorciatoia "Numero della palina" apre la ricerca, che sta nella Home di sempre
            val cercaPalina by Richieste.cercaPalina.collectAsStateWithLifecycle()
            val daCercare by Richieste.daCercare.collectAsStateWithLifecycle()
            if (semplice && !cercaPalina && daCercare == null) {
                HomeSempliceSchermo(
                    apriMeta = { vai("semplice") },
                    scegliLuogo = { campo -> vai("luogo/$campo") },
                    apriVicina = { Richieste.vai("vicina") },
                    apriViaggio = { vai("viaggio") },
                    apriScendi = { vai("scendi") },
                    apriImpostazioni = { vai("orario") },
                )
                return@composable
            }
            HomeSchermo(
                apriFermata = apriFermata,
                apriLinea = { apriLinea(it, null) },
                apriOrario = { vai("orario") },
                apriTragitto = apriTragitto,
                apriTragittoVerso = apriTragittoVerso,
                apriScendi = { vai("scendi") },
                apriPulsante = { codice ->
                    if (codice == TastiHome.VOLO) SceltaVolo.apri()
                    vai(codice)
                },
                apriRichiesta = { Richieste.vai(it) },
                apriViaggio = { vai("viaggio") },
            )
        }
        composable(
            ROTTA_FERMATA,
            arguments = listOf(navArgument("id") { type = NavType.StringType }),
        ) { voce ->
            val fermataId = voce.arguments?.getString("id").orEmpty()
            FermataSchermo(
                fermataId = fermataId,
                indietro = indietro,
                apriLinea = apriLinea,
                apriCorsa = { richiesta -> vai(richiesta.rotta()) },
                apriVettura = { linea, direzione, corsa, fermata ->
                    vai(
                        "linea/" + Uri.encode(linea) + "?dir=" + (direzione ?: -1) +
                            "&corsa=" + Uri.encode(corsa) + "&fermata=" + Uri.encode(fermata),
                    )
                },
                apriAcqua = { f -> vai("acqua?da=${f.lat},${f.lon}&nome=" + Uri.encode(f.nome)) },
                apriFermata = apriFermata,
                comeArrivare = { fermata ->
                    StatoTragitto.verso(fermata.comeLuogo())
                    apriTragitto()
                },
            )
        }
        composable(
            "linea/{id}?dir={dir}&corsa={corsa}&fermata={fermata}",
            arguments = listOf(
                navArgument("id") { type = NavType.StringType },
                navArgument("dir") {
                    type = NavType.IntType
                    defaultValue = -1
                },
                navArgument("corsa") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
                navArgument("fermata") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
            ),
        ) { voce ->
            LineaSchermo(
                lineaId = voce.arguments?.getString("id").orEmpty(),
                direzioneIniziale = voce.arguments?.getInt("dir")?.takeIf { it >= 0 },
                corsaEvidenziata = voce.arguments?.getString("corsa")?.takeIf { it.isNotEmpty() },
                fermataEvidenziata = voce.arguments?.getString("fermata")?.takeIf { it.isNotEmpty() },
                indietro = indietro,
                apriFermata = apriFermata,
                apriPartenze = { id, dir -> vai("partenze/" + Uri.encode(id) + "?dir=" + dir) },
            )
        }
        composable(
            "corsa?fermata={fermata}&linea={linea}&dir={dir}&previsto={previsto}&trip={trip}&astral={astral}&ritardo={ritardo}",
            arguments = listOf(
                navArgument("fermata") { type = NavType.StringType; defaultValue = "" },
                navArgument("linea") { type = NavType.StringType; defaultValue = "" },
                navArgument("dir") { type = NavType.IntType; defaultValue = -1 },
                navArgument("previsto") { type = NavType.LongType; defaultValue = 0L },
                navArgument("trip") { type = NavType.StringType; nullable = true; defaultValue = null },
                navArgument("astral") { type = NavType.StringType; nullable = true; defaultValue = null },
                navArgument("ritardo") { type = NavType.StringType; nullable = true; defaultValue = null },
            ),
        ) { voce ->
            val a = voce.arguments
            CorsaSchermo(
                corsaId = a?.getString("trip")?.takeIf { it.isNotEmpty() },
                fermataId = a?.getString("fermata").orEmpty(),
                lineaId = a?.getString("linea").orEmpty(),
                direzione = a?.getInt("dir")?.takeIf { it >= 0 },
                previsto = a?.getLong("previsto") ?: 0L,
                corsaAstral = a?.getString("astral")?.takeIf { it.isNotEmpty() },
                ritardo = a?.getString("ritardo")?.toIntOrNull(),
                indietro = indietro,
                apriFermata = apriFermata,
            )
        }
        // le Impostazioni; "primo-avvio" si rifa' con le scelte di adesso
        val apriDalleImpostazioni: (String) -> Unit = { cosa ->
            if (cosa == "primo-avvio") SceltaPrimoAvvio.ricomincia()
            vai(cosa)
        }
        composable("orario") {
            ImpostazioniSchermo(indietro = indietro, apriSezione = { sezione, ancora -> vai("impostazioni/$sezione?ancora=$ancora") }, apri = apriDalleImpostazioni)
        }
        composable(
            "impostazioni/{sezione}?ancora={ancora}",
            arguments = listOf(
                navArgument("sezione") { type = NavType.StringType },
                navArgument("ancora") { type = NavType.StringType; defaultValue = "" },
            ),
        ) { voce ->
            SezioneImpostazioniSchermo(
                sezione = voce.arguments?.getString("sezione").orEmpty(), ancora = voce.arguments?.getString("ancora").orEmpty(),
                indietro = indietro, scegliCasa = { vai("luogo/casa") }, apri = apriDalleImpostazioni,
            )
        }
        composable("rete") {
            MappaReteSchermo(indietro = indietro, apriFermata = apriFermata)
        }
        composable("settimana") {
            SettimanaSchermo(indietro = indietro, apri = { Richieste.vai(it) }, scegli = { vai("impostazioni/notifiche?ancora=settimana") })
        }
        composable("vedere") {
            DaVedereSchermo(
                indietro = indietro, apriFermata = apriFermata,
                portami = { l ->
                    StatoTragitto.verso(l)
                    apriTragitto()
                },
            )
        }
        composable("conviene") {
            ConvieneSchermo(indietro = indietro)
        }
        composable("storico") {
            StoricoSchermo(indietro = indietro, apri = { Richieste.vai(it) })
        }
        composable("inquadra") {
            InquadraSchermo(
                indietro = indietro,
                apriFermata = { id ->
                    // indietro dalla fermata si torna alla Home, non alla fotocamera
                    tornaAllaHome()
                    apriFermata(id)
                },
                scriviNumero = { Richieste.vai("palina") },
            )
        }
        composable("raggio") {
            FinDoveSchermo(indietro = indietro, scegliLuogo = { campo -> vai("luogo/$campo") }, apriTragitto = apriTragitto)
        }
        composable("primo-avvio") {
            PrimoAvvioSchermo(
                finito = {
                    Archivio.novitaViste = BuildConfig.VERSION_CODE
                    tornaAllaHome()
                },
                scegliLuogo = { campo -> vai("luogo/$campo") },
            )
        }
        composable("novita?vista={vista}", arguments = listOf(navArgument("vista") { type = NavType.IntType; defaultValue = 0 })) { voce ->
            NovitaSchermo(
                vista = voce.arguments?.getInt("vista") ?: 0,
                finito = {
                    Archivio.novitaViste = BuildConfig.VERSION_CODE
                    indietro()
                },
                prova = {
                    Archivio.novitaViste = BuildConfig.VERSION_CODE
                    Richieste.vai(it)
                },
            )
        }
        composable("viaggio") {
            ViaggioSchermo(indietro = indietro, apriScendi = { vai("scendi") })
        }
        composable("semplice") {
            PercorsoSempliceSchermo(
                indietro = indietro,
                // finito il viaggio si torna ai pulsanti grandi, non al percorso di prima
                apriViaggio = {
                    tornaAllaHome()
                    vai("viaggio")
                },
                apriTragitto = apriTragitto,
            )
        }
        composable("mappa") {
            MappaDalVivoSchermo(indietro = indietro, apriLinea = apriLinea)
        }
        composable("incontro") {
            IncontroSchermo(indietro = indietro, scegliLuogo = { campo -> vai("luogo/$campo") }, apriTragitto = apriTragitto)
        }
        composable("volo") {
            VoloSchermo(indietro = indietro, scegliLuogo = { campo -> vai("luogo/$campo") }, apriTragitto = apriTragitto)
        }
        composable(
            "acqua?da={da}&nome={nome}&inizio={inizio}",
            arguments = listOf(
                navArgument("inizio") { type = NavType.StringType; defaultValue = "acqua" },
                navArgument("da") { type = NavType.StringType; nullable = true; defaultValue = null },
                navArgument("nome") { type = NavType.StringType; nullable = true; defaultValue = null },
            ),
        ) { voce ->
            val da = voce.arguments?.getString("da")?.split(',')?.mapNotNull { it.toDoubleOrNull() }?.takeIf { it.size == 2 }?.let { Punto(it[0], it[1]) }
            AcquaEBagniSchermo(da, voce.arguments?.getString("nome"), voce.arguments?.getString("inizio") ?: "acqua", indietro = indietro)
        }
        composable("ztl") {
            ZtlSchermo(indietro = indietro)
        }
        composable("auto") {
            AutoMetroSchermo(indietro = indietro, apriTragitto = apriTragitto)
        }
        composable("stato") {
            StatoMetroSchermo(indietro = indietro, apriLinea = { apriLinea(it, null) }, apriRete = { vai("rete") })
        }
        composable("mese") {
            MeseSchermo(indietro = indietro, apriConto = { vai("conviene") })
        }
        composable(
            "partenze/{id}?dir={dir}",
            arguments = listOf(
                navArgument("id") { type = NavType.StringType },
                navArgument("dir") {
                    type = NavType.IntType
                    defaultValue = 0
                },
            ),
        ) { voce ->
            PartenzeSchermo(
                lineaId = voce.arguments?.getString("id").orEmpty(),
                direzioneIniziale = voce.arguments?.getInt("dir") ?: 0,
                indietro = indietro,
            )
        }
        composable("backup") {
            BackupSchermo(indietro = indietro)
        }
        composable("scendi") {
            SceltaDiscesaSchermo(indietro = indietro)
        }
        composable("tragitto") {
            TragittoSchermo(
                indietro = indietro,
                scegliLuogo = { campo -> vai("luogo/$campo") },
                apriDettaglio = { indice -> vai("tragitto/$indice") },
                apriAuto = {
                    SceltaAuto.apri()
                    vai("auto")
                },
                apriTaxi = { vai("acqua?inizio=taxi") },
            )
        }
        composable(
            "luogo/{campo}?testo={testo}",
            arguments = listOf(
                navArgument("campo") { type = NavType.StringType },
                navArgument("testo") {
                    type = NavType.StringType
                    defaultValue = ""
                },
            ),
        ) { voce ->
            SceltaLuogoSchermo(
                campo = voce.arguments?.getString("campo") ?: "a",
                indietro = indietro,
                testoIniziale = voce.arguments?.getString("testo").orEmpty(),
            )
        }
        composable(
            "tragitto/{indice}",
            arguments = listOf(navArgument("indice") { type = NavType.IntType }),
        ) { voce ->
            DettaglioTragittoSchermo(
                indice = voce.arguments?.getInt("indice") ?: 0,
                indietro = indietro,
                apriFermata = apriFermata,
                apriViaggio = { vai("viaggio") },
            )
        }
    }
}
