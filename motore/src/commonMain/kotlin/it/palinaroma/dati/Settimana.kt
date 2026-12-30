package it.palinaroma.dati

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.plus

/*
 * "La tua settimana": cosa succede nei prossimi sette giorni sulle tue linee (scioperi, chiusure, lavori,
 * deviazioni), i festivi e i blocchi del traffico, giorno per giorno. E' una schermata, e se la si accende
 * anche una notifica: di partenza la domenica alle 19, giorno e ora li sceglie la persona.
 */

data class SceltaSettimana(
    val attivo: Boolean = false,
    /** 1 = lunedi' ... 7 = domenica. */
    val giorno: Int = 7,
    /** Minuti dalla mezzanotte. */
    val minuti: Int = 19 * 60,
)

object CodificaSettimana {
    fun scrivi(s: SceltaSettimana): String = ScriviJson.testo(mapOf("attivo" to s.attivo, "giorno" to s.giorno, "minuti" to s.minuti))

    fun leggi(json: String?): SceltaSettimana = if (json.isNullOrBlank()) SceltaSettimana() else runCatching {
        val o = Json.leggi(json).comeOggetto()
        SceltaSettimana(
            o["attivo"] == true,
            o.numero("giorno")?.toInt()?.takeIf { it in 1..7 } ?: 7,
            o.numero("minuti")?.toInt()?.takeIf { it in 0 until 24 * 60 } ?: (19 * 60),
        )
    }.getOrDefault(SceltaSettimana())
}

object TestiSettimana {
    val TITOLO: String get() = tx("La tua settimana")
    val SPIEGAZIONE: String get() = tx("Una volta a settimana: scioperi, chiusure e lavori sulle tue linee, giorno per giorno.")
    val AVVISAMI: String get() = tx("Mandamelo ogni settimana")
    val GIORNO: String get() = tx("In che giorno")
    val ORA: String get() = tx("A che ora")
    val APRI: String get() = tx("Vedi la settimana")
    val TRANQUILLA: String get() = tx("Settimana tranquilla")
    val NIENTE: String get() = tx("Niente scioperi, chiusure o lavori annunciati sulle tue linee nei prossimi sette giorni.")
    val SENZA_LINEE: String get() = tx("Fissa una linea o salva un tragitto: qui trovi anche i suoi lavori e le sue deviazioni.")
    val SENZA_RETE: String get() = tx("Non riesco a leggere gli avvisi: controlla la connessione e riprova.")
    val CONTINUA: String get() = tx("Va avanti da prima")
    val FESTIVO: String get() = tx("Giorno festivo: metro, bus e treni seguono l'orario festivo.")
    val NOTA: String get() = tx("Si vede quello che è già stato annunciato: gli scioperi e i lavori possono cambiare.")
}

/** Una cosa che succede. [tipo]: "sciopero", "chiusura", "avviso", "festivo", "blocco". */
data class VoceSettimana(val tipo: String, val titolo: String, val testo: String, val apri: String, val perVoce: String)

/** Un giorno con le sue voci. [titolo]: "Oggi", "Domani", "mercoledì 6 gennaio" o "Va avanti da prima". */
data class GiornoSettimana(val titolo: String, val voci: List<VoceSettimana>)

data class RiepilogoSettimana(
    /** "Dal 28 dicembre al 3 gennaio". */
    val periodo: String,
    val giorni: List<GiornoSettimana>,
    /** Quando non c'e' niente, o non si e' potuto leggere. */
    val messaggio: String?,
    val suggerimento: String?,
    val letto: Boolean,
)

/** Le prossime volte (millisecondi). */
fun prossimeSettimane(s: SceltaSettimana, adessoMs: Long, quante: Int = 1): List<Long> {
    if (!s.attivo) return emptyList()
    val oggi = giornoARoma(adessoMs)
    return (0..7 * (quante + 1)).asSequence().map { oggi.plus(DatePeriod(days = it)) }.filter { it.dayOfWeek.isoDayNumber == s.giorno }
        .map { secondiARoma(it, s.minuti / 60, s.minuti % 60) * 1000 }.filter { it > adessoMs }.take(quante).toList()
}

