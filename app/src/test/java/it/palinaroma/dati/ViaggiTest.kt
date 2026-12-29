package it.palinaroma.dati

import it.palinaroma.ponte.AvvisoOra
import it.palinaroma.ponte.CodificaPolso
import it.palinaroma.ponte.MomentoViaggio
import it.palinaroma.ponte.SpedizionePolso
import it.palinaroma.ponte.SvegliaDiscesa
import it.palinaroma.ponte.TempiTratto
import it.palinaroma.ponte.arrivoPrevisto
import it.palinaroma.ponte.avvisiViaggio
import it.palinaroma.ponte.avvisiViaggioAdesso
import it.palinaroma.ponte.coincidenzaPersa
import it.palinaroma.ponte.conPercorso
import it.palinaroma.ponte.conTempi
import it.palinaroma.ponte.dubbioViaggio
import it.palinaroma.ponte.esci
import it.palinaroma.ponte.mezzoDaPerdere
import it.palinaroma.ponte.momento
import it.palinaroma.ponte.statoViaggio
import it.palinaroma.ponte.sveglieViaggio
import it.palinaroma.ponte.tempiDaRoma
import it.palinaroma.ponte.tempiDaTransitous
import it.palinaroma.ponte.testoJson
import it.palinaroma.ponte.viaggioDaJson
import it.palinaroma.ponte.viaggioDaTragitto
import it.palinaroma.ponte.viaggioPossibile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Le funzioni della 0.36: viaggio guidato, abbonamento, mappa dal vivo, auto piu' metro, volo, dove ci vediamo, modalita' semplice. */
class ViaggiTest {
    private fun il(giorno: Int, ora: Int, minuto: Int) = istanteARoma(2026, 12, giorno, ora, minuto)
    private val minuto = 60_000L

    private fun tappa(nome: String, lat: Double, lon: Double, id: String? = null, ora: Long? = null) = Tappa(nome, lat, lon, id, null, null, ora, ora)

    private fun tratto(
        modo: String, linea: String, da: Tappa, a: Tappa, parte: Long, minuti: Int, in1: List<Tappa> = emptyList(), corsa: String = "", metri: Double? = null, vero: Boolean = false,
    ) = Tratto(
        modo, parte, parte + minuti * minuto, parte, parte + minuti * minuto, vero, minuti * 60, metri, da, a, linea, if (modo == "WALK") "" else "Capolinea", null, "",
        in1, emptyList(), emptyList(), false, emptyList(), corsaId = corsa, lineaId = if (modo == "WALK") "" else "it-Lazio-Rome_$linea",
    )

    private fun tragitto(vararg t: Tratto) =
        Tragitto(t.first().partenza, t.last().arrivo, ((t.last().arrivo - t.first().partenza) / 1000).toInt(), t.count { !it.aPiedi } - 1, t.toList())

    private val casa = Luogo("Casa", "", 41.9100, 12.4400, TipoLuogo.INDIRIZZO)

    // 14:21 a piedi 4 minuti, 14:27 il 30 da Plebiscito a Termini (14:39), 3 minuti a piedi, 14:45 Metro A fino a Cipro (14:57), 5 a piedi
    private val t0 = il(22, 14, 0)
    private val plebiscito = tappa("Plebiscito", 41.8960, 12.4810, "it-Lazio-Rome_100")
    private val termini = tappa("Termini", 41.9010, 12.5010, "it-Lazio-Rome_200")
    private val metroTermini = tappa("Termini MA", 41.9005, 12.5020, "it-Lazio-Rome_300")
    private val cipro = tappa("Cipro", 41.9070, 12.4470, "it-Lazio-Rome_400")
    private val giro = tragitto(
        tratto("WALK", "", tappa("Qui", 41.8950, 12.4800), plebiscito, t0 + 21 * minuto, 4, metri = 300.0),
        tratto(
            "BUS", "30", plebiscito, termini, t0 + 27 * minuto, 12,
            listOf(tappa("Corso", 41.898, 12.485, "it-Lazio-Rome_110", t0 + 31 * minuto), tappa("Nazionale", 41.900, 12.495, "it-Lazio-Rome_120", t0 + 37 * minuto)),
            corsa = "20261222_14:00_it-Lazio-Rome_C30",
        ),
        tratto("WALK", "", termini, metroTermini, t0 + 39 * minuto, 3, metri = 200.0),
        tratto("SUBWAY", "Metro A", metroTermini, cipro, t0 + 45 * minuto, 12, corsa = "20261222_14:30_it-Lazio-Rome_CMA"),
        tratto("WALK", "", cipro, tappa("Casa", 41.9100, 12.4400), t0 + 57 * minuto, 5, metri = 400.0),
    )
    private val v = viaggioDaTragitto(giro, casa, t0)

