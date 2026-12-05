package it.palinaroma.dati

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Evita una linea" nei tragitti: per esempio la Metro A chiusa per sciopero, da Termini a Cipro. */
class LineeEvitateTest {
    private val t0 = 1_796_000_000_000L

    @After
    fun pulisci() {
        OpzioniTragitti.lineeEvitate = emptyList()
    }

    private fun tappa(nome: String) = Tappa(nome, 41.9, 12.5, null, null, null, null, null)

    private fun tratto(modo: String, linea: String, partenza: Long, minuti: Int) = Tratto(
        modo = modo, partenza = partenza, arrivo = partenza + minuti * 60_000L, partenzaPrevista = partenza,
        arrivoPrevisto = partenza + minuti * 60_000L, tempoReale = false, durata = minuti * 60, metri = null,
        da = tappa("Termini"), a = tappa("Cipro"), linea = linea, direzione = "", colore = null, gestore = "",
        intermedie = emptyList(), forma = emptyList(), passi = emptyList(), cancellato = false, avvisi = emptyList(),
    )

    private fun tragitto(vararg tratti: Tratto) = Tragitto(
        tratti.first().partenza, tratti.last().arrivo, ((tratti.last().arrivo - tratti.first().partenza) / 1000).toInt(),
        tratti.count { !it.aPiedi } - 1, tratti.toList(),
    )

    private val metroA = tragitto(tratto("SUBWAY", "Metro A", t0 + 5 * 60_000, 12))
    private val metroAeB = tragitto(tratto("SUBWAY", "Metro B", t0 + 3 * 60_000, 4), tratto("SUBWAY", "Metro A", t0 + 9 * 60_000, 10))
    private val il70 = tragitto(tratto("BUS", "70", t0 + 6 * 60_000, 31))
    private val il590 = tragitto(tratto("BUS", "590", t0 + 2 * 60_000, 38))

    @Test
    fun siTolgonoITragittiConLaLineaEvitata() {
        val evitate = listOf(lineaDelTratto(metroA.mezzi.first(), t0))
        assertEquals("Metro A", evitate.single().nome)
        assertEquals("SUBWAY", evitate.single().modo)
        assertTrue(usaLineeEvitate(metroA, evitate))
        assertTrue(usaLineeEvitate(metroAeB, evitate))
        assertFalse(usaLineeEvitate(il70, evitate))
        // la ricerca normale trova solo la metro; quella senza metro trova il 70 e il 590
        val uniti = uniscTragittiSenzaLinee(listOf(listOf(metroA, metroAeB), listOf(il70, il590, il70)), evitate)
        assertEquals(listOf("590", "70"), uniti.map { it.mezzi.first().linea })
        // il bus "A" non e' la Metro A
        val busA = tragitto(tratto("BUS", "A", t0, 10))
        assertFalse(usaLineeEvitate(busA, evitate))
        // "METRO" (nome vecchio) e "SUBWAY" sono lo stesso tipo di mezzo
        assertTrue(usaLineeEvitate(tragitto(tratto("METRO", "Metro A", t0, 10)), evitate))
    }

    @Test
    fun parametriPerTransitous() {
        val senzaMetro = modiSenza("SUBWAY")!!
        assertFalse("SUBWAY" in senzaMetro.split(","))
        assertTrue("BUS" in senzaMetro.split(",") && "TRAM" in senzaMetro.split(","))
        assertFalse("SUBWAY" in modiSenza("METRO", sicuri = true)!!.split(","))
        assertFalse("BUS" in modiSenza("BUS")!!.split(","))
        assertNull(modiSenza("WALK"))
        assertEquals(listOf("SUBWAY", "BUS"), modiDaEvitare(listOf(LineaEvitata("Metro A", "SUBWAY", 0), LineaEvitata("Metro B", "METRO", 0), LineaEvitata("64", "BUS", 0))))
        val da = Luogo("Termini", "", 41.9009, 12.5016, TipoLuogo.FERMATA)
        val a = Luogo("Cipro", "", 41.9073, 12.4475, TipoLuogo.FERMATA)
        assertTrue("&transitModes=TRAM%2CFERRY" in urlTragitti(da, a, null, false, null, senzaMetro))
        assertFalse("transitModes" in urlTragitti(da, a, null, false, null))
    }

