package it.palinaroma.dati

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/*
 * Le linee FL nei tragitti. Transitous chiama i treni regionali di Trenitalia
 * con la categoria ("R", "RV"), uguale per tutte le FL: cosi' non si potrebbe
 * evitare solo la FL1. Le FL si riconoscono dalle stazioni che sono solo loro
 * (Fiumicino Aeroporto e' la FL1, Bracciano la FL3, Nettuno la FL8...): prima
 * quelle del pezzo fatto in treno e della destinazione, e se non bastano (da
 * Ciampino a Termini passano la FL4 e la FL6) tutte quelle della corsa, chieste
 * a Transitous una volta per treno. Se non si capisce resta la categoria.
 */

/**
 * Le stazioni (anche solo una parte del nome) dove ferma una sola FL, con i nomi come
 * li scrive Trenitalia su Transitous ("S.SEVERA", "MARINO", "SETTE BAGNI"). Controllate
 * ogni settimana con le corse vere (strumenti/stazioni_fl.py): le stazioni dove fermano
 * due FL non ci sono (da Nomentana a Fara Sabina passano la FL1 e i treni della FL3
 * che proseguono, da Termini a Ciampino la FL4 e la FL6, a San Pietro la FL3 e la FL5).
 */
private val STAZIONI_FL: Map<String, List<String>> = mapOf(
    "FL1" to listOf(
        "fiumicino aeroporto", "parco leonardo", "fiera di roma", "ponte galeria", "muratella", "magliana",
        "villa bonelli", "sette bagni", "poggio mirteto", "gavignano", "stimigliano", "collevecchio",
        "civita castellana", "gallese in teverina", "orte",
    ),
    "FL2" to listOf(
        "prenestina", "serenissima", "palmiro togliatti", "tor sapienza", "la rustica", "ponte di nona", "lunghezza",
        "tivoli terme", "guidonia", "marcellina", "tivoli", "mandela",
    ),
    "FL3" to listOf(
        "quattro venti", "vigna clara", "valle aurelia", "balduina", "appiano", "monte mario", "gemelli", "s filippo neri", "ottavia",
        "ipogeo degli ottavi", "la storta", "la giustiniana", "olgiata", "cesano", "anguillara", "vigna di valle",
        "bracciano", "manziana", "oriolo", "capranica", "tre croci", "vetralla", "viterbo",
    ),
    "FL4" to listOf(
        "capannelle", "frascati", "marino", "castel gandolfo", "albano laziale", "casabianca", "s maria delle mole", "pavona", "cancelliera", "cecchina", "lanuvio",
        "s gennaro", "s eurosia", "velletri",
    ),
    "FL5" to listOf(
        "aurelia", "maccarese", "torre in pietra", "palidoro", "marina di cerveteri", "ladispoli", "s severa",
        "s marinella", "civitavecchia",
    ),
    "FL6" to listOf(
        "tor vergata", "colle mattia", "colonna", "zagarolo", "labico", "valmontone", "colleferro", "anagni", "sgurgola",
        "ferentino", "frosinone", "ceccano", "ceprano", "roccasecca", "cassino",
    ),
    "FL7" to listOf(
        "cisterna", "latina", "sezze", "priverno", "monte s biagio", "fondi", "itri", "formia", "minturno",
        "sessa aurunca",
    ),
    "FL8" to listOf("aprilia", "campo di carne", "padiglione", "lavinio", "villa claudia", "marechiaro", "anzio", "nettuno"),
)

/**
 * Le citta' dove arrivano i regionali che fanno un pezzo della strada di una FL (Roma-Firenze
 * e Roma-Ancona passano da Orte, Roma-Pisa da Civitavecchia): quei treni non sono una FL.
 */
private val FUORI_DALLE_FL = listOf(
    "firenze", "arezzo", "chiusi", "orvieto", "terontola", "perugia", "assisi", "foligno", "spoleto", "terni", "fabriano",
    "falconara", "ancona", "pisa", "livorno", "grosseto", "orbetello", "montalto", "tarquinia", "napoli", "aversa", "caserta",
    "benevento", "isernia", "boiano", "campobasso", "avezzano", "sulmona", "chieti", "pescara",
)

/** Le FL che non passano da Roma Termini (li' ci sono altri regionali per Orte e Viterbo). */
private val NON_A_TERMINI = setOf("FL1", "FL3")