    @Test
    fun ilViaggioPassoPerPasso() {
        // un minuto di margine per uscire
        assertEquals(t0 + 22 * minuto, v.esci())
        assertEquals(t0 + 62 * minuto, v.arrivoPrevisto())
        fun fase(minuti: Double) = v.momento(t0 + (minuti * minuto).toLong())
        assertEquals(MomentoViaggio("attesa", 0, 1), fase(5.0))
        assertEquals(MomentoViaggio("esci", 0, 1), fase(22.2))
        assertEquals(MomentoViaggio("cammina", 0, 1), fase(24.0))
        assertEquals(MomentoViaggio("aspetta", 1, 1), fase(26.5))
        assertEquals(MomentoViaggio("aspetta", 1, 1), fase(27.5))
        assertEquals(MomentoViaggio("bordo", 1, 1), fase(29.0))
        // la fermata prima (Nazionale) e' alle 14:37
        assertEquals(MomentoViaggio("scendi", 1, 1), fase(37.1))
        assertEquals(MomentoViaggio("cambio", 2, 3), fase(40.0))
        assertEquals(MomentoViaggio("aspetta", 3, 3), fase(43.0))
        assertEquals(MomentoViaggio("bordo", 3, 3), fase(50.0))
        assertEquals(MomentoViaggio("finale", 4, -1), fase(58.0))
        assertEquals(MomentoViaggio("arrivato", 4, -1), fase(63.0))
        assertNull(fase(70.0))
        // "Sto uscendo" prima dell'ora: si cammina subito
        assertEquals("cammina", v.copy(uscito = t0 + 10 * minuto).momento(t0 + 12 * minuto)!!.fase)
        assertTrue(viaggioPossibile(giro, t0))
        assertFalse(viaggioPossibile(giro, t0 - 24 * 60 * minuto))
    }

    @Test
    fun cosaSiLegge() {
        fun stato(minuti: Int) = statoViaggio(v, t0 + minuti * minuto)!!
        val attesa = stato(5)
        assertEquals("Esci alle 14:22", attesa.titoloScheda)
        assertEquals("30 passa a Plebiscito alle 14:27. Scendi a Termini, poi Metro A alle 14:45.", attesa.testoScheda)
        assertTrue(attesa.mostraUscito && !attesa.mostraSuccessivo && attesa.mostraFine)
        assertEquals(t0 + 22 * minuto, attesa.contoMs)
        assertEquals("30 tra 1 minuto", stato(26).titoloScheda)
        val bordo = stato(29)
        assertEquals("Scendi a Termini", bordo.titoloScheda)
        assertEquals("tra 3 fermate, alle 14:39 · poi Metro A alle 14:45", bordo.testoScheda)
        assertEquals("Scendi alla prossima", stato(38).titoloScheda)
        assertEquals("Cambia: Metro A tra 5 minuti", stato(40).titoloScheda)
        assertEquals("A piedi fino a Casa", stato(58).titoloScheda)
        assertEquals("Sei arrivato", stato(63).titoloScheda)
        assertEquals("L'ho perso", bordo.testoSuccessivo)
        val passi = bordo.viaggio!!.passi
        assertEquals(listOf("piedi", "mezzo", "piedi", "mezzo", "piedi", "arrivo"), passi.map { it.tipo })
        assertEquals(listOf("fatto", "adesso", "dopo", "dopo", "dopo", "dopo"), passi.map { it.stato })
        assertEquals("Verso Casa", bordo.viaggio!!.titolo)
        // la linea sta nel bollino; le fermate arrivano fino a quella dove si scende
        assertTrue(passi[1].titolo.startsWith("verso ") && passi[1].linea == "30" && "30" in passi[1].perVoce)
        assertTrue(passi[1].righe.last().startsWith("Termini · "))
        assertEquals("Arrivi alle 15:02", bordo.viaggio!!.arrivi)
        assertEquals("adesso", stato(63).viaggio!!.passi.last().stato)
    }

