package it.palinaroma.dati

import it.palinaroma.ponte.Seguimento
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** I tragitti senza rete e quello che ci si appoggia: ultimo mezzo per casa, stato della metro, biglietto, sosta, pioggia. */
class TragittiLocaliTest {

    /**
     * Una citta' piccola: la metro A va da Ovest a Est (quattro stazioni a un chilometro), il bus 10
     * fa la stessa strada piu' lento, il bus 20 parte dal centro verso nord, il notturno nMA di notte.
     */
    /** [metroFinoAl]: le partenze della metro finiscono prima di quelle dei bus, e il bus 20 il giorno prima. */
    class CittaFinta(val conPartenze: Boolean = true, val metroFinoAl: String? = null) : BaseDati {
        val fermate = listOf(
            listOf("A1", "A1", "Ovest", 41.900, 12.400), listOf("A2", "A2", "Centro", 41.900, 12.412),
            listOf("A3", "A3", "Mercato", 41.900, 12.424), listOf("A4", "A4", "Est", 41.900, 12.436),
            // le paline del bus accanto alle stazioni
            listOf("701", "701", "Ovest bus", 41.9005, 12.4003), listOf("702", "702", "Centro bus", 41.9005, 12.4123),
            listOf("703", "703", "Mercato bus", 41.9005, 12.4243), listOf("704", "704", "Est bus", 41.9005, 12.4363),
            listOf("801", "801", "Collina", 41.930, 12.4123),
        )
        val linee = listOf(
            listOf("MEA", "MEA", "", 1, "F68B1F", ""), listOf("10", "10", "", 3, "", ""),
            listOf("20", "20", "", 3, "", ""), listOf("nMA", "nMA", "", 3, "", ""),
        )
        private fun durate(secondi: Int) = List(30) { secondi }.joinToString(",")
        val schemi = listOf(
            listOf(0, "MEA", 0, "EST", "A1,A2,A3,A4", "0,120,240,360", durate(360)),
            listOf(1, "10", 0, "EST", "701,702,703,704", "0,500,1000,1500", List(30) { if (it == 8) 3000 else 1500 }.joinToString(",")),
            listOf(2, "20", 0, "COLLINA", "702,801", "0,600", durate(600)),
            listOf(3, "nMA", 0, "EST", "701,702,703,704", "0,300,600,900", durate(900)),
            listOf(4, "MEA", 1, "OVEST", "A4,A3,A2,A1", "0,120,240,360", durate(360)),
        )
        private fun ogni(da: Int, a: Int, passo: Int) = (da..a step passo).joinToString(",")
        private val tutte = listOf(
            // il servizio 0 e' quello di tutti i giorni; l'1 solo della domenica
            listOf(0, 0, ogni(330, 1410, 5)), listOf(1, 0, ogni(330, 1440, 15)), listOf(2, 0, ogni(360, 1200, 20)),
            listOf(3, 0, ogni(1440, 1740, 30)), listOf(4, 0, ogni(330, 1410, 5)),
            listOf(0, 1, ogni(337, 1400, 10)), listOf(4, 1, ogni(337, 1400, 10)),
        )
        private val giorni = (20..27).map { listOf("202612$it", 0) } - setOf(listOf("20261227", 0)) + listOf(listOf("20261227", 1))
        private val aParte = if (metroFinoAl == null) emptyMap() else mapOf(0 to metroFinoAl, 4 to metroFinoAl, 2 to (metroFinoAl.toInt() - 1).toString())
        val partenze = tutte.map { p -> if (p[0] in aParte) listOf(p[0], (p[1] as Int) + 10 * (p[0] as Int + 1), p[2]) else p }
        val servizi = giorni + aParte.flatMap { (schema, fine) -> giorni.filter { (it[0] as String) <= fine }.map { listOf(it[0], (it[1] as Int) + 10 * (schema + 1)) } }
        var letture = 0

        @Suppress("UNCHECKED_CAST")
        override fun <T> elenco(sql: String, argomenti: List<String>, leggi: (Riga) -> T): List<T> {
            fun righe(v: List<List<Any>>): List<T> = v.map { r ->
                leggi(object : Riga {
                    override fun testo(colonna: Int) = r[colonna].toString()
                    override fun intero(colonna: Int) = (r[colonna] as Number).toInt()
                    override fun decimale(colonna: Int) = (r[colonna] as Number).toDouble()
                })
            }
            return when {
                "FROM linee" in sql -> righe(linee)
                "FROM schemi" in sql -> {
                    if (!conPartenze) error("no such table: schemi")
                    letture++
                    righe(schemi)
                }
                "GROUP BY p.servizio" in sql -> righe(partenze.map { p -> listOf(p[1], schemi.first { it[0] == p[0] }[1], (p[2] as String).length) })
                "SELECT giorno, servizio" in sql -> righe(servizi)
                "s.giorno = ?" in sql -> righe(servizi.filter { it[0] == argomenti[0] }.flatMap { s -> partenze.filter { it[1] == s[1] }.map { listOf(it[0], it[2]) } })
                "FROM percorsi" in sql -> emptyList()
                "FROM fermate WHERE lat BETWEEN" in sql -> {
                    val (a, b, c, d) = argomenti.map { it.toDouble() }
                    righe(fermate.filter { (it[3] as Double) in a..b && (it[4] as Double) in c..d })
                }
                "FROM fermate" in sql -> righe(fermate)
                else -> emptyList()
            }
        }

