package it.palinaroma.ponte

import it.palinaroma.dati.uscitaDelViaggio
import it.palinaroma.dati.OpzioniTragitti
import it.palinaroma.dati.CorsaRT
import it.palinaroma.dati.Json
import it.palinaroma.dati.Luogo
import it.palinaroma.dati.Rete
import it.palinaroma.dati.ScriviJson
import it.palinaroma.dati.Tappa
import it.palinaroma.dati.TipoLuogo
import it.palinaroma.dati.Tragitto
import it.palinaroma.dati.Tratto
import it.palinaroma.dati.candidatiCorsa
import it.palinaroma.dati.comeOggetto
import it.palinaroma.dati.coloreTratto
import it.palinaroma.dati.corsaApp
import it.palinaroma.dati.distanzaMetri
import it.palinaroma.dati.luogoDaJson
import it.palinaroma.dati.luogoInJson
import it.palinaroma.dati.numero
import it.palinaroma.dati.oggetti
import it.palinaroma.dati.oggetto
import it.palinaroma.dati.oraARoma
import it.palinaroma.dati.passiUtili
import it.palinaroma.dati.testo
import it.palinaroma.dati.testoDurata
import it.palinaroma.dati.testoMetri
import it.palinaroma.dati.tx
import it.palinaroma.dati.txn
import it.palinaroma.dati.vero

/*
 * Il viaggio guidato: dal tragitto scelto fino all'arrivo, cambi compresi. "Esci ora",
 * "30 tra 3 minuti", "Scendi alla prossima: poi Metro A", e se si perde la coincidenza un
 * percorso nuovo da li'. Va avanti con gli orari (col tempo reale), non con la posizione:
 * funziona anche a schermo spento e in galleria. Qui i calcoli, senza rete; le richieste le
 * fa MotoreSegui, che e' lo stesso di "Avvisami" (stessa notifica, stessa Live Activity).
 */

/** Una fermata lungo un tratto; [ora] in millisecondi (0 se non si sa). */
data class FermataViaggio(val id: String, val nome: String, val ora: Long)

/** Un tratto del viaggio, a piedi o con un mezzo. Le ore in millisecondi. */
data class TrattoViaggio(
    val aPiedi: Boolean,
    val linea: String,
    val modo: String,
    val direzione: String,
    val colore: Long,
    val corsaId: String,
    /** La linea come la chiama Transitous. */
    val lineaId: String,
    val binario: String,
    val da: Luogo,
    val a: Luogo,
    /** I codici di Transitous delle fermate dove si sale e si scende. */
    val daId: String,
    val aId: String,
    val partenza: Long,
    val arrivo: Long,
    val tempoReale: Boolean,
    /** Quanto dura (secondi) e, a piedi, quanto e' lungo (metri). */
    val durata: Int,
    val metri: Int,
    val fermate: List<FermataViaggio>,
    val indicazioni: List<String>,
) {
    /** "Metro A", "64", "FL3". */
    val nome: String get() = linea.ifEmpty { modo }
}

data class Viaggio(
    val arrivo: Luogo,
    /** I tratti ancora da fare (e quello di adesso), nell'ordine. */
    val tratti: List<TrattoViaggio>,
    /** I tratti lasciati indietro da un ricalcolo, solo da mostrare. */
    val fatti: List<TrattoViaggio> = emptyList(),
    val iniziato: Long,
    /** Quando ha detto "Sto uscendo" (0: non ancora). */
    val uscito: Long = 0L,
    /** Dopo un ricalcolo dal punto in cui si e': da quando vale [tratti] (0: dal principio). */
    val daQui: Long = 0L,
    /** Gli avvisi gia' dati, per non ripeterli. */
    val detti: Set<String> = emptySet(),
    /** L'ultimo ricalcolo e cosa e' cambiato ("Perdi la Metro A...: nuovo percorso"). */
    val ricalcolato: Long = 0L,
    val nota: String = "",
    /** Un avviso nuovo da dare subito (il ricalcolo). */
    val daDire: AvvisoOra? = null,
)

/** Dopo quanto dalla partenza il mezzo si considera preso. */
internal const val SALITO_MS = 45_000L

/** Un minuto di margine per uscire, come "Avvisami". */
private const val MARGINE_USCITA_MS = 60_000L

/** "Esci ora" resta per un minuto e mezzo, poi si e' per strada. */
private const val ESCI_MS = 90_000L

/** "Sei arrivato" resta cinque minuti. */
private const val ARRIVATO_MS = 5 * 60_000L

/** "Prendo il successivo" fino a cinque minuti dopo la partenza: poi si e' a bordo di sicuro. */
private const val PERSO_ENTRO_MS = 5 * 60_000L

/** Quanto prima si puo' cominciare un viaggio. */
const val VIAGGIO_ENTRO_MS = 3 * 3600_000L

private fun luogo(t: Tappa) = Luogo(t.nome, "", t.lat, t.lon, TipoLuogo.FERMATA)

private fun trattoViaggio(t: Tratto): TrattoViaggio = TrattoViaggio(
    aPiedi = t.aPiedi,
    linea = t.linea,
    modo = t.nomeMezzo,
    direzione = t.direzione,
    colore = coloreTratto(t),
    corsaId = t.corsaId,
    lineaId = t.lineaId,
    binario = t.da.binario.orEmpty(),
    da = luogo(t.da),
    a = luogo(t.a),
    daId = t.da.fermataId.orEmpty(),
    aId = t.a.fermataId.orEmpty(),
    partenza = t.partenza,
    arrivo = t.arrivo,
    tempoReale = t.tempoReale,
    durata = t.durata,
    metri = t.metri?.toInt() ?: 0,
    fermate = t.intermedie.map { FermataViaggio(it.fermataId.orEmpty(), it.nome, it.orario ?: 0L) },
    indicazioni = if (t.aPiedi) passiUtili(t.passi).map { p -> p.testo + if (p.metri >= 1) " · " + testoMetri(p.metri) else "" } else emptyList(),
)

