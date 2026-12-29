package it.palinaroma.dati

import kotlinx.coroutines.CancellationException

/*
 * "Ho un volo": a che ora uscire per Fiumicino o Ciampino. Si dice l'ora del decollo e quanto
 * prima si vuole essere in aeroporto; Palina confronta i modi di arrivarci (Leonardo Express,
 * FL1, bus Cotral...) e, se si salva, avvisa all'ora di uscire.
 */

data class Aeroporto(val codice: String, val nome: String, val luogo: Luogo)

/** Il punto davanti alle partenze: dalla stazione di Fiumicino al Terminal 3 sono cinque minuti. */
fun aeroporti(): List<Aeroporto> = listOf(
    Aeroporto("FCO", "Fiumicino", Luogo(tx("Aeroporto di {0}", "Fiumicino"), "", 41.79530, 12.25250, TipoLuogo.LUOGO)),
    Aeroporto("CIA", "Ciampino", Luogo(tx("Aeroporto di {0}", "Ciampino"), "", 41.79980, 12.59340, TipoLuogo.LUOGO)),
)

/** [decollo] in millisecondi; [margine]: minuti in aeroporto prima del decollo; [da]: da dove si parte. */
data class Volo(val aeroporto: String, val decollo: Long, val margine: Int, val da: Luogo) {
    val entro: Long get() = decollo - margine * 60_000L
    val dove: Aeroporto get() = aeroporti().firstOrNull { it.codice == aeroporto } ?: aeroporti().first()
}

/** Per cominciare: domani alle dieci da Fiumicino, partendo da dove si e'. */
fun voloNuovo(adessoMs: Long): Volo = Volo("FCO", secondiARoma(domaniARoma(adessoMs), 10, 0) * 1000, 120, Luogo.posizione())

/** Il giorno di [ms] sul pulsante: "Oggi", "Domani", "29 dicembre". */
fun testoGiorno(ms: Long, adessoMs: Long): String = when (val g = giornoARoma(ms)) {
    giornoARoma(adessoMs) -> tx("Oggi")
    domaniARoma(adessoMs) -> tx("Domani")
    else -> giornoLungo(g)
}

object CodificaVolo {
    fun scrivi(v: Volo?): String =
        if (v == null) "" else ScriviJson.testo(mapOf("aeroporto" to v.aeroporto, "decollo" to v.decollo, "margine" to v.margine, "da" to luogoInJson(v.da)))

    fun leggi(testo: String?): Volo? = runCatching {
        val o = Json.leggi(testo?.takeIf { it.isNotBlank() } ?: return null).comeOggetto()
        Volo(o.testo("aeroporto") ?: return null, o.numero("decollo")?.toLong() ?: return null, o.numero("margine")?.toInt() ?: 120, luogoDaJson(o.oggetto("da") ?: return null) ?: return null)
    }.getOrNull()
}

object TestiVolo {
    val TITOLO: String get() = tx("Ho un volo")
    val SPIEGAZIONE: String get() = tx("Dimmi quando parte l'aereo: ti dico a che ora uscire per l'aeroporto, confrontando treni e bus.")
    val DECOLLO: String get() = tx("Decollo")
    val MARGINE: String get() = tx("In aeroporto")
    val MARGINE_NOTA: String get() = tx("Le compagnie consigliano di solito due ore prima, tre per i voli fuori dall'area Schengen. Controlla la tua.")
    val SALVA: String get() = tx("Avvisami quando uscire")
    val SALVATO: String get() = tx("Ti avviso io. Lo trovi anche in Home.")
    val TOGLI: String get() = tx("Togli il volo")
    val SEZIONE: String get() = tx("Il tuo volo")
}

/** I minuti da scegliere, prima del decollo. */
fun marginiVolo(): List<Int> = listOf(60, 90, 120, 150, 180, 240)

