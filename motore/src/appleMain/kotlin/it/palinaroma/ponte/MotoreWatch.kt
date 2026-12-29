package it.palinaroma.ponte

import it.palinaroma.dati.CodificaAbitudini
import it.palinaroma.dati.Orario
import it.palinaroma.dati.ScriviJson
import it.palinaroma.dati.TRENO_IN_CIMA_MS
import it.palinaroma.dati.tx
import it.palinaroma.dati.Punto
import it.palinaroma.dati.SchedaPartenze
import it.palinaroma.dati.StatoCorsa
import it.palinaroma.dati.statoCorsa
import it.palinaroma.dati.adessoMs
import it.palinaroma.dati.testoAggiornato
import it.palinaroma.dati.VistaTreno
import it.palinaroma.dati.VoceTreno
import it.palinaroma.dati.vistaTreno
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/*
 * Apple Watch: come per Wear OS, l'iPhone calcola il tabellone (stesso
 * calcolo, stesso formato JSON) e l'orologio lo mostra. Qui i due lati visti
 * da Swift.
 */

/** Sull'iPhone: le risposte alle richieste dell'Apple Watch, in JSON. */
class MotorePerWatch(private val orario: Orario) {
    /**
     * Il tabellone per l'orologio. [richiesta] e' quella mandata dall'orologio
     * (con le linee seguite), anche vuota.
     */
    suspend fun tabellone(
        preferiti: Set<String>,
        fissate: Set<String>,
        conPosizione: Boolean,
        lat: Double,
        lon: Double,
        richiesta: String,
        nomi: Map<String, String>,
        abitudini: String?,
        conAvvisi: Set<String>,
    ): String = withContext(Dispatchers.Main) {
        val seguite = RichiestaOrologio.leggi(richiesta.encodeToByteArray())
        val posizione = if (conPosizione) Punto(lat, lon) else null
        CodificaOrologio.scrivi(
            calcolaTabelloneOrologio(
                orario, preferiti, fissate, posizione, adessoMs(), seguite, nomi = nomi, abitudini = CodificaAbitudini.leggi(abitudini), conAvvisi = conAvvisi,
            ),
        )
    }

    /** Il tabellone [json] con il treno di ogni giorno e il pulsante per casa. */
    fun conTrenoECasa(json: String, treni: List<VoceTreno>, casa: Boolean): String =
        CodificaOrologio.leggi(json)?.let { CodificaOrologio.scrivi(it.copy(treni = treni, casa = casa)) } ?: json

    /** Le partenze dal capolinea chieste dall'orologio ([richiesta] in JSON). */
    suspend fun partenze(richiesta: String): String = withContext(Dispatchers.Main) {
        val r = RichiestaPartenze.leggi(richiesta)
            ?: return@withContext CodificaPartenzeOrologio.scrivi(PartenzeOrologio("", adessoMs(), schedaConMessaggio(tx("Richiesta non valida."))))
        CodificaPartenzeOrologio.scrivi(calcolaPartenzeOrologio(orario, r))
    }

    /** Le fermate di un treno chiesto dall'orologio ([treno] in JSON). */
    suspend fun corsa(treno: String): String = withContext(Dispatchers.Main) {
        val richiesta = TrenoOrologio.leggi(treno)
            ?: return@withContext CodificaCorsa.scrivi(
                CorsaOrologio("", adessoMs(), tx("Treno"), null, null, emptyList(), null, tx("Richiesta non valida.")),
            )
        CodificaCorsa.scrivi(calcolaCorsaOrologio(orario, richiesta))
    }
}

/** Una riga sull'Apple Watch: linea, capolinea e i prossimi passaggi ("3' · 12' · 25'"). */
data class RigaWatch(
    val linea: String,
    val colore: Long,
    val capolinea: String,
    val passaggi: String,
    val tempoReale: Boolean,
    val avviso: String?,
    val perVoce: String,
    /** Per i treni: la richiesta del primo treno (JSON), per vederne le fermate. */
    val treno: String?,
    /** Per bus, tram e metro: la richiesta delle partenze dal capolinea (JSON), o null. */
    val partenze: String? = null,
)

