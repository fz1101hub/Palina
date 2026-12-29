package it.palinaroma.dati

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

/*
 * "Il tuo treno" a colpo d'occhio: nel widget e al polso. Il telefono prepara le prossime partenze dei
 * treni seguiti e, quando manca poco, guarda come vanno; il widget e l'orologio mostrano la prima che non
 * e' ancora passata, con l'ora in cui si e' guardato.
 */

/** Una partenza di un treno seguito. Il JSON lo legge anche il widget dell'iPhone (VociWidget.swift). */
data class VoceTreno(
    val id: String,
    /** "Metromare delle 07:48". */
    val titolo: String,
    /** "da Acilia verso Porta San Paolo". */
    val sotto: String,
    val fermataId: String,
    val lineaId: String,
    val direzione: Int?,
    /** La partenza da orario (ms) e i minuti di ritardo. */
    val parte: Long,
    val ritardo: Int,
    /** "attesa" (e' presto, non si e' ancora guardato), "orario", "ritardo", "problema", "ignoto". */
    val codice: String,
    /** "In orario", "+6 min", "Soppresso". */
    val breve: String,
    /** "6 min di ritardo: parte alle 07:54. Binario 2." */
    val testo: String,
    /** Quando si e' guardato (ms; 0: non ancora). */
    val guardato: Long,
) {
    /** Fino a quando mostrarla: due minuti dopo la partenza vera; un treno soppresso fino all'ora sua. */
    val finoA: Long get() = parte + (if (codice == "problema") 10 else ritardo.coerceAtLeast(0) + 2) * 60_000L
}

/** Al polso: se manca meno di cosi' il treno sta in cima, se no dopo le fermate. */
const val TRENO_IN_CIMA_MS = 3600_000L

/** La voce da mostrare adesso, gia' pronta. */
data class VistaTreno(
    val titolo: String,
    val sotto: String,
    /** "Oggi", "Domani", "lunedì". */
    val giorno: String,
    val stato: String,
    val testo: String,
    /** Come [VoceTreno.codice]; "vecchio": guardato da troppo tempo. */
    val codice: String,
    /** "Guardato alle 07:20.", o vuoto. */
    val guardato: String,
    val fermataId: String,
    val perVoce: String,
)

object TestiTreno {
    val TITOLO: String get() = TestiMioTreno.TITOLO
    val NESSUNO: String get() = tx("Segui un treno: apri la sua stazione, toccalo e poi «Seguilo ogni giorno».")
    val PRESTO: String get() = tx("È presto: guardo come va quando manca meno.")
    val DA_GUARDARE: String get() = tx("Tocca per vedere se è in orario.")
    val ATTESA: String get() = tx("Più tardi")
    val IGNOTO: String get() = tx("Non si sa")
    fun guardato(ms: Long): String = tx("Guardato alle {0}.", oraARoma(ms))
}

object CodificaVociTreno {
    fun scrivi(voci: List<VoceTreno>): String = ScriviJson.testo(voci.map { json(it) })

    internal fun json(v: VoceTreno): Map<String, Any?> = mapOf(
        "id" to v.id, "titolo" to v.titolo, "sotto" to v.sotto, "fermataId" to v.fermataId, "lineaId" to v.lineaId, "direzione" to v.direzione, "parte" to v.parte,
        "ritardo" to v.ritardo, "codice" to v.codice, "breve" to v.breve, "testo" to v.testo, "guardato" to v.guardato,
    )

    internal fun da(o: Map<String, Any?>): VoceTreno? {
        val id = o.testo("id") ?: return null
        val parte = o.numero("parte")?.toLong() ?: return null
        return VoceTreno(
            id, o.testo("titolo").orEmpty(), o.testo("sotto").orEmpty(), o.testo("fermataId").orEmpty(), o.testo("lineaId").orEmpty(), o.numero("direzione")?.toInt(),
            parte, o.numero("ritardo")?.toInt() ?: 0, o.testo("codice") ?: "attesa", o.testo("breve").orEmpty(), o.testo("testo").orEmpty(), o.numero("guardato")?.toLong() ?: 0L,
        )
    }

