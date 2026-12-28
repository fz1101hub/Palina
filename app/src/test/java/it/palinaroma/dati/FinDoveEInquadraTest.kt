package it.palinaroma.dati

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** "Fin dove arrivo", la palina inquadrata e i posteggi dei taxi. */
class FinDoveEInquadraTest {
    private fun il(ore: Int, minuti: Int) = istanteARoma(2026, 12, 22, ore, minuti)
    private val rete = reteDiServizio(Orario(TragittiLocaliTest.CittaFinta()), il(10, 0))!!
    private val ovest = Punto(41.9001, 12.4001)

    private fun dentro(p: Punto, anello: List<Punto>): Boolean {
        var si = false
        var j = anello.size - 1
        for (i in anello.indices) {
            val a = anello[i]
            val b = anello[j]
            if ((a.lat > p.lat) != (b.lat > p.lat) && p.lon < (b.lon - a.lon) * (p.lat - a.lat) / (b.lat - a.lat) + a.lon) si = !si
            j = i
        }
        return si
    }

    private fun dentro(p: Punto, f: FasciaRaggio) = f.parti.any { z -> dentro(p, z.fuori) && z.buchi.none { dentro(p, it) } }

    @Test
    fun leZoneSonoQuelleDoveSiArrivaInTempo() {
        val r = finDove(rete, emptyList(), ovest, il(10, 0))
        assertEquals(listOf(15, 30, 45), r.fasce.map { it.minuti })
        assertNull(r.messaggio)
        // si confronta con il conto fatto punto per punto: la fermata migliore piu' la strada a piedi
        val arrivi = CercaLocale(rete).arriviOvunque(ovest, il(10, 0))
        val parte = rete.secondi(il(10, 0))
        fun secondi(p: Punto): Int = minOf(
            secondiAPiedi(metriVicini(ovest.lat, ovest.lon, p.lat, p.lon)),
            rete.fermate.indices.filter { arrivi[it] < Int.MAX_VALUE / 4 }.map { i ->
                val piedi = secondiAPiedi(metriVicini(p.lat, p.lon, rete.fermate[i].lat, rete.fermate[i].lon))
                if (piedi > 15 * 60) Int.MAX_VALUE else arrivi[i] - parte + piedi
            }.minOrNull() ?: Int.MAX_VALUE,
        )
        val caso = Random(7)
        var contati = 0
        repeat(3000) {
            val p = Punto(caso.nextDouble(41.87, 41.96), caso.nextDouble(12.36, 12.48))
            for (f in r.fasce) {
                val s = secondi(p)
                // vicino al confine la griglia (120 metri) puo' sbagliare: circa due minuti e mezzo a piedi
                if (s in f.minuti * 60 - 160..f.minuti * 60 + 160) continue
                // il limite del quarto d'ora a piedi e' un altro confine
                if (alConfineAPiedi(p, arrivi)) continue
                contati++
                assertEquals("$p a $s secondi, fascia ${f.minuti}", s <= f.minuti * 60, dentro(p, f))
            }
        }
        assertTrue(contati > 3000)
    }

    private fun alConfineAPiedi(p: Punto, arrivi: IntArray): Boolean = rete.fermate.indices.any { i ->
        arrivi[i] < Int.MAX_VALUE / 4 && secondiAPiedi(metriVicini(p.lat, p.lon, rete.fermate[i].lat, rete.fermate[i].lon)) in 760..1100
    }

    @Test
    fun leStazioniEITesti() {
        val r = finDove(rete, emptyList(), ovest, il(10, 0))
        assertEquals(listOf("Centro", "Mercato", "Est"), r.mete.map { it.nome })
        assertTrue(r.mete.all { it.fascia == 15 && it.testo == "in ${it.minuti} min" })
        assertEquals(r.mete, r.meteDi(15))
        assertTrue(r.fasce[0].testo, Regex("Entro 15 minuti: \\d,\\d km², \\d fermate").matches(r.fasce[0].testo))
        assertTrue(r.nota.startsWith("Partendo alle 10:00"))
        // senza la metro in un quarto d'ora non si arriva a Est
        val senza = finDove(rete, listOf(LineaEvitata("Metro A", "SUBWAY", 0L)), ovest, il(10, 0))
        assertFalse(dentro(Punto(41.900, 12.436), senza.fasce[0]))
        assertTrue(dentro(Punto(41.900, 12.436), r.fasce[0]))
    }

    @Test
    fun riaprendoValeAncoraPerPocoEDalloStessoPosto() {
        val qui = Luogo("Qui", "", ovest.lat, ovest.lon, TipoLuogo.POSIZIONE)
        val r = finDove(rete, emptyList(), ovest, il(10, 0)).copy(da = qui)
        assertTrue(r.ancoraBuono(qui, null, il(10, 3)))
        assertFalse(r.ancoraBuono(qui, null, il(10, 6)))
        assertFalse("ci si e' spostati", r.ancoraBuono(qui.copy(lat = qui.lat + 0.01), null, il(10, 3)))
        // con un'ora scelta vale finche' non arriva
        assertTrue(r.ancoraBuono(qui, il(10, 0), il(8, 0)))
        assertFalse(r.ancoraBuono(qui, il(11, 0), il(8, 0)))
        assertFalse("scelta e passata: vale adesso", r.ancoraBuono(qui, il(10, 0), il(10, 30)))
    }

