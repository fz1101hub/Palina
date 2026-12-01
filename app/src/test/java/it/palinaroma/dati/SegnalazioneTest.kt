package it.palinaroma.dati

import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLDecoder

/** Il resoconto di un errore: solo errore, versione, sistema e telefono; la segnalazione su GitHub gia' compilata. */
class SegnalazioneTest {
    @Test
    fun resocontoESegnalazione() {
        val errore = IllegalStateException("prova").stackTraceToString()
        val r = testoSegnalazione(errore, "0.30 (31)", "Android 17 (API 37)", "Google Pixel 9", 1_793_700_000_000L)
        assertTrue(r.startsWith("Palina 0.30 (31) · Android 17 (API 37) · Google Pixel 9\n"))
        assertTrue("java.lang.IllegalStateException: prova" in r)
        val url = indirizzoSegnalazione(r + "x".repeat(10_000))
        assertTrue(url.startsWith("https://github.com/fz1101hub/Palina/issues/new?title=Errore%3A+java.lang.IllegalStateException"))
        // l'indirizzo resta corto abbastanza per il browser
        assertTrue(url.length < 16_000)
        val corpo = URLDecoder.decode(url.substringAfter("&body="), "UTF-8")
        assertTrue(corpo.startsWith("```\nPalina 0.30"))
    }
}