    fun leggi(json: String?): List<VoceTreno> = runCatching {
        (Json.leggi(json?.takeIf { it.isNotBlank() } ?: return emptyList()) as? List<*>).orEmpty().mapNotNull { da(it.comeOggetto()) }
    }.getOrDefault(emptyList())
}

/** Da quanto prima si guarda per il widget e l'orologio (o da prima, se si e' scelto un controllo piu' lontano). */
private const val GUARDA_DA_MS = 2 * 3600_000L

/** Quanto resta buono quello che si e' visto, se il treno sta per partire. */
private const val VALE_MS = 30 * 60_000L
private const val VOCI = 4

private fun voceDaGuardare(t: MioTreno, parte: Long): VoceTreno = VoceTreno(
    t.id, tx("{0} delle {1}", t.nomeLinea.ifEmpty { tx("Treno") }, oraARoma(parte)),
    if (t.capolinea.isEmpty()) tx("da {0}", t.stazione) else tx("da {0} verso {1}", t.stazione, t.capolinea),
    t.fermataId, t.lineaId, t.direzione, parte, 0, "attesa", TestiTreno.ATTESA, "", 0L,
)

/** La voce con quello che si e' visto. */
fun voceConNotizia(t: MioTreno, n: NotiziaTreno, adessoMs: Long): VoceTreno = voceDaGuardare(t, n.parte).copy(
    ritardo = n.ritardo.coerceAtLeast(0),
    codice = when (n.stato) {
        StatoTreno.IN_ORARIO -> "orario"
        StatoTreno.RITARDO, StatoTreno.BINARIO, StatoTreno.ALTRA_ORA -> "ritardo"
        StatoTreno.SOPPRESSO, StatoTreno.BUS, StatoTreno.NON_C_E -> "problema"
        StatoTreno.SENZA_TEMPO_REALE, StatoTreno.NON_SO -> "ignoto"
    },
    breve = when (n.stato) {
        StatoTreno.IN_ORARIO -> tx("In orario")
        StatoTreno.RITARDO -> tx("+{0} min", n.ritardo)
        StatoTreno.BINARIO -> tx("Cambia binario")
        StatoTreno.ALTRA_ORA -> tx("Cambia ora")
        StatoTreno.SOPPRESSO -> tx("Soppresso")
        StatoTreno.BUS -> tx("Bus al suo posto")
        StatoTreno.NON_C_E -> tx("Oggi non c'è")
        StatoTreno.SENZA_TEMPO_REALE, StatoTreno.NON_SO -> TestiTreno.IGNOTO
    },
    testo = n.testo, guardato = adessoMs,
).let { v ->
    // "In orario" sta gia' in grande: sotto resta quello che c'e' in piu' (il binario)
    if (v.testo.startsWith(v.breve + ".")) v.copy(testo = v.testo.removePrefix(v.breve + ".").trimStart()) else v
}

/** Le prossime partenze dei treni seguiti, dalla piu' vicina; di quelle in [prima] si tiene quello che si era visto. */
fun prossimeVociTreno(elenco: List<MioTreno>, prima: List<VoceTreno>, adessoMs: Long): List<VoceTreno> = elenco.flatMap { t ->
    var da = adessoMs
    val volte = ArrayList<Long>()
    while (volte.size < 3) {
        val parte = prossimaPartenza(t, da) ?: break
        volte.add(parte)
        da = parte + 20 * 60_000L
    }
    // un treno in forte ritardo resta finche' non e' partito davvero, anche oltre i venti minuti
    val inRitardo = prima.filter { it.id == t.id && it.guardato > 0 && it.parte !in volte && it.parte <= adessoMs && it.finoA > adessoMs }
    inRitardo + volte.map { parte -> prima.firstOrNull { it.id == t.id && it.parte == parte && it.guardato > 0 } ?: voceDaGuardare(t, parte) }
}.filter { it.finoA > adessoMs }.sortedBy { it.parte }.take(VOCI)

