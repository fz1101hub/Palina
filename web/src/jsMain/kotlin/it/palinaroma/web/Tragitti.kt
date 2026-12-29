package it.palinaroma.web

import it.palinaroma.dati.CartaTragitto
import it.palinaroma.dati.CodificaLineeEvitate
import it.palinaroma.dati.LineaEvitata
import it.palinaroma.dati.Luogo
import it.palinaroma.dati.LuoghiTrovati
import it.palinaroma.dati.MotoreTragitti
import it.palinaroma.dati.OpzioniTragitti
import it.palinaroma.dati.PezzoTragitto
import it.palinaroma.dati.StatoTragitti
import it.palinaroma.dati.TestiLineeEvitate
import it.palinaroma.dati.TipoLuogo
import it.palinaroma.dati.Transitous
import it.palinaroma.dati.adessoMs
import it.palinaroma.dati.attribuzioneTransitous
import it.palinaroma.dati.lineeEvitateAttive
import it.palinaroma.dati.TestiInterruzioni
import it.palinaroma.dati.TestiPunti
import it.palinaroma.dati.TestiRaggio
import it.palinaroma.dati.TestiSosta
import it.palinaroma.dati.minutiSosta
import it.palinaroma.dati.dataEOraARoma
import it.palinaroma.dati.istanteARoma
import it.palinaroma.dati.tx
import kotlinx.browser.document
import kotlinx.browser.localStorage
import kotlinx.browser.window
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.w3c.dom.HTMLElement
import org.w3c.dom.HTMLInputElement
import org.w3c.dom.HTMLSelectElement

/*
 * I tragitti sul web: lo stesso motore dell'iPhone (MotoreTragitti), con
 * partenza e arrivo, quando partire, senza gradini, i risultati e il dettaglio
 * con la mappa. I luoghi recenti restano nel browser, come sulle app.
 */

object StatoWeb {
    /** La ricerca resta viva passando dall'elenco al dettaglio e alla scelta dei luoghi. */
    val tragitti: MotoreTragitti by lazy { MotoreTragitti(App.orario) }

    /** Senza gradini: salvato nel browser come sulle app, impostato all'avvio. */
    fun leggiOpzioni() {
        OpzioniTragitti.senzaGradini = runCatching { localStorage.getItem("tragitti_senza_gradini") == "si" }.getOrDefault(false)
        OpzioniTragitti.conPioggia = runCatching { localStorage.getItem("tragitti_pioggia") != "no" }.getOrDefault(true)
        OpzioniTragitti.lineeEvitate = lineeEvitateAttive(
            CodificaLineeEvitate.leggi(runCatching { localStorage.getItem("tragitti_linee_evitate") }.getOrNull()),
            adessoMs(),
        )
    }

    /** Con la pioggia prima i tragitti con meno strada a piedi (acceso finche' non lo si spegne). */
    fun impostaPioggia(si: Boolean) {
        OpzioniTragitti.conPioggia = si
        runCatching { if (si) localStorage.removeItem("tragitti_pioggia") else localStorage.setItem("tragitti_pioggia", "no") }
    }

    /** "Evita una linea" (o "Usa di nuovo"): 24 ore, salvato nel browser. */
    fun evita(linea: LineaEvitata) {
        tragitti.evita(linea)
        runCatching { localStorage.setItem("tragitti_linee_evitate", tragitti.testoLineeEvitate()) }
    }

    fun impostaSenzaGradini(si: Boolean) {
        tragitti.impostaSenzaGradini(si)
        runCatching { localStorage.setItem("tragitti_senza_gradini", if (si) "si" else "no") }
    }

    var recenti: String
        get() = runCatching { localStorage.getItem("luoghi_recenti") }.getOrNull().orEmpty()
        set(valore) {
            runCatching { localStorage.setItem("luoghi_recenti", valore) }
        }
}

