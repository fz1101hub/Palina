package it.palinaroma.dati

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BigliettiEUsciteTest {
    @Test
    fun doveSiCompranoIBiglietti() {
        val tutti = PuntiUtili.biglietti
        assertTrue(tutti.size > 300)
        assertTrue(tutti.count { it.tipo == "metro" } > 65)
        for (p in tutti) assertTrue("$p", p.lat in 41.59..42.16 && p.lon in 12.14..12.96)
        // davanti alla metro Cipro la prima e' la stazione, anche se c'e' un tabaccaio vicino
        val v = PuntiUtili.vicini(PuntiUtili.BIGLIETTI, 41.9076, 12.4478)
        assertEquals("metro", v.first().tipo)
        assertTrue(v.first().titolo, "Cipro" in v.first().titolo)
        // chi forse li vende lo dice
        assertTrue(v.filter { it.tipo == "tabacchi" || it.tipo == "edicola" }.all { "di solito" in it.note })
    }

    @Test
    fun leUsciteSonoDellaLoroStazione() {
        assertTrue(UsciteMetro.tutte.size > 200)
        val cipro = UsciteMetro.della(41.9076, 12.4478)
        assertTrue(cipro.toString(), cipro.size >= 2 && cipro.all { "Cipro" in it.strada || "Venticinque" in it.strada })
        assertEquals(emptyList<UscitaMetro>(), UsciteMetro.della(Double.NaN, Double.NaN))
    }

    @Test
    fun lUscitaVersoLaMeta() {
        // Re di Roma: verso ovest via Cerveteri, verso est largo Vercelli
        val ovest = UsciteMetro.per(41.8816, 12.5140, Punto(41.8816, 12.5040), false)
        val est = UsciteMetro.per(41.8816, 12.5140, Punto(41.8816, 12.5240), false)
        assertEquals("Esci su Via Cerveteri", ovest?.testo)
        assertEquals("Esci su Largo Vercelli", est?.testo)
        // a Ottaviano sono tutte allo stesso incrocio: non si dice niente
        assertNull(UsciteMetro.per(41.9093, 12.4585, Punto(41.9031, 12.4575), false))
        // con la sedia a rotelle: solo un'uscita che si sa accessibile
        assertNull(UsciteMetro.per(41.9038, 12.4886, Punto(41.8960, 12.4886), true))
        assertTrue(UsciteMetro.per(41.8902, 12.4931, Punto(41.8902, 12.4922), true)!!.testo.contains("accessibile"))
        // lontano dalla metro niente
        assertNull(UsciteMetro.per(41.95, 12.40, Punto(41.96, 12.40), false))
    }
}