        override fun chiudi() = Unit
    }

    private val ovest = Luogo("Casa mia", "", 41.9001, 12.4001, TipoLuogo.LUOGO)
    private val est = Luogo("Ufficio, Roma", "", 41.9001, 12.4361, TipoLuogo.LUOGO)
    private val collina = Luogo("Collina", "", 41.9301, 12.4124, TipoLuogo.LUOGO)

    private fun il(giorno: Int, ore: Int, minuti: Int) = istanteARoma(2026, 12, giorno, ore, minuti)

    private fun rete(istante: Long, base: CittaFinta = CittaFinta()): ReteOraria =
        reteDiServizio(Orario(base), istante)!!

    private fun cerca(da: Luogo, a: Luogo, istante: Long, entro: Boolean = false, evitate: List<LineaEvitata> = emptyList()) =
        CercaLocale(rete(istante), evitate).tragitti(da, a, istante, entro)

    private fun inBreve(t: Tragitto) = oraARoma(t.partenza) + " " + t.mezzi.joinToString(" ") { it.linea + "@" + oraARoma(it.partenza) } + " " + oraARoma(t.arrivo)

    @Test
    fun direttoConLaMetro() {
        val t = cerca(ovest, est, il(22, 10, 1))
        assertEquals("Metro A", t.first().mezzi.single().linea)
        assertEquals(0, t.first().cambi)
        // la metro delle 10:05 (due minuti e mezzo per scendere ai binari)
        assertEquals("10:05", oraARoma(t.first().mezzi.first().partenza))
        assertEquals("10:11", oraARoma(t.first().mezzi.first().arrivo))
        assertEquals(listOf("Centro", "Mercato"), t.first().mezzi.first().intermedie.map { it.nome })
        assertFalse(t.first().mezzi.first().tempoReale)
        // le successive, senza ripetersi, e mai il bus piu' lento che parte prima e arriva dopo
        assertEquals(t.map { it.partenza }.sorted(), t.map { it.partenza })
        assertEquals(t.size, t.map { it.chiave }.toSet().size)
        assertTrue(t.none { x -> t.any { y -> y !== x && y.partenza >= x.partenza && y.arrivo < x.arrivo } })
        // riconoscibile come una linea di Roma: si puo' evitare, e il biglietto e' quello di Roma
        assertEquals(Rete.ROMA, Rete.daTransitous(t.first().mezzi.first().lineaId))
    }

    @Test
    fun conUnCambioESenzaUnaLinea() {
        val t = cerca(ovest, collina, il(22, 10, 1)).first()
        assertEquals(listOf("Metro A", "20"), t.mezzi.map { it.linea })
        assertEquals(1, t.cambi)
        // non si arriva al cambio con mezz'ora d'anticipo: la metro e' l'ultima buona per il 20 delle 10:20
        assertEquals("10:20", oraARoma(t.mezzi[1].partenza))
        assertTrue(t.mezzi[1].partenza - t.mezzi[0].arrivo < 6 * 60_000)
        // i tratti si toccano: ognuno comincia dove finisce quello prima
        for ((a, b) in t.tratti.zipWithNext()) assertTrue(b.partenza >= a.arrivo - 1000)

        val senza = cerca(ovest, est, il(22, 10, 1), evitate = listOf(LineaEvitata("Metro A", "SUBWAY", 0L)))
        assertTrue(senza.isNotEmpty() && senza.all { x -> x.mezzi.all { it.linea == "10" } })
        // una stazione chiusa: si scende a quella prima, o si va in bus
        val chiusa = cerca(ovest, est, il(22, 10, 1), evitate = listOf(LineaEvitata("Est", "SUBWAY", 0L, fermata = Punto(41.900, 12.436))))
        assertTrue(chiusa.isNotEmpty() && chiusa.none { x -> x.mezzi.any { it.modo == "SUBWAY" && it.a.nome == "Est" } })
    }

    @Test
    fun gliOrariSeguonoIlTraffico() {
        // alle 8 il bus 10 ci mette il doppio
        val evita = listOf(LineaEvitata("Metro A", "SUBWAY", 0L))
        assertEquals(50, cerca(ovest, est, il(22, 8, 0), evitate = evita).first().mezzi.first().durata / 60)
        assertEquals(25, cerca(ovest, est, il(22, 10, 0), evitate = evita).first().mezzi.first().durata / 60)
    }

    @Test
    fun arrivareEntro() {
        val t = cerca(ovest, est, il(22, 9, 0), entro = true)
        assertTrue(t.isNotEmpty() && t.all { it.arrivo <= il(22, 9, 0) })
        // l'ultimo che arriva in tempo e' quello che interessa
        assertTrue(il(22, 9, 0) - t.last().arrivo < 6 * 60_000)
    }

