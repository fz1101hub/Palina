package it.palinaroma.dati

import it.palinaroma.ponte.TrattoViaggio
import it.palinaroma.ponte.Viaggio
import it.palinaroma.ponte.statoViaggio
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Gli errori trovati dalla rilettura indipendente della 0.40: ognuno con il caso che lo faceva vedere. */
class RiletturaTest {
    private var http: Http? = null

    @Before
    fun ricorda() {
        http = runCatching { Collegamento.http }.getOrNull()
    }

    @After
    fun rimetti() {
        http?.let { Collegamento.http = it }
    }

    private fun gennaio(giorno: Int, ore: Int = 10, minuti: Int = 0) = istanteARoma(2027, 1, giorno, ore, minuti)

    // --- le notizie: quando comincia una chiusura

    /** Annunciata martedi' 12 gennaio 2027. */
    private fun giorni(titolo: String, uscita: Long = gennaio(12)) = giorniAnnunciati(titolo, "", "https://x/y/", uscita / 1000)

    @Test
    fun laLetteraDellaMetroNonEUnaPreposizione() {
        val sabato = "2027-01-16" to "2027-01-16"
        assertEquals(sabato, giorni("Metro C, sabato stop tra Giardinetti e Pantano"))
        assertEquals(sabato, giorni("Metro A, sabato stop tra Termini e Anagnina"))
        assertEquals(sabato, giorni("Metro A e B, sabato 16 gennaio chiuse dalle 21"))
    }

    @Test
    fun iLavoriDelFineSettimanaComincianoDiSabato() {
        val duegiorni = "2027-01-16" to "2027-01-17"
        for (t in listOf(
            "Metro C, sabato 16 e domenica 17 gennaio stop", "Metro C, il 16 e 17 gennaio stop", "Metro A, sabato e domenica stop tra Termini e Anagnina",
            "Metro C, stop nel fine settimana tra Giardinetti e Pantano",
        )) assertEquals(t, duegiorni, giorni(t))
        assertEquals("2027-01-16" to "2027-01-16", giorni("Metro C, il 16 gennaio stop tra Giardinetti e Pantano"))
        assertEquals("2027-01-15" to "2027-01-17", giorni("Metro C, venerdì, sabato e domenica stop"))
        assertEquals("2027-01-15" to "2027-01-17", giorni("Metro C, 15, 16 e 17 gennaio stop"))
        assertEquals("2027-01-31" to "2027-02-01", giorni("Metro C, 31 e 1 febbraio stop"))
        assertNull(giorni("Metro C, 30 e 31 febbraio stop"))
        assertEquals("2027-01-16" to "2027-01-17", giorni("Metro B, stop tra Laurentina ed Eur Magliana sabato 16 e domenica 17"))
        assertEquals("2027-01-23" to "2027-01-24", giorni("Metro B, stop tra Laurentina ed Eur Magliana sabato 23 e domenica 24"))
        assertEquals("2027-01-23" to "2027-01-23", giorni("Metro B, sabato 23 chiusa dalle 21"))
        assertEquals("2027-01-17" to "2027-01-17", giorni("Metro B, domenica 24 ore di stop"))
        // uscita la domenica stessa: e' gia' in corso, non della settimana dopo
        assertNull(giorni("Metro C, sabato e domenica stop", gennaio(17)))
        // tutti i sabati, o tutti i fine settimana: non e' un giorno solo
        assertNull(giorni("Metropolitane, il venerdì e il sabato ultime corse all’1,30 di notte"))
        assertNull(giorni("Metro C, nei fine settimana corse ogni 12 minuti"))
        // letta a gennaio e' gia' cominciata (null: vale da subito), non e' del prossimo dicembre
        assertNull(giorni("Metro A, dal 20 dicembre al 10 gennaio chiusa stazione Spagna", gennaio(3)))
        assertEquals("2026-12-20" to "2027-01-10", giorni("Metro A, dal 20 dicembre al 10 gennaio chiusa stazione Spagna", istanteARoma(2026, 12, 15, 10, 0)))
    }

    @Test
    fun ilGiornoDellaRiaperturaNonELInizio() {
        for (t in listOf(
            "Metro A, chiusa stazione Spagna: riapre il 16 gennaio", "Metro A, stazione Spagna chiusa. Riapertura prevista il 20 gennaio", "Metro A, stazione Spagna chiusa: riapre sabato",
            "Metro B, stop tra Castro Pretorio e Rebibbia. Lavori completati il 30 gennaio", "Metro A, stazione Barberini chiusa, sarà riaperta domani",
        )) assertNull(t, giorni(t))
        assertEquals("2027-01-16" to "2027-01-16", giorni("Metro A, termina in anticipo il servizio sabato 16 gennaio"))
        // "Termini" e' una stazione, non una fine
        assertEquals("2027-01-16" to "2027-01-16", giorni("Metro A, stop a Termini sabato 16 gennaio"))
        assertEquals("2027-01-16" to "2027-01-16", giorni("Metro A, sabato 16 gennaio stop. Riapre il 18 gennaio"))
    }

