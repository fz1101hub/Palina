package it.palinaroma.dati

import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** I casi ai margini trovati rileggendo tutto il codice: rete assente, mezzanotte, ora legale, dati vecchi. */
class CasiLimiteTest {
    private var http: Http? = null

    @Before
    fun ricorda() {
        http = runCatching { Collegamento.http }.getOrNull()
    }

    @After
    fun rimetti() {
        http?.let { Collegamento.http = it }
        OpzioniTragitti.lineeEvitate = emptyList()
        OpzioniTragitti.senzaGradini = false
    }

    /** Una rete finta: [risposta] riceve l'indirizzo; le richieste restano in [chieste]. */
    private class ReteFinta(val risposta: (String) -> RispostaHttp) : Http {
        val chieste = java.util.Collections.synchronizedList(ArrayList<String>())
        override suspend fun richiedi(url: String, intestazioni: Map<String, String>, attesa: Attesa, corpo: ByteArray?, tipoCorpo: String?): RispostaHttp {
            chieste += url
            return risposta(url)
        }
    }

    private fun json(testo: String, codice: Int = 200) = RispostaHttp(codice, testo.encodeToByteArray(), emptyMap())

    private fun iso(ms: Long) = java.time.Instant.ofEpochMilli(ms).toString()

    /** Un itinerario di Transitous con un mezzo solo. */
    private fun itinerario(partenza: Long, minuti: Int, modo: String, linea: String, fermata: String = "it-Lazio-Rome_A"): String {
        val a = partenza + minuti * 60_000L
        return """{"duration":${minuti * 60},"startTime":"${iso(partenza)}","endTime":"${iso(a)}","transfers":0,"legs":[{"mode":"$modo",
            "from":{"name":"Termini","lat":41.901,"lon":12.501,"stopId":"$fermata","departure":"${iso(partenza)}","scheduledDeparture":"${iso(partenza)}"},
            "to":{"name":"Cipro","lat":41.907,"lon":12.447,"stopId":"it-Lazio-Rome_B","arrival":"${iso(a)}","scheduledArrival":"${iso(a)}"},
            "startTime":"${iso(partenza)}","endTime":"${iso(a)}","scheduledStartTime":"${iso(partenza)}","scheduledEndTime":"${iso(a)}","duration":${minuti * 60},
            "realTime":false,"routeShortName":"$linea","tripId":"$linea-$partenza","intermediateStops":[]}]}"""
    }

    private fun piano(vararg itinerari: String) =
        json("""{"itineraries":[${itinerari.joinToString(",")}],"direct":[],"previousPageCursor":"P","nextPageCursor":"N"}""")

    private val da = Luogo("Termini", "", 41.901, 12.501, TipoLuogo.FERMATA)
    private val a = Luogo("Cipro", "", 41.907, 12.447, TipoLuogo.FERMATA)

    @Test
    fun senzaReteIlControlloDellaVersioneNonFermaLApp() = runBlocking {
        Collegamento.http = ReteFinta { throw java.net.UnknownHostException("github.com") }
        assertNull(leggiVersionePubblicata(iphone = false))
        assertNull(leggiVersionePubblicata(iphone = true))
    }

    @Test
    fun arrivaEntroSenzaLaMetroTrovaIBusCheParonoPrima() = runBlocking {
        val nove = adessoMs() / 60_000 * 60_000 + 5 * 3_600_000L
        val metro = LineaEvitata("Metro A", "SUBWAY", 0, adessoMs())
        OpzioniTragitti.lineeEvitate = listOf(metro)
        Collegamento.http = ReteFinta { url ->
            if ("transitModes" in url) {
                // il bus ci mette 75 minuti: parte molto prima, ma arriva in tempo
                piano(*listOf(2, 10, 20).map { itinerario(nove - (75 + it) * 60_000L, 75, "BUS", "70") }.toTypedArray())
            } else {
                piano(*(0 until 5).map { itinerario(nove - (12 + it * 3) * 60_000L, 12, "SUBWAY", "MEA") }.toTypedArray())
            }
        }
        // il nome della metro come lo scrive l'app
        val nome = Transitous.tragitti(da, a, nove, true, null).tragitti.first().mezzi.first().let { lineaDelTratto(it) }
        OpzioniTragitti.lineeEvitate = listOf(nome.copy(dalMs = adessoMs()))
        val r = cercaTragitti(da, a, nove, true)
        assertEquals(listOf("70", "70", "70"), r.tragitti.map { it.mezzi.single().linea })
        assertEquals(listOf(nome.chiave), r.evitateUsate.map { it.chiave })
    }