    @Test
    fun gliAvvisiArrivanoUnaVoltaSola() {
        val tutti = avvisiViaggio(v)
        assertEquals(listOf("Esci ora", "Scendi alla prossima", "Scendi alla prossima"), tutti.map { it.titolo })
        assertEquals(listOf(t0 + 22 * minuto, t0 + 37 * minuto, t0 + 57 * minuto - 90_000), tutti.map { it.alleMs })
        assertEquals("Termini · poi Metro A alle 14:45 · verso Capolinea", tutti[1].testo)
        assertEquals("Cipro · poi a piedi 5 min", tutti[2].testo)
        assertTrue(avvisiViaggioAdesso(v, t0 + 21 * minuto).isEmpty())
        assertEquals(listOf("esci"), avvisiViaggioAdesso(v, t0 + 22 * minuto).map { it.id })
        assertTrue(avvisiViaggioAdesso(v.copy(detti = setOf("esci")), t0 + 22 * minuto).isEmpty())
        // riaperto dopo mezz'ora non recita gli avvisi vecchi
        assertTrue(avvisiViaggioAdesso(v, t0 + 45 * minuto).isEmpty())
        assertTrue(statoViaggio(v, t0 + 30 * minuto)!!.futuri.map { it.titolo }.all { it == "Scendi alla prossima" })
    }

    @Test
    fun iTempiVeriSpostanoTutto() {
        fun f(id: String, minuti: Int) = FermataRT(id, (t0 + minuti * minuto) / 1000, false)
        val corsa = CorsaRT("C30", "30", 0, false, "", listOf(f("90", 25), f("100", 32), f("110", 36), f("120", 42), f("200", 44)))
        val tempi = tempiDaRoma(v.tratti[1], listOf(corsa))!!
        val tardi = v.conTempi(mapOf(1 to tempi))
        assertEquals(t0 + 32 * minuto, tardi.tratti[1].partenza)
        assertEquals(t0 + 27 * minuto, tardi.esci())
        assertEquals(t0 + 42 * minuto, tardi.tratti[1].fermate.last().ora)
        assertTrue(tardi.tratti[1].tempoReale)
        // si scende alle 14:44, tre minuti a piedi: la metro delle 14:45 e' persa
        assertEquals(3, tardi.coincidenzaPersa(t0 + 35 * minuto))
        assertNull(v.coincidenzaPersa(t0 + 35 * minuto))
        // anche la metro in ritardo: si fa in tempo
        assertNull(tardi.conTempi(mapOf(3 to TempiTratto(t0 + 48 * minuto, t0 + 60 * minuto, emptyMap(), true))).coincidenzaPersa(t0 + 35 * minuto))
        // le fermate passate non ci sono piu' nel feed: resta l'arrivo
        val inViaggio = tempiDaRoma(v.tratti[1], listOf(corsa.copy(fermate = corsa.fermate.takeLast(2))))!!
        assertNull(inViaggio.partenza)
        assertEquals(t0 + 44 * minuto, inViaggio.arrivo)
        assertTrue(tempiDaRoma(v.tratti[1], listOf(corsa.copy(cancellata = true)))!!.saltato)
        assertNull(tempiDaRoma(v.tratti[1], emptyList()))
        // da Transitous, con la corsa intera
        val intera = tratto("BUS", "30", tappa("Capo", 41.88, 12.47, "x", t0), tappa("Fine", 41.95, 12.55, "y", t0 + 90 * minuto), t0, 90, listOf(plebiscito.copy(orario = t0 + 30 * minuto), termini.copy(orario = t0 + 41 * minuto)), vero = true)
        assertEquals(t0 + 41 * minuto, tempiDaTransitous(v.tratti[1], intera)!!.arrivo)
    }

