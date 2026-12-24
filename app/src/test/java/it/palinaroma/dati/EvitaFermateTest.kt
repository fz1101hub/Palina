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
        periodi: List<Pair<Long, Long>> = emptyList(),
    ) = AvvisoServizio("a1", periodi, linee, fermate, false, effetto, mapOf("it" to titolo), emptyMap(), null)

    private fun interruzioni(avvisi: List<AvvisoServizio>, tragitti: List<Tragitto>, evitate: List<LineaEvitata> = emptyList()) =
        interruzioniDeiTragitti(avvisi, tragitti, evitate, t0 / 1000, { lineaAppDelTratto(it, null) }, { fermataAppDellaTappa(it, null) })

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
        // una deviazione non e' un'interruzione; nemmeno un avviso che comincia piu' avanti, o di un'altra linea
        assertTrue(interruzioni(listOf(avviso(setOf("MEA"), effetto = 4, titolo = "Deviazione")), listOf(scendeABarberini)).isEmpty())
        assertTrue(interruzioni(listOf(avviso(setOf("MEA"), periodi = listOf(t0 / 1000 + 86_400 to 0L))), listOf(scendeABarberini)).isEmpty())
        assertTrue(interruzioni(listOf(avviso(setOf("MEB"))), listOf(scendeABarberini)).isEmpty())
        // gia' evitata: niente
        assertTrue(interruzioni(listOf(avviso(setOf("MEA"))), listOf(scendeABarberini), listOf(sospesa.evitata)).isEmpty())
        // senza effetto, dalle parole: "interrotta"
        assertEquals(1, interruzioni(listOf(avviso(setOf("MEA"), effetto = 0, titolo = "Metro A interrotta tra Termini e Anagnina")), listOf(scendeABarberini)).size)
        assertTrue(interruzioni(listOf(avviso(setOf("MEA"), effetto = 0, titolo = "Lavori notturni")), listOf(scendeABarberini)).isEmpty())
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
        // una fermata chiusa da cui il tragitto passa soltanto non conta
        assertTrue(interruzioni(listOf(avviso(setOf("MEA"), setOf("AD14"))), listOf(passaDaBarberini)).isEmpty())
        // avviso su un'altra fermata della linea: non si evita tutta la linea
        assertTrue(interruzioni(listOf(avviso(setOf("MEA"), setOf("AD01"))), listOf(scendeABarberini)).isEmpty())
    }
}