    @Test
    fun lePartenzeSuccessiveSenzaLaMetroHannoLeAlternative() = runBlocking {
        val t0 = adessoMs() / 60_000 * 60_000 + 600_000L
        val rete = ReteFinta { url ->
            val dopo = if ("pageCursor" in url || "time=" in url) 60 * 60_000L else 0L
            if ("transitModes" in url) piano(itinerario(t0 + dopo + 60_000, 40, "BUS", "70")) else piano(itinerario(t0 + dopo, 12, "SUBWAY", "MEA"))
        }
        Collegamento.http = rete
        val nome = Transitous.tragitti(da, a, null, false, null).tragitti.first().mezzi.first().let { lineaDelTratto(it) }
        OpzioniTragitti.lineeEvitate = listOf(nome.copy(dalMs = adessoMs()))
        val prima = cercaTragitti(da, a, null, false)
        assertEquals(1, prima.tragitti.size)
        val dopo = altriTragitti(prima, da, a, null, false, dopo = true)
        assertEquals(2, dopo.tragitti.size)
        assertTrue(dopo.tragitti.all { it.mezzi.single().linea == "70" })
    }

    @Test
    fun seLaRicercaNonUsaLaLineaEvitataUnaRichiestaBasta() = runBlocking {
        val t0 = adessoMs() + 600_000L
        val rete = ReteFinta { piano(itinerario(t0, 30, "BUS", "64")) }
        Collegamento.http = rete
        OpzioniTragitti.lineeEvitate = listOf(LineaEvitata("Metro A", "SUBWAY", 0, adessoMs()))
        val r = cercaTragitti(da, a, null, false)
        assertEquals(1, r.tragitti.size)
        assertTrue(r.evitateUsate.isEmpty())
        assertEquals(1, rete.chieste.size)
    }

    @Test
    fun transitousSovraccaricoNonSiInsiste() = runBlocking {
        val t0 = adessoMs() + 600_000L
        val rete = ReteFinta { url -> if ("transitModes" in url) json("troppe richieste", 429) else piano(itinerario(t0, 12, "SUBWAY", "MEA")) }
        Collegamento.http = rete
        val nome = Transitous.tragitti(da, a, null, false, null).tragitti.first().mezzi.first().let { lineaDelTratto(it) }
        rete.chieste.clear()
        OpzioniTragitti.lineeEvitate = listOf(nome.copy(dalMs = adessoMs()))
        cercaTragitti(da, a, null, false)
        assertEquals(1, rete.chieste.count { "transitModes" in it })
    }

    // --- tempo reale

    private val adesso = 1_796_036_000L
    private val percorso = (0 until 8).map { i -> Fermata("F$i", "$i", "Fermata $i", 41.9010, 12.4970 - i * 0.0036) }

    private fun mezzo(lon: Double, rilevato: Long = adesso) = MezzoRT("c", "64", 0, 41.9010, lon, "1", rilevato = rilevato)

    @Test
    fun ilBusFermoAlCapolineaNonArrivaPrimaDellaSuaOra() {
        // al capolinea, parte tra 25 minuti: alla fermata tra 30, non tra 6
        val programmato = adesso + 30 * 60
        assertEquals(programmato, stimaArrivoGps(mezzo(12.4970), percorso, "F5", adesso, programmato))
        // gia' in viaggio: vale il GPS
        assertTrue(stimaArrivoGps(mezzo(12.4970 - 2.5 * 0.0036), percorso, "F5", adesso, programmato)!! < programmato)
        // al capolinea in ritardo: parte adesso
        assertTrue(stimaArrivoGps(mezzo(12.4970), percorso, "F5", adesso, adesso - 600)!! > adesso)
    }

