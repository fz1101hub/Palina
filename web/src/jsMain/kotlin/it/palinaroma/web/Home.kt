package it.palinaroma.web

import it.palinaroma.dati.FermataConTempi
import it.palinaroma.dati.StatoHome
import it.palinaroma.dati.TestiMezziVicini
import it.palinaroma.dati.TestiDaVedere
import it.palinaroma.dati.TestiMappaRete
import it.palinaroma.dati.TestiPunti
import it.palinaroma.dati.TestiRaggio
import it.palinaroma.dati.TestiSettimana
import it.palinaroma.dati.TestiStatoMetro
import it.palinaroma.dati.VoceFermata
import it.palinaroma.dati.adessoMs
import it.palinaroma.dati.oraARoma
import it.palinaroma.dati.titoloAbituale
import it.palinaroma.dati.titoloSeiVicino
import it.palinaroma.dati.titoloLinea
import it.palinaroma.dati.tx
import kotlinx.browser.document
import kotlinx.browser.window
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.w3c.dom.HTMLElement
import org.w3c.dom.HTMLInputElement

/*
 * La Home: ricerca, la preferita a cui sei vicino, le altre preferite e le
 * fermate vicine con i prossimi passaggi. Come sulle app, i tempi si chiedono
 * ogni 30 secondi e i minuti si ricalcolano ogni 5.
 */

/** Il testo cercato resta tornando in Home. */
private var testoCercato = ""

/** Sveglia il ciclo della schermata aperta (posizione nuova, pagina tornata visibile). */
val sveglia = Channel<Unit>(Channel.CONFLATED)

/** Dove sei, dal browser (solo se l'hai permesso). */
object Posizione {
    var lat: Double? = null
        private set
    var lon: Double? = null
        private set
    var negata = false
        private set
    var attiva = false
        private set

    /** Il browser non riesce a trovarla (GPS spento, tempo scaduto) e non ce n'e' una di prima. */
    var nonTrovata = false
        private set

    private var osservazione: Int? = null

    /** Spegne il GPS (fuori dalla Home); [avvia] lo riaccende. */
    fun ferma() {
        val id = osservazione ?: return
        runCatching { window.navigator.asDynamic().geolocation.clearWatch(id) }
        osservazione = null
        attiva = false
        nonTrovata = false
    }

    /** "Riprova" dopo che non si e' trovata. */
    fun riprova() {
        ferma()
        avvia()
        sveglia.trySend(Unit)
    }

    fun avvia() {
        if (attiva) return
        val geo: dynamic = window.navigator.asDynamic().geolocation
        if (geo == undefined) {
            negata = true
            return
        }
        attiva = true
        val opzioni: dynamic = js("({ enableHighAccuracy: true, maximumAge: 30000, timeout: 30000 })")
        osservazione = geo.watchPosition(
            { p: dynamic ->
                val nuovaLat = (p.coords.latitude as Number).toDouble()
                val nuovaLon = (p.coords.longitude as Number).toDouble()
                val primaLat = lat
                val primaLon = lon
                lat = nuovaLat
                lon = nuovaLon
                negata = false
                nonTrovata = false
                Memoria.posizioneConcessa = true
                // si ricalcolano le vicine solo se ti sei spostato di qualche decina di metri
                if (primaLat == null || primaLon == null ||
                    kotlin.math.abs(primaLat - nuovaLat) + kotlin.math.abs(primaLon - nuovaLon) > 0.0003
                ) {
                    sveglia.trySend(Unit)
                }
            },
            { errore: dynamic ->
                if ((errore.code as Number).toInt() == 1) {
                    negata = true
                    attiva = false
                    Memoria.posizioneConcessa = false
                } else if (lat == null) {
                    // 2: posizione non disponibile, 3: tempo scaduto
                    nonTrovata = true
                }
                sveglia.trySend(Unit)
            },
            opzioni,
        ) as? Int
    }
}

