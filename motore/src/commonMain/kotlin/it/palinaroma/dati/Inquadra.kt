package it.palinaroma.dati

/*
 * "Inquadra la palina": la fotocamera legge il numero scritto sulla fermata e si aprono i tempi.
 * Le app danno qui i testi che il telefono riconosce (tutto nel telefono, nessuna foto si salva
 * o si manda); qui si decide quale fermata e'.
 */

object TestiInquadra {
    val TITOLO: String get() = tx("Inquadra la palina")
    val SPIEGAZIONE: String get() = tx("Punta la fotocamera sul numero di cinque cifre scritto sulla fermata.")
    val PRIVACY: String get() = tx("Le immagini restano nel telefono: non si salvano e non si mandano.")
    val PERMESSO: String get() = tx("Per leggere il numero serve la fotocamera.")
    val CONSENTI: String get() = tx("Usa la fotocamera")
    val NON_DISPONIBILE: String get() = tx("Su questo dispositivo la fotocamera non legge i testi: scrivi il numero.")
    val SCRIVI: String get() = tx("Scrivi il numero")
    val LONTANA: String get() = tx("È lontana da te: è questa?")
    val APRI: String get() = tx("Apri questa fermata")
}

/** La fermata letta. [sicura]: si apre da sola; se no si chiede ("E' questa?"). */
data class PalinaLetta(val fermataId: String, val numero: String, val nome: String, val sicura: Boolean)

// i numeri delle paline sono di cinque cifre; quelle di alcune corsie della metro e dei depositi hanno lettere, non si leggono
private val NUMERO_PALINA = Regex("(?<![0-9])[0-9]{5}(?![0-9])")

/** I numeri di cinque cifre in un testo riconosciuto (o in un codice QR), anche con le lettere scambiate per cifre. */
fun numeriDiPalina(testo: String): List<String> {
    val trovati = NUMERO_PALINA.findAll(testo).map { it.value }.toMutableList()
    // "7O1O1", "70l01": la O e la l lette al posto dello 0 e dell'1; solo in una parola che e' quasi tutta cifre
    for (parola in testo.split(' ', '\n', '\t', ':', '.', ',', ';', '-', '/')) {
        if (parola.length != 5 || parola.count { it.isDigit() } !in 3..4) continue
        val corretta = parola.map { c -> when (c) { 'O', 'o', 'D', 'Q' -> '0'; 'I', 'l', '|', 'i' -> '1'; 'S' -> '5'; 'B' -> '8'; 'Z' -> '2'; else -> c } }.joinToString("")
        if (corretta.all { it.isDigit() }) trovati += corretta
    }
    return trovati.distinct()
}

/** Entro quanti metri la fermata letta e' di sicuro quella che si ha davanti. */
private const val DAVANTI_M = 400.0

/** Quante volte si deve leggere lo stesso numero: una sola lettura puo' sbagliare una cifra. */
private const val LETTURE = 2

/** Una fermata lontana (o senza sapere dove si e') si propone solo dopo averla letta piu' volte. */
private const val LETTURE_LONTANA = 4

/** Tiene il conto delle letture mentre la fotocamera e' aperta. */
class Inquadratura(private val orario: Orario) {
    private val volte = HashMap<String, Int>()
    private val fermate = HashMap<String, Fermata?>()

    /**
     * I testi letti in un fotogramma, e dove si e' (NaN se non si sa). La fermata quando si e' sicuri,
     * null finche' non lo si e'.
     */
    fun guarda(testi: List<String>, lat: Double, lon: Double): PalinaLetta? {
        val numeri = testi.flatMap { numeriDiPalina(it) }.distinct()
        val valide = numeri.mapNotNull { n ->
            // anche "non esiste" si ricorda: un altro numero nell'inquadratura non si ricerca a ogni fotogramma
            if (n !in fermate) fermate[n] = runCatching { orario.fermataConNumero(n) }.getOrNull()
            fermate[n]?.let { n to it }
        }
        for ((n, _) in valide) volte[n] = (volte[n] ?: 0) + 1
        val conPosizione = !lat.isNaN() && !lon.isNaN()
        fun metri(f: Fermata) = if (conPosizione) metriVicini(lat, lon, f.lat, f.lon) else Double.MAX_VALUE
        val vicina = valide.filter { (n, f) -> metri(f) <= DAVANTI_M && volte.getValue(n) >= LETTURE }.minByOrNull { metri(it.second) }
        if (vicina != null) return vicina.let { (n, f) -> PalinaLetta(f.id, n, f.nome, true) }
        // senza sapere dove si e' (o lontano) si chiede; se nel fotogramma ce ne sono due non si sceglie
        val (n, f) = valide.singleOrNull() ?: return null
        if (volte.getValue(n) < LETTURE_LONTANA) return null
        return PalinaLetta(f.id, n, f.nome, false)
    }

    /** "No, non e' questa": si ricomincia a contare. */
    fun ricomincia() = volte.clear()
}