/** La schermata dei tragitti: partenza, arrivo, quando e i risultati. */
fun mostraTragitti() {
    val motore = StatoWeb.tragitti
    document.title = tx("Tragitto") + " · Palina Roma"
    val testata = el("header", "testata") {
        appendChild(bottoneIcona(Icone.INDIETRO, tx("Indietro"), "indietro") { indietro() })
        dentro("h1", testo = tx("Tragitto"))
        dentro("span")
    }
    val modulo = el("section", "modulo-tragitto")
    val risultati = el("section", "risultati")
    App.radice.sostituisci(testata, modulo, risultati)
    var inCorso = false
    var aspettoPosizione = false

    fun cerca(forza: Boolean) {
        if (inCorso || (!forza && !motore.serveRicerca(Posizione.lat != null))) return
        if (motore.servePosizione()) {
            Posizione.avvia()
            if (Posizione.lat == null && !Posizione.negata) {
                // se non si trova, sotto c'e' "Riprova"
                aspettoPosizione = true
                return
            }
        }
        aspettoPosizione = false
        inCorso = true
        ambito.launch {
            runCatching { motore.cerca(Posizione.lat ?: Double.NaN, Posizione.lon ?: Double.NaN) }
            inCorso = false
            sveglia.trySend(Unit)
            runCatching { motore.ultimeCorse() }
            sveglia.trySend(Unit)
        }
    }

    fun disegna() {
        val s = motore.stato()
        modulo.aggiorna(*moduloTragitto(s).toTypedArray())
        risultati.aggiorna(*risultatiTragitti(s, inCorso || s.inCorso, aspettoPosizione, { cerca(true) }).toTypedArray())
    }

    App.lavoro = ambito.launch {
        while (isActive) {
            cerca(false)
            disegna()
            withTimeoutOrNull(5_000) { sveglia.receive() }
        }
    }
}

private fun moduloTragitto(s: StatoTragitti): List<HTMLElement> = listOf(
    el("div", "luoghi") {
        dentro("div", "campi") {
            appendChild(campoLuogo(tx("Da§partenza"), s.da, tx("Scegli la partenza"), "da"))
            appendChild(campoLuogo(tx("A§arrivo"), s.a, tx("Dove vuoi andare?"), "a"))
        }
        appendChild(
            bottoneIcona(Icone.SCAMBIA, tx("Scambia partenza e arrivo")) {
                StatoWeb.tragitti.inverti()
                sveglia.trySend(Unit)
            },
        )
    },
    el("div", "scelte") {
        dentro("button", "scelta" + if (s.quando == 0) " attiva" else "", tx("Adesso")) {
            setAttribute("type", "button")
            alClic {
                StatoWeb.tragitti.adesso()
                sveglia.trySend(Unit)
            }
        }
        appendChild(sceltaOra(s, arrivo = false))
        appendChild(sceltaOra(s, arrivo = true))
    },
    el("label", "interruttore") {
        val casella = dentro("input") as HTMLInputElement
        casella.type = "checkbox"
        casella.checked = s.senzaGradini
        casella.addEventListener("change", {
            StatoWeb.impostaSenzaGradini(casella.checked)
            sveglia.trySend(Unit)
        })
        dentro("span", testo = tx("Senza gradini"))
    },
    sceltaSosta(s),
    lineeEvitate(s),
)

/** "Passa per...": senza sosta apre la scelta del posto; con la sosta quanto fermarsi, e per toglierla. */
private fun sceltaSosta(s: StatoTragitti): HTMLElement = el("div", "scelte") {
    val sosta = s.sosta
    if (sosta == null) {
        dentro("a", "scelta", TestiSosta.AGGIUNGI) { setAttribute("href", "#/luogo/sosta") }
        return@el
    }
    dentro("button", "scelta attiva", s.etichettaSosta.orEmpty() + " ✕") {
        setAttribute("type", "button")
        setAttribute("aria-label", TestiSosta.TOGLI)
        alClic {
            StatoWeb.tragitti.togliSosta()
            sveglia.trySend(Unit)
        }
    }
    val scelta = dentro("select", "scelta") as HTMLSelectElement
    scelta.setAttribute("aria-label", TestiSosta.DURATA)
    minutiSosta().forEach { m -> scelta.dentro("option", testo = TestiSosta.minuti(m)) { setAttribute("value", m.toString()) } }
    scelta.value = sosta.minuti.toString()
    scelta.allaScelta {
        StatoWeb.tragitti.impostaSosta(sosta.luogo, scelta.value.toIntOrNull() ?: sosta.minuti)
        sveglia.trySend(Unit)
    }
}

