package it.palinaroma.dati

import it.palinaroma.ponte.viaggioDaJson
import it.palinaroma.ponte.seguimentoDaJson
import it.palinaroma.ponte.Seguimento

/*
 * "Il tuo mese": le linee piu' usate, i viaggi seguiti con Avvisami e quanto si e'
 * aspettato, mese per mese. Resta solo sul telefono (non va nemmeno nel backup) e si
 * puo' spegnere: allora si cancella tutto.
 */

data class MeseDiario(
    /** Linea (id) -> in quanti giorni la si e' guardata o presa. */
    val linee: Map<String, Int> = emptyMap(),
    /** Fermata (id) -> quante volte la si e' aperta. */
    val fermate: Map<String, Int> = emptyMap(),
    /** Viaggi seguiti con Avvisami fino all'arrivo del mezzo. */
    val viaggi: Int = 0,
    val minutiAttesa: Int = 0,
    val minutiViaggio: Int = 0,
    /** Ricerche in "Come arrivo". */
    val ricerche: Int = 0,
    /** I giorni del mese in cui si e' usata Palina. */
    val giorni: Set<Int> = emptySet(),
    /** Per non contare due volte la stessa linea lo stesso giorno: "14|64". */
    val visti: Set<String> = emptySet(),
)

/** I mesi ("2026-12") con i loro numeri. */
typealias Diario = Map<String, MeseDiario>

private const val MESI_RICORDATI = 13

object CodificaDiario {
    fun scrivi(d: Diario): String = ScriviJson.testo(
        d.mapValues { (_, m) ->
            mapOf(
                "linee" to m.linee, "fermate" to m.fermate, "viaggi" to m.viaggi, "attesa" to m.minutiAttesa, "viaggio" to m.minutiViaggio,
                "ricerche" to m.ricerche, "giorni" to m.giorni.sorted(), "visti" to m.visti.sorted(),
            )
        },
    )

    private fun numeri(o: Map<String, Any?>?): Map<String, Int> =
        o.orEmpty().mapNotNull { (k, v) -> (v as? Number)?.toInt()?.let { k to it } }.toMap()

    fun leggi(testo: String?): Diario = runCatching {
        Json.leggi(testo?.takeIf { it.isNotBlank() } ?: return emptyMap()).comeOggetto().mapValues { (_, v) ->
            val o = v.comeOggetto()
            MeseDiario(
                numeri(o.oggetto("linee")), numeri(o.oggetto("fermate")), o.numero("viaggi")?.toInt() ?: 0, o.numero("attesa")?.toInt() ?: 0,
                o.numero("viaggio")?.toInt() ?: 0, o.numero("ricerche")?.toInt() ?: 0,
                (o["giorni"] as? List<*>).orEmpty().mapNotNull { (it as? Number)?.toInt() }.toSet(),
                (o["visti"] as? List<*>).orEmpty().mapNotNull { it as? String }.toSet(),
            )
        }
    }.getOrDefault(emptyMap())
}

private fun mese(ms: Long): String = giornoARoma(ms).toString().take(7)

private fun Diario.con(adessoMs: Long, cambia: (MeseDiario) -> MeseDiario): Diario {
    val chiave = mese(adessoMs)
    val prima = this[chiave] ?: MeseDiario()
    val nuovo = cambia(prima).let { it.copy(giorni = it.giorni + giornoARoma(adessoMs).day) }
    // i "visti" servono solo nel mese in corso
    val altri = filterKeys { it != chiave }.mapValues { (_, m) -> if (m.visti.isEmpty()) m else m.copy(visti = emptySet()) }
    return (altri + (chiave to nuovo)).entries.sortedByDescending { it.key }.take(MESI_RICORDATI).associate { it.key to it.value }
}

/** Le linee guardate o prese: ognuna conta una volta al giorno. */
fun diarioConLinee(d: Diario, linee: List<String>, adessoMs: Long): Diario {
    if (linee.isEmpty()) return d
    val giorno = giornoARoma(adessoMs).day
    return d.con(adessoMs) { m ->
        val nuove = linee.distinct().filter { "$giorno|$it" !in m.visti }
        m.copy(linee = m.linee + nuove.associateWith { (m.linee[it] ?: 0) + 1 }, visti = m.visti + nuove.map { "$giorno|$it" })
    }
}

fun diarioConFermata(d: Diario, fermataId: String, adessoMs: Long): Diario =
    d.con(adessoMs) { it.copy(fermate = it.fermate + (fermataId to (it.fermate[fermataId] ?: 0) + 1)) }

fun diarioConRicerca(d: Diario, adessoMs: Long): Diario = d.con(adessoMs) { it.copy(ricerche = it.ricerche + 1) }

/** Oltre un'ora non si aspettava alla fermata: l'avviso era stato messo molto prima. */
private const val ATTESA_MASSIMA = 60

/** Il viaggio seguito appena finito, da come era salvato: un "Avvisami" o un viaggio guidato. */
fun diarioDaSalvato(d: Diario, json: String?, adessoMs: Long): Diario {
    val v = viaggioDaJson(json) ?: return seguimentoDaJson(json)?.let { diarioConViaggio(d, it, adessoMs) } ?: d
    // un viaggio guidato conta una volta sola, coi mezzi gia' presi
    val presi = (v.fatti + v.tratti).filter { !it.aPiedi && it.partenza <= adessoMs }
    if (presi.isEmpty()) return d
    val aBordo = presi.sumOf { ((minOf(it.arrivo, adessoMs) - it.partenza) / 60_000).toInt().coerceIn(0, 180) }
    val linee = presi.mapNotNull { candidatiLinea(it.lineaId).firstOrNull() }.filter { it.isNotEmpty() }.distinct()
    return diarioConLinee(d, linee, adessoMs).con(adessoMs) { it.copy(viaggi = it.viaggi + 1, minutiViaggio = it.minutiViaggio + aBordo) }
}