    @Test
    fun percorsoNuovo() {
        val altro = tragitto(tratto("BUS", "70", termini, tappa("Prati", 41.909, 12.462, "it-Lazio-Rome_500"), t0 + 50 * minuto, 15), tratto("WALK", "", tappa("Prati", 41.909, 12.462), tappa("Casa", 41.91, 12.44), t0 + 65 * minuto, 10))
        // sul mezzo prima: si tiene quello e si cambia il resto
        val nuovo = v.conPercorso(altro, 3, false, t0 + 44 * minuto, t0 + 35 * minuto)
        assertEquals(listOf("", "30", "70", ""), nuovo.tratti.map { it.linea })
        assertEquals("Perdi la Metro A delle 14:45", nuovo.daDire!!.titolo)
        assertEquals("Nuovo percorso: 70. Arrivi alle 15:15.", nuovo.daDire!!.testo)
        assertEquals("bordo", nuovo.momento(t0 + 35 * minuto)!!.fase)
        // "L'ho perso" alla fermata: si riparte da li'
        assertEquals(1, v.mezzoDaPerdere(t0 + 28 * minuto))
        assertEquals(1, v.mezzoDaPerdere(t0 + 30 * minuto))
        assertNull(v.mezzoDaPerdere(t0 + 5 * minuto))
        assertNull(v.mezzoDaPerdere(t0 + 36 * minuto))
        val dopo = v.conPercorso(altro, 1, true, t0 + 28 * minuto, t0 + 28 * minuto)
        assertNull(dopo.daDire)
        assertEquals("aspetta", dopo.momento(t0 + 29 * minuto)!!.fase)
        assertEquals("fatto", statoViaggio(dopo, t0 + 29 * minuto)!!.viaggio!!.passi.first().stato)
        assertTrue(avvisiViaggio(dopo).none { it.id == "esci" })
        // ancora alla fermata col mezzo gia' partito
        assertNotNull(dubbioViaggio(v, 41.8960, 12.4811, 15.0, t0 + 30 * minuto))
        assertNull(dubbioViaggio(v, 41.8990, 12.4900, 15.0, t0 + 30 * minuto))
        assertNull(dubbioViaggio(v, 41.8960, 12.4811, 300.0, t0 + 30 * minuto))
    }

    @Test
    fun ilViaggioSiSalva() {
        val pieno = v.copy(uscito = t0, detti = setOf("esci"), nota = "x \"y\"", ricalcolato = 5L)
        assertEquals(pieno, viaggioDaJson(pieno.testoJson()))
        assertNull(viaggioDaJson("{\"fermataId\":\"1\"}"))
        assertNull(viaggioDaJson(null))
        // conta una volta sola in "Il tuo mese", coi mezzi presi
        val d = diarioDaSalvato(CodificaDiario.leggi(null), v.testoJson(), t0 + 50 * minuto)
        assertEquals(1, d.values.single().viaggi)
        // tutto a piedi
        val passeggiata = viaggioDaTragitto(tragitto(tratto("WALK", "", tappa("Qui", 41.9, 12.4), tappa("La'", 41.91, 12.4), t0 + 10 * minuto, 15, metri = 1200.0)), casa, t0)
        assertEquals("attesa", passeggiata.momento(t0)!!.fase)
        assertEquals("finale", passeggiata.momento(t0 + 12 * minuto)!!.fase)
        assertNull(passeggiata.momento(t0 + 60 * minuto))
        assertNotNull(statoViaggio(passeggiata, t0))
    }