/** Le linee e le fermate evitate (tocca per usarle di nuovo) e "Evita" con quelle dei risultati. */
private fun lineeEvitate(s: StatoTragitti): HTMLElement = el("div", "scelte") {
    s.evitate.forEach { l ->
        dentro("button", "scelta attiva", l.etichetta + " ✕") {
            setAttribute("type", "button")
            setAttribute("aria-label", TestiLineeEvitate.togli(l.nome))
            alClic {
                StatoWeb.evita(l)
                sveglia.trySend(Unit)
            }
        }
    }
    if (s.daEvitare.isNotEmpty() || s.fermateDaEvitare.isNotEmpty()) {
        val tutte = s.daEvitare + s.fermateDaEvitare
        val scelta = dentro("select", "scelta") as HTMLSelectElement
        scelta.setAttribute("aria-label", TestiLineeEvitate.EVITA)
        scelta.appendChild(el("option", testo = TestiLineeEvitate.EVITA) { setAttribute("value", "") })
        // le linee e le fermate in due gruppi del menu
        listOf(TestiLineeEvitate.LINEE to s.daEvitare, TestiLineeEvitate.FERMATE to s.fermateDaEvitare).forEach { (titolo, elenco) ->
            if (elenco.isEmpty()) return@forEach
            val gruppo = el("optgroup") { setAttribute("label", titolo) }
            elenco.forEach { l -> gruppo.appendChild(el("option", testo = l.nomeNelMenu) { setAttribute("value", tutte.indexOf(l).toString()) }) }
            scelta.appendChild(gruppo)
        }
        scelta.allaScelta {
            tutte.getOrNull(scelta.value.toIntOrNull() ?: -1)?.let { StatoWeb.evita(it) }
            sveglia.trySend(Unit)
        }
    }
    if (s.evitate.isNotEmpty()) dentro("p", "spiegazione", TestiLineeEvitate.SPIEGAZIONE)
}

/** "Parti alle…" / "Arriva entro…": un orario scelto con il campo data e ora del browser. */
private fun sceltaOra(s: StatoTragitti, arrivo: Boolean): HTMLElement {
    val scelta = if (arrivo) s.quando == 2 else s.quando == 1
    return el("label", "scelta" + if (scelta) " attiva" else "") {
        dentro("span", testo = if (arrivo) s.etichettaArriva else s.etichettaParti)
        val campo = dentro("input", "nascosto-ora") as HTMLInputElement
        campo.type = "datetime-local"
        campo.setAttribute("aria-label", if (arrivo) tx("Arriva entro…") else tx("Parti alle…"))
        campo.value = dataLocale(if (scelta) s.istante else adessoMs())
        // scrivendo l'ora con la tastiera il campo cambia a ogni cifra: si applica con Invio o uscendo
        // dal campo; scegliendola dal calendario del browser, dopo un attimo
        var attesa = 0
        var cambiato = false
        var daTastiera = false
        fun applica() {
            window.clearTimeout(attesa)
            if (!cambiato) return
            cambiato = false
            val ms = istanteLocale(campo.value) ?: return
            if (arrivo) StatoWeb.tragitti.arriva(ms) else StatoWeb.tragitti.parti(ms)
            sveglia.trySend(Unit)
        }
        campo.addEventListener("change", {
            cambiato = true
            window.clearTimeout(attesa)
            if (!daTastiera) attesa = window.setTimeout({ applica() }, 1500)
        })
        campo.addEventListener("pointerdown", { daTastiera = false })
        campo.addEventListener("blur", { applica() })
        campo.addEventListener("keydown", { e ->
            daTastiera = true
            if (e.asDynamic().key == "Enter") applica()
        })
        alClicSenzaBloccare { runCatching { campo.asDynamic().showPicker() } }
    }
}

/** "2026-12-01T18:30" nell'ora di Roma (anche da un altro fuso), per il campo data e ora. */
private fun dataLocale(ms: Long): String = dataEOraARoma(ms)

/** L'istante di "2026-12-01T18:30", ora di Roma; null se non e' una data intera. */
private fun istanteLocale(testo: String): Long? {
    val n = testo.split('-', 'T', ':').mapNotNull { it.toIntOrNull() }
    if (n.size < 5) return null
    return runCatching { istanteARoma(n[0], n[1], n[2], n[3], n[4]) }.getOrNull()
}

private fun HTMLElement.alClicSenzaBloccare(azione: () -> Unit) {
    addEventListener("click", { azione() })
}

