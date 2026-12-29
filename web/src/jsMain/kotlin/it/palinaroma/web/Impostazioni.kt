package it.palinaroma.web

import it.palinaroma.dati.Lingua
import it.palinaroma.dati.Lingue
import it.palinaroma.dati.Promemoria
import it.palinaroma.ponte.QuandoAvvisare
import it.palinaroma.dati.VoceLinea
import it.palinaroma.dati.conPromemoria
import it.palinaroma.dati.inizialiGiorni
import it.palinaroma.dati.minutiProposti
import it.palinaroma.dati.promemoriaPerLinea
import it.palinaroma.dati.senzaPromemoria
import it.palinaroma.dati.testoMinutiDelGiorno
import it.palinaroma.dati.OpzioniTragitti
import it.palinaroma.dati.TestiImpostazioni
import it.palinaroma.dati.TestiConto
import it.palinaroma.dati.TestiPioggia
import it.palinaroma.dati.TestiPunti
import it.palinaroma.dati.CodificaAbbonamento
import it.palinaroma.dati.TestiAbbonamento
import it.palinaroma.dati.TestiMezziVicini
import it.palinaroma.dati.abbonamentoNuovo
import it.palinaroma.dati.adessoMs
import it.palinaroma.dati.cartaAbbonamento
import it.palinaroma.dati.tipiAbbonamento
import it.palinaroma.dati.nomeGiornoSettimana
import it.palinaroma.dati.tx
import it.palinaroma.dati.vociPromemoria
import kotlinx.browser.document
import kotlinx.browser.localStorage
import kotlinx.browser.window
import kotlinx.coroutines.launch
import org.w3c.dom.HTMLElement
import org.w3c.dom.HTMLInputElement
import org.w3c.dom.HTMLSelectElement

/*
 * Le impostazioni del sito: la lingua, i promemoria (con le notifiche del
 * ponte) e le informazioni (privacy, codice, app).
 */

fun mostraImpostazioni() {
    document.title = tx("Impostazioni") + " · Palina Roma"
    val testata = el("header", "testata") {
        appendChild(bottoneIcona(Icone.INDIETRO, tx("Indietro"), "indietro") { indietro() })
        dentro("h1", testo = tx("Impostazioni"))
        dentro("span")
    }
    val promemoria = el("section")
    App.radice.sostituisci(testata, sezioneLingua(), promemoria, sezionePioggia(), sezioneMappa(), sezioneAbbonamento(), sezioneInformazioni())

    fun disegnaPromemoria() {
        val parti = ArrayList<HTMLElement>()
        parti += sezione(tx("Promemoria"))
        if (!Notifiche.possibili) {
            parti += el("p", "nota", tx("I promemoria con le notifiche sono nelle app per Android e iPhone. Sul web servono un browser che le riceva e, su iPhone, Palina aggiunta alla schermata Home."))
        } else {
            if (Notifiche.negate) parti += el("p", "nota", tx("Le notifiche non sono permesse: puoi permetterle nelle impostazioni del browser."))
            val voci = vociPromemoria(PromemoriaSalvati.elenco, App.orario, Memoria.nomi, emptyList())
            if (voci.isEmpty()) parti += el("p", "messaggio rientro", tx("Nessun promemoria. Aprilo da una fermata, con la campanella."))
            voci.forEach { v ->
                parti += el("div", "voce promemoria") {
                    dentro("div", "testi") {
                        dentro("span", "nome", v.titolo)
                        dentro("span", "sotto", v.sotto)
                    }
                    appendChild(
                        bottoneIcona(Icone.CESTINO, tx("Elimina")) {
                            PromemoriaSalvati.salva(senzaPromemoria(PromemoriaSalvati.elenco, v.id))
                            disegnaPromemoria()
                            ambito.launch { Notifiche.sincronizza(chiedi = false)?.let { avviso(it) } }
                        },
                    )
                }
            }
        }
        promemoria.sostituisci(*parti.toTypedArray())
    }
    disegnaPromemoria()
}

