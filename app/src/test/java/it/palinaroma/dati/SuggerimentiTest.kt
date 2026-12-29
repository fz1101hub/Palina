package it.palinaroma.dati

import it.palinaroma.ponte.CasaPolso
import it.palinaroma.ponte.CodificaCasa
import it.palinaroma.ponte.CodificaOrologio
import it.palinaroma.ponte.TabelloneOrologio
import it.palinaroma.ponte.casaDiEsempio
import it.palinaroma.ponte.viaggioCasa
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** La 0.40: pulsanti della Home, consigli alla fermata, cambi stretti, il treno a colpo d'occhio, casa dal polso. */
class SuggerimentiTest {
    private val adessoMs = istanteARoma(2026, 12, 29, 10, 0)
    private val adesso = adessoMs / 1000

    // --- i pulsanti della Home

    @Test
    fun pulsantiDellaHome() {
        val s = SceltaPulsanti()
        assertEquals(listOf("stato", "rete", "mappa", "timbra"), TastiHome.inHome(s, emptySet()))
        assertEquals(listOf("stato", "rete", "mappa"), TastiHome.inHome(s, setOf("timbra", "mese")))
        assertFalse("mese" in TastiHome.inAltro(s, setOf("timbra", "mese")))
        assertEquals(TastiHome.TUTTI.size, TastiHome.voci(s).size)
        // acceso: va in fondo a quelli in Home
        val conVolo = TastiHome.mostra(s, "volo", true)
        assertEquals("volo", TastiHome.inHome(conVolo, emptySet()).last())
        val prima = TastiHome.sposta(TastiHome.sposta(conVolo, "volo", su = true), "volo", su = true)
        assertEquals(listOf("stato", "rete", "volo", "mappa", "timbra"), TastiHome.inHome(prima, emptySet()))
        assertEquals(prima, TastiHome.sposta(prima, "stato", su = true))
        assertEquals(prima, CodificaPulsanti.leggi(CodificaPulsanti.scrivi(prima)))
        val senza = TastiHome.mostra(prima, "stato", false)
        assertEquals(listOf("rete", "volo", "mappa", "timbra"), TastiHome.inHome(senza, emptySet()))
        assertTrue("stato" in TastiHome.inAltro(senza, emptySet()))
        assertEquals(listOf("mappa", "rete", "volo", "timbra"), TastiHome.inHome(TastiHome.conOrdine(senza, listOf("mappa", "rete", "stato", "volo")), emptySet()))
        // tutti nascosti: resta solo "Altro"
        assertEquals(emptyList<String>(), TastiHome.inHome(TastiHome.TUTTI.fold(s) { v, c -> TastiHome.mostra(v, c, false) }, emptySet()))
    }

    @Test
    fun pulsantiDiUnaVersioneDiversa() {
        // "volo" non c'era ancora: finisce in "Altro"; uno che non c'e' piu' sparisce
        val s = CodificaPulsanti.leggi("""{"ordine":["rete","vecchio","stato"],"nascosti":["stato","vecchio"]}""")
        assertEquals(listOf("rete", "mappa", "timbra"), TastiHome.inHome(s, emptySet()))
        assertTrue("volo" in TastiHome.inAltro(s, emptySet()))
        assertEquals(TastiHome.TUTTI.toSet(), s.ordine.toSet())
        assertEquals(SceltaPulsanti(), CodificaPulsanti.leggi("{rotto"))
        assertEquals(SceltaPulsanti(), CodificaPulsanti.leggi(null))
    }

    // --- questo e' pieno

    private fun arrivo(vararg passaggi: Pair<Int, Int?>) =
        Arrivo("64", "64", 0, "Termini", passaggi.map { (minuti, pieno) -> Passaggio(adesso + minuti * 60, "c$minuti", true, affollamento = pieno) })