    @Test
    fun chiusuraAnticipataELineaFerma() {
        assertEquals(StatoServizio.MODIFICATA, statiDellaNotizia("Metro C, chiusura anticipata alle 21, bus sostitutivi", "")["MEC"])
        assertEquals(StatoServizio.INTERROTTA, statiDellaNotizia("Metro A, bloccata la circolazione tra Termini e Anagnina", "")["MEA"])
        // bloccato e' l'ascensore, o il traffico
        for (t in listOf("Metro B, scala mobile bloccata a Colosseo", "Metro A, ascensore bloccato a Termini", "Metro A ascensore bloccato a Termini", "Tram 8, traffico bloccato in viale Trastevere: rallentamenti"))
            assertFalse(t, StatoServizio.INTERROTTA in statiDellaNotizia(t, "").values)
        assertEquals(StatoServizio.MODIFICATA, statiDellaNotizia("Metro C, chiusura anticipata alle 21", "")["MEC"])
        assertEquals(StatoServizio.INTERROTTA, statiDellaNotizia("Metro A ferma tra Termini e Anagnina", "")["MEA"])
        assertEquals(StatoServizio.INTERROTTA, statiDellaNotizia("Metro A, circolazione bloccata", "")["MEA"])
    }

    @Test
    fun ilGiornoDopoLaChiusuraEFinitaEAMezzanotteNonSuona() {
        val titolo = "Metro C, sabato stop tra Giardinetti e Pantano. Bus navetta"
        val uscita = gennaio(12) / 1000
        val n = NotiziaMobilita(5, uscita, uscita, titolo, "", "", false, statiDellaNotizia(titolo, ""), titolo, inizio = "2027-01-16", fine = "2027-01-16", bus = emptySet())
        fun notifiche(quando: Long) = notizieDaDire(listOf(n), setOf("MEC"), emptySet(), null, quando).notifiche
        assertTrue(notifiche(gennaio(16, 0, 10)).isEmpty())
        assertEquals(1, notifiche(gennaio(16, 7, 0)).size)
        assertEquals(1, schedeChiusure(listOf(n), setOf("MEC"), null, gennaio(16, 12)).size)
        // la notte la metro e' ancora quella di sabato
        assertEquals(1, schedeChiusure(listOf(n), setOf("MEC"), null, gennaio(17, 0, 30)).size)
        assertTrue(notifiche(gennaio(17, 9)).isEmpty())
        assertTrue(schedeChiusure(listOf(n), setOf("MEC"), null, gennaio(17, 9)).isEmpty())
    }

    private fun sciopero(id: Long, titolo: String, uscita: Long) = NotiziaMobilita(
        id, uscita / 1000, uscita / 1000, titolo, "", "https://x/$id/", false, statiDellaNotizia(titolo, ""), sciopero = giornoDelloSciopero(titolo, "", "https://x/$id/", uscita / 1000, uscita / 1000),
    )

    @Test
    fun loScioperoRevocatoNonSiAnnuncia() {
        val annuncio = sciopero(1, "Sabato 9 gennaio sciopero di 24 ore", gennaio(4))
        val revoca = sciopero(2, "Revocato lo sciopero di sabato 9 gennaio", gennaio(7))
        val sera = gennaio(8, 18) / 1000
        assertEquals("2027-01-09", revoca.sciopero)
        assertEquals(1, scioperiDalleNotizie(listOf(annuncio), sera).size)
        assertTrue(scioperiDalleNotizie(listOf(annuncio, revoca), sera).isEmpty())
        // rinviato: si toglie il giorno di prima, non quello nuovo
        assertTrue(scioperiDalleNotizie(listOf(annuncio, sciopero(4, "Rinviato al 20 gennaio lo sciopero del 9 gennaio", gennaio(7))), sera).none { it.id.endsWith("2027-01-09") })
        // un sindacato si ritira, un altro no
        assertEquals(1, scioperiDalleNotizie(listOf(annuncio, sciopero(5, "Sciopero del 9 gennaio revocato da Cisl e Uil, confermato da Usb", gennaio(7))), sera).size)
        // ne annunciano un altro dopo la revoca: vale quello
        assertEquals(1, scioperiDalleNotizie(listOf(annuncio, revoca, sciopero(3, "Sabato 9 gennaio sciopero di 4 ore", gennaio(8))), sera).size)
    }

