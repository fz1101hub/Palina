package it.palinaroma.ponte

import it.palinaroma.dati.adessoMs
import it.palinaroma.dati.daLeggere
import it.palinaroma.dati.oraARoma
import it.palinaroma.dati.tx
import it.palinaroma.dati.txn

/*
 * La guida a voce: durante "Guidami" (e "Avvisami") Palina dice cosa fare, come un navigatore:
 * quando uscire, quale mezzo prendere, quante fermate, dove scendere. Di solito solo con le
 * cuffie; si puo' spegnere. Qui le frasi e quando dirle; la voce e' quella del telefono.
 */

/** Quando parla. */
enum class ModoVoce(val codice: String) {
    SPENTA("spenta"), CUFFIE("cuffie"), SEMPRE("sempre");

    companion object {
        /** Niente di salvato: con le cuffie. */
        fun da(codice: String?): ModoVoce = entries.firstOrNull { it.codice == codice } ?: CUFFIE
    }
}

object TestiGuidaVoce {
    val TITOLO: String get() = tx("Guida a voce")
    val SPIEGAZIONE: String get() = tx("Durante «Guidami» e «Avvisami» Palina dice quando uscire, cosa prendere e dove scendere. La musica si abbassa mentre parla.")
    /** Sull'iPhone a schermo spento parla solo se resta sveglia. */
    val SCHERMO_SPENTO: String get() = tx("Per parlare anche a schermo spento serve «{0}».", TestiVeglia.TITOLO)
    val PROVA: String get() = tx("Fammi sentire")
    val PROVA_FRASE: String get() = tx("Scendi alla prossima: Termini. Poi Metro A, verso Battistini.")
    val SENZA_VOCE: String get() = tx("Su questo telefono manca la voce: installala dalle impostazioni di accessibilità.")

    fun scelte(): List<Pair<String, String>> = ModoVoce.entries.map { it.codice to etichetta(it.codice) }

    fun etichetta(codice: String): String = when (ModoVoce.da(codice)) {
        ModoVoce.SPENTA -> tx("Spenta")
        ModoVoce.CUFFIE -> tx("Con le cuffie")
        ModoVoce.SEMPRE -> tx("Sempre")
    }
}

/** Si parla con la scelta [codice], sapendo se ci sono le cuffie. */
fun parlaAdesso(codice: String, cuffie: Boolean): Boolean = when (ModoVoce.da(codice)) {
    ModoVoce.SPENTA -> false
    ModoVoce.CUFFIE -> cuffie
    ModoVoce.SEMPRE -> true
}

/** Una frase: [chiave] per non ripeterla, [dal] da quando vale (millisecondi). */
data class FraseGuida(val chiave: String, val dal: Long, val testo: String)

/** Una frase in ritardo di piu' di cosi' non serve piu' (le cuffie messe a meta' viaggio). */
private const val VALE_MS = 75_000L

/** Quanto prima che arrivi si dice "64 in arrivo". */
private const val IN_ARRIVO_MS = 70_000L

private fun versoDi(t: TrattoViaggio): String = if (t.direzione.isEmpty()) "" else ", " + tx("verso {0}", daLeggere(t.direzione))

private fun minutiDa(ms: Long): Int = maxOf(1, ((ms + 30_000) / 60_000).toInt())

/** Il mezzo dopo [k] e quando passa, o la strada a piedi fino all'arrivo: "Poi Metro A alle 14:55, verso Battistini." */
private fun poi(v: Viaggio, k: Int): String {
    val dopo = v.mezzi().firstOrNull { it > k }?.let { v.tratti[it] }
    if (dopo != null) return " " + tx("Poi {0} alle {1}{2}.", dopo.nome, oraARoma(dopo.partenza), versoDi(dopo))
    val piedi = v.tratti.drop(k + 1).sumOf { it.durata } / 60
    return if (piedi > 0) " " + txn("Poi {0} minuto a piedi.", "Poi {0} minuti a piedi.", piedi) else ""
}

