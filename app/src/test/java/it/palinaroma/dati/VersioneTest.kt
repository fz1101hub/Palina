package it.palinaroma.dati

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** "E' uscita Palina 0.30": i file della release "ultima" e quando mostrare l'avviso. */
class VersioneTest {
    private val android = """{"formato":"palina-versione","codice":31,"nome":"0.30","apk":"https://github.com/fz1101hub/Palina/releases/download/ultima/app-release.apk","firmata":true,"commit":"abc"}"""

    private val altStore = """
        {"name":"Palina Roma","identifier":"it.palinaroma.sorgente","apps":[
          {"name":"Palina","bundleIdentifier":"it.palinaroma","versions":[
            {"version":"0.30","buildVersion":"31","date":"2026-12-02T10:00:00Z","downloadURL":"https://github.com/fz1101hub/Palina/releases/download/ultima/PalinaRoma-iOS.ipa","size":123}
          ]}
        ],"news":[]}
    """.trimIndent()

    @Test
    fun leggeIFileDellaRelease() {
        val a = CodificaVersione.leggiAndroid(android)
        assertEquals(VersionePubblicata(31, "0.30", "https://github.com/fz1101hub/Palina/releases/download/ultima/app-release.apk"), a)
        val i = CodificaVersione.leggiAltStore(altStore)
        assertEquals(31, i?.codice)
        assertEquals("0.30", i?.nome)
        assertNull(CodificaVersione.leggiAndroid("{}"))
        assertNull(CodificaVersione.leggiAndroid("non json"))
        assertNull(CodificaVersione.leggiAltStore("""{"apps":[{"bundleIdentifier":"altra.app","versions":[]}]}"""))
        // si ricorda tra un'apertura e l'altra
        assertEquals(a, versioneDaTesto(testoVersione(a!!)))
    }

    @Test
    fun avvisoSoloPerUnaVersionePiuNuovaNonChiusa() {
        val v = CodificaVersione.leggiAndroid(android)
        assertNull(avvisoVersione(v, codiceAttuale = 31, chiusaFinoA = 0, iphone = false))
        assertNull(avvisoVersione(v, codiceAttuale = 30, chiusaFinoA = 31, iphone = false))
        val avviso = avvisoVersione(v, codiceAttuale = 30, chiusaFinoA = 0, iphone = false)
        assertNotNull(avviso)
        assertEquals("È uscita Palina 0.30", avviso!!.titolo)
        assertTrue(avviso.indirizzo.endsWith("app-release.apk"))
        // la versione di prova (senza firma personale) va installata da capo
        val prova = avvisoVersione(v!!.copy(provvisoria = true), 30, 0, iphone = false)
        assertEquals(TestiVersione.TESTO_ANDROID_PROVVISORIA, prova?.testo)
        // sull'iPhone si apre AltStore con la sorgente di Palina
        val iphone = avvisoVersione(CodificaVersione.leggiAltStore(altStore), 30, 0, iphone = true)
        assertEquals("altstore://source?url=https%3A%2F%2Fgithub.com%2Ffz1101hub%2FPalina%2Freleases%2Fdownload%2Fultima%2Faltstore.json", iphone?.indirizzo)
    }

    @Test
    fun unControlloAlGiorno() {
        val t = 1_793_700_000_000L
        assertTrue(serveControllareVersione(0L, t))
        assertTrue(!serveControllareVersione(t - 3_600_000L, t))
        assertTrue(serveControllareVersione(t - 25 * 3_600_000L, t))
        // orologio tornato indietro: si ricontrolla
        assertTrue(serveControllareVersione(t + 3_600_000L, t))
    }
}
