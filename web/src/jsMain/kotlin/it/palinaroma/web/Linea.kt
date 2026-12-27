package it.palinaroma.web

import it.palinaroma.dati.MotoreLinea
import it.palinaroma.dati.Punto
import it.palinaroma.dati.StatoLinea
import it.palinaroma.dati.TestiPartenze
import it.palinaroma.dati.titoloLinea
import it.palinaroma.dati.tx
import it.palinaroma.dati.txn
import kotlinx.browser.document
import kotlinx.browser.window
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/*
 * Una linea: le direzioni, la mappa con il percorso, le fermate e le vetture
 * col GPS (ogni 15 secondi), e l'elenco delle fermate. Come sulle app.
 */

/** "#/linea/64/1" e, da una fermata, "#/linea/64/1/70078". */
fun indirizzoLinea(lineaId: String, direzione: Int, fermataId: String? = null): String =
    "#/linea/" + encodeURIComponent(lineaId) + "/" + direzione + (fermataId?.let { "/" + encodeURIComponent(it) } ?: "")

fun mostraLinea(lineaId: String, direzioneIniziale: Int, fermataId: String?) {
    val motore = MotoreLinea(App.orario, lineaId, direzioneIniziale, null, fermataId)
    val testata = el("header", "testata") {
        appendChild(bottoneIcona(Icone.INDIETRO, tx("Indietro"), "indietro") { indietro() })
    }
    if (!motore.haPercorso()) {
        App.radice.sostituisci(testata, el("p", "nota", tx("Linea non trovata.")))
        return
    }
    document.title = titoloLinea(motore.lineaId, motore.nome) + " · Palina Roma"
    val capo = el("section", "intestazione")
    val direzioni = el("div", "scelte")
    val riquadro = riquadroMappa()
    val sotto = el("p", "messaggio rientro")
    val fermate = el("section")
    // la pagella arriva attraverso il ponte (i file della release un browser non li legge)
    val pagella = if (Ponte.indirizzo.isEmpty()) null else schedaPagella(lineaId, motore.nome)
    App.radice.sostituisci(*listOfNotNull(testata, capo, direzioni, riquadro, sotto, pagella, fermate).toTypedArray())

    var mappa: Mappa? = null
    var stato: StatoLinea? = null

    fun disegnaVetture() {
        val s = stato ?: return
        sotto.textContent = s.testo + (s.senzaGps?.let { " $it" } ?: "")
        mappa?.vetture(
            s.vetture.map { v ->
                val colore = when {
                    v.attesa -> "#F2A900"
                    v.altraDirezione -> "#9E9E9E"
                    else -> coloreCss(motore.colore)
                }
                val titolo = listOfNotNull(
                    v.etichetta.ifEmpty { tx("Vettura") },
                    tx("altra direzione").takeIf { v.altraDirezione },
                    tx("fuori percorso").takeIf { v.fuoriPercorso },
                ).joinToString(" · ")
                SegnoMappa(v.lat, v.lon, colore, if (v.attesa) 11 else 9, titolo, null)
            },
        )
    }

    /** Il percorso della direzione scelta sulla mappa: l'altra tratteggiata, le fermate toccabili. */
    fun disegnaPercorso(m: Mappa) {
        m.pulisci()
        val forma = motore.forma()
        m.linea(motore.formaAltra(), "#9E9E9E", tratteggiata = true, spessore = 4)
        m.linea(forma, coloreCss(motore.colore))
        val elenco = motore.fermate()
        m.segni(
            elenco.map { f ->
                val evidenziata = f.id == fermataId
                SegnoMappa(f.lat, f.lon, if (evidenziata) "#F2A900" else "#FFFFFF", if (evidenziata) 8 else 5, f.nome) {
                    vai(indirizzoFermata(f.id))
                }
            },
        )
        m.inquadra(forma.ifEmpty { elenco.map { Punto(it.lat, it.lon) } })
        disegnaVetture()
    }

    fun disegna() {
        capo.sostituisci(
            el("div", "riga-titolo") {
                appendChild(bollino(motore.nome, motore.colore))
                dentro("h1", testo = titoloLinea(motore.lineaId, motore.nome))
            },
            el("div", "sotto", motore.sottotitolo()),
            // l'orario di tutte le partenze dal capolinea, ora per ora
            el("a", "collegamento", TestiPartenze.DAL_CAPOLINEA) {
                setAttribute("href", indirizzoPartenze(lineaId, motore.direzione))
            },
        )
        direzioni.sostituisci(
            *motore.direzioni().map { d ->
                el("button", "scelta" + if (d.scelta) " attiva" else "", d.testo) {
                    setAttribute("type", "button")
                    setAttribute("aria-pressed", d.scelta.toString())
                    alClic {
                        if (!d.scelta) {
                            motore.scegli(d.direzione)
                            window.history.replaceState(window.history.state, "", indirizzoLinea(lineaId, d.direzione, fermataId))
                            stato = motore.stato()
                            disegna()
                            mappa?.let { disegnaPercorso(it) }
                            sveglia.trySend(Unit)
                        }
                    }
                }
            }.toTypedArray(),
        )
        val elenco = motore.fermate()
        fermate.sostituisci(
            sezione(txn("{0} fermata", "{0} fermate", elenco.size)),
            el("div") {
                setAttribute("role", "list")
                elenco.forEach { f ->
                    dentro("a", "voce fermata-linea" + if (f.id == fermataId) " evidenziata" else "") {
                        setAttribute("role", "listitem")
                        setAttribute("href", indirizzoFermata(f.id))
                        dentro("span", "pallino") { style.borderColor = coloreCss(motore.colore) }
                        dentro("span", "nome", f.nome)
                        dentro("span", "sotto", tx("Palina {0}", f.codice))
                    }
                }
            },
        )
    }

    disegna()

    App.lavoro = ambito.launch {
        if (caricaLeaflet()) {
            val m = Mappa(riquadro)
            mappa = m
            disegnaPercorso(m)
        } else {
            riquadro.textContent = tx("La mappa non si carica: controlla la connessione.")
        }
        while (isActive) {
            stato = runCatching { motore.aggiorna() }.getOrNull() ?: motore.stato()
            disegnaVetture()
            withTimeoutOrNull(15_000) { sveglia.receive() }
        }
    }
    App.allaChiusura = { mappa?.chiudi() }
}

/** Una schermata dentro Palina: "indietro" ci torna; aperta da un link, va in Home. */
fun indietro() {
    if (window.history.state.asDynamic()?.dentro == true) {
        window.history.back()
    } else {
        window.history.replaceState(js("({ dentro: false })"), "", "#/")
        mostra()
    }
}