fun testoMargine(minuti: Int): String = when (minuti) {
    60 -> tx("1 ora prima")
    90 -> tx("Un'ora e mezza prima")
    120 -> tx("2 ore prima")
    150 -> tx("2 ore e mezza prima")
    180 -> tx("3 ore prima")
    240 -> tx("4 ore prima")
    else -> tx("{0} min prima", minuti)
}

/** Un modo di arrivare in aeroporto. */
data class ModoVolo(
    /** "Leonardo Express", "Metro B → FL1", "Bus Cotral". */
    val nome: String,
    /** "Esci alle 7:05". */
    val esci: String,
    /** "arrivi alle 8:02 · 57 min · nessun cambio". */
    val testo: String,
    /** "Quello prima esce alle 6:35": se si perde o si vuole stare tranquilli; vuoto se non c'e'. */
    val prima: String,
    val partenza: Long,
    val arrivo: Long,
    val perVoce: String,
)

data class EsitoVolo(val modi: List<ModoVolo>, val messaggio: String?)

/** Il treno diretto Termini-Fiumicino e' il Leonardo Express: nei dati di Trenitalia ha solo un numero ("RV 4584"). */
fun nomeVersoAeroporto(t: Tratto): String {
    val da = normalizza(t.da.nome)
    val a = normalizza(t.a.nome)
    val treno = famigliaMezzo(t.modo) == "RAIL" && t.modo != "HIGHSPEED_RAIL"
    return when {
        treno && "roma termini" in da && "fiumicino aeroporto" in a -> "Leonardo Express"
        // i bus notturni e diurni di Cotral hanno codici che non dicono niente a chi parte
        Rete.daTransitous(t.lineaId) == Rete.COTRAL -> "Cotral"
        else -> t.linea.ifEmpty { t.nomeMezzo }
    }
}

/** Raggruppa i tragitti per modo: di ognuno l'ultimo utile, e quando esce quello prima. Dal piu' comodo da prendere tardi. */
fun modiPerVolo(tragitti: List<Tragitto>, entro: Long, adessoMs: Long, quanti: Int = 5): List<ModoVolo> =
    tragitti.filter { it.arrivo <= entro && it.partenza >= adessoMs - 60_000 && it.mezzi.isNotEmpty() }
        .groupBy { t -> t.mezzi.joinToString(" → ") { nomeVersoAeroporto(it) } }
        .map { (nome, elenco) ->
            val ordinati = elenco.sortedByDescending { it.partenza }
            val t = ordinati.first()
            val prima = ordinati.firstOrNull { it.partenza < t.partenza - 4 * 60_000 }
            val esci = tx("Esci alle {0}", oraARoma(t.partenza))
            val testo = listOf(
                tx("arrivi {0}", oraARoma(t.arrivo)), testoDurata(((t.arrivo - t.partenza) / 1000).toInt()),
                if (t.cambi == 0) tx("nessun cambio") else txn("{0} cambio", "{0} cambi", t.cambi),
            ).joinToString(" · ")
            ModoVolo(
                nome, esci, testo, prima?.let { tx("quello prima: esci alle {0}", oraARoma(it.partenza)) }.orEmpty(), t.partenza, t.arrivo,
                "$nome. $esci, $testo.",
            )
        }
        .sortedByDescending { it.partenza }.take(quanti)

/** Fino a quanti giorni prima si puo' chiedere: oltre l'orario non c'e' ancora. */
private const val GIORNI_VOLO = 21

