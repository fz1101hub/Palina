package it.palinaroma.dati

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sqrt

/*
 * L'arrivo stimato dal GPS: quando un bus e' visto dal GPS ma la fonte non dice
 * quando arriva (Roma Mobilita' senza previsioni per quella corsa, i bus Cotral
 * di BusOne), invece dell'orario programmato si stima dalla sua posizione: la
 * strada che resta lungo le fermate della linea, a una velocita' media da bus
 * di citta' (fermate e semafori compresi).
 */

/** Velocita' media di un bus a Roma, soste comprese: circa 14 km/h. */
private const val VELOCITA_MEDIA = 3.9

/** Le strade non sono dritte: la distanza in linea d'aria tra le fermate si allunga di un quarto. */
private const val TORTUOSITA = 1.25

/** Oltre questa distanza dal percorso il bus e' altrove (deviazione, deposito, altra direzione). */
private const val LONTANO_DAL_PERCORSO = 400.0

/** Una stima troppo lontana dall'orario vuol dire che la corsa o il percorso non sono quelli giusti. */
private const val SCARTO_MASSIMO = 45 * 60L

/** Una posizione piu' vecchia non dice dov'e' il bus adesso. */
private const val POSIZIONE_BUONA = 300L

/** Entro questa distanza dalla prima fermata il bus e' ancora al capolinea. */
private const val AL_CAPOLINEA = 150.0

/** Il mezzo si vede davvero adesso: la posizione e' recente (o la fonte non dice di quando e'). [adesso] in secondi. */
fun posizioneRecente(mezzo: MezzoRT, adesso: Long): Boolean = mezzo.rilevato <= 0 || adesso - mezzo.rilevato <= 2 * POSIZIONE_BUONA

/**
 * L'indice della prossima fermata di [percorso] per un mezzo in ([lat], [lon]):
 * quella alla fine del tratto piu' vicino. Null se il mezzo e' lontano dal percorso.
 */
fun prossimaFermataSulPercorso(lat: Double, lon: Double, percorso: List<Fermata>): Int? {
    if (percorso.isEmpty()) return null
    if (percorso.size == 1) return 0.takeIf { distanzaMetri(lat, lon, percorso[0].lat, percorso[0].lon) <= LONTANO_DAL_PERCORSO }
    val kx = 111_320.0 * cos(radianti(lat))
    val ky = 110_540.0
    var migliore = -1
    var minimo = Double.POSITIVE_INFINITY
    var allaFine = false
    for (i in 0 until percorso.size - 1) {
        val ax = (percorso[i].lon - lon) * kx
        val ay = (percorso[i].lat - lat) * ky
        val dx = (percorso[i + 1].lon - percorso[i].lon) * kx
        val dy = (percorso[i + 1].lat - percorso[i].lat) * ky
        val lunghezza = dx * dx + dy * dy
        val t = if (lunghezza == 0.0) 0.0 else (-(ax * dx + ay * dy) / lunghezza).coerceIn(0.0, 1.0)
        val px = ax + t * dx
        val py = ay + t * dy
        val d = sqrt(px * px + py * py)
        if (d < minimo) {
            minimo = d
            migliore = i
            allaFine = t >= 1.0
        }
    }
    if (minimo > LONTANO_DAL_PERCORSO) return null
    // sul tratto i -> i+1 la prossima e' i+1; prima della prima fermata e' la prima
    val primaDellInizio = migliore == 0 && distanzaMetri(lat, lon, percorso[0].lat, percorso[0].lon) < 30.0
    return when {
        primaDellInizio -> 0
        allaFine -> (migliore + 1).coerceAtMost(percorso.size - 1)
        else -> migliore + 1
    }
}

/**
 * Quando [mezzo] arriva a [fermataId] lungo [percorso] (le fermate della sua
 * linea e direzione, in ordine), in secondi epoch; null se non si puo' dire (la
 * fermata non e' nel percorso, il bus e' lontano o l'ha gia' passata).
 * [programmato]: l'orario della corsa, per scartare stime senza senso e perche' un bus
 * fermo al capolinea non parte prima della sua ora.
 */
fun stimaArrivoGps(mezzo: MezzoRT, percorso: List<Fermata>, fermataId: String, adesso: Long, programmato: Long? = null): Long? {
    if (mezzo.lat == 0.0 && mezzo.lon == 0.0) return null
    if (mezzo.rilevato > 0 && adesso - mezzo.rilevato > POSIZIONE_BUONA) return null
    val arrivo = percorso.indexOfFirst { stessoCodice(it.id, fermataId) }.takeIf { it >= 0 } ?: return null
    val dalFeed = mezzo.fermataId.takeIf { it.isNotEmpty() }
        ?.let { id -> percorso.indexOfFirst { stessoCodice(it.id, id) } }?.takeIf { it >= 0 }
    val prossima = dalFeed ?: prossimaFermataSulPercorso(mezzo.lat, mezzo.lon, percorso) ?: return null
    if (prossima > arrivo) return null
    var metri = distanzaMetri(mezzo.lat, mezzo.lon, percorso[prossima].lat, percorso[prossima].lon)
    for (k in prossima until arrivo) {
        metri += distanzaMetri(percorso[k].lat, percorso[k].lon, percorso[k + 1].lat, percorso[k + 1].lon)
    }
    // dal momento del rilevamento (se recente), non da adesso: il bus nel frattempo e' andato avanti
    val da = mezzo.rilevato.takeIf { it in (adesso - 300)..adesso } ?: adesso
    val viaggio = maxOf(adesso, da + (metri * TORTUOSITA / VELOCITA_MEDIA).toLong())
    val alCapolinea = prossima <= 1 && distanzaMetri(mezzo.lat, mezzo.lon, percorso[0].lat, percorso[0].lon) <= AL_CAPOLINEA
    val stima = if (alCapolinea && programmato != null) maxOf(viaggio, programmato) else viaggio
    if (programmato != null && abs(stima - programmato) > SCARTO_MASSIMO) return null
    return stima
}
