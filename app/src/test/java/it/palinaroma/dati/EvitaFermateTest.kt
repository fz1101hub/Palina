package it.palinaroma.dati

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Evitare una fermata o stazione chiusa (Barberini per lavori) e le linee e fermate
 * che gli avvisi di Roma Mobilita' dicono sospese, da evitare con un tocco.
 */
class EvitaFermateTest {
    private val t0 = 1_796_000_000_000L

    // la Metro A da Termini verso Battistini e una fermata del bus a piazza Barberini
    private val termini = Tappa("Termini", 41.9010, 12.5011, "it-Lazio-Rome_AD16", null, null, null, null)
    private val repubblica = Tappa("Repubblica", 41.9024, 12.4964, "it-Lazio-Rome_AD15", null, null, null, null)
    private val barberini = Tappa("Barberini", 41.9037, 12.4887, "it-Lazio-Rome_AD14", null, null, null, null)
    private val spagna = Tappa("Spagna", 41.9068, 12.4823, "it-Lazio-Rome_AD13", null, null, null, null)
    private val flaminio = Tappa("Flaminio", 41.9116, 12.4762, "it-Lazio-Rome_AD12", null, null, null, null)
    private val barberiniBus = Tappa("Barberini", 41.9035, 12.4889, "it-Lazio-Rome_70241", null, null, null, null)
    private val piazzaVenezia = Tappa("Piazza Venezia", 41.8960, 12.4823, "it-Lazio-Rome_70017", null, null, null, null)

    private fun tratto(modo: String, linea: String, da: Tappa, a: Tappa, intermedie: List<Tappa>, lineaId: String = "") = Tratto(
        modo = modo, partenza = t0, arrivo = t0 + 600_000, partenzaPrevista = t0, arrivoPrevisto = t0 + 600_000,
        tempoReale = false, durata = 600, metri = null, da = da, a = a, linea = linea, direzione = "", colore = null,
        gestore = "", intermedie = intermedie, forma = emptyList(), passi = emptyList(), cancellato = false,
        avvisi = emptyList(), lineaId = lineaId,
    )

    private fun tragitto(vararg tratti: Tratto) = Tragitto(t0, t0 + 600_000, 600, tratti.size - 1, tratti.toList())

    // da Termini a Barberini (scende), da Barberini a Flaminio (sale), da Termini a Flaminio (passa), il bus a Barberini
    private val scendeABarberini = tragitto(tratto("SUBWAY", "Metro A", termini, barberini, listOf(repubblica), "it-Lazio-Rome_MEA"))
    private val saleABarberini = tragitto(tratto("SUBWAY", "Metro A", barberini, flaminio, listOf(spagna), "it-Lazio-Rome_MEA"))
    private val passaDaBarberini = tragitto(tratto("SUBWAY", "Metro A", termini, flaminio, listOf(repubblica, barberini, spagna), "it-Lazio-Rome_MEA"))
    private val busABarberini = tragitto(tratto("BUS", "62", piazzaVenezia, barberiniBus, emptyList(), "it-Lazio-Rome_62"))

    private val stazione = fermataDelTratto(barberini, scendeABarberini.mezzi.single(), t0)

    @Test
    fun siTolgonoITragittiCheSalgonoOScendonoAllaFermata() {
        assertTrue(stazione.eFermata)
        assertEquals("Barberini", stazione.nome)
        assertEquals("Senza la fermata Barberini", stazione.etichetta)
        assertEquals("Barberini · Metro", stazione.nomeNelMenu)
        val evitate = listOf(stazione)
        assertTrue(usaLineeEvitate(scendeABarberini, evitate))
        assertTrue(usaLineeEvitate(saleABarberini, evitate))
        // passarci senza scendere va bene, e la fermata del bus con lo stesso nome non e' la stazione della metro
        assertFalse(usaLineeEvitate(passaDaBarberini, evitate))
        assertFalse(usaLineeEvitate(busABarberini, evitate))
        // evitare una fermata non toglie tutta la metro, ne' fa cercare senza metro
        assertTrue(modiDaEvitare(evitate).isEmpty())
        assertEquals(listOf(passaDaBarberini), uniscTragittiSenzaLinee(listOf(listOf(scendeABarberini, passaDaBarberini, saleABarberini)), evitate))
    }

