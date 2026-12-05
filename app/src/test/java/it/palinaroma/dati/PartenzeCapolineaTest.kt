package it.palinaroma.dati

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Partenze dal capolinea": la giornata dalle 3 alle 3, la tabella ora per ora, le corse della linea. */
class PartenzeCapolineaTest {
    @Test
    fun giornataDalleTreAlleTre() {
        // sabato 5 dicembre 2026 alle 10: la giornata comincia alle 3 di oggi
        val alleDieci = istanteARoma(2026, 12, 5, 10, 0)
        assertEquals(istanteARoma(2026, 12, 5, 3, 0), inizioGiornata(alleDieci, domani = false))
        assertEquals(istanteARoma(2026, 12, 6, 3, 0), inizioGiornata(alleDieci, domani = true))
        // alle 2 di notte e' ancora la giornata di ieri (le corse dopo mezzanotte)
        val alleDue = istanteARoma(2026, 12, 6, 2, 0)
        assertEquals(istanteARoma(2026, 12, 5, 3, 0), inizioGiornata(alleDue, domani = false))
    }

    @Test
    fun tabellaOraPerOra() {
        val orari = listOf(
            istanteARoma(2026, 12, 5, 5, 30), istanteARoma(2026, 12, 5, 6, 5), istanteARoma(2026, 12, 5, 6, 20),
            istanteARoma(2026, 12, 5, 6, 20), istanteARoma(2026, 12, 5, 6, 50), istanteARoma(2026, 12, 5, 0, 15, giorniDopo = 1),
        )
        val tabella = tabellaPartenze(orari.shuffled(), adessoMs = istanteARoma(2026, 12, 5, 6, 10))
        assertEquals(listOf("05", "06", "00"), tabella.map { it.ora })
        assertEquals(listOf("05", "20", "50"), tabella[1].minuti.map { it.minuti })
        assertTrue(tabella[0].minuti.single().passata)
        assertTrue(tabella[1].minuti[0].passata)
        // la prossima e' una sola
        assertEquals(listOf(false, true, false), tabella[1].minuti.map { it.prossima })
        assertFalse(tabella[2].minuti.single().passata)
        assertEquals("Alle 6: 05, 20, 50", tabella[1].perVoce)
    }

    @Test
    fun soloLaLineaELaDirezioneScelte() {
        fun p(linea: String, direzione: Int?, previsto: Long) =
            PartenzaTransitous("c$previsto", "", linea, direzione, "", previsto + 120_000, previsto, true, false, "f")
        val partenze = listOf(p("64", 0, 1000), p("64", 1, 2000), p("640", 0, 3000), p("64", null, 4000))
        // l'orario programmato, non quello col ritardo
        assertEquals(listOf(1000L, 4000L), orariDellaLinea(partenze, null, "64", "64", 0))
        assertEquals(listOf(2000L, 4000L), orariDellaLinea(partenze, null, "64", "64", 1))
    }
}