    @Test
    fun aspettoIlProssimo() {
        assertEquals("Questo è pieno: il prossimo passa 4 min dopo (posti liberi).", aspettaIlProssimo(arrivo(2 to 5, 6 to 1), adesso))
        assertEquals("Questo non fa salire: il prossimo passa 4 min dopo (pochi posti).", aspettaIlProssimo(arrivo(2 to 6, 6 to 2), adesso))
        assertEquals("Qui si sta in piedi: il prossimo passa 5 min dopo (posti liberi).", aspettaIlProssimo(arrivo(2 to 3, 7 to 0), adesso))
        assertEquals("Questo è pieno: il prossimo passa 3 min dopo.", aspettaIlProssimo(arrivo(2 to 4, 5 to null), adesso))
        // troppo lontano, pieno anche lui, o non si sa niente del primo
        assertNull(aspettaIlProssimo(arrivo(2 to 5, 20 to 1), adesso))
        assertNull(aspettaIlProssimo(arrivo(2 to 5, 5 to 5), adesso))
        assertNull(aspettaIlProssimo(arrivo(2 to 5, 9 to null), adesso))
        assertNull(aspettaIlProssimo(arrivo(2 to null, 5 to 1), adesso))
        assertNull(aspettaIlProssimo(arrivo(2 to 1, 5 to 1), adesso))
        assertNull(aspettaIlProssimo(arrivo(2 to 5), adesso))
        try {
            assertTrue(rigaArrivo(arrivo(2 to 5, 6 to 1), adesso).consiglio.isNotEmpty())
            OpzioniFermata.suggerimenti = false
            assertEquals("", rigaArrivo(arrivo(2 to 5, 6 to 1), adesso).consiglio)
        } finally {
            OpzioniFermata.suggerimenti = true
        }
    }

    // --- fai prima a piedi

    /** Una strada da ovest a est con una fermata ogni 400 metri; il 10 e il 20 la fanno tutta, da due paline a 300 metri. */
    private val giorno = LocalDate(2026, 12, 29)
    private fun linea(id: String, tipo: Int = 3) = Linea(id, id, "", tipo, "", "")
    private fun fermata(id: String, nome: String, metri: Double, nord: Double = 0.0) = Fermata(id, id, nome, 41.9 + nord / 111_320.0, 12.4 + metri / 82_860.0)
    private val strada = (0..7).map { fermata("s$it", "Via $it", it * 400.0) }
    private val altra = fermata("a0", "Altra", 0.0, nord = 300.0)
    private val lontana = fermata("z", "Lontana", 0.0, nord = -3000.0)

    private fun rete(vararg schemi: SchemaLinea) = ReteOraria(giorno, istanteARoma(2026, 12, 29, 0, 0), strada + altra + lontana, schemi.toList())
    private fun schema(l: Linea, fermate: List<Int>, minuti: List<Int>, partenze: List<Int>) =
        SchemaLinea(l, 0, "Fine", fermate.toIntArray(), IntArray(fermate.size) { it * 120 }, IntArray(30) { (fermate.size - 1) * 120 }, partenze.map { it * 60 }.toIntArray())
            .also { check(minuti.isEmpty()) }

    @Test
    fun faiPrimaAPiedi() {
        val dieci = schema(linea("10"), (0..7).toList(), emptyList(), listOf(600, 618, 638))
        val venti = schema(linea("20"), listOf(8, 1, 2, 3, 4, 5, 6, 7), emptyList(), listOf(601, 607, 613))
        val r = rete(dieci, venti)
        val attesa = Arrivo("10", "10", 0, "Fine", listOf(Passaggio(adesso + 18 * 60, "x", true)))
        assertEquals(listOf(attesa), attesePerConsiglio(listOf(attesa), emptySet(), adesso))
        assertEquals(listOf("a0"), fermateIntorno(r, strada[0], listOf("s0")).filter { it == "a0" })
        val vicine = mapOf("a0" to listOf(Arrivo("20", "20", 0, "Fine", listOf(Passaggio(adesso + 2 * 60, "y", true), Passaggio(adesso + 7 * 60, "z", true)))))
        val c = consiglioPiedi(r, strada[0], listOf("s0"), listOf(attesa), vicine, adessoMs)
        assertNotNull(c)
        // cinque minuti e mezzo a piedi: quello tra 2 minuti e' perso, si prende quello tra 7
        assertEquals("Qui aspetti 18 min (10). A 6 min a piedi, da Altra, parti tra 7 min (20): a Via 7 arrivi 11 min prima.", c!!.testo)
        assertEquals("a0", c.fermataId)
        assertEquals("20", c.lineaId)
        assertEquals(11, c.guadagno)
        // solo da orario, o cancellato: non si manda nessuno a piedi
        val daOrario = mapOf("a0" to listOf(Arrivo("20", "20", 0, "Fine", listOf(Passaggio(adesso + 7 * 60, "z", false)))))
        assertNull(consiglioPiedi(r, strada[0], listOf("s0"), listOf(attesa), daOrario, adessoMs))
        // cinque minuti prima di quello che si aspetta: non basta a guadagnare
        val tardi = mapOf("a0" to listOf(Arrivo("20", "20", 0, "Fine", listOf(Passaggio(adesso + 15 * 60, "z", true)))))
        assertNull(consiglioPiedi(r, strada[0], listOf("s0"), listOf(attesa), tardi, adessoMs))
        // una linea che va da un'altra parte
        val altrove = rete(dieci, schema(linea("20"), listOf(8, 9), emptyList(), listOf(601, 607, 613)))
        assertNull(consiglioPiedi(altrove, strada[0], listOf("s0"), listOf(attesa), vicine, adessoMs))
    }