    @Test
    fun senzaLeNotizieLaSettimanaNonETranquilla() {
        val dal = LocalDate(2027, 1, 11)
        fun conto(notizie: List<NotiziaMobilita>?) = componiSettimana(emptyList(), notizie, emptyList(), emptyList(), setOf("MEA"), null, dal, gennaio(10))
        assertEquals(TestiSettimana.NIENTE, conto(emptyList()).messaggio)
        assertEquals(TestiSettimana.SENZA_RETE, conto(null).messaggio)
        assertFalse(conto(null).letto)
    }

    @Test
    fun laDomenicaEcologicaRinviataSiSposta() {
        val adesso = gennaio(20)
        fun giorni(titolo: String, testo: String = "") =
            blocchiTraffico(listOf(NotiziaTraffico(titolo, testo, "https://x/y/", adesso - 86_400_000, adesso - 86_400_000)), adesso).map { it.giorno.toString() }
        val dopo = listOf("2027-02-21", "2027-03-21")
        assertEquals(listOf("2027-01-24") + dopo, blocchiTraffico(emptyList(), adesso).map { it.giorno.toString() })
        assertEquals(listOf("2027-01-31") + dopo, giorni("Domenica ecologica rinviata al 31 gennaio", "La domenica ecologica prevista per il 24 gennaio si terrà il 31 gennaio."))
        assertEquals(listOf("2027-01-31") + dopo, giorni("Domenica ecologica rinviata al 31 gennaio"))
        assertEquals(dopo, giorni("Annullata la domenica ecologica del 24 gennaio"))
        assertEquals(dopo, giorni("Domenica ecologica del 24 gennaio, sospesa per maltempo"))
        assertEquals(listOf("2027-01-31") + dopo, giorni("Domenica ecologica spostata dal 24 al 31 gennaio"))
        // un articolo su febbraio che ricorda il rinvio di gennaio non tocca febbraio
        assertTrue("2027-02-21" in giorni("Domenica ecologica, il 21 febbraio stop alle auto", "Dopo quella rinviata al 31 gennaio, torna la domenica ecologica."))
        // gli orari ufficiali della domenica nuova si leggono
        val conOrari = blocchiTraffico(listOf(NotiziaTraffico("Domenica ecologica rinviata al 31 gennaio", "Stop dalle 8.30 alle 12.30 e dalle 16.30 alle 19.30.", "https://x/y/", adesso - 86_400_000, adesso - 86_400_000)), adesso).first()
        assertTrue(conOrari.confermato)
        assertEquals(listOf(510 to 750, 990 to 1170), conOrari.fasce)
        // sospesa e' la ztl, non la domenica
        assertEquals(listOf("2027-01-24") + dopo, giorni("Domenica ecologica, il 24 gennaio stop alle auto. Sospesa la ztl", "dalle 7.30 alle 12.30 e dalle 16.30 alle 20.30"))
    }

    @Test
    fun laCampanellaRiaccesaVaAncheSullaB1() {
        val spenta = SceltaAvvisi().conCampanella("MEB", false)
        assertEquals(false, spenta.linee["MEB1"])
        val riaccesa = spenta.conCampanella("MEB", true)
        assertEquals(true, riaccesa.linee["MEB"])
        assertNull(riaccesa.linee["MEB1"])
    }

    // --- i tempi quando una fonte tace

    @Test
    fun senzaGliOrariNonSiDiceCheNonPassaNiente() {
        val f = Fermata("AP23", "AP23", "Cipro", 41.907, 12.447)
        assertEquals("Nessun passaggio nei prossimi 90 minuti.", schedaPreferita(null, f, null, emptyList(), emptySet(), 0L).messaggio)
        assertEquals(testoNienteAllaFermata(true), schedaPreferita(null, f, null, emptyList(), emptySet(), 0L, senzaOrario = true).messaggio)
        val muta = tabelloneFermata("AP23", ArriviFermate(mapOf("AP23" to emptyList()), 1L, senzaOrario = setOf("AP23")), 60_000L, setOf("MEA"), mapOf("MEA" to "Metro A"))
        assertEquals(testoNienteAllaFermata(true), muta.vuoto)
        assertTrue("non si sa se la linea fissata passa", muta.fissateSenzaPassaggi.isEmpty())
        val normale = tabelloneFermata("AP23", ArriviFermate(mapOf("AP23" to emptyList()), 1L), 60_000L, setOf("MEA"), mapOf("MEA" to "Metro A"))
        assertEquals(listOf("Metro A"), normale.fissateSenzaPassaggi)
    }

    private class ReteFinta(val risposta: (String) -> RispostaHttp) : Http {
        override suspend fun richiedi(url: String, intestazioni: Map<String, String>, attesa: Attesa, corpo: ByteArray?, tipoCorpo: String?): RispostaHttp = risposta(url)
    }

