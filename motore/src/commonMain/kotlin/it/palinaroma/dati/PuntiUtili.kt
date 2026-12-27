package it.palinaroma.dati

import it.palinaroma.ponte.minutiAPiedi
import kotlin.math.roundToInt

/*
 * Nasoni, fontanelle, case dell'acqua e bagni pubblici: i piu' vicini a te o a una fermata.
 * I dati (OpenStreetMap, licenza ODbL) stanno dentro l'app: funziona anche senza rete.
 */

/** [paga] e [sedia] (la sedia a rotelle): 0 non si sa; [paga] 1 gratis, 2 a pagamento; [sedia] 1 si', 2 in parte, 3 no. */
data class PuntoUtile(
    /** "nasone", "fontanella", "casa", "bagno". */
    val tipo: String,
    val lat: Double,
    val lon: Double,
    val paga: Int = 0,
    val sedia: Int = 0,
    /** Solo per i clienti (di un bar, di un museo). */
    val clienti: Boolean = false,
)

/** Una riga dell'elenco. */
data class VocePunto(
    val tipo: String,
    val titolo: String,
    /** "120 m · 2 min a piedi". */
    val distanza: String,
    /** "gratis · accessibile", o vuoto. */
    val note: String,
    val metri: Int,
    val lat: Double,
    val lon: Double,
    val perVoce: String,
)

object TestiPunti {
    val TITOLO: String get() = tx("Acqua e bagni")
    val SPIEGAZIONE: String get() = tx("Nasoni, fontanelle e bagni pubblici più vicini. Funziona anche senza rete.")
    val ACQUA: String get() = tx("Acqua")
    val BAGNI: String get() = tx("Bagni")
    val NAVIGA: String get() = tx("Portami lì")
    val NESSUNO: String get() = tx("Niente entro un chilometro e mezzo.")
    val SENZA_POSIZIONE: String get() = tx("Per vedere i più vicini permetti la posizione, o apri «Acqua e bagni» da una fermata.")
    val FONTE: String get() = tx("Posizioni di OpenStreetMap ({0}): un nasone può essere chiuso o spostato.", giornoScritto())

    private fun giornoScritto(): String {
        val (a, m, _) = PUNTI_DEL.split('-').map { it.toInt() }
        return nomeMese(m) + " " + a
    }
}

object PuntiUtili {
    val acqua: List<PuntoUtile> by lazy {
        decodificaPolilinea(ACQUA_DOVE, 5).mapIndexed { i, p ->
            PuntoUtile(when (ACQUA_TIPI[i]) { 'n' -> "nasone"; 'c' -> "casa"; else -> "fontanella" }, p.lat, p.lon, paga = 0)
        }
    }
    val bagni: List<PuntoUtile> by lazy {
        decodificaPolilinea(BAGNI_DOVE, 5).mapIndexed { i, p ->
            val v = BAGNI_TIPI[i].code - 65
            PuntoUtile("bagno", p.lat, p.lon, paga = v % 3, sedia = v / 3 % 4, clienti = v >= 12)
        }
    }

    private fun di(cosa: String): List<PuntoUtile> = if (cosa == "bagni") bagni else acqua

    /** I piu' vicini a [lat], [lon] ([cosa]: "acqua" o "bagni"), al massimo [quanti] entro [raggio] metri. */
    fun vicini(cosa: String, lat: Double, lon: Double, quanti: Int = 20, raggio: Double = 1500.0): List<VocePunto> {
        if (lat.isNaN() || lon.isNaN()) return emptyList()
        return di(cosa).map { it to metriVicini(lat, lon, it.lat, it.lon) }.filter { it.second <= raggio }
            // un bagno solo per clienti vale meno di uno aperto a tutti poco piu' in la'
            .sortedBy { it.second + if (it.first.clienti) 250 else 0 }.take(quanti).map { (p, m) -> voceDelPunto(p, m) }
    }

    /** Il punto [p] toccato sulla mappa, con la distanza da [lat], [lon]. */
    fun voce(p: PuntoUtile, lat: Double, lon: Double): VocePunto = voceDelPunto(p, metriVicini(lat, lon, p.lat, p.lon))

    /** Quelli nel riquadro della mappa, al massimo [quanti] (i piu' vicini al centro). */
    fun visibili(cosa: String, latSu: Double, lonSinistra: Double, latGiu: Double, lonDestra: Double, quanti: Int = 150): List<PuntoUtile> {
        val clat = (latSu + latGiu) / 2
        val clon = (lonSinistra + lonDestra) / 2
        return di(cosa).filter { it.lat in latGiu..latSu && it.lon in lonSinistra..lonDestra }
            .sortedBy { metriVicini(clat, clon, it.lat, it.lon) }.take(quanti)
    }

    /** Per la schermata di una fermata: "Nasone a 40 m · bagno a 210 m", o null se non c'e' niente a meno di 300 metri. */
    fun vicinoAllaFermata(lat: Double, lon: Double): String? {
        val a = vicini("acqua", lat, lon, 1, 300.0).firstOrNull()
        val b = vicini("bagni", lat, lon, 1, 300.0).firstOrNull()
        return listOfNotNull(a, b).joinToString(" · ") { tx("{0} a {1}", it.titolo, testoMetri(it.metri.toDouble())) }.ifEmpty { null }
    }
}

fun titoloPunto(tipo: String): String = when (tipo) {
    "nasone" -> tx("Nasone")
    "casa" -> tx("Casa dell'acqua")
    "bagno" -> tx("Bagno pubblico")
    else -> tx("Fontanella")
}

private fun voceDelPunto(p: PuntoUtile, metri: Double): VocePunto {
    val titolo = titoloPunto(p.tipo)
    val distanza = tx("{0} · {1} min a piedi", testoMetri(metri), minutiAPiedi(metri))
    val note = listOfNotNull(
        tx("solo per i clienti").takeIf { p.clienti },
        when (p.paga) { 1 -> tx("gratis"); 2 -> tx("a pagamento"); else -> null }.takeIf { p.tipo == "bagno" },
        when (p.sedia) { 1 -> tx("accessibile in sedia a rotelle"); 2 -> tx("accessibile in parte"); 3 -> tx("non accessibile in sedia a rotelle"); else -> null },
    ).joinToString(" · ")
    return VocePunto(p.tipo, titolo, distanza, note, metri.roundToInt(), p.lat, p.lon, listOf(titolo, distanza, note).filter { it.isNotEmpty() }.joinToString(". "))
}
