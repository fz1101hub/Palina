package it.palinaroma.ponte

import it.palinaroma.dati.Json
import it.palinaroma.dati.ScriviJson
import it.palinaroma.dati.comeOggetto
import it.palinaroma.dati.numero
import it.palinaroma.dati.oraARoma
import it.palinaroma.dati.testo
import it.palinaroma.dati.tx
import it.palinaroma.dati.vero

/*
 * Il viaggio al polso: il telefono fa i conti ("Guidami", "Avvisami") e a ogni passo manda
 * all'orologio cosa mostrare; quando c'e' da uscire, scendere o cambiare l'orologio vibra.
 * Lo stesso per Wear OS e Apple Watch.
 */

/** Quello che vede l'orologio. */
data class ViaggioPolso(
    /** "Verso Casa", "64 → Stazione San Pietro". */
    val titolo: String,
    /** Il passo di adesso: "Scendi a Cipro", "64 tra 3 minuti". */
    val passo: String,
    val testo: String,
    /** "arrivi 14:58 · tempo reale". */
    val dettaglio: String,
    val linea: String,
    val colore: Long,
    /** Come in [StatoSegui]: "attesa", "esci", "arrivo", "scegli", "bordo", "scendi". */
    val fase: String,
    /** Il conto alla rovescia (millisecondi, 0: nessuno). */
    val contoMs: Long,
    /** I passi dopo, in breve: "14:45 Metro A verso Battistini". */
    val poi: List<String>,
    val mostraUscito: Boolean,
    val mostraSuccessivo: Boolean,
    val testoSuccessivo: String,
    /** L'ultimo avviso: l'orologio vibra quando [evento] cambia. "sveglia-..." vibra finche' non lo si ferma. */
    val evento: String,
    val eventoTitolo: String,
    val eventoTesto: String,
    val eventoMs: Long,
    val inviatoMs: Long,
) {
    /** Dopo questo tempo senza notizie dal telefono non si sa piu' dove si e'. */
    fun vecchio(adessoMs: Long): Boolean = adessoMs - inviatoMs > VECCHIO_MS

    val daSvegliare: Boolean get() = evento.startsWith("sveglia-")

    companion object {
        private const val VECCHIO_MS = 10 * 60_000L

        /** Un avviso arrivato troppo tardi (l'orologio era lontano) non fa piu' vibrare. */
        const val EVENTO_VALIDO_MS = 3 * 60_000L
    }
}

object TestiPolso {
    val IN_VIAGGIO: String get() = tx("In viaggio")
    val VECCHIO: String get() = tx("Il telefono non risponde: l'ultimo passo potrebbe essere vecchio.")
    val POI: String get() = tx("Poi")
    fun aggiornato(ms: Long): String = tx("dal telefono alle {0}", oraARoma(ms))
}

/** Da mandare all'orologio per lo stato [s]; [evento]: l'ultimo avviso dato (resta lo stesso finche' non ce n'e' uno nuovo). */
fun viaggioPolso(s: StatoSegui, evento: AvvisoOra?, eventoMs: Long, adessoMs: Long): ViaggioPolso = ViaggioPolso(
    titolo = s.titolo, passo = s.titoloScheda, testo = s.testoScheda, dettaglio = s.dettaglio, linea = s.linea, colore = s.colore, fase = s.fase, contoMs = s.contoMs,
    poi = s.viaggio?.let { v -> v.passi.drop(v.adesso + 1).filter { it.stato != "fatto" }.take(4).map { p -> listOf(p.ora, if (p.tipo == "mezzo") p.linea + " " + p.titolo.takeIf { it != p.linea }.orEmpty() else p.titolo).filter { it.isNotBlank() }.joinToString(" ").trim() } }.orEmpty(),
    mostraUscito = s.mostraUscito, mostraSuccessivo = s.mostraSuccessivo, testoSuccessivo = s.testoSuccessivo,
    evento = evento?.let { it.id + "@" + eventoMs }.orEmpty(), eventoTitolo = evento?.titolo.orEmpty(), eventoTesto = evento?.testo.orEmpty(), eventoMs = if (evento == null) 0L else eventoMs, inviatoMs = adessoMs,
)

object CodificaPolso {
    fun scrivi(v: ViaggioPolso?): String = if (v == null) "" else ScriviJson.testo(
        mapOf(
            "titolo" to v.titolo, "passo" to v.passo, "testo" to v.testo, "dettaglio" to v.dettaglio, "linea" to v.linea, "colore" to v.colore, "fase" to v.fase, "conto" to v.contoMs,
            "poi" to v.poi, "uscito" to v.mostraUscito, "successivo" to v.mostraSuccessivo, "testoSuccessivo" to v.testoSuccessivo,
            "evento" to v.evento, "eventoTitolo" to v.eventoTitolo, "eventoTesto" to v.eventoTesto, "eventoMs" to v.eventoMs, "inviato" to v.inviatoMs,
        ),
    )

