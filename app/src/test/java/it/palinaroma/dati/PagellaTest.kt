package it.palinaroma.dati

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** La pagella di una linea. */
class PagellaTest {
    // lunedi' 18 gennaio 2027, le 8:20
    private val adesso = istanteARoma(2027, 1, 18, 8, 20)

    private fun dati(): DatiPagella {
        val ore = (5..22).joinToString(",") { o ->
            val f = if (o in 7..8) "[100,400,40,50,50,40,30]" else "[100,40,90,2,50,0,0]"
            "\"F%02d\":$f".format(o)
        }
        return leggiPagella("""{"v":1,"aggiornato":1,"settimane":5,"linee":{"64":{$ore,"S10":[12,30,80,0]}}}""")!!
    }

    @Test
    fun oraPerOra() {
        val p = pagellaLinea(dati(), null, "64", "64", adesso)!!
        assertEquals("Pagella del 64", p.titolo)
        assertEquals(listOf("F", "S"), p.giorni.map { it.codice })
        val f = p.giorni[0]
        assertTrue(f.oggi)
        assertEquals(18, f.ore.size)
        assertEquals(8, f.puntualita)
        assertEquals(9, f.posti)
        assertEquals("Il momento migliore è 5-6, il peggiore 7-8.", f.consiglio)
        val otto = f.ore.single { it.adesso }
        assertEquals(8, otto.ora)
        assertEquals("In orario 4 corse su 10, ritardo medio 7 min. Posto a sedere 3 volte su 10.", otto.testo)
        assertEquals(-1, p.giorni[1].ore.single().posti)
        assertFalse(p.postiInArrivo)
    }

    @Test
    fun conLeFasceFinoAQuandoLeOreNonBastano() {
        val fasce = DatiAffidabilita(1, 24, mapOf("64" to mapOf("F05" to listOf(40, 200, 61, 20), "F09" to listOf(40, 20, 88, 3), "F21" to listOf(20, 10, 95, 0), "F01" to listOf(15, 0, 90, 0))))
        val p = pagellaLinea(leggiPagella("""{"linee":{"64":{"F08":[12,1,2,3]}}}"""), fasce, "64", "64", adesso)!!
        assertEquals(listOf("5-9", "9-13", "21-1", "1-5"), p.giorni.single().ore.map { it.etichetta })
        assertTrue(p.postiInArrivo)
        assertEquals("5-9", p.giorni.single().ore.single { it.adesso }.etichetta)
        assertNull(pagellaLinea(null, fasce, "70", "70", adesso))
        assertNull(pagellaLinea(null, null, "64", "64", adesso))
    }

    @Test
    fun ilFileELaNotte() {
        // come in affidabilita.py: "64" sta nel file 2
        assertEquals(2, listOf("64").map { l -> l.sumOf { it.code } % 8 }.single())
        assertNotNull(dati())
        val d = pagellaLinea(dati(), null, "64", "64", istanteARoma(2027, 1, 17, 12, 0))!!
        // di domenica nessuna colonna e' "adesso", e nessun giorno e' oggi
        assertTrue(d.giorni.none { it.oggi } && d.giorni.flatMap { it.ore }.none { it.adesso })
    }
}