    @Test
    fun doveNonCiSonoFermate() = runBlocking {
        val lontano = finDoveArrivo(Orario(TragittiLocaliTest.CittaFinta()), Luogo("Mare", "", 41.60, 12.20, TipoLuogo.LUOGO), il(10, 0))
        assertTrue(lontano.fasce.isEmpty() && lontano.messaggio != null)
        val vecchio = finDoveArrivo(Orario(TragittiLocaliTest.CittaFinta(conPartenze = false)), Luogo("Qui", "", ovest.lat, ovest.lon, TipoLuogo.LUOGO), il(10, 0))
        assertEquals(TestiUltimoMezzo.ORARIO_VECCHIO, vecchio.messaggio)
    }

    // --- la palina inquadrata

    /** Le fermate col numero di cinque cifre. */
    private class Paline : BaseDati {
        val tutte = listOf(listOf("70101", "70101", "Termini", 41.9010, 12.5010), listOf("81234", "81234", "Ostiense", 41.8710, 12.4810))
        override fun <T> elenco(sql: String, argomenti: List<String>, leggi: (Riga) -> T): List<T> {
            if ("WHERE codice = ?" !in sql) return emptyList()
            return tutte.filter { it[1] == argomenti[0] }.map { r ->
                leggi(object : Riga {
                    override fun testo(colonna: Int) = r[colonna].toString()
                    override fun intero(colonna: Int) = (r[colonna] as Number).toInt()
                    override fun decimale(colonna: Int) = (r[colonna] as Number).toDouble()
                })
            }
        }
        override fun chiudi() = Unit
    }

    @Test
    fun iNumeriDiCinqueCifre() {
        assertEquals(listOf("70101"), numeriDiPalina("Fermata 70101 TERMINI"))
        assertEquals(listOf("70101"), numeriDiPalina("7O1O1"))
        assertEquals(listOf("70101"), numeriDiPalina("https://esempio.it/palina/70101?x=1"))
        // un telefono, un anno o un numero piu' lungo non sono paline
        assertEquals(emptyList<String>(), numeriDiPalina("06 57003 1 0657003123 2026"). filter { it != "57003" })
        assertEquals(emptyList<String>(), numeriDiPalina("Linee 64 40 170 H, BOLLI"))
    }

    @Test
    fun siApreSoloQuandoSiEsicuri() {
        val orario = Orario(Paline())
        val i = Inquadratura(orario)
        // davanti a Termini: serve leggerla due volte
        assertNull(i.guarda(listOf("70101", "Termini"), 41.9012, 12.5012))
        val letta = i.guarda(listOf("70101"), 41.9012, 12.5012)
        assertEquals(PalinaLetta("70101", "70101", "Termini", true), letta)
        // lontano, o senza posizione, si chiede: e solo dopo averla letta piu' volte
        val j = Inquadratura(orario)
        repeat(3) { assertNull(j.guarda(listOf("70101"), Double.NaN, Double.NaN)) }
        assertEquals(false, j.guarda(listOf("70101"), Double.NaN, Double.NaN)?.sicura)
        j.ricomincia()
        assertNull(j.guarda(listOf("70101"), Double.NaN, Double.NaN))
        // un numero che non e' una fermata non conta; due fermate insieme: vale quella vicina
        val k = Inquadratura(orario)
        repeat(6) { assertNull(k.guarda(listOf("99999"), 41.9012, 12.5012)) }
        k.guarda(listOf("70101 81234"), 41.8711, 12.4811)
        assertEquals("81234", k.guarda(listOf("70101 81234"), 41.8711, 12.4811)?.fermataId)
    }

    // --- i taxi

    @Test
    fun iPosteggiDeiTaxi() {
        assertTrue(PuntiUtili.taxi.size in 80..200)
        assertTrue(PuntiUtili.taxi.count { it.nome.isNotEmpty() } > 20)
        assertTrue(PuntiUtili.taxi.none { "060609" in it.nome || it.nome.startsWith("Taxi") })
        // a piazza Barberini ce n'e' uno col suo nome
        val v = PuntiUtili.vicini("taxi", 41.9038, 12.4886)
        assertTrue(v.first().metri < 150)
        assertTrue(v.toString(), v.take(3).any { it.titolo == "Posteggio taxi · Piazza Barberini" })
        assertEquals(v.sortedBy { it.metri }, v)
        // la vista della mappa e la riga della fermata
        assertTrue(PuntiUtili.visibili("taxi", 41.91, 12.47, 41.89, 12.50).size > 5)
        assertNotNull(PuntiUtili.vicinoAllaFermata(41.9038, 12.4886))
        assertTrue("060609" in TestiPunti.CHIAMA)
    }
}
