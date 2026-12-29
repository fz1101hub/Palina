package it.palinaroma.dati

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.datetime.number

/*
 * I tragitti con Transitous, uguali su Android e iPhone: la ricerca (con i
 * suoi errori), le carte dei risultati e il dettaglio di un tragitto.
 */

/** L'esito di una ricerca di tragitti: i tragitti trovati, o perche' non ce ne sono. */
data class EsitoRicercaTragitti(
    val tragitti: List<Tragitto>,
    val soloAPiedi: Tragitto?,
    val cursorePrima: String?,
    val cursoreDopo: String?,
    val calcolatoAlle: Long,
    /** Il messaggio da mostrare se la ricerca non e' riuscita (allora [tragitti] e' vuoto). */
    val errore: String?,
    /** Le linee e le fermate evitate che questa ricerca avrebbe usato: senza di loro i risultati sono diversi. */
    val evitateUsate: List<LineaEvitata> = emptyList(),
    /** Calcolati nel telefono perche' Transitous non risponde (vedi TragittiLocali.kt): da dire sopra i risultati. */
    val nota: String? = null,
    /** All'ora del viaggio piove: i tragitti con meno strada a piedi vengono per primi. */
    val piove: Boolean = false,
) {
    val senzaRete: Boolean get() = nota != null
}

private fun conErrore(messaggio: String) = EsitoRicercaTragitti(emptyList(), null, null, null, adessoMs(), messaggio)

/**
 * Cerca i tragitti da [partenza] ad [arrivo] (con le coordinate gia' lette:
 * [partenza] null vuol dire che la posizione non c'e'). [istante] null =
 * adesso; [arrivaEntro] = l'istante e' l'arrivo.
 */
/**
 * [orario]: per le alternative alle linee evitate con altre linee dello stesso tipo (vedi
 * AlternativeLinee.kt). [evitateInPiu]: solo per questa ricerca, oltre a quelle scelte (il piano B).
 */
