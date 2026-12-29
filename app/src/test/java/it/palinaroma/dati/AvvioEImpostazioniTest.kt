package it.palinaroma.dati

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Il primo avvio, le novita', le Impostazioni con la ricerca e lo storico degli avvisi. */
class AvvioEImpostazioniTest {
    private val ora = 3600_000L
    private val adesso = istanteARoma(2026, 12, 28, 21, 0)

    @Test
    fun cosaMostrareAllAvvio() {
        // appena installata: i tre passi; aggiornata dalla 0.33, che non ricordava niente: le novita'
        assertEquals(AllAvvio.PRIMO_AVVIO, allAvvio(0, 41, nuova = true, conDati = false))
        assertEquals(AllAvvio.NOVITA, allAvvio(0, 41, nuova = false, conDati = false))
        // un telefono nuovo con i dati rimessi da una copia: non e' la prima volta
        assertEquals(AllAvvio.NOVITA, allAvvio(0, 41, nuova = true, conDati = true))
        assertEquals(AllAvvio.NIENTE, allAvvio(41, 41, nuova = false, conDati = true))
        // una versione senza novita' da raccontare
        assertEquals(AllAvvio.NIENTE, allAvvio(41, 42, nuova = false, conDati = true))
        assertTrue(novitaDopo(40).all { it.versione == 41 } && novitaDopo(40).size == 6 && novitaDopo(39).size == 13)
        val tutte = novitaDopo(0)
        assertEquals(tutte, novitaRecenti(tutte) + novitaPrecedenti(tutte))
        assertEquals(tutte.map { it.versione }.sortedDescending(), tutte.map { it.versione })
        assertEquals(tutte.size, tutte.map { it.titolo }.distinct().size)
    }

    @Test
    fun leNovitaAprinoVociCheEsistono() {
        val ancore = SezioniImpostazioni.voci(iphone = true).map { it.sezione + ":" + it.ancora }.toSet()
        for (n in novita()) {
            val parti = n.prova.split(':')
            if (parti[0] == "impostazioni" && parti.size == 3) assertTrue(n.prova, parti[1] + ":" + parti[2] in ancore)
        }
    }

    @Test
    fun iTragittiDelPrimoAvvio() {
        val casa = Luogo("Via Candia 10", "", 41.907, 12.451, TipoLuogo.INDIRIZZO)
        val lavoro = Luogo("Viale Europa", "", 41.831, 12.467, TipoLuogo.INDIRIZZO)
        // l'ultimo salvato finisce in cima: l'andata, quella del buongiorno
        var elenco = emptyList<TragittoSalvato>()
        for (t in tragittiIniziali(casa, lavoro)) elenco = aggiungiTragittoSalvato(elenco, t.da, t.a, t.nome, idTragittoSalvato(t.da, t.a))
        assertEquals(listOf("Casa → Lavoro", "Lavoro → Casa"), elenco.map { it.nome })
        assertEquals(TipoLuogo.POSIZIONE, tragittiIniziali(casa, null).single().da.tipo)
        assertTrue(tragittiIniziali(null, null).isEmpty())
        assertFalse(notificheIniziali(conCasa = false).any { it.codice == "ultimo-mezzo" })
        assertEquals(3, notificheIniziali(conCasa = true).size)
    }

    @Test
    fun siTrovaTuttoCercando() {
        fun cerca(t: String) = SezioniImpostazioni.cerca(t, iphone = false).map { it.titolo }
        assertEquals("Scioperi", cerca("sciopero").first())
        assertEquals("Scioperi", cerca("sciop").first())
        assertTrue("L'ultimo mezzo per casa" in cerca("casa"))
        assertTrue("Guida a voce" in cerca("cuffie"))
        assertTrue("Aspetto" in cerca("tema scuro"))
        assertEquals(listOf("Lingua"), cerca("deutsch"))
        assertTrue(cerca("zzz").isEmpty() && cerca("  ").isEmpty())
        // la voce che c'e' solo sull'iPhone
        assertTrue(SezioniImpostazioni.cerca("schermo spento", iphone = true).isNotEmpty() && cerca("schermo spento").isEmpty())
        // ogni voce sta in una sezione che esiste, o apre qualcosa
        val sezioni = SezioniImpostazioni.tutte().map { it.codice }
        for (v in SezioniImpostazioni.voci(true)) assertTrue(v.titolo, v.sezione in sezioni && (v.ancora.isNotEmpty() || v.apri.isNotEmpty()))
    }

    // --- lo storico

    private fun avviso(id: String, quando: Long, titolo: String = "Metro A ferma", testo: String = "Tra Termini e Anagnina") = AvvisoRicevuto(id, quando, titolo, testo, "stato")

    @Test
    fun loStoricoTieneDueSettimane() {
        var s = emptyList<AvvisoRicevuto>()
        s = StoricoAvvisi.con(s, avviso("a", adesso - 15 * 24 * ora), adesso)
        assertTrue(s.isEmpty())
        s = StoricoAvvisi.con(s, avviso("a", adesso - 26 * ora), adesso)
        s = StoricoAvvisi.con(s, avviso("a", adesso - 5 * ora, "La Metro A riprende"), adesso)
        s = StoricoAvvisi.con(s, avviso("b", adesso - ora, "Domani sciopero"), adesso)
        assertEquals(listOf("b", "a", "a"), s.map { it.id })
        assertEquals(s, StoricoAvvisi.leggi(StoricoAvvisi.scrivi(s)))
        assertEquals(emptyList<AvvisoRicevuto>(), StoricoAvvisi.leggi("non json"))
        val v = vistaStorico(s, adesso)
        assertEquals(listOf("Oggi", "Ieri"), v.map { it.titolo })
        assertEquals(listOf("20:00", "16:00"), v[0].voci.map { it.ora })
        assertEquals("Oggi, 20:00. Domani sciopero. Tra Termini e Anagnina", v[0].voci[0].perVoce)
        assertEquals("Venerdì 25 dicembre", vistaStorico(listOf(avviso("c", istanteARoma(2026, 12, 25, 9, 0))), adesso).single().titolo)
        // la stessa cosa ridetta poco dopo e' una sola; il giorno dopo no
        assertEquals(3, StoricoAvvisi.con(s, avviso("b", adesso - ora / 2, "Domani sciopero"), adesso).size)
        assertEquals(4, StoricoAvvisi.con(s, avviso("b", adesso, "Domani niente sciopero"), adesso).size)
    }

    @Test
    fun quelleProgrammateSiVedonoQuandoArrivano() {
        // l'iPhone le programma prima: riprogrammarle non le raddoppia, toglierle le toglie
        var s = StoricoAvvisi.con(emptyList(), avviso("p", adesso + 10 * ora), adesso)
        s = StoricoAvvisi.con(s, avviso("p", adesso + 11 * ora), adesso)
        assertEquals(1, s.size)
        assertTrue(vistaStorico(s, adesso).isEmpty())
        assertEquals("Domani si vede", 1, vistaStorico(s, adesso + 12 * ora).size)
        assertTrue(StoricoAvvisi.senzaProgrammate(s, listOf("p"), adesso).isEmpty())
        // gia' arrivata: resta
        assertEquals(1, StoricoAvvisi.senzaProgrammate(s, listOf("p"), adesso + 12 * ora).size)
        assertTrue(StoricoAvvisi.soloArrivate(s, adesso).isEmpty())
    }
}
