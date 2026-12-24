package it.palinaroma.dati

import kotlin.random.Random

/*
 * I dati dell'utente portati da un dispositivo all'altro, senza server.
 *
 * Sono fatti di voci piccole: una preferita, un nome, un campo di un tragitto
 * salvato o di un promemoria, un'impostazione. Ogni voce ha il valore (null se
 * cancellata), la data dell'ultima modifica e il dispositivo che l'ha fatta.
 * Due copie si uniscono voce per voce: vince la modifica piu' recente, a
 * parita' il dispositivo e poi il contenuto, cosi' ogni dispositivo arriva agli
 * stessi dati in qualunque ordine li riceva (e unendo due volte non cambia nulla).
 *
 * Le voci cancellate restano per un anno, perche' non ricompaiano da un altro
 * dispositivo; i file dei dispositivi fermi da piu' di un anno si ignorano.
 * Sezioni, voci e campi che questa versione non conosce si conservano.
 */

const val FORMATO_DATI_UTENTE = "palina-dati-utente"
const val VERSIONE_DATI_UTENTE = 1
const val UN_ANNO_MS = 365L * 86_400_000L
const val UN_GIORNO_MS = 86_400_000L
const val MASSIMO_LUOGHI_RECENTI = 8

/** Le sezioni dei dati dell'utente. */
object SezioniUtente {
    const val PREFERITI = "preferiti"
    const val FISSATE = "fissate"
    const val NOMI = "nomi"
    const val TRAGITTI = "tragitti"
    const val LUOGHI = "luoghi"
    const val PROMEMORIA = "promemoria"
    const val OPZIONI = "opzioni"
}

/** Una voce: [valore] in JSON (testo, numero, booleano, oggetto, lista) o null se cancellata. */
class Voce(val valore: Any?, val ms: Long, val dispositivo: String) {
    val cancellata: Boolean get() = valore == null

    /** Il valore scritto in JSON: confronta i contenuti senza badare a Int o Double. */
    val testo: String = ScriviJson.testo(valore)

    override fun equals(other: Any?): Boolean =
        other is Voce && other.ms == ms && other.dispositivo == dispositivo && other.testo == testo

    override fun hashCode(): Int = (testo.hashCode() * 31 + ms.hashCode()) * 31 + dispositivo.hashCode()

    override fun toString(): String = "Voce($testo, $ms, $dispositivo)"
}

/** Vince la voce piu' recente; a parita' il dispositivo, poi il contenuto: tutti scelgono la stessa. */
fun Voce.vinceSu(altra: Voce): Boolean = when {
    ms != altra.ms -> ms > altra.ms
    dispositivo != altra.dispositivo -> dispositivo > altra.dispositivo
    else -> testo >= altra.testo
}

/** I dati dell'utente: sezione -> chiave -> voce, in ordine di nome (lo stesso testo per gli stessi dati). */
class DatiUtente(sezioni: Map<String, Map<String, Voce>> = emptyMap()) {
    val sezioni: Map<String, Map<String, Voce>> =
        sezioni.filterValues { it.isNotEmpty() }.entries.sortedBy { it.key }
            .associate { (nome, voci) -> nome to voci.entries.sortedBy { it.key }.associate { it.key to it.value } }

    fun sezione(nome: String): Map<String, Voce> = sezioni[nome].orEmpty()

    fun voce(sezione: String, chiave: String): Voce? = sezioni[sezione]?.get(chiave)

    /** Le voci in JSON: due copie con la stessa firma hanno gli stessi dati. */
    val firma: String by lazy { ScriviJson.testo(CodificaDatiUtente.sezioniInJson(this)) }

    /** La data piu' alta vista nelle voci; quelle oltre un giorno nel futuro di [adessoMs] non contano. */
    fun dataPiuAlta(adessoMs: Long): Long =
        sezioni.values.asSequence().flatMap { it.values.asSequence() }.map { it.ms }
            .filter { it <= adessoMs + UN_GIORNO_MS }.maxOrNull() ?: 0L