    /** Fermata la sveglia al polso: lo stesso passo, senza l'avviso (Swift non ha "copy"). */
    fun senzaEvento(v: ViaggioPolso): ViaggioPolso = v.copy(evento = "", eventoTitolo = "", eventoTesto = "")

    fun leggi(json: String?): ViaggioPolso? {
        if (json.isNullOrBlank()) return null
        return runCatching {
            val o = Json.leggi(json).comeOggetto()
            fun t(k: String) = o.testo(k).orEmpty()
            fun n(k: String) = o.numero(k)?.toLong() ?: 0L
            ViaggioPolso(
                t("titolo"), o.testo("passo") ?: return null, t("testo"), t("dettaglio"), t("linea"), n("colore"), t("fase"), n("conto"),
                (o["poi"] as? List<*>).orEmpty().filterIsInstance<String>(), o.vero("uscito"), o.vero("successivo"), t("testoSuccessivo"),
                t("evento"), t("eventoTitolo"), t("eventoTesto"), n("eventoMs"), n("inviato"),
            )
        }.getOrNull()
    }
}

/**
 * Cosa mandare e quando: il telefono chiama [aggiorna] a ogni giro; il testo cambia quando cambia
 * quello che si vede o c'e' un avviso nuovo, e comunque ogni due minuti (per dire "sono ancora qui").
 */
class SpedizionePolso {
    private var evento: AvvisoOra? = null
    private var eventoMs = 0L
    private var ultimo = ""
    private var ultimoMs = 0L

    /**
     * Che non c'e' (piu') nessun viaggio e' gia' stato detto. All'inizio non si sa: l'app puo' essere stata
     * chiusa a viaggio in corso, e l'orologio mostrerebbe ancora quello.
     */
    private var finitoDetto = false

    /** Il JSON da mandare, o null se all'orologio non serve niente di nuovo. */
    fun aggiorna(s: StatoSegui?, avvisi: List<AvvisoOra>, adessoMs: Long): String? {
        avvisi.lastOrNull()?.let {
            evento = it
            eventoMs = adessoMs
        }
        if (s == null) {
            val daDire = !finitoDetto
            finitoDetto = true
            evento = null
            ultimo = ""
            return if (daDire) "" else null
        }
        finitoDetto = false
        val visibile = listOf(s.titolo, s.titoloScheda, s.testoScheda, s.dettaglio, s.fase, evento?.id, eventoMs).joinToString("|")
        if (visibile == ultimo && adessoMs - ultimoMs < 2 * 60_000) return null
        ultimo = visibile
        ultimoMs = adessoMs
        return CodificaPolso.scrivi(viaggioPolso(s, evento, eventoMs, adessoMs))
    }

    /** "Sono sveglio": l'orologio smette di vibrare. */
    fun sveglio(s: StatoSegui?, adessoMs: Long): String? {
        if (evento?.id?.startsWith("sveglia-") != true) return null
        evento = null
        return aggiorna(s, emptyList(), adessoMs)
    }
}

/** Un viaggio finto, per le prove sugli orologi simulati: a bordo della Metro A, o (con [sveglia]) quando c'e' da svegliarsi. */
fun viaggioPolsoDiEsempio(adessoMs: Long, sveglia: Boolean): ViaggioPolso = ViaggioPolso(
    titolo = tx("Verso {0}", "Casa"), passo = if (sveglia) tx("Scendi alla prossima") else tx("Scendi a {0}", "Cipro"), testo = "Cipro · " + tx("alle {0}", oraARoma(adessoMs + 5 * 60_000 + 20_000)),
    dettaglio = tx("arrivi {0}", oraARoma(adessoMs + 14 * 60_000)) + " · " + tx("tempo reale"), linea = "Metro A", colore = 0xFFF26A21, fase = if (sveglia) "scendi" else "bordo", contoMs = adessoMs + 5 * 60_000 + 20_000,
    poi = listOf(oraARoma(adessoMs + 9 * 60_000) + " 490 " + tx("verso {0}", "Cornelia"), tx("A piedi fino a {0}", "Casa")), mostraUscito = false, mostraSuccessivo = true, testoSuccessivo = TestiViaggio.PERSO,
    evento = if (sveglia) "sveglia-prova@$adessoMs" else "", eventoTitolo = if (sveglia) tx("Svegliati: scendi a {0}", "Cipro") else "", eventoTesto = "", eventoMs = if (sveglia) adessoMs else 0, inviatoMs = adessoMs,
)