    @Test
    fun faiPrimaConLaMetro() {
        // la metro in tempo reale non c'e': si prende dall'orario, con il tempo di scendere ai binari
        val r = rete(schema(linea("10"), (0..7).toList(), emptyList(), listOf(600, 625)), schema(linea("MEA", 1), listOf(8, 3, 7), emptyList(), (600..700 step 5).toList()))
        val attesa = Arrivo("10", "10", 0, "Fine", listOf(Passaggio(adesso + 25 * 60, "x", true)))
        val c = consiglioPiedi(r, strada[0], listOf("s0"), listOf(attesa), emptyMap(), adessoMs)!!
        assertTrue(c.testo, "parti tra 10 min (Metro A)" in c.testo)
        assertEquals(25, c.guadagno)
    }

    @Test
    fun quandoGuardareIntorno() {
        fun a(id: String, minuti: Int, avviso: String? = null, direzione: Int? = 0) = Arrivo(id, id, direzione, "", listOf(Passaggio(adesso + minuti * 60, id, true, avviso)))
        // passa qualcos'altro subito: non si sa cosa aspetta
        assertEquals(0, attesePerConsiglio(listOf(a("10", 18), a("20", 3)), emptySet(), adesso).size)
        // la linea fissata si', anche se passa altro
        assertEquals(listOf("10"), attesePerConsiglio(listOf(a("10", 18), a("20", 3)), setOf("10"), adesso).map { it.lineaId })
        assertEquals(0, attesePerConsiglio(listOf(a("10", 18), a("20", 30)), setOf("30"), adesso).size)
        assertEquals(0, attesePerConsiglio(listOf(a("10", 18, "soppresso"), a("C:5", 20), a("30", 20, direzione = null), a("40", 90)), emptySet(), adesso).size)
    }

    // --- i cambi

    private fun tappa(f: Fermata) = Tappa(f.nome, f.lat, f.lon, "it-Lazio-Rome_" + f.id, null, null, null, null)
    private fun tratto(linea: String, modo: String, da: Fermata, a: Fermata, parte: Long, arriva: Long, reale: Boolean = false) = Tratto(
        modo, parte, arriva, parte, arriva, reale, ((arriva - parte) / 1000).toInt(), null, tappa(da), tappa(a), linea, "", null, "", emptyList(), emptyList(), emptyList(), false, emptyList(),
        "corsa$linea", "", if (modo == "WALK") "" else "it-Lazio-Rome_$linea", 0,
    )
    private fun min(m: Int) = adessoMs + m * 60_000L
    private fun viaggio(sceso: Int, sale: Int, aPiedi: Int = 0, modoDopo: String = "BUS", reale: Boolean = false): Tragitto {
        val tratti = listOfNotNull(
            tratto("10", "BUS", strada[0], strada[3], min(5), min(sceso), reale),
            if (aPiedi > 0) tratto("", "WALK", strada[3], strada[4], min(sceso), min(sceso + aPiedi)) else null,
            tratto("20", modoDopo, strada[4], strada[7], min(sale), min(sale + 10), reale),
        )
        return Tragitto(min(5), min(sale + 10), (sale + 5) * 60, 1, tratti)
    }

