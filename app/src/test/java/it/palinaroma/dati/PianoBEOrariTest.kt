package it.palinaroma.dati

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Il piano B, gli orari degli avvisi, gli avvisi per domani, le fermate sospese e lo storico della metro. */
class PianoBEOrariTest {
    // giovedi' 26 novembre 2026
    private fun alle(ore: Int, minuti: Int, giorniDopo: Int = 0) = istanteARoma(2026, 11, 26, ore, minuti, giorniDopo)

    @Test
    fun orari() {
        val s = SceltaAvvisi(metro = true).conVoce("orari", true)
        assertTrue(s.inOrario(alle(7, 0)) && s.inOrario(alle(9, 29)) && s.inOrario(alle(18, 0)))
        assertFalse(s.inOrario(alle(9, 30)) || s.inOrario(alle(13, 0)) || s.inOrario(alle(6, 59)))
        // sabato no, se non si aggiunge
        assertFalse(s.inOrario(alle(8, 0, 2)))
        assertTrue(s.conGiorno(6, true).inOrario(alle(8, 0, 2)))
        assertTrue(s.conVoce("orari", false).inOrario(alle(3, 0, 2)))
        // una fascia a cavallo della mezzanotte, il venerdi': vale anche il sabato alle 1
        val notte = s.conFascia(1, 22 * 60, 2 * 60)
        assertTrue(notte.inOrario(alle(23, 0, 1)) && notte.inOrario(alle(1, 0, 2)))
        assertFalse(notte.inOrario(alle(1, 0, 3)))
        val tutto = notte.conGiorno(6, true).conCampanella("64", true)
        assertEquals(tutto, CodificaSceltaAvvisi.leggi(CodificaSceltaAvvisi.scrivi(tutto), false))
        assertEquals(SceltaAvvisi(), CodificaSceltaAvvisi.leggi("{\"fasce\":[[1]],\"giorni\":\"x\"}", true))
    }

    private fun notizia(id: Long, titolo: String, quando: Long, testo: String = "", inizio: String? = null, bus: Set<String> = busNominati("$titolo\n$testo")) =
        NotiziaMobilita(id, quando / 1000, quando / 1000, titolo, testo, "", false, statiDellaNotizia(titolo, testo), titolo, inizio = inizio, bus = bus)

    @Test
    fun fuoriOrarioSiAspetta() {
        val linee = setOf("MEA")
        val stop = notizia(10, "Metro A, stop Battistini-Ottaviano. Bus sostitutivi", alle(13, 0))
        // alle 13 non si dice e non si segna come detta
        val fuori = notizieDaDire(listOf(stop), linee, emptySet(), null, alle(13, 5), inOrario = false)
        assertTrue(fuori.notifiche.isEmpty())
        // alle 17 e' ancora ferma: adesso si'
        val dentro = notizieDaDire(listOf(stop), linee, fuori.visti, null, alle(17, 0))
        assertEquals("Metro A: servizio interrotto", dentro.notifiche.single().titolo)
        assertEquals(listOf("MEA"), dentro.notifiche.single().chiuse)
        // riprende alle 20, fuori orario: la notifica sul telefono non deve restare sbagliata
        val ripresa = notizia(10, "Metro A, servizio ripristinato su intera tratta", alle(20, 0))
        assertEquals("Metro A: servizio ripreso", notizieDaDire(listOf(ripresa), linee, dentro.visti, null, alle(20, 5), inOrario = false).notifiche.single().titolo)
    }

    private fun avviso(id: String, linee: Set<String>, titolo: String, inizio: Long = 0, testo: String = "") =
        AvvisoServizio(id, if (inizio > 0) listOf(inizio / 1000 to 0L) else emptyList(), linee, emptySet(), false, 4, mapOf("" to titolo), mapOf("" to testo), null)