    override fun equals(other: Any?): Boolean = other is DatiUtente && other.firma == firma

    override fun hashCode(): Int = firma.hashCode()
}

/** Solo le voci scritte dopo [ms]. */
fun soloDopo(d: DatiUtente, ms: Long): DatiUtente = DatiUtente(d.sezioni.mapValues { (_, voci) -> voci.filterValues { it.ms > ms } })

/** Unisce due copie voce per voce. Scambiare l'ordine o unire due volte da' lo stesso risultato. */
fun unisci(a: DatiUtente, b: DatiUtente): DatiUtente {
    val nomi = (a.sezioni.keys + b.sezioni.keys)
    val unite = nomi.associateWith { s ->
        val x = a.sezione(s)
        val y = b.sezione(s)
        (x.keys + y.keys).associateWith { k ->
            val vx = x[k]
            val vy = y[k]
            when {
                vx == null -> vy!!
                vy == null -> vx
                vx.vinceSu(vy) -> vx
                else -> vy
            }
        }
    }
    return normalizza(DatiUtente(unite))
}

fun unisciTutti(copie: List<DatiUtente>): DatiUtente = copie.fold(DatiUtente()) { tutte, d -> unisci(tutte, d) }

/**
 * Le regole che non dipendono da chi unisce: dei luoghi recenti restano gli 8 usati
 * per ultimi (come oggi). Tenere i primi 8 di un'unione e' come tenere i primi 8
 * dei primi 8 di ogni parte: l'ordine delle unioni non conta.
 */
fun normalizza(d: DatiUtente): DatiUtente {
    val luoghi = d.sezione(SezioniUtente.LUOGHI)
    if (luoghi.count { !it.value.cancellata } <= MASSIMO_LUOGHI_RECENTI && luoghi.values.none { it.cancellata }) return d
    val tenuti = luoghi.entries.filter { !it.value.cancellata }
        .sortedWith(compareByDescending<Map.Entry<String, Voce>> { it.value.ms }.thenByDescending { it.value.dispositivo }.thenBy { it.key })
        .take(MASSIMO_LUOGHI_RECENTI)
        .associate { it.key to it.value }
    return DatiUtente(d.sezioni + (SezioniUtente.LUOGHI to tenuti))
}

/**
 * Toglie quello che ha piu' di un anno, contato con l'orologio di questo dispositivo:
 * le voci cancellate e i campi di tragitti e promemoria cancellati da allora. Non
 * cambia quello che si vede: serve solo a non far crescere i file.
 */
fun compatta(d: DatiUtente, adessoMs: Long): DatiUtente {
    val limite = adessoMs - UN_ANNO_MS
    val sezioni = d.sezioni.mapValues { (nome, voci) ->
        val vecchie = voci.filter { it.value.cancellata && it.value.ms < limite }.keys
        if (nome == SezioniUtente.TRAGITTI || nome == SezioniUtente.PROMEMORIA) {
            // con "esiste" cancellato da un anno si tolgono anche gli altri campi vecchi dell'elemento
            val elementiTolti = vecchie.filter { campoDi(it) == CAMPO_ESISTE }.map { idDi(it) }.toSet()
            voci.filterKeys { k ->
                k !in vecchie && !(idDi(k) in elementiTolti && voci.getValue(k).ms < limite)
            }
        } else {
            voci.filterKeys { it !in vecchie }
        }
    }
    return DatiUtente(sezioni)
}

/** Un identificativo nuovo per questo dispositivo (resta solo qui, fuori dai backup). */
fun nuovoIdDispositivo(): String = (1..12).map { "abcdefghijklmnopqrstuvwxyz0123456789"[Random.nextInt(36)] }.joinToString("")

// --- campi di tragitti e promemoria: "<id>/<campo>"

internal const val CAMPO_ESISTE = "esiste"
internal const val CAMPO_POSIZIONE = "posizione"

internal fun chiaveCampo(id: String, campo: String): String = "$id/$campo"

