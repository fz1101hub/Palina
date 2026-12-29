package it.palinaroma.web

import it.palinaroma.dati.MotoreFermata
import it.palinaroma.dati.RigaArrivo
import it.palinaroma.dati.TabelloneFermata
import it.palinaroma.dati.adessoMs
import it.palinaroma.dati.tx
import kotlinx.browser.document
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.w3c.dom.HTMLElement
import org.w3c.dom.HTMLInputElement

/*
 * Una fermata: il tabellone (in cima le linee fissate con la puntina), il
 * cuore per le preferite, il nome ("Casa", "Lavoro") e le linee che ci passano.
 */

fun mostraFermata(fermataId: String) {
    val motore = MotoreFermata(App.orario, fermataId)
    motore.impostaFissate(Memoria.fissate)
    val voce = motore.intestazione()
    // per "Di solito a quest'ora" in Home: l'apertura resta nel browser
    if (voce != null) Memoria.registraApertura(fermataId)
    val azioni = el("div", "azioni")
    val testata = el("header", "testata") {
        appendChild(bottoneIcona(Icone.INDIETRO, tx("Indietro"), "indietro") { indietro() })
        appendChild(azioni)
    }
    if (voce == null) {
        App.radice.sostituisci(testata, el("p", "nota", tx("Fermata non trovata.")))
        return
    }
    document.title = voce.nome + " · Palina Roma"
    val capo = el("section", "intestazione")
    val modulo = el("div", "rinomina")
    val tempi = el("div", "tabellone")
    val piede = el("div", "piede")
    val linee = el("section") {
        val elenco = motore.linee()
        if (elenco.isNotEmpty()) {
            appendChild(sezione(tx("Linee")))
            elenco.forEach { l ->
                dentro("a", "voce linea") {
                    setAttribute("href", indirizzoLinea(l.lineaId, l.direzione, fermataId))
                    setAttribute("aria-label", tx("Linea {0} verso {1}", l.nome, l.capolinea))
                    appendChild(bollino(l.nome, l.colore))
                    dentro("span", testo = "→ " + l.capolinea)
                }
            }
        }
    }
    App.radice.sostituisci(testata, capo, modulo, tempi, piede, linee)

    var tabellone: TabelloneFermata? = null
    var caricando = true

    fun disegnaCapo() {
        val nome = Memoria.nome(fermataId)
        capo.sostituisci(
            *listOfNotNull(
                nome?.let { el("div", "etichetta", it.uppercase()) },
                el("h1", testo = voce.nome),
                el("div", "sotto", voce.sotto),
            ).toTypedArray(),
        )
        val preferita = Memoria.ePreferita(fermataId)
        azioni.sostituisci(
            *listOfNotNull(
                // un promemoria ogni settimana per una linea di questa fermata (con il ponte)
                if (Notifiche.possibili) {
                    bottoneIcona(Icone.CAMPANA, tx("Promemoria…")) {
                        modulo.sostituisci(moduloPromemoria(fermataId, motore.linee()) { modulo.sostituisci() })
                    }
                } else {
                    null
                },
                // una preferita si puo' chiamare "Casa", "Lavoro": la vedi in Home
                if (preferita) bottoneIcona(Icone.MATITA, tx("Dai un nome alla fermata")) { apriRinomina() } else null,
                bottoneIcona(
                    if (preferita) Icone.CUORE_PIENO else Icone.CUORE,
                    if (preferita) tx("Togli dai preferiti") else tx("Aggiungi ai preferiti"),
                ) {
                    Memoria.alternaPreferita(fermataId)
                    if (!Memoria.ePreferita(fermataId)) modulo.sostituisci()
                    disegnaCapo()
                },
            ).toTypedArray(),
        )
    }

    fun fissa(riga: RigaArrivo) {
        Memoria.alternaFissata(motore.chiaveDaFissare(riga.lineaId))
        motore.impostaFissate(Memoria.fissate)
        tabellone = motore.tabellone()
        disegnaTempi(fermataId, tempi, piede, tabellone, caricando, ::fissa)
    }

    disegnaCapo()
    disegnaTempi(fermataId, tempi, piede, null, true, ::fissa)

    App.lavoro = ambito.launch {
        var ultimaRichiesta = 0.0
        while (isActive) {
            val adesso = adessoMs().toDouble()
            val nascosta = document.asDynamic().hidden == true
            if (!nascosta && adesso - ultimaRichiesta >= 30_000) {
                ultimaRichiesta = adesso
                tabellone = runCatching { motore.aggiorna() }.getOrNull() ?: motore.tabellone()
                caricando = false
            } else if (!caricando) {
                tabellone = motore.tabellone()
            }
            disegnaTempi(fermataId, tempi, piede, tabellone, caricando, ::fissa)
            withTimeoutOrNull(5_000) { sveglia.receive() }
        }
    }

    // il nome della fermata, scritto sotto l'intestazione
    fun salva(campo: HTMLInputElement) {
        Memoria.rinomina(fermataId, campo.value)
        modulo.sostituisci()
        disegnaCapo()
    }
    apriRinominaFermata = {
        val campo = el("input") as HTMLInputElement
        campo.value = Memoria.nome(fermataId) ?: ""
        campo.placeholder = tx("Nome")
        campo.maxLength = 24
        campo.setAttribute("aria-label", tx("Dai un nome alla fermata"))
        campo.addEventListener("keydown", { e ->
            if (e.asDynamic().key == "Enter") salva(campo)
            if (e.asDynamic().key == "Escape") modulo.sostituisci()
        })
        modulo.sostituisci(
            el("div", "nota") {
                dentro("p", testo = tx("Per esempio «Casa» o «Lavoro»: lo vedi in Home e nei widget. Lascia vuoto per toglierlo."))
                dentro("div", "riga-modulo") {
                    appendChild(campo)
                    dentro("button", "pulsante secondario", tx("Annulla")) { setAttribute("type", "button") }.alClic { modulo.sostituisci() }
                    dentro("button", "pulsante", tx("Salva")) { setAttribute("type", "button") }.alClic { salva(campo) }
                }
            },
        )
        campo.focus()
    }
}