fun mostraHome() {
    document.title = "Palina Roma"
    val orologio = el("span", "ora", oraARoma(adessoMs()))
    val testata = el("header", "testata") {
        dentro("h1", testo = "Palina Roma")
        dentro("div", "azioni") {
            appendChild(orologio)
            appendChild(bottoneIcona(Icone.TRAGITTO, tx("Come arrivo…")) { vai("#/tragitti") })
            appendChild(bottoneIcona(Icone.IMPOSTAZIONI, tx("Impostazioni")) { vai("#/impostazioni") })
        }
    }
    val campo = el("input") as HTMLInputElement
    campo.type = "search"
    campo.placeholder = tx("Fermata, palina, linea o luogo")
    campo.setAttribute("aria-label", tx("Fermata, palina, linea o luogo"))
    campo.setAttribute("enterkeyhint", "search")
    campo.setAttribute("autocomplete", "off")
    campo.value = testoCercato
    val cerca = el("label", "cerca") {
        dentro("span") { icona(Icone.LENTE, 20) }
        appendChild(campo)
    }
    val contenuto = el("main")
    App.radice.sostituisci(testata, cerca, contenuto)

    val home = App.home
    home.impostaPreferiti(Memoria.preferite, Memoria.fissate)
    home.impostaAbitudini(Memoria.abitudini)
    var vicine: List<VoceFermata> = emptyList()
    var stato: StatoHome? = null

    fun disegna() {
        orologio.textContent = oraARoma(adessoMs())
        val testo = testoCercato.trim()
        if (testo.isNotEmpty()) {
            val trovate = home.cerca(testo)
            val linee = home.cercaLinee(testo)
            contenuto.aggiorna(
                el("div") {
                    // come sulle app: cercare un luogo per arrivarci
                    if (testo.length >= 3) {
                        dentro("a", "voce come-arrivo") {
                            setAttribute("href", "#/luogo/a/" + encodeURIComponent(testo))
                            dentro("span", "nome", tx("Come arrivo a «{0}»", testo))
                            dentro("span", "sotto", tx("cerca anche tra indirizzi e luoghi"))
                        }
                    }
                    if (linee.isNotEmpty()) {
                        appendChild(sezione(tx("Linee")))
                        dentro("div", "linee-trovate") {
                            linee.forEach { l ->
                                dentro("a") {
                                    setAttribute("href", indirizzoLinea(l.lineaId, 0))
                                    setAttribute("aria-label", titoloLinea(l.lineaId, l.nome))
                                    appendChild(bollino(l.nome, l.colore))
                                }
                            }
                        }
                        appendChild(sezione(tx("Fermate")))
                    }
                    dentro("div") {
                        setAttribute("role", "list")
                        if (trovate.isEmpty()) dentro("p", "messaggio vuoto", tx("Nessuna fermata trovata."))
                        trovate.forEach { appendChild(voceFermata(it)) }
                    }
                },
            )
        } else {
            contenuto.aggiorna(*pagina(stato, vicine).toTypedArray())
        }
    }

    var attesa = 0
    campo.addEventListener("input", {
        testoCercato = campo.value
        // si cerca quando smetti di scrivere (l'orario e' grande)
        window.clearTimeout(attesa)
        attesa = window.setTimeout({ disegna() }, 150)
    })

    if (Memoria.posizioneConcessa) Posizione.avvia()
    disegna()

    App.lavoro = ambito.launch {
        var ultimaRichiesta = 0.0
        var dove: Pair<Double, Double>? = null
        while (isActive) {
            val lat = Posizione.lat
            val lon = Posizione.lon
            // le vicine si ricalcolano solo spostandosi di qualche decina di metri (non a ogni
            // tremolio del GPS, che rifarebbe anche le richieste dei tempi ogni 5 secondi)
            val spostato = dove?.let { (la, lo) -> kotlin.math.abs(la - (lat ?: la)) + kotlin.math.abs(lo - (lon ?: lo)) > 0.0003 } ?: true
            if (lat != null && lon != null && spostato) {
                dove = lat to lon
                home.posizione(lat, lon)
                vicine = home.vicine(lat, lon)
                stato = home.stato(vicine)
                ultimaRichiesta = 0.0
                disegna()
            }
            val adesso = adessoMs().toDouble()
            val nascosta = document.asDynamic().hidden == true
            if (!nascosta && adesso - ultimaRichiesta >= 30_000) {
                ultimaRichiesta = adesso
                stato = runCatching { home.aggiorna(vicine) }.getOrNull() ?: home.stato(vicine)
            } else {
                stato = home.stato(vicine)
            }
            // non si ridisegna mentre scrivi (resta la lista trovata)
            if (testoCercato.isBlank()) disegna() else orologio.textContent = oraARoma(adessoMs())
            withTimeoutOrNull(5_000) { sveglia.receive() }
        }
    }
}

/** "Posizione non disponibile..." con "Riprova": in Home e nei tragitti. */
fun notaPosizioneNonTrovata(): HTMLElement = el("div", "nota") {
    dentro("p", testo = tx("Posizione non disponibile: attiva la localizzazione e riprova."))
    dentro("button", "pulsante", tx("Riprova")) { setAttribute("type", "button") }.alClic { Posizione.riprova() }
}

