package it.palinaroma.dati

import kotlinx.coroutines.withContext
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.daysUntil
import kotlinx.datetime.plus

/*
 * Il biglietto: "Ho timbrato" fa partire il conto alla rovescia, e nei tragitti si
 * legge se il BIT basta. Le regole sono quelle di ATAC (dicembre 2026): il BIT vale 100
 * minuti dalla prima timbratura, su bus e tram quante volte si vuole e una volta sola in
 * metro (cambiando linea) e sui treni; dentro Roma vale anche su Metromare, Termini-Centocelle,
 * Roma-Viterbo, bus Cotral e treni regionali di seconda classe, ma non per l'aeroporto di
 * Fiumicino. I prezzi non ci sono: cambiano, e li dice ATAC.
 */

/** I biglietti di Roma: il codice, il nome e quanto durano (0: fino alla fine del settimo giorno). */
data class TipoBiglietto(val codice: String, val nome: String, val minuti: Int, val spiegazione: String)

fun tipiBiglietto(): List<TipoBiglietto> = listOf(
    TipoBiglietto("BIT", tx("BIT · 100 minuti"), 100, tx("Bus e tram senza limiti, una sola corsa in metro.")),
    TipoBiglietto("24H", tx("Roma 24 ore"), 24 * 60, tx("Corse senza limiti per 24 ore.")),
    TipoBiglietto("48H", tx("Roma 48 ore"), 48 * 60, tx("Corse senza limiti per 48 ore.")),
    TipoBiglietto("72H", tx("Roma 72 ore"), 72 * 60, tx("Corse senza limiti per 72 ore.")),
    TipoBiglietto("CIS", tx("CIS · 7 giorni"), 0, tx("Fino alla mezzanotte del settimo giorno.")),
)

/** Un biglietto timbrato: quale e quando (millisecondi). */
data class BigliettoTimbrato(val tipo: String, val dal: Long) {
    val scade: Long
        get() {
            val t = tipiBiglietto().firstOrNull { it.codice == tipo } ?: return dal
            return if (t.minuti > 0) dal + t.minuti * 60_000L
            else secondiARoma(giornoARoma(dal).plus(DatePeriod(days = 7)), 0, 0) * 1000
        }

    fun valido(adessoMs: Long): Boolean = adessoMs < scade
}

object CodificaBiglietto {
    fun scrivi(b: BigliettoTimbrato?): String = if (b == null) "" else b.tipo + "|" + b.dal

    fun leggi(testo: String?): BigliettoTimbrato? {
        val (tipo, dal) = testo?.split('|')?.takeIf { it.size == 2 } ?: return null
        return BigliettoTimbrato(tipo, dal.toLongOrNull() ?: return null).takeIf { b -> tipiBiglietto().any { it.codice == b.tipo } }
    }
}

/** Il biglietto in Home e nelle impostazioni. */
data class CartaBiglietto(
    /** "BIT · 100 minuti". */
    val titolo: String,
    /** "52 min", "1 h 20 min", "2 giorni". */
    val resta: String,
    /** "Vale fino alle 19:12". */
    val sotto: String,
    /** Quanto ne resta, da 0 a 1. */
    val parte: Double,
    /** Sta per scadere: in evidenza. */
    val quasi: Boolean,
    val scade: Long,
    val perVoce: String,
)

object TestiBiglietto {
    val TITOLO: String get() = tx("Biglietto")
    val TIMBRATO: String get() = tx("Ho timbrato")
    val TOGLI: String get() = tx("Togli il biglietto")
    /** Un altro biglietto uguale mentre il primo vale ancora: il conto riparte. */
    val DI_NUOVO: String get() = tx("Ho timbrato di nuovo")
}