suspend fun cercaTragitti(
    partenza: Luogo?,
    arrivo: Luogo?,
    istante: Long?,
    arrivaEntro: Boolean,
    orario: Orario? = null,
    evitateInPiu: List<LineaEvitata> = emptyList(),
): EsitoRicercaTragitti {
    if (partenza == null || arrivo == null || !partenza.haCoordinate || !arrivo.haCoordinate) {
        return conErrore(tx("Non riesco a leggere la tua posizione: attiva la localizzazione e riprova."))
    }
    if (distanzaMetri(partenza.lat, partenza.lon, arrivo.lat, arrivo.lon) < 40) {
        return conErrore(tx("Partenza e arrivo sono nello stesso punto."))
    }
    val evitate = (lineeEvitateAttive(OpzioniTragitti.lineeEvitate, adessoMs()) + evitateInPiu).distinctBy { it.chiave }
    // Transitous non risponde: i tragitti con l'orario del telefono; se non si puo', l'errore
    suspend fun nelTelefono(errore: String): EsitoRicercaTragitti = try {
        orario?.let { tragittiSenzaRete(it, partenza, arrivo, istante, arrivaEntro, evitate) } ?: conErrore(errore)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        conErrore(errore)
    }
    return try {
        if (evitate.isEmpty()) {
            val r = Transitous.tragitti(partenza, arrivo, istante, arrivaEntro, null)
            EsitoRicercaTragitti(conLineeFL(r.tragitti).distinctBy { it.chiave }, r.soloAPiedi, r.cursorePrima, r.cursoreDopo, adessoMs(), null)
        } else {
            cercaSenzaLinee(partenza, arrivo, istante, arrivaEntro, evitate, orario)
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: ErroreTransitous) {
        nelTelefono(e.message ?: tx("Transitous non ha risposto."))
    } catch (_: Exception) {
        nelTelefono(tx("Non riesco a contattare Transitous. Controlla la connessione e riprova."))
    }
}

/**
 * Con linee o fermate da evitare, piu' ricerche che si uniscono (senza i tragitti che
 * usano le linee evitate o fanno salire, scendere o cambiare alle fermate evitate):
 *  - quella normale, con piu' risultati del solito;
 *  - per ogni tipo di mezzo evitato, una senza quel tipo di mezzo (la Metro A chiusa:
 *    gli autobus), che trova le alternative piu' lente;
 *  - una o due "via" una fermata di un'altra linea dello stesso tipo che fa lo stesso
 *    pezzo di strada (il 64 evitato: il 40 o l'H), scelta con l'orario di Palina;
 *  - una o due "via" la fermata accanto a quella evitata, scendendo li' (Barberini
 *    chiusa: scendere a Repubblica o a Spagna).
 * Le ricerche in piu' si fanno solo se la prima usa davvero qualcosa di evitato; se non
 * riescono restano i risultati della prima.
 */
private suspend fun cercaSenzaLinee(
    partenza: Luogo,
    arrivo: Luogo,
    istante: Long?,
    arrivaEntro: Boolean,
    evitate: List<LineaEvitata>,
    orario: Orario?,
    cursore: String? = null,
): EsitoRicercaTragitti = coroutineScope {
    // piu' risultati del solito: alcuni si tolgono, e tra gli altri ci sono le alternative con lo stesso tipo di mezzo
    val r = Transitous.tragitti(partenza, arrivo, istante, arrivaEntro, cursore, quanti = 10)
    // "FL1" e non "R": per evitare una FL sola
    val principali = conLineeFL(r.tragitti)
    val usate = evitate.filter { e -> principali.any { usaLineeEvitate(it, listOf(e)) } }
    val linee = usate.filter { !it.eFermata }
    // le altre pagine ("Partenze successive"): le ricerche in piu' partono dalla prima partenza di questa pagina
    val quando = if (cursore == null) istante else r.tragitti.minOfOrNull { it.partenza } ?: istante
    val entro = arrivaEntro && cursore == null
    val altre = modiDaEvitare(linee).map { modo ->
        async {
            try {
                modiSenza(modo)?.let { Transitous.tragitti(partenza, arrivo, quando, entro, null, it) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Transitous non conosce un nome nuovo (400): con quelli di sempre. Con un altro errore non si insiste
                if ((e as? ErroreTransitous)?.codice != 400) null
                else senzaErroriDiRete { modiSenza(modo, sicuri = true)?.let { Transitous.tragitti(partenza, arrivo, quando, entro, null, it) } }
            }
        }
    }
    // dove i tragitti trovati usano la linea evitata, le altre linee che fanno quel pezzo
    val vie = if (orario == null || linee.isEmpty()) {
        emptyList()
    } else {
        withContext(dispatcherDati) {
            runCatching { fermateVia(orario.comeRete(), pezziEvitati(principali, linee), linee) }.getOrDefault(emptyList())
        }
    }
    val passando = vie.map { v ->
        async { senzaErroriDiRete { Transitous.tragitti(partenza, arrivo, quando, entro, null, via = fermataTransitous(v.fermataId)) } }
    }
    // dove i tragitti trovati salgono o scendono a una fermata evitata, la fermata accanto (scendendo li')
    val accanto = fermateAccanto(principali, evitate).map { id ->
        async { senzaErroriDiRete { Transitous.tragitti(partenza, arrivo, quando, entro, null, via = id, sostaVia = 1) } }
    }
    val trovati = (altre + passando + accanto).awaitAll().filterNotNull()
    EsitoRicercaTragitti(
        uniscTragittiSenzaLinee(listOf(principali) + trovati.map { conLineeFL(nellaFinestra(r.tragitti, it.tragitti, entro)) }, evitate),
        r.soloAPiedi,
        r.cursorePrima,
        r.cursoreDopo,
        adessoMs(),
        null,
        usate,
    )
}

/** Quanto prima e dopo le partenze (o gli arrivi) della ricerca principale si tengono quelle delle ricerche in piu'. */
private const val FINESTRA_ALTRE_MS = 20 * 60_000L

/**
 * Le partenze di una ricerca in piu' ([altri]) nella stessa fascia oraria della ricerca
 * principale ([principali]), al massimo [quante]: con una fermata "via" Transitous puo'
 * dare decine di partenze per ore, che riempirebbero l'elenco. Con "arriva entro"
 * ([perArrivo]) conta l'arrivo: un'alternativa piu' lenta parte prima, ma arriva in tempo.
 */
fun nellaFinestra(principali: List<Tragitto>, altri: List<Tragitto>, perArrivo: Boolean = false, quante: Int = 6): List<Tragitto> {
    if (perArrivo) {
        val perOra = altri.sortedBy { it.arrivo }
        if (principali.isEmpty()) return perOra.takeLast(quante)
        val da = principali.minOf { it.arrivo } - FINESTRA_ALTRE_MS
        val a = principali.maxOf { it.arrivo } + FINESTRA_ALTRE_MS
        return perOra.filter { it.arrivo in da..a }.takeLast(quante)
    }
    val ordinati = altri.sortedBy { it.partenza }
    if (principali.isEmpty()) return ordinati.take(quante)
    val da = principali.minOf { it.partenza } - FINESTRA_ALTRE_MS
    val a = principali.maxOf { it.partenza } + FINESTRA_ALTRE_MS
    return ordinati.filter { it.partenza in da..a }.take(quante)
}

private suspend fun <T> senzaErroriDiRete(blocco: suspend () -> T?): T? = try {
    blocco()
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    null
}

/** Le partenze precedenti o successive, unite a quelle gia' trovate (senza rete restano quelle). */
suspend fun altriTragitti(
    attuale: EsitoRicercaTragitti,
    partenza: Luogo,
    arrivo: Luogo,
    istante: Long?,
    arrivaEntro: Boolean,
    dopo: Boolean,
    orario: Orario? = null,
): EsitoRicercaTragitti {
    val cursore = (if (dopo) attuale.cursoreDopo else attuale.cursorePrima) ?: return attuale
    return try {
        val evitate = lineeEvitateAttive(OpzioniTragitti.lineeEvitate, adessoMs())
        if (cursore.startsWith(CURSORE_LOCALE)) {
            val da = cursore.removePrefix(CURSORE_LOCALE).toLongOrNull() ?: return attuale
            val altri = orario?.let { tragittiSenzaRete(it, partenza, arrivo, da, false, evitate) } ?: return attuale.copy(cursoreDopo = null)
            return attuale.copy(
                tragitti = (attuale.tragitti + altri.tragitti).distinctBy { it.chiave }.sortedBy { it.partenza },
                cursoreDopo = altri.cursoreDopo,
            )
        }
        // con linee evitate anche nelle altre pagine servono le alternative, se no potrebbe non comparire niente
        val r = if (evitate.isEmpty()) {
            val t = Transitous.tragitti(partenza, arrivo, istante, arrivaEntro, cursore)
            EsitoRicercaTragitti(conLineeFL(t.tragitti), t.soloAPiedi, t.cursorePrima, t.cursoreDopo, adessoMs(), null)
        } else {
            cercaSenzaLinee(partenza, arrivo, istante, arrivaEntro, evitate, orario, cursore)
        }
        val nuovi = r.tragitti
        val uniti = (if (dopo) attuale.tragitti + nuovi else nuovi + attuale.tragitti)
            .filter { !usaLineeEvitate(it, evitate) }
            .distinctBy { it.chiave }
            .sortedBy { it.partenza }
        attuale.copy(
            tragitti = uniti,
            cursorePrima = if (dopo) attuale.cursorePrima else r.cursorePrima,
            cursoreDopo = if (dopo) r.cursoreDopo else attuale.cursoreDopo,
        )
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        attuale
    }
}

/** Una fermata dell'app come luogo di partenza o arrivo. */
fun luogoDaFermata(f: Fermata): Luogo = Luogo(f.nome, tx("Palina {0}", f.codice), f.lat, f.lon, TipoLuogo.FERMATA)

/** I luoghi recenti (dal piu' nuovo), con [luogo] in cima: al massimo 8. La posizione non si ricorda. */
fun ricordaLuogo(recenti: List<Luogo>, luogo: Luogo): List<Luogo> {
    if (luogo.tipo == TipoLuogo.POSIZIONE || !luogo.haCoordinate) return recenti
    return (listOf(luogo) + recenti.filter { it.nome != luogo.nome || it.dettaglio != luogo.dettaglio }).take(8)
}

/** "parti alle 19:12", "domani 7:30", "3/12 8:00": il giorno solo se non e' oggi. */
fun giornoEOra(istante: Long, adesso: Long = adessoMs()): String {
    val giorno = giornoARoma(istante)
    val oggi = giornoARoma(adesso)
    val domani = domaniARoma(adesso)
    val prefisso = when (giorno) {
        oggi -> ""
        domani -> return tx("domani {0}", oraARoma(istante))
        else -> "${giorno.day}/${giorno.month.number} "
    }
    return prefisso + oraARoma(istante)
}

// --- le carte dei risultati

/** Un pezzo della sequenza [a piedi 5] › [714] › [Metro B]. */
data class PezzoTragitto(
    val aPiedi: Boolean,
    /** I minuti a piedi ("5") o il nome della linea. */
    val testo: String,
    val colore: Long,
)

/** Una carta nell'elenco dei tragitti. */
data class CartaTragitto(
    /** "19:12 – 19:45". */
    val orari: String,
    /** "33 min". */
    val durata: String,
    val pezzi: List<PezzoTragitto>,
    /** "Bus 714 tra 4 min da Piazza Venezia", o null se e' tutto a piedi. */
    val primoMezzo: String?,
    /** "1 cambio · 6 min a piedi". */
    val cambiEPiedi: String,
    val soppressa: Boolean,
    val tempoReale: Boolean,
    val perVoce: String,
    /** "parti tra 4 min", "parti ora", o null. */
    val partiTra: String? = null,
    /** "64: ultima corsa", "Metro B: penultima corsa", o null. */
    val ultimaCorsa: String? = null,
    /** "Monopattino Bird a 60 m: 4 min invece di 12 a piedi", o null. */
    val condivisione: String? = null,
    /** "Sosta a Farmacia: 10:12 – 10:30", o null. */
    val sosta: String? = null,
    /** "Cambio stretto a Termini: 3 min", o null (vedi CambiSicuri.kt). */
    val cambio: String? = null,
    /** Quel cambio riesce meno di sette volte su dieci. */
    val cambioARischio: Boolean = false,
)

/** Il colore di un tratto: quello della linea, se Transitous lo da', o porpora. */
fun coloreTratto(t: Tratto): Long = t.colore?.let { it.toLong() and 0xFFFFFFFFL } ?: Colori.PORPORA

fun cartaTragitto(
    t: Tragitto,
    adessoMs: Long,
    ultime: Map<String, String> = emptyMap(),
    condivisione: Map<String, String> = emptyMap(),
    cambi: Map<String, List<CambioTragitto>> = emptyMap(),
): CartaTragitto {
    val stretto = peggiore(cambi[t.chiave])
    val primo = t.mezzi.firstOrNull()
    val testoPrimo = primo?.let {
        val tra = ((it.partenza - adessoMs) / 60_000).toInt()
        // "Metro B", non "Metro Metro B"
        val mezzo = if (it.linea.startsWith(it.nomeMezzo, ignoreCase = true)) "" else it.nomeMezzo
        when {
            tra in 0..59 && tra < 1 -> tx("{0} {1} in partenza da {2}", mezzo, it.linea, it.da.nome)
            tra in 0..59 -> tx("{0} {1} tra {2} min da {3}", mezzo, it.linea, tra, it.da.nome)
            else -> tx("{0} {1} alle {2} da {3}", mezzo, it.linea, oraARoma(it.partenza), it.da.nome)
        }.trim().replace("  ", " ")
    }
    val quanti = when (t.cambi) {
        0 -> tx("Nessun cambio")
        else -> txn("{0} cambio", "{0} cambi", t.cambi)
    }
    val orari = "${oraARoma(t.partenza)} – ${oraARoma(t.arrivo)}"
    return CartaTragitto(
        orari = orari,
        durata = testoDurata(t.durata),
        pezzi = t.tratti.map {
            if (it.aPiedi) PezzoTragitto(true, "${(it.durata + 59) / 60}", Colori.PORPORA)
            else PezzoTragitto(false, it.linea.ifEmpty { it.nomeMezzo }, coloreTratto(it))
        },
        primoMezzo = testoPrimo,
        cambiEPiedi = quanti + " · " + tx("{0} min a piedi", t.minutiAPiedi),
        soppressa = t.mezzi.any { it.cancellato },
        tempoReale = t.mezzi.any { it.tempoReale },
        perVoce = tx("Dalle {0} alle {1}, {2}.", oraARoma(t.partenza), oraARoma(t.arrivo), testoDurata(t.durata)) + " " +
            (testoPartiTra(t, adessoMs)?.let { "$it. " } ?: "") +
            (testoPrimo?.let { "$it. " } ?: "") + txn("{1}, {0} minuto a piedi.", "{1}, {0} minuti a piedi.", t.minutiAPiedi, quanti) +
            (if (t.mezzi.any { it.cancellato }) " " + tx("Corsa soppressa.") else "") +
            (ultime[t.chiave]?.let { " $it." } ?: "") + (t.sosta?.let { " " + testoSosta(it) + "." } ?: "") +
            (stretto?.let { " " + it.breve + "." } ?: ""),
        partiTra = testoPartiTra(t, adessoMs),
        ultimaCorsa = ultime[t.chiave],
        condivisione = condivisione[t.chiave],
        sosta = t.sosta?.let { testoSosta(it) },
        cambio = stretto?.breve,
        cambioARischio = stretto?.aRischio == true,
    )
}

/** La carta "Tutto a piedi: 25 min". */
fun cartaAPiedi(t: Tragitto): CartaTragitto = CartaTragitto(
    orari = tx("Tutto a piedi: {0}", testoDurata(t.durata)),
    durata = "",
    pezzi = emptyList(),
    primoMezzo = null,
    cambiEPiedi = if (t.metriAPiedi > 0) testoMetri(t.metriAPiedi) else "",
    soppressa = false,
    tempoReale = false,
    perVoce = tx("Tutto a piedi, {0}", testoDurata(t.durata)) + (if (t.metriAPiedi > 0) ", ${testoMetri(t.metriAPiedi)}" else "") + ".",
)

// --- il dettaglio di un tragitto

/** "Sali a Piazza Venezia" con palina, binario, ora e ritardo. */
data class RigaTappa(
    val testo: String,
    /** "Palina 70078 · Binario 2", o vuoto. */
    val dettagli: String,
    val ora: String,
    /** "+3 min", "in orario", "da orario". */
    val stato: String,
    /** Ritardo o anticipo in tempo reale: ora e stato nel colore d'accento. */
    val evidenzia: Boolean,
    val tempoReale: Boolean,
)

fun rigaTappa(azione: String, tappa: Tappa, istante: Long, previsto: Long, tempoReale: Boolean): RigaTappa {
    val ritardo = ((istante - previsto) / 60_000).toInt()
    return RigaTappa(
        testo = tx(azione, tappa.nome),
        dettagli = listOfNotNull(tappa.codice?.let { tx("Palina {0}", it) }, tappa.binario?.let { tx("Binario {0}", it) }).joinToString(" · "),
        ora = oraARoma(istante),
        stato = when {
            !tempoReale -> tx("da orario")
            ritardo > 0 -> "+$ritardo min"
            ritardo < 0 -> "$ritardo min"
            else -> tx("in orario")
        },
        evidenzia = tempoReale && ritardo != 0,
        tempoReale = tempoReale,
    )
}

/** Una fermata intermedia: nome e ora. */
data class TappaBreve(val nome: String, val ora: String)

/** Un pezzo del tragitto: a piedi o con un mezzo. */
data class BloccoTragitto(
    val aPiedi: Boolean,
    /** "A piedi · 5 min · 350 m" o "Bus per Termini". */
    val titolo: String,
    val linea: String,
    val colore: Long,
    val gestore: String,
    val soppresso: Boolean,
    val sali: RigaTappa?,
    val scendi: RigaTappa?,
    /** "5 fermate · 12 min". */
    val fermate: String,
    val intermedie: List<TappaBreve>,
    /** Le indicazioni a piedi ("Gira a destra in Via del Corso · 120 m"). */
    val passi: List<String>,
    val avvisi: List<String>,
    /** La corsa, per trovarne la vettura con il GPS. */
    val corsaId: String,
    /** "mezzo accessibile · di solito +3′" ([noteTratto]). */
    val note: String = "",
    /** "Sosta a Farmacia: 10:12 – 10:30", se prima di questo pezzo ci si ferma. */
    val sostaPrima: String? = null,
    /** Scendendo dalla metro: "Esci su Via Cipro", se si sa e conta. */
    val uscita: String? = null,
    /** Prima di salire: "Cambio stretto: hai 3 minuti di margine. Se lo perdi, il prossimo 64 è alle 08:22." */
    val cambio: String? = null,
    val cambioARischio: Boolean = false,
)

/** Il dettaglio di un tragitto: intestazione, estremi e blocchi. */
data class DettaglioTragitto(
    /** "19:12 – 19:45". */
    val titolo: String,
    /** "33 min · 1 cambio". */
    val sottotitolo: String,
    /** "Parti da Casa". */
    val partenza: String,
    val oraPartenza: String,
    /** "Arrivi a Colosseo". */
    val arrivo: String,
    val oraArrivo: String,
    val blocchi: List<BloccoTragitto>,
)

fun dettaglioTragitto(t: Tragitto, affidabilita: DatiAffidabilita? = null, cambi: List<CambioTragitto> = emptyList()): DettaglioTragitto = DettaglioTragitto(
    titolo = "${oraARoma(t.partenza)} – ${oraARoma(t.arrivo)}",
    sottotitolo = testoDurata(t.durata) + when (t.cambi) {
        0 -> " " + if (t.mezzi.isEmpty()) tx("a piedi") else "· " + tx("nessun cambio")
        else -> " · " + txn("{0} cambio", "{0} cambi", t.cambi)
    },
    partenza = tx("Parti da {0}", t.tratti.first().da.nome),
    oraPartenza = oraARoma(t.partenza),
    arrivo = tx("Arrivi a {0}", t.tratti.last().a.nome),
    oraArrivo = oraARoma(t.arrivo),
    blocchi = t.tratti.map { tr ->
        if (tr.aPiedi) {
            BloccoTragitto(
                aPiedi = true,
                titolo = tx("A piedi") + " · " + testoDurata(tr.durata) + (tr.metri?.takeIf { it > 0 }?.let { " · " + testoMetri(it) } ?: ""),
                linea = "", colore = Colori.PORPORA, gestore = "", soppresso = false, sali = null, scendi = null,
                fermate = "", intermedie = emptyList(),
                passi = if (tr.passi.size > 1) tr.passi.map { p -> p.testo + if (p.metri >= 10) " · " + testoMetri(p.metri) else "" } else emptyList(),
                avvisi = emptyList(), corsaId = "",
            )
        } else {
            val n = tr.intermedie.size + 1
            BloccoTragitto(
                aPiedi = false,
                titolo = if (tr.direzione.isNotEmpty()) tx("{0} per {1}", tr.nomeMezzo, tr.direzione) else tr.nomeMezzo,
                linea = tr.linea.ifEmpty { tr.nomeMezzo },
                colore = coloreTratto(tr),
                gestore = tr.gestore,
                soppresso = tr.cancellato,
                sali = rigaTappa(tx("Sali a {0}"), tr.da, tr.partenza, tr.partenzaPrevista, tr.tempoReale),
                scendi = rigaTappa(tx("Scendi a {0}"), tr.a, tr.arrivo, tr.arrivoPrevisto, tr.tempoReale),
                fermate = txn("{0} fermata", "{0} fermate", n) + " · " + testoDurata(tr.durata),
                intermedie = tr.intermedie.map { TappaBreve(it.nome, it.orario?.let { o -> oraARoma(o) }.orEmpty()) },
                passi = emptyList(),
                avvisi = tr.avvisi,
                corsaId = tr.corsaId,
                note = noteTratto(tr, affidabilita),
            )
        }
    }.mapIndexed { i, b ->
        val cambio = cambi.firstOrNull { it.tratto == i }
        b.copy(
            sostaPrima = if (t.sosta?.tratto == i) testoSosta(t.sosta) else null, uscita = uscitaDelTratto(t, i, OpzioniTragitti.senzaGradini)?.testo,
            cambio = cambio?.testo, cambioARischio = cambio?.aRischio == true,
        )
    },
)

/** "La vettura 4012 è a 300 m dalla fermata · rilevata 20 s fa". */
fun testoVetturaTragitto(t: Tratto, vettura: MezzoRT, adesso: Long): String {
    val eta = etaRilevamento(vettura.rilevato, adesso)
    val dove = if (t.partenza / 1000 > adesso && !t.da.lat.isNaN()) {
        tx("è a {0} dalla fermata", testoMetri(distanzaMetri(vettura.lat, vettura.lon, t.da.lat, t.da.lon)))
    } else {
        tx("è in viaggio")
    }
    return tx("La vettura {0} {1}", vettura.etichetta, dove).replace("  ", " ") +
        (eta?.let { " · " + tx("rilevata {0}", it) } ?: "")
}

/** La fermata dell'app che corrisponde a una fermata di Transitous, per aprirne i tempi d'attesa. */
fun fermataLocale(orario: Orario, tappa: Tappa): Fermata? {
    if (tappa.lat.isNaN() || tappa.lon.isNaN()) return null
    val candidati = listOfNotNull(
        tappa.codice,
        tappa.fermataId?.substringAfterLast('_'),
        tappa.fermataId?.substringAfterLast(':'),
        tappa.fermataId,
    ).distinct()
    for (c in candidati) {
        val f = orario.fermata(c) ?: continue
        if (distanzaMetri(f.lat, f.lon, tappa.lat, tappa.lon) < 300) return f
    }
    return orario.fermateVicine(tappa.lat, tappa.lon, 60.0).firstOrNull()?.first
}

/** Le vetture dei mezzi di un tragitto (indice del tratto -> vettura), da Roma Mobilita' e BusOne. */
suspend fun vettureTragitto(t: Tragitto): Map<Int, MezzoRT> {
    if (t.mezzi.isEmpty()) return emptyMap()
    val conCotral = t.tratti.any { tr -> !tr.aPiedi && corsaApp(tr.corsaId)?.let { Rete.di(it) == Rete.COTRAL } == true }
    val corse = try {
        TempoReale.utili(TempoReale.corse()).orEmpty()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        emptyList()
    }
    val cotral = if (conCotral) {
        try {
            BusOne.mezzi()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    } else {
        emptyList()
    }
    val grezzi = TempoReale.mezzi()
    val mezzi = withContext(Dispatchers.Default) { completaMezzi(grezzi, corse) } + cotral
    // i codici delle corse si ripetono ogni giorno: la vettura vale solo per un tratto di
    // adesso (che parte entro 2 ore o e' in corso), non per lo stesso tratto di domani
    val adesso = adessoMs()
    return t.tratti.withIndex()
        .filter { (_, tr) -> !tr.aPiedi && tr.partenza - adesso < 2 * 3600_000L && tr.arrivo > adesso - 30 * 60_000L }
        .mapNotNull { (i, tr) -> mezzoDellaCorsa(mezzi, tr.corsaId)?.let { i to it } }
        .toMap()
}

/** Quando la posizione non e' permessa ma serve per la partenza o l'arrivo. */
fun avvisoPermessoTragitti(negatoPerSempre: Boolean): String =
    tx("Per partire o arrivare alla tua posizione serve il permesso di localizzazione. Le coordinate vengono inviate a Transitous solo per calcolare il tragitto.") +
        if (negatoPerSempre) " " + tx("Il permesso è stato negato: puoi darlo dalle impostazioni dell'app.") else ""

/** Il testo dell'attribuzione richiesta da Transitous, con il collegamento alle fonti. */
fun attribuzioneTransitous(): String =
    tx("Tragitti calcolati da Transitous con i dati di Roma Mobilità, Cotral, Trenitalia e OpenStreetMap. Tocca qui per tutte le fonti.")

