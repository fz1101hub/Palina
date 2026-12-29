package it.palinaroma.dati

import it.palinaroma.ponte.minutiAPiedi
import kotlin.math.roundToInt

/*
 * Nasoni, fontanelle, case dell'acqua, bagni pubblici, posteggi dei taxi e dove si comprano i biglietti: i piu'
 * vicini a te o a una fermata.
 * I dati (OpenStreetMap, licenza ODbL) stanno dentro l'app: funziona anche senza rete.
 */

/** [paga] e [sedia] (la sedia a rotelle): 0 non si sa; [paga] 1 gratis, 2 a pagamento; [sedia] 1 si', 2 in parte, 3 no. */
data class PuntoUtile(
    /** "nasone", "fontanella", "casa", "bagno", "taxi"; per i biglietti "metro", "macchinetta", "biglietteria", "tabacchi", "edicola". */
    val tipo: String,
    val lat: Double,
    val lon: Double,
    val paga: Int = 0,
    val sedia: Int = 0,
    /** Solo per i clienti (di un bar, di un museo). */
    val clienti: Boolean = false,
    /** Il nome di un posteggio dei taxi ("Tritone"), di una stazione o di un negozio, se si sa. */
    val nome: String = "",
) {
    /** Tabaccai ed edicole di solito vendono i biglietti, ma nessuna fonte lo dice negozio per negozio. */
    val forse: Boolean get() = tipo == "tabacchi" || tipo == "edicola"
}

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
    val TITOLO: String get() = tx("Acqua, bagni, taxi, biglietti")
    val SPIEGAZIONE: String get() = tx("Nasoni, bagni pubblici, posteggi dei taxi e dove comprare i biglietti. Funziona anche senza rete.")
    val ACQUA: String get() = tx("Acqua")
    val BAGNI: String get() = tx("Bagni")
    val TAXI: String get() = tx("Taxi")
    val BIGLIETTI: String get() = tx("Biglietti")
    val DOVE_BIGLIETTI: String get() = tx("Dove comprare il biglietto")
    /** Sopra l'elenco dei biglietti: spesso non serve comprarne uno. */
    val BIGLIETTI_NOTA: String get() = tx("In metro, sui bus e sui tram puoi pagare anche avvicinando la carta o il telefono al lettore: non serve comprare il biglietto prima.")
    /** Il pulsante che apre il telefono col numero unico di Roma Capitale. */
    val CHIAMA: String get() = tx("Chiama un taxi: {0}", NUMERO_TAXI)
    val CHIAMA_NOTA: String get() = tx("È il numero unico di Roma Capitale: di' chiaramente via e numero civico. Vale dentro Roma.")
    val TAXI_VICINO: String get() = tx("Il taxi più vicino")
    val NAVIGA: String get() = tx("Portami lì")
    val NESSUNO: String get() = tx("Niente entro un chilometro e mezzo.")
    val SENZA_POSIZIONE: String get() = tx("Per vedere i più vicini permetti la posizione, o apri questa schermata da una fermata.")
    fun fonte(cosa: String): String =
        if (cosa == PuntiUtili.BIGLIETTI) tx("Posizioni di OpenStreetMap ({0}). Tabaccai ed edicole di solito vendono i biglietti, ma non è sicuro: qualcuno può averli finiti o aver chiuso.", giornoScritto())
        else if (cosa == PuntiUtili.TAXI) tx("Posteggi segnati su OpenStreetMap ({0}): qualcuno manca, o può essere spostato. Non dicono se c'è un taxi.", giornoScritto())
        else tx("Posizioni di OpenStreetMap ({0}): un nasone può essere chiuso o spostato.", giornoScritto())
    fun nessuno(cosa: String): String = if (cosa == PuntiUtili.TAXI) tx("Nessun posteggio entro tre chilometri: chiama lo {0}.", NUMERO_TAXI) else NESSUNO

    private fun giornoScritto(): String {
        val (a, m, _) = PUNTI_DEL.split('-').map { it.toInt() }
        return nomeMese(m) + " " + a
    }
}

/** Il numero unico dei taxi di Roma Capitale (turismoroma.it). */
const val NUMERO_TAXI = "060609"

object PuntiUtili {
    const val ACQUA = "acqua"
    const val BAGNI = "bagni"
    const val TAXI = "taxi"
    const val BIGLIETTI = "biglietti"

    /** Quanto deve essere piu' vicino un tabaccaio o un'edicola per venire prima di chi vende di sicuro. */
    private const val INCERTO = 400