/** Dal pomeriggio in poi la settimana comincia domani: oggi e' quasi finito. */
fun primoGiornoSettimana(alleMs: Long): LocalDate = if (oraDelGiornoARoma(alleMs) >= 14) domaniARoma(alleMs) else giornoARoma(alleMs)

private const val GIORNI = 7
private const val PER_GIORNO = 6
private const val IN_CORSO = 6

/** Un avviso che va avanti da prima conta se la linea e' ferma, ridotta o ha una stazione chiusa: le deviazioni di mesi fa si sanno gia'. */
private val EFFETTI_IN_CORSO = setOf(1, 2, EFFETTO_STAZIONE_CHIUSA)

/** Il conto, senza rete. [feed] null: non si e' letto. [dal]: il primo dei sette giorni. */
fun componiSettimana(
    feed: List<AvvisoServizio>?, notizieLette: List<NotiziaMobilita>?, annunci: List<NotiziaMobilita>, blocchi: List<BloccoTraffico>,
    linee: Set<String>, orario: Orario?, dal: LocalDate, adessoMs: Long,
): RiepilogoSettimana {
    val notizie = notizieLette.orEmpty()
    // metro e scioperi escono solo nelle notizie: senza, "tranquilla" non si puo' dire
    val letto = feed != null && notizieLette != null
    val date = (0 until GIORNI).map { dal.plus(DatePeriod(days = it)) }
    val inizio = secondiARoma(dal, 0, 0)
    val fine = secondiARoma(dal, 0, 0, giorniDopo = GIORNI)
    val voci = date.associateWith { ArrayList<VoceSettimana>() }
    val inCorso = ArrayList<VoceSettimana>()
    fun giornoDi(secondi: Long): LocalDate = giornoARoma(maxOf(secondi, inizio) * 1000)
    fun voce(tipo: String, titolo: String, testo: String, apri: String) = VoceSettimana(tipo, titolo, testo, apri, listOf(titolo, testo).filter { it.isNotEmpty() }.joinToString(". "))
    fun nomi(l: Collection<String>): String = l.sortedWith(compareBy({ it.length }, { it })).map { nomeLineaPerTe(it, orario) }.distinct().joinToString(", ")

    // gli scioperi: di tutti, anche senza linee tue
    val scioperi = scioperi(feed.orEmpty() + scioperiDalleNotizie((annunci + notizie).distinctBy { it.id }, inizio), maxOf(inizio, adessoMs / 1000), giorni = GIORNI)
    for (s in scioperi) voci[giornoDi(s.inizio)]?.add(voce("sciopero", s.titolo.ifEmpty { tx("Sciopero") }, s.fasce.orEmpty(), "sciopero"))

    for (g in date) if (tipoGiorno(g) == "D" && g.dayOfWeek != DayOfWeek.SUNDAY) voci.getValue(g).add(voce("festivo", TestiSettimana.FESTIVO, "", ""))
    for (b in blocchi) voci[b.giorno]?.add(voce("blocco", tx("Domenica ecologica"), testoBlocco(b), "ztl"))

    // le notizie: metro, ferrovie, tram, e i bus nominati. [detto]: linea e giorno, per non ripeterlo dal feed
    val detto = HashSet<Pair<String, LocalDate>>()
    val oggi = giornoARoma(adessoMs).toString()
    for (n in ancoraValide(notizie)) {
        if (n.sciopero != null) continue
        val mie = (n.stati.filterValues { it != StatoServizio.REGOLARE }.keys + n.bus).filter { it in linee }.toSet()
        if (mie.isEmpty()) continue
        val tipo = if (mie.any { n.chiude(it) }) "chiusura" else "avviso"
        val finoA = n.fine?.takeIf { it != n.inizio && istanteDelGiorno(it) > inizio }?.let { " " + tx("Fino a {0}.", giornoDellaSettimana(istanteDelGiorno(it) + 12 * 3600)) }.orEmpty()
        val v = voce(tipo, nomi(mie), n.titolo.trimEnd('.') + "." + finoA, apriLineaONiente(mie.first()))
        val comincia = n.inizio?.let { istanteDelGiorno(it) }
        if (n.annunciata(oggi) && comincia != null && comincia >= inizio) {
            if (comincia < fine) {
                voci[giornoDi(comincia)]?.add(v)
                mie.forEach { detto += it to giornoDi(comincia) }
            }
        } else if (tipo == "chiusura" && (n.duratura || (n.fine != null && istanteDelGiorno(n.fine) >= inizio))) {
            // un guasto di oggi finisce oggi: restano i lavori
            if (n.fine == null || istanteDelGiorno(n.fine) >= inizio) inCorso += v
        }
    }

    // il feed ripete lo stesso avviso per ogni linea: si raccoglie per titolo
    class Raccolta(val titolo: String, val giorno: LocalDate?, val a: AvvisoServizio, val linee: LinkedHashSet<String> = LinkedHashSet())
    val raccolte = LinkedHashMap<String, Raccolta>()
    for (a in feed.orEmpty()) {
        if (eUnoSciopero(a)) continue
        val mie = a.linee.filter { it in linee }
        if (mie.isEmpty()) continue
        val comincia = a.periodi.map { it.first }.filter { it in inizio until fine }.minOrNull()
        val giorno = when {
            a.attivo(inizio) -> if (a.effetto in EFFETTI_IN_CORSO) null else continue
            comincia != null -> giornoDi(comincia)
            else -> continue
        }
        if (giorno != null && mie.all { (it to giorno) in detto }) continue
        val titolo = pulisciTestoAvviso(testoInLingua(a.titolo)).replace('\n', ' ').ifEmpty { testoEffetto(a.effetto) ?: tx("Avviso di Roma Mobilità") }
        raccolte.getOrPut("$giorno|$titolo") { Raccolta(titolo, giorno, a) }.linee += mie
    }
    for (r in raccolte.values) {
        val scheda = schedaAvviso(r.a, maxOf(inizio, adessoMs / 1000))
        // "fino al 30/11": serve; "dal 2/12" lo dice gia' il giorno
        val fino = r.a.periodi.map { it.second }.filter { it > inizio }.minOrNull()?.takeIf { it - inizio < 120 * 24 * 3600L && giornoDi(it - 60) != (r.giorno ?: dal) }?.let { " " + tx("Fino a {0}.", giornoDellaSettimana(it - 60)) }.orEmpty()
        val v = voce(if (r.a.effetto in EFFETTI_IN_CORSO) "chiusura" else "avviso", nomi(r.linee), (scheda.titolo.ifEmpty { r.titolo }).trimEnd('.') + "." + fino, apriLineaONiente(r.linee.first()))
        if (r.giorno == null) inCorso += v else voci[r.giorno]?.add(v)
    }

    val domani = domaniARoma(adessoMs)
    val giorni = date.mapNotNull { g ->
        val sue = voci.getValue(g).distinctBy { it.titolo + it.testo }.sortedBy { ORDINE.indexOf(it.tipo) }
        if (sue.isEmpty()) return@mapNotNull null
        val nome = giornoDellaSettimana(secondiARoma(g, 12, 0))
        val titolo = when (g) {
            giornoARoma(adessoMs) -> tx("Oggi, {0}", nome)
            domani -> tx("Domani, {0}", nome)
            else -> nome.replaceFirstChar { it.uppercase() }
        }
        GiornoSettimana(titolo, conAltri(sue, PER_GIORNO))
    } + inCorso.distinctBy { it.titolo + it.testo }.takeIf { it.isNotEmpty() }?.let { listOf(GiornoSettimana(TestiSettimana.CONTINUA, conAltri(it, IN_CORSO))) }.orEmpty()
    return RiepilogoSettimana(
        periodo = tx("Da {0} a {1}", giornoDellaSettimana(inizio + 12 * 3600), giornoDellaSettimana(fine - 12 * 3600)),
        giorni = giorni,
        messaggio = when {
            !letto && giorni.none { g -> g.voci.any { it.tipo != "festivo" } } -> TestiSettimana.SENZA_RETE
            giorni.isEmpty() -> TestiSettimana.NIENTE
            else -> null
        },
        suggerimento = TestiSettimana.SENZA_LINEE.takeIf { linee.isEmpty() },
        letto = letto,
    )
}

