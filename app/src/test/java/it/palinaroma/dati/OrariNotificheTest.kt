package it.palinaroma.dati

import it.palinaroma.ponte.QuandoAvvisare
import it.palinaroma.ponte.SvegliaDiscesa
import it.palinaroma.ponte.TestiSveglia
import it.palinaroma.ponte.anticipoAvviso
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Le ore scelte da chi usa Palina: scioperi, avvisi per domani, blocchi, abbonamento, e i "quanto prima". */
class OrariNotificheTest {
    // giovedi' 26 novembre 2026
    private fun alle(ore: Int, minuti: Int, giorniDopo: Int = 0) = istanteARoma(2026, 11, 26, ore, minuti, giorniDopo)

    private fun avviso(id: String, linee: Set<String>, titolo: String, inizio: Long, fine: Long = 0L, causa: Int = 1) =
        AvvisoServizio(id, listOf(inizio / 1000 to fine / 1000), linee, emptySet(), false, causa, mapOf("" to titolo), mapOf("" to ""), null)

    private fun notizia(id: Long, titolo: String, inizio: String) =
        NotiziaMobilita(id, alle(9, 0) / 1000, alle(9, 0) / 1000, titolo, "", "", false, statiDellaNotizia(titolo, ""), titolo, inizio = inizio, bus = busNominati(titolo))

    private val sciopero = avviso("s1", emptySet(), "Sciopero di 24 ore", alle(0, 0, 1), alle(0, 0, 2))
    private val lavori = avviso("f1", setOf("51"), "Lavori in via Labicana", alle(6, 0, 1))
    private val linee = setOf("51", "53")

    @Test
    fun siSalvanoESiRileggono() {
        val o = OrariNotifiche().con("abbonamento", 20 * 60).con("abbonamentoGiorni", 7).con("blocco", 8 * 60 + 5).con("appuntamenti", 45).con("volo", 120).con("biglietto", 20)
        assertEquals(o, CodificaOrariNotifiche.leggi(CodificaOrariNotifiche.scrivi(o)))
        assertEquals(OrariNotifiche(), CodificaOrariNotifiche.leggi(null))
        assertEquals(OrariNotifiche(), CodificaOrariNotifiche.leggi("boh"))
        // un pezzo solo: gli altri restano quelli di sempre
        assertEquals(OrariNotifiche(volo = 60), CodificaOrariNotifiche.leggi("{\"volo\":60}"))
        val s = SceltaAvvisi().conOra("scioperi", 8 * 60).conOra("domani", 21 * 60 + 30)
        assertEquals(s, CodificaSceltaAvvisi.leggi(CodificaSceltaAvvisi.scrivi(s), false))
        // le scelte salvate prima non avevano l'ora
        assertEquals(17 * 60, CodificaSceltaAvvisi.leggi("{\"scioperi\":true}", true).oraScioperi)
        assertEquals(listOf(-1, -1, -1, 8 * 60, 21 * 60 + 30), vociAvvisi(s).map { it.ora })
    }

    @Test
    fun loScioperoArrivaAllOraScelta() {
        fun n(ora: Long, dalle: Int) = notificaSciopero(scioperi(listOf(sciopero), ora / 1000), emptySet(), ora / 1000, dalle)
        assertNull(n(alle(9, 59), 10 * 60))
        assertEquals("Sciopero domani", n(alle(10, 0), 10 * 60)!!.titolo)
        assertNull(n(alle(18, 0), 21 * 60 + 30))
        assertNotNull(n(alle(21, 30), 21 * 60 + 30))
        // se la sera prima non e' arrivato, la mattina stessa
        assertEquals("Sciopero oggi", n(alle(7, 0, 1), 21 * 60 + 30)!!.titolo)
    }

