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
        for (s in d.stazioni) assertTrue(s.nome, s.x in 0.0..d.larghezza && s.y in 0.0..d.altezza && (s.tram || s.nome == "Centocelle" || s.fermate.isNotEmpty()))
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
        val d = MappaRete.disegno(null, g, null)
        val ferme = d.tracce.filter { it.ferma }
        assertEquals(1, ferme.size)
        // da Battistini (130) a Ottaviano (382)
        assertEquals(130.0, ferme.first().punti.minOf { it.x }, 1.0)
        assertEquals(382.0, ferme.first().punti.maxOf { it.x }, 1.0)
        assertEquals(listOf("Policlinico"), d.stazioni.filter { it.chiusa }.map { it.nome })
        // senza una tratta e' ferma tutta
        val tutta = MappaRete.disegno(null, MappaRete.guasti(listOf(notizia("Metro C, servizio interrotto", "MEC", StatoServizio.INTERROTTA)), adesso), null)
        assertEquals(1, tutta.tracce.count { it.ferma })
        assertEquals(1110.0, tutta.tracce.first { it.ferma }.punti.maxOf { it.y }, 1.0)
    }

    private fun f(id: String, lat: Double, lon: Double) = Fermata(id, id, id, lat, lon)

    @Test
    fun iTramFermiSonoSegnalati() {
        // senza orario nessuno e' dato per fermo
        assertTrue(MappaRete.vuota().tracce.none { it.ferma } && MappaRete.vuota().targhe.none { it.ferma } && MappaRete.vuota().senzaCorse.isEmpty())
        // oggi solo l'8, da Casaletto a piazza Venezia
        val otto = listOf(listOf(f("a", 41.8774, 12.4404), f("b", 41.8733, 12.4660), f("c", 41.8962, 12.4806)))
        val d = MappaRete.disegno(MappaRete.CorseTram(mapOf("8" to otto), mapOf("19" to "19BUS")), MappaRete.Guasti(emptyMap(), emptySet()), null)
        assertEquals(2, d.tracce.count { it.colore == MappaRete.COLORE_TRAM && !it.ferma })
        assertTrue(d.tracce.count { it.colore == MappaRete.COLORE_TRAM && it.ferma } > 12)
        assertEquals(listOf("Tram 8"), d.targhe.filter { it.testo.startsWith("Tram") && !it.ferma }.map { it.testo })
        assertTrue(d.targhe.first { it.testo == "Termini-Centocelle" }.ferma)
        assertEquals(listOf("2", "3", "5", "14", "19", "RMG"), d.senzaCorse.map { it.id })
        assertEquals("Oggi non passa: c'è il bus 19BUS.", d.senzaCorse.first { it.id == "19" }.testo)
        assertEquals("Oggi non ha corse in orario.", d.senzaCorse.first { it.id == "5" }.testo)
        // si toccano le fermate dove passa
        assertEquals(listOf("a"), d.stazioni.first { it.nome == "Casaletto" }.fermate)
        assertTrue(d.stazioni.first { it.nome == "Togliatti" }.fermate.isEmpty())
    }

    @Test
    fun iTramELeFerrovieFermeSecondoGliAvvisi() {
        val otto = listOf(listOf(f("a", 41.8774, 12.4404), f("b", 41.8733, 12.4660), f("c", 41.8962, 12.4806)))
        val corse = MappaRete.CorseTram(mapOf("8" to otto), emptyMap())
        // l'8 e' in orario ma un avviso lo ferma: binari tratteggiati, targa rossa, e sotto si legge perche'
        val g = MappaRete.guasti(listOf(notizia("Tram 8, servizio interrotto", "8", StatoServizio.INTERROTTA)), adesso)
        val d = MappaRete.disegno(corse, g, null)
        assertTrue(d.tracce.none { it.colore == MappaRete.COLORE_TRAM && !it.ferma })
        assertTrue(d.targhe.first { it.testo == "Tram 8" }.ferma)
        assertEquals("Servizio interrotto. Tram 8, servizio interrotto", d.senzaCorse.first { it.id == "8" }.testo)
        // la fermata si apre lo stesso
        assertEquals(listOf("a"), d.stazioni.first { it.nome == "Casaletto" }.fermate)
        // limitato, senza sapere dove: solo la targa
        val parte = MappaRete.disegno(corse, MappaRete.guasti(listOf(notizia("Tram 8 limitato tra Casaletto e viale Trastevere", "8", StatoServizio.INTERROTTA)), adesso), null)
        assertEquals(2, parte.tracce.count { it.colore == MappaRete.COLORE_TRAM && !it.ferma })
        assertTrue(parte.targhe.first { it.testo == "Tram 8" }.ferma)
        assertTrue(parte.senzaCorse.first { it.id == "8" }.testo.startsWith("Servizio interrotto in parte"))
        // una ferrovia regionale: il pezzo tra due sue stazioni
        val fl = MappaRete.disegno(null, MappaRete.guasti(listOf(notizia("FL1, circolazione sospesa tra Fiumicino Aeroporto e Ponte Galeria", "FL1", StatoServizio.INTERROTTA)), adesso), null)
        val ferma = fl.tracce.single { it.ferma }
        assertTrue("" + ferma.punti, ferma.punti.maxOf { it.x } < 215 && fl.targhe.first { it.testo == "FL1" }.ferma)
        assertEquals(listOf("FL1"), fl.senzaCorse.map { it.id })
        // e tutta, se non si dice dove
        val tutta = MappaRete.disegno(null, MappaRete.guasti(listOf(notizia("FL3, circolazione sospesa", "FL3", StatoServizio.INTERROTTA)), adesso), null)
        assertEquals(2, tutta.tracce.count { it.ferma })
        assertEquals("Servizio interrotto. FL3, circolazione sospesa", tutta.senzaCorse.single().testo)
    }

    @Test
    fun laTargaDellaLineaFerma() {
        val d = MappaRete.disegno(null, MappaRete.guasti(listOf(notizia("Metro C, servizio interrotto", "MEC", StatoServizio.INTERROTTA)), adesso), null)
        assertTrue(d.targhe.filter { it.testo == "C" }.all { it.ferma })
        assertTrue(d.targhe.filter { it.testo == "A" }.none { it.ferma })
    }

    @Test
    fun iColoriSiLeggono() {
        val d = MappaRete.vuota()
        fun targa(n: String) = d.targhe.first { it.testo == n }
        // i colori ufficiali delle ferrovie laziali
        assertEquals(0xFF004174L, targa("FL2").colore)
        assertEquals(0xFFDCCC00L, targa("FL5").colore)
        // bianco sui colori scuri, scuro sul giallo della FL5
        assertEquals(0xFFFFFFFFL, targa("FL1").coloreTesto)
        assertTrue(targa("FL5").coloreTesto != 0xFFFFFFFFL)
        // sul foglio scuro il blu della FL2 si schiarisce, gli altri restano com'erano
        assertEquals(0xFF004174L, coloreSulFoglio(0xFF004174L, scuro = false))
        assertTrue(coloreSulFoglio(0xFF004174L, scuro = true) != 0xFF004174L)
        assertEquals(0xFFE27439L, coloreSulFoglio(0xFFE27439L, scuro = true))
    }
}
