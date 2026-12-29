package it.palinaroma.dati

import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettimanaTest {
    // domenica 3 gennaio 2027, alle 19: la settimana va da lunedi' 4 a domenica 10 (mercoledi' 6 e' festa)
    private val alle = istanteARoma(2027, 1, 3, 19, 0)
    private val dal = LocalDate(2027, 1, 4)
    private val mie = setOf("MEA", "64", "8")

    private fun ms(giorno: Int, ora: Int) = istanteARoma(2027, 1, giorno, ora, 0) / 1000
    private fun avviso(id: String, linee: Set<String>, titolo: String, da: Long, a: Long, effetto: Int = 4, causa: Int = 0, testo: String = "") =
        AvvisoServizio(id, listOf(da to a), linee, emptySet(), false, effetto, mapOf("" to titolo), mapOf("" to testo), null, causa)
    private fun notizia(id: Long, titolo: String, stati: Map<String, StatoServizio>, inizio: String? = null, fine: String? = null, testo: String = "", bus: Set<String> = emptySet()) =
        NotiziaMobilita(id, ms(2, 9), ms(2, 9), titolo, testo, "", false, stati, inizio = inizio, fine = fine, bus = bus)

    private fun settimana(feed: List<AvvisoServizio>?, notizie: List<NotiziaMobilita> = emptyList(), blocchi: List<BloccoTraffico> = emptyList(), linee: Set<String> = mie) =
        componiSettimana(feed, notizie, emptyList(), blocchi, linee, null, dal, alle)

    @Test
    fun quandoArriva() {
        assertEquals(emptyList<Long>(), prossimeSettimane(SceltaSettimana(), alle))
        val s = SceltaSettimana(attivo = true)
        assertEquals(listOf(istanteARoma(2027, 1, 10, 19, 0), istanteARoma(2027, 1, 17, 19, 0)), prossimeSettimane(s, alle, 2))
        assertEquals(alle, prossimeSettimane(s, alle - 1).single())
        assertEquals(istanteARoma(2027, 1, 7, 8, 30), prossimeSettimane(s.copy(giorno = 4, minuti = 510), alle).single())
        assertEquals(s.copy(giorno = 4, minuti = 510), CodificaSettimana.leggi(CodificaSettimana.scrivi(s.copy(giorno = 4, minuti = 510))))
        assertEquals(SceltaSettimana(), CodificaSettimana.leggi("{x"))
        assertEquals(dal, primoGiornoSettimana(alle))
        assertEquals(LocalDate(2027, 1, 3), primoGiornoSettimana(istanteARoma(2027, 1, 3, 9, 0)))
    }

    @Test
    fun giornoPerGiorno() {
        val feed = listOf(
            avviso("s", setOf("64"), "Sciopero di 24 ore", ms(8, 0), ms(9, 0), effetto = 1, causa = 4, testo = "Servizio garantito fino alle 8.30 e dalle 17 alle 20."),
            // la stessa deviazione, una per linea
            avviso("d1", setOf("64"), "Deviazione per lavori in Via Nazionale", ms(5, 6), ms(20, 20)),
            avviso("d2", setOf("8"), "Deviazione per lavori in Via Nazionale", ms(5, 6), ms(20, 20)),
            avviso("altrui", setOf("99"), "Deviazione lontana", ms(5, 6), ms(6, 20)),
            avviso("vecchia", setOf("64"), "Deviazione di mesi fa", ms(1, 6), 0L),
            avviso("ferma", setOf("8"), "Tram 8 sostituito da bus", ms(1, 6), ms(15, 20), effetto = 1),
        )
        val notizie = listOf(
            notizia(1, "Metro A, sabato e domenica stop tra Termini e Battistini", mapOf("MEA" to StatoServizio.INTERROTTA), "2027-01-09", "2027-01-10"),
            notizia(2, "Metro A, chiusa per lavori la stazione Spagna", mapOf("MEA" to StatoServizio.STAZIONE_CHIUSA), testo = "Lavori fino al 30 gennaio"),
            notizia(3, "Metro A, rallentamenti per un guasto", mapOf("MEA" to StatoServizio.INTERROTTA)),
        )
        val r = settimana(feed, notizie, listOf(BloccoTraffico(LocalDate(2027, 1, 10), listOf(450 to 750), true, null)))
        assertEquals("Da lunedì 4 gennaio a domenica 10 gennaio", r.periodo)
        assertEquals(
            listOf("Martedì 5 gennaio", "Mercoledì 6 gennaio", "Venerdì 8 gennaio", "Sabato 9 gennaio", "Domenica 10 gennaio", "Va avanti da prima"),
            r.giorni.map { it.titolo },
        )
        val lavori = r.giorni[0].voci.single()
        assertEquals("8, 64", lavori.titolo)
        assertEquals("Deviazione per lavori in Via Nazionale. Fino a mercoledì 20 gennaio.", lavori.testo)
        assertEquals("festivo", r.giorni[1].voci.single().tipo)
        assertEquals("sciopero", r.giorni[2].voci.single().tipo)
        assertTrue(r.giorni[2].voci.single().testo, "8.30" in r.giorni[2].voci.single().testo)
        assertEquals("Metro A", r.giorni[3].voci.single().titolo)
        assertTrue(r.giorni[3].voci.single().testo.endsWith("Fino a domenica 10 gennaio."))
        assertEquals("blocco", r.giorni[4].voci.single().tipo)
        // il guasto di oggi finisce oggi; i lavori della stazione e il tram fermo vanno avanti
        assertEquals(listOf("Metro A", "8"), r.giorni[5].voci.map { it.titolo })
        assertNull(r.messaggio)

        val n = notificaSettimana(r, alle)!!
        assertEquals("La tua settimana: c'è uno sciopero", n.titolo)
        assertEquals("settimana", n.apri)
        assertEquals("settimana:2027-01-03", n.id)
        assertEquals(6, n.testo.lines().size)
        assertTrue(n.testo, n.testo.startsWith("Martedì 5 gennaio: 8, 64 · Deviazione"))
        assertTrue(n.testo, "e 1 altro avviso" in n.testo)
    }

    @Test
    fun tranquillaOppureNonSiSa() {
        val feed = listOf(avviso("altrui", setOf("99"), "Deviazione lontana", ms(5, 6), ms(6, 20)))
        // la settimana dell'Epifania: il festivo si dice nella schermata, ma da solo non e' una notizia
        val r = settimana(feed)
        assertEquals(listOf("festivo"), r.giorni.flatMap { it.voci }.map { it.tipo })
        assertEquals(TestiSettimana.TRANQUILLA, notificaSettimana(r, alle)!!.titolo)
        val dopo = componiSettimana(feed, emptyList(), emptyList(), emptyList(), mie, null, LocalDate(2027, 1, 11), alle)
        assertEquals(TestiSettimana.NIENTE, dopo.messaggio)
        // senza rete non si dice "tranquilla"
        val nonSiSa = settimana(null)
        assertEquals(TestiSettimana.SENZA_RETE, nonSiSa.messaggio)
        assertNull(notificaSettimana(nonSiSa, alle))
        // senza linee: gli scioperi si', e come avere il resto
        val senza = settimana(listOf(avviso("s", emptySet(), "Sciopero di 4 ore", ms(7, 8), ms(7, 12), causa = 4)), linee = emptySet())
        assertEquals(TestiSettimana.SENZA_LINEE, senza.suggerimento)
        assertTrue(senza.giorni.any { g -> g.voci.any { it.tipo == "sciopero" } })
    }

    @Test
    fun leLinee() {
        val tue = LeTueLinee(setOf("64", "MEA"), emptySet())
        // spento "le tue linee" per gli avvisi: qui contano lo stesso; una linea tolta a mano no
        assertEquals(setOf("64", "MEA", "8"), lineeDellaSettimana(SceltaAvvisi(tue = false, frequenti = false), tue, setOf("8")))
        assertEquals(setOf("MEA", "8"), lineeDellaSettimana(SceltaAvvisi(linee = mapOf("64" to false)), tue, setOf("8")))
    }
}
