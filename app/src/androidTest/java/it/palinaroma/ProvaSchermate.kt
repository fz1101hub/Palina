package it.palinaroma

import android.content.Intent
import android.os.Build
import android.provider.CalendarContract
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import it.palinaroma.avviso.Avvisatore
import it.palinaroma.avviso.Suoneria
import it.palinaroma.dati.comandoAVoce
import it.palinaroma.dati.conOra
import it.palinaroma.dati.OpzioniFermata
import it.palinaroma.dati.OrariNotifiche
import it.palinaroma.dati.SceltaPulsanti
import it.palinaroma.dati.TastiHome
import it.palinaroma.dati.testoMinutiDelGiorno
import it.palinaroma.dati.ultimaOraAvvisi
import it.palinaroma.dati.minutiDelGiornoARoma
import it.palinaroma.dati.Pagella
import it.palinaroma.dati.SceltaBuongiorno
import it.palinaroma.dati.Ztl
import it.palinaroma.dati.Abbonamento
import it.palinaroma.dati.Archivio
import it.palinaroma.dati.conScadenza
import it.palinaroma.dati.Infomobilita
import it.palinaroma.dati.Luogo
import it.palinaroma.dati.TipoLuogo
import it.palinaroma.dati.Meteo
import it.palinaroma.dati.MioTreno
import it.palinaroma.dati.SceltaUltimoMezzo
import it.palinaroma.dati.Transitous
import it.palinaroma.dati.statoFerroAdesso
import it.palinaroma.sfondo.Sveglie
import it.palinaroma.ui.SceltaIncontro
import it.palinaroma.ui.SceltaPrimoAvvio
import it.palinaroma.ui.SceltaRaggio
import it.palinaroma.ui.SceltaVolo
import it.palinaroma.ui.StatoTragitto
import it.palinaroma.dati.SceltaAvvisi
import it.palinaroma.dati.Sincronia
import it.palinaroma.dati.VistaUtente
import it.palinaroma.dati.abitudiniDiProva
import java.util.regex.Pattern
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Configurator
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.Until
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.FixMethodOrder
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import java.io.ByteArrayOutputStream
import java.io.File
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.widget.FrameLayout
import it.palinaroma.ponte.ArrivoDalVivo
import it.palinaroma.ponte.CodificaWidget
import it.palinaroma.sfondo.AvvisiLinee
import it.palinaroma.widget.Widget