    @Test
    fun conTutteLeFontiGiuLAvvisoRestaEIlPromemoriaInvitaAToccare() = runBlocking {
        Collegamento.http = ReteFinta { throw java.net.UnknownHostException("x") }
        val orario = Orario(TragittiLocaliTest.CittaFinta())
        val fermata = orario.cercaFermate("").firstOrNull() ?: orario.fermateVicine(41.9, 12.5, 50_000.0).first().first
        val c = CaricatoreArrivi()
        val prima = c.aggiorna(orario, listOf(fermata), emptyList(), ArriviFermate())
        // il secondo giro, mezzo minuto dopo, non richiede niente: l'avviso non deve sparire
        val seconda = c.aggiorna(orario, listOf(fermata), emptyList(), prima)
        assertTrue(prima.errore && seconda.errore)
        val p = Promemoria(id = "p", tipo = "linea", tragittoId = "", fermataId = fermata.id, lineaId = "MEA", nomeLinea = "Metro A", capolinea = "", minuti = 480, giorni = setOf(1))
        val testo = notificaPromemoria(p, orario, emptyMap(), emptyList(), null).testo
        assertFalse(testo, "non passa" in testo)
    }

    @Test
    fun unaLetturaVecchiaNonETempoReale() {
        val fonti = FontiFermata(listOf(PartenzaTransitous("c", "MEA", "Metro A", 0, "Anagnina", 1_000L, 900L, true, false, "AP23")), null).soloOrario()
        assertEquals(900L, fonti.partenze!!.single().orario)
        assertFalse(fonti.partenze!!.single().tempoReale)
    }

    @Test
    fun ilTrenoMoltoInRitardoResta() {
        val parte = istanteARoma(2026, 12, 30, 7, 48)
        val t = MioTreno("t", "F:RL_ACILIA", "Acilia", "F:ROMALIDO", "Metromare", 1, "Porta San Paolo", 7 * 60 + 48, setOf(1, 2, 3, 4, 5))
        val n = notiziaTreno(t, parte, null, null, PassaggioLinea("F:ROMALIDO", null, 1, "", Passaggio(parte / 1000 + 40 * 60, "astral:x", true, ritardo = 40 * 60)))
        val viste = conNotizia(listOf(t), emptyList(), n, parte - 5 * 60_000)
        // alle 8:09 il treno delle 7:48 deve ancora passare (alle 8:28)
        assertEquals(parte, prossimeVociTreno(listOf(t), viste, parte + 21 * 60_000).first().parte)
        assertTrue(prossimeVociTreno(listOf(t), viste, parte + 45 * 60_000).first().parte > parte)
    }

    @Test
    fun aCapodannoLOrologioNonDiceCheLaMetroEChiusa() {
        // senza l'orario del giorno meglio tacere
        for (quando in listOf(istanteARoma(2026, 12, 31, 23, 45), gennaio(1, 1), istanteARoma(2026, 12, 24, 23, 0))) assertNull(avvisoNotte(quando))
        assertNotNull(avvisoNotte(istanteARoma(2026, 12, 29, 23, 45)))
    }

    // --- il viaggio

    @Test
    fun perUnaFermataSolaNonSiScendePrimaDiSalire() {
        val parte = gennaio(12, 14)
        fun l(nome: String) = Luogo(nome, "", 41.9, 12.5, TipoLuogo.FERMATA)
        fun tratto(piedi: Boolean, da: String, a: String, dalle: Long, alle: Long) =
            TrattoViaggio(piedi, if (piedi) "" else "Metro A", "", "Battistini", 0, "c", "", "", l(da), l(a), "", "", dalle, alle, false, 60, 0, emptyList(), emptyList())
        val v = Viaggio(l("Casa"), listOf(tratto(true, "Qui", "Barberini", parte - 300_000, parte), tratto(false, "Barberini", "Spagna", parte, parte + 60_000), tratto(true, "Spagna", "Casa", parte + 60_000, parte + 300_000)), iniziato = parte - 600_000, uscito = parte - 300_000)
        val scendi = statoViaggio(v, parte - 120_000)!!.futuri.filter { "Spagna" in it.titolo + it.testo && "cendi" in it.titolo }
        assertTrue(scendi.toString(), scendi.isNotEmpty() && scendi.all { it.alleMs > parte })
    }

    @Test
    fun ilBigliettoSettimanaleContaIGiorni() {
        val b = BigliettoTimbrato("CIS", gennaio(11, 10))
        assertEquals("7 giorni", cartaBiglietto(b, gennaio(11, 10))!!.resta)
        assertEquals("6 giorni", cartaBiglietto(b, gennaio(12, 0, 5))!!.resta)
    }
}