    @Test
    fun laNotteEIGiorniDiversi() {
        // dopo mezzanotte e' ancora il servizio della sera prima: c'e' il notturno, non la metro
        val notte = cerca(ovest, est, il(23, 0, 20)).first()
        assertEquals("nMA", notte.mezzi.single().linea)
        assertEquals("00:30", oraARoma(notte.mezzi.single().partenza))
        // alle 23:50 l'ultima metro e' partita: si vede anche la prima cosa del giorno dopo
        assertTrue(cerca(ovest, est, il(22, 23, 50)).isNotEmpty())
        // la domenica un altro orario: la metro ogni dieci minuti, al minuto 7
        assertEquals("10:57", oraARoma(cerca(ovest, est, il(27, 10, 45)).first().mezzi.first().partenza))
        // un giorno che l'orario non ha: lo stesso giorno della settimana piu' vicino
        assertEquals("10:05", oraARoma(cerca(ovest, est, istanteARoma(2027, 1, 5, 10, 1)).first().mezzi.first().partenza))
    }

    @Test
    fun orarioVecchioESecondaLettura() = runBlocking {
        val vecchio = Orario(CittaFinta(conPartenze = false))
        assertNull(reteDiServizio(vecchio, il(22, 10, 0)))
        assertNull(tragittiSenzaRete(vecchio, ovest, est, il(22, 10, 1), false, emptyList()))
        val base = CittaFinta()
        val orario = Orario(base)
        val primo = tragittiSenzaRete(orario, ovest, est, il(22, 10, 1), false, emptyList())!!
        assertTrue(primo.senzaRete && primo.nota!!.startsWith("Transitous non risponde"))
        assertNull(primo.errore)
        // le partenze successive, calcolate anche loro qui e senza rileggere l'orario
        val dopo = altriTragitti(primo, ovest, est, null, false, dopo = true, orario = orario)
        assertTrue(dopo.tragitti.size > primo.tragitti.size)
        assertEquals(1, base.letture)
        // con una linea evitata si dice quale
        val senza = tragittiSenzaRete(orario, ovest, est, il(22, 10, 1), false, listOf(LineaEvitata("Metro A", "SUBWAY", 0L), LineaEvitata("20", "BUS", 0L)))!!
        assertEquals(listOf("Metro A"), senza.evitateUsate.map { it.nome })
    }

    @Test
    fun ultimoMezzoPerCasa() = runBlocking {
        val orario = Orario(CittaFinta())
        val (ultimo, dopo) = ultimoMezzo(orario, ovest, est, il(22, 20, 0), emptyList())!!
        // l'ultima metro e' delle 23:30; dopo resta il notturno (il bus 10 fino a mezzanotte ci mette troppo di piu')
        assertEquals("Metro A", ultimo.mezzi.single().linea)
        assertEquals("23:30", oraARoma(ultimo.mezzi.single().partenza))
        assertNotNull(dopo)
        val testo = testoUltimoMezzo(ultimo, dopo)
        assertTrue(testo, testo.startsWith("Esci entro le ${oraARoma(ultimo.partenza)}: Metro A alle 23:30 da Ovest, arrivi alle"))
        assertTrue(testo, " Dopo: " in testo)

        val scelta = SceltaUltimoMezzo(true, est, 30)
        val qui = Punto(ovest.lat, ovest.lon)
        val avviso = avvisoUltimoMezzo(orario, scelta, qui, il(22, 17, 0), il(22, 18, 0))!!
        assertEquals(ultimo.partenza - 30 * 60_000, avviso.quando)
        assertEquals("Ultimo mezzo per Ufficio", avviso.titolo)
        assertEquals(est, leggiVai(avviso.apri)!!.arrivo)
        // se l'app si sveglia tardi ma si fa ancora in tempo, si dice subito
        assertEquals(il(22, 23, 20), avvisoUltimoMezzo(orario, scelta, qui, il(22, 22, 0), il(22, 23, 20))!!.quando)
        // spento, gia' a casa, di mattina, con una posizione di ieri, o quando ormai e' passato: niente
        assertNull(avvisoUltimoMezzo(orario, scelta.conAttivo(false), qui, il(22, 17, 0), il(22, 18, 0)))
        assertNull(avvisoUltimoMezzo(orario, scelta, Punto(est.lat, est.lon), il(22, 17, 0), il(22, 18, 0)))
        assertNull(avvisoUltimoMezzo(orario, scelta, qui, il(22, 9, 0), il(22, 10, 0)))
        assertNull(avvisoUltimoMezzo(orario, scelta, qui, il(21, 22, 0), il(22, 18, 0)))
        assertNull(avvisoUltimoMezzo(orario, scelta, qui, il(23, 0, 30), il(23, 0, 40)))
        // una posizione di qualche ora fa si dice
        assertTrue("Calcolato da dove eri alle 17:00." in avviso.testo)
        // si riguarda ogni tre quarti d'ora, all'ora giusta si dice, poi domani pomeriggio
        assertEquals(il(22, 18, 45), prossimoControlloUltimoMezzo(avviso, false, il(22, 18, 0)))
        assertEquals(avviso.quando, prossimoControlloUltimoMezzo(avviso, false, avviso.quando - 10 * 60_000))
        assertEquals(il(23, 17, 0), prossimoControlloUltimoMezzo(null, true, il(22, 23, 0)))
        assertEquals(il(23, 17, 0), prossimoControlloUltimoMezzo(null, true, il(23, 1, 0)))
        assertEquals(il(22, 17, 0), prossimoControlloUltimoMezzo(null, false, il(22, 9, 0)))
        assertEquals("2026-12-22", seraDi(il(23, 1, 0)))
        // si salva e si rilegge; di base e' spento
        assertEquals(scelta, CodificaUltimoMezzo.leggi(CodificaUltimoMezzo.scrivi(scelta)))
        assertFalse(CodificaUltimoMezzo.leggi(null).attivo)
    }