    @Test
    fun fermateDaSceglierePerEvitarle() {
        val fermate = fermateDaEvitare(listOf(scendeABarberini, saleABarberini, busABarberini), emptyList())
        assertEquals(listOf("Termini · Metro", "Barberini · Metro", "Flaminio · Metro", "Piazza Venezia · Bus", "Barberini · Bus"), fermate.map { it.nomeNelMenu })
        // quella gia' evitata non si propone di nuovo
        assertFalse(fermateDaEvitare(listOf(scendeABarberini), listOf(stazione)).any { it.nome == "Barberini" })
        // le linee restano a parte
        assertEquals(listOf("Metro A"), lineeDaEvitare(listOf(scendeABarberini, saleABarberini), listOf(stazione)).map { it.nome })
    }

    @Test
    fun laFermataAccantoPerScendereOSalire() {
        // chi scendeva a Barberini scende a Repubblica, chi ci saliva sale a Spagna
        assertEquals(listOf("it-Lazio-Rome_AD15", "it-Lazio-Rome_AD13"), fermateAccanto(listOf(scendeABarberini, saleABarberini), listOf(stazione)))
        // chiuse Barberini e Repubblica: si scende alla fermata ancora prima
        val repubblicaChiusa = fermataDelTratto(repubblica, scendeABarberini.mezzi.single(), t0)
        val lunga = tragitto(tratto("SUBWAY", "Metro A", termini, barberini, listOf(Tappa("Vittorio Emanuele", 41.8946, 12.5048, "it-Lazio-Rome_AD18", null, null, null, null), repubblica), "it-Lazio-Rome_MEA"))
        assertEquals(listOf("it-Lazio-Rome_AD18"), fermateAccanto(listOf(lunga), listOf(stazione, repubblicaChiusa)))
        assertTrue(fermateAccanto(listOf(passaDaBarberini), listOf(stazione)).isEmpty())
        // senza fermate evitate nessuna ricerca in piu'
        assertTrue(fermateAccanto(listOf(scendeABarberini), listOf(lineaDelTratto(scendeABarberini.mezzi.single()))).isEmpty())
        // per Transitous: scendere alla fermata "via" (almeno un minuto li')
        val da = Luogo("Termini", "", 41.9010, 12.5011, TipoLuogo.FERMATA)
        val a = Luogo("Via Veneto", "", 41.9060, 12.4890, TipoLuogo.INDIRIZZO)
        val url = urlTragitti(da, a, null, false, null, via = "it-Lazio-Rome_AD15", sostaVia = 1)
        assertTrue("viaMinimumStay=1" in url)
        assertTrue("viaMinimumStay=0" in urlTragitti(da, a, null, false, null, via = "it-Lazio-Rome_AD15"))
    }

    @Test
    fun soloLePartenzeVicineDelleRicercheInPiu() {
        fun alle(minuti: Int) = Tragitto(t0 + minuti * 60_000L, t0 + (minuti + 15) * 60_000L, 900, 0, emptyList())
        val principali = listOf(alle(0), alle(6), alle(12))
        // con la fermata "via" Transitous ne da' decine, per ore: si tengono quelle vicine, al massimo 6
        val via = (0..60).map { alle(it * 5 - 60) }
        val tenute = nellaFinestra(principali, via)
        assertEquals(6, tenute.size)
        assertTrue(tenute.all { it.partenza >= t0 - 20 * 60_000L && it.partenza <= t0 + 32 * 60_000L })
        assertEquals(listOf(alle(-20), alle(-15)), nellaFinestra(principali, via).take(2))
        assertEquals(2, nellaFinestra(emptyList(), via, quante = 2).size)
    }