    @Test
    fun abbonamento() {
        val a = abbonamentoNuovo("mese", il(22, 10, 0))
        assertEquals("2026-12-31", a.scade)
        assertEquals("2027-12-21", abbonamentoNuovo("anno", il(22, 10, 0)).scade)
        assertEquals(a, CodificaAbbonamento.leggi(CodificaAbbonamento.scrivi(a)))
        assertNull(CodificaAbbonamento.leggi("mese|boh"))
        assertTrue(a.valido(il(31, 23, 59)))
        assertFalse(a.valido(istanteARoma(2027, 1, 1, 0, 0)))
        assertEquals("Vale fino al 31 dicembre", cartaAbbonamento(a, il(22, 10, 0))!!.sotto)
        assertFalse(cartaAbbonamento(a, il(22, 10, 0))!!.inHome)
        assertTrue(cartaAbbonamento(a, il(28, 23, 0))!!.inHome)
        assertEquals("Vale fino a domani", cartaAbbonamento(a, il(30, 1, 0))!!.sotto)
        assertEquals("Oggi è l'ultimo giorno", cartaAbbonamento(a, il(31, 23, 0))!!.sotto)
        assertFalse(cartaAbbonamento(a, istanteARoma(2027, 1, 2, 9, 0))!!.valido)
        assertEquals(listOf(il(28, 9, 0), il(31, 9, 0)), avvisiAbbonamento(a).map { it.quando })
        assertEquals("2027-01-31", conScadenzaUtc(a, 1801353600000L).scade)
        // coi tragitti: dentro Roma non si parla di biglietti
        assertNull(bigliettoPerTragitto(giro, { true }, null, a))
        assertEquals("regionale", bigliettoPerTragitto(giro.copy(tratti = giro.tratti.map { it.copy(lineaId = "it-Lazio-Cotral_1") }), { false }, null, a)!!.codice)
        assertNull(bigliettoPerTragitto(giro.copy(tratti = giro.tratti.map { it.copy(lineaId = "it-Lazio-Cotral_1") }), { false }, null, Abbonamento("lazio", "2026-12-31")))
        assertEquals("bit", bigliettoPerTragitto(giro, { true }, null, Abbonamento("mese", "2026-11-30"))!!.codice)
    }

    @Test
    fun abbonamentoRinnovatoEVoloInHome() {
        // rinnovato prima che scada: il mese dopo; scaduto da cinque giorni: quello di adesso
        assertEquals("2027-01-31", abbonamentoRinnovato(Abbonamento("mese", "2026-12-31"), il(29, 10, 0)).scade)
        assertEquals("2027-01-31", abbonamentoRinnovato(Abbonamento("mese", "2026-12-31"), istanteARoma(2027, 1, 5, 10, 0)).scade)
        assertEquals("2027-12-31", abbonamentoRinnovato(Abbonamento("anno", "2026-12-31"), il(31, 10, 0)).scade)
        // il volo di domani: "Domani" fino a mezzanotte, poi no, anche se non si e' ricalcolato
        val parte = il(23, 7, 5)
        val p = PartenzaAppuntamento(ID_VOLO, "Volo da Fiumicino · 10:00", "Esci alle 7:05", "FL1", parte, il(23, 8, 0), parte - 30 * 60_000, "", "", "", "Esci alle 7:05.")
        assertEquals("Domani · Esci alle 7:05", voloInVista(p, il(22, 23, 0))!!.esci)
        assertEquals("Esci alle 7:05", voloInVista(p, il(23, 0, 10))!!.esci)
        assertEquals("23 dicembre · Esci alle 7:05", voloInVista(p, il(20, 9, 0))!!.esci)
        assertNull(voloInVista(p, il(23, 7, 20)))
        assertNull(voloInVista(null, il(23, 7, 0)))
        val v = voloNuovo(il(22, 23, 30))
        assertEquals(il(23, 10, 0), v.decollo)
    }

    @Test
    fun mappaDalVivo() {
        val orario = Orario(TragittiLocaliTest.CittaFinta())
        val adesso = t0 / 1000
        fun m(linea: String, n: String, lat: Double, eta: Long = 20) = MezzoRT("", linea, 0, lat, 12.41, n, 90f, adesso - eta)
        val mezzi = listOf(m("10", "1", 41.901), m("20", "2", 41.903), m("10", "3", 41.990), m("10", "4", 41.9015, 3600), m("zz", "5", 41.901), m("", "6", 41.901))
        val qui = Riquadro(41.909, 12.40, 41.891, 12.42)
        val s = mezziVicini(mezzi, orario, qui, Punto(41.9, 12.41), null, adesso)
        // lontano, col GPS spento da un'ora, di una linea che non si conosce o senza linea: no
        assertEquals(listOf("10|1", "20|2"), s.mezzi.map { it.id })
        assertEquals(listOf("10", "20"), s.linee)
        assertTrue(s.mezzi[0].sotto.startsWith("a 11"))
        assertEquals(listOf("20"), mezziVicini(mezzi, orario, qui, null, "20", adesso).mezzi.map { it.linea })
    }

