package it.palinaroma.dati

import kotlin.math.max

/*
 * Dai dati dell'utente (voci datate) a quello che l'app usa oggi e ritorno.
 *
 * Le app tengono preferite, nomi, tragitti salvati... come prima (li leggono
 * anche widget, orologi e Siri). Dopo ogni modifica passano qui la "vista"
 * nuova: [conVista] la confronta con quella dei dati e scrive solo le voci
 * cambiate, con la data di adesso. Dopo ogni unione le app riscrivono le loro
 * chiavi dalla [vista] dei dati uniti.
 */

/** Quello che l'utente vede: le stesse strutture delle app di oggi. */
data class VistaUtente(
    val preferiti: Set<String> = emptySet(),
    /** "fermata|linea". */
    val fissate: Set<String> = emptySet(),
    val nomi: Map<String, String> = emptyMap(),
    /** In ordine, come nella Home. */
    val tragitti: List<TragittoSalvato> = emptyList(),
    /** Dal piu' recente, al massimo 8. */
    val luoghi: List<Luogo> = emptyList(),
    val promemoria: List<Promemoria> = emptyList(),
    val senzaGradini: Boolean = false,
) {
    /** Il contenuto in JSON, per sapere se e' cambiato (i luoghi "La mia posizione" hanno coordinate NaN). */
    val firma: String by lazy {
        ScriviJson.testo(
            listOf(
                preferiti.sorted(), fissate.sorted(), nomi.entries.sortedBy { it.key }.map { listOf(it.key, it.value) },
                CodificaTragittiSalvati.scrivi(tragitti), luoghi.map { luogoInJson(it) },
                CodificaPromemoria.scrivi(promemoria), senzaGradini,
            ),
        )
    }
}

private const val OPZIONE_SENZA_GRADINI = "senza_gradini"
private const val CAMPO_UNITO_IN = "unito_in"

/** La chiave di un luogo recente (due luoghi con lo stesso nome e dettaglio sono lo stesso, come in [ricordaLuogo]). */
fun chiaveLuogo(l: Luogo): String = l.tipo.name + "|" + l.nome + "|" + l.dettaglio

/**
 * L'identificativo di un tragitto salvato nuovo, dal suo contenuto: lo stesso
 * tragitto salvato su due telefoni diventa la stessa voce. Partenza e arrivo:
 * la posizione, o le coordinate arrotondate a una decina di metri.
 */
fun idTragittoSalvato(partenza: Luogo, arrivo: Luogo): String {
    fun punto(l: Luogo): String =
        if (l.tipo == TipoLuogo.POSIZIONE || !l.haCoordinate) "qui"
        else ((l.lat * 10_000).let { kotlin.math.round(it).toLong() }).toString() + "," +
            ((l.lon * 10_000).let { kotlin.math.round(it).toLong() }).toString()
    return "t" + impronta(punto(partenza) + ">" + punto(arrivo))
}

/** Un'impronta corta e stabile di un testo (FNV-1a a 64 bit, in base 36). */
internal fun impronta(testo: String): String {
    var h = 0xcbf29ce484222325uL
    for (b in testo.encodeToByteArray()) {
        h = h xor (b.toLong() and 0xff).toULong()
        h *= 0x100000001b3uL
    }
    return h.toString(36)
}

/** I campi di un tragitto salvato come voci ("da" e "a" sono i luoghi in JSON). */
private fun campiTragitto(t: TragittoSalvato): Map<String, Any?> =
    mapOf("nome" to t.nome, "da" to luogoInJson(t.partenza), "a" to luogoInJson(t.arrivo))

/** I campi di un promemoria come voci (quelli del suo JSON, senza l'id). */
private fun campiPromemoria(p: Promemoria): Map<String, Any?> =
    (Json.leggi(CodificaPromemoria.scrivi(listOf(p))) as List<*>).first().comeOggetto() - "id"

/** Un campo letto da un file e riletto in JSON (per confrontarlo con una voce). */
private fun testoDi(valore: Any?): String = ScriviJson.testo(valore)

private fun vivi(sezione: Map<String, Voce>): Set<String> = sezione.filterValues { it.valore == true }.keys