/** Il viaggio dal tragitto scelto, verso [arrivo] (il nome che si e' cercato). */
fun viaggioDaTragitto(t: Tragitto, arrivo: Luogo, adessoMs: Long): Viaggio {
    val ultima = t.tratti.last().a
    // "La mia posizione" come arrivo: il punto di adesso, non quello dove si sara' durante il viaggio
    val dove = if (arrivo.tipo == TipoLuogo.POSIZIONE || !arrivo.haCoordinate) Luogo(arrivo.nome, arrivo.dettaglio, ultima.lat, ultima.lon, TipoLuogo.LUOGO) else arrivo
    return Viaggio(dove, t.tratti.map { trattoViaggio(it) }, iniziato = adessoMs)
}

/** Si puo' far partire adesso: un tragitto di domani no. */
fun viaggioPossibile(t: Tragitto, adessoMs: Long): Boolean =
    t.tratti.isNotEmpty() && t.partenza - adessoMs < VIAGGIO_ENTRO_MS && t.arrivo > adessoMs + 60_000

// --- dove si e'

/**
 * Dove si e' adesso: [fase] "attesa", "esci", "cammina" (verso la prima fermata), "aspetta",
 * "bordo", "scendi", "cambio" (a piedi verso il mezzo dopo), "finale" (a piedi fino all'arrivo),
 * "arrivato". [tratto] l'indice del tratto di adesso, [mezzo] quello del mezzo da prendere o preso (-1: nessuno).
 */
data class MomentoViaggio(val fase: String, val tratto: Int, val mezzo: Int)

internal fun Viaggio.mezzi(): List<Int> = tratti.indices.filter { !tratti[it].aPiedi }

/** I secondi a piedi subito prima del mezzo [k]. */
internal fun Viaggio.camminata(k: Int): Int = tratti.take(k).takeLastWhile { it.aPiedi }.sumOf { it.durata }

/** L'ora di uscire: in tempo per il primo mezzo, col suo ritardo. */
fun Viaggio.esci(): Long {
    val primo = mezzi().firstOrNull() ?: return tratti.firstOrNull()?.partenza ?: 0L
    return tratti[primo].partenza - camminata(primo) * 1000L - MARGINE_USCITA_MS
}

/** L'arrivo previsto: dopo l'ultimo mezzo resta la strada a piedi. */
fun Viaggio.arrivoPrevisto(): Long {
    val ultimo = mezzi().lastOrNull()
    val piedi = tratti.takeLastWhile { it.aPiedi }.sumOf { it.durata } * 1000L
    return if (ultimo == null) (if (uscito > 0) uscito else esci()) + piedi else tratti[ultimo].arrivo + piedi
}

/** Quando avvisare che si scende alla prossima: quando il mezzo lascia la fermata prima, o un minuto e mezzo prima. */
internal fun TrattoViaggio.avvisoDiscesa(): Long =
    fermate.lastOrNull()?.ora?.takeIf { arrivo - it in 20_000..600_000 } ?: maxOf(arrivo - 90_000, partenza + 15_000)

internal fun TrattoViaggio.fermateMancanti(adessoMs: Long): Int = fermate.count { it.ora > adessoMs } + 1

/** Null quando il viaggio e' finito. */
fun Viaggio.momento(adessoMs: Long): MomentoViaggio? {
    if (tratti.isEmpty()) return null
    val mezzi = mezzi()
    val inizioCammino = if (uscito > 0) uscito else esci()
    for ((n, k) in mezzi.withIndex()) {
        val t = tratti[k]
        if (adessoMs < t.partenza + SALITO_MS) {
            val piedi = camminata(k) * 1000L
            // il pezzo a piedi prima del mezzo, se c'e'
            val strada = if (k > 0 && tratti[k - 1].aPiedi) k - 1 else k
            if (n == 0 && daQui == 0L) {
                return when {
                    uscito == 0L && adessoMs < esci() -> MomentoViaggio("attesa", 0, k)
                    uscito == 0L && adessoMs < esci() + ESCI_MS && adessoMs < t.partenza -> MomentoViaggio("esci", strada, k)
                    adessoMs < inizioCammino + piedi -> MomentoViaggio("cammina", strada, k)
                    else -> MomentoViaggio("aspetta", k, k)
                }
            }
            val arrivato = if (n == 0) daQui else tratti[mezzi[n - 1]].arrivo
            return if (adessoMs < arrivato + piedi) MomentoViaggio("cambio", strada, k) else MomentoViaggio("aspetta", k, k)
        }
        if (adessoMs < t.arrivo) return MomentoViaggio(if (adessoMs >= t.avvisoDiscesa()) "scendi" else "bordo", k, k)
    }
    val fine = arrivoPrevisto()
    if (mezzi.isEmpty()) {
        if (uscito == 0L && adessoMs < esci()) return MomentoViaggio("attesa", 0, -1)
    }
    return when {
        adessoMs < fine -> MomentoViaggio("finale", tratti.lastIndex, -1)
        adessoMs < fine + ARRIVATO_MS -> MomentoViaggio("arrivato", tratti.lastIndex, -1)
        else -> null
    }
}

// --- i tempi veri