    private fun notizia(titolo: String, stati: Map<String, StatoServizio>) =
        NotiziaMobilita(1, il(22, 9, 0) / 1000, il(22, 9, 30) / 1000, titolo, "", "", false, stati, titolo)

    @Test
    fun statoDellaMetro() {
        val giorno = il(22, 10, 0)
        fun di(s: StatoFerro, id: String) = s.linee.first { it.lineaId == id }
        val bene = statoFerro(emptyList(), rete(giorno), giorno)
        assertEquals("Regolare", di(bene, "MEA").stato)
        assertEquals("Nessuna interruzione", bene.riassunto)
        val stop = statoFerro(listOf(notizia("Metro A, stop Battistini-Ottaviano", mapOf("MEA" to StatoServizio.INTERROTTA))), rete(giorno), giorno)
        assertEquals("ferma", di(stop, "MEA").codice)
        assertEquals("Metro A: servizio interrotto", stop.riassunto)
        assertEquals("Metro A, stop Battistini-Ottaviano", di(stop, "MEA").dettaglio)
        assertEquals("regolare", di(stop, "MEC").codice)
        // di notte e' chiusa, e si sa quando riparte
        val notte = statoFerro(emptyList(), rete(il(23, 1, 0)), il(23, 1, 0))
        assertEquals("Chiusa: riparte alle 05:30", di(notte, "MEA").stato)
        // l'ultima partita dal capolinea e' ancora in giro
        assertEquals("Ultime corse", di(statoFerro(emptyList(), rete(il(22, 23, 33)), il(22, 23, 33)), "MEA").stato)
        // l'avviso della notte segue l'orario di quel giorno, non le ore di sempre
        assertEquals("Metro chiusa fino alle 05:30: di notte passano i bus notturni (le linee n).", avvisoNotte(il(23, 1, 0), notte))
        assertEquals(0L, di(bene, "MEA").riapre)
        assertNull(avvisoNotte(giorno, bene))
        val pausa = bene.copy(linee = bene.linee.map { it.copy(riapre = il(22, 16, 30)) })
        assertEquals("Metro chiusa fino alle 16:30.", avvisoNotte(giorno, pausa))
        val sera = bene.copy(linee = bene.linee.map { it.copy(chiude = il(22, 10, 30)) })
        assertEquals("La metro chiude: ultime partenze dai capolinea alle 10:30.", avvisoNotte(giorno, sera))
        // uno stato vecchio non conta: valgono le ore di sempre
        assertNull(avvisoNotte(giorno, pausa.copy(calcolato = giorno - 60 * 60_000)))
        // con un orario senza le partenze, la notte la metro non e' "regolare"
        assertEquals("chiusa", di(statoFerro(emptyList(), null, il(23, 1, 0)), "MEA").codice)
        assertEquals("regolare", di(statoFerro(emptyList(), null, giorno), "MEA").codice)
        // senza rete non si inventa niente
        val ignoto = statoFerro(null, null, giorno)
        assertTrue(ignoto.linee.all { it.codice == "ignoto" } && !ignoto.conNotizie)
        assertEquals(stop, CodificaStatoFerro.leggi(CodificaStatoFerro.scrivi(stop)))
    }

    private fun mezzo(linea: String, modo: String, parte: Long, minuti: Int, da: String = "X", a: String = "Y", rete: Rete = Rete.ROMA) = Tratto(
        modo, parte, parte + minuti * 60_000L, parte, parte + minuti * 60_000L, false, minuti * 60, null,
        Tappa(da, 41.9, 12.5, null, null, null, null, null), Tappa(a, 41.9, 12.5, null, null, null, null, null),
        linea, "", null, "", emptyList(), emptyList(), emptyList(), false, emptyList(), lineaId = rete.datiTransitous + "_x",
    )

    private fun viaggio(vararg tratti: Tratto) = Tragitto(tratti.first().partenza, tratti.last().arrivo, ((tratti.last().arrivo - tratti.first().partenza) / 1000).toInt(), tratti.count { !it.aPiedi } - 1, tratti.toList())