internal fun idDi(chiave: String): String = chiave.substringBeforeLast('/')

internal fun campoDi(chiave: String): String = chiave.substringAfterLast('/', "")

/** Gli elementi di una sezione a campi: id -> campo -> voce. */
internal fun elementi(sezione: Map<String, Voce>): Map<String, Map<String, Voce>> =
    sezione.entries.filter { '/' in it.key }.groupBy({ idDi(it.key) }, { campoDi(it.key) to it.value })
        .mapValues { (_, campi) -> campi.toMap() }

// --- il file di un dispositivo

data class InfoDispositivo(val id: String, val nome: String, val sistema: String)

/** Un file di dati: di un dispositivo (Drive, iCloud) o esportato. */
class FileDatiUtente(
    val dati: DatiUtente,
    val dispositivo: InfoDispositivo?,
    /** Quando e' stato scritto, con l'orologio di chi l'ha scritto. */
    val scrittoMs: Long,
    val versione: Int,
    /** I campi del file che questa versione non conosce: si riscrivono com'erano. */
    val altro: Map<String, Any?> = emptyMap(),
)

/** Il file si considera: quelli fermi da piu' di un anno (con l'orologio di chi riceve) si ignorano. */
fun fileDaConsiderare(f: FileDatiUtente, adessoMs: Long): Boolean = f.scrittoMs >= adessoMs - UN_ANNO_MS

/** Il dispositivo che l'ha scritto ha l'orologio avanti di piu' di un giorno. */
fun orologioAvanti(f: FileDatiUtente, adessoMs: Long): Boolean = f.scrittoMs > adessoMs + UN_GIORNO_MS

object CodificaDatiUtente {
    private val NOTI = setOf("formato", "versione", "dispositivo", "scritto", "sezioni")

    internal fun sezioniInJson(d: DatiUtente): Map<String, Any?> =
        d.sezioni.mapValues { (_, voci) -> voci.mapValues { (_, v) -> listOf(v.valore, v.ms, v.dispositivo) } }

    fun scrivi(f: FileDatiUtente): String = ScriviJson.testo(
        f.altro.filterKeys { it !in NOTI } + mapOf(
            "formato" to FORMATO_DATI_UTENTE,
            "versione" to maxOf(f.versione, VERSIONE_DATI_UTENTE),
            "dispositivo" to f.dispositivo?.let { mapOf("id" to it.id, "nome" to it.nome, "sistema" to it.sistema) },
            "scritto" to f.scrittoMs,
            "sezioni" to sezioniInJson(f.dati),
        ),
    )

    /** Il file letto, o null se non e' un file di dati di Palina. Le voci rovinate si saltano. */
    fun leggi(testo: String?): FileDatiUtente? {
        if (testo.isNullOrBlank()) return null
        val o = try {
            Json.leggi(testo) as? Map<*, *>
        } catch (_: Exception) {
            null
        }?.comeOggetto() ?: return null
        if (o["formato"] != FORMATO_DATI_UTENTE) return null
        val sezioni = o.oggetto("sezioni").orEmpty().mapValues { (_, s) ->
            s.comeOggetto().mapNotNull { (chiave, v) ->
                val parti = v as? List<*> ?: return@mapNotNull null
                if (parti.size < 2) return@mapNotNull null
                val ms = (parti[1] as? Number)?.toLong() ?: return@mapNotNull null
                chiave to Voce(parti[0], ms, parti.getOrNull(2) as? String ?: "")
            }.toMap()
        }
        val disp = o.oggetto("dispositivo")?.let { d ->
            d.testo("id")?.let { InfoDispositivo(it, d.testo("nome").orEmpty(), d.testo("sistema").orEmpty()) }
        }
        return FileDatiUtente(
            dati = normalizza(DatiUtente(sezioni)),
            dispositivo = disp,
            scrittoMs = o.numero("scritto")?.toLong() ?: 0L,
            versione = o.numero("versione")?.toInt() ?: 1,
            altro = o.filterKeys { it !in NOTI },
        )
    }
}