/** I tempi nuovi di un tratto: null dove non si sanno (la fermata e' gia' passata). */
data class TempiTratto(val partenza: Long?, val arrivo: Long?, val fermate: Map<String, Long>, val tempoReale: Boolean, val saltato: Boolean = false)

private fun codiceFermata(id: String): String = id.substringAfter('_', id)

/** I tempi di una corsa di Roma Mobilita' alle fermate del tratto. Null se nel feed la corsa non c'e'. */
fun tempiDaRoma(t: TrattoViaggio, corse: List<CorsaRT>): TempiTratto? {
    val codici = candidatiCorsa(t.corsaId)
    val c = corse.firstOrNull { it.corsaId in codici } ?: return null
    val da = codiceFermata(t.daId)
    val a = codiceFermata(t.aId)
    val i = c.fermate.indexOfFirst { it.fermataId == da }
    // le linee circolari passano due volte: la discesa viene dopo la salita
    val j = c.fermate.withIndex().firstOrNull { (n, f) -> f.fermataId == a && n > i }?.index ?: -1
    if (c.cancellata) return TempiTratto(null, null, emptyMap(), true, saltato = true)
    if (i < 0 && j < 0) return null
    val salita = c.fermate.getOrNull(i)
    val discesa = c.fermate.getOrNull(j)
    return TempiTratto(
        salita?.takeIf { !it.saltata }?.let { it.orario * 1000 }, discesa?.takeIf { !it.saltata }?.let { it.orario * 1000 },
        c.fermate.subList(maxOf(i + 1, 0), if (j >= 0) j else c.fermate.size).filter { !it.saltata }.associate { it.fermataId to it.orario * 1000 },
        true, saltato = salita?.saltata == true || discesa?.saltata == true,
    )
}

/** I tempi della corsa intera di Transitous ([corsa]) alle fermate del tratto. */
fun tempiDaTransitous(t: TrattoViaggio, corsa: Tratto): TempiTratto? {
    val tappe = listOf(corsa.da) + corsa.intermedie + corsa.a
    fun stessa(p: Tappa, id: String, l: Luogo) =
        (id.isNotEmpty() && p.fermataId == id) || (!p.lat.isNaN() && distanzaMetri(p.lat, p.lon, l.lat, l.lon) < 150)
    val i = tappe.indexOfFirst { stessa(it, t.daId, t.da) }
    if (i < 0) return null
    val j = (i + 1..tappe.lastIndex).firstOrNull { stessa(tappe[it], t.aId, t.a) } ?: return null
    return TempiTratto(
        tappe[i].orario, tappe[j].orario,
        tappe.subList(i + 1, j).mapNotNull { p -> p.orario?.let { p.fermataId.orEmpty() to it } }.toMap(),
        corsa.tempoReale, saltato = corsa.cancellato || tappe[i].cancellata || tappe[j].cancellata,
    )
}

/** Il viaggio con i tempi nuovi (indice del tratto -> tempi). */
fun Viaggio.conTempi(nuovi: Map<Int, TempiTratto>): Viaggio = copy(
    tratti = tratti.mapIndexed { i, t ->
        val n = nuovi[i] ?: return@mapIndexed t
        val partenza = n.partenza ?: t.partenza
        val arrivo = n.arrivo ?: t.arrivo
        t.copy(
            partenza = partenza,
            arrivo = maxOf(arrivo, partenza + 30_000),
            tempoReale = n.tempoReale,
            fermate = t.fermate.map { f -> f.copy(ora = n.fermate[f.id] ?: n.fermate[codiceFermata(f.id)] ?: f.ora) },
        )
    },
)

/**
 * La prima coincidenza che non si fa in tempo a prendere: l'indice del mezzo perso. Vale
 * mentre si e' ancora sul mezzo prima (o si cammina verso quello dopo).
 */
fun Viaggio.coincidenzaPersa(adessoMs: Long): Int? {
    val mezzi = mezzi()
    for (n in 1..mezzi.lastIndex) {
        val prima = tratti[mezzi[n - 1]]
        val dopo = tratti[mezzi[n]]
        if (adessoMs > dopo.partenza + SALITO_MS) continue
        // la strada a piedi di Transitous e' comoda: mezzo minuto di tolleranza
        if (prima.arrivo + camminata(mezzi[n]) * 1000L > dopo.partenza + 30_000) return mezzi[n]
    }
    return null
}

/** Il mezzo che si puo' dire perso adesso: quello che si aspetta, o quello partito da pochi minuti. */
fun Viaggio.mezzoDaPerdere(adessoMs: Long): Int? {
    val m = momento(adessoMs) ?: return null
    if (m.mezzo < 0) return null
    return when (m.fase) {
        "cammina", "aspetta", "cambio" -> m.mezzo
        "bordo", "scendi" -> m.mezzo.takeIf { adessoMs - tratti[it].partenza < PERSO_ENTRO_MS }
        else -> null
    }
}

/** "Metro A → 64". */
private fun riassunto(tratti: List<TrattoViaggio>): String = tratti.filter { !it.aPiedi }.joinToString(" → ") { it.nome }.ifEmpty { tx("A piedi") }

