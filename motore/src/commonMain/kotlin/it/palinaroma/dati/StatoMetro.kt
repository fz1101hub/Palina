package it.palinaroma.dati

/*
 * Lo stato della metro a colpo d'occhio: una schermata e un widget con le quattro
 * metro, la Metromare e la Roma Nord. Le interruzioni e le stazioni chiuse vengono
 * dalle notizie di Roma Mobilita' (Infomobilita.kt), "adesso e' chiusa" e "riparte
 * alle" dall'orario programmato del telefono.
 */

/** Lo stato di una linea: [codice] "regolare", "avviso", "stazione", "ferma", "chiusa", "ignoto". */
data class StatoLineaFerro(
    val lineaId: String,
    /** "Metro A". */
    val nome: String,
    /** "A": per il bollino. */
    val sigla: String,
    val colore: Long,
    val codice: String,
    /** "Regolare", "Interrotta", "Riparte alle 5:30". */
    val stato: String,
    /** Il titolo della notizia, o vuoto. */
    val dettaglio: String,
    val perVoce: String,
    /** Dall'orario programmato: 0 se adesso corre, quando riapre se e' chiusa, null se non si sa. */
    val riapre: Long? = null,
    /** L'ultima partenza da un capolinea prima della prossima chiusura, anche se appena passata (0: non si sa). */
    val chiude: Long = 0L,
) {
    /** Verde, oro, rosso o grigio. */
    val coloreStato: Long
        get() = when (codice) {
            "regolare" -> 0xFF2E7D32
            "avviso", "stazione" -> 0xFFB26A00
            "ferma" -> 0xFFC62828
            else -> 0xFF757575
        }

    /**
     * La stessa linea piu' tardi, senza ricalcolare (il widget): passate le ultime corse e'
     * chiusa; all'ora in cui riapre lo stato non si sa finche' non si rileggono gli avvisi.
     */
    fun alle(ms: Long): StatoLineaFerro = when {
        codice in listOf("regolare", "avviso", "stazione") && chiude > 0 && ms > chiude + ULTIMA_CORSA_MS -> copy(codice = "chiusa", stato = tx("Chiusa adesso"), perVoce = nome + ". " + tx("Chiusa adesso") + ".")
        codice == "chiusa" && riapre != null && riapre in 1..ms -> copy(codice = "ignoto", stato = tx("Non si sa"), perVoce = nome + ". " + tx("Non si sa") + ".")
        else -> this
    }

    /** Chi non distingue i colori legge il segno. */
    val segno: String
        get() = when (codice) {
            "regolare" -> "✓"
            "avviso", "stazione" -> "!"
            "ferma" -> "✕"
            "chiusa" -> "–"
            else -> "?"
        }
}

/** Quanto ci mette l'ultima corsa ad arrivare in fondo. */
private const val ULTIMA_CORSA_MS = 40 * 60_000L

data class StatoFerro(
    val linee: List<StatoLineaFerro>,
    /** "Tutto regolare", "Metro A ferma", "Non riesco a leggere gli avvisi". */
    val riassunto: String,
    val calcolato: Long,
    /** Le notizie di Roma Mobilita' si sono lette. */
    val conNotizie: Boolean,
) {
    /** Per il pulsante della Home: le linee che non vanno come al solito, dalla piu' grave; vuoto se dicono tutte la stessa cosa ([segno]). */
    val inBreve: List<StatoLineaFerro>
        get() = if (linee.map { it.codice }.distinct().size <= 1) emptyList()
        else linee.filter { it.codice != "regolare" }.sortedBy { GRAVITA.indexOf(it.codice) }.take(3)

    val segno: String get() = linee.firstOrNull()?.segno ?: "?"

    private companion object {
        val GRAVITA = listOf("ferma", "stazione", "avviso", "chiusa", "ignoto")
    }
}

object TestiStatoMetro {
    val TITOLO: String get() = tx("Stato della metro")
    /** Nel pulsante della Home. */
    val BREVE: String get() = tx("Metro")
    val FONTE: String get() = tx("Dalle notizie di Roma Mobilità e dall'orario programmato.")
    fun aggiornato(ms: Long): String = tx("Aggiornato alle {0}", oraARoma(ms))
}

/** Le linee della schermata, in ordine, con la sigla e il colore ufficiale (usato se l'orario non lo dice). */
private val LINEE_STATO = listOf(
    Triple("MEA", "A", 0xFFF68B1F),
    Triple("MEB", "B", 0xFF0072BC),
    Triple("MEB1", "B1", 0xFF0072BC),
    Triple("MEC", "C", 0xFF00954C),
    Triple(LineeFerro.METROMARE, "MM", 0xFF00A6D6),
    Triple("F:RVURB", "RN", 0xFF7A5CA8),
)

