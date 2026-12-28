package it.palinaroma.dati

import it.palinaroma.ponte.ArrivoCondiviso
import it.palinaroma.ponte.ArrivoDalVivo
import it.palinaroma.ponte.Cifrario
import it.palinaroma.ponte.FraseGuida
import it.palinaroma.ponte.Guida
import it.palinaroma.ponte.PuntoVivo
import it.palinaroma.ponte.Seguimento
import it.palinaroma.ponte.TestiArrivo
import it.palinaroma.ponte.fraseSeguito
import it.palinaroma.ponte.fraseViaggio
import it.palinaroma.ponte.messaggioArrivo
import it.palinaroma.ponte.parlaAdesso
import it.palinaroma.ponte.statoViaggio
import it.palinaroma.ponte.viaggioDaTragitto
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** La guida a voce e l'arrivo dal vivo. */
class GuidaEArrivoTest {
    private val minuto = 60_000L
    private val t0 = istanteARoma(2026, 12, 22, 14, 0)

    private fun tappa(nome: String, id: String? = null, ora: Long? = null) = Tappa(nome, 41.9, 12.5, id, null, null, ora, ora)
    private fun tratto(modo: String, linea: String, verso: String, da: Tappa, a: Tappa, parte: Long, minuti: Int, in1: List<Tappa> = emptyList(), corsa: String = "") = Tratto(
        modo, parte, parte + minuti * minuto, parte, parte + minuti * minuto, true, minuti * 60, if (modo == "WALK") minuti * 70.0 else null, da, a, linea, verso, null, "",
        in1, emptyList(), emptyList(), false, emptyList(), corsaId = corsa, lineaId = linea,
    )

    // 14:21 a piedi 4 minuti, 14:27 il 30 fino a Termini (14:39), 3 a piedi, 14:45 Metro A fino a Cipro (14:57), 5 a piedi
    private val v = viaggioDaTragitto(
        listOf(
            tratto("WALK", "", "", tappa("Qui"), tappa("P.za Venezia"), t0 + 21 * minuto, 4),
            tratto("BUS", "30", "Clodio", tappa("P.za Venezia"), tappa("Termini"), t0 + 27 * minuto, 12, listOf(tappa("Corso", "1", t0 + 31 * minuto), tappa("Nazionale", "2", t0 + 37 * minuto)), "c30"),
            tratto("WALK", "", "", tappa("Termini"), tappa("Termini MA"), t0 + 39 * minuto, 3),
            tratto("SUBWAY", "Metro A", "Battistini", tappa("Termini MA"), tappa("Cipro"), t0 + 45 * minuto, 12, corsa = "cMA"),
            tratto("WALK", "", "", tappa("Cipro"), tappa("Casa"), t0 + 57 * minuto, 5),
        ).let { Tragitto(it.first().partenza, it.last().arrivo, 41 * 60, 1, it) },
        Luogo("Casa", "", 41.91, 12.44, TipoLuogo.INDIRIZZO), t0,
    )

    private fun frase(minuti: Double) = fraseViaggio(v, t0 + (minuti * minuto).toLong())

    @Test
    fun leFrasiDelViaggio() {
        assertNull(frase(10.0))
        assertEquals("Esci adesso. A piedi fino a Piazza Venezia servono 4 minuti. 30 passa alle 14:27.", frase(22.1)?.testo)
        // sul marciapiede: prima niente, poi quando sta arrivando
        assertNull(frase(25.5)?.takeIf { it.chiave.startsWith("arriva") })
        assertEquals("30 in arrivo, verso Clodio. Scendi a Termini.", frase(26.5)?.testo)
        assertEquals("Scendi a Termini, tra 3 fermate, alle 14:39.", frase(28.0)?.testo)
        assertEquals("Scendi alla prossima: Termini. Poi Metro A alle 14:45, verso Battistini.", frase(37.5)?.testo)
        assertEquals("Vai a Termini MA. Metro A passa tra 5 minuti, verso Battistini.", frase(39.6)?.testo)
        assertEquals("Scendi alla prossima: Cipro. Poi 5 minuti a piedi.", frase(56.0)?.testo)
        assertEquals("Adesso a piedi fino a Casa: 5 minuti.", frase(57.2)?.testo)
        assertEquals("Sei arrivato: Casa.", frase(62.5)?.testo)
        // il percorso nuovo prima di tutto
        assertEquals("Nuovo percorso: 64, Metro B.", fraseViaggio(v.copy(ricalcolato = t0 + 28 * minuto, nota = "Nuovo percorso: 64 → Metro B."), t0 + 28 * minuto + 1000)?.testo)
    }

    @Test
    fun ogniFraseUnaVoltaSola() {
        val g = Guida()
        val dette = ArrayList<String>()
        for (s in 0..65 * 60 step 5) {
            val adesso = t0 + s * 1000L
            g.daDire(fraseViaggio(v, adesso), adesso)?.let { dette += it }
        }
        assertEquals(9, dette.size)
        assertEquals(dette.size, dette.distinct().size)
        // le cuffie messe a meta' tratto: quello di dieci minuti fa non si dice piu'
        assertNull(Guida().daDire(FraseGuida("bordo", t0, "Scendi a Termini"), t0 + 10 * minuto))
        assertEquals("Scendi a Termini", Guida().daDire(FraseGuida("bordo", t0, "Scendi a Termini"), t0 + 10_000))
    }