private val ORDINE = listOf("sciopero", "chiusura", "avviso", "blocco", "festivo")

private fun conAltri(voci: List<VoceSettimana>, massimo: Int): List<VoceSettimana> {
    if (voci.size <= massimo) return voci
    val altri = txn("e {0} altro avviso", "e altri {0} avvisi", voci.size - massimo)
    return voci.take(massimo) + VoceSettimana("avviso", altri, "", "", altri)
}

/** La notifica; null se gli avvisi non si sono letti: "settimana tranquilla" sarebbe una bugia. */
fun notificaSettimana(r: RiepilogoSettimana, alleMs: Long): NotificaAvviso? {
    if (!r.letto) return null
    val id = "settimana:" + giornoARoma(alleMs)
    val utili = r.giorni.map { g -> g to g.voci.filter { it.tipo != "festivo" } }.filter { it.second.isNotEmpty() }
    if (utili.isEmpty()) return NotificaAvviso(id, TestiSettimana.TRANQUILLA, TestiSettimana.NIENTE, "settimana")
    val righe = utili.flatMap { (g, voci) -> voci.map { v -> g.titolo + ": " + if (v.tipo == "sciopero" || v.tipo == "blocco") v.titolo else v.titolo + " · " + v.testo } }
    val scioperi = r.giorni.sumOf { g -> g.voci.count { it.tipo == "sciopero" } }
    return NotificaAvviso(
        id, if (scioperi > 0) txn("La tua settimana: c'è uno sciopero", "La tua settimana: ci sono {0} scioperi", scioperi) else TestiSettimana.TITOLO,
        (righe.take(5) + if (righe.size > 5) listOf(txn("e {0} altro avviso", "e altri {0} avvisi", righe.size - 5)) else emptyList()).joinToString("\n"), "settimana",
    )
}

