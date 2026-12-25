package it.palinaroma.dati

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Promemoria ricorrenti, avvisi sulle tue linee e scioperi. */
class PromemoriaEAvvisiTest {
    // giovedi' 26 novembre 2026
    private fun alle(ore: Int, minuti: Int, giorniDopo: Int = 0) = istanteARoma(2026, 11, 26, ore, minuti, giorniDopo)

    private val il64 = promemoriaPerLinea("70078", "64", "Stazione S. Pietro", "64", "cinque", 8 * 60 + 10)

    @Test
    fun quandoScatta() {
        // giovedi' alle 7: oggi alle 8:10
        assertEquals(alle(8, 10), prossimeVolte(il64, alle(7, 0)).first())
        // giovedi' alle 9: venerdi' alle 8:10, poi lunedi'
        assertEquals(listOf(alle(8, 10, 1), alle(8, 10, 4)), prossimeVolte(il64, alle(9, 0), 2))
        // solo la domenica
        val domenica = il64.copy(giorni = setOf(7))
        assertEquals(alle(8, 10, 3), prossimoPromemoria(listOf(domenica), alle(9, 0)))
        // spento: mai
        assertTrue(prossimeVolte(il64.copy(attivo = false), alle(7, 0)).isEmpty())
        // adesso (anche con qualche minuto di ritardo della sveglia)
        assertEquals(listOf(il64), promemoriaDaMostrare(listOf(il64), alle(8, 12)))
        assertTrue(promemoriaDaMostrare(listOf(il64), alle(8, 40)).isEmpty())
        assertTrue(promemoriaDaMostrare(listOf(domenica), alle(8, 10)).isEmpty())
        // da dove si e' guardato l'ultima volta: niente ripetizioni, anche a cavallo della mezzanotte
        assertEquals(listOf(il64), promemoriaTra(listOf(il64), alle(8, 0), alle(8, 12)))
        assertTrue(promemoriaTra(listOf(il64), alle(8, 12), alle(8, 30)).isEmpty())
        val tardi = il64.copy(minuti = 23 * 60 + 58)
        assertEquals(listOf(tardi), promemoriaTra(listOf(tardi), alle(23, 50), alle(0, 2, 1)))
    }

    @Test
    fun testiEJson() {
        assertEquals("nei giorni feriali alle 08:10", testoQuandoPromemoria(il64))
        assertEquals("tutti i giorni", testoGiorni(Promemoria.TUTTI))
        assertEquals("sabato e domenica", testoGiorni(setOf(6, 7)))
        assertEquals("lun, mer, ven", testoGiorni(setOf(5, 1, 3)))
        assertEquals("Lavoro · 64 → Stazione S. Pietro", titoloPromemoria(il64, "Lavoro", emptyList()))
        val elenco = listOf(il64, promemoriaPerTragitto("t1", 18 * 60).copy(id = "p2"))
        assertEquals(elenco, CodificaPromemoria.leggi(CodificaPromemoria.scrivi(elenco)))
        // il promemoria di un tragitto che non c'e' piu' non vale
        assertEquals(listOf(il64), promemoriaValidi(elenco, emptyList()))
        assertEquals(listOf("70078", "64", "Stazione S. Pietro", "cinque"), leggiRichiestaAvvisami("avvisami:70078|64|Stazione S. Pietro|cinque"))
        assertNull(leggiRichiestaAvvisami("fermata:70078"))
        // un capolinea di Cotral con "|" dentro
        assertEquals(
            listOf("C:1", "C:45", "Priverno · Terminal Bus | Ist. Rossi", "cinque"),
            leggiRichiestaAvvisami("avvisami:C:1|C:45|Priverno · Terminal Bus | Ist. Rossi|cinque"),
        )
        assertEquals(setOf(1, 3), promemoriaModificato(il64, listOf(3, 1, 9), 600, "due", true).giorni)
        assertEquals(485, minutiProposti(alle(8, 7)))
    }

    private fun avviso(id: String, linee: Set<String>, fermate: Set<String> = emptySet(), titolo: String = "Deviazione", testo: String = "", causa: Int = 0, inizio: Long = 0L) =
        AvvisoServizio(id, if (inizio > 0) listOf(inizio to 0L) else emptyList(), linee, fermate, false, 4, mapOf("" to titolo), mapOf("" to testo), null, causa)