/** I tragitti vivi, con i loro campi, nell'ordine della posizione (a parita', l'id). */
private fun tragittiVivi(d: DatiUtente): List<Pair<String, Map<String, Voce>>> =
    elementi(d.sezione(SezioniUtente.TRAGITTI))
        .filter { (_, campi) -> campi[CAMPO_ESISTE]?.valore == true }
        .toList()
        .sortedWith(compareBy({ (it.second[CAMPO_POSIZIONE]?.valore as? Number)?.toDouble() ?: 0.0 }, { it.first }))

private fun tragittoDa(id: String, campi: Map<String, Voce>): TragittoSalvato? {
    val da = (campi["da"]?.valore as? Map<*, *>)?.comeOggetto()?.let { luogoDaJson(it) } ?: return null
    val a = (campi["a"]?.valore as? Map<*, *>)?.comeOggetto()?.let { luogoDaJson(it) } ?: return null
    val nome = (campi["nome"]?.valore as? String)?.takeIf { it.isNotBlank() } ?: nomeTragittoSalvato(da, a)
    return TragittoSalvato(id, nome, da, a)
}

/** Lo stesso tragitto (partenza e arrivo a meno di 30 m), come in [tragittoGiaSalvato]. */
private fun quasiUguali(x: TragittoSalvato, y: TragittoSalvato): Boolean =
    tragittoGiaSalvato(listOf(x), y.partenza, y.arrivo) != null

/**
 * I tragitti da mostrare e, per i quasi doppioni (lo stesso tragitto salvato su due
 * telefoni prima che si allineassero, con coordinate un po' diverse), in quale si
 * uniscono: resta sempre quello con l'id piu' piccolo, su ogni dispositivo.
 */
private fun tragittiEUniti(d: DatiUtente): Pair<List<TragittoSalvato>, Map<String, String>> {
    val tutti = tragittiVivi(d).mapNotNull { (id, campi) -> tragittoDa(id, campi) }
    val tenuti = ArrayList<TragittoSalvato>()
    val uniti = HashMap<String, String>()
    for (t in tutti.sortedBy { it.id }) {
        val gia = tenuti.firstOrNull { quasiUguali(it, t) }
        if (gia == null) tenuti += t else uniti[t.id] = gia.id
    }
    val idTenuti = tenuti.map { it.id }.toSet()
    return tutti.filter { it.id in idTenuti } to uniti
}

/** L'id del tragitto da usare per [id] (un doppione si e' unito in un altro): per promemoria e widget. */
fun idTragittoAttuale(d: DatiUtente, id: String): String {
    val (_, uniti) = tragittiEUniti(d)
    return uniti[id] ?: id
}

/** Quello che l'utente vede dei dati. */
fun vista(d: DatiUtente): VistaUtente {
    val (tragitti, uniti) = tragittiEUniti(d)
    val promemoria = elementi(d.sezione(SezioniUtente.PROMEMORIA))
        .filter { (_, campi) -> campi[CAMPO_ESISTE]?.valore == true }
        .mapNotNull { (id, campi) ->
            val oggetto = campi.filterKeys { it != CAMPO_ESISTE }.mapValues { it.value.valore } + ("id" to id)
            CodificaPromemoria.leggi(ScriviJson.testo(listOf(oggetto))).firstOrNull()
                ?.let { p -> p.copy(tragittoId = uniti[p.tragittoId] ?: p.tragittoId) }
        }
        .sortedBy { it.id }
    val luoghi = d.sezione(SezioniUtente.LUOGHI).entries.filter { !it.value.cancellata }
        .sortedWith(compareByDescending<Map.Entry<String, Voce>> { it.value.ms }.thenByDescending { it.value.dispositivo }.thenBy { it.key })
        .mapNotNull { (it.value.valore as? Map<*, *>)?.comeOggetto()?.let { o -> luogoDaJson(o) } }
        .take(MASSIMO_LUOGHI_RECENTI)
    return VistaUtente(
        preferiti = vivi(d.sezione(SezioniUtente.PREFERITI)),
        fissate = vivi(d.sezione(SezioniUtente.FISSATE)),
        nomi = d.sezione(SezioniUtente.NOMI).mapNotNull { (id, v) -> (v.valore as? String)?.takeIf { it.isNotBlank() }?.let { id to it } }.toMap(),
        tragitti = tragitti,
        luoghi = luoghi,
        promemoria = promemoria,
        senzaGradini = d.voce(SezioniUtente.OPZIONI, OPZIONE_SENZA_GRADINI)?.valore == true,
    )
}