    @Test
    fun salvataggioDelleFermate() {
        val linea = lineaDelTratto(busABarberini.mezzi.single(), t0)
        val testo = CodificaLineeEvitate.scrivi(listOf(stazione, linea))
        val lette = CodificaLineeEvitate.leggi(testo)
        assertEquals(listOf(stazione.chiave, linea.chiave), lette.map { it.chiave })
        assertEquals(41.9037, lette[0].fermata!!.lat, 1e-9)
        assertNull(lette[1].fermata)
        // le vecchie linee salvate (senza posizione) restano linee
        assertFalse(CodificaLineeEvitate.leggi("""[{"nome":"Metro A","modo":"SUBWAY","colore":1,"dal":5}]""").single().eFermata)
    }

    private fun avviso(
        linee: Set<String>,
        fermate: Set<String> = emptySet(),
        effetto: Int = 1,
        titolo: String = "Metro A sospesa per sciopero",
        testo: String = "",
        periodi: List<Pair<Long, Long>> = emptyList(),
        causa: Int = 0,
    ) = AvvisoServizio("a1", periodi, linee, fermate, false, effetto, mapOf("it" to titolo), mapOf("it" to testo), null, causa)

    private fun interruzioni(avvisi: List<AvvisoServizio>, tragitti: List<Tragitto>, evitate: List<LineaEvitata> = emptyList()) =
        interruzioniDeiTragitti(avvisi, tragitti, evitate, { lineaAppDelTratto(it, null) }, { fermataAppDellaTappa(it, null) })

    @Test
    fun lineaSospesaDagliAvvisi() {
        assertEquals("MEA", lineaAppDelTratto(scendeABarberini.mezzi.single(), null))
        assertEquals("AD14", fermataAppDellaTappa(barberini, null))
        // Metro A sospesa (effetto NO_SERVICE): si propone di evitare la Metro A
        val sospesa = interruzioni(listOf(avviso(setOf("MEA"))), listOf(scendeABarberini, busABarberini)).single()
        assertEquals("Metro A: servizio sospeso", sospesa.titolo)
        assertEquals("Metro A sospesa per sciopero", sospesa.dettaglio)
        assertFalse(sospesa.evitata.eFermata)
        assertEquals("SUBWAY|metro a", sospesa.evitata.chiave)
        assertTrue(interruzioni(listOf(avviso(setOf("MEB"))), listOf(scendeABarberini)).isEmpty())
        // gia' evitata: niente
        assertTrue(interruzioni(listOf(avviso(setOf("MEA"))), listOf(scendeABarberini), listOf(sospesa.evitata)).isEmpty())
        // conta l'ora del viaggio, non adesso: un avviso che comincia dopo o e' finito prima non c'entra
        assertTrue(interruzioni(listOf(avviso(setOf("MEA"), periodi = listOf(t0 / 1000 + 86_400 to 0L))), listOf(scendeABarberini)).isEmpty())
        assertTrue(interruzioni(listOf(avviso(setOf("MEA"), periodi = listOf(0L to t0 / 1000 - 60))), listOf(scendeABarberini)).isEmpty())
        // senza effetto, dal titolo
        for (titolo in listOf("Metro A interrotta tra Termini e Anagnina", "Interruzione della metro A", "Servizio sospeso sulla linea A")) {
            val i = interruzioni(listOf(avviso(setOf("MEA"), effetto = 0, titolo = titolo)), listOf(scendeABarberini)).single()
            assertFalse(titolo, i.evitata.eFermata)
        }
    }