/** Quali vanno guardate adesso: quelle che partono tra poco, se non si e' appena fatto. */
fun vociDaGuardare(elenco: List<MioTreno>, voci: List<VoceTreno>, adessoMs: Long, ogniMs: Long): List<VoceTreno> = voci.filter { v ->
    val prima = maxOf(GUARDA_DA_MS, (elenco.firstOrNull { it.id == v.id }?.prima ?: 0) * 60_000L)
    // le partenze gia' passate restano nell'elenco salvato: non si guardano piu'
    v.finoA > adessoMs && v.parte - adessoMs <= prima && adessoMs - v.guardato > ogniMs
}.take(2)

/** Le voci aggiornate; se la rete non risponde in tempo restano quelle di prima. */
suspend fun aggiornaVociTreno(orario: Orario, elenco: List<MioTreno>, prima: List<VoceTreno>, adessoMs: Long, ogniMs: Long = 4 * 60_000L, attesaMs: Long = 12_000L): List<VoceTreno> {
    if (elenco.isEmpty()) return emptyList()
    val voci = prossimeVociTreno(elenco, prima, adessoMs)
    val nuove = vociDaGuardare(elenco, voci, adessoMs, ogniMs).mapNotNull { v ->
        val t = elenco.firstOrNull { it.id == v.id } ?: return@mapNotNull null
        val n = try {
            withTimeoutOrNull(attesaMs) { controllaTreno(orario, t, v.parte) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        // senza risposta: quello che si sapeva vale di piu' di "non si sa"
        n?.takeIf { it.stato != StatoTreno.NON_SO || v.guardato == 0L }?.let { voceConNotizia(t, it, adessoMs) }
    }
    return voci.map { v -> nuove.firstOrNull { it.id == v.id && it.parte == v.parte } ?: v }
}

/** Con una notizia appena letta (il controllo delle notifiche): cosi' il widget dice la stessa cosa. */
fun conNotizia(elenco: List<MioTreno>, prima: List<VoceTreno>, n: NotiziaTreno, adessoMs: Long): List<VoceTreno> =
    prossimeVociTreno(elenco, prima, adessoMs).map { if (it.id == n.treno.id && it.parte == n.parte) voceConNotizia(n.treno, n, adessoMs) else it }

/** Quella da mostrare adesso, o null se non se ne segue nessuno. */
fun vistaTreno(voci: List<VoceTreno>, adessoMs: Long): VistaTreno? {
    val v = voci.filter { it.finoA > adessoMs }.minByOrNull { it.parte } ?: return null
    val g = giornoARoma(v.parte)
    val giorno = when (g) {
        giornoARoma(adessoMs) -> tx("Oggi")
        domaniARoma(adessoMs) -> tx("Domani")
        else -> giornoDellaSettimana(v.parte / 1000).replaceFirstChar { it.uppercase() }
    }
    val manca = v.parte - adessoMs
    val vecchio = v.guardato == 0L && manca < GUARDA_DA_MS / 2 || v.guardato > 0 && adessoMs - v.guardato > VALE_MS && v.codice != "problema"
    val codice = if (vecchio) "vecchio" else v.codice
    val stato = if (vecchio && v.guardato == 0L) TestiTreno.IGNOTO else v.breve
    val testo = when {
        v.guardato == 0L -> if (vecchio) TestiTreno.DA_GUARDARE else TestiTreno.PRESTO
        else -> v.testo
    }
    return VistaTreno(v.titolo, v.sotto, giorno, stato, testo, codice, if (v.guardato > 0) TestiTreno.guardato(v.guardato) else "", v.fermataId, listOf(giorno, v.titolo, v.sotto, stato, testo).filter { it.isNotEmpty() }.joinToString(". "))
}