data class FermataWatch(
    val id: String,
    val nome: String,
    /** "Palina 70078 · 120 m". */
    val sotto: String,
    val preferita: Boolean,
    val righe: List<RigaWatch>,
    /** Il nome dato sull'iPhone ("Lavoro"), vuoto se nessuno. */
    val etichetta: String = "",
)

/** Cosa mostra l'Apple Watch adesso. */
data class StatoWatch(
    val fermate: List<FermataWatch>,
    val nota: String?,
    /** "aggiornato 20 s fa", o null se non c'e' ancora niente. */
    val aggiornato: String?,
    /** I tempi hanno piu' di un minuto: l'iPhone non ha risposto. */
    val vecchio: Boolean,
    /** Il prossimo treno seguito, come chiederne le fermate (JSON) e se parte tra poco (sta in cima). */
    val treno: VistaTreno? = null,
    val trenoRichiesta: String = "",
    val trenoTraPoco: Boolean = false,
    /** Sull'iPhone si e' scelta la casa: c'e' "Portami a casa". */
    val casa: Boolean = false,
)

/** Sull'Apple Watch: l'ultimo tabellone ricevuto dall'iPhone e le righe da disegnare. */
class MotoreWatch {
    private var tabellone: TabelloneOrologio? = null

    /** Quando l'iPhone ha risposto l'ultima volta (anche senza tempi nuovi, perche' era lui senza rete). */
    private var sentitoMs = 0L

    internal fun tabelloneAttuale(): TabelloneOrologio? = tabellone

    /** Il tabellone ricevuto in JSON: vero se e' piu' nuovo di quello che c'era. */
    fun ricevi(json: String): Boolean {
        val nuovo = CodificaOrologio.leggi(json) ?: return false
        val attuale = tabellone
        if (attuale != null && attuale.creato > nuovo.creato) return false
        // l'iPhone era senza rete: meglio i tempi di poco fa (con la loro eta') che niente
        if (nuovo.creato > adessoMs() - 60_000) sentitoMs = nuovo.creato
        if (tabelloneDaTenere(attuale, nuovo, adessoMs()) !== nuovo) return false
        tabellone = nuovo
        return true
    }

    /** Il tabellone di esempio, per le prove sul simulatore. */
    fun esempio() {
        tabellone = tabelloneDiEsempio(adessoMs() / 1000)
    }

    /** Le fermate di un treno ricevute dall'iPhone (JSON), pronte da disegnare. */
    fun corsa(json: String): StatoCorsa? = CodificaCorsa.leggi(json)?.let { statoCorsa(it, adessoMs()) }

    /** Le fermate di un treno di esempio, per le prove sul simulatore. */
    fun esempioCorsa(treno: String): StatoCorsa? =
        TrenoOrologio.leggi(treno)?.let { statoCorsa(corsaDiEsempio(it, adessoMs() / 1000), adessoMs()) }

    /** Le partenze dal capolinea ricevute dall'iPhone (JSON), pronte da disegnare. */
    fun partenze(json: String): SchedaPartenze? = CodificaPartenzeOrologio.leggi(json)?.scheda

    /** Le partenze di esempio, per le prove sul simulatore. */
    fun esempioPartenze(richiesta: String): SchedaPartenze? =
        RichiestaPartenze.leggi(richiesta)?.let { partenzeDiEsempio(it, adessoMs()).scheda }

    /** La stessa richiesta per l'altra direzione o per domani (dalla schermata delle partenze). */
    fun altraRichiestaPartenze(richiesta: String, direzione: Int?, domani: Boolean): String? =
        RichiestaPartenze.leggi(richiesta)?.let { RichiestaPartenze(it.lineaId, direzione ?: it.direzione, domani).testoJson() }

