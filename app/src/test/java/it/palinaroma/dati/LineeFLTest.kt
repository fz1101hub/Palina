package it.palinaroma.dati

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Le FL nei tragitti: dalle stazioni che sono solo loro, per evitarne una sola. */
class LineeFLTest {
    private val t0 = 1_796_000_000_000L

    private fun tappa(nome: String) = Tappa(nome, 41.9, 12.5, null, null, null, null, null)

    private fun treno(da: String, a: String, verso: String, vararg inMezzo: String, linea: String = "R", corsa: String = "") = Tratto(
        modo = "REGIONAL_RAIL", partenza = t0, arrivo = t0 + 600_000, partenzaPrevista = t0, arrivoPrevisto = t0 + 600_000,
        tempoReale = false, durata = 600, metri = null, da = tappa(da), a = tappa(a), linea = linea, direzione = verso,
        colore = null, gestore = "Trenitalia", intermedie = inMezzo.map { tappa(it) }, forma = emptyList(), passi = emptyList(),
        cancellato = false, avvisi = emptyList(), corsaId = corsa, lineaId = "it-trenitalia_R",
    )

    @Test
    fun leFlDalleStazioni() {
        assertEquals("FL1", lineaFL(listOf("Roma Tiburtina", "Roma Trastevere", "Fiumicino Aeroporto")))
        assertEquals("FL3", lineaFL(listOf("Roma San Pietro", "Roma Valle Aurelia", "Cesano")))
        // "Valle Aurelia" e' la FL3, anche se contiene "Aurelia" (FL5)
        assertEquals("FL3", lineaFL(listOf("Roma Valle Aurelia")))
        assertEquals("FL5", lineaFL(listOf("Roma Aurelia", "Ladispoli-Cerveteri")))
        assertEquals("FL8", lineaFL(listOf("Campoleone", "Nettuno")))
        assertEquals("FL7", lineaFL(listOf("Cisterna di Latina", "Formia-Gaeta")))
        assertEquals("FL2", lineaFL(listOf("Guidonia-Montecelio-S.Angelo", "Roma Tiburtina")))
        // da Nomentana a Fara Sabina passano anche i treni della FL3: da soli non dicono la FL
        assertNull(lineaFL(listOf("Fara Sabina", "Monterotondo")))
        assertEquals("FL1", lineaFL(listOf("Fara Sabina", "Poggio Mirteto")))
        // i nomi come li scrive Trenitalia
        assertEquals("FL5", lineaFL(listOf("S.SEVERA", "S.MARINELLA")))
        assertEquals("FL4", lineaFL(listOf("MARINO", "ALBANO LAZIALE")))
        assertEquals("FL7", lineaFL(listOf("Monte S. Biagio-Terracina Mare")))
        assertEquals("FL1", lineaFL(listOf("SETTE BAGNI")))
        // la FL4 ferma a Capannelle, la FL6 a Tor Vergata
        assertEquals("FL4", lineaFL(listOf("Roma Termini", "Capannelle", "Ciampino")))
        assertEquals("FL6", lineaFL(listOf("Ciampino", "Tor Vergata", "Zagarolo")))
        // "S.Marinella" non e' "Marino"
        assertEquals("FL5", lineaFL(listOf("S.MARINELLA")))
        // da Ciampino a Termini passano la FL4 e la FL6: non si capisce
        assertNull(lineaFL(listOf("Ciampino", "Roma Termini")))
        // "Orte" e' una parola: "Porta Fiorentina" non e' la FL1
        assertEquals("FL3", lineaFL(listOf("Viterbo Porta Fiorentina")))
    }

    @Test
    fun neiTragittiAlPostoDellaCategoria() = runBlocking {
        val fl1 = Tragitto(t0, t0 + 600_000, 600, 0, listOf(treno("Roma Ostiense", "Roma Trastevere", "Fiumicino Aeroporto")))
        val fl8 = Tragitto(t0, t0 + 600_000, 600, 0, listOf(treno("Roma Termini", "Campoleone", "Nettuno")))
        // ambigua e senza corsa da chiedere: resta "R"
        val dubbio = Tragitto(t0, t0 + 600_000, 600, 0, listOf(treno("Ciampino", "Roma Termini", "Roma Termini")))
        val frecce = Tragitto(t0, t0 + 600_000, 600, 0, listOf(treno("Roma Termini", "Napoli Centrale", "Napoli Centrale", linea = "FR")))
        val nomi = conLineeFL(listOf(fl1, fl8, dubbio, frecce)).map { it.mezzi.single().linea }
        assertEquals(listOf("FL1", "FL8", "R", "FR"), nomi)
        assertTrue(regionaleTrenitalia(fl1.mezzi.single()))
        assertFalse(regionaleTrenitalia(frecce.mezzi.single()))
        // e la FL1 si puo' evitare da sola
        val evitata = listOf(LineaEvitata("FL1", "REGIONAL_RAIL", 0))
        val conFl = conLineeFL(listOf(fl1, fl8))
        assertEquals(listOf("FL8"), uniscTragittiSenzaLinee(listOf(conFl), evitata).map { it.mezzi.single().linea })
    }
}
