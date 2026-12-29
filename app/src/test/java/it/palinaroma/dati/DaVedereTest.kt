package it.palinaroma.dati

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DaVedereTest {
    @Test
    fun iLuoghiSonoARoma() {
        val l = DaVedere.luoghi()
        assertTrue(l.size >= 30)
        assertEquals(l.size, l.map { it.id }.distinct().size)
        for (x in l) {
            assertTrue(x.nome, x.lat in 41.74..41.94 && x.lon in 12.28..12.57)
            assertTrue(x.nome, x.testo.length in 40..190 && x.testo.endsWith("."))
            assertTrue(x.tipo in DaVedere.TIPI)
        }
        assertTrue(DaVedere.TIPI.all { t -> l.any { it.tipo == t } })
        assertNotNull(DaVedere.luogo("colosseo"))
        assertNull(DaVedere.luogo("atlantide"))
    }

    @Test
    fun ordinatiDalPiuVicino() {
        assertEquals("colosseo", DaVedere.elenco(null, null).first().id)
        assertEquals("eur", DaVedere.elenco(null, Punto(41.8367, 12.4651)).first().id)
        assertTrue(DaVedere.elenco("chiesa", null).all { it.tipo == "chiesa" })
    }
}
