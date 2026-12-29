package it.palinaroma

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import it.palinaroma.avviso.localeDellaVoce

/**
 * La risposta a voce ("Lavoro. 64 per Stazione S. Pietro, tra 3 minuti..."):
 * quando Palina si apre dall'assistente o dalla scorciatoia "Quanto manca".
 * Il testo viene dal motore, lo stesso che legge Siri sull'iPhone.
 */
object LettoreVoce {
    private var voce: TextToSpeech? = null
    private var pronta = false
    private var inAttesa: String? = null

    fun leggi(context: Context, testo: String) {
        val v = voce
        if (v != null && pronta) {
            parla(v, testo)
            return
        }
        inAttesa = testo
        if (v != null) return
        voce = TextToSpeech(context.applicationContext) { stato ->
            pronta = stato == TextToSpeech.SUCCESS
            val t = voce
            if (!pronta) {
                // non partita: si libera, cosi' la prossima volta si riprova da capo
                runCatching { t?.shutdown() }
                voce = null
                inAttesa = null
                return@TextToSpeech
            }
            // letto, la sintesi vocale del telefono si lascia andare
            t?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) = Unit
                override fun onDone(id: String?) = libera(t)

                @Deprecated("Lo chiama Android 8")
                override fun onError(id: String?) = libera(t)
                override fun onError(id: String?, errore: Int) = libera(t)
            })
            val testoInAttesa = inAttesa
            if (t != null && testoInAttesa != null) {
                inAttesa = null
                parla(t, testoInAttesa)
            }
        }
    }

    private fun parla(v: TextToSpeech, testo: String) {
        runCatching { v.language = localeDellaVoce() }
        v.speak(testo, TextToSpeech.QUEUE_FLUSH, null, "palina")
    }

    /** Se intanto e' arrivata un'altra frase [t] la sta leggendo ancora: ci pensa la fine di quella. */
    private fun libera(t: TextToSpeech) {
        Handler(Looper.getMainLooper()).post {
            if (voce !== t || t.isSpeaking) return@post
            t.shutdown()
            voce = null
            pronta = false
        }
    }
}