/** Il percorso [t] al posto di quello da [perso] in poi; [daQui] vero se si riparte da dove si e' (il mezzo e' passato). */
fun Viaggio.conPercorso(t: Tragitto, perso: Int, daQui: Boolean, daMs: Long, adessoMs: Long): Viaggio {
    val nuovi = t.tratti.map { trattoViaggio(it) }
    val titolo = tx("Perdi il {0} delle {1}", tratti[perso].nome, oraARoma(tratti[perso].partenza))
    val v = if (daQui) {
        copy(tratti = nuovi, fatti = fatti + tratti.take(perso), daQui = daMs)
    } else {
        val tieni = tratti.take(perso).dropLastWhile { it.aPiedi }
        copy(tratti = tieni + nuovi)
    }
    val testo = tx("Nuovo percorso: {0}. Arrivi alle {1}.", riassunto(nuovi), oraARoma(v.arrivoPrevisto()))
    return v.copy(
        ricalcolato = adessoMs, nota = if (daQui) testo else "$titolo. $testo",
        // scelto da chi viaggia ("Prendo il successivo"): lo sta gia' guardando
        daDire = if (daQui) null else AvvisoOra("ricalcolo", titolo, testo),
    )
}

/** Non si e' trovato un altro percorso (di solito manca la rete). */
fun Viaggio.senzaAlternativa(perso: Int, adessoMs: Long): Viaggio {
    val testo = tx("Rischi di perdere {0} delle {1}, e adesso non riesco a cercare un altro percorso.", tratti[perso].nome, oraARoma(tratti[perso].partenza))
    return copy(ricalcolato = adessoMs, nota = testo, daDire = if (nota == testo) null else AvvisoOra("ricalcolo", tx("Coincidenza a rischio"), testo))
}

// --- cosa si vede

/** Un passo nell'elenco del viaggio. [stato]: "fatto", "adesso", "dopo". */
data class PassoViaggio(
    /** "piedi", "mezzo", "arrivo". */
    val tipo: String,
    val stato: String,
    val ora: String,
    val titolo: String,
    val testo: String,
    val linea: String,
    val colore: Long,
    /** A piedi: "Gira a destra in Via Nazionale · 120 m". Sul mezzo: le fermate, fino a quella dove si scende. */
    val righe: List<String>,
    val perVoce: String,
)

/** La schermata del viaggio. */
data class SchedaViaggio(
    /** "Verso Casa". */
    val titolo: String,
    /** "Arrivi alle 14:58". */
    val arrivi: String,
    val passi: List<PassoViaggio>,
    /** Il passo di adesso in [passi]. */
    val adesso: Int,
    /** Il ricalcolo, o "Sei ancora a Termini?". */
    val nota: String?,
)

/** Un avviso da programmare (iPhone): ne arrivano piu' d'uno in un viaggio. */
data class AvvisoFuturo(val id: String, val alleMs: Long, val titolo: String, val testo: String)

object TestiViaggio {
    val PARTI: String get() = tx("Guidami")
    val PARTI_NOTA: String get() = tx("Ti dico quando uscire, dove scendere e cosa prendere, fino all'arrivo. Se perdi una coincidenza cerco un altro percorso.")
    val TITOLO: String get() = tx("Viaggio guidato")
    val PERSO: String get() = tx("L'ho perso")
    val FINE: String get() = tx("Fine viaggio")
    val APRI: String get() = tx("Tutti i passi")
    val NESSUNO: String get() = tx("Nessun viaggio in corso.")
    val TROPPO_PRESTO: String get() = tx("Si può cominciare da tre ore prima della partenza.")
}

/** Solo per l'iPhone: a schermo spento Palina resta sveglia usando la posizione, come un navigatore. */
object TestiVeglia {
    val TITOLO: String get() = tx("Viaggio aggiornato anche a schermo spento")
    val SPIEGAZIONE: String get() = tx("Durante «Guidami» e «Avvisami» Palina usa la posizione, come un navigatore, per restare sveglia: aggiorna i ritardi e, se perdi una coincidenza, cerca un altro percorso. Finché dura iOS mostra l'indicatore blu e la batteria si consuma un po' di più. La posizione resta sull'iPhone.")
    val SERVE: String get() = tx("Per aggiornare il viaggio anche a schermo spento permetti la posizione nelle Impostazioni dell'iPhone.")
}

private fun verso(t: TrattoViaggio): String = if (t.direzione.isEmpty()) "" else tx("verso {0}", t.direzione)

/** "poi Metro A alle 14:55" o "poi a piedi 5 min", dopo il mezzo [k]; vuoto se si e' arrivati. */
private fun Viaggio.poi(k: Int): String {
    val dopo = mezzi().firstOrNull { it > k }
    if (dopo != null) return tx("poi {0} alle {1}", tratti[dopo].nome, oraARoma(tratti[dopo].partenza))
    val piedi = tratti.drop(k + 1).sumOf { it.durata } / 60
    return if (piedi > 0) tx("poi a piedi {0} min", piedi) else ""
}

private fun unisci(vararg pezzi: String): String = pezzi.filter { it.isNotEmpty() }.joinToString(" · ")