internal fun campoLuogo(etichetta: String, luogo: Luogo?, vuoto: String, campo: String): HTMLElement =
    el("a", "campo-luogo") {
        setAttribute("href", "#/luogo/$campo")
        dentro("span", "pallino-tappa " + campo)
        dentro("span", "testi") {
            dentro("span", "sotto", etichetta)
            dentro("span", if (luogo == null) "vuoto" else "nome", luogo?.nome ?: vuoto)
        }
    }

private fun risultatiTragitti(s: StatoTragitti, inCorso: Boolean, aspettoPosizione: Boolean, ricerca: () -> Unit): List<HTMLElement> {
    val parti = ArrayList<HTMLElement>()
    when {
        aspettoPosizione && Posizione.negata ->
            parti += el("p", "nota", tx("Per partire dalla tua posizione serve il permesso: puoi darlo nelle impostazioni del browser."))
        aspettoPosizione && Posizione.nonTrovata -> parti += notaPosizioneNonTrovata()
        aspettoPosizione -> parti += el("p", "messaggio rientro", tx("Cerco dove sei…"))
        inCorso -> parti += el("p", "messaggio rientro", tx("Calcolo i tragitti…"))
        else -> {
            s.sciopero?.let { sc ->
                parti += el("div", "interruzione") {
                    dentro("div", "testi") {
                        dentro("strong", testo = "⚠ " + sc.titolo)
                        if (sc.dettaglio.isNotEmpty()) dentro("span", "sotto", sc.dettaglio)
                    }
                }
            }
            // linee e fermate sospese secondo gli avvisi: "Evitala" ricalcola senza
            s.interruzioni.forEach { i ->
                parti += el("div", "interruzione") {
                    dentro("div", "testi") {
                        setAttribute("aria-label", i.perVoce)
                        dentro("strong", testo = "⚠ " + i.titolo)
                        if (i.dettaglio.isNotEmpty()) dentro("span", "sotto", i.dettaglio)
                    }
                    dentro("button", "pulsante", TestiInterruzioni.EVITALA) {
                        setAttribute("type", "button")
                        alClic {
                            StatoWeb.evita(i.evitata)
                            sveglia.trySend(Unit)
                        }
                    }
                }
            }
            // senza rete, pioggia: come sono stati calcolati e ordinati
            s.note.forEach { parti += el("p", "nota", it) }
            s.messaggio?.let { m ->
                parti += el("div", "nota") {
                    dentro("p", testo = m)
                    if (s.riprova) dentro("button", "pulsante", tx("Riprova")) { setAttribute("type", "button") }.alClic(ricerca)
                    if (s.conTaxi) dentro("a", testo = TestiPunti.TAXI_VICINO) { setAttribute("href", "#/acqua/taxi") }
                }
            }
            // quanto cambia partendo un po' prima o un po' dopo (non con un'ora di arrivo o una sosta)
            if (s.carte.isNotEmpty() && s.quando != 2 && s.sosta == null) parti += QuandoWeb.pannello { sveglia.trySend(Unit) }
            if (s.prima) parti += pulsanteAltri(tx("Partenze precedenti"), dopo = false, s.caricandoAltri)
            if (s.carte.size > 1) {
                parti += el("label", "ordine") {
                    dentro("span", "sotto", tx("Ordine") + " ")
                    val scelta = dentro("select") as HTMLSelectElement
                    s.ordini.forEachIndexed { i, codice ->
                        scelta.dentro("option", testo = s.nomiOrdini[i]) { setAttribute("value", codice) }
                    }
                    scelta.value = s.ordine
                    scelta.allaScelta {
                        StatoWeb.tragitti.ordina(scelta.value)
                        sveglia.trySend(Unit)
                    }
                }
            }
            s.carte.forEachIndexed { i, carta -> parti += cartaTragitto(carta, "#/tragitto/$i") }
            if (s.dopo) parti += pulsanteAltri(tx("Partenze successive"), dopo = true, s.caricandoAltri)
            s.aPiedi?.let { parti += cartaTragitto(it, "#/tragitto/-1") }
            s.calcolato?.let { parti += el("p", "piede", it) }
            if (s.carte.isNotEmpty()) parti += attribuzione()
        }
    }
    return parti
}