    @Test
    fun domani() {
        val sera = alle(18, 30)
        val linee = setOf("51", "85", "53", "MEC")
        val feed = listOf(
            avviso("f1", setOf("51"), "VIA DEI FORI PEDONALE", alle(0, 1, 1)),
            avviso("f2", setOf("85", "87"), "VIA DEI FORI PEDONALE", alle(0, 1, 1)),
            avviso("f3", setOf("53"), "Mercato di Natale in viale della XVII Olimpiade", alle(6, 0, 1)),
            avviso("f4", setOf("51"), "Tra tre giorni", alle(6, 0, 3)),
            avviso("f5", setOf("51"), "Gia' in corso", alle(6, 0, -3)),
            avviso("f6", setOf("280"), "Non e' una tua linea", alle(6, 0, 1)),
        )
        val notizie = listOf(
            notizia(1, "Venerdì temporanea deviazione per la linea 53", alle(12, 0, -2), inizio = "2026-11-27"),
            notizia(2, "Metro C, venerdì stop tra Giardinetti e Pantano", alle(12, 0, -2), inizio = "2026-11-27"),
        )
        val (n, dette) = avvisiDiDomani(feed, notizie, linee, null, emptySet(), sera)!!
        assertEquals("Domani sulle tue linee", n.titolo)
        assertEquals(
            listOf("53 · Venerdì temporanea deviazione per la linea 53", "Metro C · Metro C, venerdì stop tra Giardinetti e Pantano", "51, 85 · VIA DEI FORI PEDONALE"),
            n.testo.lines(),
        )
        assertEquals("home", n.apri)
        // una volta per sera, e il giorno dopo non si ripete una per una
        assertNull(avvisiDiDomani(feed, notizie, linee, null, dette, sera + 3_600_000))
        val tue = LeTueLinee(linee, emptySet())
        val dopo = nuoviAvvisiPerTe(feed, tue, emptyMap(), dette, alle(8, 0, 1) / 1000, conDomani = true)
        assertEquals(listOf("51 · Deviazione"), dopo.notifiche.map { it.titolo })
        // con l'avviso per domani, il feed non anticipa quello che dira' la sera prima
        assertTrue(nuoviAvvisiPerTe(listOf(feed[3]), tue, emptyMap(), setOf("x"), alle(8, 0, 2) / 1000, conDomani = true).notifiche.isEmpty())
        assertEquals(1, nuoviAvvisiPerTe(listOf(feed[3]), tue, emptyMap(), setOf("x"), alle(8, 0, 2) / 1000).notifiche.size)
        assertNull(avvisiDiDomani(feed, notizie, setOf("64"), null, emptySet(), sera))
    }

