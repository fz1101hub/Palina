package it.palinaroma.dati

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MioTrenoTest {
    // martedi' 29 dicembre 2026
    private val parte = istanteARoma(2026, 12, 29, 7, 48)
    private val treno = MioTreno("t1", "S1", "Acilia", "F:RVURB", "Roma Nord", 0, "Flaminio", 7 * 60 + 48, Promemoria.FERIALI)

    private fun partenza(ora: Int, minuto: Int, ritardo: Int = 0, dalVivo: Boolean = true, cancellata: Boolean = false) =
        istanteARoma(2026, 12, 29, ora, minuto).let { PartenzaTransitous("c$ora$minuto", "F:RVURB", "Roma Nord", 0, "Flaminio", it + ritardo * 60_000L, it, dalVivo, cancellata, "S1") }

    @Test
    fun siScriveESiRilegge() {
        val elenco = listOf(treno, treno.copy(id = "t2", direzione = null, sempre = true, attivo = false, prima = 90, giorni = setOf(6)))
        assertEquals(elenco, CodificaMioTreno.leggi(CodificaMioTreno.scrivi(elenco)))
        assertEquals(emptyList<MioTreno>(), CodificaMioTreno.leggi("{rotto"))
        assertEquals(emptyList<MioTreno>(), CodificaMioTreno.leggi(null))
    }

    @Test
    fun quandoGuardare() {
        val min = 60_000L
        // la sera prima: domattina 45 minuti prima
        assertEquals(parte - 45 * min, prossimoControlloTreni(listOf(treno), parte - 10 * 60 * min))
        assertEquals(parte - 22 * min, prossimoControlloTreni(listOf(treno), parte - 45 * min))
        assertEquals(parte - 10 * min, prossimoControlloTreni(listOf(treno), parte - 20 * min))
        // partito: domani
        assertEquals(parte + 24 * 60 * min - 45 * min, prossimoControlloTreni(listOf(treno), parte - 5 * min))
        // di venerdi' sera si salta a lunedi'
        val venerdi = istanteARoma(2027, 1, 1, 20, 0)
        assertEquals(istanteARoma(2027, 1, 4, 7, 48), prossimaPartenza(treno, venerdi))
        assertNull(prossimoControlloTreni(listOf(treno.copy(attivo = false)), parte))
        assertNull(prossimoControlloTreni(listOf(treno.copy(giorni = emptySet())), parte))
        assertEquals(1, treniDaControllare(listOf(treno), parte - 45 * min).size)
        assertEquals(1, treniDaControllare(listOf(treno), parte + 10 * min).size)
        assertEquals(0, treniDaControllare(listOf(treno), parte - 60 * min).size)
        assertEquals(0, treniDaControllare(listOf(treno), parte + 30 * min).size)
    }

    @Test
    fun leNotizie() {
        val ok = notiziaTreno(treno, parte, listOf(partenza(7, 33), partenza(7, 48), partenza(8, 3)), null, null)
        assertEquals(StatoTreno.IN_ORARIO, ok.stato)
        assertEquals("Roma Nord delle 07:48", ok.titolo)
        assertFalse(ok.problema)
        val tardi = notiziaTreno(treno, parte, listOf(partenza(7, 48, 7)), null, null)
        assertEquals("7 min di ritardo: parte alle 07:55.", tardi.testo)
        assertTrue(tardi.problema)
        assertEquals(StatoTreno.IN_ORARIO, notiziaTreno(treno, parte, listOf(partenza(7, 48, 2)), null, null).stato)
        val via = notiziaTreno(treno, parte, listOf(partenza(7, 48, cancellata = true), partenza(8, 3)), null, null)
        assertEquals("Soppresso. Il prossimo parte alle 08:03.", via.testo)
        assertEquals(StatoTreno.SENZA_TEMPO_REALE, notiziaTreno(treno, parte, listOf(partenza(7, 48, dalVivo = false)), null, null).stato)
        assertEquals("Oggi parte alle 07:52, non alle 07:48.", notiziaTreno(treno, parte, listOf(partenza(7, 52)), null, null).testo)
        assertEquals("Oggi in orario non c'è: il più vicino parte alle 08:18.", notiziaTreno(treno, parte, listOf(partenza(8, 18)), null, null).testo)
        assertEquals(StatoTreno.NON_C_E, notiziaTreno(treno, parte, emptyList(), null, null).stato)
        // la rete non risponde: non e' un problema del treno
        val boh = notiziaTreno(treno, parte, null, null, null)
        assertEquals(StatoTreno.NON_SO, boh.stato)
        assertFalse(boh.problema)
    }

    @Test
    fun conAstral() {
        fun visto(ritardo: Int?, avviso: String?) = PassaggioLinea("F:RVURB", "Roma Nord", 0, "Flaminio", Passaggio(parte / 1000 + (ritardo ?: 0), "astral:1:2", ritardo != null, avviso, ritardo = ritardo))
        assertEquals(StatoTreno.BUS, notiziaTreno(treno, parte, null, null, visto(0, "bus sostitutivo")).stato)
        assertEquals(StatoTreno.SOPPRESSO, notiziaTreno(treno, parte, null, null, visto(null, "soppresso")).stato)
        assertEquals("12 min di ritardo: parte alle 08:00.", notiziaTreno(treno, parte, null, null, visto(720, null)).testo)
        assertEquals(StatoTreno.IN_ORARIO, notiziaTreno(treno, parte, null, null, visto(0, null)).stato)
    }

    @Test
    fun cosaDireESoloUnaVolta() {
        val ok = notiziaTreno(treno, parte, listOf(partenza(7, 48)), null, null)
        val tardi = notiziaTreno(treno, parte, listOf(partenza(7, 48, 7)), null, null)
        val ancora = notiziaTreno(treno, parte, listOf(partenza(7, 48, 8)), null, null)
        val molto = notiziaTreno(treno, parte, listOf(partenza(7, 48, 16)), null, null)
        assertFalse(daDireTreno(ok, null))
        assertTrue(daDireTreno(tardi, null))
        assertFalse(daDireTreno(ancora, tardi.chiave))
        assertTrue(daDireTreno(molto, tardi.chiave))
        // tornato in orario dopo un ritardo: si dice
        assertTrue(daDireTreno(ok, tardi.chiave))
        // chi vuole sapere anche quando va bene lo sa una volta
        val sempre = notiziaTreno(treno.copy(sempre = true), parte, listOf(partenza(7, 48)), null, null)
        assertTrue(daDireTreno(sempre, null))
        assertFalse(daDireTreno(sempre, sempre.chiave))
        // il ritardo di ieri non conta
        assertFalse(daDireTreno(ok, "t1|2026-12-28|RITARDO|1|"))
    }

    @Test
    fun dalTrenoToccato() {
        val r = RichiestaCorsa("x", "S1", "F:RVURB", 0, parte / 1000, null, null)
        val t = nuovoMioTreno(r, "Acilia", "Roma Nord", "Flaminio", 1)
        assertEquals(7 * 60 + 48, t.minuti)
        assertEquals(Promemoria.FERIALI, t.giorni)
        assertNotNull(mioTrenoDi(listOf(t), r))
        assertNull(mioTrenoDi(listOf(t), r.copy(previsto = r.previsto + 600)))
        assertEquals("Roma Nord delle 07:48 da Acilia", titoloMioTreno(t))
        assertEquals("verso Flaminio · nei giorni feriali · 45 min prima", sottoMioTreno(t))
        val n = notificheMieiTreni(listOf(t), parte - 60 * 60_000L)
        assertEquals(5, n.size)
        assertEquals(parte - 45 * 60_000L, n.first().alleMs)
        assertTrue(senzaMioTreno(conMioTreno(emptyList(), t), t.id).isEmpty())
    }
}