private fun sezioneLingua(): HTMLElement = el("section") {
    appendChild(sezione(tx("Lingua")))
    dentro("label", "riga-modulo rientro") {
        val scelta = dentro("select", "seleziona") as HTMLSelectElement
        scelta.setAttribute("aria-label", tx("Lingua"))
        scelta.dentro("option", testo = tx("Come il browser")) { setAttribute("value", "") }
        Lingua.entries.forEach { l -> scelta.dentro("option", testo = l.nome) { setAttribute("value", l.codice) } }
        scelta.value = Lingue.scelta?.codice.orEmpty()
        scelta.allaScelta {
            runCatching {
                if (scelta.value.isEmpty()) localStorage.removeItem("lingua") else localStorage.setItem("lingua", scelta.value)
            }
            // i testi si scelgono all'avvio: si riapre la pagina
            window.location.reload()
        }
    }
}

/** Come sulle app: se piove, prima i tragitti con meno strada a piedi. */
private fun sezionePioggia(): HTMLElement = el("section") {
    appendChild(sezione(tx("Come arrivo")))
    dentro("label", "interruttore rientro") {
        val casella = dentro("input") as HTMLInputElement
        casella.type = "checkbox"
        casella.id = "pioggia"
        casella.checked = OpzioniTragitti.conPioggia
        casella.addEventListener("change", { StatoWeb.impostaPioggia(casella.checked) })
        dentro("span", testo = TestiPioggia.TITOLO)
    }
    dentro("p", "piede", TestiPioggia.SPIEGAZIONE)
}

/** La mappa dal vivo in Home: accesa finche' non la si spegne (serve il ponte: senza, non c'e'). */
private fun sezioneMappa(): HTMLElement = el("section") {
    if (Ponte.indirizzo.isEmpty()) return@el
    appendChild(sezione(TestiMezziVicini.BREVE))
    dentro("label", "interruttore rientro") {
        val casella = dentro("input") as HTMLInputElement
        casella.type = "checkbox"
        casella.id = "mappa-dal-vivo"
        casella.checked = MappaAccesa.si
        casella.addEventListener("change", { MappaAccesa.imposta(casella.checked) })
        dentro("span", testo = TestiMezziVicini.INTERRUTTORE)
    }
    dentro("p", "piede", TestiMezziVicini.SPIEGAZIONE)
}

/** L'abbonamento: nei tragitti non si parla piu' di biglietti. Resta nel browser. */
private fun sezioneAbbonamento(): HTMLElement = el("section") {
    appendChild(sezione(TestiAbbonamento.TITOLO))
    val riga = dentro("div", "riga-modulo rientro")
    val tipo = riga.dentro("select", "seleziona") as HTMLSelectElement
    tipo.id = "abbonamento"
    tipo.setAttribute("aria-label", TestiAbbonamento.TITOLO)
    tipo.dentro("option", testo = TestiAbbonamento.NESSUNO) { setAttribute("value", "") }
    tipiAbbonamento().forEach { t -> tipo.dentro("option", testo = t.nome) { setAttribute("value", t.codice) } }
    val scade = riga.dentro("input") as HTMLInputElement
    scade.type = "date"
    scade.setAttribute("aria-label", TestiAbbonamento.SCADE)
    val stato = dentro("p", "messaggio rientro")
    dentro("p", "rientro") {
        dentro("a", testo = TestiConto.TITOLO) { setAttribute("href", "#/conviene") }
        appendChild(el("br"))
        dentro("a", testo = TestiPunti.DOVE_BIGLIETTI) { setAttribute("href", "#/acqua/biglietti") }
    }
    fun disegna() {
        val a = CodificaAbbonamento.leggi(Memoria.abbonamento)
        tipo.value = a?.tipo.orEmpty()
        scade.style.display = if (a == null) "none" else ""
        scade.value = a?.scade.orEmpty()
        stato.textContent = cartaAbbonamento(a, adessoMs())?.sotto.orEmpty()
    }
    disegna()
    tipo.allaScelta {
        Memoria.impostaAbbonamento(if (tipo.value.isEmpty()) "" else CodificaAbbonamento.scrivi(abbonamentoNuovo(tipo.value, adessoMs())))
        disegna()
    }
    scade.addEventListener("change", {
        CodificaAbbonamento.leggi(Memoria.abbonamento)?.let { a ->
            CodificaAbbonamento.leggi(CodificaAbbonamento.scrivi(a.copy(scade = scade.value)))?.let { Memoria.impostaAbbonamento(CodificaAbbonamento.scrivi(it)) }
            disegna()
        }
    })
}