    @Test
    fun fermateSospese() {
        // tre fermate in fila, a circa 110 metri
        fun f(id: String, nome: String, i: Int) = Fermata(id, id, nome, 41.9 + i * 0.001, 12.5)
        val percorso = listOf(f("70001", "Uno", 0), f("70002", "Due", 1), f("70003", "Tre", 2), f("70004", "Quattro", 3))
        val a = avviso("x", setOf("64"), "Deviazione", testo = "La linea non fa le fermate 70002 e 70003. In alternativa, utilizzare la fermata 70004.")
        val s = fermateSospeseDellaLinea(listOf(a), "64", percorso, 0)
        assertEquals(listOf("70002", "70003"), s.map { it.fermataId })
        assertEquals(listOf("Uno", "Quattro"), s.map { it.vicina!!.nome })
        assertEquals("Saltata · la più vicina: Uno, 110 m", s[0].testo)
        // un'altra linea, un avviso di domani, o tutte le fermate: niente
        assertTrue(fermateSospeseDellaLinea(listOf(a), "70", percorso, 0).isEmpty())
        assertTrue(fermateSospeseDellaLinea(listOf(a.copy(periodi = listOf(1000L to 0L))), "64", percorso, 10).isEmpty())
        assertTrue(fermateSospeseDellaLinea(listOf(a), "64", percorso.subList(1, 3), 0).isEmpty())
        // la metro: dal nome
        val metro = listOf(f("AP1", "Manzoni (MA)", 0), f("AP2", "Re di Roma (MA)", 1), f("AP3", "Ponte Lungo (MA)", 2))
        val chiusa = notizia(3, "Metro A, chiusa stazione Re di Roma", alle(9, 0)).comeAvviso()!!
        val r = fermateSospeseDellaLinea(listOf(chiusa), "MEA", metro, 0).single()
        assertEquals("AP2", r.fermataId)
        assertTrue(r.testo.startsWith("Chiusa · la più vicina: "))
        // una tratta ferma: il capolinea e quelle in mezzo, non la stazione dove i treni arrivano dall'altra parte
        val linea = listOf(f("AP1", "Battistini (MA)", 0), f("AP2", "Cornelia (MA)", 1), f("AP3", "Ottaviano (MA)", 2), f("AP4", "Lepanto (MA)", 3))
        val stop = notizia(4, "Metro A, stop Battistini-Ottaviano. Bus sostitutivi", alle(9, 0)).comeAvviso()!!
        val ferme = fermateSospeseDellaLinea(listOf(stop), "MEA", linea, 0)
        assertEquals(listOf("AP1", "AP2"), ferme.map { it.fermataId })
        assertEquals("Servizio interrotto · la più vicina: Ottaviano (MA), 110 m", ferme[1].testo)
        assertEquals(listOf("AP2", "AP1"), fermateSospeseDellaLinea(listOf(stop), "MEA", linea.reversed(), 0).map { it.fermataId })
        // ferma tutta: lo dice l'avviso, non una stazione alla volta
        val tutta = notizia(5, "Metro A, servizio interrotto su intera tratta", alle(9, 0)).comeAvviso()!!
        assertTrue(fermateSospeseDellaLinea(listOf(tutta), "MEA", linea, 0).isEmpty())
    }

    private fun tappa(nome: String, lat: Double) = Tappa(nome, lat, 12.5, null, null, null, null, null)

    private fun tragitto(linea: String, modo: String, partenza: Long, minuti: Int): Tragitto {
        val arrivo = partenza + minuti * 60_000L
        val t = Tratto(modo, partenza, arrivo, partenza, arrivo, false, minuti * 60, null, tappa("A", 41.90), tappa("B", 41.95), linea, "", null, "", emptyList(), emptyList(), emptyList(), false, emptyList(), lineaId = "it-Lazio-Rome_$linea")
        return Tragitto(partenza, arrivo, minuti * 60, 0, listOf(t))
    }

    @Test
    fun ilPianoB() {
        val t = TragittoSalvato("t1", "Casa → Lavoro", Luogo("Casa", "", 41.90, 12.5, TipoLuogo.LUOGO), Luogo("Lavoro", "", 41.95, 12.5, TipoLuogo.LUOGO))
        val metro = LineaEvitata("Metro A", "SUBWAY", 0)
        val com = tragitto("Metro A", "SUBWAY", alle(8, 0), 20)
        val piu = listOf(com, tragitto("490", "BUS", alle(8, 10), 45), tragitto("70", "BUS", alle(8, 2), 32))
        val b = scegliPianoB(t, listOf(metro), com, piu)!!
        // arriva alle 8:34 invece che alle 8:20
        assertEquals(14, b.minutiInPiu)
        assertEquals("Piano B per Casa → Lavoro: 70 · nessun cambio · 32 min (arrivi 14 min dopo)", b.testo)
        assertEquals("Senza Metro A · esci alle 08:02", b.senza)
        assertNull(scegliPianoB(t, listOf(metro), com, listOf(com)))
        // tre cambi per arrivare quattro minuti prima non valgono la pena; per arrivare mezz'ora prima si'
        val tanti = tragitto("492", "BUS", alle(8, 0), 30).copy(cambi = 3)
        assertEquals("70 · nessun cambio · 32 min", scegliPianoB(t, listOf(metro), com, piu + tanti)!!.viaggio)
        assertTrue(scegliPianoB(t, listOf(metro), com, listOf(piu[1].let { it.copy(arrivo = it.arrivo + 1_800_000) }, tanti))!!.viaggio.startsWith("492"))

        // dalla notifica: il tragitto senza la Metro A, per tre ore
        val r = leggiPianoB(b.apri)!!
        assertEquals("t1", r.tragittoId)
        assertEquals(listOf(metro), r.evitate)
        val evitate = conPianoB(listOf(LineaEvitata("64", "BUS", 0, alle(7, 0))), r.evitate, alle(8, 0))
        assertEquals(listOf("64", "Metro A"), lineeEvitateAttive(evitate, alle(10, 59)).map { it.nome })
        assertEquals(listOf("64"), lineeEvitateAttive(evitate, alle(11, 1)).map { it.nome })
        // gia' evitata a mano: resta per 24 ore
        val mia = metro.copy(dalMs = alle(7, 0))
        assertEquals(listOf(mia), conPianoB(listOf(mia), r.evitate, alle(8, 0)))
        assertNull(leggiPianoB("tragitto:t1"))
    }

