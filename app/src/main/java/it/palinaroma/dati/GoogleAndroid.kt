package it.palinaroma.dati

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import it.palinaroma.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await

/*
 * Il permesso per Google Drive su Android (AuthorizationClient dei servizi Google
 * Play): solo drive.file, nessun accesso all'account. Google lo concede all'app
 * con la firma registrata nel progetto Google Cloud: le versioni di prova
 * (firmate con la chiave temporanea) mostrano "Non disponibile in questa versione".
 */
object GoogleAndroid {
    val disponibile: Boolean get() = BuildConfig.GOOGLE_DRIVE

    private val richiesta: AuthorizationRequest by lazy {
        AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(PERMESSO_DRIVE))).build()
    }
    private var token: String? = null
    private var scadenzaMs = 0L

    private fun prefs(context: Context) = context.getSharedPreferences("google", Context.MODE_PRIVATE)

    /** Se l'utente ha collegato Google Drive su questo dispositivo (non si sincronizza). */
    fun collegato(context: Context): Boolean = disponibile && prefs(context).getBoolean("collegato", false)

    fun impostaCollegato(context: Context, si: Boolean) {
        prefs(context).edit().putBoolean("collegato", si).apply()
        if (!si) token = null
    }

    /** Senza rete (o i servizi Google non rispondono): non e' il permesso che manca. */
    private fun soloRete(e: Exception): Boolean = e is java.io.IOException ||
        (e is ApiException && e.statusCode in setOf(
            CommonStatusCodes.NETWORK_ERROR, CommonStatusCodes.TIMEOUT, CommonStatusCodes.INTERNAL_ERROR,
            CommonStatusCodes.INTERRUPTED, CommonStatusCodes.CONNECTION_SUSPENDED_DURING_CALL,
        ))

    /** Il permesso senza chiedere nulla: null se serve la conferma dell'utente. */
    suspend fun token(context: Context): String? {
        if (!collegato(context)) return null
        token?.takeIf { System.currentTimeMillis() < scadenzaMs }?.let { return it }
        val r = try {
            Identity.getAuthorizationClient(context).authorize(richiesta).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("Google", "permesso", e)
            // il giro dice "Google Drive non risponde" e riprova da solo
            if (soloRete(e)) throw java.io.IOException("Google", e)
            return null
        }
        if (r.hasResolution()) return null
        return ricorda(r)
    }

    /** Google ha rifiutato [vecchio]: si toglie dalla cache, il prossimo arriva dal server. */
    suspend fun scaduto(context: Context, vecchio: String) {
        token = null
        runCatching { Identity.getAuthorizationClient(context).clearToken(ClearTokenRequest.builder().setToken(vecchio).build()).await() }
    }

    /**
     * "Collega Google Drive": il token se il permesso c'e' gia', altrimenti la
     * schermata di Google da mostrare all'utente.
     */
    suspend fun chiedi(context: Context): Pair<String?, PendingIntent?> {
        val r = try {
            Identity.getAuthorizationClient(context).authorize(richiesta).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("Google", "permesso", e)
            return null to null
        }
        return if (r.hasResolution()) null to r.pendingIntent else ricorda(r) to null
    }

    /** La risposta della schermata di Google. */
    fun risposta(context: Context, dati: Intent?): String? = try {
        ricorda(Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(dati))
    } catch (e: Exception) {
        Log.w("Google", "risposta", e)
        null
    }

    private fun ricorda(r: AuthorizationResult): String? = r.accessToken?.also {
        token = it
        // i token di Google durano un'ora: si rinnova un po' prima
        scadenzaMs = System.currentTimeMillis() + 45 * 60_000L
    }
}