/** Se la prossima partenza dai capolinea manca piu' di cosi', il servizio e' fermo (la notte, Natale dopo pranzo). */
private const val PAUSA_CHIUSA_S = 50 * 60

private const val TRA_DUE_TRENI_S = 10 * 60

/**
 * Il servizio programmato di una linea: [aperta], le [ultime] corse sono in giro ma non ne partono
 * altre, quando [riapre] (0: non si sa) e quando parte l'ultima corsa prima della chiusura ([chiude], anche appena passata; 0 da chiusa).
 */
data class ServizioProgrammato(val aperta: Boolean, val ultime: Boolean, val riapre: Long, val chiude: Long = 0L)

/** Null se l'orario non conosce la linea. */
fun servizioProgrammato(rete: ReteOraria, lineaId: String, adessoMs: Long): ServizioProgrammato? {
    val schemi = rete.schemi.filter { it.linea.id == lineaId }
    if (schemi.isEmpty()) return null
    val adesso = rete.secondi(adessoMs)
    // tra un treno e l'altro di una ferrovia possono passare minuti senza nessuno in viaggio: non e' chiusa
    val inGiro = schemi.any { s -> s.partenze.any { it <= adesso && s.passaggio(it, s.fermate.size - 1) >= adesso - TRA_DUE_TRENI_S } }
    val prossima = schemi.mapNotNull { s -> s.partenze.firstOrNull { it > adesso } }.minOrNull()
    val riparte = prossima != null && prossima - adesso < if (inGiro) PAUSA_CHIUSA_S else 15 * 60
    // le partenze di fila, fino alla prima pausa lunga
    var ultima = schemi.mapNotNull { s -> s.partenze.lastOrNull { it <= adesso } }.maxOrNull() ?: 0
    if (riparte) {
        ultima = prossima!!
        for (p in schemi.flatMap { s -> s.partenze.filter { it > adesso } }.sorted()) {
            if (p - ultima >= PAUSA_CHIUSA_S) break
            ultima = p
        }
    }
    return ServizioProgrammato(inGiro || riparte, inGiro && !riparte, prossima?.let { rete.istante(it) } ?: 0L, if (riparte || inGiro) rete.istante(ultima) else 0L)
}

/** Le notizie che valgono in questo momento. */
internal fun valideAdesso(notizie: List<NotiziaMobilita>?, adessoMs: Long): List<NotiziaMobilita> {
    val oggi = giornoARoma(adessoMs).toString()
    return ancoraValide(notizie.orEmpty()).filter { n -> !n.annunciata(oggi) && n.comeAvviso()?.attivo(adessoMs / 1000) == true }
}

/** Metro e ferrovie interrotte adesso, come linee da evitare. */
fun lineeFerme(notizie: List<NotiziaMobilita>?, adessoMs: Long): List<LineaEvitata> {
    val valide = valideAdesso(notizie, adessoMs)
    return LINEE_STATO.filter { (id, _, _) -> valide.any { it.stati[id] == StatoServizio.INTERROTTA } }
        .map { (id, _, colore) -> LineaEvitata(nomeLineaPerTe(id, null), if (id in LineeFerro.METRO) "SUBWAY" else "REGIONAL_RAIL", colore, adessoMs) }
}

