package it.palinaroma.dati

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/*
 * "Sincronizza con Google": i file dei dispositivi nella cartella "Palina" del
 * Drive dell'utente, con il solo permesso drive.file (l'app vede solo i file che
 * ha creato). Ogni dispositivo scrive "dispositivo-<id>.json" con tutti i dati
 * gia' uniti e legge quelli degli altri; si scarica solo quello che e' cambiato.
 * Le chiamate sono le API REST di Drive con la rete del motore: le piattaforme
 * danno solo il permesso (il token), Android con AuthorizationClient e l'iPhone
 * con GoogleSignIn.
 */

const val CANALE_GOOGLE = "Google Drive"

/** Il permesso chiesto a Google: solo i file creati da Palina. */
const val PERMESSO_DRIVE = "https://www.googleapis.com/auth/drive.file"

/** Per l'iPhone: il token arriva gia' pronto prima di ogni giro (GoogleSignIn lo rinnova). */
fun canaleDriveConToken(token: () -> String?): CanaleDrive = CanaleDrive({ token() })

/** L'esito di un giro: la vista da applicare (se e' cambiato qualcosa) o cosa e' andato storto. */
data class EsitoCanale(val vista: VistaUtente?, val errore: String?, val riautorizza: Boolean = false)

class CanaleDrive(
    private val token: suspend () -> String?,
    /** Il token rifiutato da Google: la piattaforma lo dimentica e ne chiede uno nuovo. */
    private val scaduto: suspend (String) -> Unit = {},
) {
    private var cartellaId: String? = null

    /** La versione dei file gia' letti: si riscaricano solo quelli cambiati. */
    private val versioni = HashMap<String, String>()

    private class ErroreDrive(messaggio: String, val riautorizza: Boolean = false) : Exception(messaggio)

    private data class FileDrive(val id: String, val nome: String, val versione: String)

    /**
     * Un giro: legge i file degli altri dispositivi, unisce, e scrive il proprio se
     * serve. [applica] riceve subito la vista unita (prima che l'utente possa
     * cambiare altro): l'app la scrive nelle sue impostazioni.
     */
    suspend fun sincronizza(m: MotoreSincronia, adessoMs: Long, applica: (VistaUtente) -> Unit = {}): EsitoCanale = try {
        // senza i dati di questo dispositivo il suo file diventerebbe vuoto
        if (!m.avviato) throw ErroreDrive(TestiBackup.GOOGLE_NON_RISPONDE)
        val (vista, presenti) = try {
            giro(m, adessoMs, applica)
        } catch (e: ErroreDrive) {
            // la cartella non c'e' piu' (l'utente l'ha cancellata): si ricrea una volta
            if (cartellaId == null || e.riautorizza) throw e
            cartellaId = null
            versioni.clear()
            giro(m, adessoMs, applica)
        }
        m.soloDispositivi(CANALE_GOOGLE, presenti)
        EsitoCanale(vista, null)
    } catch (e: CancellationException) {
        throw e
    } catch (e: ErroreDrive) {
        EsitoCanale(null, e.message, e.riautorizza)
    } catch (_: Exception) {
        EsitoCanale(null, TestiBackup.GOOGLE_NON_RISPONDE)
    }

    /** Dall'iPhone: il giro sul thread principale (come le modifiche dell'utente). */
    suspend fun sincronizzaSulPrincipale(m: MotoreSincronia, adessoMs: Long, applica: (VistaUtente) -> Unit): EsitoCanale =
        withContext(Dispatchers.Main) { sincronizza(m, adessoMs, applica) }

    suspend fun rimuoviSulPrincipale(id: String) = withContext(Dispatchers.Main) { rimuovi(id) }

    /** "Rimuovi": cancella il file del dispositivo [id]. */
    suspend fun rimuovi(id: String) {
        try {
            val c = cartella()
            elenco(c).filter { it.nome == nomeFile(id) }.forEach { chiama("DELETE", "$API/files/${it.id}") }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    private suspend fun giro(m: MotoreSincronia, adessoMs: Long, applica: (VistaUtente) -> Unit): Pair<VistaUtente?, Set<String>> {
        val giaNota = cartellaId != null
        val c = cartella()
        val files = elenco(c)
        val mio = nomeFile(m.dispositivo.id)
        if (giaNota && files.none { it.nome == mio }) {
            // manca il file di questo dispositivo: forse la cartella e' stata cancellata, si cerca di nuovo
            cartellaId = null
            versioni.clear()
            return giro(m, adessoMs, applica)
        }
        val altri = files.filter { it.nome != mio && it.nome.startsWith(PREFISSO) && it.nome.endsWith(".json") }
        val letti = altri.filter { versioni[it.id] != it.versione }.mapNotNull { f ->
            val r = chiama("GET", "$API/files/${f.id}?alt=media")
            if (r.riuscita) f to r.testo() else null
        }
        val vista = m.riceviTesti(letti.map { it.second }, CANALE_GOOGLE, adessoMs)
        // letti e uniti: solo adesso (se il giro si ferma a meta' si rileggono)
        letti.forEach { (f, _) -> versioni[f.id] = f.versione }
        vista?.let(applica)
        val proprio = files.firstOrNull { it.nome == mio }
        // il file di questo dispositivo: se l'utente l'ha cancellato si ricrea
        if (proprio == null || m.daInviare(CANALE_GOOGLE, adessoMs)) {
            // file nuovo: se l'invio si ferma a meta' resta vuoto, e al giro dopo va mandato lo stesso
            if (proprio == null) m.nonInviato(CANALE_GOOGLE)
            val id = proprio?.id ?: creaFile(c, mio)
            val mandata = m.improntaDati()
            val r = chiama("PATCH", "$CARICA/files/$id?uploadType=media&fields=id,version", m.fileDaInviare(adessoMs).encodeToByteArray(), "application/json")
            if (!r.riuscita) throw ErroreDrive(TestiBackup.GOOGLE_NON_SALVA)
            Json.leggi(r.testo()).comeOggetto().testo("version")?.let { versioni[id] = it }
            m.inviato(CANALE_GOOGLE, mandata, adessoMs)
        }
        val presenti = altri.map { it.nome.removePrefix(PREFISSO).removeSuffix(".json") }.toSet()
        return vista to presenti
    }

    private suspend fun cartella(): String {
        cartellaId?.let { return it }
        val q = codificaUrl("name='$CARTELLA' and mimeType='$TIPO_CARTELLA' and 'root' in parents and trashed=false")
        val r = chiama("GET", "$API/files?q=$q&spaces=drive&fields=files(id)&orderBy=createdTime")
        if (!r.riuscita) throw ErroreDrive(TestiBackup.GOOGLE_NON_RISPONDE)
        val id = Json.leggi(r.testo()).comeOggetto().oggetti("files").firstOrNull()?.testo("id") ?: run {
            val metadati = ScriviJson.testo(mapOf("name" to CARTELLA, "mimeType" to TIPO_CARTELLA))
            val crea = chiama("POST", "$API/files?fields=id", metadati.encodeToByteArray(), "application/json")
            Json.leggi(crea.testo()).comeOggetto().testo("id")
        } ?: throw ErroreDrive(TestiBackup.GOOGLE_NON_SALVA)
        cartellaId = id
        return id
    }

    private suspend fun elenco(cartella: String): List<FileDrive> {
        val q = codificaUrl("'$cartella' in parents and trashed=false")
        val r = chiama("GET", "$API/files?q=$q&spaces=drive&pageSize=200&fields=files(id,name,version)")
        if (r.codice == 404) throw ErroreDrive("cartella")
        if (!r.riuscita) throw ErroreDrive(TestiBackup.GOOGLE_NON_RISPONDE)
        return Json.leggi(r.testo()).comeOggetto().oggetti("files").mapNotNull { f ->
            FileDrive(f.testo("id") ?: return@mapNotNull null, f.testo("name").orEmpty(), f.testo("version").orEmpty())
        }
    }

    private suspend fun creaFile(cartella: String, nome: String): String {
        val metadati = ScriviJson.testo(mapOf("name" to nome, "parents" to listOf(cartella), "mimeType" to "application/json"))
        val r = chiama("POST", "$API/files?fields=id", metadati.encodeToByteArray(), "application/json")
        return Json.leggi(r.testo()).comeOggetto().testo("id") ?: throw ErroreDrive(TestiBackup.GOOGLE_NON_SALVA)
    }

    private suspend fun chiama(metodo: String, url: String, corpo: ByteArray? = null, tipo: String? = null, ancora: Boolean = true): RispostaHttp {
        val t = token() ?: throw ErroreDrive(TestiBackup.GOOGLE_PERMESSO, riautorizza = true)
        val r = Collegamento.http.richiediConMetodo(
            metodo, url, mapOf("Authorization" to "Bearer $t", "Accept" to "application/json"), Attesa.MEDIA, corpo, tipo,
        )
        val permesso = r.codice == 401 || (r.codice == 403 && "insufficient" in r.testo().lowercase())
        if (permesso && ancora) {
            scaduto(t)
            return chiama(metodo, url, corpo, tipo, ancora = false)
        }
        if (permesso) throw ErroreDrive(TestiBackup.GOOGLE_PERMESSO, riautorizza = true)
        return r
    }

    companion object {
        private const val API = "https://www.googleapis.com/drive/v3"
        private const val CARICA = "https://www.googleapis.com/upload/drive/v3"
        private const val CARTELLA = "Palina"
        private const val TIPO_CARTELLA = "application/vnd.google-apps.folder"
        private const val PREFISSO = "dispositivo-"

        fun nomeFile(idDispositivo: String): String = "$PREFISSO$idDispositivo.json"
    }
}