private fun passi(v: Viaggio, m: MomentoViaggio): Pair<List<PassoViaggio>, Int> {
    val elenco = ArrayList<PassoViaggio>()
    var adesso = 0
    fun passo(t: TrattoViaggio, stato: String, uscita: String = "") {
        // un minuto a piedi tra due fermate dello stesso palo non e' un passo
        if (t.aPiedi && t.durata < 45 && t.metri < 40) return
        // le fermate fino a quella dove si scende: quante sono, come nel dettaglio del tragitto
        val righe = if (t.aPiedi) {
            t.indicazioni
        } else {
            t.fermate.map { f -> if (f.ora > 0) f.nome + " · " + oraARoma(f.ora) else f.nome } + (t.a.nome + " · " + oraARoma(t.arrivo))
        }
        // la linea e' gia' nel bollino accanto: si ripete solo se manca la direzione
        val titolo = if (t.aPiedi) tx("A piedi fino a {0}", t.a.nome) else verso(t).ifEmpty { t.nome }
        val perVoce = if (t.aPiedi) titolo else unisci(t.nome, verso(t))
        val testo = if (t.aPiedi) {
            unisci(testoDurata(maxOf(60, t.durata)), if (t.metri > 0) testoMetri(t.metri.toDouble()) else "")
        } else {
            unisci(
                tx("Sali a {0}", t.da.nome) + if (t.binario.isNotEmpty()) " (" + tx("binario {0}", t.binario) + ")" else "",
                tx("scendi a {0} alle {1}", t.a.nome, oraARoma(t.arrivo)),
                // scendendo dalla metro, da che parte si esce
                uscita,
            )
        }
        elenco += PassoViaggio(
            if (t.aPiedi) "piedi" else "mezzo", stato, if (t.aPiedi) "" else oraARoma(t.partenza), titolo, testo,
            if (t.aPiedi) "" else t.nome, t.colore, righe,
            (if (t.aPiedi) "" else oraARoma(t.partenza) + ", ") + "$perVoce. $testo.",
        )
    }
    for (t in v.fatti) passo(t, "fatto")
    // con un mezzo solo a piedi (niente mezzi) il passo di adesso e' il primo
    for ((i, t) in v.tratti.withIndex()) {
        val stato = when {
            m.fase == "arrivato" || i < m.tratto -> "fatto"
            i == m.tratto || (m.fase == "attesa" && i == 0) -> "adesso"
            else -> "dopo"
        }
        val prima = elenco.size
        passo(t, stato, uscitaDelViaggio(v.tratti, i, OpzioniTragitti.senzaGradini)?.testo.orEmpty())
        if (stato == "adesso" && elenco.size > prima) adesso = prima
    }
    val ora = oraARoma(v.arrivoPrevisto())
    if (m.fase == "arrivato") adesso = elenco.size
    // il tratto di adesso era troppo corto per comparire: vale quello dopo
    else if (elenco.none { it.stato == "adesso" }) elenco.indexOfFirst { it.stato == "dopo" }.takeIf { it >= 0 }?.let {
        elenco[it] = elenco[it].copy(stato = "adesso")
        adesso = it
    }
    elenco += PassoViaggio("arrivo", if (m.fase == "arrivato") "adesso" else "dopo", ora, v.arrivo.nome, "", "", 0L, emptyList(), "$ora, " + v.arrivo.nome + ".")
    return elenco to adesso
}

/** Gli avvisi del viaggio non ancora dati, dal piu' vicino: "Esci ora" e uno per ogni discesa. */
fun avvisiViaggio(v: Viaggio): List<AvvisoFuturo> {
    val avvisi = ArrayList<AvvisoFuturo>()
    val mezzi = v.mezzi()
    if (v.uscito == 0L && v.daQui == 0L) {
        val k = mezzi.firstOrNull()
        val piedi = if (k == null) 0 else v.camminata(k)
        val testo = when {
            k == null -> tx("A piedi fino a {0}: {1}.", v.arrivo.nome, testoMinutiLungo(maxOf(1, v.tratti.sumOf { it.durata } / 60)))
            piedi >= 60 -> tx("A piedi fino a {0} servono {1}. {2} passa alle {3}.", v.tratti[k].da.nome, testoMinutiLungo((piedi + 30) / 60), v.tratti[k].nome, oraARoma(v.tratti[k].partenza))
            else -> tx("{0} passa a {1} alle {2}.", v.tratti[k].nome, v.tratti[k].da.nome, oraARoma(v.tratti[k].partenza))
        }
        avvisi += AvvisoFuturo("esci", v.esci(), tx("Esci ora"), testo)
    }
    for (k in mezzi) {
        val t = v.tratti[k]
        val dopo = mezzi.firstOrNull { it > k }?.let { v.tratti[it] }
        val poi = if (dopo != null) unisci(tx("poi {0} alle {1}", dopo.nome, oraARoma(dopo.partenza)), verso(dopo)) else v.poi(k)
        avvisi += AvvisoFuturo("scendi-" + t.corsaId.ifEmpty { t.nome + t.da.nome }, t.avvisoDiscesa(), tx("Scendi alla prossima"), unisci(t.a.nome, poi))
    }
    return avvisi.filter { it.id !in v.detti }.sortedBy { it.alleMs }
}

// --- la sveglia

/** Quanto prima suona "Svegliami alla fermata". */
enum class SvegliaDiscesa(val codice: String, /** Quanti minuti prima di arrivare; 0: conta le fermate. */ internal val minuti: Int = 0) {
    PRIMA("prima"), DUE("due"), CINQUE("cinque", 5), DIECI("dieci", 10), QUINDICI("quindici", 15);

    companion object {
        fun da(codice: String?): SvegliaDiscesa? = entries.firstOrNull { it.codice == codice }
    }
}

object TestiSveglia {
    val TITOLO: String get() = tx("Svegliami alla fermata")
    val SPIEGAZIONE: String get() = tx("Prima di ogni discesa suona e vibra finché non la fermi, anche col telefono in silenzioso. Con le cuffie si sente nelle cuffie.")
    val FERMA: String get() = tx("Sono sveglio")
    val PROVA: String get() = tx("Prova la sveglia")

    /** Da Android 14 un'app puo' non avere il permesso di accendere lo schermo da bloccato. */
    val SCHERMO: String get() = tx("Senza un permesso in più la sveglia suona, ma a telefono bloccato non accende lo schermo.")
    val PROVA_TESTO: String get() = tx("Suonerà così.")
    val VOLUME: String get() = tx("Se il volume è basso alzalo prima di addormentarti.")
    val CANALE: String get() = tx("Sveglia alla fermata")
    val CANALE_NOTA: String get() = tx("Suona quando stai per scendere, se hai acceso «Svegliami alla fermata»")