    @Test
    fun cheBigliettoServe() {
        val t0 = il(22, 10, 0)
        fun serve(t: Tragitto, dentro: Boolean = true, mio: BigliettoTimbrato? = null) = bigliettoPerTragitto(t, { dentro }, mio)!!.codice
        val piedi = mezzo("", "WALK", t0 + 20 * 60_000, 3)
        assertEquals("bit", serve(viaggio(mezzo("64", "BUS", t0, 15), mezzo("Metro A", "SUBWAY", t0 + 20 * 60_000, 10))))
        // da una metro all'altra in stazione e' una corsa sola; uscire, prendere un bus e rientrare sono due
        assertEquals("bit", serve(viaggio(mezzo("Metro A", "SUBWAY", t0, 15), piedi, mezzo("Metro B", "SUBWAY", t0 + 25 * 60_000, 10))))
        assertEquals("due", serve(viaggio(mezzo("Metro A", "SUBWAY", t0, 15), mezzo("64", "BUS", t0 + 20 * 60_000, 10), mezzo("Metro B", "SUBWAY", t0 + 35 * 60_000, 10))))
        assertEquals("due", serve(viaggio(mezzo("64", "BUS", t0, 60), mezzo("70", "BUS", t0 + 101 * 60_000, 10))))
        // Metromare e' tutta dentro Roma; un Cotral fuori no; per l'aeroporto serve il treno
        assertEquals("bit", serve(viaggio(mezzo("Metromare", "REGIONAL_RAIL", t0, 40, rete = Rete.COTRAL_TRENI)), dentro = false))
        assertEquals("regionale", serve(viaggio(mezzo("COTRAL", "BUS", t0, 40, rete = Rete.COTRAL)), dentro = false))
        assertEquals("treno", serve(viaggio(mezzo("FL1", "REGIONAL_RAIL", t0, 40, a = "Fiumicino Aeroporto", rete = Rete.TRENITALIA))))
        assertEquals("treno", serve(viaggio(mezzo("FR", "HIGHSPEED_RAIL", t0, 80, rete = Rete.TRENITALIA))))
        // quello gia' timbrato
        val bus = viaggio(mezzo("64", "BUS", t0, 15))
        assertEquals("mio", serve(bus, mio = BigliettoTimbrato("BIT", t0 - 30 * 60_000)))
        assertEquals("bit", serve(bus, mio = BigliettoTimbrato("BIT", t0 - 110 * 60_000)))
        assertNull(bigliettoPerTragitto(viaggio(piedi), { true }, null))
        // un BIT gia' timbrato non fa entrare in metro due volte; quello da 24 ore si'
        val dueMetro = viaggio(mezzo("Metro A", "SUBWAY", t0, 10), mezzo("64", "BUS", t0 + 15 * 60_000, 10), mezzo("Metro B", "SUBWAY", t0 + 30 * 60_000, 10))
        assertEquals("due", serve(dueMetro))
        assertEquals("due", serve(dueMetro, mio = BigliettoTimbrato("BIT", t0)))
        assertEquals("mio", serve(dueMetro, mio = BigliettoTimbrato("24H", t0)))
        // uscendo per una sosta si rientra: due corse, anche se la stazione e' la stessa
        val inStazione = viaggio(mezzo("Metro A", "SUBWAY", t0, 15), piedi, mezzo("Metro B", "SUBWAY", t0 + 60 * 60_000, 10))
        assertEquals("due", serve(inStazione.copy(sosta = SostaTragitto("Farmacia", t0 + 20 * 60_000, t0 + 50 * 60_000, 2))))
        val treno = viaggio(mezzo("FL3", "REGIONAL_RAIL", t0, 20))
        assertTrue("usato in treno" in bigliettoPerTragitto(treno, { true }, BigliettoTimbrato("BIT", t0 - 60_000))!!.testo)
    }

    /** I dati della metro finiscono prima di quelli dei bus (a Capodanno 2027): si va avanti con un giorno uguale. */
    @Test
    fun laMetroNonSparisceQuandoFinisconoISuoiDati() {
        fun rete(giorno: Int) = reteDiServizio(Orario(CittaFinta(metroFinoAl = "20261223")), il(giorno, 10, 0))!!
        fun partenze(giorno: Int, linea: String) = rete(giorno).let { r -> r.schemi.filter { it.linea.id == linea && it.direzione == 0 }.sumOf { s -> s.partenze.count { it in 0 until 86_400 } } }
        val normale = partenze(22, "MEA")
        assertTrue(normale > 200)
        assertEquals(normale, partenze(24, "MEA"))
        assertEquals("regolare", statoFerro(emptyList(), rete(28), il(28, 10, 0)).linee.first { it.lineaId == "MEA" }.codice)
        // la vigilia ha un orario tutto suo: con quello di un giovedi' qualunque si direbbe il falso
        assertEquals("ignoto", statoFerro(emptyList(), rete(24), il(24, 10, 0)).linee.first { it.lineaId == "MEA" }.codice)
        // il bus provvisorio che finisce da solo invece non c'e' piu'
        assertTrue(partenze(22, "20") > 0)
        assertEquals(0, partenze(24, "20"))
        // un orario di Roma senza le partenze: le ferrovie da sole non bastano
        assertNull(reteDiServizio(Orario(CittaFinta(conPartenze = false), CittaFinta()), il(22, 10, 0)))
    }

