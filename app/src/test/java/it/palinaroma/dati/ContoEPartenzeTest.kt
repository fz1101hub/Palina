package it.palinaroma.dati

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ContoEPartenzeTest {
    @Test
    fun convieneLAbbonamento() {
        // 2 viaggi alla settimana: 9 al mese, 13,50 euro
        val pochi = contoAbbonamento(2)
        assertEquals("Ti convengono i biglietti", pochi.risposta)
        assertEquals("13,50 €", pochi.righe.first { it.codice == "bit" }.prezzo)
        assertTrue(pochi.righe.first { it.codice == "bit" }.migliore)
        assertTrue(pochi.spiegazione, "24 viaggi al mese" in pochi.spiegazione && "167 viaggi all'anno" in pochi.spiegazione)
        // 4: 17 al mese, 25,50 euro: piu' dell'annuale (20,83) e meno del mensile
        assertEquals("Ti conviene l'annuale", contoAbbonamento(4).risposta)
        val tanti = contoAbbonamento(10)
        assertEquals("Ti conviene l'abbonamento", tanti.risposta)
        // 43 viaggi: 64,50 euro, 29,50 piu' del mensile
        assertTrue(tanti.spiegazione, "29,50 €" in tanti.spiegazione)
        assertEquals("35 €", tanti.righe.first { it.codice == "mese" }.prezzo)
        assertEquals(1, tanti.righe.count { it.migliore })
        assertTrue(tanti.righe.all { it.parte in 0.0..1.0 })
        assertEquals("0 €", contoAbbonamento(0).righe.first().prezzo)
    }

    @Test
    fun iViaggiPropostiVengonoDalMese() {
        val adesso = istanteARoma(2026, 12, 20, 10, 0)
        assertEquals(10 to false, viaggiProposti(emptyMap(), adesso))
        assertEquals(10 to false, viaggiProposti(mapOf("2026-12" to MeseDiario(viaggi = 2)), adesso))
        // 24 viaggi in 20 giorni: 8,4 alla settimana
        assertEquals(9 to true, viaggiProposti(mapOf("2026-12" to MeseDiario(viaggi = 24)), adesso))
        // il primo del mese conta anche quello prima
        val primo = istanteARoma(2026, 12, 1, 10, 0)
        assertEquals(7 to true, viaggiProposti(mapOf("2026-12" to MeseDiario(viaggi = 1), "2026-11" to MeseDiario(viaggi = 30)), primo))
    }
}