    /** La richiesta da mandare all'iPhone (vuota: nessuna linea seguita, per ora). */
    fun richiesta(): String = RichiestaOrologio.scrivi(emptyList()).decodeToString()

    fun stato(): StatoWatch {
        val t = tabellone ?: return StatoWatch(emptyList(), null, null, vecchio = false)
        val adessoMs = adessoMs()
        val adesso = adessoMs / 1000
        val fermate = t.fermate.map { f ->
            FermataWatch(
                id = f.id,
                nome = f.nome,
                sotto = f.sotto + (f.distanza?.let { " · " + testoDistanza(it) } ?: ""),
                preferita = f.preferita,
                etichetta = f.etichetta,
                righe = f.righe.filter { it.prossimi(adesso).isNotEmpty() }.map { r ->
                    val passaggi = testoPassaggi(r, adesso, 3)
                    RigaWatch(
                        linea = r.linea,
                        colore = r.colore.toLong() and 0xFFFFFFFFL,
                        capolinea = r.capolineaEDettagli,
                        passaggi = passaggi,
                        tempoReale = r.tempoReale,
                        avviso = r.avviso,
                        perVoce = perVoceRigaOrologio(r, adesso),
                        treno = r.prossimi(adesso).firstOrNull()?.let { r.treno(it) }?.testoJson(),
                        partenze = r.richiestaPartenze()?.testoJson(),
                    )
                },
            )
        }
        val treno = t.treni.filter { it.finoA > adessoMs }.minByOrNull { it.parte }
        return StatoWatch(
            treno = vistaTreno(t.treni, adessoMs),
            trenoRichiesta = treno?.let { TrenoOrologio(null, it.fermataId, it.lineaId, it.direzione, it.parte / 1000, null, null).testoJson() }.orEmpty(),
            trenoTraPoco = treno != null && treno.parte - adessoMs < TRENO_IN_CIMA_MS,
            casa = t.casa,
            fermate = fermate,
            nota = t.nota,
            aggiornato = tx("aggiornato {0}", testoAggiornato(t.creato, adessoMs)),
            vecchio = adessoMs - maxOf(t.creato, sentitoMs) > 60_000,
        )
    }
}

/**
 * Le complicazioni e lo Smart Stack dell'Apple Watch: il contenuto del widget
 * Wear OS (stesso calcolo) minuto per minuto per la prossima ora, in JSON, da
 * dare a WidgetKit. Ogni voce: "alle" (ms), "titolo", "righe" (linea, colore,
 * passaggi, tempoReale), "nota", e per le complicazioni piccole "linea" e "tra".
 */
fun MotoreWatch.complicazioni(): String = complicazioniDi(tabelloneAttuale(), adessoMs())

internal fun complicazioniDi(t: TabelloneOrologio?, adessoMs: Long): String {
    val inizio = adessoMs / 60_000 * 60_000
    val voci = (0 until 60).map { i ->
        val alle = inizio + i * 60_000L
        val adesso = alle / 1000
        val c = contenutoWidget(t, adesso, piccolo = false)
        val primo = fermataDelRiquadro(t, adesso)?.primoPassaggio(adesso)
        buildMap<String, Any?> {
            put("alle", alle)
            put("titolo", c.titolo)
            put(
                "righe",
                c.righe.map { r ->
                    mapOf("linea" to r.linea, "colore" to (r.colore.toLong() and 0xFFFFFFFFL), "passaggi" to r.passaggi, "tempoReale" to r.tempoReale)
                },
            )
            put("nota", c.nota)
            if (primo != null) {
                put("linea", primo.first.linea.take(7))
                put("tra", testoMinuti(primo.second, adesso))
                put("inline", tx("{0} tra {1} · {2}", primo.first.linea.take(7), testoMinuti(primo.second, adesso), c.titolo))
                put("colore", primo.first.colore.toLong() and 0xFFFFFFFFL)
            }
        }
    }
    return ScriviJson.testo(mapOf("voci" to voci))
}
