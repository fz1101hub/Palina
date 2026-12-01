package it.palinaroma.dati

import it.palinaroma.ponte.Discesa
import it.palinaroma.ponte.Seguimento
import it.palinaroma.ponte.testoCondividi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

/** "Di solito a quest'ora", la notte, l'affollamento e il messaggio per chi ti aspetta. */
class AbitudiniENotteTest {
    // giovedi' 26 novembre 2026; lunedi' 23 e' tre giorni prima
    private fun alle(ore: Int, minuti: Int, giorniDopo: Int = 0) = istanteARoma(2026, 11, 26, ore, minuti, giorniDopo)

    @Test
    fun fermataAbituale() {
        var storico = emptyMap<String, List<Long>>()
        // lunedi', martedi' e mercoledi' verso le 8 apri "70078"; due volte di fila contano una
        for (giorno in -3..-1) storico = conApertura(storico, "70078", alle(8, 5, giorno))
        storico = conApertura(storico, "70078", alle(8, 20, -1))
        assertEquals(3, storico["70078"]!!.size)
        // e due giorni soli un'altra fermata
        for (giorno in -2..-1) storico = conApertura(storico, "70100", alle(8, 0, giorno))

        assertEquals("70078", fermataAbituale(storico, alle(8, 30)))
        // fuori dall'ora, di sabato o se e' gia' in cima: niente
        assertNull(fermataAbituale(storico, alle(12, 0)))
        assertNull(fermataAbituale(storico, alle(8, 30, 2)))
        assertNull(fermataAbituale(storico, alle(8, 30), escluse = setOf("70078")))

        // si salva e si rilegge uguale; un testo rovinato non rompe niente
        val testo = CodificaAbitudini.scrivi(storico)
        assertEquals(storico, CodificaAbitudini.leggi(testo))
        assertTrue(CodificaAbitudini.leggi("{rotto").isEmpty())
        assertEquals(testo, conAperturaTesto(testo, "70078", alle(8, 30, -1)))

        // dopo quattro settimane si dimentica
        val dopo = conApertura(storico, "70200", alle(8, 0, 30))
        assertEquals(setOf("70200"), dopo.keys)

        assertEquals("Di solito a quest'ora · Lavoro", titoloAbituale("Lavoro"))
        assertEquals("Di solito a quest'ora", titoloAbituale(null))
    }

    @Test
    fun notte() {
        // giovedi': la metro chiude alle 23:30
        assertNull(avvisoNotte(alle(12, 0)))
        assertEquals("La metro chiude: ultime partenze dai capolinea alle 23:30.", avvisoNotte(alle(23, 0)))
        val chiusa = "Metro chiusa fino alle 5:30: di notte passano i bus notturni (le linee n)."
        assertEquals(chiusa, avvisoNotte(alle(23, 45)))
        assertEquals(chiusa, avvisoNotte(alle(5, 0, 1)))
        assertNull(avvisoNotte(alle(5, 30, 1)))
        // venerdi' sera fino all'1:30 di sabato
        assertNull(avvisoNotte(alle(23, 45, 1)))
        assertEquals("La metro chiude: ultime partenze dai capolinea alle 1:30.", avvisoNotte(alle(1, 0, 2)))
        assertEquals(chiusa, avvisoNotte(alle(2, 0, 2)))
    }

    @Test
    fun affollamento() {
        // generato con gtfs-realtime-bindings: in piedi, poi "nessun dato"
        val feed = Base64.getDecoder().decode(
            "CgUKAzIuMBI4CgJ2MSIyCg4KBVQ3MTRBKgM3MTQwABIKDZqZJ0IVAABIQSig4abXBkIMCgQ0NTIxEgQ0NTIxSAMSLgoCdjIiKAoKCgRU" +
                "NjRYKgI2NBIKDdejJ0IVCtdHQSig4abXBkIGCgQzMDAxSAc=",
        )
        val mezzi = FeedTempoReale.mezzi(feed)
        assertEquals(listOf(3, null), mezzi.map { it.affollamento })
        assertEquals("in piedi", testoAffollamento(3))
        assertEquals("posti liberi", testoAffollamento(1))
        assertNull(testoAffollamento(null))
        assertEquals(4, livelloAffollamento(5))
        assertEquals(0, livelloAffollamento(null))
    }

    @Test
    fun condividiIlTuoArrivo() {
        val t0 = 1793700000L
        val s = Seguimento(
            fermataId = "70078", fermata = "P.za Venezia", chiaveLinea = "64", lineaId = "64", linea = "64",
            capolinea = "Stazione S. Pietro", colore = 0, obiettivo = t0 + 600, tempoReale = true,
            inizio = t0 * 1000, aggiornato = t0 * 1000,
        )
        val ora = oraARoma((t0 + 600) * 1000)
        assertEquals("Prendo il 64 delle $ora a P.za Venezia, verso Stazione S. Pietro.", testoCondividi(s))
        val aBordo = s.copy(discesa = Discesa("70100", "Corso Vittorio", t0 + 1200, t0 + 1100, true))
        assertEquals(
            "Sono sul 64 verso Stazione S. Pietro: arrivo a Corso Vittorio verso le ${oraARoma((t0 + 1200) * 1000)}.",
            testoCondividi(aBordo),
        )
    }
}
