package it.palinaroma.dati

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** «Il 64» ma «L'8», «lo 030», «la Metro A»: l'articolo davanti alle linee e alle date. */
class ArticoliTest {
    @Before fun italiano() = Lingue.imposta("it", "")
    @After fun rimetti() = Lingue.imposta("it", "")

    private fun passa(linea: String) = tx("Il {0} non passa nei prossimi 90 minuti.", linea).substringBefore(" non")

    @Test fun numeri() {
        assertEquals("Il 64", passa("64"))
        assertEquals("L'8", passa("8"))
        assertEquals("L'80", passa("80"))
        assertEquals("L'11", passa("11"))
        assertEquals("L'881", passa("881"))
        assertEquals("Il 118", passa("118"))
        assertEquals("Il 180F", passa("180F"))
        assertEquals("Lo 030", passa("030"))
    }

    @Test fun lettereEMetro() {
        assertEquals("L'H", passa("H"))
        assertEquals("L'n8", passa("n8"))
        assertEquals("L'nMB", passa("nMB"))
        assertEquals("Il C5", passa("C5"))
        assertEquals("Il MEB", passa("MEB"))
        assertEquals("Il FREE1", passa("FREE1"))
        assertEquals("La Metro A", passa("Metro A"))
        assertEquals("La Metromare", passa("Metromare"))
        assertEquals("La FL1", passa("FL1"))
    }

    @Test fun dentroLaFraseEDate() {
        assertEquals("Esci ora: l'8 passa alle 12:30", tx("Esci ora: il {0} passa alle {1}", "8", "12:30"))
        assertEquals("fino all'8 gennaio", tx("fino al {0}", "8 gennaio"))
        assertEquals("fino al 12 gennaio", tx("fino al {0}", "12 gennaio"))
        assertEquals("Perdi l'87 delle 9:10", tx("Perdi il {0} delle {1}", "87", "9:10"))
        assertEquals("Sono sull'8 verso Casaletto: arrivo a Belli verso le 9:10.", tx("Sono sul {0} verso {1}: arrivo a {2} verso le {3}.", "8", "Casaletto", "Belli", "9:10"))
    }

    @Test fun leAltreLingueNonCambiano() {
        Lingue.imposta("it", "es")
        assertEquals(false, tx("Il {0} non passa nei prossimi 90 minuti.", "8").contains("L'"))
    }
}