    @Test
    fun domaniSiDiceAncheQuelloSaputoDopo() {
        val stop = notizia(1, "Venerdì temporanea deviazione per la linea 53", "2026-11-27")
        val (prima, dette) = avvisiDiDomani(listOf(lavori), listOf(stop), linee, null, emptySet(), alle(8, 0))!!
        assertEquals(2, prima.testo.lines().size)
        assertNull(avvisiDiDomani(listOf(lavori), listOf(stop), linee, null, dette, alle(12, 0)))
        // ripubblicato con un altro codice: e' sempre lo stesso
        assertNull(avvisiDiDomani(listOf(lavori.copy(id = "f9")), listOf(stop), linee, null, dette, alle(12, 0)))
        val nuovo = avviso("f2", setOf("53"), "Corteo in centro", alle(15, 0, 1))
        val (dopo, _) = avvisiDiDomani(listOf(lavori, nuovo), listOf(stop), linee, null, dette, alle(18, 0))!!
        assertEquals("53 · Corteo in centro", dopo.testo)
        assertFalse(dopo.id == prima.id)
    }

    @Test
    fun leOreDaGuardare() {
        val s = SceltaAvvisi().conOra("scioperi", 8 * 60).conOra("domani", 21 * 60)
        assertEquals(alle(8, 0), prossimaOraAvvisi(s, alle(7, 0)))
        assertEquals(alle(21, 0), prossimaOraAvvisi(s, alle(8, 0)))
        assertEquals(alle(8, 0, 1), prossimaOraAvvisi(s, alle(21, 0)))
        assertEquals(alle(21, 0, -1), ultimaOraAvvisi(s, alle(7, 0)))
        assertEquals(alle(8, 0), ultimaOraAvvisi(s, alle(8, 0)))
        assertEquals(alle(21, 0, 1), prossimaOraAvvisi(s.copy(scioperi = false), alle(21, 0)))
        assertNull(prossimaOraAvvisi(s.copy(scioperi = false, domani = false), alle(7, 0)))
    }

    @Test
    fun lIPhoneLiPreparaPrima() {
        val s = SceltaAvvisi().conOra("scioperi", 20 * 60).conOra("domani", 21 * 60)
        fun prepara(scelta: SceltaAvvisi, visti: Set<String>, ora: Long) = programmaAvvisi(listOf(sciopero, lavori), emptyList(), emptyList(), linee, null, scelta, visti, ora)
        val pronti = prepara(s, emptySet(), alle(9, 0))
        assertEquals(listOf(alle(20, 0) to "Sciopero domani", alle(21, 0) to "Domani sulle tue linee"), pronti.map { it.alleMs to it.notifica.titolo })
        // dal giorno prima si sa gia': resta per la sera giusta
        assertEquals(listOf(alle(20, 0), alle(21, 0)), prepara(s, emptySet(), alle(22, 0, -1)).map { it.alleMs })
        // l'ora di oggi e' passata: non si programma nel passato
        assertTrue(prepara(s, emptySet(), alle(21, 30)).isEmpty())
        assertTrue(prepara(s.copy(scioperi = false, domani = false), emptySet(), alle(9, 0)).isEmpty())
        // salvati e riletti; passata l'ora sono arrivati e non si ripetono
        val letti = CodificaProgrammati.leggi(CodificaProgrammati.scrivi(pronti))
        assertEquals(pronti.map { Triple(it.alleMs, it.notifica.id, it.chiavi) }, letti.map { Triple(it.alleMs, it.notifica.id, it.chiavi) })
        assertEquals(emptySet<String>(), conProgrammati(emptySet(), letti, alle(19, 59)))
        val visti = conProgrammati(emptySet(), letti, alle(21, 5))!!
        assertNull(notificaSciopero(scioperi(listOf(sciopero), alle(21, 5) / 1000), visti, alle(21, 5) / 1000, s.oraScioperi))
        assertNull(avvisiDiDomani(listOf(lavori), emptyList(), linee, null, visti, alle(21, 5)))
        assertNull(conProgrammati(null, letti, alle(21, 5)))
    }

