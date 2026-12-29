package it.palinaroma.dati

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MappaReteTest {
    private val adesso = istanteARoma(2026, 12, 29, 10, 0)

    @Test
    fun ilFoglioEIntero() {
        val d = MappaRete.vuota()
        assertTrue(d.stazioni.size > 140)
        for (s in d.stazioni) assertTrue(s.nome, s.x in 0.0..d.larghezza && s.y in 0.0..d.altezza && s.fermate.isNotEmpty())
        for (t in d.tracce) assertTrue(t.punti.size >= 2 && !t.ferma)
        // tutte le stazioni della metro, una volta sola
        val metro = d.stazioni.flatMap { it.fermate }.filter { Regex("[ABC]P\\d+").matches(it) }
        assertEquals(27 + 26 + 24, metro.distinct().size)
        // ogni stazione sta sulla sua linea
        for (s in d.stazioni.filter { it.colore != 0L }) assertTrue(s.nome, d.tracce.filter { it.colore == s.colore }.any { t -> t.punti.zipWithNext().any { (a, b) -> vicino(s, a, b) < 7 } })
    }

    private fun vicino(s: StazioneMappa, a: PuntoMappa, b: PuntoMappa): Double {
        val l = kotlin.math.hypot(b.x - a.x, b.y - a.y)
        if (l == 0.0) return 999.0
        val t = (((s.x - a.x) * (b.x - a.x) + (s.y - a.y) * (b.y - a.y)) / (l * l)).coerceIn(0.0, 1.0)
        return kotlin.math.hypot(s.x - a.x - t * (b.x - a.x), s.y - a.y - t * (b.y - a.y))
    }

    @Test
    fun siToccaLaStazioneEAncheIlNome() {
        val d = MappaRete.vuota()
        assertEquals("Termini", MappaRete.tocca(d, 622.0, 566.0, 24.0)?.nome)
        assertEquals("Anagnina", MappaRete.tocca(d, 880.0, 1018.0, 12.0)?.nome)
        assertEquals("Spagna", MappaRete.tocca(d, 480.0, 455.0, 12.0)?.nome)
        assertNull(MappaRete.tocca(d, 1200.0, 60.0, 24.0))
        assertEquals(listOf("AP16", "T:08409"), MappaRete.scelte(MappaRete.tocca(d, 620.0, 560.0, 24.0)!!).map { it.first })
        assertEquals(1, MappaRete.scelte(MappaRete.tocca(d, 515.0, 455.0, 24.0)!!).size)
    }

    private fun notizia(titolo: String, linea: String, stato: StatoServizio) =
        NotiziaMobilita(1, adesso / 1000 - 3600, adesso / 1000 - 3600, titolo, "", "", false, mapOf(linea to stato), chiusura = titolo)

    @Test
    fun iPezziFermiELeStazioniChiuse() {
        val g = MappaRete.guasti(listOf(notizia("Metro A, stop Battistini-Ottaviano", "MEA", StatoServizio.INTERROTTA), notizia("Metro B, chiusa stazione Policlinico", "MEB", StatoServizio.STAZIONE_CHIUSA)), adesso)
        val d = MappaRete.disegno(emptyList(), g, null)
        val ferme = d.tracce.filter { it.ferma }
        assertEquals(1, ferme.size)
        // da Battistini (130) a Ottaviano (382)
        assertEquals(130.0, ferme.first().punti.minOf { it.x }, 1.0)
        assertEquals(382.0, ferme.first().punti.maxOf { it.x }, 1.0)
        assertEquals(listOf("Policlinico"), d.stazioni.filter { it.chiusa }.map { it.nome })
        // senza una tratta e' ferma tutta
        val tutta = MappaRete.disegno(emptyList(), MappaRete.guasti(listOf(notizia("Metro C, servizio interrotto", "MEC", StatoServizio.INTERROTTA)), adesso), null)
        assertEquals(1, tutta.tracce.count { it.ferma })
        assertEquals(1110.0, tutta.tracce.first { it.ferma }.punti.maxOf { it.y }, 1.0)
    }

    @Test
    fun iTramSeguonoLOrario() {
        assertTrue(MappaRete.vuota().stazioni.none { it.tram })
        // un 8 che da Casaletto torna a piazza Venezia
        val d = MappaRete.disegno(listOf(listOf(Punto(41.8774, 12.4404), Punto(41.8733, 12.4660), Punto(41.8962, 12.4806))), MappaRete.Guasti(emptyMap(), emptySet()), null)
        assertEquals(2, d.tracce.count { it.colore == MappaRete.COLORE_TRAM })
        assertEquals(setOf("Casaletto", "Venezia"), d.stazioni.filter { it.tram }.map { it.nome }.toSet())
    }
}