    /** Una metro ferma non riporta a casa. */
    @Test
    fun leLineeFermeSiEvitano() {
        val ferme = lineeFerme(listOf(notizia("Metro A, stop Battistini-Ottaviano", mapOf("MEA" to StatoServizio.INTERROTTA))), il(22, 10, 0))
        assertEquals(listOf("Metro A"), ferme.map { it.nome })
        val t = CercaLocale(rete(il(22, 12, 0)), ferme).tragitti(ovest, est, il(22, 10, 1), false)
        assertTrue(t.isNotEmpty() && t.none { x -> x.mezzi.any { it.modo == "SUBWAY" } })
        assertTrue(lineeFerme(null, il(22, 10, 0)).isEmpty())
    }

    @Test
    fun ilBigliettoTimbrato() {
        val t0 = il(22, 10, 0)
        val bit = BigliettoTimbrato("BIT", t0)
        assertEquals("1 h 40 min", cartaBiglietto(bit, t0)!!.resta)
        val c = cartaBiglietto(bit, t0 + 90 * 60_000)!!
        assertEquals("10 min", c.resta)
        assertEquals("Vale fino alle 11:40", c.sotto)
        assertTrue(c.quasi)
        assertNull(cartaBiglietto(bit, t0 + 100 * 60_000))
        assertEquals(t0 + 85 * 60_000, avvisoBiglietto(bit, t0)!!.quando)
        assertNull("troppo tardi per avvisare", avvisoBiglietto(bit, t0 + 95 * 60_000))
        // la settimanale finisce alla mezzanotte del settimo giorno, contando quello della timbratura
        assertEquals(il(29, 0, 0), BigliettoTimbrato("CIS", t0).scade)
        assertEquals("7 giorni", cartaBiglietto(BigliettoTimbrato("CIS", t0), t0)!!.resta)
        assertEquals(bit, CodificaBiglietto.leggi(CodificaBiglietto.scrivi(bit)))
        assertNull(CodificaBiglietto.leggi(""))
        assertNull(CodificaBiglietto.leggi("XXX|12"))
    }

    @Test
    fun seNonCeLaReteESePiove() {
        val meteo = leggiMeteo("""{"hourly":{"time":[${il(22, 11, 0) / 1000},${il(22, 12, 0) / 1000}],"precipitation":[0.0,1.4],"precipitation_probability":[10,80]}}""")
        assertFalse(pioveAlle(meteo, il(22, 10, 30)))
        assertTrue(pioveAlle(meteo, il(22, 11, 30)))
        assertFalse("oltre le previsioni non si sa", pioveAlle(meteo, il(22, 12, 30)))
        val t0 = il(22, 11, 0)
        val lungo = viaggio(mezzo("", "WALK", t0, 12), mezzo("Metro A", "SUBWAY", t0 + 12 * 60_000, 10))
        val vicino = viaggio(mezzo("", "WALK", t0 + 5 * 60_000, 2), mezzo("64", "BUS", t0 + 8 * 60_000, 22))
        assertEquals(listOf(lungo, vicino), ordinaTragitti(listOf(vicino, lungo), "", piove = false))
        assertEquals(listOf(vicino, lungo), ordinaTragitti(listOf(vicino, lungo), "", piove = true))
        // chi sceglie un altro ordine ha quello
        assertEquals("cambi", ordiniTragitti()[1].first)
        val esito = EsitoRicercaTragitti(listOf(lungo, vicino), null, null, null, 0, null, piove = true)
        assertEquals(1, noteRicerca(esito, "").size)
        assertTrue(noteRicerca(esito, "cambi").isEmpty())
    }

    @Test
    fun unaSostaInMezzo() {
        val t0 = il(22, 10, 0)
        val sosta = SostaRichiesta(Luogo("Farmacia, Via Roma", "", 41.9, 12.41, TipoLuogo.LUOGO), 15)
        val t = unisciConSosta(viaggio(mezzo("64", "BUS", t0, 10)), viaggio(mezzo("70", "BUS", t0 + 26 * 60_000, 10)), sosta)
        assertEquals(36 * 60, t.durata)
        assertEquals("Sosta a Farmacia: 10:10 – 10:26", cartaTragitto(t, t0).sosta)
        assertEquals(listOf(null, "Sosta a Farmacia: 10:10 – 10:26"), dettaglioTragitto(t).blocchi.map { it.sostaPrima })
        assertTrue("Sosta a Farmacia" in testoCondivisione(t, "A", "B"))
        assertEquals("Passa per Farmacia · 15 min di sosta", TestiSosta.etichetta(sosta))
        assertEquals("Riparti subito", TestiSosta.minuti(0))
        assertEquals("1 h 30 min di sosta", TestiSosta.minuti(90))
    }