    @Test
    fun avvisiSulleTueLinee() {
        val adesso = alle(12, 0) / 1000
        val tue = LeTueLinee(setOf("64"), setOf("70078"))
        val avvisi = listOf(avviso("a1", setOf("64")), avviso("a2", setOf("40")), avviso("a3", emptySet(), setOf("70078")))
        // la prima volta si ricordano tutti, senza avvisare
        val prima = nuoviAvvisiPerTe(avvisi, tue, mapOf("64" to "64"), null, adesso)
        assertTrue(prima.notifiche.isEmpty())
        assertEquals(setOf("a1", "a2", "a3"), prima.visti.filter { !it.startsWith("#") }.toSet())
        // poi solo i nuovi, sulle tue linee o fermate
        val nuovi = avvisi + avviso("a4", setOf("64"), titolo = "Lavori in via Nazionale") + avviso("a5", setOf("8"))
        val dopo = nuoviAvvisiPerTe(nuovi, tue, mapOf("64" to "64"), prima.visti, adesso)
        assertEquals(1, dopo.notifiche.size)
        assertEquals("64 · Deviazione", dopo.notifiche[0].titolo)
        assertEquals("linea:64", dopo.notifiche[0].apri)
        assertTrue("a4" in dopo.visti)
        // anche quelli delle altre linee si ricordano: se domani il 40 diventa una tua linea, non arrivano le deviazioni di mesi fa
        assertTrue("a5" in dopo.visti)
        assertTrue(nuoviAvvisiPerTe(nuovi, LeTueLinee(setOf("8", "40", "64"), emptySet()), emptyMap(), dopo.visti, adesso).notifiche.isEmpty())
        // lo stesso avviso ripubblicato con un altro codice non e' nuovo
        assertTrue(nuoviAvvisiPerTe(nuovi.map { it.copy(id = it.id + "bis") }, tue, emptyMap(), dopo.visti, adesso).notifiche.isEmpty())
        // quello che comincia tra una settimana si dira' a suo tempo
        val futuro = avviso("a6", setOf("64"), titolo = "Mercato", inizio = adesso + 7 * 86_400)
        val ancora = nuoviAvvisiPerTe(nuovi + futuro, tue, emptyMap(), dopo.visti, adesso)
        assertTrue(ancora.notifiche.isEmpty())
        assertEquals(1, nuoviAvvisiPerTe(nuovi + futuro, tue, emptyMap(), ancora.visti, adesso + 6 * 86_400).notifiche.size)
        // gli avvisi tolti dal feed si dimenticano
        assertFalse("a2" in nuoviAvvisiPerTe(listOf(avvisi[0]), tue, emptyMap(), dopo.visti, adesso).visti)
    }

    @Test
    fun primaLeChiusure() {
        val adesso = alle(12, 0) / 1000
        val tue = LeTueLinee(setOf("64", "8", "MEA"), setOf("80610"))
        val nomi = mapOf("64" to "64", "8" to "8")
        val avvisi = listOf(
            avviso("a1", setOf("64")),
            avviso("a2", setOf("30", "81"), titolo = "PIAZZA VENEZIA: CANTIERI", testo = "La linea non fa la fermata 80610 Aracoeli/piazza Venezia in piazza Aracoeli."),
            avviso("a3", setOf("8"), titolo = "Linea 8 sospesa").copy(effetto = 0),
        )
        val n = nuoviAvvisiPerTe(avvisi, tue, nomi, emptySet(), adesso, mapOf("80610" to "Aracoeli")).notifiche
        assertEquals(listOf("8: servizio sospeso", "Aracoeli: fermata saltata o spostata", "64 · Deviazione"), n.map { it.titolo })
        assertEquals("fermata:80610", n[1].apri)
        assertEquals("30, 81 · PIAZZA VENEZIA: CANTIERI", n[1].testo)
    }

