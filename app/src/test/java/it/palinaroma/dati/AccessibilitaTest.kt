package it.palinaroma.dati

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** La tabella di ATAC su ascensori, scale mobili e accessi delle stazioni della metro. */
class AccessibilitaTest {
    private val pagina = """
        <html><body><div class="sf-content">
        <table class="tabella"><thead>
        <tr><th>LINEA</th><th>STAZIONI</th><th>STATO DELL&rsquo;ACCESSIBILITA&rsquo;</th><th>STATO DEI SERVIZI DI STAZIONE</th></tr>
        </thead><tbody>
        <tr><td colspan="4"><strong>IN RILIEVO</strong> - nelle stazioni: Battistini, Ottaviano...</td></tr>
        <tr><td><strong>LINEA A</strong></td><td>OTTAVIANO</td><td><p>Accessibile su prenotazione.</p></td><td>Chiuso accesso lato via Barletta</td></tr>
        <tr><td>LINEA A</td><td>CORNELIA</td><td>Accessibile</td><td>&nbsp;</td></tr>
        <tr>
          <td>LINEA A</td>
          <td>TERMINI</td>
          <td>Atrio metro A - ascensore direzione Laurentina non disponibile.<br/></td>
          <td>Chiusa accesso lato via Giolitti</td>
        </tr>
        <tr><td>LINEA B</td><td>TERMINI</td><td>Accessibile</td><td></td></tr>
        <tr><td>SPAGNA</td><td>La stazione non &egrave; dotata di sistemi di accessibilit&agrave;</td><td></td></tr>
        </tbody></table></div></body></html>
    """.trimIndent()

    @Test
    fun leggeLaTabella() {
        val stati = leggiAccessibilitaAtac(pagina)
        assertEquals(listOf("OTTAVIANO", "CORNELIA", "TERMINI", "TERMINI", "SPAGNA"), stati.map { it.stazione })
        assertEquals(listOf("A", "A", "A", "B", "B"), stati.map { it.linea })
        assertEquals("Accessibile su prenotazione.", stati[0].accessibilita)
        assertEquals("La stazione non è dotata di sistemi di accessibilità", stati[4].accessibilita)
        assertEquals(listOf(true, false, true, false, true), stati.map { it.daSegnalare })
    }

    @Test
    fun avvisiDellaStazione() {
        val stati = leggiAccessibilitaAtac(pagina)
        assertEquals(setOf("A"), lettereMetro(listOf("MEA", "64", "Metro B1").take(2)))
        assertEquals(setOf("B1", "C"), lettereMetro(listOf("Metro B1", "MEC")))
        // il nome dell'orario puo' essere piu' lungo di quello di ATAC
        val ottaviano = statiDellaStazione(stati, "Ottaviano - S. Pietro - Musei Vaticani", setOf("A"))
        assertEquals(1, ottaviano.size)
        val avvisi = avvisiAccessibilita(ottaviano)
        assertEquals("Accessibile su prenotazione. Chiuso accesso lato via Barletta.", avvisi.single().testo)
        assertEquals("Ascensori e accessi · Metro A", avvisi.single().titolo)
        // Termini della metro B: tutto in ordine, nessun avviso; della metro A: l'ascensore
        assertTrue(avvisiAccessibilita(statiDellaStazione(stati, "Termini", setOf("B"))).isEmpty())
        assertTrue(avvisiAccessibilita(statiDellaStazione(stati, "Termini", setOf("A"))).single().testo.startsWith("Atrio metro A"))
        // "Cornelia" non e' "Cornelia Nord"
        assertTrue(statiDellaStazione(stati, "Corneliano", setOf("A")).isEmpty())
    }

    /** La pagina vera (campione del 1 dicembre 2026): tutte le stazioni, nomi abbreviati compresi. */
    @Test
    fun laPaginaVeraDiAtac() {
        val html = javaClass.classLoader!!.getResource("atac-accessibilita.html")!!.readText()
        val stati = leggiAccessibilitaAtac(html)
        assertEquals(77, stati.size)
        assertEquals(setOf("A", "B", "B1", "C"), stati.map { it.linea }.toSet())
        // "Info qui" (il link della pagina) non resta nel testo
        assertEquals("Accessibile su prenotazione.", stati.first { it.stazione == "OTTAVIANO" }.accessibilita)
        assertEquals("Chiuso accesso lato via Barletta", stati.first { it.stazione == "OTTAVIANO" }.servizi)
        // i nomi dell'orario trovano quelli di ATAC
        assertEquals(1, statiDellaStazione(stati, "San Giovanni", setOf("C")).size)
        assertEquals(1, statiDellaStazione(stati, "S. Agnese/Annibaliano", setOf("B1")).size)
        assertEquals(1, statiDellaStazione(stati, "Colosseo", setOf("C")).size)
        assertEquals(1, statiDellaStazione(stati, "Cinecittà", setOf("A")).size)
        assertTrue(avvisiAccessibilita(statiDellaStazione(stati, "Lodi", setOf("C"))).single().testo.startsWith("Temporaneamente non accessibile"))
        // tutto in ordine: nessun avviso
        assertTrue(avvisiAccessibilita(statiDellaStazione(stati, "Bologna", setOf("B"))).isEmpty())
    }
}
