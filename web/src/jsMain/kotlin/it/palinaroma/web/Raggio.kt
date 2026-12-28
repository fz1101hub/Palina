package it.palinaroma.web

import it.palinaroma.dati.EsitoRaggio
import it.palinaroma.dati.Luogo
import it.palinaroma.dati.Punto
import it.palinaroma.dati.TestiRaggio
import it.palinaroma.dati.TipoLuogo
import it.palinaroma.dati.adessoMs
import it.palinaroma.dati.finDoveArrivo
import it.palinaroma.dati.tx
import kotlinx.browser.document
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.w3c.dom.HTMLElement

/*
 * "Fin dove arrivo" sul sito, come sulle app: le zone che si raggiungono in 15, 30 e 45 minuti,
 * calcolate nel browser con l'orario programmato (motore, FinDove.kt).
 */

/** Da dove si parte e l'ultimo calcolo: restano passando alla scelta del luogo e tornando. */
object SceltaRaggio {
    var da: Luogo = Luogo.posizione()
    var esito: EsitoRaggio? = null
}

private fun colore(minuti: Int) = when (minuti) { 15 -> "#862633"; 30 -> "#F2A900"; else -> "#E3C27A" }

fun mostraRaggio() {
    document.title = TestiRaggio.TITOLO + " · Palina Roma"
    val partenza = el("div", "luoghi")
    val nota = el("p", "messaggio rientro", TestiRaggio.CALCOLO)
    val riquadro = riquadroMappa()
    val elenco = el("section", "punti")
    App.radice.sostituisci(testata(TestiRaggio.TITOLO), partenza, nota, riquadro, elenco)
    partenza.sostituisci(el("div", "campi") { appendChild(campoLuogo(TestiRaggio.DA, SceltaRaggio.da, tx("Scegli la partenza"), "raggio")) })
    var mappa: Mappa? = null

    fun disegna(e: EsitoRaggio) {
        nota.textContent = e.messaggio ?: TestiRaggio.SPIEGAZIONE
        mappa?.let { m ->
            m.pulisci()
            // la piu' larga sotto
            for (f in e.fasce.asReversed()) for (z in f.parti) m.zona(z.fuori, z.buchi, colore(f.minuti))
            if (e.da.haCoordinate && e.fasce.isNotEmpty()) {
                m.segni(listOf(SegnoMappa(e.da.lat, e.da.lon, "#1A73E8", 8, e.da.nome, null)))
                m.vai(Punto(e.da.lat, e.da.lon), 12)
            }
        }
        val parti = ArrayList<HTMLElement>()
        for (f in e.fasce) parti += el("p", "fascia") {
            dentro("span", "tinta") { setAttribute("style", "background: " + colore(f.minuti)) }
            dentro("span", testo = f.testo)
        }
        for (f in e.fasce) {
            val mete = e.meteDi(f.minuti)
            if (mete.isEmpty()) continue
            parti += sezione(TestiRaggio.METE + " · " + TestiRaggio.entro(f.minuti))
            parti += el("div") {
                for (m in mete) dentro("button", "voce scegli") {
                    setAttribute("type", "button")
                    setAttribute("aria-label", m.nome + ", " + m.testo + ". " + TestiRaggio.TRAGITTO)
                    dentro("span", "nome", m.nome)
                    dentro("span", "sotto", m.testo)
                    alClic {
                        StatoWeb.tragitti.togliSosta()
                        StatoWeb.tragitti.scegliDa(SceltaRaggio.da)
                        StatoWeb.tragitti.scegliA(m.luogo)
                        StatoWeb.tragitti.adesso()
                        vai("#/tragitti")
                    }
                }
            }
        }
        if (e.nota.isNotEmpty()) parti += el("p", "messaggio rientro", e.nota)
        elenco.sostituisci(*parti.toTypedArray())
    }

    App.lavoro = ambito.launch {
        if (caricaLeaflet()) mappa = Mappa(riquadro) else riquadro.textContent = tx("La mappa non si carica: controlla la connessione.")
        // da dove si e': si aspetta la posizione, o perche' non c'e'
        var da = SceltaRaggio.da
        if (da.tipo == TipoLuogo.POSIZIONE) {
            Posizione.avvia()
            while (isActive && Posizione.lat == null) {
                nota.textContent = when {
                    Posizione.negata -> tx("Per partire dalla tua posizione serve il permesso: puoi darlo nelle impostazioni del browser.")
                    Posizione.nonTrovata -> tx("Posizione non disponibile: attiva la localizzazione e riprova.")
                    else -> tx("Cerco dove sei…")
                }
                withTimeoutOrNull(2_000) { sveglia.receive() }
            }
            da = Luogo(da.nome, da.dettaglio, Posizione.lat ?: return@launch, Posizione.lon ?: return@launch, TipoLuogo.POSIZIONE)
        }
        SceltaRaggio.esito?.takeIf { it.ancoraBuono(da, null, adessoMs()) }?.let {
            disegna(it)
            return@launch
        }
        nota.textContent = TestiRaggio.CALCOLO
        // il calcolo tiene occupata la pagina un momento: prima si fa vedere cosa succede
        delay(60)
        val e = finDoveArrivo(App.orario, da, null)
        SceltaRaggio.esito = e
        disegna(e)
    }
    App.allaChiusura = { mappa?.chiudi() }
}