    @Test
    fun cambiStretti() {
        fun guarda(t: Tragitto, d: DatiAffidabilita? = null, dopo: Long? = min(60)) = cambiDaGuardare(t, d, adessoMs) { dopo }.singleOrNull()
        assertNull(guarda(viaggio(20, 32)))
        val stretto = guarda(viaggio(20, 23))!!
        assertEquals(LivelloCambio.STRETTO, stretto.livello)
        assertEquals(1, stretto.tratto)
        assertEquals("Cambio stretto a Via 4: 3 min", stretto.breve)
        assertEquals("Cambio stretto: hai 3 minuti di margine. Se lo perdi, il prossimo 20 è alle 11:00.", stretto.testo)
        // a piedi i minuti se ne vanno
        val rischio = guarda(viaggio(20, 23, aPiedi = 2))!!
        assertEquals(LivelloCambio.RISCHIO, rischio.livello)
        assertEquals(1, rischio.margine)
        assertEquals(2, rischio.tratto)
        // quello dopo passa subito, e la metro passa sempre: non e' un guaio
        assertNull(guarda(viaggio(20, 23), dopo = min(28)))
        assertNull(guarda(viaggio(20, 23, modoDopo = "SUBWAY")))
        // senza sapere quando passa quello dopo si dice lo stesso, ma senza inventare
        assertEquals("Cambio stretto: hai 3 minuti di margine.", guarda(viaggio(20, 23), dopo = null)!!.testo)
        // col tempo reale si e' piu' sicuri
        assertNotNull(guarda(viaggio(20, 24)))
        assertNull(guarda(viaggio(20, 24, reale = true)))
    }

    @Test
    fun cambiConIRitardiTipici() {
        fun dati(ritardo: Int, oltre: Int) = leggiAffidabilita("""{"v":1,"aggiornato":1,"giorni":20,"linee":{"10":{"F09":[400,$ritardo,80,$oltre]},"20":{"F09":[400,0,95,1]}}}""")
        val t = viaggio(20, 24)
        val puntuale = probabilitaPer(t, dati(0, 1))
        val inRitardo = probabilitaPer(t, dati(240, 30))
        assertTrue("$puntuale", puntuale > 0.9)
        assertTrue("$inRitardo", inRitardo < 0.65)
        assertEquals(LivelloCambio.RISCHIO, cambiDaGuardare(t, dati(240, 30), adessoMs) { null }.single().livello)
        assertTrue(cambiDaGuardare(t, dati(0, 1), adessoMs) { null }.isEmpty())
        // sulla carta e nel dettaglio
        val c = cambiDaGuardare(t, dati(240, 30), adessoMs) { null }
        val carta = cartaTragitto(t, adessoMs, cambi = mapOf(t.chiave to c))
        assertEquals("Cambio a rischio a Via 4: 4 min", carta.cambio)
        assertTrue(carta.cambioARischio && "Cambio a rischio" in carta.perVoce)
        assertEquals(listOf(null, c.single().testo), dettaglioTragitto(t, cambi = c).blocchi.map { it.cambio })
        assertNull(cartaTragitto(t, adessoMs).cambio)
    }

    private fun probabilitaPer(t: Tragitto, d: DatiAffidabilita?): Double =
        cambiDaGuardare(t, d, adessoMs) { null }.singleOrNull()?.let { it.riesce / 100.0 } ?: 1.0

    @Test
    fun laCorsaDopo() {
        val r = rete(schema(linea("20"), listOf(3, 4, 5, 6, 7), emptyList(), listOf(610, 620, 640)), schema(linea("20"), listOf(5, 4, 3), emptyList(), listOf(621)))
        // parte da Via 4 alle 10:22; quella dopo e' delle 10:42 (nell'altra direzione ce n'e' una alle 10:23)
        val t = tratto("20", "BUS", strada[4], strada[7], min(22), min(32))
        assertEquals("10:42", oraARoma(corsaDopo(r, t)!!))
        assertNull(corsaDopo(r, tratto("20", "BUS", strada[4], strada[7], min(42), min(52))))
        assertNull(corsaDopo(r, t.copy(lineaId = "it-trenitalia_FL1")))
    }

    // --- il treno a colpo d'occhio

    private val treno = MioTreno("t1", "S1", "Acilia", "F:ROMALIDO", "Metromare", 0, "Porta San Paolo", 11 * 60, Promemoria.FERIALI)