/**
 * Prova dell'app intera su un telefono simulato, come la userebbe una persona:
 * apre le schermate principali, tocca, scrive e salva una schermata per ogni
 * passaggio in /data/local/tmp/schermate (la compilazione su GitHub la scarica).
 *
 * Le parti che dipendono da servizi esterni (tempo reale, Transitous) accettano
 * anche il messaggio d'errore dell'app: si controlla che l'app non si blocchi e
 * che mostri qualcosa di sensato, non che quei servizi rispondano.
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class ProvaSchermate {
    private val strumenti = InstrumentationRegistry.getInstrumentation()
    private val telefono = UiDevice.getInstance(strumenti)
    private val pacchetto = strumenti.targetContext.packageName
    private val prefisso = "api${Build.VERSION.SDK_INT}"

    /** Se una prova fallisce: schermata e struttura dello schermo nel registro, per capire cosa c'era. */
    @get:Rule
    val inCasoDiErrore = object : TestWatcher() {
        override fun failed(e: Throwable?, descrizione: Description) {
            schermata("ERRORE-" + descrizione.methodName)
            runCatching {
                val uscita = ByteArrayOutputStream()
                telefono.dumpWindowHierarchy(uscita)
                uscita.toString("UTF-8").chunked(3000).forEach { Log.i("ProvaSchermate", it) }
            }
        }
    }

    @Before
    fun avvia() {
        // l'emulatore e' in inglese: le prove guardano i testi italiani (a9 prova le altre lingue)
        // e senza il primo avvio e le novita', che coprirebbero la Home (li prova e2)
        strumenti.runOnMainSync {
            Archivio.impostaLinguaScelta("it")
            Archivio.novitaViste = BuildConfig.VERSION_CODE
        }
        // l'app ha animazioni continue (indicatori, mappa): non aspettare ogni volta 10 secondi che si fermino
        Configurator.getInstance().waitForIdleTimeout = 1_000
        telefono.executeShellCommand("mkdir -p $CARTELLA")
        telefono.executeShellCommand("pm grant $pacchetto android.permission.ACCESS_FINE_LOCATION")
        telefono.executeShellCommand("pm grant $pacchetto android.permission.ACCESS_COARSE_LOCATION")
        telefono.wakeUp()
        chiudiAvvisiDiSistema()
        val intento = strumenti.targetContext.packageManager.getLaunchIntentForPackage(pacchetto)!!
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        strumenti.targetContext.startActivity(intento)
        telefono.wait(Until.hasObject(By.pkg(pacchetto).depth(0)), 30_000)
        // l'orario incluso nell'app si copia al primo avvio: poi compare la Home con la ricerca
        aspetta(By.res("cerca"), 60_000, "la schermata principale")
    }

    @Test
    fun a1_schermataPrincipaleConOrarioIncluso() {
        assertFalse("compare la richiesta di scaricare l'orario", telefono.hasObject(By.textContains("Benvenuto")))
        schermata("01-avvio")
    }

    @Test
    fun a2_fermateVicine() {
        // la posizione del telefono simulato e' in piazza Venezia
        aspetta(By.res("riga-fermata"), 90_000, "le fermate vicine")
        attendi(6_000) // i minuti arrivano dal feed in tempo reale
        schermata("02-home-vicino-a-te")
    }

    @Test
    fun a3_cercaUnaFermataEApriLaConITempi() {
        tocca(By.res("cerca"))
        scrivi("Termini")
        premi(By.res("riga-fermata"), 20_000, "i risultati della ricerca")
        val esito = aspettaUnoDi(
            90_000,
            "i tempi d'attesa",
            By.textContains("Aggiornato"),
            By.textContains("Non riesco a leggere i passaggi"),
        )
        attendi(2_000)
        schermata("03-fermata-" + if (esito == 0) "con-tempi" else "senza-rete")

        // una linea fissata con la puntina va in cima, sotto "LE TUE LINEE"
        telefono.findObject(By.descStartsWith("Fissa il"))?.let { puntina ->
            puntina.click()
            aspetta(By.descStartsWith("Togli il"), 5_000, "la puntina piena")
            aspetta(By.text("LE TUE LINEE"), 5_000, "la sezione delle linee fissate")
            attendi(1_000)
            schermata("03b-fermata-linea-fissata")
        }

        // preferito: lo si aggiunge qui e lo si ritrova in cima alla Home, con i suoi tempi
        tocca(By.desc("Aggiungi ai preferiti"))
        aspetta(By.desc("Togli dai preferiti"), 5_000, "il cuore pieno")
        // un nome alla preferita ("Lavoro"): in Home e nei widget, come nel disegno
        tocca(By.res("nome-fermata"))
        val campoNome = aspetta(By.res("campo-nome"), 5_000, "il campo del nome")
        campoNome.text = "Lavoro"
        attendi(500)
        schermata("03c-nome-fermata")
        tocca(By.text("Salva"))
        attendi(1_000)
        telefono.pressBack()
        // si torna alla ricerca, rimasta aperta: la si chiude con la freccia
        if (aspettaUnoDi(15_000, "la ricerca o la Home", By.desc("Chiudi la ricerca"), By.res("preferita")) == 0) {
            tocca(By.desc("Chiudi la ricerca"))
        }
        aspetta(By.res("preferita"), 15_000, "la fermata preferita in Home")
        attendi(6_000)
        schermata("04-home-con-preferita")
    }

    @Test
    fun a4_lineaSullaMappaConLeVetture() {
        tocca(By.res("cerca"))
        scrivi("64")
        premi(By.res("linea"), 20_000, "la linea tra i risultati")
        aspetta(By.text("DIREZIONE"), 20_000, "la schermata della linea")
        aspettaUnoDi(
            60_000,
            "il conteggio delle vetture",
            By.textContains("GPS in questa direzione"),
            // la mattina di Natale non gira ancora niente, e il flusso e' vuoto
            By.textContains("ora non pubblica le posizioni"),
        )
        attendi(4_000) // la mappa carica le immagini
        schermata("05-linea")

        telefono.findObject(By.text("Cambia"))?.let {
            it.click()
            attendi(4_000)
            schermata("06-linea-altra-direzione")
        }
        tocca(By.desc("Mostra dove sono"))
        attendi(4_000)
        schermata("07-linea-sei-qui")
    }

    @Test
    fun a5_tragittoFinoAlColosseo() {
        tocca(By.res("come-arrivo"))
        tocca(By.res("campo-a"))
        scrivi("Colosseo")
        aspettaUnoDi(30_000, "i luoghi trovati", By.text("FERMATE"), By.text("INDIRIZZI E LUOGHI"))
        attendi(1_500)
        premi(By.res("luogo"), 10_000, "un luogo da scegliere")
        // Le soluzioni stesse, non la riga "Calcolato alle" che con molte soluzioni
        // resta fuori dallo schermo; e non "Transitous" da solo, che c'e' sempre
        // nella riga dell'attribuzione in fondo.
        val esito = aspettaUnoDi(
            90_000,
            "i tragitti",
            By.res("tragitto"),
            By.res("tragitto-a-piedi"),
            By.textContains("Nessun tragitto"),
            By.textContains("Non riesco a contattare Transitous"),
            By.textContains("Transitous non"),
            By.textContains("Transitous ha"),
            By.textContains("Non riesco a leggere la tua posizione"),
        )
        attendi(1_500)
        schermata("08-tragitti")
        if (esito <= 1) {
            val scelta = telefono.findObject(By.res("tragitto")) ?: telefono.findObject(By.res("tragitto-a-piedi"))
            if (scelta != null) {
                scelta.click()
                aspetta(By.textStartsWith("Parti da"), 20_000, "il dettaglio del tragitto")
                attendi(4_000)
                schermata("09-tragitto-dettaglio")
            }
        }
    }

    @Test
    fun a6_impostazioniETemaScuro() {
        tocca(By.desc("Impostazioni"))
        aspetta(By.res("sezione-notifiche"), 15_000, "le sezioni delle impostazioni")
        attendi(500)
        schermata("10-impostazioni")
        tocca(By.res("sezione-aspetto"))
        aspetta(By.textStartsWith("Automatico"), 15_000, "la scelta dell'aspetto")

        // tema scuro: Home e fermata
        tocca(By.textStartsWith("Scuro"))
        attendi(1_000)
        schermata("11-impostazioni-scure")
        tornaA(By.res("cerca"), "la Home")
        attendi(6_000)
        schermata("12-home-scura")
        apriFermataConITempi()
        aspettaUnoDi(
            90_000,
            "i tempi d'attesa",
            By.textContains("Aggiornato"),
            By.textContains("Non riesco a leggere i passaggi"),
        )
        attendi(2_000)
        schermata("13-fermata-scura")
        tornaA(By.desc("Impostazioni"), "la Home")

        // si torna a come segue il telefono
        apriImpostazioni("aspetto")
        tocca(By.textStartsWith("Automatico"))
        telefono.pressBack()
        tocca(By.res("sezione-dati"))
        // l'orario e' sotto il backup: si scorre a piccoli passi fino a vederlo
        scorriFinoA(By.textContains("incluso nell'app"))
        aspetta(By.textContains("incluso nell'app"), 15_000, "l'orario incluso nell'app")
        telefono.pressBack()
    }

    @Test
    fun a7_testoGrandeDiAndroid() {
        telefono.executeShellCommand("settings put system font_scale 1.6")
        try {
            attendi(2_000)
            aspetta(By.res("cerca"), 20_000, "la Home con il testo grande")
            attendi(4_000)
            schermata("14-home-testo-grande")
            apriFermataConITempi()
            aspettaUnoDi(
                90_000,
                "i tempi d'attesa",
                By.textContains("Aggiornato"),
                By.textContains("Non riesco a leggere i passaggi"),
            )
            attendi(2_000)
            schermata("15-fermata-testo-grande")
        } finally {
            telefono.executeShellCommand("settings put system font_scale 1.0")
        }
    }

    @Test
    fun a8_cotralETreni() {
        // una fermata dei bus Cotral, una stazione dei treni Cotral (tempo reale da ASTRAL),
        // una stazione Trenitalia: se una rete manca nell'APK la prova lo dice con una schermata
        apriFermataDellaRete("Frascati", "Cotral", "16-fermata-cotral", poiRiga = "16b-bus-cotral")
        apriFermataDellaRete("Lido Centro", "Treni Cotral", "17-stazione-treni-cotral", poiRiga = "17b-corsa-treni-cotral")
        apriFermataDellaRete("Roma Ostiense", "Trenitalia", "18-stazione-trenitalia", poiRiga = "18b-corsa-trenitalia")
        // Metromare e Metro B nella stessa stazione: un solo risultato, con gli orari di entrambe
        apriFermataDellaRete("Basilica San Paolo", "Metromare", "19-stazione-scambio", poiRiga = "19b-dalla-stazione-scambio")
    }

    // ---------------------------------------------------------------------

    /**
     * Cerca [testo], apre il primo risultato della rete [etichetta] e fotografa i tempi.
     * Con [poiRiga] tocca anche una riga (prima una col GPS) e fotografa dove porta.
     */
    private fun apriFermataDellaRete(testo: String, etichetta: String, nome: String, poiRiga: String? = null) {
        tocca(By.res("cerca"))
        scrivi(testo)
        aspetta(By.res("riga-fermata"), 20_000, "i risultati per $testo")
        attendi(800)
        val cercata = By.res("riga-fermata").descContains(", $etichetta")
        var riga = telefono.findObject(cercata)
        var giri = 0
        while (riga == null && giri < 5) {
            telefono.findObject(By.scrollable(true))?.scroll(Direction.DOWN, 0.8f)
            attendi(600)
            riga = telefono.findObject(cercata)
            giri++
        }
        if (riga == null) {
            schermata("$nome-NON-TROVATA")
        } else {
            riga.click()
            aspettaUnoDi(
                90_000,
                "i tempi a $testo",
                By.textContains("Aggiornato"),
                By.textContains("Non riesco a leggere i passaggi"),
            )
            attendi(4_000)
            schermata(nome)
            if (poiRiga != null) {
                val riga = telefono.findObject(By.res("arrivo").hasDescendant(By.textContains("GPS")))
                    ?: telefono.findObject(By.res("arrivo").textContains("GPS"))
                    ?: telefono.findObject(By.res("arrivo"))
                if (riga != null) {
                    riga.click()
                    attendi(10_000)
                    schermata(poiRiga)
                    // da un treno si puo' seguirlo ogni giorno: le scelte si aprono subito
                    if (testo == "Lido Centro") seguiOgniGiorno()
                }
            }
            tornaA(By.desc("Chiudi la ricerca"), "la ricerca")
        }
        premi(By.desc("Chiudi la ricerca"), 10_000, "la ricerca")
        aspetta(By.res("cerca"), 10_000, "la Home")
    }

    /** «Seguilo ogni giorno» nel dettaglio di un treno, le sue scelte e «Non seguirlo piu'». */
    private fun seguiOgniGiorno() {
        telefono.executeShellCommand("pm grant $pacchetto android.permission.POST_NOTIFICATIONS")
        val segui = telefono.wait(Until.findObject(By.res("segui-treno")), 5_000) ?: return
        segui.click()
        aspetta(By.res("scelte-treno"), 10_000, "le scelte del treno")
        attendi(800)
        schermata("17c-segui-ogni-giorno")
        assertEquals(1, Archivio.mieiTreni.value.size)
        premi(By.text("Chiudi"), 10_000, "«Chiudi»")
        aspetta(By.res("mio-treno-scelte"), 10_000, "«E' il tuo treno»")
        strumenti.runOnMainSync { Archivio.mieiTreni.value.forEach { Archivio.togliMioTreno(it.id) } }
    }

    /**
     * Le altre lingue, scelte nelle impostazioni: Home, una fermata, la linea 64
     * sulla mappa e le impostazioni (anche per le schermate degli store).
     */
    @Test
    fun a9_altreLingue() {
        val lingue = listOf(
            Triple("en", "Settings", "Updated"),
            Triple("fr", "Réglages", "Mis à jour"),
            Triple("es", "Ajustes", "Actualizado"),
            Triple("de", "Einstellungen", "Aktualisiert"),
            Triple("pt", "Configurações", "Atualizado"),
        ).filter { Build.VERSION.SDK_INT >= 30 || it.first in setOf("en", "de") } // l'emulatore di Android 8 e' lento
        try {
            for ((codice, home, fermata) in lingue) {
                strumenti.runOnMainSync { Archivio.impostaLinguaScelta(codice) }
                val intento = strumenti.targetContext.packageManager.getLaunchIntentForPackage(pacchetto)!!
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                strumenti.targetContext.startActivity(intento)
                aspetta(By.desc(home), 30_000, "la Home in $codice")
                aspetta(By.res("riga-fermata"), 60_000, "le fermate vicine")
                attendi(6_000)
                schermata("20-$codice-home")
                apriFermataConITempi()
                aspettaUnoDi(90_000, "i tempi d'attesa", By.textContains(fermata), By.res("arrivo"))
                attendi(2_000)
                schermata("21-$codice-fermata")
                tornaA(By.desc(home), "la Home")
                tocca(By.desc(home))
                attendi(2_000)
                schermata("22-$codice-impostazioni")
                telefono.pressBack()
                // la linea 64 sulla mappa con le vetture
                runCatching {
                    tocca(By.res("cerca"))
                    scrivi("64")
                    premi(By.res("linea"), 20_000, "la linea tra i risultati")
                    attendi(8_000) // la mappa carica le immagini e le vetture
                    schermata("23-$codice-linea")
                }
                tornaA(By.desc(home), "la Home")
            }
        } finally {
            strumenti.runOnMainSync { Archivio.impostaLinguaScelta("it") }
        }
    }

    @Test
    fun b1_avvisamiDallaFermata() {
        telefono.executeShellCommand("pm grant $pacchetto android.permission.POST_NOTIFICATIONS")
        apriFermataConITempi()
        aspettaUnoDi(90_000, "i tempi d'attesa", By.textContains("Aggiornato"), By.textContains("Non riesco a leggere i passaggi"))
        attendi(2_000)
        // senza rete non ci sono righe: niente da avvisare
        val pulsante = telefono.wait(Until.findObject(By.res("avvisami")), 20_000) ?: return
        pulsante.click()
        aspetta(By.res("foglio-avvisami"), 20_000, "il foglio Avvisami")
        attendi(5_000)
        schermata("30-avvisami")
        val attiva = telefono.findObject(By.res("attiva-avviso"))
        if (attiva != null && attiva.isEnabled) {
            attiva.click()
            attendi(4_000)
            tornaA(By.res("cerca"), "la Home")
            aspetta(By.res("avviso-in-corso"), 20_000, "l'avviso in corso in Home")
            attendi(2_000)
            schermata("31-home-avviso")
            telefono.openNotification()
            attendi(3_000)
            schermata("32-notifica-avviso")
            telefono.pressBack()
            attendi(1_000)
            telefono.findObject(By.text("Smetti"))?.click() ?: telefono.findObject(By.text("Fine viaggio"))?.click()
        }
    }

    @Test
    fun b2_tragittoSalvatoEWidget() {
        tocca(By.res("come-arrivo"))
        tocca(By.res("campo-a"))
        scrivi("Colosseo")
        aspettaUnoDi(30_000, "i luoghi trovati", By.text("FERMATE"), By.text("INDIRIZZI E LUOGHI"))
        attendi(1_500)
        premi(By.res("luogo"), 10_000, "un luogo da scegliere")
        tocca(By.res("salva-tragitto"))
        aspetta(By.text("Salva"), 10_000, "il dialogo per salvare il tragitto")
        schermata("33-salva-tragitto")
        tocca(By.text("Salva"))
        aspettaUnoDi(90_000, "i tragitti", By.res("tragitto"), By.res("tragitto-a-piedi"), By.textContains("Transitous"), By.textContains("Nessun tragitto"))
        attendi(2_000)
        schermata("34-tragitti-ordine")
        tornaA(By.res("cerca"), "la Home")
        aspetta(By.res("tragitto-salvato"), 20_000, "il tragitto salvato in Home")
        attendi(20_000)
        schermata("35-home-tragitto-salvato")
        disegnaWidget()
        // la scelta del tragitto di un widget "esci tra" (si apre quando lo si aggiunge alla Home)
        val ctx = strumenti.targetContext
        ctx.startActivity(
            android.content.Intent(ctx, it.palinaroma.widget.ConfiguraWidget::class.java)
                .putExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_ID, 9999)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        aspetta(By.res("scelta-widget"), 20_000, "la scelta del widget")
        attendi(1_500)
        schermata("37-scelta-widget")
        telefono.pressBack()
    }

    @Test
    fun b3_diSolitoAQuestOra() {
        // piazza Venezia aperta alla stessa ora nelle tre settimane prima
        strumenti.runOnMainSync { Archivio.impostaAbitudini(abitudiniDiProva("70078", System.currentTimeMillis())) }
        try {
            // la Home segue le abitudini salvate: la sezione compare da sola (sotto i tragitti salvati)
            attendi(3_000)
            scorriFinoA(By.text(Pattern.compile("(?i)di solito a quest.*")))
            aspetta(By.text(Pattern.compile("(?i)di solito a quest.*")), 30_000, "«Di solito a quest'ora» in Home")
            attendi(6_000)
            schermata("38-home-di-solito")
        } finally {
            strumenti.runOnMainSync { Archivio.impostaAbitudini(emptyMap()) }
        }
    }

    @Test
    fun b4_tragittoSenzaGradini() {
        tocca(By.res("come-arrivo"))
        tocca(By.res("campo-a"))
        scrivi("Colosseo")
        aspettaUnoDi(30_000, "i luoghi trovati", By.text("FERMATE"), By.text("INDIRIZZI E LUOGHI"))
        attendi(1_500)
        premi(By.res("luogo"), 10_000, "un luogo da scegliere")
        try {
            tocca(By.res("senza-gradini"))
            val esito = aspettaUnoDi(
                90_000,
                "i tragitti senza gradini",
                By.res("tragitto"),
                By.res("tragitto-a-piedi"),
                By.textContains("Nessun tragitto"),
                By.textContains("Transitous"),
            )
            attendi(1_500)
            schermata("39-tragitti-senza-gradini")
            if (esito == 0) {
                telefono.findObject(By.res("tragitto"))?.click()
                aspetta(By.textStartsWith("Parti da"), 20_000, "il dettaglio del tragitto")
                attendi(3_000)
                schermata("40-tragitto-senza-gradini")
            }
        } finally {
            strumenti.runOnMainSync { Archivio.impostaSenzaGradini(false) }
        }
    }

    @Test
    fun b5_seguiECondividiIlTuoArrivo() {
        telefono.executeShellCommand("pm grant $pacchetto android.permission.POST_NOTIFICATIONS")
        apriFermataConITempi()
        aspettaUnoDi(90_000, "i tempi d'attesa", By.textContains("Aggiornato"), By.textContains("Non riesco a leggere i passaggi"))
        val pulsante = telefono.wait(Until.findObject(By.res("avvisami")), 20_000) ?: return
        pulsante.click()
        aspetta(By.res("foglio-avvisami"), 20_000, "il foglio Avvisami")
        attendi(3_000)
        val attiva = telefono.findObject(By.res("attiva-avviso"))
        if (attiva == null || !attiva.isEnabled) return
        attiva.click()
        attendi(4_000)
        tornaA(By.res("cerca"), "la Home")
        aspetta(By.res("avviso-in-corso"), 20_000, "l'avviso in corso in Home")
        // il messaggio per chi ti aspetta, con il menu di condivisione di Android
        tocca(By.text("Condividi"))
        attendi(2_500)
        schermata("41-condividi-arrivo")
        telefono.pressBack()
        attendi(1_000)
        telefono.findObject(By.text("Smetti"))?.click() ?: telefono.findObject(By.text("Fine viaggio"))?.click()
    }

    @Test
    fun b6_promemoriaDelTragittoSalvato() {
        // il tragitto salvato da b2: il suo menu ha "Promemoria…"
        val menu = telefono.wait(Until.findObject(By.descStartsWith("Altro per")), 20_000) ?: return
        menu.click()
        tocca(By.text("Promemoria…"))
        aspetta(By.res("foglio-promemoria"), 15_000, "il foglio del promemoria")
        attendi(1_000)
        schermata("42-promemoria")
        tocca(By.res("salva-promemoria"))
        attendi(1_500)
        val salvati = Archivio.promemoria.value
        if (salvati.isEmpty()) fail("il promemoria non si e' salvato")
        // si toglie, per non lasciare notifiche sull'emulatore
        strumenti.runOnMainSync { salvati.forEach { Archivio.togliPromemoria(it.id) } }
    }

    /**
     * "Evita una linea": verso Cipro i risultati usano una linea (di solito la Metro A);
     * evitandola tornano tragitti senza, poi la si usa di nuovo.
     */
    @Test
    fun b8_evitaUnaLinea() {
        try {
            tocca(By.res("come-arrivo"))
            tocca(By.res("campo-a"))
            scrivi("Cipro")
            aspettaUnoDi(30_000, "i luoghi trovati", By.text("FERMATE"), By.text("INDIRIZZI E LUOGHI"))
            attendi(1_500)
            premi(By.res("luogo"), 10_000, "un luogo da scegliere")
            // non "Transitous" da solo: c'e' sempre nella riga dell'attribuzione
            val esito = aspettaUnoDi(
                90_000,
                "i tragitti",
                By.res("tragitto"),
                By.textContains("Nessun tragitto"),
                By.textContains("Non riesco a contattare Transitous"),
                By.textContains("Transitous non"),
                By.textContains("Transitous ha"),
            )
            if (esito != 0) return // senza rete o senza tragitti non c'e' niente da evitare
            premi(By.res("evita-linea"), 10_000, "«Evita una linea»")
            val voce = aspetta(By.res(Pattern.compile("evita-(?!linea|fermata-|interruzione).+")), 10_000, "le linee dei risultati")
            val linea = voce.resourceName.substringAfter("evita-")
            schermata("46-evita-una-linea")
            voce.click()
            aspetta(By.res("linea-evitata"), 10_000, "«Senza $linea»")
            aspettaUnoDi(90_000, "i tragitti senza $linea", By.res("tragitto"), By.textContains("Nessun tragitto"))
            attendi(2_000)
            schermata("47-senza-$linea")
            assertTrue(Archivio.lineeEvitate.value.any { it.nome == linea })
            // "Usa di nuovo": la linea torna
            tocca(By.res("linea-evitata"))
            attendi(1_000)
            assertTrue(Archivio.lineeEvitate.value.isEmpty())
        } finally {
            strumenti.runOnMainSync { Archivio.lineeEvitate.value.forEach { Archivio.evitaLinea(it) } }
        }
    }

    /** Evitare una fermata dei risultati (una stazione chiusa): poi si usa di nuovo. */
    @Test
    fun b8b_evitaUnaFermata() {
        try {
            tocca(By.res("come-arrivo"))
            tocca(By.res("campo-a"))
            scrivi("Cipro")
            aspettaUnoDi(30_000, "i luoghi trovati", By.text("FERMATE"), By.text("INDIRIZZI E LUOGHI"))
            attendi(1_500)
            premi(By.res("luogo"), 10_000, "un luogo da scegliere")
            val esito = aspettaUnoDi(
                90_000,
                "i tragitti",
                By.res("tragitto"),
                By.textContains("Nessun tragitto"),
                By.textContains("Non riesco a contattare Transitous"),
                By.textContains("Transitous non"),
                By.textContains("Transitous ha"),
            )
            if (esito != 0) return
            premi(By.res("evita-linea"), 10_000, "«Evita una linea o una fermata»")
            val voce = aspetta(By.res(Pattern.compile("evita-fermata-.+")), 10_000, "le fermate dei risultati")
            val fermata = voce.resourceName.substringAfter("evita-fermata-")
            schermata("49-evita-una-fermata")
            voce.click()
            aspetta(By.textContains("Senza la fermata $fermata"), 10_000, "«Senza la fermata $fermata»")
            aspettaUnoDi(90_000, "i tragitti senza $fermata", By.res("tragitto"), By.textContains("Nessun tragitto"))
            attendi(2_000)
            schermata("50-senza-la-fermata")
            assertTrue(Archivio.lineeEvitate.value.any { it.eFermata && it.nome == fermata })
            tocca(By.res("linea-evitata"))
            attendi(1_000)
            assertTrue(Archivio.lineeEvitate.value.isEmpty())
        } finally {
            strumenti.runOnMainSync { Archivio.lineeEvitate.value.forEach { Archivio.evitaLinea(it) } }
        }
    }

    /** Le partenze dal capolinea della linea 64, dalla schermata della linea. */
    @Test
    fun b9_partenzeDalCapolinea() {
        tocca(By.res("cerca"))
        scrivi("64")
        premi(By.res("linea"), 20_000, "la linea tra i risultati")
        premi(By.res("apri-partenze"), 20_000, "«Partenze dal capolinea»")
        aspetta(By.res("partenze"), 10_000, "la schermata delle partenze")
        aspettaUnoDi(
            60_000,
            "le partenze",
            By.res("prossima-partenza"),
            By.textContains("Nessuna partenza"),
            By.textContains("Non riesco a leggere le partenze"),
            By.textContains("partenze ·"),
        )
        attendi(1_500)
        schermata("48-partenze-dal-capolinea")
    }

    /**
     * Gli avvisi: «Tutta la metro» nelle impostazioni, la Metro A che si ferma (notizie finte)
     * e la sua notifica, che diventa «servizio ripreso»; la Home e la campanella della linea.
     */
    @Test
    fun c1_avvisiDellaMetro() {
        telefono.executeShellCommand("pm grant $pacchetto android.permission.POST_NOTIFICATIONS")
        val ctx = strumenti.targetContext
        val centro = ctx.getSystemService(android.app.NotificationManager::class.java)
        fun titoli() = centro.activeNotifications.map { it.notification.extras.getCharSequence("android.title").toString() }
        fun controlla(fase: Int) {
            Infomobilita.prova(fase, System.currentTimeMillis())
            kotlinx.coroutines.runBlocking { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { AvvisiLinee.esegui(ctx) } }
            attendi(1_500)
        }
        try {
            Infomobilita.prova(1, System.currentTimeMillis())
            // un tragitto salvato che usa la Metro A nella tratta ferma: nella notifica c'e' il piano B.
            // Prima di accendere «Tutta la metro», che fa partire subito il controllo
            val termini = Luogo("Termini", "", 41.9009, 12.5020, TipoLuogo.LUOGO)
            val cipro = Luogo("Cipro", "", 41.9076, 12.4475, TipoLuogo.LUOGO)
            strumenti.runOnMainSync { Archivio.salvaTragitto(termini, cipro, "Termini → Cipro") }
            apriImpostazioni("notifiche")
            scorriFinoA(By.res("avvisi-scioperi"))
            tocca(By.res("avvisi-metro"))
            attendi(1_500)
            schermata("49-avvisi-impostazioni")
            assertTrue("«Tutta la metro» non si e' accesa", Archivio.sceltaAvvisi.value.metro)

            controlla(1)
            // cercare il piano B prende qualche secondo (la prima notifica arriva subito, senza)
            fun conPianoB() = centro.activeNotifications.any { "Piano B per Termini → Cipro" in it.notification.extras.getCharSequence("android.bigText").toString() }
            for (i in 1..25) if (conPianoB()) break else attendi(1_000)
            val nellaNotifica = conPianoB()
            assertTrue("manca la notifica della Metro A: ${titoli()}", "Metro A: servizio interrotto" in titoli())
            assertTrue("manca la stazione chiusa: ${titoli()}", "Metro A: stazione chiusa" in titoli())
            telefono.openNotification()
            attendi(2_500)
            schermata("50-avvisi-notifica")
            telefono.pressBack()
            attendi(1_000)

            // solo in certi orari: i giorni e le due fasce
            scorriFinoA(By.res("avvisi-orari"))
            tocca(By.res("avvisi-orari"))
            scorriFinoA(By.res("fascia-1-a"))
            schermata("50b-avvisi-orari")
            assertTrue("gli orari non si sono accesi", Archivio.sceltaAvvisi.value.soloOrari)
            tocca(By.res("avvisi-orari"))

            // il piano B anche in Home
            tornaA(By.res("cerca"), "la Home")
            aspetta(By.res("avvisi-roma"), 20_000, "la Metro A ferma in Home")
            // dipende da Transitous: se non risponde la prova va avanti
            val inHome = telefono.wait(Until.findObject(By.res("piano-b")), 60_000) != null
            assertTrue("il piano B c'e' in Home ma non nella notifica", nellaNotifica || !inHome)
            schermata("51-avvisi-home")

            tocca(By.res("cerca"))
            scrivi("MEA")
            premi(By.res("linea"), 20_000, "la linea tra i risultati")
            aspetta(By.desc("Avvisi accesi: Metro A"), 20_000, "la campanella accesa")
            // la chiusura di adesso in cima, prima delle fermate
            aspetta(By.res("avvisi-roma"), 20_000, "la Metro A ferma in cima alla linea")
            attendi(4_000)
            schermata("52-avvisi-campanella")
            // le stazioni della tratta ferma, segnate nel percorso, e l'ultimo mese della linea
            scorriFinoA(By.res("fermata-sospesa"))
            aspetta(By.res("fermata-sospesa"), 15_000, "le stazioni sulla tratta ferma")
            schermata("52b-fermate-sospese")
            scorriFinoA(By.res("storico"))
            telefono.findObject(By.res("storico"))?.let { it.click(); attendi(1_000); schermata("52c-storico") }
            tocca(By.res("campanella-linea"))
            aspetta(By.desc("Avvisi spenti: Metro A"), 10_000, "la campanella spenta")
            assertEquals(false, Archivio.sceltaAvvisi.value.linee["MEA"])
            tocca(By.res("campanella-linea"))
            aspetta(By.desc("Avvisi accesi: Metro A"), 10_000, "la campanella di nuovo accesa")

            controlla(2)
            assertTrue("il servizio ripreso non prende il posto di quello interrotto: ${titoli()}", "Metro A: servizio ripreso" in titoli() && "Metro A: servizio interrotto" !in titoli())
        } finally {
            Infomobilita.prova(0, 0)
            strumenti.runOnMainSync {
                Archivio.impostaSceltaAvvisi(SceltaAvvisi())
                Archivio.salvati.value.filter { it.nome == "Termini → Cipro" }.forEach { Archivio.rimuoviTragitto(it.id) }
            }
            centro.cancelAll()
        }
    }

    /** Dalla Home: lo stato della metro, «Ho timbrato» con il conto alla rovescia e la notifica, «Il tuo mese». */
    @Test
    fun c2_metroBigliettoEMese() {
        telefono.executeShellCommand("pm grant $pacchetto android.permission.POST_NOTIFICATIONS")
        val centro = strumenti.targetContext.getSystemService(android.app.NotificationManager::class.java)
        try {
            // la Metro A ferma (notizie finte): nel pulsante c'e' il suo bollino
            Infomobilita.prova(1, System.currentTimeMillis())
            tocca(By.res("stato-metro"))
            aspetta(By.res("stato-MEA"), 30_000, "lo stato della Metro A")
            attendi(1_000)
            schermata("53-stato-metro")
            assertTrue("mancano delle linee", listOf("MEB", "MEB1", "MEC").all { telefono.hasObject(By.res("stato-$it")) })
            tocca(By.res("stato-MEA"))
            aspetta(By.text("DIREZIONE"), 20_000, "la Metro A")
            telefono.pressBack()
            aspetta(By.res("stato-MEA"), 10_000, "lo stato della metro")
            tornaA(By.res("cerca"), "la Home")

            pulsanteHome("timbra")
            premi(By.textContains("BIT"), 10_000, "il BIT")
            aspetta(By.res("biglietto"), 10_000, "il biglietto in Home")
            attendi(1_000)
            schermata("54-biglietto")
            // timbrato 86 minuti fa: ne mancano 14, l'avviso arriva subito
            strumenti.runOnMainSync { Archivio.timbra("BIT", System.currentTimeMillis() - 86 * 60_000L) }
            attendi(4_000)
            val titoli = centro.activeNotifications.map { it.notification.extras.getCharSequence("android.title").toString() }
            assertTrue("manca l'avviso del biglietto: $titoli", "Il biglietto sta per scadere" in titoli)
            tocca(By.res("biglietto"))
            tocca(By.text("Togli il biglietto"))
            // «Ho timbrato» torna nella riga dei pulsanti, che puo' essere scorsa piu' in la'
            assertTrue("il biglietto e' rimasto", telefono.wait(Until.gone(By.res("biglietto")), 10_000))
            attendi(2_000)
            assertFalse("l'avviso e' rimasto senza biglietto", centro.activeNotifications.any { it.notification.extras.getCharSequence("android.title").toString() == "Il biglietto sta per scadere" })

            pulsanteHome("mese")
            aspetta(By.res("schermo-mese"), 10_000, "«Il tuo mese»")
            attendi(1_500)
            schermata("55-mese")
            // spento si cancella tutto
            assertTrue("il diario e' vuoto", Archivio.diario.value.isNotEmpty())
            scorriFinoA(By.res("conta-mese"))
            tocca(By.res("conta-mese"))
            assertTrue("il diario non si e' cancellato", Archivio.diario.value.isEmpty())
            tornaA(By.res("cerca"), "la Home")
            pulsanteHome("altro")
            aspetta(By.res("scegli-pulsanti"), 10_000, "il menu «Altro»")
            assertFalse("«Il tuo mese» e' ancora nel menu", telefono.hasObject(By.res("mese")))
            telefono.pressBack()
        } finally {
            Infomobilita.prova(0, 0)
            strumenti.runOnMainSync {
                Archivio.timbra(null)
                Archivio.impostaContaMese(true)
            }
            centro.cancelAll()
        }
    }

    /** Transitous non risponde: i tragitti li calcola il telefono; con la pioggia; poi la sosta («Passa per…»). */
    @Test
    fun c3_senzaReteConPioggiaESosta() {
        try {
            Transitous.prova(spento = true)
            Meteo.prova(true)
            strumenti.runOnMainSync { StatoTragitto.da = Luogo("Termini", "", 41.9009, 12.5020, TipoLuogo.LUOGO) }
            tocca(By.res("come-arrivo"))
            tocca(By.res("campo-a"))
            scrivi("Cipro")
            aspetta(By.text("FERMATE"), 30_000, "le fermate trovate nel telefono")
            attendi(1_500)
            premi(By.res("luogo"), 10_000, "Cipro")
            aspetta(By.res("tragitto"), 60_000, "i tragitti calcolati nel telefono")
            assertTrue("manca la nota «senza rete»", telefono.hasObject(By.textStartsWith("Transitous non risponde: questi tragitti")))
            attendi(1_000)
            schermata("56-senza-rete")
            premi(By.res("tragitto"), 10_000, "il primo tragitto")
            aspetta(By.textStartsWith("Parti da"), 20_000, "il dettaglio del tragitto")
            attendi(3_000)
            scorriFinoA(By.res("biglietto-tragitto"))
            schermata("57-senza-rete-dettaglio")
            telefono.pressBack()

            tocca(By.res("passa-per"))
            scrivi("Colosseo")
            aspetta(By.text("FERMATE"), 30_000, "le fermate per la sosta")
            attendi(1_500)
            premi(By.res("luogo"), 10_000, "la sosta")
            aspetta(By.res("sosta"), 90_000, "i tragitti con la sosta")
            attendi(1_000)
            schermata("58-sosta")
            tocca(By.res("passa-per"))
            tocca(By.res("togli-sosta"))
            attendi(500)
            assertTrue("la sosta c'e' ancora", StatoTragitto.sosta == null)
        } finally {
            Transitous.prova(spento = false)
            Meteo.prova(null)
            strumenti.runOnMainSync {
                StatoTragitto.sosta = null
                StatoTragitto.da = Luogo.posizione()
            }
        }
    }

    /** «L'ultimo mezzo per casa»: spento all'inizio; acceso chiede la casa e dice cosa direbbe stasera. */
    @Test
    fun c4_ultimoMezzoPerCasa() {
        telefono.executeShellCommand("pm grant $pacchetto android.permission.POST_NOTIFICATIONS")
        try {
            assertFalse("e' gia' acceso", Archivio.ultimoMezzo.value.attivo)
            apriImpostazioni("notifiche")
            scorriFinoA(By.res("ultimo-mezzo"))
            tocca(By.res("ultimo-mezzo"))
            // la casa: una fermata cercata per nome
            aspetta(By.text("Sono a casa adesso"), 15_000, "la scelta della casa")
            scrivi("Cipro")
            aspetta(By.text("FERMATE"), 30_000, "le fermate trovate")
            attendi(1_500)
            premi(By.res("luogo"), 10_000, "Cipro")
            // il calcolo prende qualche secondo su un emulatore: si riguarda finche' non c'e'
            for (i in 1..6) {
                scorriFinoA(By.res("scegli-casa"))
                attendi(4_000)
                scorriFinoA(By.res("ultimo-mezzo-stasera"))
                if (telefono.hasObject(By.res("ultimo-mezzo-stasera"))) break
            }
            aspetta(By.res("ultimo-mezzo-stasera"), 5_000, "cosa direbbe stasera")
            attendi(1_000)
            schermata("59-ultimo-mezzo")
            assertTrue("non e' pronto", Archivio.ultimoMezzo.value.pronto)
        } finally {
            strumenti.runOnMainSync { Archivio.impostaUltimoMezzo(SceltaUltimoMezzo()) }
        }
    }

    /** Un appuntamento nel calendario del telefono: in Home, quando uscire (se Transitous trova l'indirizzo). */
    @Test
    fun c5_dalCalendario() {
        val ctx = strumenti.targetContext
        telefono.executeShellCommand("pm grant $pacchetto android.permission.READ_CALENDAR")
        telefono.executeShellCommand(
            "content insert --uri content://com.android.calendar/calendars?caller_is_syncadapter=true&account_name=prova&account_type=LOCAL " +
                "--bind account_name:s:prova --bind account_type:s:LOCAL --bind name:s:prova --bind calendar_displayName:s:prova " +
                "--bind calendar_access_level:i:700 --bind ownerAccount:s:prova --bind visible:i:1 --bind sync_events:i:1",
        )
        attendi(1_000)
        val calendario = ctx.contentResolver.query(CalendarContract.Calendars.CONTENT_URI, arrayOf("_id"), "account_name = 'prova'", null, null)
            ?.use { if (it.moveToFirst()) it.getLong(0) else null }
        assertTrue("il calendario di prova non si e' creato", calendario != null)
        val inizio = System.currentTimeMillis() + 3 * 3600_000L
        telefono.executeShellCommand(
            "content insert --uri content://com.android.calendar/events --bind calendar_id:i:$calendario --bind title:s:Dentista " +
                "--bind eventLocation:s:Colosseo --bind dtstart:l:$inizio --bind dtend:l:${inizio + 3600_000L} --bind eventTimezone:s:Europe/Rome",
        )
        attendi(1_000)
        try {
            strumenti.runOnMainSync { Archivio.impostaConCalendario(true) }
            kotlinx.coroutines.runBlocking { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { Sveglie.leggiCalendario(ctx) } }
            // dipende da Transitous (l'indirizzo): se non risponde non c'e' niente da vedere
            if (Archivio.appuntamenti.value.isNotEmpty()) {
                aspetta(By.res("appuntamento"), 15_000, "l'appuntamento in Home")
                attendi(1_000)
                schermata("60-appuntamento")
                tocca(By.res("appuntamento"))
                aspettaUnoDi(90_000, "il tragitto verso l'appuntamento", By.res("tragitto"), By.res("tragitto-a-piedi"), By.textContains("Nessun tragitto"), By.textContains("Transitous non"))
                attendi(1_500)
                schermata("61-appuntamento-tragitto")
            }
        } finally {
            strumenti.runOnMainSync {
                Archivio.impostaConCalendario(false)
                StatoTragitto.quando = it.palinaroma.ui.Quando.Adesso
            }
        }
    }

    /** «Guidami» su un tragitto calcolato nel telefono: la schermata coi passi, la notifica, la Home, la fine. */
    @Test
    fun c6_viaggioGuidato() {
        telefono.executeShellCommand("pm grant $pacchetto android.permission.POST_NOTIFICATIONS")
        val centro = strumenti.targetContext.getSystemService(android.app.NotificationManager::class.java)
        try {
            Transitous.prova(spento = true)
            strumenti.runOnMainSync { StatoTragitto.nuovo(Luogo("Termini", "", 41.9009, 12.5020, TipoLuogo.LUOGO), Luogo("Cipro", "", 41.9075, 12.4470, TipoLuogo.LUOGO)) }
            tocca(By.res("come-arrivo"))
            aspetta(By.res("tragitto"), 60_000, "i tragitti")
            premi(By.res("tragitto"), 10_000, "il primo tragitto")
            aspetta(By.res("guidami"), 20_000, "«Guidami»")
            attendi(2_000)
            schermata("62-guidami")
            tocca(By.res("guidami"))
            aspetta(By.res("viaggio"), 20_000, "il viaggio guidato")
            aspetta(By.res("passo-adesso"), 10_000, "il passo di adesso")
            attendi(3_000)
            schermata("63-viaggio")
            assertTrue("mancano i passi", telefono.hasObject(By.text("Verso Cipro")))
            // «Arrivo dal vivo» non si vede finche' il suo server non c'e', nemmeno se lo si era acceso
            ArrivoDalVivo.perProva(false)
            strumenti.runOnMainSync { Archivio.impostaArrivoVivo(true) }
            attendi(1_000)
            assertFalse("l'arrivo dal vivo si vede senza il server", telefono.hasObject(By.res("manda-arrivo")))
            strumenti.runOnMainSync { Archivio.impostaArrivoVivo(false) }
            // la schermata deve accorgersi che e' spento, prima di riaccenderlo con il server
            attendi(1_000)
            ArrivoDalVivo.perProva(true)
            strumenti.runOnMainSync { Archivio.impostaArrivoVivo(true) }
            scorriFinoA(By.res("manda-arrivo"))
            tocca(By.res("manda-arrivo"))
            aspettaUnoDi(30_000, "il link, o perche' non c'e'", By.res("errore-arrivo"), By.text("Arrivo dal vivo").pkg("android"), By.textContains("Qui vedi dove sono"))
            attendi(500)
            schermata("63b-arrivo-dal-vivo")
            if (!telefono.hasObject(By.res("viaggio"))) telefono.pressBack()
            scorriFinoA(By.res("voce-sempre"))
            tocca(By.res("voce-sempre"))
            attendi(500)
            schermata("63c-viaggio-voce")
            assertEquals("sempre", Archivio.voceGuida.value)
            val titoli = centro.activeNotifications.map { it.notification.extras.getCharSequence("android.title").toString() }
            assertTrue("manca la notifica del viaggio: $titoli", titoli.isNotEmpty())
            // la notifica sullo schermo
            telefono.openNotification()
            attendi(2_500)
            schermata("64-viaggio-notifica")
            telefono.pressBack()
            aspetta(By.res("viaggio"), 10_000, "di nuovo il viaggio")
            tornaA(By.res("cerca"), "la Home")
            aspetta(By.res("tutti-i-passi"), 10_000, "il viaggio in Home")
            attendi(800)
            schermata("65-viaggio-home")
            tocca(By.res("tutti-i-passi"))
            aspetta(By.res("viaggio"), 10_000, "i passi")
            premi(By.text("Fine viaggio"), 10_000, "«Fine viaggio»")
            aspetta(By.res("cerca"), 15_000, "la Home alla fine del viaggio")
            assertFalse("il viaggio e' ancora in Home", telefono.hasObject(By.res("avviso-in-corso")))
        } finally {
            Transitous.prova(spento = false)
            strumenti.runOnMainSync {
                Archivio.impostaArrivoVivo(false)
                Archivio.impostaVoceGuida("")
                Avvisatore.smetti(strumenti.targetContext)
                StatoTragitto.a = null
                StatoTragitto.da = Luogo.posizione()
            }
        }
    }

    /** La mappa dal vivo: si apre dalla Home, e spenta dalle impostazioni in Home non c'e' piu'. */
    @Test
    fun c7_mappaDalVivo() {
        try {
            pulsanteHome("mappa")
            aspetta(By.res("mappa-aperta"), 20_000, "la mappa dal vivo")
            aspettaUnoDi(
                60_000, "quanti mezzi ci sono", By.textContains("in questa zona"), By.textContains("non pubblica le posizioni"), By.textContains("Non riesco a leggere le posizioni"),
            )
            attendi(6_000)
            schermata("66-mappa-dal-vivo")
            telefono.findObject(By.res("linea-mappa"))?.let {
                it.click()
                attendi(2_500)
                schermata("67-mappa-una-linea")
            }
            tornaA(By.res("cerca"), "la Home")
            apriImpostazioni("viaggio")
            attendi(500)
            schermata("68a-in-viaggio")
            scorriFinoA(By.res("mappa-dal-vivo"))
            attendi(500)
            schermata("68-interruttori")
            tocca(By.res("mappa-dal-vivo"))
            assertFalse("la mappa dal vivo e' ancora accesa", Archivio.mappaDalVivo.value)
            tornaA(By.res("cerca"), "la Home")
            aspetta(By.res("stato-metro"), 10_000, "i pulsanti della Home")
            assertFalse("la mappa dal vivo e' ancora in Home", telefono.hasObject(By.res("mappa")))
        } finally {
            strumenti.runOnMainSync { Archivio.impostaMappaDalVivo(true) }
        }
    }

    /** L'abbonamento: scelto dalle impostazioni; in scadenza compare in Home, e «Ho timbrato» non serve. */
    @Test
    fun c8_abbonamento() {
        telefono.executeShellCommand("pm grant $pacchetto android.permission.POST_NOTIFICATIONS")
        try {
            apriImpostazioni("biglietti")
            scorriFinoA(By.res("tipo-abbonamento"))
            tocca(By.res("tipo-abbonamento"))
            premi(By.text("Metrebus Roma mensile"), 10_000, "il mensile")
            attendi(1_000)
            assertEquals("mese", Archivio.abbonamento.value?.tipo)
            scorriFinoA(By.res("scadenza-abbonamento"))
            tocca(By.res("scadenza-abbonamento"))
            attendi(1_500)
            schermata("69-abbonamento-data")
            premi(By.text("Conferma"), 10_000, "«Conferma»")
            attendi(800)
            schermata("70-abbonamento")
            strumenti.runOnMainSync { Archivio.impostaAbbonamento(conScadenza(Abbonamento("anno", ""), System.currentTimeMillis() + 24 * 3600_000L)) }
            tornaA(By.res("cerca"), "la Home")
            aspetta(By.res("scheda-abbonamento"), 10_000, "l'abbonamento che scade")
            attendi(800)
            schermata("71-abbonamento-home")
            assertFalse("con l'abbonamento c'e' ancora «Ho timbrato»", telefono.hasObject(By.res("timbra")))
            // la Home si aggiorna di continuo: su un emulatore lento un tocco si puo' perdere
            for (i in 1..3) {
                if (!telefono.hasObject(By.res("scheda-abbonamento"))) break
                premi(By.text("L'ho rinnovato"), 5_000, "«L'ho rinnovato»")
                telefono.wait(Until.gone(By.res("scheda-abbonamento")), 5_000)
            }
            assertFalse("rinnovato e' ancora in Home (${Archivio.abbonamento.value})", telefono.hasObject(By.res("scheda-abbonamento")))
        } finally {
            strumenti.runOnMainSync { Archivio.impostaAbbonamento(null) }
        }
    }

    /** «Dove ci vediamo» (nel telefono), «Ho un volo» e «Auto più metro» (con Transitous, se risponde). */
    @Test
    fun c9_incontroVoloEAuto() {
        telefono.executeShellCommand("pm grant $pacchetto android.permission.POST_NOTIFICATIONS")
        val cipro = Luogo("Cipro", "", 41.9075, 12.4470, TipoLuogo.LUOGO)
        val eur = Luogo("EUR Palasport", "", 41.8299, 12.4666, TipoLuogo.LUOGO)
        try {
            strumenti.runOnMainSync {
                SceltaIncontro.scegliMio(cipro)
                SceltaIncontro.scegliSuo(eur)
            }
            pulsanteHome("incontro")
            aspettaUnoDi(90_000, "dove vedersi", By.res("posto-incontro"), By.textContains("non trovo un posto"))
            attendi(1_000)
            schermata("72-dove-ci-vediamo")
            tornaA(By.res("cerca"), "la Home")

            pulsanteHome("volo")
            aspetta(By.res("schermo-volo"), 10_000, "«Ho un volo»")
            strumenti.runOnMainSync { SceltaVolo.parti(Luogo("Termini", "", 41.9009, 12.5020, TipoLuogo.LUOGO)) }
            val quale = aspettaUnoDi(120_000, "come arrivare a Fiumicino", By.res("salva-volo"), By.textContains("Transitous"), By.textContains("Non trovo un modo"))
            attendi(1_000)
            schermata("73-volo")
            if (quale == 0) {
                tocca(By.res("salva-volo"))
                scorriFinoA(By.res("modo-volo"))
                schermata("74-volo-modi")
                assertTrue("il volo non si e' salvato", Archivio.volo.value != null)
                tornaA(By.res("cerca"), "la Home")
                aspettaUnoDi(90_000, "il volo in Home", By.text("IL TUO VOLO"))
                attendi(800)
                schermata("75-volo-home")
            } else {
                tornaA(By.res("cerca"), "la Home")
            }

            strumenti.runOnMainSync { StatoTragitto.nuovo(eur, cipro) }
            tocca(By.res("come-arrivo"))
            tocca(By.res("auto-metro"))
            aspettaUnoDi(150_000, "i parcheggi di scambio", By.res("viaggio-auto"), By.textContains("parcheggio di scambio comodo"), By.textContains("serve la rete"), By.textContains("Non trovo un viaggio"))
            attendi(1_000)
            schermata("76-auto-metro")
        } finally {
            strumenti.runOnMainSync {
                Archivio.salvaVolo(null)
                SceltaVolo.volo = null
                StatoTragitto.nuovo(Luogo.posizione(), cipro)
                StatoTragitto.a = null
            }
        }
    }

    /** La modalità semplice: pulsanti grandi, «Portami a casa», il percorso facile e il viaggio. */
    @Test
    fun d1_modalitaSemplice() {
        telefono.executeShellCommand("pm grant $pacchetto android.permission.POST_NOTIFICATIONS")
        try {
            strumenti.runOnMainSync {
                Archivio.impostaUltimoMezzo(SceltaUltimoMezzo().conCasa(Luogo("Casa", "", 41.9075, 12.4470, TipoLuogo.LUOGO)))
                Archivio.impostaSemplice(true)
            }
            aspetta(By.res("home-semplice"), 15_000, "la modalita' semplice")
            attendi(1_000)
            schermata("77-semplice")
            tocca(By.res("a-casa"))
            aspetta(By.res("percorso-semplice"), 10_000, "il percorso facile")
            val quale = aspettaUnoDi(120_000, "come tornare a casa", By.res("comincia"), By.res("riprova"), By.textContains("tre ore prima"))
            attendi(1_000)
            schermata("78-semplice-percorso")
            if (quale == 0) {
                tocca(By.res("comincia"))
                aspetta(By.res("viaggio"), 15_000, "il viaggio guidato")
                attendi(1_500)
                schermata("79-semplice-viaggio")
                tornaA(By.res("home-semplice"), "i pulsanti grandi")
            } else {
                tornaA(By.res("home-semplice"), "i pulsanti grandi")
            }
            scorriFinoA(By.res("palina-completa"))
            tocca(By.res("palina-completa"))
            premi(By.text("Conferma"), 10_000, "«Conferma»")
            aspetta(By.res("cerca"), 15_000, "la Home di sempre")
        } finally {
            strumenti.runOnMainSync {
                Avvisatore.smetti(strumenti.targetContext)
                Archivio.impostaSemplice(false)
                Archivio.impostaUltimoMezzo(SceltaUltimoMezzo())
            }
        }
    }

    @Test
    fun d2_acquaEBagni() {
        pulsanteHome("acqua")
        aspetta(By.res("mappa-punti"), 15_000, "la mappa dei nasoni")
        aspetta(By.res("punto"), 20_000, "il nasone piu' vicino")
        attendi(6_000)
        schermata("80-acqua")
        tocca(By.res("scelta-bagni"))
        attendi(1_000)
        aspettaUnoDi(10_000, "i bagni vicini", By.res("punto"), By.textContains("Niente entro"))
        attendi(1_500)
        schermata("81-bagni")
        tornaA(By.res("cerca"), "la Home")
    }

    @Test
    fun d3_ztl() {
        strumenti.runOnMainSync { Ztl.prova(1, System.currentTimeMillis()) }
        try {
            pulsanteHome("ztl")
            aspetta(By.res("schermo-ztl"), 15_000, "la schermata delle ZTL")
            aspetta(By.textContains("domenica ecologica"), 20_000, "il blocco di domani")
            attendi(6_000)
            schermata("82-ztl")
            scorriFinoA(By.res("ztl-testaccio"))
            attendi(800)
            schermata("83-ztl-elenco")
            scorriFinoA(By.res("avviso-blocco"))
            attendi(800)
            schermata("84-ztl-fascia-verde")
        } finally {
            strumenti.runOnMainSync { Ztl.prova(null, 0L) }
        }
        tornaA(By.res("cerca"), "la Home")
    }

    @Test
    fun d4_pagellaDellaLinea() {
        Pagella.prova(true)
        try {
            strumenti.runOnMainSync { Richieste.vai("linea:64") }
            aspettaUnoDi(20_000, "la linea 64", By.res("affidabilita"), By.res("pagella"), By.scrollable(true))
            attendi(2_000)
            scorriFinoA(By.res("pagella"))
            tocca(By.res("pagella"))
            aspetta(By.res("voti"), 15_000, "i voti della linea")
            attendi(800)
            scorriFinoA(By.res("ora-scelta"))
            attendi(500)
            schermata("85-pagella")
        } finally {
            Pagella.prova(false)
        }
        tornaA(By.res("cerca"), "la Home")
    }

    @Test
    fun d5_buongiornoESveglia() {
        telefono.executeShellCommand("pm grant $pacchetto android.permission.POST_NOTIFICATIONS")
        val prima = Archivio.salvati.value
        strumenti.runOnMainSync {
            Archivio.salvaTragitto(Luogo("Casa", "", 41.9075, 12.4470, TipoLuogo.LUOGO), Luogo("Lavoro", "", 41.8902, 12.4922, TipoLuogo.LUOGO), "Lavoro")
        }
        try {
            apriImpostazioni("notifiche")
            scorriFinoA(By.res("prova-buongiorno"))
            attendi(500)
            schermata("86-buongiorno")
            tocca(By.res("prova-buongiorno"))
            aspetta(By.res("buongiorno-di-prova"), 90_000, "il buongiorno di prova")
            attendi(800)
            scorriFinoA(By.res("buongiorno-di-prova"))
            schermata("87-buongiorno-pronto")
            // spento: le scelte spariscono
            scorriFinoA(By.res("buongiorno"))
            tocca(By.res("buongiorno"))
            attendi(800)
            assertTrue("il buongiorno si spegne", !Archivio.buongiorno.value.attivo && telefono.findObject(By.res("scelte-buongiorno")) == null)
            // la sveglia: si accende, si prova, si ferma
            telefono.pressBack()
            tocca(By.res("sezione-viaggio"))
            scorriFinoA(By.res("svegliami"))
            tocca(By.res("svegliami"))
            scorriFinoA(By.res("prova-sveglia"))
            attendi(500)
            schermata("88-svegliami")
            tocca(By.res("prova-sveglia"))
            aspetta(By.res("sono-sveglio"), 15_000, "la sveglia a schermo intero")
            attendi(1_000)
            schermata("89-sveglia")
            assertTrue("suona", Suoneria.suona.value != null)
            tocca(By.res("sono-sveglio"))
            aspetta(By.res("prova-sveglia"), 15_000, "le impostazioni")
            assertTrue("non suona piu'", Suoneria.suona.value == null)
        } finally {
            strumenti.runOnMainSync {
                Suoneria.ferma(strumenti.targetContext)
                Archivio.impostaSvegliami("")
                Archivio.impostaBuongiorno(SceltaBuongiorno())
                Archivio.salvati.value.filter { t -> prima.none { it.id == t.id } }.forEach { Archivio.rimuoviTragitto(it.id) }
            }
        }
        tornaA(By.res("cerca"), "la Home")
    }

    /** L'ora degli scioperi e degli avvisi per domani, e quanto prima avvisa l'abbonamento: si scelgono e all'ora scelta si controlla. */
    @Test
    fun d6_orariAScelta() {
        telefono.executeShellCommand("pm grant $pacchetto android.permission.POST_NOTIFICATIONS")
        val memoria = strumenti.targetContext.getSharedPreferences("sfondo", android.content.Context.MODE_PRIVATE)
        try {
            apriImpostazioni("notifiche")
            // l'interruttore che viene dopo: cosi' la riga dell'ora e' tutta sullo schermo
            scorriFinoA(By.res("avvisi-orari"))
            attendi(500)
            schermata("90-orari-avvisi")
            tocca(By.res("ora-avvisi-domani"))
            aspetta(By.text("Conferma"), 10_000, "l'orologio")
            attendi(500)
            schermata("91-orologio")
            premi(By.text("Conferma"), 10_000, "«Conferma»")
            // un minuto fa: il controllo parte subito, e la riga mostra l'ora nuova
            val ora = Archivio.sceltaAvvisi.value.let { s ->
                val adesso = System.currentTimeMillis()
                val minuti = (minutiDelGiornoARoma(adesso) + 1439) % 1440
                strumenti.runOnMainSync { Archivio.impostaSceltaAvvisi(s.conOra("domani", minuti)) }
                ultimaOraAvvisi(Archivio.sceltaAvvisi.value, adesso)
            }
            aspetta(By.text(testoMinutiDelGiorno(Archivio.sceltaAvvisi.value.oraDomani)), 10_000, "l'ora nuova")
            for (i in 1..10) if (memoria.getLong("avvisi_ora", 0L) == ora) break else attendi(500)
            assertEquals("all'ora scelta si controlla", ora, memoria.getLong("avvisi_ora", 0L))
            strumenti.runOnMainSync { Archivio.impostaAbbonamento(Abbonamento("anno", "2027-12-31")) }
            telefono.pressBack()
            tocca(By.res("sezione-biglietti"))
            scorriFinoA(By.res("ora-abbonamento"))
            tocca(By.res("anticipo-abbonamentoGiorni"))
            premi(By.text("7 giorni prima"), 10_000, "«7 giorni prima»")
            attendi(800)
            assertEquals(7, Archivio.orariNotifiche.value.abbonamentoGiorni)
            schermata("92-orari-abbonamento")
        } finally {
            strumenti.runOnMainSync {
                Archivio.impostaAbbonamento(null)
                Archivio.impostaSceltaAvvisi(SceltaAvvisi())
                Archivio.impostaOrariNotifiche(OrariNotifiche())
            }
        }
        tornaA(By.res("cerca"), "la Home")
    }

    /** Le Impostazioni a sezioni: si cerca una parola e ci si arriva; gli avvisi ricevuti. */
    @Test
    fun d7_cercaNelleImpostazioniEStorico() {
        try {
            strumenti.runOnMainSync {
                Archivio.svuotaStorico()
                Archivio.ricordaAvviso("prova1", "Metro A: servizio interrotto", "Tra Termini e Battistini, per un guasto. Bus sostitutivi in arrivo.", "stato")
                Archivio.ricordaAvviso("prova2", "Domani sciopero", "Fasce garantite: fino alle 8:30 e dalle 17 alle 20.", "home")
            }
            tocca(By.desc("Impostazioni"))
            tocca(By.res("cerca-impostazioni"))
            scrivi("sciop")
            aspetta(By.res("trovata"), 10_000, "le voci trovate")
            attendi(500)
            schermata("93-cerca-impostazioni")
            premi(By.res("trovata"), 5_000, "la prima voce")
            aspetta(By.res("sezione"), 10_000, "la sezione delle notifiche")
            attendi(1_200)
            schermata("94-voce-trovata")
            scorriFinoA(By.res("apri-storico"))
            tocca(By.res("apri-storico"))
            aspetta(By.res("avviso-ricevuto"), 10_000, "gli avvisi ricevuti")
            attendi(500)
            schermata("95-avvisi-ricevuti")
            assertEquals(2, telefono.findObjects(By.res("avviso-ricevuto")).size)
            // toccandone uno si va dove portava la notifica
            premi(By.text("Metro A: servizio interrotto"), 5_000, "l'avviso della metro")
            aspetta(By.res("stato-MEB"), 15_000, "lo stato della metro")
        } finally {
            strumenti.runOnMainSync { Archivio.svuotaStorico() }
        }
        tornaA(By.res("cerca"), "la Home")
    }

    /** «Fin dove arrivo»: si calcola nel telefono; toccando una stazione si apre il tragitto. */
    @Test
    fun d8_finDoveArrivo() {
        strumenti.runOnMainSync { SceltaRaggio.parti(Luogo("Termini", "", 41.9009, 12.5020, TipoLuogo.LUOGO)) }
        pulsanteHome("raggio")
        aspetta(By.res("schermo-raggio"), 15_000, "la schermata")
        aspetta(By.res("mappa-raggio"), 60_000, "le zone sulla mappa")
        attendi(7_000)
        schermata("96-fin-dove-arrivo")
        scorriFinoA(By.res("fascia-45"))
        attendi(500)
        schermata("97-stazioni-raggiunte")
        val esito = SceltaRaggio.esito!!
        assertEquals(3, esito.fasce.size)
        assertTrue("le zone crescono", esito.fasce.zipWithNext().all { (a, b) -> a.parti.isNotEmpty() && a.area != b.area })
        premi(By.res("meta-raggio"), 10_000, "una stazione")
        aspetta(By.res("campo-a"), 15_000, "il tragitto")
        tornaA(By.res("cerca"), "la Home")
        strumenti.runOnMainSync {
            SceltaRaggio.parti(Luogo.posizione())
            StatoTragitto.a = null
            StatoTragitto.da = Luogo.posizione()
        }
    }

    /** «Inquadra la palina»: prima il permesso; sull'emulatore la fotocamera mostra una stanza finta, e non c'e' niente da leggere. */
    @Test
    fun d9_inquadraLaPalina() {
        pulsanteHome("inquadra")
        aspetta(By.res("schermo-inquadra"), 15_000, "la schermata")
        attendi(800)
        schermata("98-inquadra-permesso")
        telefono.executeShellCommand("pm grant $pacchetto android.permission.CAMERA")
        tornaA(By.res("cerca"), "la Home")
        pulsanteHome("inquadra")
        aspetta(By.res("schermo-inquadra"), 15_000, "la fotocamera")
        attendi(6_000)
        schermata("99-inquadra")
        assertTrue("la schermata c'e' ancora", telefono.hasObject(By.res("schermo-inquadra")))
        tocca(By.res("scrivi-numero"))
        attendi(1_500)
        tornaA(By.res("cerca"), "la Home")
    }

    /** I posteggi dei taxi, con il numero unico; e il pulsante rapido «Portami a casa» senza una casa. */
    @Test
    fun e1_taxiEPortamiACasa() {
        strumenti.runOnMainSync { Richieste.vai("acqua:taxi") }
        aspetta(By.res("chiama-taxi"), 15_000, "«Chiama un taxi»")
        aspetta(By.res("punto"), 20_000, "il posteggio piu' vicino")
        attendi(5_000)
        schermata("100-taxi")
        tornaA(By.res("cerca"), "la Home")
        try {
            strumenti.runOnMainSync {
                Archivio.impostaUltimoMezzo(SceltaUltimoMezzo(casa = Luogo("Cipro", "", 41.9075, 12.4470, TipoLuogo.LUOGO)))
                Richieste.vai("casa")
            }
            aspetta(By.res("percorso-semplice"), 20_000, "il percorso verso casa")
            aspettaUnoDi(90_000, "il percorso", By.res("comincia"), By.res("riprova"), By.textContains("tre ore"))
            attendi(800)
            schermata("101-portami-a-casa")
        } finally {
            strumenti.runOnMainSync { Archivio.impostaUltimoMezzo(SceltaUltimoMezzo()) }
        }
        tornaA(By.res("cerca"), "la Home")
        // dal microfono: quello che non e' un comando si cerca, "Come arrivo a..." apre i tragitti
        attendi(800)
        schermata("101b-home-microfono")
        strumenti.runOnMainSync { Richieste.vai(comandoAVoce("Termini")) }
        aspetta(By.res("riga-fermata"), 20_000, "le fermate trovate a voce")
        attendi(800)
        schermata("101c-cercato-a-voce")
        tornaA(By.res("cerca"), "la Home")
        strumenti.runOnMainSync { Richieste.vai(comandoAVoce("Come arrivo al Colosseo")) }
        aspettaUnoDi(30_000, "i luoghi trovati", By.text("FERMATE"), By.text("INDIRIZZI E LUOGHI"))
        tornaA(By.res("cerca"), "la Home")
        strumenti.runOnMainSync {
            StatoTragitto.a = null
            StatoTragitto.da = Luogo.posizione()
        }
    }

    /** Il primo avvio in tre passi, e «Cosa c'è di nuovo» con «Provala». */
    @Test
    fun e2_primoAvvioENovita() {
        val prima = Archivio.salvati.value
        try {
            strumenti.runOnMainSync { Richieste.vai("novita") }
            aspetta(By.res("una-novita"), 15_000, "le novita'")
            attendi(800)
            schermata("102-novita")
            scorriFinoA(By.desc("Provala: Mappa della metro"))
            premi(By.desc("Provala: Mappa della metro"), 10_000, "«Provala» della mappa della metro")
            aspetta(By.res("mappa-rete"), 15_000, "la mappa della metro")
            tornaA(By.res("cerca"), "la Home")

            apriImpostazioni("dati")
            scorriFinoA(By.res("apri-primo-avvio"))
            tocca(By.res("apri-primo-avvio"))
            aspetta(By.res("primo-avvio"), 10_000, "il primo passo")
            strumenti.runOnMainSync {
                SceltaPrimoAvvio.casa = Luogo("Via Candia 10", "Roma", 41.9075, 12.4470, TipoLuogo.INDIRIZZO)
                SceltaPrimoAvvio.lavoro = Luogo("Piazza del Colosseo", "Roma", 41.8902, 12.4922, TipoLuogo.LUOGO)
            }
            attendi(800)
            schermata("103-primo-avvio-casa")
            tocca(By.res("avanti"))
            aspetta(By.res("inizio-ultimo-mezzo"), 10_000, "le notifiche")
            attendi(500)
            schermata("104-primo-avvio-notifiche")
            tocca(By.res("avanti"))
            aspetta(By.text("La tua posizione"), 10_000, "la posizione")
            attendi(500)
            schermata("105-primo-avvio-posizione")
            tocca(By.res("avanti"))
            aspetta(By.res("cerca"), 15_000, "la Home")
            assertEquals("Casa → Lavoro", Archivio.salvati.value.first().nome)
            assertEquals("Via Candia 10", Archivio.ultimoMezzo.value.casa?.nome)
        } finally {
            strumenti.runOnMainSync {
                Archivio.impostaUltimoMezzo(SceltaUltimoMezzo())
                Archivio.salvati.value.filter { t -> prima.none { it.id == t.id } }.forEach { Archivio.rimuoviTragitto(it.id) }
                SceltaPrimoAvvio.ricomincia()
            }
        }
        // si e' gia' in Home: Indietro chiuderebbe l'app
        aspetta(By.res("cerca"), 10_000, "la Home")
    }

    /** La mappa della metro: si ingrandisce, e una stazione dell'elenco si apre. */
    @Test
    fun e3_mappaDellaMetro() {
        pulsanteHome("rete")
        val mappa = aspetta(By.res("mappa-rete"), 15_000, "la mappa")
        attendi(7_000)
        schermata("106-mappa-rete")
        runCatching { mappa.pinchOpen(0.5f) }
        attendi(1_000)
        schermata("107-mappa-rete-vicina")
        scorriFinoA(By.res("stazione-rete"))
        attendi(500)
        schermata("108-mappa-rete-elenco")
        premi(By.res("stazione-rete"), 10_000, "una stazione")
        if (aspettaUnoDi(20_000, "la stazione", By.text("LINEE DI QUESTA FERMATA"), By.res("scelta-stazione")) == 1) {
            premi(By.res("scelta-stazione"), 10_000, "la metro o i treni")
            aspetta(By.text("LINEE DI QUESTA FERMATA"), 20_000, "la stazione")
        }
        tornaA(By.res("mappa-rete"), "la mappa")
        tornaA(By.res("cerca"), "la Home")
    }

    /** «Roma da vedere»: i luoghi con la fermata comoda, uno per tipo, e «Portami qui». */
    @Test
    fun e4_romaDaVedere() {
        pulsanteHome("vedere")
        aspetta(By.res("da-vedere"), 15_000, "l'elenco dei luoghi")
        attendi(4_000)
        schermata("109-da-vedere")
        tocca(By.res("tipo-chiesa"))
        aspetta(By.res("luogo-sanpietro"), 10_000, "San Pietro tra le chiese")
        attendi(800)
        schermata("110-da-vedere-chiese")
        premi(By.res(Pattern.compile("portami-.+")), 10_000, "«Portami qui»")
        aspetta(By.res("campo-a"), 15_000, "il tragitto")
        assertTrue("la meta e' il luogo", StatoTragitto.a != null)
        tornaA(By.res("da-vedere"), "i luoghi")
        tornaA(By.res("cerca"), "la Home")
        strumenti.runOnMainSync { StatoTragitto.a = null }
    }

    /** «Il tuo treno»: la carta in Home prima che parta, le scelte nelle Impostazioni, il controllo in sottofondo. */
    @Test
    fun e5_ilTuoTreno() {
        telefono.executeShellCommand("pm grant $pacchetto android.permission.POST_NOTIFICATIONS")
        val centro = strumenti.targetContext.getSystemService(android.app.NotificationManager::class.java)
        val minuti = (minutiDelGiornoARoma(System.currentTimeMillis()) + 25) % 1440
        try {
            strumenti.runOnMainSync {
                Archivio.salvaMioTreno(
                    MioTreno("prova", "F:RL_ACILIA", "Acilia", "F:ROMALIDO", "Metromare", null, "Porta San Paolo", minuti, (1..7).toSet(), sempre = true),
                )
            }
            aspetta(By.res("carta-treno"), 20_000, "la carta del treno in Home")
            attendi(8_000)
            schermata("111-il-tuo-treno-home")
            kotlinx.coroutines.runBlocking { Sveglie.controllaTreni(strumenti.targetContext) }
            attendi(1_500)
            val titoli = centro.activeNotifications.map { it.notification.extras.getCharSequence("android.title").toString() }
            assertTrue("la notifica del treno: $titoli", titoli.any { "Metromare" in it })
            // appena arrivata sta in cima allo schermo, sopra il pulsante delle Impostazioni
            attendi(8_000)
            apriImpostazioni("notifiche")
            scorriFinoA(By.res("miei-treni"))
            attendi(500)
            schermata("112-miei-treni")
        } finally {
            strumenti.runOnMainSync { Archivio.togliMioTreno("prova") }
        }
        tornaA(By.res("cerca"), "la Home")
    }

    /** «Ti conviene l'abbonamento?» e dove comprare il biglietto. */
    @Test
    fun e6_convieneEBiglietti() {
        strumenti.runOnMainSync { Richieste.vai("conviene") }
        aspetta(By.res("schermo-conviene"), 15_000, "il conto")
        attendi(800)
        val prima = aspetta(By.res("risposta-conto"), 10_000, "la risposta").text
        schermata("113-conviene")
        repeat(8) { tocca(By.res("meno")) }
        val dopo = aspetta(By.res("risposta-conto"), 10_000, "la risposta").text
        assertTrue("con due viaggi la risposta cambia: $prima", prima != dopo)
        tornaA(By.res("cerca"), "la Home")
        strumenti.runOnMainSync { Richieste.vai("acqua:biglietti") }
        aspetta(By.res("nota-biglietti"), 15_000, "i punti vendita")
        aspetta(By.res("punto"), 20_000, "il punto vendita piu' vicino")
        attendi(5_000)
        schermata("114-biglietti")
        tornaA(By.res("cerca"), "la Home")
    }

    /** «Prima o dopo?» tra i risultati, e l'uscita della metro nel dettaglio. */
    @Test
    fun e7_primaODopo() {
        try {
            strumenti.runOnMainSync {
                StatoTragitto.da = Luogo("Termini", "", 41.9009, 12.5020, TipoLuogo.LUOGO)
                StatoTragitto.a = Luogo("Via Candia 10", "", 41.9078, 12.4486, TipoLuogo.INDIRIZZO)
            }
            tocca(By.res("come-arrivo"))
            if (aspettaUnoDi(90_000, "i tragitti", By.res("tragitto"), By.textContains("Nessun tragitto"), By.textContains("Transitous")) != 0) return
            attendi(2_000)
            scorriFinoA(By.res("prima-o-dopo"))
            tocca(By.res("prima-o-dopo"))
            aspetta(By.res("quando-risposta"), 60_000, "quando conviene partire")
            attendi(800)
            schermata("115-prima-o-dopo")
            premi(By.res("partenza-possibile"), 10_000, "un'altra partenza")
            aspetta(By.res("tragitto"), 90_000, "i tragitti a quell'ora")
        } finally {
            tornaA(By.res("cerca"), "la Home")
            strumenti.runOnMainSync {
                StatoTragitto.a = null
                StatoTragitto.da = Luogo.posizione()
            }
        }
    }

    /** I pulsanti della Home: il menu «Altro», la scelta nelle Impostazioni, l'ordine; e «La tua settimana». */
    @Test
    fun e8_pulsantiESettimana() {
        val prima = Archivio.settimana.value
        try {
            pulsanteHome("altro")
            aspetta(By.res("scegli-pulsanti"), 10_000, "il menu «Altro»")
            attendi(500)
            schermata("116-menu-altro")
            premi(By.res("scegli-pulsanti"), 10_000, "«Scegli i pulsanti»")
            aspetta(By.res("sezione"), 15_000, "le Impostazioni")
            scorriFinoA(By.res("home-volo"))
            tocca(By.res("home-volo"))
            attendi(600)
            assertTrue("il volo non e' in Home", "volo" in TastiHome.inHome(Archivio.pulsanti.value, emptySet()))
            repeat(2) {
                scorriFinoA(By.res("su-volo"))
                tocca(By.res("su-volo"))
                attendi(400)
            }
            assertEquals(2, TastiHome.inHome(Archivio.pulsanti.value, emptySet()).indexOf("volo"))
            attendi(500)
            schermata("117-scegli-pulsanti")
            tornaA(By.res("cerca"), "la Home")
            aspetta(By.res("volo"), 10_000, "il volo in Home")
            schermata("118-home-con-volo")

            pulsanteHome("settimana")
            aspetta(By.res("schermo-settimana"), 15_000, "«La tua settimana»")
            aspettaUnoDi(40_000, "il riepilogo", By.res("settimana-messaggio"), By.res(Pattern.compile("settimana-(sciopero|chiusura|avviso|festivo|blocco)")))
            attendi(800)
            schermata("119-settimana")
            tornaA(By.res("cerca"), "la Home")
            apriImpostazioni("notifiche")
            scorriFinoA(By.res("settimana-attiva"))
            tocca(By.res("settimana-attiva"))
            scorriFinoA(By.res("prova-settimana"))
            attendi(500)
            schermata("120-settimana-scelte")
            assertTrue("la settimana non si e' accesa", Archivio.settimana.value.attivo)
            tornaA(By.res("cerca"), "la Home")
        } finally {
            strumenti.runOnMainSync {
                Archivio.impostaPulsanti(SceltaPulsanti())
                Archivio.impostaSettimana(prima)
            }
        }
    }

    /** «Fai prima a piedi» e «il prossimo è più vuoto» (finti: quelli veri dipendono dal traffico). */
    @Test
    fun e9_suggerimentiAllaFermata() {
        try {
            OpzioniFermata.prova = true
            strumenti.runOnMainSync { Richieste.vai("fermata:" + Archivio.preferiti.value.first()) }
            aspetta(By.text("LINEE DI QUESTA FERMATA"), 30_000, "la fermata")
            aspetta(By.res("fai-prima"), 60_000, "«Fai prima a piedi»")
            attendi(2_000)
            schermata("121-suggerimenti")
            strumenti.runOnMainSync { Archivio.impostaSuggerimenti(false) }
            attendi(1_000)
            assertFalse("spenti si vedono lo stesso", telefono.hasObject(By.res("fai-prima")) || telefono.hasObject(By.res("aspetta-il-prossimo")))
            tornaA(By.res("cerca"), "la Home")

            // i cambi stretti: nelle prove lo sono tutti
            strumenti.runOnMainSync { StatoTragitto.nuovo(Luogo("Trastevere", "", 41.8720, 12.4660, TipoLuogo.LUOGO), Luogo("Cipro", "", 41.9075, 12.4470, TipoLuogo.LUOGO)) }
            tocca(By.res("come-arrivo"))
            aspetta(By.res("tragitto"), 60_000, "i tragitti")
            val stretto = telefono.wait(Until.findObject(By.res("cambio-stretto")), 15_000)
            attendi(500)
            schermata("122-cambio-stretto")
            // se c'e' solo un viaggio senza cambi non c'e' niente da segnare
            if (stretto != null) {
                stretto.click()
                aspetta(By.res("guidami"), 20_000, "il dettaglio")
                scorriFinoA(By.res("cambio-dettaglio"))
                attendi(500)
                schermata("123-cambio-dettaglio")
                assertTrue("nel dettaglio il cambio non e' segnato", telefono.hasObject(By.res("cambio-dettaglio")))
            }
        } finally {
            OpzioniFermata.prova = false
            strumenti.runOnMainSync {
                Archivio.impostaSuggerimenti(true)
                StatoTragitto.a = null
                StatoTragitto.da = Luogo.posizione()
            }
            tornaA(By.res("cerca"), "la Home")
        }
    }

    @Test
    fun b7_esportaCancellaReimporta() {
        // la schermata del backup, dalle impostazioni
        apriImpostazioni("dati")
        tocca(By.res("apri-backup"))
        aspetta(By.res("stato-backup"), 15_000, "lo stato del backup")
        attendi(1_000)
        schermata("43-backup")
        tocca(By.res("esporta"))
        attendi(2_500)
        schermata("44-esporta")
        telefono.pressBack()
        attendi(1_000)

        // i preferiti di adesso (almeno uno), esportati
        val ctx = strumenti.targetContext
        strumenti.runOnMainSync {
            if (Archivio.preferiti.value.isEmpty()) Archivio.alternaPreferito("70078")
            Archivio.rinominaFermata(Archivio.preferiti.value.first(), "Prova")
        }
        val prima = Archivio.preferiti.value
        val (_, testo) = Sincronia.esporta() ?: error("niente da esportare")
        // cancellati come dopo una reinstallazione dell'app: niente chiavi e niente cartella dei dati
        // (cancellandoli a mano vince la cancellazione, piu' recente del file: per quella c'e' "Ripristina")
        strumenti.runOnMainSync { Archivio.applicaVistaUtente(VistaUtente()) }
        File(ctx.filesDir, "utente").deleteRecursively()
        strumenti.runOnMainSync { Sincronia.inizializza(ctx) }
        assertTrue("i preferiti non si sono cancellati", Archivio.preferiti.value.isEmpty())
        // reimportati: tornano preferiti e nomi
        val esito = Sincronia.importa(testo)
        assertTrue(esito.messaggio, esito.riuscita)
        assertEquals(prima, Archivio.preferiti.value)
        assertEquals("Prova", Archivio.nomi.value[prima.first()])
        tornaA(By.res("cerca"), "la Home")
        attendi(4_000)
        schermata("45-home-reimportata")
    }

    /** I widget non si possono aggiungere alla Home dalla prova: li si disegna in un'immagine con gli stessi dati. */
    private fun disegnaWidget() {
        val ctx = strumenti.targetContext
        runCatching { kotlinx.coroutines.runBlocking { Widget.calcola(ctx, forza = true) } }
        runCatching { kotlinx.coroutines.runBlocking { Archivio.salvaStatoFerro(statoFerroAdesso(Archivio.orario.value, System.currentTimeMillis())) } }
        runCatching {
            strumenti.runOnMainSync {
                Archivio.salvaMioTreno(MioTreno("widget", "F:RL_ACILIA", "Acilia", "F:ROMALIDO", "Metromare", null, "Porta San Paolo", (minutiDelGiornoARoma(System.currentTimeMillis()) + 40) % 1440, (1..7).toSet()))
            }
            kotlinx.coroutines.runBlocking { Archivio.guardaTreni() }
        }
        val dati = CodificaWidget.leggi(Archivio.datiWidget())
        val densita = ctx.resources.displayMetrics.density
        listOf(Triple("tabellone", 360, 190), Triple("vicina", 170, 170), Triple("tragitto", 170, 170), Triple("metro", 250, 130), Triple("treno", 250, 130), Triple("treno-stretto", 190, 110)).forEach { (nome, larghezza, altezza) ->
            runCatching {
                // il piu' piccolo che si puo' fare, con la frase piu' lunga
                if (nome == "treno-stretto") Archivio.salvaVociTreno(
                    Archivio.vociTreno().mapIndexed { i, v -> if (i == 0) v.copy(codice = "problema", breve = "Soppresso", testo = "Treno soppresso: il prossimo parte alle 18:58 dal binario 3.", guardato = System.currentTimeMillis()) else v },
                )
                val remota = Widget.vista(ctx, nome.substringBefore("-"), dati, System.currentTimeMillis())
                var immagine: Bitmap? = null
                strumenti.runOnMainSync {
                    val vista = remota.apply(ctx, FrameLayout(ctx))
                    val w = (larghezza * densita).toInt()
                    val h = (altezza * densita).toInt()
                    vista.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
                    vista.layout(0, 0, w, h)
                    immagine = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { b ->
                        val tela = Canvas(b)
                        tela.drawColor(0xFF2B2A33.toInt())
                        vista.draw(tela)
                    }
                }
                val file = File(ctx.getExternalFilesDir(null), "widget-$nome.png")
                file.outputStream().use { immagine!!.compress(Bitmap.CompressFormat.PNG, 100, it) }
                telefono.executeShellCommand("cp ${file.path} $CARTELLA/$prefisso-36-widget-$nome.png")
            }.onFailure { Log.e("ProvaSchermate", "widget $nome", it) }
        }
        strumenti.runOnMainSync { Archivio.togliMioTreno("widget") }
    }

    /** Le Impostazioni, in una sezione ("notifiche", "viaggio", "biglietti", "aspetto", "dati"). */
    private fun apriImpostazioni(sezione: String) {
        tocca(By.desc("Impostazioni"))
        tocca(By.res("sezione-$sezione"))
        aspetta(By.res("sezione"), 15_000, "la sezione $sezione")
        attendi(400)
    }

    /** Apre una fermata vicina: la seconda, perche' la prima in piazza Venezia ha solo una linea poco frequente. */
    private fun apriFermataConITempi() {
        aspetta(By.res("riga-fermata"), 60_000, "le fermate vicine")
        attendi(3_000)
        // il pulsante «Come arrivo…» galleggia sopra la lista (con il testo grande copre
        // le righe in basso): si tocca una riga che non copre, scorrendo se serve
        repeat(4) {
            val pulsante = telefono.findObject(By.res("come-arrivo"))?.visibleBounds
            val libere = telefono.findObjects(By.res("riga-fermata"))
                .filter { r -> pulsante == null || !android.graphics.Rect.intersects(r.visibleBounds, pulsante) }
            val scelta = libere.getOrNull(1) ?: libere.firstOrNull()
            if (scelta != null) {
                scelta.click()
                return
            }
            elenco()?.scroll(Direction.DOWN, 0.3f)
            attendi(800)
        }
        telefono.findObjects(By.res("riga-fermata")).first().click()
    }

    /** L'elenco che scorre in verticale: il piu' alto (in Home scorre anche la riga dei pulsanti, di lato). */
    private fun elenco(): UiObject2? = telefono.findObjects(By.scrollable(true)).maxByOrNull { it.visibleBounds.height() }

    private fun attendi(ms: Long) = Thread.sleep(ms)

    /**
     * Torna indietro finche' non compare [selettore]. Su un emulatore lento il tasto
     * Indietro puo' finire su un dialogo di sistema ("Pixel Launcher non risponde"):
     * si chiude il dialogo e si riprova, fino a tre volte.
     */
    private fun tornaA(selettore: BySelector, cosa: String): UiObject2 {
        repeat(3) {
            telefono.pressBack()
            telefono.wait(Until.findObject(selettore), 6_000)?.let { return it }
            chiudiAvvisiDiSistema()
            telefono.findObject(selettore)?.let { return it }
        }
        return aspetta(selettore, 5_000, cosa)
    }

    private fun schermata(nome: String) {
        attendi(500)
        telefono.executeShellCommand("screencap -p $CARTELLA/$prefisso-$nome.png")
    }

    /** I dialoghi "l'app non risponde" degli emulatori lenti: si aspetta invece di chiudere. */
    private fun chiudiAvvisiDiSistema() {
        listOf("Wait", "Attendi", "OK").forEach { t -> telefono.findObject(By.text(t))?.click() }
    }

    private fun aspetta(selettore: BySelector, ms: Long, cosa: String): UiObject2 {
        val inizio = System.currentTimeMillis()
        while (System.currentTimeMillis() - inizio < ms) {
            telefono.wait(Until.findObject(selettore), 2_000)?.let { return it }
            chiudiAvvisiDiSistema()
        }
        fail("Non compare $cosa dopo ${ms / 1000} secondi")
        error("irraggiungibile")
    }

    /** Aspetta il primo che compare tra i [selettori] e dice quale (0, 1, ...). */
    private fun aspettaUnoDi(ms: Long, cosa: String, vararg selettori: BySelector): Int {
        val inizio = System.currentTimeMillis()
        while (System.currentTimeMillis() - inizio < ms) {
            selettori.forEachIndexed { i, s -> if (telefono.hasObject(s)) return i }
            chiudiAvvisiDiSistema()
            attendi(1_000)
        }
        fail("Non compare $cosa dopo ${ms / 1000} secondi")
        error("irraggiungibile")
    }

    private fun tocca(selettore: BySelector) {
        premi(selettore, 20_000, selettore.toString())
        attendi(800)
    }

    /** Tocca il primo che compare; se la lista si aggiorna proprio in quel momento lo ricerca. */
    private fun premi(selettore: BySelector, ms: Long, cosa: String) {
        repeat(3) { tentativo ->
            try {
                aspetta(selettore, ms, cosa).click()
                return
            } catch (e: StaleObjectException) {
                if (tentativo == 2) throw e
                attendi(700)
            }
        }
    }

    /** Scorre la schermata a piccoli passi (giu', poi su) finche' non compare [selettore]. */
    private fun scorriFinoA(selettore: BySelector) {
        val lista = elenco() ?: return
        for (direzione in listOf(Direction.DOWN, Direction.UP)) {
            repeat(22) {
                if (telefono.hasObject(selettore)) return
                runCatching { lista.scroll(direzione, 0.3f) }
                attendi(300)
            }
        }
    }

    /** Un pulsante a pillola in cima alla Home: la riga scorre di lato finche' non si vede. */
    private fun pulsanteHome(nome: String) {
        aspetta(By.res("cerca"), 20_000, "la Home")
        attendi(500)
        // quelli che non stanno in Home sono nel menu "Altro"
        val inHome = nome in listOf("stato-metro", "altro") || nome in TastiHome.inHome(Archivio.pulsanti.value, emptySet())
        val tasto = if (inHome) nome else "altro"
        // la riga puo' essere rimasta scorsa da prima: verso la fine, poi indietro
        repeat(12) { giro ->
            val b = telefono.findObject(By.res(tasto))
            if (b != null && runCatching { b.visibleBounds.let { r -> r.width() > 60 && r.centerX() in 40 until telefono.displayWidth - 40 } }.getOrDefault(false)) {
                premi(By.res(tasto), 5_000, tasto)
                attendi(800)
                if (inHome) return
                repeat(4) {
                    if (telefono.hasObject(By.res(nome))) {
                        premi(By.res(nome), 5_000, nome)
                        attendi(800)
                        return
                    }
                    telefono.findObjects(By.scrollable(true)).lastOrNull()?.let { m -> runCatching { m.scroll(Direction.DOWN, 0.6f) } }
                    attendi(600)
                }
                fail("Manca $nome nel menu «Altro»")
            }
            val y = runCatching { telefono.findObjects(By.scrollable(true)).minByOrNull { it.visibleBounds.height() }?.visibleBounds?.centerY() }.getOrNull() ?: return@repeat
            // "Altro" sta fermo a destra: si trascina a sinistra di lui
            val (da, a) = if (giro < 6) telefono.displayWidth * 3 / 5 to telefono.displayWidth / 6 else telefono.displayWidth / 6 to telefono.displayWidth * 3 / 5
            telefono.swipe(da, y, a, y, 20)
            attendi(600)
        }
        fail("Manca il pulsante $tasto in Home")
    }

    /** Scrive nel campo di ricerca; se lo schermo si aggiorna proprio allora, riprova. */
    private fun scrivi(testo: String) {
        repeat(3) { tentativo ->
            try {
                val campo = aspetta(By.clazz("android.widget.EditText"), 10_000, "il campo di ricerca")
                campo.click()
                campo.text = testo
                attendi(1_000)
                return
            } catch (e: StaleObjectException) {
                if (tentativo == 2) throw e
                attendi(700)
            }
        }
    }

    private companion object {
        const val CARTELLA = "/data/local/tmp/schermate"
    }
}