/**
 * Scrive le voci cambiate fra la vista dei dati e [nuova], con la data di adesso.
 * La data e' sempre successiva alla piu' alta gia' vista (anche con l'orologio
 * indietro, vince chi modifica dopo aver visto gli altri) e a quella della voce
 * che sostituisce. Le voci che non cambiano restano com'erano. Con [rifaiLuoghi] (una
 * copia ripristinata) i luoghi recenti diventano esattamente quelli di [nuova].
 */
fun conVista(d: DatiUtente, nuova: VistaUtente, adessoMs: Long, dispositivo: String, rifaiLuoghi: Boolean = false): DatiUtente {
    val scrittura = Scrittura(d, adessoMs, dispositivo)
    val vecchia = vista(d)

    fun insieme(sezione: String, prima: Set<String>, dopo: Set<String>) {
        (dopo - prima).forEach { scrittura.metti(sezione, it, true) }
        (prima - dopo).forEach { scrittura.metti(sezione, it, null) }
    }
    insieme(SezioniUtente.PREFERITI, vecchia.preferiti, nuova.preferiti)
    insieme(SezioniUtente.FISSATE, vecchia.fissate, nuova.fissate)

    val nomi = nuova.nomi.filterValues { it.isNotBlank() }
    (vecchia.nomi.keys + nomi.keys).forEach { id ->
        if (vecchia.nomi[id] != nomi[id]) scrittura.metti(SezioniUtente.NOMI, id, nomi[id])
    }

    // tragitti salvati: campi separati, "esiste" per la cancellazione, "posizione" per l'ordine
    val (_, uniti) = tragittiEUniti(d)
    val tragittiPrima = vecchia.tragitti.associateBy { it.id }
    val tragittiDopo = nuova.tragitti.associateBy { it.id }
    for (id in tragittiPrima.keys - tragittiDopo.keys) {
        scrittura.metti(SezioniUtente.TRAGITTI, chiaveCampo(id, CAMPO_ESISTE), null)
        // i suoi doppioni nascosti se ne vanno con lui (per l'utente sono lo stesso tragitto)
        uniti.filterValues { it == id }.keys.forEach { scrittura.metti(SezioniUtente.TRAGITTI, chiaveCampo(it, CAMPO_ESISTE), null) }
    }
    for (t in nuova.tragitti) {
        val campi = campiTragitto(t)
        val esisteva = t.id in tragittiPrima
        if (!esisteva) scrittura.metti(SezioniUtente.TRAGITTI, chiaveCampo(t.id, CAMPO_ESISTE), true)
        for ((campo, valore) in campi) {
            val chiave = chiaveCampo(t.id, campo)
            val attuale = d.voce(SezioniUtente.TRAGITTI, chiave)
            if (!esisteva || attuale == null || attuale.testo != testoDi(valore)) scrittura.metti(SezioniUtente.TRAGITTI, chiave, valore)
        }
    }
    posizioni(d, nuova.tragitti.map { it.id }, scrittura)

    // luoghi recenti: una data nuova solo a quelli nuovi o tornati in cima (gli altri tengono la loro,
    // se no un luogo usato intanto su un altro telefono sembrerebbe piu' vecchio di tutti)
    val luoghiDopo = nuova.luoghi.take(MASSIMO_LUOGHI_RECENTI)
    if (luoghiDopo.map { chiaveLuogo(it) } != vecchia.luoghi.map { chiaveLuogo(it) }) {
        if (rifaiLuoghi) {
            val restano = luoghiDopo.map { chiaveLuogo(it) }.toSet()
            d.sezione(SezioniUtente.LUOGHI).filter { (k, v) -> !v.cancellata && k !in restano }.keys
                .forEach { scrittura.metti(SezioniUtente.LUOGHI, it, null) }
        }
        var sotto = Long.MIN_VALUE
        for (i in luoghiDopo.indices.reversed()) {
            val chiave = chiaveLuogo(luoghiDopo[i])
            val prima = d.voce(SezioniUtente.LUOGHI, chiave)?.takeIf { !it.cancellata }?.ms
            sotto = if (prima != null && prima > sotto && !rifaiLuoghi) prima
            else scrittura.metti(SezioniUtente.LUOGHI, chiave, luogoInJson(luoghiDopo[i]), avanti = (luoghiDopo.size - 1 - i).toLong())
        }
    }

    // promemoria: campi separati e "esiste"
    val promemoriaPrima = vecchia.promemoria.associateBy { it.id }
    val promemoriaDopo = nuova.promemoria.associateBy { it.id }
    for (id in promemoriaPrima.keys - promemoriaDopo.keys) scrittura.metti(SezioniUtente.PROMEMORIA, chiaveCampo(id, CAMPO_ESISTE), null)
    for (p in nuova.promemoria) {
        val esisteva = p.id in promemoriaPrima
        if (!esisteva) scrittura.metti(SezioniUtente.PROMEMORIA, chiaveCampo(p.id, CAMPO_ESISTE), true)
        val prima = promemoriaPrima[p.id]?.let { campiPromemoria(it) }
        for ((campo, valore) in campiPromemoria(p)) {
            if (!esisteva || prima == null || testoDi(prima[campo]) != testoDi(valore)) {
                scrittura.metti(SezioniUtente.PROMEMORIA, chiaveCampo(p.id, campo), valore)
            }
        }
    }

    if (vecchia.senzaGradini != nuova.senzaGradini) scrittura.metti(SezioniUtente.OPZIONI, OPZIONE_SENZA_GRADINI, nuova.senzaGradini)

    return normalizza(scrittura.dati())
}