private fun pulsanteAltri(testo: String, dopo: Boolean, caricando: Boolean): HTMLElement =
    el("button", "pulsante secondario largo", testo) {
        setAttribute("type", "button")
        if (caricando) setAttribute("disabled", "")
        alClic {
            ambito.launch {
                runCatching { StatoWeb.tragitti.altri(dopo) }
                sveglia.trySend(Unit)
                runCatching { StatoWeb.tragitti.ultimeCorse() }
                sveglia.trySend(Unit)
            }
        }
    }

/** Una carta nell'elenco: orari, durata, "parti tra", i pezzi e il primo mezzo. */
private fun cartaTragitto(carta: CartaTragitto, indirizzo: String): HTMLElement = el("a", "carta-tragitto") {
    setAttribute("href", indirizzo)
    setAttribute("aria-label", carta.perVoce)
    carta.ultimaCorsa?.let { dentro("div", "etichetta", it) }
    dentro("div", "capo") {
        dentro("span", "orari", carta.orari)
        dentro("span", "orari", carta.durata)
    }
    carta.partiTra?.let { dentro("div", "parti", it) }
    appendChild(pezzi(carta.pezzi))
    carta.sosta?.let { dentro("div", "parti", it) }
    carta.cambio?.let { dentro("div", "parti", "⚠️ $it") }
    carta.condivisione?.let { dentro("div", "parti", "🛴 $it") }
    carta.primoMezzo?.let { dentro("div", "primo", it) }
    dentro("div", "capo") {
        dentro("span", "sotto", carta.cambiEPiedi)
        when {
            carta.soppressa -> dentro("span", "fonte oro", tx("Corsa soppressa"))
            carta.tempoReale -> dentro("span", "fonte oro", tx("tempo reale"))
            else -> dentro("span", "sotto", tx("da orario"))
        }
    }
}

/** [a piedi 5] › [714] › [Metro B] */
private fun pezzi(elenco: List<PezzoTragitto>): HTMLElement = el("div", "pezzi") {
    setAttribute("aria-hidden", "true")
    elenco.forEachIndexed { i, p ->
        if (i > 0) dentro("span", "sotto", "›")
        if (p.aPiedi) {
            dentro("span", "a-piedi") {
                dentro("span") { icona(Icone.PIEDI, 16) }
                dentro("span", testo = p.testo)
            }
        } else {
            appendChild(bollino(p.testo, p.colore, "numero piccolo"))
        }
    }
}

private fun attribuzione(): HTMLElement = el("p", "piede") {
    dentro("a", testo = attribuzioneTransitous()) {
        setAttribute("href", Transitous.FONTI)
        setAttribute("rel", "noopener")
        setAttribute("target", "_blank")
    }
}

