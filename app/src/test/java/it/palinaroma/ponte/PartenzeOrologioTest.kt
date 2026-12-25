package it.palinaroma.ponte

import it.palinaroma.dati.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Le partenze dal capolinea sugli orologi: richiesta dall'orologio, risposta dal telefono. */
class PartenzeOrologioTest {
    // lunedi' 30 novembre 2026 alle 11:53
    private val adessoMs = 1_796_036_000_000L

    @Test
    fun richiestaDallaRigaDellOrologio() {
        val bus = RigaOrologio("64", 0, "Stazione San Pietro", listOf(1L), false, lineaId = "64", direzione = 0)
        assertEquals(RichiestaPartenze("64", 0), bus.richiestaPartenze())
        // senza direzione, senza linea o per i treni: niente partenze
        assertNull(bus.copy(direzione = null).richiestaPartenze())
        assertNull(bus.copy(lineaId = "").richiestaPartenze())
        assertNull(bus.copy(lineaId = "T:FL1").richiestaPartenze())
        // la direzione arriva all'orologio con il tabellone
        val tabellone = TabelloneOrologio(adessoMs, listOf(FermataOrologio("70078", "Termini", "Palina 70078", true, null, listOf(bus))))
        assertEquals(0, CodificaOrologio.leggi(CodificaOrologio.scrivi(tabellone))!!.fermate.single().righe.single().direzione)
        // e la richiesta va e torna in JSON
        val r = RichiestaPartenze("C:SG335D", 1, domani = true)
        assertEquals(r, RichiestaPartenze.leggi(r.testoJson()))
        assertNull(RichiestaPartenze.leggi("{}"))
        assertNull(RichiestaPartenze.leggi("non json"))
    }

    @Test
    fun partenzeDalTelefonoAllOrologio() {
        val p = partenzeDiEsempio(RichiestaPartenze("64", 0), adessoMs)
        val letta = CodificaPartenzeOrologio.leggi(CodificaPartenzeOrologio.scrivi(p), adessoMs)!!
        assertEquals(p.chiave, letta.chiave)
        assertEquals(p.scheda, letta.scheda)
        assertEquals(1, letta.scheda.ore.flatMap { it.minuti }.count { it.prossima })
        assertTrue(letta.scheda.ore.flatMap { it.minuti }.any { it.passata })
        assertEquals(1, letta.scheda.altraDirezione)
        // la schermata resta aperta: piu' tardi la prossima e' un'altra
        fun prossima(s: it.palinaroma.dati.SchedaPartenze) = s.ore.flatMap { o -> o.minuti.filter { it.prossima }.map { o.ora + ":" + it.minuti } }.single()
        assertEquals("12:42", prossima(letta.scheda.aggiornata(adessoMs + 40 * 60_000L)))
        // un messaggio (telefono senza orario) resta un messaggio
        val vuota = PartenzeOrologio("64|0|false", adessoMs, schedaConMessaggio("Riprova"))
        val vuotaLetta = CodificaPartenzeOrologio.leggi(CodificaPartenzeOrologio.scrivi(vuota))!!
        assertEquals("Riprova", vuotaLetta.scheda.messaggio)
        assertTrue(vuotaLetta.scheda.ore.isEmpty())
        assertNull(CodificaPartenzeOrologio.leggi(""))
        assertFalse((Json.leggi(CodificaPartenzeOrologio.scrivi(vuota)) as Map<*, *>).containsKey("riepilogo"))
    }
}