    @Test
    fun appuntamentiDelCalendario() {
        val adesso = il(22, 10, 0)
        fun a(id: String, luogo: String, ore: Int, tutto: Boolean = false, giorno: Int = 22) = Appuntamento(id, "Dentista", luogo, il(giorno, ore, 0), il(giorno, ore + 1, 0), tutto)
        val buoni = appuntamentiUtili(
            listOf(
                a("ok", "Via Nazionale 10, Roma", 15), a("zoom", "https://zoom.us/j/123", 11), a("meet", "Google Meet", 12), a("vuoto", " ", 13),
                a("tutto", "Via Appia 1", 14, tutto = true), a("passato", "Via Appia 1", 9), a("lontano", "Via Appia 1", 15, giorno = 24),
            ),
            adesso,
        )
        assertEquals(listOf("ok"), buoni.map { it.id })
        val p = partenzaAppuntamento(buoni.single(), est, viaggio(mezzo("64", "BUS", il(22, 14, 22), 32)))
        assertEquals("Dentista · 15:00", p.titolo)
        assertEquals("Esci alle 14:22", p.esci)
        assertEquals("64 · nessun cambio · 32 min · arrivi 14:54", p.viaggio)
        assertEquals(il(22, 14, 12), p.avvisoAlle)
        assertEquals(il(22, 14, 55), leggiVai(p.apri)!!.entro)
        assertEquals(listOf(p), CodificaAppuntamenti.leggi(CodificaAppuntamenti.scrivi(listOf(p))))
        assertTrue(appuntamentiInVista(listOf(p), il(22, 14, 0)).isNotEmpty() && appuntamentiInVista(listOf(p), il(22, 14, 40)).isEmpty())
    }

    /** Il widget mostra lo stato di prima: dopo le ultime corse una linea non e' piu' "regolare". */
    @Test
    fun loStatoInvecchia() {
        val l = StatoLineaFerro("MEA", "Metro A", "A", 0L, "regolare", "Regolare", "", "Metro A. Regolare.", 0L, il(22, 23, 30))
        assertEquals("✓", l.alle(il(22, 23, 0)).segno)
        assertEquals("✓", l.alle(il(22, 23, 59)).segno)
        assertEquals("–", l.alle(il(23, 0, 30)).segno)
        assertEquals("✕", l.copy(codice = "ferma").alle(il(23, 0, 30)).segno)
        val chiusa = l.copy(codice = "chiusa", riapre = il(23, 5, 30), chiude = 0L)
        assertEquals("–", chiusa.alle(il(23, 5, 0)).segno)
        assertEquals("?", chiusa.alle(il(23, 5, 31)).segno)
        assertEquals("–", chiusa.copy(riapre = null).alle(il(23, 12, 0)).segno)
    }

    /** Senza rete o senza posizione l'appuntamento gia' calcolato resta (e la sua notifica); se cambia posto o ora no. */
    @Test
    fun appuntamentiSenzaRete() = runBlocking {
        val adesso = il(22, 10, 0)
        val a = Appuntamento("x", "Dentista", "Via Nazionale 10, Roma", il(22, 15, 0), il(22, 16, 0), false)
        val prima = listOf(partenzaAppuntamento(a, est, viaggio(mezzo("64", "BUS", il(22, 14, 22), 32))))
        assertEquals("Via Nazionale 10, Roma", prima.single().luogo)
        assertEquals(prima, partenzeAppuntamenti(null, listOf(a), null, adesso, prima))
        Transitous.prova(spento = true)
        try {
            val qui = Punto(ovest.lat, ovest.lon)
            assertEquals(prima, partenzeAppuntamenti(null, listOf(a), qui, adesso, prima))
            assertTrue(partenzeAppuntamenti(null, listOf(a.copy(luogo = "Via Appia 1")), qui, adesso, prima).isEmpty())
            assertTrue("tolto dal calendario", partenzeAppuntamenti(null, emptyList(), qui, adesso, prima).isEmpty())
            // con le coordinate del calendario non serve cercare l'indirizzo: basta l'orario del telefono
            val conPosto = a.copy(lat = est.lat, lon = est.lon)
            val p = partenzeAppuntamenti(Orario(CittaFinta()), listOf(conPosto), qui, adesso, emptyList()).single()
            assertTrue(p.partenza in il(22, 14, 20)..il(22, 14, 55))
            assertTrue(leggiVai(p.apri)!!.arrivo.nome.startsWith("Via Nazionale 10"))
        } finally {
            Transitous.prova(spento = false)
        }
    }