/** La scelta della partenza ("da") o dell'arrivo ("a"): posizione, fermate, indirizzi, preferite e recenti. */
fun mostraSceltaLuogo(campo: String, iniziale: String) {
    val motore = StatoWeb.tragitti
    val sosta = campo == "sosta"
    val raggio = campo == "raggio"
    document.title = (if (sosta) TestiSosta.AGGIUNGI else if (campo == "da" || raggio) tx("Scegli la partenza") else tx("Dove vuoi andare?")) + " · Palina Roma"
    val testata = el("header", "testata") {
        appendChild(bottoneIcona(Icone.INDIETRO, tx("Indietro"), "indietro") { indietro() })
        dentro("h1", testo = if (sosta) TestiSosta.AGGIUNGI else if (raggio) TestiRaggio.DA else if (campo == "da") tx("Da§partenza") else tx("A§arrivo"))
        dentro("span")
    }
    val input = el("input") as HTMLInputElement
    input.type = "search"
    input.placeholder = tx("Indirizzo, luogo o fermata")
    input.setAttribute("aria-label", tx("Indirizzo, luogo o fermata"))
    input.setAttribute("autocomplete", "off")
    input.value = iniziale
    val cerca = el("label", "cerca") {
        dentro("span") { icona(Icone.LENTE, 20) }
        appendChild(input)
    }
    val elenco = el("main")
    App.radice.sostituisci(testata, cerca, elenco)

    fun scegli(luogo: Luogo) {
        StatoWeb.recenti = motore.ricorda(StatoWeb.recenti, luogo)
        when (campo) {
            "da" -> motore.scegliDa(luogo)
            "raggio" -> {
                SceltaRaggio.da = luogo
                SceltaRaggio.esito = null
            }
            "sosta" -> motore.impostaSosta(luogo, motore.stato().sosta?.minuti ?: 15)
            else -> motore.scegliA(luogo)
        }
        // dai tragitti si torna indietro; dalla Home ("Come arrivo a «...»") si va ai tragitti
        if (iniziale.isEmpty() && window.history.state.asDynamic()?.dentro == true) {
            window.history.back()
        } else {
            window.history.replaceState(js("({ dentro: true })"), "", if (raggio) "#/raggio" else "#/tragitti")
            mostra()
        }
    }

    fun voce(luogo: Luogo): HTMLElement = el("button", "voce scegli") {
        setAttribute("type", "button")
        dentro("span", "nome", luogo.nome)
        if (luogo.dettaglio.isNotEmpty()) dentro("span", "sotto", luogo.dettaglio)
        alClic { scegli(luogo) }
    }

    var trovati: LuoghiTrovati? = null
    var ricerca: Job? = null

    fun disegna() {
        val t = input.value.trim()
        val parti = ArrayList<HTMLElement>()
        if (t.length < 3) {
            // una sosta e' un posto fermo: "la mia posizione" non vale
            if (!sosta) parti += el("div") { appendChild(voce(Luogo.posizione())) }
            val preferite = motore.preferite(Memoria.preferite)
            if (preferite.isNotEmpty()) {
                parti += sezione(tx("Preferiti"))
                parti += el("div") { preferite.forEach { appendChild(voce(it)) } }
            }
            val recenti = motore.recenti(StatoWeb.recenti).filter { it.tipo != TipoLuogo.POSIZIONE }
            if (recenti.isNotEmpty()) {
                parti += sezione(tx("Recenti"))
                parti += el("div") { recenti.forEach { appendChild(voce(it)) } }
            }
        } else {
            val fermate = motore.fermateTrovate(t)
            if (fermate.isNotEmpty()) {
                parti += sezione(tx("Fermate"))
                parti += el("div") { fermate.forEach { appendChild(voce(it)) } }
            }
            val r = trovati
            when {
                r == null -> parti += el("p", "messaggio rientro", tx("Cerco…"))
                r.errore != null -> parti += el("p", "messaggio rientro", r.errore!!)
                r.luoghi.isNotEmpty() -> {
                    parti += sezione(tx("Indirizzi e luoghi"))
                    parti += el("div") { r.luoghi.forEach { appendChild(voce(it)) } }
                }
                fermate.isEmpty() -> r.nessuno?.let { parti += el("p", "messaggio rientro", it) }
            }
        }
        elenco.sostituisci(*parti.toTypedArray())
    }

    fun cercaLuoghi() {
        ricerca?.cancel()
        trovati = null
        disegna()
        val t = input.value.trim()
        if (t.length < 3) return
        ricerca = ambito.launch {
            // si cerca quando smetti di scrivere
            delay(350)
            trovati = runCatching { motore.cercaLuoghi(t, Posizione.lat ?: Double.NaN, Posizione.lon ?: Double.NaN) }.getOrNull()
                ?: LuoghiTrovati(emptyList(), emptyList(), tx("La ricerca degli indirizzi non è disponibile: controlla la connessione."), null)
            disegna()
        }
    }
    input.addEventListener("input", { cercaLuoghi() })
    cercaLuoghi()
    input.focus()
}

