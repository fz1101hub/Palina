package it.palinaroma.dati

import it.palinaroma.ponte.TrattoViaggio
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.PI

/*
 * L'uscita della metro piu' vicina a dove si va dopo. Le posizioni (OpenStreetMap, ODbL) stanno dentro
 * l'app, ma le lettere delle uscite quasi non ci sono: si dice la strada su cui sbucano. Se di una
 * stazione se ne conosce una sola, o se una vale l'altra, non si dice niente.
 */

data class UscitaMetro(
    val lat: Double,
    val lon: Double,
    /** La strada su cui sbuca, vuota se non si sa. */
    val strada: String,
    /** "T4" (solo a Termini), di solito vuota. */
    val lettera: String,
    /** La sedia a rotelle: 0 non si sa, 1 si', 2 in parte, 3 no. */
    val sedia: Int,
)

/** L'uscita da prendere, pronta da mostrare. */
data class UscitaConsigliata(
    /** "Esci su Via Cipro", "Esci su Viale Giulio Cesare, lato ovest". */
    val testo: String,
    val lat: Double,
    val lon: Double,
)

object UsciteMetro {
    /** Fin dove un'uscita puo' essere di questa stazione. */
    private const val INTORNO = 330.0

    /** Quanti metri si devono risparmiare perche' valga la pena dirlo. */
    private const val VALE_LA_PENA = 60.0

    val tutte: List<UscitaMetro> by lazy {
        val strade = USCITE_STRADE.split('|')
        val lettere = USCITE_LETTERE.split('|')
        decodificaPolilinea(USCITE_DOVE, 5).mapIndexed { i, p ->
            UscitaMetro(p.lat, p.lon, strade.getOrElse(i) { "" }, lettere.getOrElse(i) { "" }, USCITE_SEDIA[i].digitToInt())
        }
    }

    /** Le uscite della stazione in [lat], [lon]: quelle che non sono piu' vicine a un'altra stazione della metro. */
    fun della(lat: Double, lon: Double): List<UscitaMetro> {
        if (lat.isNaN() || lon.isNaN()) return emptyList()
        val altre = PuntiUtili.biglietti.filter { it.tipo == "metro" && metriVicini(lat, lon, it.lat, it.lon) in 200.0..1500.0 }
        return tutte.filter { u ->
            val m = metriVicini(lat, lon, u.lat, u.lon)
            m <= INTORNO && altre.none { metriVicini(it.lat, it.lon, u.lat, u.lon) < m }
        }
    }

    /**
     * L'uscita per andare da questa stazione a [meta]. Con [sedia] solo tra quelle segnate come
     * accessibili: se non se ne conosce nessuna e' null, meglio niente che un'uscita con le scale.
     */
    fun per(lat: Double, lon: Double, meta: Punto, sedia: Boolean): UscitaConsigliata? {
        val qui = della(lat, lon)
        val buone = qui.filter { (!sedia || it.sedia == 1) && it.strada.isNotEmpty() && it.strada != "Capolinea" }
        if (buone.isEmpty() || (qui.size < 2 && !sedia)) return null
        fun lontana(u: UscitaMetro) = metriVicini(u.lat, u.lon, meta.lat, meta.lon)
        val scelta = buone.minBy { lontana(it) }
        if (!sedia && qui.maxOf { lontana(it) } - lontana(scelta) < VALE_LA_PENA) return null
        // due uscite lontane sulla stessa strada: si dice da che parte
        val stesse = qui.filter { it.strada == scelta.strada && metriVicini(it.lat, it.lon, scelta.lat, scelta.lon) > 40 }
        val lato = if (stesse.isEmpty()) null else lato(scelta, stesse)
        val dove = if (scelta.lettera.isEmpty()) scelta.strada else scelta.lettera + " · " + scelta.strada
        val testo = if (lato == null) tx("Esci su {0}", dove) else tx("Esci su {0}, lato {1}", dove, lato)
        return UscitaConsigliata(if (sedia) testo + " · " + tx("accessibile in sedia a rotelle") else testo, scelta.lat, scelta.lon)
    }

    private fun lato(u: UscitaMetro, altre: List<UscitaMetro>): String {
        val su = u.lat - altre.map { it.lat }.average()
        val destra = (u.lon - altre.map { it.lon }.average()) * cos(u.lat * PI / 180)
        return if (abs(su) > abs(destra)) { if (su > 0) tx("nord") else tx("sud") } else if (destra > 0) tx("est") else tx("ovest")
    }
}

/** Lo stesso per un viaggio guidato, dove dei mezzi si sa la linea di Transitous. */
fun uscitaDelViaggio(tratti: List<TrattoViaggio>, i: Int, sedia: Boolean): UscitaConsigliata? {
    fun metro(t: TrattoViaggio) = !t.aPiedi && codiceDaTransitous(t.lineaId) in LineeFerro.METRO
    val qui = tratti.getOrNull(i)?.takeIf { metro(it) } ?: return null
    val dopo = tratti.drop(i + 1).firstOrNull { !it.aPiedi }
    // due pezzi a piedi di fila: in mezzo c'e' la sosta ("Passa per..."), e si va prima li'
    val sosta = tratti.getOrNull(i + 1)?.takeIf { it.aPiedi && tratti.getOrNull(i + 2)?.aPiedi == true }
    if (dopo != null && metro(dopo) && sosta == null) return null
    val meta = sosta?.a ?: dopo?.da ?: tratti.last().a
    if (metriVicini(qui.a.lat, qui.a.lon, meta.lat, meta.lon) < 80) return null
    return UsciteMetro.per(qui.a.lat, qui.a.lon, Punto(meta.lat, meta.lon), sedia)
}

/**
 * Per il tratto numero [i] di [t]: l'uscita da prendere scendendo dalla metro, verso la meta o la
 * prossima fermata. Null se non e' la metro, se si cambia restando sotto terra o se non si sa.
 */
fun uscitaDelTratto(t: Tragitto, i: Int, sedia: Boolean): UscitaConsigliata? {
    val qui = t.tratti.getOrNull(i)?.takeIf { it.modo == "SUBWAY" || it.modo == "METRO" } ?: return null
    // con una sosta in mezzo si va prima li'
    val resto = t.tratti.subList(i + 1, t.sosta?.tratto?.takeIf { it > i } ?: t.tratti.size)
    val dopo = resto.firstOrNull { !it.aPiedi }
    if (dopo != null && (dopo.modo == "SUBWAY" || dopo.modo == "METRO")) return null
    val meta = dopo?.da ?: resto.lastOrNull()?.a ?: qui.a
    // la meta accanto alla stazione: qualunque uscita va bene
    if (metriVicini(qui.a.lat, qui.a.lon, meta.lat, meta.lon) < 80) return null
    return UsciteMetro.per(qui.a.lat, qui.a.lon, Punto(meta.lat, meta.lon), sedia)
}