    @Test
    fun autoPiuMetroSceglieIParcheggi() {
        // dall'Infernetto al Colosseo: niente parcheggi dall'altra parte della citta', ne' in centro
        val infernetto = Punto(41.7395, 12.3790)
        val colosseo = Punto(41.8902, 12.4922)
        val auto = PARCHEGGI_DI_SCAMBIO.map { (metriVicini(infernetto.lat, infernetto.lon, it.lat, it.lon) / 9).toInt() }
        val scelti = parcheggiDaProvare(infernetto, colosseo, PARCHEGGI_DI_SCAMBIO, auto, 1.35)
        assertEquals(3, scelti.size)
        assertTrue(scelti.map { it.first.nome }.toSet().intersect(setOf("Magliana", "Laurentina")).isNotEmpty())
        assertTrue(scelti.none { it.first.nome in setOf("Rebibbia", "Montebello", "Anagnina") })
        assertTrue(parcheggiDaProvare(infernetto, colosseo, PARCHEGGI_DI_SCAMBIO, PARCHEGGI_DI_SCAMBIO.map { null }, 1.0).isEmpty())
        assertTrue(fattoreTraffico(il(22, 8, 0)) > fattoreTraffico(il(22, 12, 0)))
        assertTrue(fattoreTraffico(il(22, 12, 0)) > fattoreTraffico(il(22, 23, 0)))
        // a Natale non c'e' l'ora di punta
        assertEquals(1.2, fattoreTraffico(il(25, 8, 0)), 0.0)
        val p = PARCHEGGI_DI_SCAMBIO.first { it.nome == "Laurentina" }
        val w = viaggioAuto(p, 20 * 60, tragitto(giro.tratti[3], giro.tratti[4]))
        assertEquals(t0 + (45 - 26) * minuto, w.partenza)
        assertEquals("Parti alle 14:19, arrivi alle 15:02", w.quando)
        assertEquals("auto 20 min circa · Metro A · 43 min in tutto", w.testo)
    }

    @Test
    fun ilVolo() {
        val fco = tappa("FIUMICINO AEROPORTO", 41.7936, 12.2517)
        fun leonardo(parte: Int) = tragitto(tratto("REGIONAL_RAIL", "RV 4584", tappa("ROMA TERMINI", 41.9, 12.5), fco, t0 + parte * minuto, 32), tratto("WALK", "", fco, fco, t0 + (parte + 32) * minuto, 5))
        val fl1 = tragitto(tratto("REGIONAL_RAIL", "FL1", tappa("ROMA TRASTEVERE", 41.87, 12.46), fco, t0 + 10 * minuto, 27))
        val modi = modiPerVolo(listOf(leonardo(0), leonardo(15), leonardo(30), leonardo(60), fl1), t0 + 70 * minuto, t0 - minuto)
        assertEquals(listOf("Leonardo Express", "FL1"), modi.map { it.nome })
        // quello delle 15:00 arriva tardi
        assertEquals("Esci alle 14:30", modi[0].esci)
        assertEquals("quello prima: esci alle 14:15", modi[0].prima)
        assertEquals("", modi[1].prima)
        val v = Volo("CIA", il(23, 10, 40), 120, Luogo.posizione())
        assertEquals(il(23, 8, 40), v.entro)
        val letto = CodificaVolo.leggi(CodificaVolo.scrivi(v))!!
        assertEquals(v.decollo, letto.decollo)
        assertEquals(TipoLuogo.POSIZIONE, letto.da.tipo)
        assertEquals("Ciampino", letto.dove.nome)
        assertNull(CodificaVolo.leggi(""))
        assertEquals("2 ore prima", testoMargine(120))
    }

    @Test
    fun doveCiVediamoNelMezzo() {
        val rete = reteDiServizio(Orario(TragittiLocaliTest.CittaFinta()), il(22, 10, 0))!!
        val ovest = Luogo("Io", "", 41.9001, 12.4001, TipoLuogo.LUOGO)
        val est = Luogo("Tu", "", 41.9001, 12.4361, TipoLuogo.LUOGO)
        val posti = incontri(rete, emptyList(), ovest, est, il(22, 10, 0))
        assertTrue(posti.first().nome == "Centro" || posti.first().nome == "Mercato")
        assertTrue(kotlin.math.abs(posti.first().minutiMiei - posti.first().minutiSuoi) <= 6)
        assertTrue(posti.first().testo.contains("Metro A"))
        // di notte la metro non c'e'
        assertTrue(incontri(rete, emptyList(), ovest, est, il(23, 3, 30)).all { "Metro" !in it.testo })
    }

