package it.palinaroma.dati

/*
 * Le copie di sicurezza dei dati dell'utente, sul dispositivo: una al giorno per
 * 7 giorni e una prima di ogni importazione (tenuta 7 giorni). Le app salvano e
 * cancellano i file; qui si decide quali e come si chiamano.
 */

private const val COPIE_DEL_GIORNO = 7
private const val GIORNI_COPIE_IMPORTAZIONE = 7

data class CopiaSicurezza(val nome: String, val ms: Long, val primaDiImportare: Boolean)

/** "copia-giorno-1764600000000.json" o "copia-importazione-1764600000000.json". */
fun nomeCopiaSicurezza(ms: Long, primaDiImportare: Boolean): String =
    "copia-" + (if (primaDiImportare) "importazione" else "giorno") + "-" + ms + ".json"

fun leggiCopiaSicurezza(nome: String): CopiaSicurezza? {
    val m = Regex("^copia-(giorno|importazione)-(\\d+)\\.json$").find(nome) ?: return null
    return CopiaSicurezza(nome, m.groupValues[2].toLongOrNull() ?: return null, m.groupValues[1] == "importazione")
}

/** Oggi (a Roma) non c'e' ancora la copia del giorno. */
fun serveCopiaDelGiorno(nomi: List<String>, adessoMs: Long): Boolean {
    val oggi = giornoARoma(adessoMs)
    return nomi.mapNotNull { leggiCopiaSicurezza(it) }.none { !it.primaDiImportare && giornoARoma(it.ms) == oggi }
}

/** Le copie da cancellare: oltre le 7 del giorno piu' recenti e quelle d'importazione di piu' di 7 giorni. */
fun copieDaTogliere(nomi: List<String>, adessoMs: Long): List<String> {
    val copie = nomi.mapNotNull { leggiCopiaSicurezza(it) }
    val delGiorno = copie.filter { !it.primaDiImportare }.sortedByDescending { it.ms }
    val importazione = copie.filter { it.primaDiImportare }
    val limite = adessoMs - GIORNI_COPIE_IMPORTAZIONE * UN_GIORNO_MS
    return (delGiorno.drop(COPIE_DEL_GIORNO) + importazione.filter { it.ms < limite }).map { it.nome }
}

/** Una copia nell'elenco: "1 dicembre 2026, 08:10" e "copia del giorno · 4 preferite, 2 tragitti". */
data class VoceCopia(val nome: String, val titolo: String, val sotto: String)

fun vociCopie(nomi: List<String>, contenuti: Map<String, VistaUtente?>): List<VoceCopia> =
    nomi.mapNotNull { leggiCopiaSicurezza(it) }.sortedByDescending { it.ms }.map { c ->
        val v = contenuti[c.nome]
        val tipo = if (c.primaDiImportare) tx("prima di un'importazione") else tx("copia del giorno")
        val cosa = v?.let { riassuntoDati(it) }
        VoceCopia(c.nome, giornoLungo(c.ms) + ", " + oraARoma(c.ms), listOfNotNull(tipo, cosa).joinToString(" · "))
    }

/** "4 preferite, 2 tragitti, 1 promemoria" (quello che c'e'). */
fun riassuntoDati(v: VistaUtente): String = listOfNotNull(
    v.preferiti.size.takeIf { it > 0 }?.let { txn("{0} preferita", "{0} preferite", it) },
    v.tragitti.size.takeIf { it > 0 }?.let { txn("{0} tragitto", "{0} tragitti", it) },
    v.promemoria.size.takeIf { it > 0 }?.let { txn("{0} promemoria", "{0} promemoria§molti", it) },
).joinToString(", ").ifEmpty { tx("nessun dato salvato") }

/**
 * Riporta i dati alla copia: quello che differisce prende la data di adesso,
 * cosi' il ripristino arriva anche agli altri dispositivi.
 */
fun ripristina(attuali: DatiUtente, copia: DatiUtente, adessoMs: Long, dispositivo: String): DatiUtente =
    conVista(attuali, vista(copia), adessoMs, dispositivo, rifaiLuoghi = true)