    private fun notizia(id: Long, titolo: String, minuti: Int, testo: String = "", archiviata: Boolean = false) = NotiziaMobilita(
        id, alle(8, 0) / 1000 + id, alle(8, 0) / 1000 + minuti * 60, titolo, testo, "https://romamobilita.it/infomobilita/x/", archiviata, statiDellaNotizia(titolo, testo),
    )

    @Test
    fun laMetroSiFermaERiprende() {
        val linee = setOf("MEA")
        val stop = notizia(10, "Metro A, stop Battistini-Ottaviano. Bus sostitutivi", 0, "Per prestare soccorso a un viaggiatore, la circolazione è interrotta tra Battistini e Ottaviano.")
        // anche al primo controllo: e' ferma adesso
        val prima = notizieDaDire(listOf(stop), linee, emptySet(), null)
        assertEquals("Metro A: servizio interrotto", prima.notifiche.single().titolo)
        assertTrue(prima.notifiche.single().testo.startsWith("Metro A, stop Battistini-Ottaviano. Bus sostitutivi\nPer prestare soccorso"))
        assertEquals("linea:MEA", prima.notifiche.single().apri)
        // una volta sola
        val dopo = notizieDaDire(listOf(stop.copy(aggiornata = stop.aggiornata + 300)), linee, prima.visti, null)
        assertTrue(dopo.notifiche.isEmpty())
        // la stessa notizia cambia titolo (e puo' essere gia' in archivio): riprende, al posto della notifica di prima
        val riaperta = notizia(10, "Metro A, circolazione riattivata su intera tratta", 40, archiviata = true)
        val fine = notizieDaDire(listOf(riaperta), linee, dopo.visti, null)
        assertEquals("Metro A: servizio ripreso", fine.notifiche.single().titolo)
        assertEquals(prima.notifiche.single().id, fine.notifiche.single().id)
        assertTrue(notizieDaDire(listOf(riaperta), linee, fine.visti, null).notifiche.isEmpty())
        // a chi non si era detto niente, niente
        assertTrue(notizieDaDire(listOf(riaperta), linee, emptySet(), null).notifiche.isEmpty())
        // e non e' una tua linea
        assertTrue(notizieDaDire(listOf(stop), setOf("MEC"), emptySet(), null).notifiche.isEmpty())
        // si richiude: si ridice
        assertEquals(1, notizieDaDire(listOf(stop.copy(aggiornata = riaperta.aggiornata + 600)), linee, fine.visti, null).notifiche.size)
        // tolta senza dire niente: si smette e basta
        assertTrue(notizieDaDire(listOf(stop.copy(archiviata = true)), linee, prima.visti, null).notifiche.isEmpty())
    }

    @Test
    fun laRiaperturaInUnAltraNotizia() {
        val linee = setOf("MEA")
        // vero, 6 e 2 ottobre 2026: due notizie diverse, la prima resta con il suo titolo
        val stop = notizia(20, "Metro A: servizio interrotto tra le stazioni Termini e Ottaviano", 0)
        val lepanto = notizia(21, "Linea metro A : stazione Lepanto chiusa al servizio viaggiatori", 2)
        val prima = notizieDaDire(listOf(stop, lepanto), linee, emptySet(), null)
        assertEquals(listOf("Metro A: servizio interrotto", "Metro A: stazione chiusa"), prima.notifiche.map { it.titolo })
        val ripresa = notizia(22, "Metro A: servizio ripristinato su intera tratta", 8)
        val poi = notizieDaDire(listOf(stop, lepanto, ripresa), linee, prima.visti, null)
        assertEquals("Metro A: servizio ripreso", poi.notifiche.single().titolo)
        assertEquals("Metro A: servizio ripristinato su intera tratta", poi.notifiche.single().testo)
        // la prima, ancora con il titolo di prima, non si ridice; Lepanto e' ancora chiusa
        assertTrue(notizieDaDire(listOf(stop, lepanto, ripresa), linee, poi.visti, null).notifiche.isEmpty())
        assertEquals(listOf("Linea metro A : stazione Lepanto chiusa al servizio viaggiatori"), schedeChiusure(listOf(stop, lepanto, ripresa), linee, null, alle(8, 10)).map { it.titolo })
        val manzoni = notizia(23, "Metro A, riaperta stazione Manzoni", 20)
        assertTrue(notizieDaDire(listOf(stop, lepanto, ripresa, manzoni), linee, poi.visti, null).notifiche.isEmpty())
        val riaperta = notizia(24, "Linea metro A: riaperta la stazione Lepanto", 90)
        assertEquals("Metro A: stazione riaperta", notizieDaDire(listOf(stop, lepanto, ripresa, riaperta), linee, poi.visti, null).notifiche.single().titolo)
        // chi comincia adesso non sente parlare di quello che e' gia' finito
        assertTrue(notizieDaDire(listOf(stop, lepanto, ripresa, riaperta), linee, emptySet(), null).notifiche.isEmpty())
        assertTrue(schedeChiusure(listOf(stop, lepanto, ripresa, riaperta), linee, null, alle(10, 0)).isEmpty())
    }