fun statoFerro(notizie: List<NotiziaMobilita>?, rete: ReteOraria?, adessoMs: Long): StatoFerro {
    val valide = valideAdesso(notizie, adessoMs)
    val linee = LINEE_STATO.map { (id, sigla, colore) ->
        val nome = nomeLineaPerTe(id, null)
        val sue = valide.filter { (it.stati[id] ?: StatoServizio.REGOLARE) != StatoServizio.REGOLARE }
        val ferma = sue.firstOrNull { it.stati[id] == StatoServizio.INTERROTTA }
        val stazione = sue.firstOrNull { it.stati[id] == StatoServizio.STAZIONE_CHIUSA }
        // a Capodanno l'orario di quel giorno puo' non esserci ancora, e quello di una domenica qualunque direbbe il falso
        val presunta = rete != null && id in rete.presunte
        val servizio = rete?.takeIf { !presunta }?.let { servizioProgrammato(it, id, adessoMs) }
        val riapre = servizio?.takeIf { !it.aperta }?.riapre
        val (codice, stato) = when {
            ferma != null -> "ferma" to tx("Servizio interrotto")
            riapre != null -> "chiusa" to when {
                riapre == 0L -> tx("Chiusa adesso")
                giornoARoma(riapre) == giornoARoma(adessoMs) || riapre - adessoMs < 12 * 3600_000L -> tx("Chiusa: riparte alle {0}", oraARoma(riapre))
                else -> tx("Chiusa: riparte {0}", giornoEOra(riapre, adessoMs))
            }
            // senza le partenze programmate (un orario vecchio) si sa almeno quando la metro dorme
            servizio == null && id in LineeFerro.METRO && metroChiusaDiNotte(adessoMs) -> "chiusa" to tx("Chiusa adesso")
            stazione != null -> "stazione" to tx("Stazione chiusa")
            notizie == null || (presunta && sue.isEmpty()) -> "ignoto" to tx("Non si sa")
            sue.isNotEmpty() -> "avviso" to tx("Con avvisi")
            servizio?.ultime == true -> "regolare" to tx("Ultime corse")
            else -> "regolare" to tx("Regolare")
        }
        val notizia = (ferma ?: stazione ?: sue.firstOrNull())?.titolo.orEmpty()
        StatoLineaFerro(id, nome, sigla, colore, codice, stato, notizia, listOf(nome, stato, notizia).filter { it.isNotEmpty() }.joinToString(". ") + ".",
            riapre = servizio?.let { if (it.aperta) 0L else it.riapre.takeIf { r -> r > 0 } }, chiude = servizio?.chiude ?: 0L,
        )
    }
    val ferme = linee.filter { it.codice == "ferma" }
    // la notte (o a Natale) le ferrovie possono correre con la metro chiusa: "attivo" sarebbe strano
    val metro = linee.filter { it.lineaId in LineeFerro.METRO }
    val riaprono = if (metro.all { it.codice == "chiusa" }) metro.mapNotNull { it.riapre?.takeIf { r -> r > 0 } }.minOrNull() else null
    val riassunto = when {
        ferme.isNotEmpty() -> tx("{0}: servizio interrotto", ferme.joinToString(", ") { it.nome })
        notizie == null -> tx("Non riesco a leggere gli avvisi di Roma Mobilità.")
        linee.any { it.codice == "stazione" } -> tx("Qualche stazione è chiusa")
        linee.all { it.codice == "chiusa" } -> tx("Adesso è tutto chiuso")
        riaprono != null -> tx("Metro chiusa fino alle {0}.", oraARoma(riaprono)).removeSuffix(".")
        linee.any { it.codice == "avviso" } -> tx("Il servizio è attivo, con qualche avviso")
        else -> tx("Nessuna interruzione")
    }
    return StatoFerro(linee, riassunto, adessoMs, notizie != null)
}

/** Lo stato adesso. Senza rete restano gli orari programmati, e le interruzioni non si sanno. */
suspend fun statoFerroAdesso(orario: Orario?, adessoMs: Long): StatoFerro {
    val notizie = Infomobilita.inCorso()
    val rete = orario?.caricaReteOraria(giornoDiServizio(adessoMs))
    return statoFerro(notizie, rete, adessoMs)
}

/** Per il widget, che legge l'ultimo stato senza calcolarlo. */
object CodificaStatoFerro {
    fun scrivi(s: StatoFerro): String = ScriviJson.testo(
        mapOf(
            "riassunto" to s.riassunto, "calcolato" to s.calcolato, "notizie" to s.conNotizie,
            "titolo" to TestiStatoMetro.TITOLO, "ora" to oraARoma(s.calcolato),
            "linee" to s.linee.map {
                mapOf(
                    "id" to it.lineaId, "nome" to it.nome, "sigla" to it.sigla, "colore" to it.colore, "codice" to it.codice,
                    "stato" to it.stato, "dettaglio" to it.dettaglio, "voce" to it.perVoce,
                    // per l'iPhone: l'estensione dei widget non ha il motore
                    "segno" to it.segno, "coloreStato" to it.coloreStato,
                    "riapre" to it.riapre, "chiude" to it.chiude,
                )
            },
        ),
    )

    fun leggi(testo: String?): StatoFerro? = runCatching {
        val o = Json.leggi(testo?.takeIf { it.isNotBlank() } ?: return null).comeOggetto()
        StatoFerro(
            o.oggetti("linee").map {
                StatoLineaFerro(
                    it.testo("id").orEmpty(), it.testo("nome").orEmpty(), it.testo("sigla").orEmpty(), it.numero("colore")?.toLong() ?: Colori.PORPORA,
                    it.testo("codice").orEmpty(), it.testo("stato").orEmpty(), it.testo("dettaglio").orEmpty(), it.testo("voce").orEmpty(),
                    it.numero("riapre")?.toLong(), it.numero("chiude")?.toLong() ?: 0L,
                )
            },
            o.testo("riassunto").orEmpty(), o.numero("calcolato")?.toLong() ?: 0L, o.vero("notizie"),
        )
    }.getOrNull()
}