private fun sezioneInformazioni(): HTMLElement = el("section") {
    appendChild(sezione(tx("Informazioni")))
    listOf(
        tx("Privacy") to "privacy.html",
        tx("Scarica l'app") to "https://github.com/fz1101hub/Palina/releases/tag/ultima",
        tx("Codice sorgente") to "https://github.com/fz1101hub/Palina",
    ).forEach { (testo, indirizzo) ->
        dentro("a", "voce", testo) {
            setAttribute("href", indirizzo)
            if (indirizzo.startsWith("https://")) setAttribute("rel", "noopener")
        }
    }
    // da dove vengono i dati (la licenza di Roma Mobilita' chiede di dirlo), come nelle app
    TestiImpostazioni.schede.last().let { fonti ->
        appendChild(sezione(fonti.titolo))
        dentro("p", "piede", fonti.testo)
    }
    dentro("p", "piede", tx("Palina sul web non ha account: preferite, nomi e promemoria restano nel browser. Per le notifiche il ponte di Palina salva solo giorni, ora e testo dei promemoria."))
}

/**
 * Il modulo per un promemoria nuovo da una fermata: la linea, l'ora e i giorni.
 * [chiudi] lo toglie; dopo il salvataggio si chiede il permesso delle notifiche.
 */
fun moduloPromemoria(fermataId: String, linee: List<VoceLinea>, chiudi: () -> Unit): HTMLElement = el("div", "nota") {
    if (!Notifiche.possibili) {
        dentro("p", testo = tx("I promemoria con le notifiche sono nelle app per Android e iPhone. Sul web servono un browser che le riceva e, su iPhone, Palina aggiunta alla schermata Home."))
        dentro("button", "pulsante secondario", tx("Chiudi")) { setAttribute("type", "button") }.alClic(chiudi)
        return@el
    }
    dentro("p", testo = tx("Ogni settimana, a quest'ora, una notifica con i tempi della linea."))
    val linea = el("select", "seleziona") as HTMLSelectElement
    linea.setAttribute("aria-label", tx("Linea"))
    linee.forEachIndexed { i, l -> linea.dentro("option", testo = l.nome + " → " + l.capolinea) { setAttribute("value", i.toString()) } }
    val ora = el("input") as HTMLInputElement
    ora.type = "time"
    ora.setAttribute("aria-label", tx("Ora"))
    ora.value = testoMinutiDelGiorno(minutiProposti())
    val giorni = Promemoria.FERIALI.toMutableSet()
    dentro("div", "riga-modulo") {
        appendChild(linea)
        appendChild(ora)
    }
    dentro("div", "giorni") {
        setAttribute("role", "group")
        setAttribute("aria-label", tx("Giorni"))
        inizialiGiorni().forEachIndexed { i, iniziale ->
            val g = i + 1
            dentro("label", "giorno") {
                val casella = dentro("input") as HTMLInputElement
                casella.type = "checkbox"
                casella.checked = g in giorni
                casella.setAttribute("aria-label", nomeGiornoSettimana(g))
                casella.addEventListener("change", { if (casella.checked) giorni += g else giorni -= g })
                dentro("span", testo = iniziale)
            }
        }
    }
    dentro("div", "riga-modulo") {
        dentro("button", "pulsante secondario", tx("Annulla")) { setAttribute("type", "button") }.alClic(chiudi)
        dentro("button", "pulsante", tx("Salva")) { setAttribute("type", "button") }.alClic {
            val l = linee.getOrNull(linea.value.toIntOrNull() ?: -1) ?: return@alClic
            val parti = ora.value.split(":").mapNotNull { it.toIntOrNull() }
            if (parti.size < 2 || giorni.isEmpty()) {
                avviso(tx("Scegli l'ora e almeno un giorno."))
                return@alClic
            }
            val p = promemoriaPerLinea(fermataId, l.lineaId, l.capolinea, l.nome, QuandoAvvisare.CINQUE.codice, parti[0] * 60 + parti[1])
                .copy(giorni = giorni.toSet())
            PromemoriaSalvati.salva(conPromemoria(PromemoriaSalvati.elenco, p))
            val permesso = Notifiche.chiediPermesso()
            chiudi()
            ambito.launch {
                val errore = Notifiche.sincronizza(chiedi = true, permesso = permesso)
                avviso(errore ?: tx("Promemoria salvato: lo trovi nelle impostazioni."))
            }
        }
    }
}