    /** Le scelte (codice, etichetta), nell'ordine in cui si mostrano. */
    fun scelte(): List<Pair<String, String>> = SvegliaDiscesa.entries.map { it.codice to etichetta(it.codice) }

    fun etichetta(codice: String): String = when (val s = SvegliaDiscesa.da(codice)) {
        SvegliaDiscesa.PRIMA -> tx("Alla fermata prima")
        SvegliaDiscesa.DUE -> tx("Due fermate prima")
        null -> tx("Spenta")
        else -> tx("{0} minuti prima", s.minuti)
    }

    /** "Sveglia alle 14:55". */
    fun alle(ms: Long): String = tx("Sveglia alle {0}", oraARoma(ms))
}

/** Una sveglia in ritardo (l'app era ferma) suona lo stesso, ma non quando si e' gia' scesi. */
internal const val SVEGLIA_ENTRO_MS = 4 * 60_000L

private fun TrattoViaggio.quandoSvegliare(quando: SvegliaDiscesa): Long {
    val avviso = avvisoDiscesa()
    val ms = when (quando) {
        SvegliaDiscesa.PRIMA -> avviso
        // quando il mezzo lascia la penultima fermata prima della discesa
        SvegliaDiscesa.DUE -> fermate.getOrNull(fermate.size - 2)?.ora?.takeIf { it > 0 && it < avviso } ?: (avviso - 2 * 60_000)
        else -> minOf(avviso, arrivo - quando.minuti * 60_000L)
    }
    // su un mezzo appena preso non si dorme ancora
    return maxOf(ms, partenza + 60_000).coerceAtMost(maxOf(avviso, partenza + 60_000))
}

/** Le sveglie del viaggio, una per ogni mezzo da cui si scende. */
fun sveglieViaggio(v: Viaggio, quando: SvegliaDiscesa): List<AvvisoFuturo> = v.mezzi().map { k ->
    val t = v.tratti[k]
    AvvisoFuturo(
        "sveglia-" + t.corsaId.ifEmpty { t.nome + t.da.nome }, t.quandoSvegliare(quando), tx("Svegliati: scendi a {0}", t.a.nome),
        unisci(tx("arrivi {0}", oraARoma(t.arrivo)), v.poi(k)),
    )
}.filter { it.id !in v.detti }.sortedBy { it.alleMs }

/** La sveglia di "Avvisami" con "Dove scendi?" scelto. */
fun svegliaSeguito(s: Seguimento, quando: SvegliaDiscesa): AvvisoFuturo? {
    val d = s.discesa?.takeIf { !it.svegliato } ?: return null
    val alle = when (quando) {
        SvegliaDiscesa.PRIMA -> d.avvisoAlle
        SvegliaDiscesa.DUE -> d.avvisoAlle - (d.arrivo - d.avvisoAlle).coerceIn(60, 180)
        else -> minOf(d.avvisoAlle, d.arrivo - quando.minuti * 60L)
    }
    return AvvisoFuturo("sveglia-" + d.fermataId, maxOf(alle, minOf(s.obiettivo + 60, d.avvisoAlle)) * 1000, tx("Svegliati: scendi a {0}", d.nome), tx("arrivi {0}", oraARoma(d.arrivo * 1000)))
}

/** Quelli da dare adesso: l'ora e' passata da poco (tre minuti: poi non servono piu'). */
fun avvisiViaggioAdesso(v: Viaggio, adessoMs: Long): List<AvvisoFuturo> {
    val fase = v.momento(adessoMs)?.fase
    return avvisiViaggio(v).filter { a ->
        a.alleMs in (adessoMs - 3 * 60_000L)..adessoMs && (a.id == "esci" || fase == "scendi" || fase == "cambio" || fase == "aspetta" || fase == "finale")
    }
}

