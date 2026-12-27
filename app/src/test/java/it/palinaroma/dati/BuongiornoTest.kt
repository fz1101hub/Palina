package it.palinaroma.dati

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Il buongiorno: quando, e cosa dice. */
class BuongiornoTest {
    // lunedi' 18 gennaio 2027
    private val alle = istanteARoma(2027, 1, 18, 7, 15)
    private val minuto = 60_000L

    private fun tappa(n: String) = Tappa(n, 41.9, 12.5, null, null, null, null, null)
    private fun tratto(modo: String, linea: String, parte: Long, minuti: Int) = Tratto(
        modo, parte, parte + minuti * minuto, parte, parte + minuti * minuto, false, minuti * 60, null, tappa("Da"), tappa("A"), linea, "", null, "",
        emptyList(), emptyList(), emptyList(), false, emptyList(),
    )

    private val viaggio = listOf(tratto("WALK", "", alle + 15 * minuto, 5), tratto("SUBWAY", "Metro A", alle + 20 * minuto, 20), tratto("BUS", "64", alle + 45 * minuto, 10))
        .let { Tragitto(it.first().partenza, it.last().arrivo, 0, 1, it) }

    private fun mattina(
        t: Tragitto? = viaggio, problemi: List<String> = emptyList(), sciopero: Sciopero? = null, pioggia: Pair<Long, Long>? = null, blocco: BloccoTraffico? = null,
        preparata: Long = alle, letti: Boolean = true,
    ) = MattinaBuongiorno(alle, t?.let { "Lavoro" }, t?.let { "t1" }, t, problemi, letti, sciopero, pioggia, blocco, preparata)

    @Test
    fun tuttoRegolare() {
        val n = componiBuongiorno(mattina())!!
        assertEquals("Buongiorno: tutto regolare", n.titolo)
        assertEquals("Lavoro: esci alle 07:30 con Metro A → 64, arrivi alle 08:10.", n.testo)
        assertEquals("tragitto:t1", n.apri)
        // senza aver letto gli avvisi non si promette niente
        assertEquals("Buongiorno", componiBuongiorno(mattina(letti = false))!!.titolo)
    }

    @Test
    fun conLaPioggiaLoScioperoEIProblemi() {
        val n = componiBuongiorno(mattina(problemi = listOf("Metro A, chiusa stazione Re di Roma"), pioggia = alle to alle + 105 * minuto))!!
        assertEquals("Buongiorno: attenzione al tuo tragitto", n.titolo)
        assertTrue(n.testo, "Metro A, chiusa stazione Re di Roma\nPiove fino alle 09:00 circa: prendi l'ombrello." in n.testo)
        val s = Sciopero("s", "lunedì 18 gennaio", "Sciopero di 24 ore", "Servizio garantito fino alle 8:30", "", null, true, false, 0, "")
        val c = componiBuongiorno(mattina(sciopero = s))!!
        assertEquals("Buongiorno: oggi c'è sciopero", c.titolo)
        assertTrue(c.testo, "Sciopero oggi: Servizio garantito fino alle 8:30" in c.testo)
    }

    @Test
    fun preparatoLaSeraPrimaLoDice() {
        val n = componiBuongiorno(mattina(preparata = istanteARoma(2027, 1, 17, 22, 5)))!!
        assertEquals("Buongiorno", n.titolo)
        assertTrue(n.testo, n.testo.endsWith("Preparato alle 22:05: tocca per i ritardi di adesso."))
    }

    @Test
    fun senzaNienteDaDireTace() {
        assertNull(componiBuongiorno(mattina(t = null)))
        assertNull(componiBuongiorno(mattina(t = null, pioggia = alle to alle + 60 * minuto)))
    }

    @Test
    fun quandoArriva() {
        val s = CodificaBuongiorno.leggi(null)
        assertTrue(s.attivo)
        assertEquals(listOf(alle, istanteARoma(2027, 1, 19, 7, 15)), prossimiBuongiorno(s, istanteARoma(2027, 1, 16, 12, 0), 2))
        assertEquals(emptyList<Long>(), prossimiBuongiorno(s.copy(attivo = false), alle, 2))
        val scelta = SceltaBuongiorno(false, setOf(6, 7), 500, "t2", 540)
        assertEquals(scelta, CodificaBuongiorno.leggi(CodificaBuongiorno.scrivi(scelta)))
        assertFalse(CodificaBuongiorno.leggi("{\"attivo\":false}").attivo)
        assertEquals(435, CodificaBuongiorno.leggi("rotto").minuti)
    }

    @Test
    fun quandoPioveTraDueOre() {
        fun ora(h: Int, mm: Double, p: Int = 80) = OraDiPioggia(istanteARoma(2027, 1, 18, h, 0) / 1000, mm, p)
        val p = listOf(ora(6, 2.0), ora(9, 0.5), ora(10, 0.0), ora(11, 1.0), ora(15, 1.0), ora(17, 5.0, 20))
        assertEquals(istanteARoma(2027, 1, 18, 9, 0) to istanteARoma(2027, 1, 18, 12, 0), quandoPiove(p, alle, alle + 12 * 3600_000))
        assertNull(quandoPiove(p, istanteARoma(2027, 1, 18, 16, 0), istanteARoma(2027, 1, 18, 20, 0)))
        // piove gia' quando arriva la notifica
        assertEquals(alle to istanteARoma(2027, 1, 18, 8, 0), quandoPiove(listOf(ora(7, 1.0)), alle, alle + 3600_000 * 5))
    }

    @Test
    fun iProblemiCheContano() {
        val sec = alle / 1000
        fun a(id: String, effetto: Int, titolo: String, linee: Set<String>, da: Long = 1, fino: Long = 0) =
            AvvisoServizio(id, listOf(da to fino), linee, emptySet(), false, effetto, mapOf("" to titolo), emptyMap(), null)
        val linee = mapOf("MEA" to "Metro A", "64" to "64")
        val avvisi = listOf(
            a("1", 4, "Deviata da mesi", setOf("64")), a("2", 4, "Deviata da stamattina", setOf("64"), da = sec - 3600),
            a("3", EFFETTO_STAZIONE_CHIUSA, "Metro A, chiusa stazione Re di Roma", setOf("MEA")), a("4", 1, "Sospesa", setOf("70")), a("5", 3, "Finito", setOf("64"), fino = sec - 60),
        )
        assertEquals(listOf("64 · Deviata da stamattina", "Metro A, chiusa stazione Re di Roma"), problemiDelTragitto(avvisi, linee, sec, true))
    }
}