/** La Home sotto la ricerca: preferite, fermate vicine, suggerimenti. */
private fun pagina(stato: StatoHome?, vicine: List<VoceFermata>): List<HTMLElement> {
    val parti = ArrayList<HTMLElement>()
    parti += el("div", "scelte") {
        // le notizie sulla metro e le posizioni dei mezzi si leggono solo attraverso il ponte
        if (Ponte.indirizzo.isNotEmpty()) {
            dentro("a", "scelta", TestiStatoMetro.TITOLO) { setAttribute("href", "#/stato") }
            if (MappaAccesa.si) dentro("a", "scelta", TestiMezziVicini.BREVE) { setAttribute("href", "#/mappa") }
            dentro("a", "scelta", TestiSettimana.TITOLO) { setAttribute("href", "#/settimana") }
        }
        dentro("a", "scelta", TestiMappaRete.TITOLO) { setAttribute("href", "#/rete") }
        dentro("a", "scelta", TestiRaggio.TITOLO) { setAttribute("href", "#/raggio") }
        dentro("a", "scelta", TestiPunti.TITOLO) { setAttribute("href", "#/acqua") }
        dentro("a", "scelta", TestiDaVedere.TITOLO) { setAttribute("href", "#/vedere") }
        dentro("a", "scelta", "ZTL") { setAttribute("href", "#/ztl") }
    }
    stato?.avviso?.let { parti += el("p", "nota", it) }
    // la notte: la metro chiude, poi i notturni
    stato?.notte?.let { parti += el("p", "nota", it) }
    // "DI SOLITO A QUEST'ORA · LAVORO": la fermata che apri di solito adesso
    stato?.abituale?.let { abituale ->
        parti += sezione(titoloAbituale(Memoria.nome(abituale.id)), stato.aggiornato)
        parti += schedaPreferita(abituale, null)
    }
    stato?.evidenza?.let { evidenza ->
        // come nel disegno: "SEI VICINO A · LAVORO" col nome che hai dato alla fermata
        parti += sezione(titoloSeiVicino(Memoria.nome(evidenza.id)), stato?.aggiornato)
        parti += schedaPreferita(evidenza, null)
    }
    val titolo = stato?.titoloPreferite
    if (stato != null && titolo != null) {
        parti += sezione(titolo, if (stato.evidenza == null) stato.aggiornato else null)
        stato.preferite.forEach { parti += schedaPreferita(it, Memoria.nome(it.id)) }
    }
    parti += sezione(tx("Vicino a te"))
    when {
        Posizione.negata -> parti += el("p", "nota", tx("Per le fermate vicine serve la posizione: puoi permetterla nelle impostazioni del browser."))
        !Posizione.attiva -> parti += el("div", "nota") {
            dentro("p", testo = tx("Permetti la posizione per vedere le fermate qui intorno."))
            appendChild(
                el("button", "pulsante") {
                    setAttribute("type", "button")
                    dentro("span") { icona(Icone.POSIZIONE, 18) }
                    dentro("span", testo = " " + tx("Mostra le fermate vicine"))
                    alClic {
                        Posizione.avvia()
                        sveglia.trySend(Unit)
                    }
                },
            )
        }
        Posizione.lat == null && Posizione.nonTrovata -> parti += notaPosizioneNonTrovata()
        Posizione.lat == null -> parti += el("p", "messaggio rientro", tx("Cerco dove sei…"))
        vicine.isEmpty() -> parti += el("p", "messaggio rientro", tx("Nessuna fermata entro 700 metri."))
    }
    val righe = stato?.vicine?.takeIf { it.isNotEmpty() }
        ?: vicine.map { FermataConTempi(it, emptyList(), 0, it.perVoce) }
    righe.forEach { parti += fermataConTempi(it) }
    stato?.suggerimento?.let { parti += el("p", "piede", it) }
    parti += el("p", "piede") {
        dentro("span", testo = tx("Palina sul web: i tempi arrivano da Transitous, con il tempo reale di Roma. Avvisi, deviazioni e notifiche sono nelle app per Android e iPhone.") + " ")
        dentro("a", testo = tx("Scarica l'app")) {
            setAttribute("href", "https://github.com/fz1101hub/Palina/releases/tag/ultima")
            setAttribute("rel", "noopener")
        }
    }
    return parti
}
