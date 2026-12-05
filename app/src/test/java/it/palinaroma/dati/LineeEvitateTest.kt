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
        // si salvano e si rileggono
        assertEquals(una, CodificaLineeEvitate.leggi(CodificaLineeEvitate.scrivi(una)))
        assertTrue(CodificaLineeEvitate.leggi("non json").isEmpty())
        assertTrue(CodificaLineeEvitate.leggi(null).isEmpty())
        // le linee dei risultati da poter evitare: una volta sola, senza quelle gia' evitate
        assertEquals(listOf("Metro A", "Metro B", "70"), lineeDaEvitare(listOf(metroA, metroAeB, il70), emptyList()).map { it.nome })
        assertEquals(listOf("Metro B", "70"), lineeDaEvitare(listOf(metroA, metroAeB, il70), una).map { it.nome })
    }
}