    val taxi: List<PuntoUtile> by lazy {
        val nomi = TAXI_NOMI.split('|')
        decodificaPolilinea(TAXI_DOVE, 5).mapIndexed { i, p -> PuntoUtile("taxi", p.lat, p.lon, nome = nomi.getOrElse(i) { "" }) }
    }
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

    val biglietti: List<PuntoUtile> by lazy {
        val nomi = VENDITE_NOMI.split('|')
        decodificaPolilinea(VENDITE_DOVE, 5).mapIndexed { i, p ->
            val tipo = when (VENDITE_TIPI[i]) { 'm' -> "metro"; 'a' -> "macchinetta"; 'b' -> "biglietteria"; 't' -> "tabacchi"; else -> "edicola" }
            PuntoUtile(tipo, p.lat, p.lon, nome = nomi.getOrElse(i) { "" })
        }
    }

    private fun di(cosa: String): List<PuntoUtile> = when (cosa) {
        BIGLIETTI -> biglietti
        BAGNI -> bagni
        TAXI -> taxi
        else -> acqua
    }

    /** Fin dove cercare: i posteggi dei taxi sono pochi. */
    fun raggio(cosa: String): Double = if (cosa == TAXI) 3000.0 else 1500.0

    /** I piu' vicini a [lat], [lon] ([cosa]: "acqua", "bagni" o "taxi"), al massimo [quanti] entro [raggio] metri. */
    fun vicini(cosa: String, lat: Double, lon: Double, quanti: Int = 20, raggio: Double = raggio(cosa)): List<VocePunto> {
        if (lat.isNaN() || lon.isNaN()) return emptyList()
        return di(cosa).map { it to metriVicini(lat, lon, it.lat, it.lon) }.filter { it.second <= raggio }
            // un bagno solo per clienti vale meno di uno aperto a tutti poco piu' in la'
            .sortedBy { it.second + (if (it.first.clienti) 250 else 0) + if (it.first.forse) INCERTO else 0 }.take(quanti).map { (p, m) -> voceDelPunto(p, m) }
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

    /** Per la schermata di una fermata: "Nasone a 40 m · Bagno pubblico a 210 m · Posteggio taxi a 90 m", o null se non c'e' niente a meno di 300 metri. */
    fun vicinoAllaFermata(lat: Double, lon: Double): String? {
        val a = vicini("acqua", lat, lon, 1, 300.0).firstOrNull()
        val b = vicini("bagni", lat, lon, 1, 300.0).firstOrNull()
        val t = vicini("taxi", lat, lon, 1, 300.0).firstOrNull()?.copy(titolo = titoloPunto("taxi"))
        return listOfNotNull(a, b, t).joinToString(" · ") { tx("{0} a {1}", it.titolo, testoMetri(it.metri.toDouble())) }.ifEmpty { null }
    }
}

fun titoloPunto(tipo: String): String = when (tipo) {
    "nasone" -> tx("Nasone")
    "casa" -> tx("Casa dell'acqua")
    "bagno" -> tx("Bagno pubblico")
    "taxi" -> tx("Posteggio taxi")
    "metro" -> tx("Stazione della metro")
    "macchinetta" -> tx("Macchinetta dei biglietti")
    "biglietteria" -> tx("Biglietteria")
    "tabacchi" -> tx("Tabaccaio")
    "edicola" -> tx("Edicola")
    else -> tx("Fontanella")
}

private fun voceDelPunto(p: PuntoUtile, metri: Double): VocePunto {
    val titolo = titoloPunto(p.tipo) + if (p.nome.isEmpty()) "" else " · " + p.nome
    val distanza = tx("{0} · {1} min a piedi", testoMetri(metri), minutiAPiedi(metri))
    val note = listOfNotNull(
        tx("solo per i clienti").takeIf { p.clienti },
        when { p.tipo == "metro" -> tx("macchinette dentro la stazione"); p.forse -> tx("di solito li vende"); else -> null },
        when (p.paga) { 1 -> tx("gratis"); 2 -> tx("a pagamento"); else -> null }.takeIf { p.tipo == "bagno" },
        when (p.sedia) { 1 -> tx("accessibile in sedia a rotelle"); 2 -> tx("accessibile in parte"); 3 -> tx("non accessibile in sedia a rotelle"); else -> null },
    ).joinToString(" · ")
    return VocePunto(p.tipo, titolo, distanza, note, metri.roundToInt(), p.lat, p.lon, listOf(titolo, distanza, note).filter { it.isNotEmpty() }.joinToString(". "))
}