private val FIRME_FL: List<Pair<String, String>> = STAZIONI_FL.flatMap { (fl, nomi) -> nomi.map { " $it " to fl } }

/** La FL dei nomi di stazione [stazioni], se ce n'e' una sola possibile; null se non si capisce. */
fun lineaFL(stazioni: Collection<String>): String? {
    val voti = HashMap<String, Int>()
    val nomi = stazioni.map { " " + normalizza(it) + " " }
    if (nomi.any { n -> FUORI_DALLE_FL.any { n.contains(" $it ") } }) return null
    for (n in nomi) {
        // il nome piu' lungo che c'e': "Valle Aurelia" e' la FL3, non "Aurelia" della FL5
        val trovate = FIRME_FL.filter { (firma, _) -> n.contains(firma) }
        val lunghezza = trovate.maxOfOrNull { it.first.length } ?: continue
        trovate.filter { it.first.length == lunghezza }.map { it.second }.distinct().forEach { voti[it] = (voti[it] ?: 0) + 1 }
    }
    val migliore = voti.maxByOrNull { it.value } ?: return null
    if (migliore.key in NON_A_TERMINI && nomi.any { it.contains(" roma termini ") }) return null
    return migliore.key.takeIf { voti.count { it.value == migliore.value } == 1 }
}

/** Un treno regionale di Trenitalia (non le Frecce, gli Intercity o i treni Cotral). */
fun regionaleTrenitalia(t: Tratto): Boolean =
    !t.aPiedi &&
        (Rete.daTransitous(t.lineaId) == Rete.TRENITALIA || t.corsaId.contains("_" + Rete.TRENITALIA.datiTransitous + "_") ||
            t.gestore.contains("Trenitalia", ignoreCase = true)) &&
        modoTransitous(t.modo) in setOf("REGIONAL_RAIL", "SUBURBAN", "RAIL") &&
        t.linea.uppercase() in setOf("R", "RV", "REG", "RE", "REGIONALE", "REGIONALE VELOCE", "")

/** Le stazioni di un pezzo in treno che dicono la FL: dove si sale, dove si scende, quelle in mezzo e la destinazione. */
private fun stazioniDel(t: Tratto): List<String> = listOf(t.da.nome, t.a.nome, t.direzione) + t.intermedie.map { it.nome }

/** La FL dei treni gia' capita, per corsa ("" se non e' una FL): non cambia, si chiede a Transitous una volta. */
private val flDelleCorse = MappaCondivisa<String, String>()

/**
 * I tragitti con il nome della FL al posto della categoria dei regionali ("FL1" invece
 * di "R"). Per i treni che dal pezzo fatto non si capiscono chiede la corsa intera a
 * Transitous (al massimo [chiedi] corse per volta); senza rete resta la categoria.
 */
suspend fun conLineeFL(tragitti: List<Tragitto>, chiedi: Int = 4): List<Tragitto> {
    val treni = tragitti.flatMap { t -> t.tratti.filter { regionaleTrenitalia(it) } }
    if (treni.isEmpty()) return tragitti
    val daChiedere = treni.filter { lineaFL(stazioniDel(it)) == null && it.corsaId.isNotEmpty() && flDelleCorse[it.corsaId] == null }
        .map { it.corsaId }.distinct().take(chiedi)
    if (daChiedere.isNotEmpty()) {
        val trovate = coroutineScope {
            daChiedere.map { id ->
                async {
                    id to try {
                        Transitous.corsa(id)?.let { lineaFL(stazioniDel(it)) }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        return@async null
                    }
                }
            }.awaitAll().filterNotNull()
        }
        trovate.forEach { (id, fl) -> flDelleCorse[id] = fl.orEmpty() }
    }
    return tragitti.map { t ->
        if (t.tratti.none { regionaleTrenitalia(it) }) {
            t
        } else {
            t.copy(
                tratti = t.tratti.map { tr ->
                    if (!regionaleTrenitalia(tr)) {
                        tr
                    } else {
                        (lineaFL(stazioniDel(tr)) ?: flDelleCorse[tr.corsaId]?.ifEmpty { null })?.let { tr.copy(linea = it) } ?: tr
                    }
                },
            )
        }
    }
}