    @Test
    fun indirizziDelCalendario() {
        assertEquals(listOf("Studio Rossi, Via Nazionale 10, 00184 Roma", "Via Nazionale 10, 00184 Roma"), proveIndirizzo("Studio Rossi\nVia Nazionale 10, 00184 Roma"))
        // "00184 Roma" da solo porterebbe nel posto sbagliato
        assertEquals(listOf("Via Nazionale 10, 00184 Roma"), proveIndirizzo("Via Nazionale 10, 00184 Roma"))
        assertEquals(listOf("Bar Rossi, Via Appia 1", "Via Appia 1"), proveIndirizzo("Bar Rossi, Via Appia 1"))
        assertTrue(proveIndirizzo("Roma, Italia").isEmpty())
        fun somiglia(cercato: String, trovato: String) = quantoSomiglia(cercato, Luogo(trovato, "Roma", 41.9, 12.5, TipoLuogo.INDIRIZZO))
        // un'altra via dall'altra parte della citta'
        assertEquals(0.0, somiglia("Via Ottaviano 20, Roma", "Via Ottavio, 20"), 0.0)
        assertEquals(1.0, somiglia("Via Ottaviano 20, Roma", "Via Ottaviano"), 0.0)
        assertEquals("una lettera sbagliata", 1.0, somiglia("via otaviano 20", "Via Ottaviano, 20"), 0.0)
        assertEquals(1.0, somiglia("V.le Regina Margherita 10, 00198 Roma RM", "Viale Regina Margherita, 10"), 0.0)
        assertEquals(1.0, somiglia("Ospedale San Camillo", "Azienda Ospedaliera San Camillo Forlanini"), 0.0)
        assertEquals(1.0, somiglia("Via del Corso 100", "Via del Corso"), 0.0)
        assertTrue(somiglia("Studio Rossi Via Nazionale 10", "Via Nazionale, 10") > 0.5)
        assertTrue(somiglia("Studio Rossi Via Nazionale 10", "Via Mario Rossi") < 0.5)
        assertTrue(somiglia("Sala riunioni 3, Roma", "Via della Sala") < 0.5)
    }

    /** L'ultima partenza buona e' davvero l'ultima: ci si arriva in tempo, un minuto dopo no. */
    @Test
    fun ultimoEArrivaEntroSonoEsatti() {
        val r = rete(il(22, 12, 0))
        val cerca = CercaLocale(r)
        for (minuti in listOf(0, 7, 13, 21, 38, 52)) {
            val entro = il(22, 9, minuti)
            val ultima = cerca.tragitti(ovest, collina, entro, true).maxOf { it.partenza }
            assertTrue(cerca.tragitti(ovest, collina, ultima - 1000, false).any { it.arrivo <= entro })
            assertTrue("dopo $minuti", cerca.tragitti(ovest, collina, ultima + 90_000, false).none { it.arrivo <= entro })
        }
        // i notturni non contano: si cercano solo i mezzi di sempre
        val diSera = CercaLocale(r, emptyList(), senzaNotturni = true)
        val ultimo = diSera.ultimo(ovest, est, il(22, 18, 30), il(23, 3, 0), 40 * 60)!!
        assertTrue(ultimo.mezzi.none { eNotturno(it) })
        assertTrue(diSera.tragitti(ovest, est, ultimo.partenza + 60_000, false).none { it.partenza <= il(23, 3, 0) && it.durata <= 40 * 60 })
    }

    @Test
    fun ilTuoMese() {
        val t0 = il(22, 10, 0)
        var d: Diario = emptyMap()
        d = diarioConLinee(d, listOf("MEA", "64"), t0)
        // la stessa linea piu' volte in un giorno conta una volta
        d = diarioConLinee(d, listOf("64"), t0 + 3600_000)
        d = diarioConLinee(d, listOf("64"), il(23, 10, 0))
        d = diarioConFermata(d, "701", t0)
        d = diarioConFermata(d, "701", t0 + 60_000)
        d = diarioConRicerca(d, t0)
        val s = Seguimento("701", "Ovest", "k", "64", "64", "EST", 0, t0 / 1000 + 20 * 60, true, t0, t0, aPiedi = 5)
        assertEquals("il mezzo non e' ancora passato", d, diarioConViaggio(d, s, t0))
        d = diarioConViaggio(d, s, t0 + 21 * 60_000)
        val m = d.getValue("2026-12")
        assertEquals(mapOf("MEA" to 1, "64" to 2), m.linee)
        assertEquals(1, m.viaggi)
        assertEquals("20 minuti meno i 5 a piedi", 15, m.minutiAttesa)
        assertEquals(setOf(22, 23), m.giorni)
        assertEquals(d, CodificaDiario.leggi(CodificaDiario.scrivi(d)))
        val r = riassuntoMese(d, "2026-12", Orario(CittaFinta()), mapOf("701" to "Lavoro"))
        assertEquals("Dicembre 2026", r.titolo)
        assertEquals(listOf("Linea 64", "Metro A"), r.linee.map { it.nome })
        assertEquals("2 giorni", r.linee.first().valore)
        assertEquals("Lavoro", r.fermate.single().nome)
        assertNull(r.vuoto)
        assertNotNull(riassuntoMese(emptyMap(), "2026-12", null).vuoto)
        // un mese nuovo: quello di prima resta, senza le note di servizio
        val gennaio = diarioConLinee(d, listOf("64"), istanteARoma(2027, 1, 3, 10, 0))
        assertEquals(listOf("2027-01", "2026-12"), mesiDelDiario(gennaio, istanteARoma(2027, 1, 3, 10, 0)))
        assertTrue(gennaio.getValue("2026-12").visti.isEmpty())
    }
}