/** Le linee di cui parlare: quelle degli avvisi accesi e comunque le tue. */
fun lineeDellaSettimana(scelta: SceltaAvvisi, tue: LeTueLinee, frequenti: Set<String>): Set<String> =
    lineeConAvvisi(scelta, tue, frequenti).linee + (tue.linee + frequenti).filter { scelta.linee[it] != false }

/** Legge tutto e lo mette insieme, dal giorno [dal]. */
suspend fun riepilogoSettimana(orario: Orario?, linee: Set<String>, dal: LocalDate, adessoMs: Long): RiepilogoSettimana = coroutineScope {
    suspend fun <T> tranquillo(f: suspend () -> T): T? = try {
        withTimeoutOrNull(15_000) { f() }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
    val feed = async { tranquillo { AvvisiRoma.dalFeed() } }
    val notizie = async { tranquillo { Infomobilita.inCorso() } }
    val annunci = async { tranquillo { Infomobilita.annunciScioperi().orEmpty() + Infomobilita.ultime().orEmpty() } }
    val ztl = async { tranquillo { Ztl.situazione(adessoMs) } }
    componiSettimana(feed.await()?.takeIf { it.isNotEmpty() }, notizie.await(), annunci.await().orEmpty(), ztl.await()?.blocchi.orEmpty(), linee, orario, dal, adessoMs)
}

/** Per l'iPhone e il sito. */
class MotoreSettimana {
    fun leggi(json: String?): SceltaSettimana = CodificaSettimana.leggi(json)

    fun scrivi(attivo: Boolean, giorno: Int, minuti: Int): String = CodificaSettimana.scrivi(SceltaSettimana(attivo, giorno, minuti))

    fun prossime(s: SceltaSettimana, adessoMs: Long, quante: Int): List<Long> = prossimeSettimane(s, adessoMs, quante)

    /** La schermata, da oggi. */
    suspend fun riepilogo(orario: Orario?, scelta: SceltaAvvisi, tue: LeTueLinee, frequenti: Set<String>, adessoMs: Long): RiepilogoSettimana =
        riepilogoSettimana(orario, lineeDellaSettimana(scelta, tue, frequenti), giornoARoma(adessoMs), adessoMs)

    /** La notifica delle [alleMs], preparata anche prima; null se non si riesce a leggere. */
    suspend fun notifica(orario: Orario?, scelta: SceltaAvvisi, tue: LeTueLinee, frequenti: Set<String>, alleMs: Long, adessoMs: Long): NotificaAvviso? = try {
        notificaSettimana(riepilogoSettimana(orario, lineeDellaSettimana(scelta, tue, frequenti), primoGiornoSettimana(alleMs), adessoMs), alleMs)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Throwable) {
        null
    }
}