    @Test
    fun unaPosizioneVecchiaNonStimaNiente() {
        assertNotNull(stimaArrivoGps(mezzo(12.4934, adesso - 100), percorso, "F5", adesso))
        assertNull(stimaArrivoGps(mezzo(12.4934, adesso - 40 * 60), percorso, "F5", adesso))
        assertFalse(posizioneRecente(mezzo(12.49, adesso - 3600), adesso))
        assertTrue(posizioneRecente(mezzo(12.49, 0), adesso))
    }

    @Test
    fun corseCancellateEFermateSaltate() {
        val cancellata = CorsaRT("x", "64", 0, true, "", emptyList())
        val salta = CorsaRT("y", "64", 0, false, "", listOf(FermataRT("70001", 0L, saltata = true)))
        val altrove = CorsaRT("z", "64", 0, false, "", listOf(FermataRT("70002", adesso + 60, saltata = false)))
        assertEquals(setOf("x", "y"), corseDelFeed(listOf(cancellata, salta, altrove), "70001"))
        assertTrue(passaggiTempoReale(listOf(cancellata, salta, altrove), "70001", null, adesso).isEmpty())
    }

    @Test
    fun ilTrenoInRitardoNonSparisceAMezzanotte() {
        val percorsoTreno = Astral.PERCORSI.first()
        val treno = listOf(TransitoAstral("1", "23:50", 25, soppresso = false, busSostitutivo = false))
        // 23:58 del 30 novembre e 00:02 del 1 dicembre 2026, ora di Roma
        for (istante in listOf("2026-11-30T22:58:00Z", "2026-11-30T23:02:00Z")) {
            val ms = java.time.Instant.parse(istante).toEpochMilli()
            val p = passaggiDaTransiti(treno, percorsoTreno, "F:RL", ms, 90).single()
            assertEquals(java.time.Instant.parse("2026-11-30T23:15:00Z").epochSecond, p.passaggio.orario)
        }
    }

    // --- partenze dal capolinea

    @Test
    fun laGiornataFinisceAlleTreAncheConLOraLegale() {
        // l'ora legale 2027 comincia domenica 28 marzo: quella notte manca un'ora
        val sabato = java.time.Instant.parse("2027-03-27T12:00:00Z").toEpochMilli()
        val inizio = inizioGiornata(sabato, domani = false)
        assertEquals(23 * 3_600_000L, fineGiornata(inizio) - inizio)
        assertEquals(inizioGiornata(sabato, domani = true), fineGiornata(inizio))
        // e finisce domenica 25 ottobre 2026: 25 ore
        val autunno = inizioGiornata(java.time.Instant.parse("2026-10-24T12:00:00Z").toEpochMilli(), domani = false)
        assertEquals(25 * 3_600_000L, fineGiornata(autunno) - autunno)
    }

    @Test
    fun lePartenzeCancellateNonSiVedono() {
        fun p(corsa: String, cancellata: Boolean) =
            PartenzaTransitous(corsa, "it-Lazio-Rome_64", "64", 0, "S. Pietro", 1000L, 1000L, false, cancellata, "70001")
        assertEquals(1, orariDellaLinea(listOf(p("1", false), p("2", true)), null, "64", "64", 0).size)
    }

    // --- avvisi

    private fun avviso(titolo: String, effetto: Int = 6, testo: String = "", causa: Int = 0) =
        AvvisoServizio("a", emptyList(), setOf("8"), emptySet(), false, effetto, mapOf("it" to titolo), mapOf("it" to testo), null, causa)

