package it.palinaroma.dati

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Nasoni e bagni dentro l'app. */
class PuntiUtiliTest {
    @Test
    fun iDatiSonoInteri() {
        assertTrue(PuntiUtili.acqua.size > 2000 && PuntiUtili.bagni.size > 200)
        for (p in PuntiUtili.acqua + PuntiUtili.bagni) assertTrue("$p", p.lat in 41.59..42.16 && p.lon in 12.14..12.96)
        assertTrue(PuntiUtili.acqua.count { it.tipo == "nasone" } > 700)
    }

    @Test
    fun iPiuVicini() {
        // piazza Navona: c'e' acqua a due passi, dalla piu' vicina
        val v = PuntiUtili.vicini("acqua", 41.8992, 12.4731)
        assertEquals(20, v.size)
        assertEquals(v.sortedBy { it.metri }, v)
        assertTrue(v.first().metri < 200)
        assertTrue(v.first().distanza, v.first().distanza.endsWith("min a piedi"))
        // in mare aperto, e senza posizione, niente
        assertEquals(emptyList<VocePunto>(), PuntiUtili.vicini("bagni", 41.60, 12.16))
        assertEquals(emptyList<VocePunto>(), PuntiUtili.vicini("acqua", Double.NaN, Double.NaN))
        assertNotNull(PuntiUtili.vicinoAllaFermata(41.8992, 12.4731))
        assertNull(PuntiUtili.vicinoAllaFermata(41.60, 12.16))
    }

    @Test
    fun nelRiquadroDellaMappa() {
        val v = PuntiUtili.visibili("acqua", 41.905, 12.465, 41.893, 12.485, 30)
        assertEquals(30, v.size)
        assertTrue(v.all { it.lat in 41.893..41.905 && it.lon in 12.465..12.485 })
    }
}