    /** Avvisi veri di Roma Mobilita' del 24 dicembre 2026: vie chiuse e lavori, la linea passa. */
    @Test
    fun unaViaChiusaNonFermaLaLinea() {
        val veri = listOf(
            avviso(setOf("62"), effetto = 6, titolo = "Chiusura temporanea al transito di Via Inzago", testo = "Direzione Ponderano: normale percorso di linea fino a Via Casal del Marmo"),
            avviso(setOf("62"), effetto = 6, titolo = "Chiuso al traffico ai mezzi pesanti via Gaspara Stampa", testo = "viene chiuso al traffico via Gaspara Stampa. Modifichiamo il percorso della linea bus"),
            avviso(setOf("62"), effetto = 4, titolo = "Chiusura via Gregorovius"),
            avviso(setOf("62"), effetto = 6, titolo = "Ripristino servizio Tranviario intera tratta linea 3"),
            avviso(setOf("62"), effetto = 6, titolo = "Attiva linea 514 sulla tratta Termini-largo Preneste"),
            avviso(setOf("62"), effetto = 0, titolo = "PIAZZA VENEZIA: MODIFICA PERCORSO", testo = "in uscita dal capolinea imbocca subito la nuova viabilita'"),
            avviso(setOf("MEA"), effetto = 0, titolo = "Metro A: ascensore chiuso alla stazione Barberini"),
        )
        assertTrue(interruzioni(veri, listOf(busABarberini, scendeABarberini)).isEmpty())
    }

    @Test
    fun fermateSaltateDaiTestiVeri() {
        fun saltate(testo: String) = fermateSaltate(avviso(setOf("62"), effetto = 4, titolo = "PIAZZA VENEZIA: MODIFICA PERCORSO", testo = testo))
        assertEquals(setOf("80610"), saltate("Saltano la fermata 80610 Aracoeli/piazza Venezia e fanno la fermata provvisoria di via delle Botteghe Oscure."))
        assertEquals(setOf("79711"), saltate("La linea non fa la fermata 79711 di largo Argentina di fronte al teatro. In alternativa, utilizzare la fermata precedente 70638."))
        assertEquals(
            setOf("70583", "70584", "70585", "70586", "78881", "70587", "78856"),
            saltate("devia da via Siria, normale percorso. Temporaneamente sospese fermate 70583-70584-70585-7058678881-70587-78856. (@romamobilita)"),
        )
        // la fermata che si fa non e' saltata
        assertTrue(saltate("La linea fa anche la fermata 20513 di via del Plebiscito").isEmpty())
        assertTrue(saltate("Fa la fermata 79711 Torre Argentina e la fermata provvisorio di via delle Botteghe Oscure.").isEmpty())
        // il 62 non ferma dove il tragitto scende: si propone di evitare quella fermata, anche con l'effetto "deviazione"
        val i = interruzioni(
            listOf(avviso(setOf("62"), effetto = 4, titolo = "Lavori", testo = "La linea non fa la fermata 70241.")), listOf(busABarberini),
        ).single()
        assertTrue(i.evitata.eFermata)
        assertEquals("Barberini: fermata chiusa", i.titolo)
        // di un'altra linea: niente
        assertTrue(interruzioni(listOf(avviso(setOf("63"), effetto = 4, testo = "La linea non fa la fermata 70241.")), listOf(busABarberini)).isEmpty())
    }

    @Test
    fun fermataChiusaDagliAvvisi() {
        // l'avviso nomina la fermata: si propone di evitare la stazione, non tutta la metro
        val perFermata = interruzioni(listOf(avviso(setOf("MEA"), setOf("AD14"), effetto = 6, titolo = "Stazione Barberini chiusa")), listOf(scendeABarberini)).single()
        assertTrue(perFermata.evitata.eFermata)
        assertEquals("Barberini: fermata chiusa", perFermata.titolo)
        assertEquals(stazione.chiave, perFermata.evitata.chiave)
        // la fermata detta solo nel testo
        val nelTesto = interruzioni(listOf(avviso(setOf("MEA"), effetto = 1, titolo = "Chiusa la stazione Barberini per lavori")), listOf(saleABarberini)).single()
        assertEquals(stazione.chiave, nelTesto.evitata.chiave)
        // una fermata chiusa da cui il tragitto passa soltanto non conta, ne' quella di un'altra linea
        assertTrue(interruzioni(listOf(avviso(setOf("MEA"), setOf("AD14"))), listOf(passaDaBarberini)).isEmpty())
        assertTrue(interruzioni(listOf(avviso(setOf("MEA"), setOf("AD01"))), listOf(scendeABarberini)).isEmpty())
        // solo un'uscita chiusa: la stazione funziona
        assertTrue(interruzioni(listOf(avviso(setOf("MEA"), effetto = 0, titolo = "Stazione Barberini: chiusa l'uscita su via Veneto")), listOf(scendeABarberini)).isEmpty())
        // "interrotta tra Termini e Anagnina" non chiude Termini: si evita la linea
        assertFalse(interruzioni(listOf(avviso(setOf("MEA"), effetto = 0, titolo = "Metro A interrotta tra Termini e Anagnina")), listOf(scendeABarberini)).single().evitata.eFermata)
    }