/** Null se il biglietto non c'e' o e' scaduto. */
fun cartaBiglietto(b: BigliettoTimbrato?, adessoMs: Long): CartaBiglietto? {
    if (b == null || !b.valido(adessoMs)) return null
    val nome = tipiBiglietto().first { it.codice == b.tipo }.nome
    // appena timbrato l'ora della schermata puo' essere indietro di qualche secondo
    val resta = (b.scade - adessoMs).coerceAtMost(b.scade - b.dal)
    val minuti = ((resta + 59_999) / 60_000).toInt()
    // il settimanale scade a mezzanotte: si contano i giorni del calendario, compreso oggi
    val aGiorni = tipiBiglietto().first { it.codice == b.tipo }.minuti <= 0
    val giorni = if (aGiorni) giornoARoma(adessoMs).daysUntil(giornoARoma(b.scade)) else minuti / 1440
    val testo = if (minuti >= 48 * 60) txn("{0} giorno", "{0} giorni", giorni.coerceAtMost(7)) else testoDurata(minuti * 60)
    val fino = if (giornoARoma(b.scade) == giornoARoma(adessoMs)) tx("Vale fino alle {0}", oraARoma(b.scade)) else tx("Vale fino a {0}", giornoEOra(b.scade, adessoMs))
    val totale = (b.scade - b.dal).coerceAtLeast(1)
    return CartaBiglietto(
        nome, testo, fino, (resta.toDouble() / totale).coerceIn(0.0, 1.0), resta <= anticipoScadenza(b), b.scade,
        "$nome. " + tx("Resta: {0}.", testo) + " $fino.",
    )
}

/** Quanto prima della scadenza avvisare: 15 minuti per il BIT, un'ora per gli altri. */
private fun anticipoScadenza(b: BigliettoTimbrato): Long = if (b.tipo == "BIT") 15 * 60_000L else 60 * 60_000L

/** La notifica prima della scadenza: quando, titolo e testo. */
data class AvvisoBiglietto(
    val quando: Long,
    val titolo: String,
    val testo: String,
    /** Fin quando ha senso dirlo. */
    val fino: Long,
    /** Per l'abbonamento: quanti giorni prima dell'ultimo (cambiando la scelta non si confondono). */
    val giorniPrima: Int = 0,
)

const val ID_BIGLIETTO = "biglietto"

/** [minuti]: quanto prima, scelto nelle Impostazioni (0: come sempre, [anticipoScadenza]). */
fun avvisoBiglietto(b: BigliettoTimbrato?, adessoMs: Long, minuti: Int = 0): AvvisoBiglietto? {
    if (b == null) return null
    val quando = b.scade - if (minuti > 0) minuti * 60_000L else anticipoScadenza(b)
    if (quando <= adessoMs) return null
    val testo = if (b.tipo == "BIT") tx("Scade alle {0}. Se devi ancora cambiare, sali prima e timbra di nuovo: vale fino alla fine di quella corsa.", oraARoma(b.scade))
    else tx("Scade alle {0}.", oraARoma(b.scade))
    return AvvisoBiglietto(quando, tx("Il biglietto sta per scadere"), testo, b.scade)
}

// --- che biglietto serve per un tragitto

/** [codice]: "bit", "due" (due BIT), "regionale", "treno", "mio" (quello timbrato basta). */
data class BigliettoTragitto(val codice: String, val testo: String)

private val AEROPORTO = Regex("fiumicino aeroporto|leonardo express|aeroporto di fiumicino|fco")
private val ALTRO_TRENO = setOf("HIGHSPEED_RAIL", "LONG_DISTANCE", "NIGHT_RAIL", "COACH")

/** I minuti a piedi oltre i quali due metro sono due corse: per cambiare linea non si esce dai tornelli. */
private const val CAMBIO_IN_STAZIONE_S = 6 * 60

/** Quante volte si entra in metro (o in treno: [modi]) nel tragitto, contando una volta i cambi in stazione. */
private fun ingressi(t: Tragitto, modi: Set<String>): Int {
    var n = 0
    var dentro = false
    for ((i, tr) in t.tratti.withIndex()) {
        // dopo una sosta si rientra: e' un'altra corsa
        if (i == t.sosta?.tratto) dentro = false
        when {
            !tr.aPiedi && famigliaMezzo(tr.modo) in modi -> {
                if (!dentro) n++
                dentro = true
            }
            tr.aPiedi && tr.durata <= CAMBIO_IN_STAZIONE_S -> Unit
            else -> dentro = false
        }
    }
    return n
}