/** Cosa mostrare del viaggio adesso; null quando e' finito. */
fun statoViaggio(v: Viaggio, adessoMs: Long): StatoSegui? {
    val m = v.momento(adessoMs) ?: return null
    val t = v.tratti.getOrNull(m.mezzo)
    val fineViaggio = v.arrivoPrevisto()
    val arrivi = tx("arrivi {0}", oraARoma(fineViaggio))
    fun minuti(alle: Long) = maxOf(1, ((alle - adessoMs) / 60_000).toInt())
    fun quandoPassa(x: TrattoViaggio) = if (x.partenza - adessoMs < 60_000) tx("{0} in arrivo", x.nome) else tx("{0} tra {1}", x.nome, testoMinutiLungo(minuti(x.partenza)))
    val fasePerScheda: String
    val titolo: String
    val testo: String
    val conto: Long
    val inizio: Long
    var dettaglio = arrivi
    when (m.fase) {
        "attesa", "esci" -> {
            fasePerScheda = m.fase
            titolo = if (m.fase == "esci") tx("Esci ora") else tx("Esci alle {0}", oraARoma(v.esci()))
            testo = if (t == null) {
                tx("A piedi fino a {0}: {1}.", v.arrivo.nome, testoMinutiLungo(maxOf(1, v.tratti.sumOf { it.durata } / 60)))
            } else {
                val passa = tx("{0} passa a {1} alle {2}.", t.nome, t.da.nome, oraARoma(t.partenza))
                val poi = v.poi(m.mezzo)
                if (poi.isEmpty()) passa else passa + " " + tx("Scendi a {0}, {1}.", t.a.nome, poi)
            }
            conto = if (m.fase == "attesa") v.esci() else t?.partenza ?: fineViaggio
            inizio = minOf(v.iniziato, conto - 60_000)
        }
        "cammina", "cambio" -> {
            fasePerScheda = "arrivo"
            val x = t!!
            titolo = if (m.fase == "cambio") tx("Cambia: {0}", quandoPassa(x)) else tx("Vai a {0}", x.da.nome)
            // quanto manca davvero, camminando dall'ora in cui si e' usciti (o scesi)
            val da = if (m.fase == "cammina") (if (v.uscito > 0) v.uscito else v.esci()) else v.tratti.take(m.mezzo).lastOrNull { !it.aPiedi }?.arrivo ?: v.daQui
            val resta = v.camminata(m.mezzo) - ((adessoMs - da) / 1000).toInt()
            val piedi = maxOf(1, (resta.coerceIn(0, v.camminata(m.mezzo)) + 30) / 60)
            testo = if (m.fase == "cambio") {
                val strada = if (v.camminata(m.mezzo) < 45) tx("Da {0}", x.da.nome) else tx("{0} a piedi fino a {1}", testoMinutiLungo(piedi), x.da.nome)
                unisci(strada, verso(x), if (x.binario.isNotEmpty()) tx("binario {0}", x.binario) else "")
            } else {
                unisci(quandoPassa(x), verso(x), tx("{0} a piedi", testoMinutiLungo(piedi)))
            }
            conto = x.partenza
            inizio = if (m.fase == "cambio") minOf(adessoMs, x.partenza - v.camminata(m.mezzo) * 1000L - 60_000) else minOf(v.esci(), adessoMs)
        }
        "aspetta" -> {
            fasePerScheda = "arrivo"
            val x = t!!
            titolo = quandoPassa(x)
            testo = unisci(tx("Sali a {0}", x.da.nome), verso(x), if (x.binario.isNotEmpty()) tx("binario {0}", x.binario) else "", tx("scendi a {0}", x.a.nome))
            conto = x.partenza
            inizio = minOf(adessoMs, x.partenza - 5 * 60_000)
        }
        "bordo", "scendi" -> {
            fasePerScheda = m.fase
            val x = t!!
            val n = x.fermateMancanti(adessoMs)
            titolo = if (m.fase == "scendi") tx("Scendi alla prossima") else tx("Scendi a {0}", x.a.nome)
            testo = if (m.fase == "scendi") unisci(x.a.nome, v.poi(m.mezzo))
            else unisci(txn("tra {0} fermata", "tra {0} fermate", n) + ", " + tx("alle {0}", oraARoma(x.arrivo)), v.poi(m.mezzo))
            conto = x.arrivo
            inizio = x.partenza
        }
        "finale" -> {
            fasePerScheda = "bordo"
            titolo = tx("A piedi fino a {0}", v.arrivo.nome)
            testo = unisci(tx("{0} a piedi", testoMinutiLungo(maxOf(1, ((fineViaggio - adessoMs) / 60_000).toInt()))), arrivi)
            conto = fineViaggio
            inizio = fineViaggio - maxOf(60_000L, v.tratti.takeLastWhile { it.aPiedi }.sumOf { it.durata } * 1000L)
        }
        else -> {
            fasePerScheda = "scendi"
            titolo = tx("Sei arrivato")
            testo = v.arrivo.nome
            conto = 0L
            inizio = 0L
            dettaglio = ""
        }
    }
    if (t != null && m.fase != "attesa") dettaglio = unisci(arrivi, if (t.tempoReale) tx("tempo reale") else tx("da orario"))
    val (passi, adessoPasso) = passi(v, m)
    val futuri = avvisiViaggio(v).filter { it.alleMs > adessoMs }
    val aBordo = m.fase == "bordo" || m.fase == "scendi"
    val fine = if (conto > 0) conto else 0L
    val mancano = if (conto > 0) ((conto - adessoMs) / 60_000).toInt() else -1
    return StatoSegui(
        fermataId = "", lineaId = "", fermata = "", linea = t?.nome ?: tx("A piedi"), capolinea = t?.direzione.orEmpty(),
        colore = t?.colore ?: COLORE_A_PIEDI, arrivoMs = conto, tempoReale = t?.tempoReale == true,
        titolo = tx("Verso {0}", v.arrivo.nome), testo = "$titolo · $testo", fonte = if (t?.tempoReale == true) tx("tempo reale") else tx("da orario"),
        avvisoAlleMs = 0L, avvisoTitolo = "", avvisoTesto = "", json = v.testoJson(), fase = fasePerScheda,
        titoloScheda = titolo, testoScheda = testo,
        numero = if (mancano >= 1) "$mancano" else "",
        unita = when {
            mancano >= 1 -> "min"
            conto > 0 -> tx("ora§adesso")
            else -> ""
        },
        dettaglio = dettaglio, contoMs = conto, inizioMs = if (fine > inizio) inizio else 0L, fineMs = if (fine > inizio) fine else 0L,
        mostraSuccessivo = v.mezzoDaPerdere(adessoMs) != null, mostraUscito = m.fase == "attesa" || m.fase == "esci",
        mostraScegli = false, mostraFine = true, discesaAlleMs = 0L, discesaTitolo = "", discesaTesto = "", discesa = null, quando = "viaggio",
        intestazione = "Palina · " + tx("Verso {0}", v.arrivo.nome), blocco = true, fermateMancanti = -1,
        daTesto = if (aBordo && t != null) t.da.nome + " · " + oraARoma(t.partenza) else "",
        aTesto = if (aBordo && t != null) t.a.nome + " · " + oraARoma(t.arrivo) else "",
        verso = if (aBordo && t != null) tx("Verso {0}", t.a.nome) else "", arrivi = arrivi,
        condividi = tx("Sono in viaggio: arrivo a {0} verso le {1}.", v.arrivo.nome, oraARoma(fineViaggio)),
        testoSuccessivo = TestiViaggio.PERSO,
        viaggio = SchedaViaggio(tx("Verso {0}", v.arrivo.nome), tx("Arrivi alle {0}", oraARoma(fineViaggio)), passi, adessoPasso, v.nota.ifEmpty { null }),
        futuri = futuri,
    )
}