    @Test
    fun avvisiCheNonFermanoLaLinea() {
        for (t in listOf(
            "Ripristinato il servizio interrotto sulla linea 8", "Interruzione idrica in via Tiburtina: linea 163 devia",
            "Metro A: soppresse alcune corse", "Sospesa la deviazione della linea 64", "Linea 8: servizio regolare dopo l'interruzione",
        )) assertFalse(t, fermaLaLinea(avviso(t)))
        for (t in listOf("Linea 8 sospesa", "Servizio interrotto sulla linea 8", "Metro B1 chiusa", "Tram 8: servizio sospeso fino alle 14")) assertTrue(t, fermaLaLinea(avviso(t)))
        assertFalse(diceChiusa(avviso("Chiusa al traffico via Nazionale, la fermata provvisoria e' in via Milano"), "Nazionale"))
        assertFalse(diceChiusa(avviso("Riaperta la stazione Barberini, era chiusa per lavori"), "Barberini"))
        assertTrue(diceChiusa(avviso("Chiusa la stazione Barberini"), "Barberini (MA)"))
    }

    @Test
    fun loScioperoSiAnnunciaAncheSeIlServizioESospeso() {
        for ((titolo, testo) in listOf(
            "Sciopero di 24 ore venerdì 9 gennaio: servizio sospeso dalle 8.30 alle 17" to "",
            "Sciopero 9 gennaio, metro e bus: corse sospese fuori dalle fasce di garanzia" to "",
            "Servizio sospeso per sciopero" to "",
            "Sciopero 9 gennaio" to "Durante lo sciopero alcune corse potranno essere annullate.",
            "Sciopero di 24 ore" to "Lo sciopero, inizialmente rinviato, si terrà il 9 gennaio",
        )) assertFalse("$titolo $testo", scioperoRevocato(AvvisoServizio("x", emptyList(), setOf("MEA"), emptySet(), false, 8, mapOf("it" to titolo), mapOf("it" to testo), null, 0)))
        for ((titolo, testo) in listOf(
            "Revocato lo sciopero del 9 gennaio" to "", "REVOCATO - Sciopero 9 gennaio" to "", "Sciopero del 9 gennaio rinviato" to "",
            "Sospeso lo sciopero di domani" to "", "Rinvio dello sciopero del trasporto pubblico" to "",
            "Sciopero 9 gennaio" to "Lo sciopero è stato differito al 20 gennaio.", "Sciopero 9 gennaio" to "Lo sciopero e' sospeso.",
        )) assertTrue("$titolo $testo", scioperoRevocato(AvvisoServizio("x", emptyList(), setOf("MEA"), emptySet(), false, 8, mapOf("it" to titolo), mapOf("it" to testo), null, 0)))
    }

    @Test
    fun chiusaFinoAUnGiornoEAncoraChiusa() {
        fun avviso(titolo: String) = AvvisoServizio("x", emptyList(), setOf("MEA"), emptySet(), false, 8, mapOf("it" to titolo), emptyMap(), null, 0)
        for ((titolo, nome) in listOf(
            "Metro A, chiusa la stazione Barberini: riapertura prevista il 10 gennaio" to "Barberini",
            "Metro A, stazione Barberini chiusa per lavori fino al 10 gennaio, riapre il giorno 11" to "Barberini",
            "Fermata Nazionale sospesa, istituita fermata provvisoria in via Milano" to "Nazionale",
        )) assertTrue(titolo, diceChiusa(avviso(titolo), nome))
        assertFalse(diceChiusa(avviso("Fermata Nazionale sospesa, istituita fermata provvisoria in via Milano"), "Milano"))
        assertFalse(diceChiusa(avviso("Da oggi riapre la stazione Barberini, chiusa per lavori"), "Barberini"))
        for (t in listOf(
            "Metro B: servizio interrotto tra Castro Pretorio e Laurentina, regolare sul resto della linea",
            "Metro A, servizio interrotto per un guasto: riprende alle 15",
            "Metro A: servizio sospeso, possibili bus sostitutivi", "Metro C, servizio sospeso",
        )) assertTrue(t, fermaLaLinea(avviso(t)))
        for (t in listOf(
            "Metro A: riprende il servizio interrotto per un guasto", "Metro A: servizio di nuovo regolare dopo l'interruzione",
            "Metro A: servizio ripreso dopo l'interruzione della linea", "Tram 8: sospesa la deviazione, linea regolare",
        )) assertFalse(t, fermaLaLinea(avviso(t)))
    }