    @Test
    fun loScioperoELavori() {
        val sciopero = notizia(30, "Sciopero tpl, lo stato del servizio", 0, "Questa la situazione:\nMetro A chiusa\nMetro B attiva ma con riduzione di corse\nMetro C chiusa tra Fontana Candida e Pantano.")
        val e = notizieDaDire(listOf(sciopero), setOf("MEA", "MEB", "MEB1", "MEC"), setOf("metro:0:m"), null)
        assertEquals(listOf("Metro A, Metro C: servizio interrotto"), e.notifiche.map { it.titolo })
        // alle 17 riapre la A, la C no
        val alle17 = notizia(30, "Sciopero tpl, lo stato del servizio", 500, "Questa la situazione:\nMetro A attiva\nMetro B attiva\nMetro C chiusa tra Fontana Candida e Pantano.")
        val poi = notizieDaDire(listOf(alle17), setOf("MEA", "MEB", "MEB1", "MEC"), e.visti, null)
        assertEquals(listOf("Metro A: servizio ripreso"), poi.notifiche.map { it.titolo })
        val tram = notizia(33, "Oggi bus al posto dei tram sulle linee 2, 3 e 8", 0)
        assertEquals("Tram 3, 8: servizio interrotto", notizieDaDire(listOf(tram), setOf("3", "8", "MEA"), setOf("metro:0:m"), null).notifiche.single().titolo)
        // solo la B: corse ridotte, chiamata Metro B anche per chi prende la B1
        assertEquals("Metro B: modifiche al servizio", notizieDaDire(listOf(sciopero), setOf("MEB", "MEB1"), setOf("metro:0:m"), null).notifiche.single().titolo)

        // i lavori: solo se la notizia e' nuova, e una volta sola
        val lavori = notizia(31, "Ferrovia Roma-Nord, per lavori anticipato termine del servizio anche in due giornate a gennaio", 5)
        val nord = LineeFerro.ROMA_NORD
        val primaVolta = notizieDaDire(listOf(lavori), nord, emptySet(), null)
        assertTrue(primaVolta.notifiche.isEmpty())
        assertTrue(notizieDaDire(listOf(lavori), nord, primaVolta.visti, null).notifiche.isEmpty())
        val nuovi = notizia(32, "Ferrovia Roma-Nord, per lavori servizio in parte su bus", 9)
        assertEquals(1, notizieDaDire(listOf(lavori, nuovi), nord, primaVolta.visti, null).notifiche.size)
    }