/**
 * Un viaggio seguito e' finito ([Seguimento] arrivato al passaggio): conta il viaggio, l'attesa
 * (da quando si poteva essere alla fermata al passaggio) e il tempo a bordo, se si era scelto dove scendere.
 */
fun diarioConViaggio(d: Diario, s: Seguimento, adessoMs: Long): Diario {
    if (s.obiettivo * 1000 > adessoMs) return d
    val attesa = ((s.obiettivo - s.inizio / 1000) / 60 - s.aPiedi).toInt()
    val aBordo = s.discesa?.let { ((minOf(it.arrivo, adessoMs / 1000) - s.obiettivo) / 60).toInt() }?.coerceIn(0, 180) ?: 0
    return diarioConLinee(d, listOf(s.lineaId).filter { it.isNotEmpty() }, adessoMs).con(adessoMs) {
        it.copy(viaggi = it.viaggi + 1, minutiAttesa = it.minutiAttesa + (if (attesa in 0..ATTESA_MASSIMA) attesa else 0), minutiViaggio = it.minutiViaggio + aBordo)
    }
}

/** Una barra del riassunto: "Metro A", "9 giorni", quanto e' lunga (0..1). */
data class BarraMese(val id: String, val nome: String, val valore: String, val parte: Double, val colore: Long)

/** Una casella: "12" "viaggi seguiti". */
data class NumeroMese(val valore: String, val etichetta: String)

data class RiassuntoMese(
    val chiave: String,
    /** "Dicembre 2026". */
    val titolo: String,
    val numeri: List<NumeroMese>,
    val linee: List<BarraMese>,
    val fermate: List<BarraMese>,
    /** Quando non c'e' ancora niente. */
    val vuoto: String?,
)

object TestiDiario {
    val TITOLO: String get() = tx("Il tuo mese")
    val INTERRUTTORE: String get() = tx("Tieni il conto del mese")
    val SPIEGAZIONE: String get() = tx("Linee più usate, viaggi seguiti e minuti di attesa. Resta tutto su questo telefono; se lo spegni si cancella.")
    val LINEE: String get() = tx("Le tue linee")
    val FERMATE: String get() = tx("Le tue fermate")
    val VUOTO: String get() = tx("Ancora niente: apri una fermata o segui un mezzo con «Avvisami» e qui trovi il riassunto.")
}

private fun nomeMese(chiave: String): String {
    val (anno, m) = chiave.split('-')
    val nomi = listOf(
        tx("Gennaio"), tx("Febbraio"), tx("Marzo"), tx("Aprile"), tx("Maggio"), tx("Giugno"),
        tx("Luglio"), tx("Agosto"), tx("Settembre"), tx("Ottobre"), tx("Novembre"), tx("Dicembre"),
    )
    return nomi.getOrElse((m.toIntOrNull() ?: 1) - 1) { m } + " " + anno
}

/** I mesi con qualcosa dentro, dal piu' nuovo. Quello di adesso c'e' sempre. */
fun mesiDelDiario(d: Diario, adessoMs: Long): List<String> = (listOf(mese(adessoMs)) + d.keys.sortedDescending()).distinct()

fun riassuntoMese(d: Diario, chiave: String, orario: Orario?, nomiFermate: Map<String, String> = emptyMap()): RiassuntoMese {
    val m = d[chiave] ?: MeseDiario()
    val linee = m.linee.entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).take(6)
    val fermate = m.fermate.entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).take(4)
    val conosciute = orario?.fermate(fermate.map { it.key }).orEmpty()
    fun barra(v: Int, massimo: Int) = v.toDouble() / massimo.coerceAtLeast(1)
    val numeri = listOf(
        NumeroMese(m.giorni.size.toString(), if (m.giorni.size == 1) tx("giorno con Palina") else tx("giorni con Palina")),
        NumeroMese(m.viaggi.toString(), if (m.viaggi == 1) tx("viaggio seguito") else tx("viaggi seguiti")),
        NumeroMese(m.minutiAttesa.toString(), tx("minuti di attesa")),
        NumeroMese(if (m.minutiViaggio > 0) m.minutiViaggio.toString() else m.ricerche.toString(), if (m.minutiViaggio > 0) tx("minuti a bordo") else tx("tragitti cercati")),
    )
    return RiassuntoMese(
        chiave, nomeMese(chiave), numeri,
        linee.map { (id, n) ->
            val l = orario?.linea(id)
            BarraMese(id, if (Rete.di(id) == Rete.TRENITALIA) "Trenitalia " + (l?.nome ?: "") else titoloLinea(id, l?.nome ?: idOriginale(id)), txn("{0} giorno", "{0} giorni", n), barra(n, linee.first().value), leggiColore(l?.colore)?.toLong()?.and(0xFFFFFFFFL) ?: Colori.PORPORA)
        },
        fermate.mapNotNull { (id, n) ->
            val nome = nomiFermate[id]?.takeIf { it.isNotBlank() } ?: conosciute[id]?.nome ?: return@mapNotNull null
            BarraMese(id, nome, txn("{0} volta", "{0} volte", n), barra(n, fermate.first().value), Colori.PORPORA)
        },
        if (d[chiave] == null) TestiDiario.VUOTO else null,
    )
}