/** I modi di arrivare in aeroporto in tempo per [v]; [qui]: la posizione, se si parte da li'. */
suspend fun modiVolo(v: Volo, qui: Punto?, orario: Orario?): EsitoVolo {
    val adesso = adessoMs()
    val da = partenzaVolo(v, qui) ?: return EsitoVolo(emptyList(), tx("Non riesco a leggere la tua posizione: attiva la localizzazione e riprova."))
    if (v.entro < adesso) return EsitoVolo(emptyList(), tx("A quest'ora dovresti già essere in aeroporto: controlla l'ora del volo."))
    if (v.decollo - adesso > GIORNI_VOLO * 86_400_000L) return EsitoVolo(emptyList(), tx("È troppo presto: gli orari si conoscono circa tre settimane prima."))
    return try {
        val r = cercaTragitti(da, v.dove.luogo, v.entro, true, orario)
        if (r.errore != null) return EsitoVolo(emptyList(), r.errore)
        // le partenze prima: servono per il confronto e per "quello prima"
        val tutti = if (r.cursorePrima != null && !r.senzaRete) altriTragitti(r, da, v.dove.luogo, v.entro, true, false, orario).tragitti else r.tragitti
        val modi = modiPerVolo(tutti, v.entro, adesso)
        // calcolato nel telefono (Transitous non risponde): i treni di Trenitalia non ci sono, e si dice
        EsitoVolo(modi, if (modi.isEmpty()) tx("Non trovo un modo di arrivare in tempo con i mezzi.") else r.nota)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        EsitoVolo(emptyList(), tx("Non riesco a contattare Transitous. Controlla la connessione e riprova."))
    }
}

private fun partenzaVolo(v: Volo, qui: Punto?): Luogo? =
    if (v.da.tipo == TipoLuogo.POSIZIONE) qui?.let { Luogo(v.da.nome, "", it.lat, it.lon, TipoLuogo.POSIZIONE) } else v.da.takeIf { it.haCoordinate }

const val ID_VOLO = "volo"

/**
 * Quando uscire per il volo salvato, come un appuntamento del calendario (stessa carta, stessa
 * notifica). [prima]: quello calcolato l'ultima volta, che resta senza rete o senza posizione.
 */
suspend fun partenzaPerVolo(orario: Orario?, v: Volo, qui: Punto?, adessoMs: Long, prima: PartenzaAppuntamento?): PartenzaAppuntamento? {
    val chiave = CodificaVolo.scrivi(v)
    val vecchia = prima?.takeIf { it.luogo == chiave }
    if (v.entro < adessoMs) return null
    val da = partenzaVolo(v, qui) ?: return vecchia
    return try {
        val r = cercaTragitti(da, v.dove.luogo, v.entro, true, orario)
        val t = r.tragitti.filter { it.arrivo <= v.entro && it.partenza >= adessoMs - 60_000 }.maxByOrNull { it.partenza } ?: return vecchia
        val nomi = t.mezzi.joinToString(" → ") { nomeVersoAeroporto(it) }
        val esci = tx("Esci alle {0}", oraARoma(t.partenza))
        val titolo = tx("Volo da {0}", v.dove.nome) + " · " + oraARoma(v.decollo)
        val viaggio = nomi + " · " + tx("arrivi {0}", oraARoma(t.arrivo))
        // di solito mezz'ora prima; quello scelto da chi viaggia lo mette [PartenzaAppuntamento.quandoAvvisare]
        val anticipo = OrariNotifiche().volo * 60_000L
        PartenzaAppuntamento(
            id = ID_VOLO, titolo = titolo, esci = esci, viaggio = viaggio, partenza = t.partenza, inizio = v.entro, avvisoAlle = t.partenza - anticipo,
            avvisoTitolo = tx("Volo: esci alle {0}", oraARoma(t.partenza)), avvisoTesto = "$viaggio. " + tx("Decollo alle {0}.", oraARoma(v.decollo)),
            apri = scriviVai(v.dove.luogo, v.entro), perVoce = "$titolo. $esci. $viaggio.", luogo = chiave,
        )
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        vecchia
    }
}

/** La carta del volo in Home, con il giorno: "Domani · Esci alle 7:05". Null se non c'e' o se e' passato. */
fun voloInVista(p: PartenzaAppuntamento?, adessoMs: Long): PartenzaAppuntamento? {
    val x = appuntamentiInVista(listOfNotNull(p), adessoMs).firstOrNull() ?: return null
    if (giornoARoma(x.partenza) == giornoARoma(adessoMs)) return x
    val giorno = testoGiorno(x.partenza, adessoMs)
    return x.copy(esci = giorno + " · " + x.esci, perVoce = "$giorno. " + x.perVoce)
}