    @Test
    fun loStorico() {
        fun json(id: Int, slug: String, titolo: String, da: String, a: String, testo: String = "") =
            """{"id":$id,"date_gmt":"$da","modified_gmt":"$a","link":"https://romamobilita.it/infomobilita/$slug/","title":{"rendered":"$titolo"},"content":{"rendered":"<p>$testo</p>"},"categories":[2656,2258]}"""
        // vere, novembre e dicembre 2026
        val notizie = leggiNotizieMobilita(
            listOf(
                json(1, "metro-a-bus-sostitutivi-san-giovanni-ottaviano", "Metro A, ripristinato il servizio sulla tratta San Giovanni-Ottaviano", "2026-12-20T18:30:13", "2026-12-20T20:07:11"),
                json(2, "metro-a-chiusa-stazione-cinecitta", "Metro A, riaperta stazione Cinecittà", "2026-12-01T16:31:00", "2026-12-01T17:05:00"),
                json(3, "metro-a-bus-nella-tratta-termini-arco-di-travertino", "Metro A, servizio riattivato su intera tratta", "2026-11-30T13:17:00", "2026-11-30T13:52:00"),
                json(4, "metro-a-riaperta-stazione-spagna", "Metro A, riaperta la stazione Spagna", "2026-12-08T11:11:00", "2026-12-08T16:11:00"),
                // il servizio ripreso in una notizia a parte non e' un'altra interruzione
                json(5, "metro-a-servizio-ripristinato-su-intera-tratta", "Metro A: servizio ripristinato su intera tratta", "2026-11-30T14:36:00", "2026-11-30T14:36:00"),
                json(6, "metro-a-chiusa-stazione-manzoni-3", "Metro A, riaperta stazione Manzoni", "2026-10-29T07:30:00", "2026-10-29T07:55:00"),
                json(7, "sabato-12-dicembre-bus-al-posto-dei-tram-sulle-linee-2-3-e-8", "Oggi bus al posto dei tram sulle linee 2, 3 e 8", "2026-12-10T18:43:00", "2026-12-12T08:07:00"),
            ).joinToString(",", "[", "]"),
        )
        val ora = istanteARoma(2026, 12, 24, 19, 0)
        val s = storicoLinea(notizie, "MEA", ora)
        assertEquals("Ultimi 30 giorni: 2 interruzioni, 2 stazioni chiuse. Di solito riprende in 35 min.", s.testo)
        assertEquals("20/12 alle 19:30 · dopo 1 h 36 min", s.stop.first().sotto)
        assertNull(s.stop.single { "Spagna" in it.titolo }.durata)
        assertEquals("12/12 · programmata", storicoLinea(notizie, "8", ora).stop.single().sotto)
        assertEquals("Ultimi 30 giorni: nessuna interruzione tra le notizie di Roma Mobilità.", storicoLinea(notizie, "MEC", ora).testo)
    }
}