/**
 * Le posizioni dei tragitti nell'ordine [ids]: cambiano solo quelle dei tragitti
 * nuovi o spostati, che vanno fra i vicini (un tragitto nuovo in cima va sopra il primo).
 */
private fun posizioni(d: DatiUtente, ids: List<String>, scrittura: Scrittura) {
    val attuali = ids.associateWith { id ->
        if (d.voce(SezioniUtente.TRAGITTI, chiaveCampo(id, CAMPO_ESISTE))?.valore == true) {
            (d.voce(SezioniUtente.TRAGITTI, chiaveCampo(id, CAMPO_POSIZIONE))?.valore as? Number)?.toDouble()
        } else {
            null
        }
    }
    var precedente: Double? = null
    ids.forEachIndexed { i, id ->
        val p = attuali[id]
        if (p != null && (precedente == null || p > precedente!!)) {
            precedente = p
            return@forEachIndexed
        }
        val prossima = ids.drop(i + 1).mapNotNull { attuali[it] }.firstOrNull { precedente == null || it > precedente!! }
        val nuova = when {
            precedente == null && prossima == null -> i.toDouble()
            precedente == null -> prossima!! - 1.0
            prossima == null -> precedente!! + 1.0
            else -> (precedente!! + prossima) / 2.0
        }
        scrittura.metti(SezioniUtente.TRAGITTI, chiaveCampo(id, CAMPO_POSIZIONE), nuova)
        precedente = nuova
    }
}

/** Le voci nuove di una modifica, tutte con una data successiva a quelle gia' viste. */
private class Scrittura(private val d: DatiUtente, adessoMs: Long, private val dispositivo: String) {
    private val sezioni = d.sezioni.mapValues { it.value.toMutableMap() }.toMutableMap()
    private val data = max(adessoMs, d.dataPiuAlta(adessoMs) + 1)

    /** Scrive la voce e restituisce la sua data. */
    fun metti(sezione: String, chiave: String, valore: Any?, avanti: Long = 0): Long {
        val prima = d.voce(sezione, chiave)
        // sempre dopo la voce che sostituisce, anche se quella viene da un orologio avanti
        val ms = max(data + avanti, (prima?.ms ?: 0L) + 1)
        sezioni.getOrPut(sezione) { mutableMapOf() }[chiave] = Voce(valore, ms, dispositivo)
        return ms
    }

    fun dati(): DatiUtente = DatiUtente(sezioni)
}

/** I dati di oggi (chiavi delle app) come voci: la prima volta della nuova versione. */
fun datiDaVista(v: VistaUtente, adessoMs: Long, dispositivo: String): DatiUtente = conVista(DatiUtente(), v, adessoMs, dispositivo)

/**
 * Unisce ai dati di questo dispositivo quelli di altri file (Drive, iCloud, un file
 * importato): i file fermi da piu' di un anno si ignorano; poi si toglie il vecchio.
 */
fun unisciFile(locali: DatiUtente, file: List<FileDatiUtente>, adessoMs: Long): DatiUtente =
    compatta(unisciTutti(listOf(locali) + file.filter { fileDaConsiderare(it, adessoMs) }.map { it.dati }), adessoMs)