/** Cosa c'e' da dire adesso nel viaggio [v], detto o no; null quando non c'e' niente di nuovo da dire. */
fun fraseViaggio(v: Viaggio, adessoMs: Long): FraseGuida? {
    // un percorso nuovo viene prima di tutto
    if (v.ricalcolato > 0 && adessoMs - v.ricalcolato < VALE_MS && v.nota.isNotEmpty()) return FraseGuida("ricalcolo-" + v.ricalcolato, v.ricalcolato, v.nota.replace(" → ", ", "))
    val m = v.momento(adessoMs) ?: return null
    val t = v.tratti.getOrNull(m.mezzo)
    // un mezzo si riconosce dalla corsa: gli indici cambiano quando cambia il percorso
    val quale = t?.let { it.corsaId.ifEmpty { it.nome + it.da.nome } }.orEmpty()
    return when (m.fase) {
        "esci" -> FraseGuida("esci", v.esci(), tx("Esci adesso.") + " " + (avvisiViaggio(v.copy(detti = emptySet())).firstOrNull { it.id == "esci" }?.testo?.let { daLeggere(it) }.orEmpty()))
        "cammina", "cambio" -> {
            val x = t ?: return null
            val prima = v.tratti.take(m.mezzo).lastOrNull { !it.aPiedi }
            val dal = if (m.fase == "cammina") v.uscito.takeIf { it > 0 } ?: return null else maxOf(prima?.arrivo ?: 0L, v.daQui)
            val strada = if (v.camminata(m.mezzo) < 45) tx("Resta a {0}.", daLeggere(x.da.nome)) else tx("Vai a {0}.", daLeggere(x.da.nome))
            val binario = if (x.binario.isNotEmpty()) ", " + tx("binario {0}", x.binario) else ""
            FraseGuida("vai-$quale", dal, strada + " " + txn("{1} passa tra {0} minuto{2}.", "{1} passa tra {0} minuti{2}.", minutiDa(x.partenza - adessoMs), x.nome, versoDi(x) + binario))
        }
        "aspetta" -> {
            val x = t ?: return null
            if (adessoMs < x.partenza - IN_ARRIVO_MS || adessoMs > x.partenza + 15_000) return null
            FraseGuida("arriva-$quale", x.partenza - IN_ARRIVO_MS, tx("{0} in arrivo{1}. Scendi a {2}.", x.nome, versoDi(x), daLeggere(x.a.nome)))
        }
        "bordo" -> {
            val x = t ?: return null
            val n = x.fermateMancanti(adessoMs)
            // con una o due fermate arriva subito "scendi alla prossima"
            if (n < 2) return null
            FraseGuida("bordo-$quale", x.partenza + SALITO_MS, tx("Scendi a {0}, tra {1} fermate, alle {2}.", daLeggere(x.a.nome), n, oraARoma(x.arrivo)))
        }
        "scendi" -> {
            val x = t ?: return null
            FraseGuida("scendi-$quale", x.avvisoDiscesa(), tx("Scendi alla prossima: {0}.", daLeggere(x.a.nome)) + poi(v, m.mezzo))
        }
        "finale" -> {
            val prima = v.tratti.lastOrNull { !it.aPiedi } ?: return null
            FraseGuida("finale", maxOf(prima.arrivo, v.daQui), txn("Adesso a piedi fino a {1}: {0} minuto.", "Adesso a piedi fino a {1}: {0} minuti.", minutiDa(v.arrivoPrevisto() - adessoMs), daLeggere(v.arrivo.nome)))
        }
        "arrivato" -> FraseGuida("arrivato", v.arrivoPrevisto(), tx("Sei arrivato: {0}.", daLeggere(v.arrivo.nome)))
        else -> null
    }
}

/** Lo stesso per "Avvisami" ([s]): il mezzo che arriva e la fermata dove scendere. */
fun fraseSeguito(s: Seguimento, adessoMs: Long): FraseGuida? {
    val adesso = adessoMs / 1000
    val d = s.discesa
    if (d != null) {
        if (adesso !in d.avvisoAlle..(d.arrivo + 30)) return null
        return FraseGuida("scendi-" + d.fermataId, d.avvisoAlle * 1000, tx("Scendi alla prossima: {0}.", daLeggere(d.nome)))
    }
    val alle = s.obiettivo - s.anticipo
    if (s.uscito || adesso !in alle..(s.obiettivo + 15)) return null
    val x = s.copy(avvisato = true)
    return FraseGuida("arrivo-" + s.corsaId.ifEmpty { s.lineaId + s.inizio }, alle * 1000, titoloPrimoAvviso(x) + ". " + daLeggere(testoPrimoAvviso(x, adesso)))
}

/** Tiene conto di quello gia' detto. */
class Guida {
    private val dette = LinkedHashSet<String>()

    /** [frase] se e' il momento e non si e' gia' detta. */
    fun daDire(frase: FraseGuida?, adesso: Long = adessoMs()): String? {
        if (frase == null || frase.chiave in dette) return null
        dette.add(frase.chiave)
        // si segna lo stesso: mettendo le cuffie a meta' tratto non si sente quello di dieci minuti fa
        return if (adesso - frase.dal <= VALE_MS) frase.testo else null
    }

    fun ricomincia() = dette.clear()
}
