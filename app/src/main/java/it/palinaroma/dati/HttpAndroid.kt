package it.palinaroma.dati

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Le richieste HTTP del motore con i client OkHttp dell'app (stessi tempi di
 * prima). La richiesta si ferma davvero quando chi la aspetta smette (si chiude
 * la schermata): non resta a scaricare un feed che nessuno usera'.
 */
object HttpAndroid : Http {
    override suspend fun richiedi(
        url: String,
        intestazioni: Map<String, String>,
        attesa: Attesa,
        corpo: ByteArray?,
        tipoCorpo: String?,
    ): RispostaHttp = richiediConMetodo(if (corpo != null) "POST" else "GET", url, intestazioni, attesa, corpo, tipoCorpo)

    override suspend fun richiediConMetodo(
        metodo: String,
        url: String,
        intestazioni: Map<String, String>,
        attesa: Attesa,
        corpo: ByteArray?,
        tipoCorpo: String?,
    ): RispostaHttp {
        val richiesta = Request.Builder().url(url)
        intestazioni.forEach { (nome, valore) -> richiesta.header(nome, valore) }
        richiesta.method(metodo, corpo?.toRequestBody(tipoCorpo?.toMediaType()))
        val cliente = when (attesa) {
            Attesa.BREVE -> Archivio.httpBreve
            Attesa.MEDIA -> Archivio.httpMedio
            Attesa.LUNGA -> Archivio.http
        }
        val chiamata = cliente.newCall(richiesta.build())
        return suspendCancellableCoroutine { continua ->
            continua.invokeOnCancellation { chiamata.cancel() }
            chiamata.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    continua.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    try {
                        val letta = response.use { r ->
                            RispostaHttp(r.code, r.body.bytes(), r.headers.names().associateWith { r.header(it).orEmpty() })
                        }
                        continua.resume(letta)
                    } catch (e: Exception) {
                        continua.resumeWithException(e)
                    }
                }
            })
        }
    }
}