    @Test
    fun scioperoNelGiornoDelViaggio() {
        val inizio = t0 / 1000
        val sciopero = avviso(
            emptySet(), effetto = 2, causa = 4, titolo = "Sciopero di 24 ore",
            testo = "Il servizio e' garantito da inizio servizio alle 8.30 e dalle 17 alle 20. Metro, bus e tram a rischio",
            periodi = listOf(inizio to inizio + 24 * 3600),
        )
        val oggi = scioperoAllaPartenza(listOf(sciopero), t0 + 3_600_000L, t0)!!
        assertEquals("Sciopero oggi", oggi.titolo)
        assertTrue(oggi.dettaglio, "Sciopero di 24 ore" in oggi.dettaglio && "8.30" in oggi.dettaglio)
        // cercato oggi per domani
        assertEquals("Sciopero domani", scioperoAllaPartenza(listOf(sciopero), t0 + 23 * 3_600_000L, t0)!!.titolo)
        // il viaggio e' dopo lo sciopero
        assertNull(scioperoAllaPartenza(listOf(sciopero), t0 + 30 * 3_600_000L, t0))
        assertNull(scioperoAllaPartenza(listOf(avviso(setOf("62"), effetto = 4, titolo = "Lavori")), t0, t0))
    }

    @Test
    fun caratteriDegliAvvisi() {
        assertEquals("nell'area è necessario", pulisciTestoAvviso("nell&#039;area è necessario"))
        assertEquals("l’incrocio & via", pulisciTestoAvviso("l&#8217;incrocio &amp; via"))
    }

    @Test
    fun evitateNeiTragittiSalvati() {
        val prima = PartenzeTragitto("a", t0, partenzeDaTragitti("a", listOf(scendeABarberini), t0), null)
        assertTrue(partenzeAncoraBuone(prima, t0 - 60_000))
        // vecchie, o con una linea evitata nel frattempo: da rifare
        assertFalse(partenzeAncoraBuone(prima.copy(calcolato = t0 - 600_000), t0 - 60_000))
        try {
            OpzioniTragitti.lineeEvitate = listOf(lineaDelTratto(scendeABarberini.mezzi.single(), t0))
            assertFalse(partenzeAncoraBuone(prima, t0 - 60_000))
            val senza = prima.copy(evitate = chiaviEvitateAdesso(t0 - 60_000), senza = "Senza Metro A")
            assertTrue(partenzeAncoraBuone(senza, t0 - 60_000))
            // senza rete non si torna alle partenze con la linea evitata
            val vuote = PartenzeTragitto("a", t0, emptyList(), "senza rete", senza.evitate)
            assertEquals(vuote, partenzeDaTenere(prima, vuote, t0 - 60_000))
            assertEquals(senza, partenzeDaTenere(senza, vuote, t0 - 60_000))
            // la carta in Home dice perche' il tragitto e' diverso, e resta cosi' salvata
            val salvato = TragittoSalvato("a", "Casa", Luogo("Termini", "", 41.9, 12.5, TipoLuogo.FERMATA), Luogo("Casa", "", 41.9, 12.4, TipoLuogo.INDIRIZZO))
            assertTrue("Senza Metro A" in cartaTragittoSalvato(salvato, senza, t0 - 60_000).viaggio)
            assertEquals(senza, CodificaPartenze.daJson(CodificaPartenze.inJson(senza)))
        } finally {
            OpzioniTragitti.lineeEvitate = emptyList()
        }
    }
}
