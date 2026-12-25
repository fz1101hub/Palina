package it.palinaroma.dati

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext

/*
 * Le fermate saltate da una linea deviata e le stazioni chiuse, con la piu'
 * vicina dove invece si sale: dai codici scritti negli avvisi ("non fa la
 * fermata 80610", "disattivate le fermate 72702, 72703 e 72704") e dalle
 * notizie sulla metro ("Metro A, chiusa stazione Re di Roma").
 */

/** Una fermata dove la linea non ferma. */
data class FermataSospesa(
    val fermataId: String,
    /** La piu' vicina sulla stessa linea e direzione dove invece ferma, e i metri; null se non c'e'. */
    val vicina: Fermata?,
    val metri: Int,
    val stazione: Boolean,
    /** Sulla tratta ferma: la stazione puo' essere aperta, ma i treni non ci arrivano. */
    val tratta: Boolean = false,
) {
    /** "Saltata · la più vicina: Argentina, 180 m". */
    val testo: String
        get() = (if (tratta) tx("Servizio interrotto") else if (stazione) tx("Chiusa") else tx("Saltata")) +
            (vicina?.let { " · " + tx("la più vicina: {0}, {1}", it.nome, testoMetri(metri.toDouble())) } ?: "")
}

/** Un codice scritto in un avviso e' questa fermata (il codice della palina, o l'id). */
private fun Fermata.eIl(codici: Set<String>): Boolean = codice in codici || id in codici

/**
 * Le stazioni dove i treni non arrivano con la linea ferma tra due stazioni: quelle
 * in mezzo, e il capolinea se la tratta finisce li'. Alle altre due punte i treni
 * arrivano dall'altra parte.
 */
private fun sullaTrattaFerma(a: AvvisoServizio, fermate: List<Fermata>): List<Fermata> {
    val (inizio, fine) = trattaChiusa(a.chiusura, fermate.map { it.nome }) ?: return emptyList()
    return fermate.filterIndexed { i, _ -> i in inizio + 1 until fine || (i == 0 && inizio == 0) || (i == fermate.lastIndex && fine == i) }
}

/**
 * Le fermate di [fermate] (il percorso di [lineaId] in una direzione) dove adesso
 * la linea non ferma. Se fossero tutte non vuol dire niente: vuoto.
 */
fun fermateSospeseDellaLinea(avvisi: List<AvvisoServizio>, lineaId: String, fermate: List<Fermata>, adesso: Long): List<FermataSospesa> {
    val miei = avvisi.filter { a -> a.attivo(adesso) && a.linee.any { it.equals(lineaId, ignoreCase = true) } }
    if (miei.isEmpty() || fermate.isEmpty()) return emptyList()
    val codici = miei.flatMap { fermateSaltate(it) }.toSet()
    val metro = miei.filter { it.effetto == EFFETTO_STAZIONE_CHIUSA || (it.effetto == 1 && it.chiusura.isNotEmpty()) }
    val saltate = fermate.filter { it.eIl(codici) }.map { it.id }.toSet()
    val chiuse = fermate.filter { f -> metro.any { diceChiusa(it, f.nome) } }.map { it.id }.toSet()
    val ferme = metro.filter { it.effetto == 1 }.flatMap { sullaTrattaFerma(it, fermate) }.map { it.id }.toSet() - chiuse
    val tutte = saltate + chiuse + ferme
    if (tutte.isEmpty() || tutte.size >= fermate.map { it.id }.toSet().size) return emptyList()
    val buone = fermate.filter { it.id !in tutte }
    return fermate.filter { it.id in tutte }.distinctBy { it.id }.map { f ->
        val vicina = buone.minByOrNull { distanzaMetri(f.lat, f.lon, it.lat, it.lon) }
        FermataSospesa(f.id, vicina, vicina?.let { distanzaMetri(f.lat, f.lon, it.lat, it.lon).toInt() } ?: 0, f.id in chiuse, f.id in ferme)
    }
}

/** Gli avvisi che dicono quali fermate si saltano: il feed, le notizie sulla metro e quelle sui bus. */
private suspend fun avvisiSulleFermate(): List<AvvisoServizio> = AvvisiRoma.tutti() + Infomobilita.avvisiFermate()

/** Per la schermata di una linea: le fermate sospese in quella [direzione] (vuoto senza rete). */
suspend fun fermateSospese(orario: Orario, lineaId: String, direzione: Int, adessoMs: Long): List<FermataSospesa> = try {
    if (!conAvvisi(lineaId)) {
        emptyList()
    } else {
        val avvisi = avvisiSulleFermate()
        withContext(dispatcherDati) { fermateSospeseDellaLinea(avvisi, lineaId, orario.fermateDelPercorso(lineaId, direzione), adessoMs / 1000) }
    }
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    emptyList()
}

/**
 * Per la schermata di una fermata, in cima: "Fermata saltata · 40, 64", con la
 * piu' vicina dove salire. Una scheda per ogni fermata vicina diversa.
 */
internal suspend fun avvisiFermataSospesa(orario: Orario, membri: List<String>, adesso: Long): List<SchedaAvviso> {
    val avvisi = avvisiSulleFermate()
    if (avvisi.isEmpty()) return emptyList()
    val trovate = withContext(dispatcherDati) {
        membri.flatMap { id ->
            orario.lineeAllaFermata(id).filter { conAvvisi(it.linea.id) && avvisi.any { a -> it.linea.id in a.linee } }.mapNotNull { l ->
                fermateSospeseDellaLinea(avvisi, l.linea.id, orario.fermateDelPercorso(l.linea.id, l.direzione), adesso)
                    // la tratta ferma la dice gia' l'avviso della linea, qui sotto
                    .firstOrNull { it.fermataId == id && !it.tratta }?.let { l.linea to it }
            }
        }
    }
    return trovate.groupBy { it.second.vicina?.id to it.second.stazione }.map { (chi, sue) ->
        val s = sue.first().second
        val linee = sue.map { nomeLineaPerTe(it.first.id, orario) }.distinct().sortedWith(compareBy({ it.length }, { it }))
        val titolo = s.vicina?.let { tx("Sali a {0}, a {1}", it.nome, testoMetri(s.metri.toDouble())) } ?: tx("Qui queste linee non fermano.")
        val tipo = if (s.stazione) tx("Stazione chiusa") else tx("Fermata saltata")
        SchedaAvviso(
            id = "sospesa-" + chi.first.orEmpty() + linee.joinToString("-"), titolo = titolo, testo = "", tipo = tipo, periodo = null, url = null,
            linee = linee, futuro = false, perVoce = listOf(tipo, linee.joinToString(", "), titolo).joinToString(". ") + ".",
        )
    }
}