/** [dentroRoma]: una fermata e' nel territorio del biglietto di Roma. */
fun bigliettoPerTragitto(t: Tragitto, dentroRoma: (Tappa) -> Boolean, timbrato: BigliettoTimbrato?, abbonamento: Abbonamento? = null): BigliettoTragitto? {
    val mezzi = t.mezzi
    if (mezzi.isEmpty()) return null
    val abbonato = abbonamento?.takeIf { it.valido(mezzi.last().partenza) }
    if (mezzi.any { m -> AEROPORTO.containsMatchIn(normalizza(m.linea + " " + m.da.nome + " " + m.a.nome)) && famigliaMezzo(m.modo) == "RAIL" }) {
        return BigliettoTragitto(
            "treno",
            if (abbonato != null) tx("Per l'aeroporto di Fiumicino serve il biglietto del treno: l'abbonamento di Roma non vale.")
            else tx("Per l'aeroporto di Fiumicino serve il biglietto del treno: il BIT non vale."),
        )
    }
    if (mezzi.any { modoTransitous(it.modo) in ALTRO_TRENO }) return BigliettoTragitto("treno", tx("Serve anche il biglietto del treno o del pullman."))
    val fuori = mezzi.any { m ->
        val rete = Rete.daTransitous(m.lineaId)
        val sempreRoma = rete == Rete.ROMA || (rete == Rete.COTRAL_TRENI && m.linea in setOf("Metromare", "Roma Nord"))
        !sempreRoma && !(dentroRoma(m.da) && dentroRoma(m.a))
    }
    if (abbonato != null) {
        // quello del Lazio dipende dalle zone scelte: non si dice niente che potrebbe essere sbagliato
        return if (fuori && !abbonato.lazio) BigliettoTragitto("regionale", tx("Esce da Roma: per quel pezzo l'abbonamento di Roma non vale.")) else null
    }
    if (fuori) return BigliettoTragitto("regionale", tx("Esce da Roma: il BIT non basta, serve un biglietto regionale (BIRG) o quello della tratta."))
    // conta l'ultima volta che si sale: timbrando li' il BIT vale fino alla fine di quella corsa
    val minuti = ((mezzi.last().partenza - mezzi.first().partenza) / 60_000).toInt()
    val metro = ingressi(t, setOf("SUBWAY"))
    val treno = ingressi(t, setOf("RAIL"))
    // con un BIT solo, anche gia' timbrato, in metro e in treno si entra una volta sola
    val nonBastaUno = (timbrato == null || timbrato.tipo == "BIT") && (metro > 1 || treno > 1)
    if (timbrato != null && !nonBastaUno && timbrato.dal <= t.partenza + 60_000 && mezzi.last().partenza < timbrato.scade) {
        val gia = when {
            timbrato.tipo != "BIT" -> ""
            metro > 0 && treno > 0 -> " " + tx("Se l'hai già usato in metro o in treno ne serve un altro.")
            metro > 0 -> " " + tx("Se l'hai già usato in metro ne serve un altro.")
            treno > 0 -> " " + tx("Se l'hai già usato in treno ne serve un altro.")
            else -> ""
        }
        return BigliettoTragitto("mio", tx("Il tuo biglietto basta: vale fino alle {0}.", oraARoma(timbrato.scade)) + gia)
    }
    return when {
        metro > 1 -> BigliettoTragitto("due", tx("Servono due BIT: con uno si entra in metro una volta sola."))
        treno > 1 -> BigliettoTragitto("due", tx("Servono due BIT: con uno si prende il treno una volta sola."))
        minuti >= 100 -> BigliettoTragitto("due", tx("Un BIT può scadere prima dell'ultimo cambio: dura 100 minuti."))
        else -> BigliettoTragitto("bit", tx("Basta un BIT."))
    }
}

/** Vicino a una fermata di ATAC o Roma TPL si e' dentro Roma (Ciampino no: ci arrivano due bus, ma e' un altro comune). */
private fun dentroRoma(orario: Orario, tappa: Tappa): Boolean {
    if (tappa.lat.isNaN() || "ciampino" in normalizza(tappa.nome)) return false
    return orario.fermateVicine(tappa.lat, tappa.lon, 450.0).any { (f, _) -> Rete.di(f.id) == Rete.ROMA }
}

suspend fun bigliettoDelTragitto(t: Tragitto, orario: Orario, timbrato: BigliettoTimbrato?, abbonamento: Abbonamento?): BigliettoTragitto? = withContext(dispatcherDati) {
    runCatching { bigliettoPerTragitto(t, { dentroRoma(orario, it) }, timbrato, abbonamento) }.getOrNull()
}