    @Test
    fun leScelte() {
        // chi aveva spento l'unico interruttore di prima non si ritrova altri avvisi
        assertFalse(CodificaSceltaAvvisi.leggi(null, false).attiva)
        val s = CodificaSceltaAvvisi.leggi(null, true)
        assertTrue(s.tue && s.frequenti && s.scioperi)
        assertFalse(s.metro)
        val conTutto = s.conVoce("metro", true).conCampanella("64", true).conCampanella("MEB", false)
        assertEquals(conTutto, CodificaSceltaAvvisi.leggi(CodificaSceltaAvvisi.scrivi(conTutto), false))
        assertEquals(listOf("tue", "frequenti", "metro", "scioperi", "domani"), vociAvvisi(conTutto).map { it.chiave })

        val tue = LeTueLinee(setOf("40"), setOf("70078"))
        val attive = lineeConAvvisi(conTutto, tue, setOf("70"))
        assertTrue(attive.linee.containsAll(setOf("40", "70", "64", "MEA", "MEC", "F:ROMALIDO", "FL1")))
        assertFalse("MEB" in attive.linee || "MEB1" in attive.linee)
        assertEquals(setOf("70078"), attive.fermate)
        assertEquals(15, minutiTraControlli(conTutto, attive))
        val soloBus = lineeConAvvisi(s, tue, setOf("70"))
        assertEquals(setOf("40", "70"), soloBus.linee)
        assertEquals(120, minutiTraControlli(s, soloBus))
        assertTrue(lineeConAvvisi(s.conVoce("tue", false).conVoce("frequenti", false), tue, setOf("70")).vuote)
        assertEquals("Adesso: 40, 64, 70. Con la campanella nella schermata di una linea la aggiungi o la togli.", testoLineeConAvvisi(conTutto, tue, setOf("70"), null))
        assertNull(testoLineeConAvvisi(s, LeTueLinee(emptySet(), emptySet()), emptySet(), null))

        assertEquals("Avvisi accesi: linea 64", campanella("64", attive.linee, null)!!.etichetta)
        assertEquals("Avvisi spenti: Metro B", campanella("MEB", attive.linee, null)!!.etichetta)
        assertNull(campanella("C:123", attive.linee, null))
        assertNull(campanella("T:REG", attive.linee, null))
    }

    @Test
    fun leLineeUsateSpesso() {
        var storico = emptyMap<String, List<Long>>()
        for (giorno in -5..-3) storico = conUsoLinee(storico, listOf("MEA", "64", "C:9"), alle(8, 0, giorno))
        storico = conUsoLinee(storico, listOf("70"), alle(9, 0, -1))
        // nello stesso giorno conta una volta
        storico = conUsoLinee(conUsoLinee(storico, listOf("70"), alle(15, 0, -1)), listOf("70"), alle(20, 0, -1))
        assertEquals(setOf("MEA", "64"), lineeFrequenti(storico, alle(12, 0)))
        assertFalse("C:9" in storico)
        assertTrue(lineeFrequenti(storico, alle(12, 0, 30)).isEmpty())
        val testo = CodificaAbitudini.scrivi(storico)
        assertEquals(setOf("MEA", "64"), lineeFrequenti(CodificaAbitudini.leggi(conUsoLineeTesto(testo, listOf("MEA"), alle(12, 0))), alle(12, 0)))
    }

    @Test
    fun scioperi() {
        val adesso = alle(18, 30) / 1000
        val testo = "Venerdì 27 novembre sciopero di 24 ore. Il servizio è garantito dall'inizio alle 8.30 e dalle 17 alle 20. Possibili ripercussioni."
        val sciopero = avviso("s1", emptySet(), titolo = "Sciopero di 24 ore", testo = testo, inizio = alle(0, 0, 1) / 1000)
        val trovati = scioperi(listOf(sciopero, avviso("a1", setOf("64"))), adesso)
        assertEquals(1, trovati.size)
        assertTrue(trovati[0].domani)
        assertEquals("venerdì 27 novembre", trovati[0].giorno)
        assertEquals("Il servizio è garantito dall'inizio alle 8.30 e dalle 17 alle 20", trovati[0].fasce)
        assertEquals("Sciopero domani", titoloSciopero(trovati[0]))
        // la sera prima, una volta sola
        val n = notificaSciopero(trovati, emptySet(), adesso)!!
        assertEquals("Sciopero domani", n.titolo)
        assertNull(notificaSciopero(trovati, setOf(n.id), adesso))
        assertNull(notificaSciopero(trovati, emptySet(), alle(12, 0) / 1000))
        // anche dalla causa del feed (4 = sciopero), senza la parola nel titolo
        assertTrue(eUnoSciopero(avviso("s2", emptySet(), titolo = "Agitazione sindacale", causa = 4)))
        // tra una settimana: non ancora
        assertTrue(scioperi(listOf(sciopero.copy(periodi = listOf(alle(0, 0, 7) / 1000 to 0L))), adesso).isEmpty())
    }
}