    @Test
    fun ilTrenoAColpoDOcchio() {
        val parte = istanteARoma(2026, 12, 29, 11, 0)
        val voci = prossimeVociTreno(listOf(treno), emptyList(), adessoMs)
        assertEquals(listOf(parte, istanteARoma(2026, 12, 30, 11, 0), istanteARoma(2026, 12, 31, 11, 0)), voci.map { it.parte })
        val presto = vistaTreno(voci, parte - 90 * 60_000)!!
        assertEquals("Oggi", presto.giorno)
        assertEquals("Metromare delle 11:00", presto.titolo)
        assertEquals("da Acilia verso Porta San Paolo", presto.sotto)
        assertEquals("attesa", presto.codice)
        // a un'ora e nessuno ha guardato: lo si dice
        assertEquals("vecchio", vistaTreno(voci, parte - 30 * 60_000)!!.codice)
        val p = PartenzaTransitous("c", "F:ROMALIDO", "Metromare", 0, "Porta San Paolo", parte + 6 * 60_000, parte, true, false, "S1")
        val n = notiziaTreno(treno, parte, listOf(p), null, null)
        assertEquals(6, n.ritardo)
        val visto = conNotizia(listOf(treno), voci, n, parte - 30 * 60_000)
        val v = vistaTreno(visto, parte - 28 * 60_000)!!
        assertEquals("ritardo", v.codice)
        assertEquals("+6 min", v.stato)
        assertEquals("6 min di ritardo: parte alle 11:06.", v.testo)
        assertEquals("Guardato alle 10:30.", v.guardato)
        assertEquals("vecchio", vistaTreno(visto, parte + 5 * 60_000)!!.codice)
        // "In orario" non si ripete sotto
        val puntuale = notiziaTreno(treno, parte, listOf(p.copy(orario = parte)), null, null)
        assertEquals("", vistaTreno(conNotizia(listOf(treno), voci, puntuale, parte - 30 * 60_000), parte - 28 * 60_000)!!.testo)
        // e' in ritardo: alle 11:07 si parla ancora di lui, alle 11:09 di quello di domani
        assertEquals("Oggi", vistaTreno(visto, parte + 7 * 60_000)!!.giorno)
        assertEquals("Domani", vistaTreno(visto, parte + 9 * 60_000)!!.giorno)
        assertEquals(visto, CodificaVociTreno.leggi(CodificaVociTreno.scrivi(visto)))
        assertEquals(emptyList<VoceTreno>(), CodificaVociTreno.leggi("{"))
        assertNull(vistaTreno(emptyList(), adessoMs))
        // appena guardato non si richiede; quello di domani e' presto
        assertEquals(0, vociDaGuardare(listOf(treno), visto, parte - 29 * 60_000, 4 * 60_000).size)
        assertEquals(listOf(parte), vociDaGuardare(listOf(treno), visto, parte - 20 * 60_000, 4 * 60_000).map { it.parte })
        assertEquals(0, vociDaGuardare(listOf(treno), voci, parte - 5 * 3600_000, 4 * 60_000).size)
        // spento o tolto: sparisce
        assertEquals(0, prossimeVociTreno(listOf(treno.copy(attivo = false)), visto, adessoMs).size)
    }

    // --- al polso

    @Test
    fun alPolso() {
        val voci = prossimeVociTreno(listOf(treno), emptyList(), adessoMs)
        val t = TabelloneOrologio(adessoMs, emptyList(), null, voci, casa = true)
        assertEquals(t, CodificaOrologio.leggi(CodificaOrologio.scrivi(t)))
        // un telefono con la versione di prima non li manda
        val vecchio = CodificaOrologio.leggi("""{"v":1,"creato":5,"fermate":[]}""")!!
        assertEquals(emptyList<VoceTreno>(), vecchio.treni)
        assertFalse(vecchio.casa)
        val c = casaDiEsempio(adessoMs)
        assertEquals(c, CodificaCasa.leggi(CodificaCasa.scrivi(c)))
        val senza = CasaPolso(1, emptyList(), "Sei già a casa, o quasi.")
        assertEquals(senza, CodificaCasa.leggi(CodificaCasa.scrivi(senza)))
        assertNull(CodificaCasa.leggi("rotto"))
        val v = viaggioCasa(viaggio(20, 24, aPiedi = 1), adessoMs)
        assertEquals("Esci alle 10:05", v.esci)
        assertEquals("a casa alle 10:34 · 29 min", v.arrivo)
        assertEquals(listOf("10", "20"), v.pezzi.map { it.nome })
    }
}