    @Test
    fun ilPercorsoPiuFacile() {
        val veloce = giro.copy(arrivo = t0 + 50 * minuto, cambi = 2)
        val facile = giro.copy(arrivo = t0 + 58 * minuto, cambi = 0)
        val lento = giro.copy(arrivo = t0 + 100 * minuto, cambi = 0)
        assertEquals(facile, tragittoSemplice(listOf(veloce, facile, lento)))
        assertNull(tragittoSemplice(emptyList()))
        // di notte: il primo bus alle sei, o quaranta minuti a piedi
        val alMattino = giro.copy(partenza = t0 + 400 * minuto, arrivo = t0 + 430 * minuto)
        val aPiedi = giro.copy(tratti = giro.tratti.take(1), partenza = t0, arrivo = t0 + 40 * minuto)
        assertEquals(aPiedi, oAPiedi(alMattino, aPiedi, t0))
        assertEquals(facile, oAPiedi(facile, aPiedi, facile.partenza))
        assertEquals(alMattino, oAPiedi(alMattino, null, t0))
        assertEquals(aPiedi, oAPiedi(null, aPiedi, t0))
    }

    // --- la sveglia e il polso

    @Test
    fun laSvegliaSuonaPrimaDiOgniDiscesa() {
        val v = viaggioDaTragitto(giro, casa, t0)
        fun ore(q: SvegliaDiscesa) = sveglieViaggio(v, q).map { it.alleMs }
        val prima = ore(SvegliaDiscesa.PRIMA)
        val due = ore(SvegliaDiscesa.DUE)
        val cinque = ore(SvegliaDiscesa.CINQUE)
        assertEquals(v.tratti.count { !it.aPiedi }, prima.size)
        for (i in prima.indices) {
            val t = v.tratti.filter { !it.aPiedi }[i]
            assertTrue(due[i] <= prima[i] && cinque[i] <= prima[i])
            assertTrue(listOf(prima[i], due[i], cinque[i]).all { it in t.partenza + 60_000..t.arrivo })
        }
    }

    @Test
    fun alPolsoArrivaIlPassoEUnAvvisoNuovoSiRiconosce() {
        val v = viaggioDaTragitto(giro, casa, t0)
        val quando = v.tratti.first { !it.aPiedi }.partenza + 2 * minuto
        val s = statoViaggio(v, quando)!!
        val sp = SpedizionePolso()
        val a = CodificaPolso.leggi(sp.aggiorna(s, emptyList(), quando))!!
        assertEquals(s.titoloScheda, a.passo)
        assertEquals("", a.evento)
        assertTrue(a.poi.toString(), a.poi.any { "Metro A" in it })
        // niente di nuovo: non si rimanda, se non per dire "sono ancora qui"
        assertNull(sp.aggiorna(s, emptyList(), quando + 15_000))
        val b = CodificaPolso.leggi(sp.aggiorna(s, listOf(AvvisoOra("sveglia-1", "Svegliati", "Termini")), quando + 30_000))!!
        assertTrue(b.daSvegliare)
        assertEquals("Svegliati", b.eventoTitolo)
        assertEquals("", CodificaPolso.leggi(sp.sveglio(s, quando + 40_000))!!.evento)
        assertEquals("", sp.aggiorna(null, emptyList(), quando + 50_000))
        assertNull(sp.aggiorna(null, emptyList(), quando + 60_000))
        // l'app riaperta non sa se l'orologio mostra ancora il viaggio di prima: lo dice una volta
        val riaperta = SpedizionePolso()
        assertEquals("", riaperta.aggiorna(null, emptyList(), quando))
        assertNull(riaperta.aggiorna(null, emptyList(), quando + 5_000))
        assertNull(CodificaPolso.leggi(""))
        assertTrue(a.vecchio(quando + 11 * minuto) && !a.vecchio(quando + minuto))
    }
}