/** Il dettaglio di un tragitto: la mappa, i pezzi con le fermate e le vetture col GPS. */
fun mostraDettaglioTragitto(indice: Int) {
    val motore = StatoWeb.tragitti
    val d = motore.dettaglio(indice)
    val testata = el("header", "testata") {
        appendChild(bottoneIcona(Icone.INDIETRO, tx("Indietro"), "indietro") { indietro() })
    }
    if (d == null) {
        App.radice.sostituisci(testata, el("p", "nota", tx("Questo tragitto non è più disponibile: torna indietro e cercalo di nuovo.")))
        return
    }
    document.title = d.titolo + " · Palina Roma"
    testata.appendChild(
        bottoneIcona(Icone.CONDIVIDI, tx("Condividi")) {
            val testo = motore.condividi(indice) ?: return@bottoneIcona
            condividiTesto(testo)
        },
    )
    val riquadro = riquadroMappa()
    val elenco = el("section", "dettaglio-tragitto") {
        dentro("div", "intestazione") {
            dentro("h1", testo = d.titolo)
            dentro("div", "sotto", d.sottotitolo)
        }
        dentro("div", "estremo", d.partenza + " · " + d.oraPartenza)
        d.blocchi.forEach { b ->
            b.sostaPrima?.let { dentro("div", "estremo", it) }
            b.cambio?.let { dentro("div", "fonte oro cambio", "⚠️ $it") }
            dentro("div", "blocco" + if (b.aPiedi) " a-piedi" else "") {
                style.borderLeftColor = if (b.aPiedi) "var(--bordo)" else coloreCss(b.colore)
                dentro("div", "titolo-blocco") {
                    if (!b.aPiedi) appendChild(bollino(b.linea, b.colore))
                    dentro("span", testo = b.titolo)
                }
                if (b.gestore.isNotEmpty()) dentro("div", "sotto", b.gestore)
                if (b.note.isNotEmpty()) dentro("div", "sotto", b.note)
                if (b.soppresso) dentro("div", "fonte oro", tx("Corsa soppressa"))
                b.sali?.let { r -> dentro("div", "tappa", r.testo + " · " + r.ora + " · " + r.stato) }
                if (b.fermate.isNotEmpty()) dentro("div", "sotto", b.fermate)
                b.scendi?.let { r -> dentro("div", "tappa", r.testo + " · " + r.ora + " · " + r.stato) }
                b.uscita?.let { dentro("div", "fonte oro uscita", it) }
                b.passi.forEach { dentro("div", "sotto passo", it) }
                b.avvisi.forEach { dentro("div", "fonte oro", it) }
            }
        }
        dentro("div", "estremo", d.arrivo + " · " + d.oraArrivo)
    }
    val biglietto = el("p", "messaggio rientro")
    elenco.appendChild(biglietto)
    ambito.launch { biglietto.textContent = runCatching { motore.biglietto(indice, null, Memoria.abbonamento) }.getOrNull()?.testo.orEmpty() }
    val vetture = el("p", "messaggio rientro")
    App.radice.sostituisci(testata, riquadro, vetture, elenco, attribuzione())

    var mappa: Mappa? = null
    App.lavoro = ambito.launch {
        if (caricaLeaflet()) {
            val m = Mappa(riquadro)
            mappa = m
            motore.mappa(indice).forEach { p ->
                m.linea(p.punti, if (p.aPiedi) "#9E9E9E" else coloreCss(p.colore), tratteggiata = p.aPiedi)
            }
            val estremi = motore.estremi(indice)
            m.segni(estremi.mapIndexed { i, p -> SegnoMappa(p.lat, p.lon, if (i == 0) "#FFFFFF" else "#F2A900", 8, if (i == 0) d.partenza else d.arrivo, null) })
            m.inquadra(motore.mappa(indice).flatMap { it.punti }.ifEmpty { estremi })
        } else {
            riquadro.textContent = tx("La mappa non si carica: controlla la connessione.")
        }
        while (isActive) {
            val trovate = runCatching { motore.vetture(indice) }.getOrNull().orEmpty()
            mappa?.vetture(trovate.map { SegnoMappa(it.lat, it.lon, coloreCss(it.colore), 10, it.linea + " · " + it.testo, null) })
            vetture.textContent = trovate.joinToString("\n") { it.linea + ": " + it.testo }
            delay(20_000)
        }
    }
    App.allaChiusura = { mappa?.chiudi() }
}

/** Condivide con il menu del telefono, o copia il testo (sul computer). */
fun condividiTesto(testo: String) {
    val navigatore: dynamic = window.navigator
    if (navigatore.share != undefined) {
        val dati: dynamic = js("({})")
        dati.text = testo
        runCatching { navigatore.share(dati) }
    } else if (navigatore.clipboard != undefined) {
        runCatching { navigatore.clipboard.writeText(testo) }
        avviso(tx("Copiato: incollalo dove vuoi."))
    }
}

/** Un messaggio breve in basso (come un toast). */
fun avviso(testo: String) {
    val nota = el("div", "toast", testo) { setAttribute("role", "status") }
    document.body?.appendChild(nota)
    window.setTimeout({ nota.remove() }, 2500)
}