    @Test
    fun abbonamentoBloccoEBiglietto() {
        val a = Abbonamento("mese", "2026-11-30")
        fun il(giorno: Int, ore: Int, minuti: Int = 0) = istanteARoma(2026, 11, giorno, ore, minuti)
        val o = OrariNotifiche(abbonamento = 20 * 60 + 15, abbonamentoGiorni = 7)
        val avvisi = avvisiAbbonamento(a, o)
        assertEquals(listOf(il(23, 20, 15), il(30, 20, 15)), avvisi.map { it.quando })
        assertEquals("L'abbonamento scade tra 7 giorni", avvisi[0].titolo)
        // fino a mezzanotte: il giorno dopo "scade oggi" sarebbe falso
        assertEquals(istanteARoma(2026, 12, 1, 0, 0), avvisi[1].fino)
        assertEquals("L'abbonamento scade domani", avvisiAbbonamento(a, o.con("abbonamentoGiorni", 1)).first().titolo)
        assertEquals(listOf(il(30, 20, 15)), avvisiAbbonamento(a, o.con("abbonamentoGiorni", 0)).map { it.quando })

        val sabato = istanteARoma(2027, 1, 23, 10, 0)
        val b = blocchiTraffico(emptyList(), sabato)
        assertEquals(istanteARoma(2027, 1, 23, 8, 30), avvisiBlocco(b, sabato, 8 * 60 + 30).first().alleMs)
        // la mezzanotte e' passata: "domani" non e' piu' vero
        assertTrue(avvisiBlocco(b, istanteARoma(2027, 1, 24, 0, 5), 23 * 60).none { it.giorno == "2027-01-24" })

        val bit = BigliettoTimbrato("BIT", alle(10, 0))
        assertEquals(bit.scade - 15 * 60_000, avvisoBiglietto(bit, bit.dal)!!.quando)
        assertEquals(bit.scade - 40 * 60_000, avvisoBiglietto(bit, bit.dal, 40)!!.quando)
        assertEquals(bit.scade - 60 * 60_000, avvisoBiglietto(bit, bit.dal, 60)!!.quando)
    }

    @Test
    fun quantoPrima() {
        val p = PartenzaAppuntamento("x", "", "", "", alle(15, 0), alle(16, 0), alle(14, 50), "", "", "", "")
        assertEquals(alle(14, 50), p.quandoAvvisare(OrariNotifiche()))
        assertEquals(alle(14, 0), p.quandoAvvisare(OrariNotifiche(appuntamenti = 60)))
        assertEquals(alle(13, 0), p.copy(id = ID_VOLO).quandoAvvisare(OrariNotifiche(volo = 120)))
        assertEquals(0L, p.copy(avvisoAlle = 0).quandoAvvisare(OrariNotifiche()))
        assertEquals(listOf("10 min prima", "1 ora prima", "Un'ora e mezza prima", "2 ore prima", "50 min prima"), listOf(10, 60, 90, 120, 50).map { testoAnticipo(it) })
        // la scelta di adesso c'e' sempre, anche se non e' tra quelle proposte
        assertTrue(TestiOrari.opzioni("volo", 50).any { it.valore == 50 })
        assertEquals("1 giorno prima", TestiOrari.scelta("abbonamentoGiorni", 1))
        assertTrue(OrariNotifiche.APPUNTAMENTI.let { TestiOrari.opzioni(it, 10) }.map { it.valore }.let { it == it.sorted() })
        // avvisami quando il bus e' a dieci minuti; svegliami dieci o quindici minuti prima
        assertEquals(600L, anticipoAvviso(QuandoAvvisare.da("dieci"), 3))
        assertEquals(listOf("prima", "due", "cinque", "dieci", "quindici"), SvegliaDiscesa.entries.map { it.codice })
        assertEquals("15 minuti prima", TestiSveglia.etichetta("quindici"))
    }
}