    @Test
    fun sceltaDurataESalvataggio() {
        val metro = lineaDelTratto(metroA.mezzi.first())
        // tocca "Metro A": si evita da adesso; tocca di nuovo: si usa di nuovo
        val una = cambiaLineaEvitata(emptyList(), metro, t0)
        assertEquals(listOf(t0), una.map { it.dalMs })
        assertTrue(cambiaLineaEvitata(una, metro, t0 + 1000).isEmpty())
        // valgono 24 ore
        assertEquals(1, lineeEvitateAttive(una, t0 + 23 * 3_600_000L).size)
        assertTrue(lineeEvitateAttive(una, t0 + 25 * 3_600_000L).isEmpty())
        // scelta un attimo dopo l'"adesso" della schermata: vale lo stesso
        assertEquals(1, lineeEvitateAttive(una, t0 - 15_000).size)
        // si salvano e si rileggono
        assertEquals(una, CodificaLineeEvitate.leggi(CodificaLineeEvitate.scrivi(una)))
        assertTrue(CodificaLineeEvitate.leggi("non json").isEmpty())
        assertTrue(CodificaLineeEvitate.leggi(null).isEmpty())
        // le linee dei risultati da poter evitare: una volta sola, senza quelle gia' evitate
        assertEquals(listOf("Metro A", "Metro B", "70"), lineeDaEvitare(listOf(metroA, metroAeB, il70), emptyList()).map { it.nome })
        assertEquals(listOf("Metro B", "70"), lineeDaEvitare(listOf(metroA, metroAeB, il70), una).map { it.nome })
    }

    /**
     * Una rete finta su una griglia: il 64 va dritto da (0,0) a (0,10); il 40 fa la
     * stessa strada ma una via accanto (300 m piu' a nord); l'8 parte dalla salita e
     * piega a nord, dove incontra il 60 che arriva alla discesa.
     */
    private class ReteFinta : ReteDiLinee {
        val passo = 0.004 // circa 330 m in longitudine, 440 m in latitudine
        fun f(id: String, x: Int, y: Int) = Fermata(id, id, id, 41.90 + y * passo, 12.45 + x * passo)
        val linee = mapOf(
            "64" to (Linea("64", "64", "", 3, "", "") to (0..10).map { f("a$it", it, 0) }),
            "40" to (Linea("40", "40", "", 3, "", "") to listOf(f("a0", 0, 0)) + (1..9).map { f("b$it", it, 1) } + listOf(f("a10", 10, 0))),
            "8" to (Linea("8", "8", "", 0, "", "") to listOf(f("a0", 0, 0), f("c1", 0, 3), f("c2", 3, 3), f("c3", 5, 3))),
            "60" to (Linea("60", "60", "", 3, "", "") to listOf(f("c3b", 5, 3), f("d1", 8, 3), f("a10", 10, 0))),
        )
        val fermate = linee.values.flatMap { it.second }.distinctBy { it.id }
        override fun fermateVicine(lat: Double, lon: Double, raggio: Double) =
            fermate.map { it to distanzaMetri(lat, lon, it.lat, it.lon) }.filter { it.second <= raggio }.sortedBy { it.second }
        var senza40 = false
        override fun lineeAllaFermata(fermataId: String) = linee.values
            .filter { (l, p) -> p.any { it.id == fermataId } && !(senza40 && l.id == "40") }
            .map { (l, _) -> LineaFermata(l, 0, "") }
        override fun fermateDelPercorso(lineaId: String, direzione: Int) = if (direzione == 0) linee[lineaId]?.second.orEmpty() else emptyList()
        override fun lineeUguali(evitata: LineaEvitata) = linee.values.map { it.first }.filter { stessaLinea(it, evitata) }
    }

    @Test
    fun alternativeConUnAltroBus() {
        val rete = ReteFinta()
        val il64 = LineaEvitata("64", "BUS", 0)
        val salita = rete.f("a0", 0, 0)
        val discesa = rete.f("a10", 10, 0)
        val pezzo = PezzoEvitato(Punto(salita.lat, salita.lon), Punto(discesa.lat, discesa.lon))
        // il 40 fa lo stesso pezzo: si passa da una sua fermata dove il 64 non passa
        val vie = fermateVia(rete, listOf(pezzo), listOf(il64))
        assertEquals("40", vie.first().linea)
        assertTrue(vie.first().fermataId.startsWith("b"))
        // senza il 40: un cambio, dall'8 al 60
        rete.senza40 = true
        val cambio = fermateVia(rete, listOf(pezzo), listOf(il64))
        assertTrue(cambio.isNotEmpty())
        assertTrue(cambio.first().fermataId.startsWith("c"))
        // la linea dell'orario e' quella evitata solo con lo stesso nome e tipo di mezzo
        assertTrue(stessaLinea(Linea("64", "64", "", 3, "", ""), il64))
        assertFalse(stessaLinea(Linea("8", "8", "", 0, "", ""), LineaEvitata("8", "BUS", 0)))
        assertTrue(stessaLinea(Linea("MEA", "MEA", "", 1, "", ""), LineaEvitata("Metro A", "SUBWAY", 0)))
        // i pezzi fatti con la linea evitata nei tragitti trovati
        val conIl64 = tragitto(tratto("BUS", "64", t0, 20))
        assertEquals(1, pezziEvitati(listOf(conIl64, il70), listOf(il64)).size)
        assertTrue(pezziEvitati(listOf(il70), listOf(il64)).isEmpty())
    }
}