    @Test
    fun quandoParla() {
        assertTrue(parlaAdesso("", cuffie = true) && !parlaAdesso("", cuffie = false))
        assertTrue(parlaAdesso("sempre", cuffie = false))
        assertFalse(parlaAdesso("spenta", cuffie = true))
        val s = Seguimento("70101", "P.za Venezia", "64|x", "64", "64", "Termini", 0, t0 / 1000 + 300, true, t0, t0, anticipo = 120, corsaId = "c64")
        assertNull(fraseSeguito(s, t0))
        val f = fraseSeguito(s, t0 + 185_000)
        assertEquals("arrivo-c64", f?.chiave)
        assertTrue(f?.testo.orEmpty(), "Piazza Venezia" in f?.testo.orEmpty())
        assertNull(fraseSeguito(s.copy(uscito = true), t0 + 185_000))
    }

    // --- l'arrivo dal vivo

    private class Server : Http {
        val richieste = ArrayList<Triple<String, String, String>>()
        var ponte: String? = "https://palina-ponte.esempio.workers.dev"
        var stato = 200
        override suspend fun richiedi(url: String, intestazioni: Map<String, String>, attesa: Attesa, corpo: ByteArray?, tipoCorpo: String?): RispostaHttp {
            richieste += Triple(url, intestazioni["X-Palina-Scrivi"].orEmpty(), corpo?.decodeToString().orEmpty())
            val testo = when {
                url.endsWith("ponte.json") -> ponte?.let { """{"ponte":"$it"}""" } ?: return RispostaHttp(404, ByteArray(0), emptyMap())
                url.endsWith("/arrivo") -> """{"id":"abc","scrivi":"segreto"}"""
                else -> "{}"
            }
            return RispostaHttp(if (url.endsWith("ponte.json") || url.endsWith("/arrivo")) 200 else stato, testo.encodeToByteArray(), emptyMap())
        }
    }

    /** Non cifra: qui si guarda cosa si manda. */
    private object InChiaro : Cifrario {
        override fun chiaveNuova() = "CHIAVE"
        override fun cifra(testo: String, chiave: String) = "$chiave|$testo"
    }

    private val diPrima: Http? = runCatching { Collegamento.http }.getOrNull()

    @After
    fun rimetti() {
        diPrima?.let { Collegamento.http = it }
    }

    @Test
    fun ilLinkELeCoseCheSiMandano() = runBlocking {
        val server = Server()
        Collegamento.http = server
        val s = statoViaggio(v, t0 + 30 * minuto)!!
        val dove = PuntoVivo(41.901234567, 12.49, 25.4, t0 + 30 * minuto)
        val c = ArrivoDalVivo.comincia(InChiaro, s, dove).condiviso!!
        assertEquals("https://palina-ponte.esempio.workers.dev/arrivo/abc#CHIAVE", c.link)
        // la chiave non va mai al server, e nemmeno il nome di chi viaggia
        assertTrue(server.richieste.none { "CHIAVE" in it.first })
        val mandato = server.richieste.last()
        assertEquals("https://palina-ponte.esempio.workers.dev/arrivo/abc", mandato.first)
        assertEquals("segreto", mandato.second)
        val dati = Json.leggi(Json.leggi(mandato.third).comeOggetto().testo("dati")!!.substringAfter("|")).comeOggetto()
        assertEquals("Casa", dati.testo("nome"))
        assertEquals("15:02", dati.testo("arrivo"))
        assertEquals(41.90123, dati.numero("lat")!!, 1e-9)
        assertEquals("Scendi a Termini", dati.testo("titolo"))
        // subito dopo, senza novita', non si manda di nuovo
        val prima = server.richieste.size
        assertTrue(ArrivoDalVivo.aggiorna(InChiaro, c, s, dove))
        assertEquals(prima, server.richieste.size)
        assertTrue(c.link in messaggioArrivo(s, c))
        assertEquals(c, ArrivoDalVivo.leggi(ArrivoDalVivo.scrivi(c)))
        assertNull(ArrivoDalVivo.leggi(""))
        ArrivoDalVivo.finisci(InChiaro, c, "Casa", arrivato = true)
        val fine = server.richieste.last()
        assertTrue(fine.first.endsWith("/arrivo/abc/fine"))
        assertTrue("\\\"fine\\\":true" in fine.third && "lat" !in fine.third)
    }

    @Test
    fun ilServerSpentoODimenticato() = runBlocking {
        val server = Server()
        Collegamento.http = server
        val s = statoViaggio(v, t0 + 50 * minuto)!!
        // cancellato dal server (troppo vecchio): si smette
        server.stato = 410
        assertFalse(ArrivoDalVivo.aggiorna(InChiaro, ArrivoCondiviso("https://x.workers.dev", "z", "s", "k", 0L), s, null))
        assertTrue(TestiArrivo.NON_PRONTO.isNotEmpty())
    }
}