private const val COLORE_A_PIEDI = 0xFF6B625CL

/**
 * Con Palina davanti si guarda anche la posizione: se il mezzo e' partito da un po' ma si e'
 * ancora alla fermata, forse si e' perso. Null se non c'e' niente da dire.
 */
fun dubbioViaggio(v: Viaggio, lat: Double, lon: Double, precisione: Double, adessoMs: Long): String? {
    if (lat.isNaN() || lon.isNaN() || precisione > 60) return null
    val m = v.momento(adessoMs) ?: return null
    if (m.fase != "bordo" && m.fase != "scendi") return null
    val t = v.tratti[m.mezzo]
    if (adessoMs - t.partenza !in 100_000..PERSO_ENTRO_MS) return null
    if (distanzaMetri(lat, lon, t.da.lat, t.da.lon) > 70) return null
    return tx("Sei ancora a {0}? Se {1} è passato tocca «{2}».", t.da.nome, t.nome, TestiViaggio.PERSO)
}

// --- da salvare: se il telefono chiude Palina il viaggio riprende

private fun trattoInJson(t: TrattoViaggio): Map<String, Any?> = mapOf(
    "piedi" to t.aPiedi, "linea" to t.linea, "modo" to t.modo, "dir" to t.direzione, "colore" to t.colore, "corsa" to t.corsaId, "lineaId" to t.lineaId,
    "binario" to t.binario, "da" to luogoInJson(t.da), "a" to luogoInJson(t.a), "daId" to t.daId, "aId" to t.aId, "parte" to t.partenza,
    "arriva" to t.arrivo, "vero" to t.tempoReale, "durata" to t.durata, "metri" to t.metri,
    "fermate" to t.fermate.map { mapOf("id" to it.id, "nome" to it.nome, "ora" to it.ora) }, "passi" to t.indicazioni,
)

private fun trattoDaJson(o: Map<String, Any?>): TrattoViaggio? {
    return TrattoViaggio(
        aPiedi = o.vero("piedi"), linea = o.testo("linea").orEmpty(), modo = o.testo("modo").orEmpty(), direzione = o.testo("dir").orEmpty(),
        colore = o.numero("colore")?.toLong() ?: 0L, corsaId = o.testo("corsa").orEmpty(), lineaId = o.testo("lineaId").orEmpty(), binario = o.testo("binario").orEmpty(),
        da = luogoDaJson(o.oggetto("da") ?: return null) ?: return null, a = luogoDaJson(o.oggetto("a") ?: return null) ?: return null,
        daId = o.testo("daId").orEmpty(), aId = o.testo("aId").orEmpty(),
        partenza = o.numero("parte")?.toLong() ?: return null, arrivo = o.numero("arriva")?.toLong() ?: return null, tempoReale = o.vero("vero"),
        durata = o.numero("durata")?.toInt() ?: 0, metri = o.numero("metri")?.toInt() ?: 0,
        fermate = o.oggetti("fermate").map { FermataViaggio(it.testo("id").orEmpty(), it.testo("nome").orEmpty(), it.numero("ora")?.toLong() ?: 0L) },
        indicazioni = (o["passi"] as? List<*>).orEmpty().filterIsInstance<String>(),
    )
}

fun Viaggio.testoJson(): String = ScriviJson.testo(
    mapOf(
        "viaggio" to true, "arrivo" to luogoInJson(arrivo), "tratti" to tratti.map { trattoInJson(it) }, "fatti" to fatti.map { trattoInJson(it) },
        "iniziato" to iniziato, "uscito" to uscito, "daQui" to daQui, "detti" to detti.toList(), "ricalcolato" to ricalcolato, "nota" to nota,
    ),
)

/** Null se [testo] non e' un viaggio (per esempio e' un "Avvisami"). */
fun viaggioDaJson(testo: String?): Viaggio? {
    if (testo.isNullOrBlank()) return null
    val o = runCatching { Json.leggi(testo).comeOggetto() }.getOrNull() ?: return null
    if (!o.vero("viaggio")) return null
    val tratti = o.oggetti("tratti").map { trattoDaJson(it) ?: return null }
    if (tratti.isEmpty()) return null
    return Viaggio(
        arrivo = luogoDaJson(o.oggetto("arrivo") ?: return null) ?: return null, tratti = tratti, fatti = o.oggetti("fatti").mapNotNull { trattoDaJson(it) },
        iniziato = o.numero("iniziato")?.toLong() ?: 0L, uscito = o.numero("uscito")?.toLong() ?: 0L, daQui = o.numero("daQui")?.toLong() ?: 0L,
        detti = (o["detti"] as? List<*>).orEmpty().filterIsInstance<String>().toSet(), ricalcolato = o.numero("ricalcolato")?.toLong() ?: 0L, nota = o.testo("nota").orEmpty(),
    )
}

/** Il tratto e' di Roma Mobilita': i suoi tempi stanno nel feed, che si legge gia' per le fermate. */
internal fun TrattoViaggio.diRoma(): Boolean = corsaApp(corsaId)?.let { Rete.di(it) } == Rete.ROMA