    @Test
    fun loScioperoRevocatoNonSiAnnuncia() {
        val adesso = adessoMs() / 1000
        fun sciopero(titolo: String, testo: String = "") = listOf(
            AvvisoServizio("s", listOf(adesso - 60 to adesso + 3600), emptySet(), emptySet(), true, 2, mapOf("it" to titolo), mapOf("it" to testo), null, 4),
        )
        assertEquals(1, scioperi(sciopero("Sciopero di 24 ore", "Servizio garantito fino alle 8.30"), adesso).size)
        for (t in listOf("Revocato lo sciopero del 9 gennaio", "Sciopero rinviato", "Sciopero differito al 20 gennaio")) assertTrue(t, scioperi(sciopero(t), adesso).isEmpty())
        assertTrue(scioperi(sciopero("Sciopero trasporto pubblico", "Lo sciopero e' stato revocato"), adesso).isEmpty())
    }

    // --- FL

    @Test
    fun iRegionaliLunghiNonSonoFL() {
        assertNull(lineaFL(listOf("ROMA TERMINI", "ORTE", "FIRENZE S.MARIA NOVELLA")))
        assertNull(lineaFL(listOf("ROMA TERMINI", "ORTE")))
        assertNull(lineaFL(listOf("ROMA TERMINI", "ORTE", "VITERBO PORTA FIORENTINA")))
        assertNull(lineaFL(listOf("ROMA TERMINI", "CIVITAVECCHIA", "PISA CENTRALE")))
        assertEquals("FL1", lineaFL(listOf("ORTE", "ROMA TIBURTINA", "FIUMICINO AEROPORTO")))
        assertEquals("FL5", lineaFL(listOf("ROMA TERMINI", "CIVITAVECCHIA")))
    }

    // --- mezzi in condivisione e affidabilita'

    @Test
    fun ilMonopattinoDiAdessoNonServeDomani() = runBlocking {
        val rete = ReteFinta { json("{}") }
        Collegamento.http = rete
        val piedi = Tratto(
            "WALK", 0, 900_000, 0, 900_000, false, 900, 1200.0, Tappa("A", 41.9, 12.5, null, null, null, null, null), Tappa("B", 41.91, 12.5, null, null, null, null, null),
            "", "", null, "", emptyList(), emptyList(), emptyList(), false, emptyList(),
        )
        val domani = Tragitto(adessoMs() + 24 * 3_600_000L, adessoMs() + 25 * 3_600_000L, 3600, 0, listOf(piedi))
        assertTrue(suggerimentiCondivisione(listOf(domani)).isEmpty())
        OpzioniTragitti.senzaGradini = true
        assertTrue(suggerimentiCondivisione(listOf(domani.copy(partenza = adessoMs()))).isEmpty())
        assertTrue(rete.chieste.isEmpty())
    }

    @Test
    fun mediaZeroNonVuolDirePuntuale() {
        val ms = java.time.Instant.parse("2026-11-30T10:00:00Z").toEpochMilli()
        fun dati(puntuali: Int) = DatiAffidabilita(0, 28, mapOf("64" to mapOf(chiaveFascia(ms) to listOf(100, 0, puntuali, 0))))
        assertTrue("quasi sempre puntuale" in testoAffidabilita(dati(92), "64", ms)!!)
        assertFalse("quasi sempre puntuale" in testoAffidabilita(dati(40), "64", ms)!!)
        assertEquals("di solito puntuale", ritardoTipico(dati(92), "64", ms))
        assertNull(ritardoTipico(dati(40), "64", ms))
        // San Francesco e' festa nazionale dal 2026
        assertEquals("D09", chiaveFascia(java.time.Instant.parse("2027-10-04T09:00:00Z").toEpochMilli()))
    }
}