/** Apre il campo per il nome della fermata aperta. */
private var apriRinominaFermata: () -> Unit = {}

private fun apriRinomina() = apriRinominaFermata()


/** Il tabellone: le linee fissate, poi le altre; sotto il suggerimento e quando si e' aggiornato. */
private fun disegnaTempi(
    fermataId: String,
    tempi: HTMLElement,
    piede: HTMLElement,
    t: TabelloneFermata?,
    caricando: Boolean,
    fissa: (RigaArrivo) -> Unit,
) {
    val parti = ArrayList<HTMLElement>()
    t?.avviso?.let { parti += el("p", "messaggio oro", it) }
    if (t != null && t.conFissate) {
        parti += el("div", "etichetta", tx("Le tue linee"))
        parti += el("div") {
            setAttribute("role", "list")
            t.fissate.forEach { appendChild(rigaTabellone(it, fissa, indirizzoLinea(it.lineaId, it.direzione, it.fermataLinea.ifEmpty { fermataId }))) }
        }
        t.fissateSenzaPassaggi.forEach { nome ->
            parti += el("p", "messaggio", tx("{0} · non passa nei prossimi 90 minuti", nome))
        }
        parti += el("div", "etichetta altre", tx("Altre linee"))
    } else {
        parti += el("div", "etichetta", tx("Prossimi passaggi"))
    }
    when {
        t != null && t.altre.isNotEmpty() -> parti += el("div") {
            setAttribute("role", "list")
            t.altre.forEach { appendChild(rigaTabellone(it, fissa, indirizzoLinea(it.lineaId, it.direzione, it.fermataLinea.ifEmpty { fermataId }))) }
        }
        caricando -> parti += el("p", "messaggio", tx("Leggo i tempi…"))
        t?.fissate.isNullOrEmpty() -> parti += el("p", "messaggio", t?.vuoto ?: tx("Nessun passaggio nei prossimi 90 minuti."))
    }
    tempi.aggiorna(*parti.toTypedArray())
    piede.aggiorna(*listOfNotNull(t?.suggerimento, t?.aggiornato).map { el("div", testo = it) }.toTypedArray())
}
