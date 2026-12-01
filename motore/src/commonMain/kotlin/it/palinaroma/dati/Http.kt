package it.palinaroma.dati

import kotlinx.coroutines.CoroutineDispatcher

/** Una risposta HTTP: codice, corpo e intestazioni (i nomi senza distinzione di maiuscole). */
class RispostaHttp(val codice: Int, val corpo: ByteArray, private val intestazioni: Map<String, String>) {
    val riuscita: Boolean get() = codice in 200..299
    fun intestazione(nome: String): String? = intestazioni.entries.firstOrNull { it.key.equals(nome, ignoreCase = true) }?.value
    fun testo(): String = corpo.decodeToString()
}

/** Quanto si aspetta una risposta: 20 secondi (risposte piccole), 45 (feed e tragitti), di piu' (l'orario). */
enum class Attesa { BREVE, MEDIA, LUNGA }

/**
 * Chi fa le richieste HTTP: OkHttp su Android, NSURLSession su iPhone e Apple
 * Watch, fetch nel browser. Lancia un'eccezione se la rete non risponde; i
 * codici di errore HTTP arrivano nella risposta.
 */
interface Http {
    suspend fun richiedi(
        url: String,
        intestazioni: Map<String, String>,
        attesa: Attesa,
        corpo: ByteArray? = null,
        tipoCorpo: String? = null,
    ): RispostaHttp

    /**
     * Una richiesta con il metodo scelto (GET, POST, PATCH, DELETE): per Google
     * Drive. Chi non la sa fare accetta solo GET e POST.
     */
    suspend fun richiediConMetodo(
        metodo: String,
        url: String,
        intestazioni: Map<String, String>,
        attesa: Attesa,
        corpo: ByteArray? = null,
        tipoCorpo: String? = null,
    ): RispostaHttp = when {
        metodo == "GET" && corpo == null -> richiedi(url, intestazioni, attesa)
        metodo == "POST" && corpo != null -> richiedi(url, intestazioni, attesa, corpo, tipoCorpo)
        else -> throw ErroreRete("$metodo non supportato")
    }

    /** Falso se da qui [url] non si puo' proprio leggere (nel browser: le fonti che non lo permettono). */
    fun puoLeggere(url: String): Boolean = true
}

/** Su che cosa gira il motore (per i collegamenti che dipendono dal sistema, come quelli dei noleggi). */
enum class Sistema { ANDROID, IOS, WEB }

/** Rete, nome dell'app e thread per i dati: li sceglie ogni piattaforma all'avvio. */
object Collegamento {
    lateinit var http: Http

    /** Il sistema: Android se nessuno lo cambia (iPhone e web lo dicono all'avvio). */
    var sistema: Sistema = Sistema.ANDROID

    /** "PalinaRoma-Android/0.20", "PalinaRoma-iOS/0.1": il contatto e' l'indirizzo del progetto, mai una email. */
    var agenteUtente: String = "PalinaRoma"
}

/** Un errore di rete o una risposta che non si puo' usare. */
class ErroreRete(messaggio: String) : Exception(messaggio)

/** Il thread per leggere i file e la rete (Dispatchers.IO). */
expect val dispatcherDati: CoroutineDispatcher
