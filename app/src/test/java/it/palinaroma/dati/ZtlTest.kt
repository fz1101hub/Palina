package it.palinaroma.dati

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Le ZTL: gli orari dalla pagina vera di Roma Mobilita' (22 dicembre 2026), le domeniche ecologiche dalle notizie vere. */
class ZtlTest {
    private fun risorsa(nome: String) = javaClass.classLoader!!.getResource(nome)!!.readText()

    private val pagina: OrariZtl by lazy {
        val o = Json.leggi(risorsa("ztl-pagina.json")).comeOggetto()
        leggiOrariZtl(o.oggetto("content")!!.testo("rendered")!!, giornoARoma(istanteARoma(2026, 12, 22, 9, 10)))
    }
    private val notizie: List<NotiziaTraffico> by lazy { leggiNotizieTraffico(risorsa("ztl-notizie.json")) }

    private fun attiva(o: OrariZtl, z: ZonaZtl, mese: Int, giorno: Int, ora: Int, minuto: Int, anno: Int = 2026): String? =
        o.attivaFino(z, istanteARoma(anno, mese, giorno, ora, minuto))?.let { oraARoma(it) }

    @Test
    fun laPaginaVeraDiceGliOrariAbituali() {
        assertTrue(pagina.letti)
        assertNull(pagina.avviso)
        for (z in ZonaZtl.entries) assertEquals(z.name, ORARI_ZTL_ABITUALI.fasce[z]!!.toSet(), pagina.fasce[z]!!.toSet())
    }

    @Test
    fun aNataleCentroETridenteFinoAlle20() {
        assertEquals(1, pagina.eccezioni.size)
        // domenica 20 dicembre e Santo Stefano: attive, fino alle 20
        assertEquals("20:00", attiva(pagina, ZonaZtl.CENTRO_GIORNO, 12, 20, 12, 0))
        assertEquals("20:00", attiva(pagina, ZonaZtl.TRIDENTE, 12, 26, 19, 59))
        assertNull(attiva(pagina, ZonaZtl.CENTRO_GIORNO, 12, 26, 20, 0))
        // Natale: libere
        assertNull(attiva(pagina, ZonaZtl.CENTRO_GIORNO, 12, 25, 12, 0))
        // domenica 27: di nuovo gli orari di sempre
        assertNull(attiva(pagina, ZonaZtl.CENTRO_GIORNO, 12, 27, 12, 0))
        assertEquals("18:00", attiva(pagina, ZonaZtl.CENTRO_GIORNO, 12, 28, 12, 0))
    }

    @Test
    fun leNotturneContanoAncheDopoMezzanotte() {
        // sabato all'una: e' la notte di venerdi'
        assertEquals("03:00", attiva(pagina, ZonaZtl.CENTRO_NOTTE, 11, 21, 1, 0))
        assertEquals("03:00", attiva(pagina, ZonaZtl.CENTRO_NOTTE, 11, 22, 2, 59))
        assertNull(attiva(pagina, ZonaZtl.CENTRO_NOTTE, 11, 23, 1, 0))
        // venerdi' 25 dicembre: il Centro no (festivo), Trastevere si' (anche se festivo)
        assertNull(attiva(pagina, ZonaZtl.CENTRO_NOTTE, 12, 25, 23, 30))
        assertEquals("03:00", attiva(pagina, ZonaZtl.TRASTEVERE_NOTTE, 12, 25, 23, 30))
        // mercoledi': solo da maggio a ottobre, mai ad agosto
        assertNull(attiva(pagina, ZonaZtl.SAN_LORENZO, 4, 22, 22, 0))
        assertEquals("03:00", attiva(pagina, ZonaZtl.SAN_LORENZO, 5, 20, 22, 0))
        assertNull(attiva(pagina, ZonaZtl.SAN_LORENZO, 8, 21, 22, 0))
    }

    @Test
    fun quandoRipartono() {
        // domenica 27 dicembre alle 2: il Centro riparte lunedi' alle 6:30
        assertEquals(istanteARoma(2026, 12, 28, 6, 30), pagina.prossima(ZonaZtl.CENTRO_GIORNO, istanteARoma(2026, 12, 27, 10, 0)))
        // venerdi' primo gennaio 2027 e' festa: il giorno del Centro salta a sabato alle 14
        assertEquals(istanteARoma(2027, 1, 2, 14, 0), pagina.prossima(ZonaZtl.CENTRO_GIORNO, istanteARoma(2026, 12, 31, 19, 0)))
    }

    @Test
    fun unaPaginaCheNonSiCapisceLasciaGliOrariAbituali() {
        val o = leggiOrariZtl("<p>Orari ZTL &#8211; Pasqua 2027</p><p>Dal 25 marzo le ZTL seguono orari particolari in tutto il centro della citta.</p><p>La ZTL Tridente (A1) è interdetta ai veicoli: 7.00-20.00 da lunedì a venerdì (esclusi i festivi)</p>", giornoARoma(istanteARoma(2027, 3, 20, 9, 0)))
        assertFalse(o.letti)
        assertNotNull(o.avviso)
        assertEquals(420, o.fasce[ZonaZtl.TRIDENTE]!!.single().da)
        assertEquals(ORARI_ZTL_ABITUALI.fasce[ZonaZtl.CENTRO_GIORNO], o.fasce[ZonaZtl.CENTRO_GIORNO])
    }

    @Test
    fun dentroIConfini() {
        fun zone(lat: Double, lon: Double) = ZonaZtl.entries.filter { dentroZtl(it, lat, lon) }.toSet()
        // piazza Navona, piazza di Spagna, Santa Maria in Trastevere, Termini, San Lorenzo, Testaccio, San Pietro, Eur
        assertEquals(setOf(ZonaZtl.CENTRO_GIORNO, ZonaZtl.CENTRO_NOTTE), zone(41.8992, 12.4731))
        assertTrue(ZonaZtl.TRIDENTE in zone(41.9057, 12.4800))
        assertEquals(setOf(ZonaZtl.TRASTEVERE_GIORNO, ZonaZtl.TRASTEVERE_NOTTE), zone(41.8895, 12.4697))
        assertEquals(emptySet<ZonaZtl>(), zone(41.9010, 12.5018))
        assertEquals(setOf(ZonaZtl.SAN_LORENZO), zone(41.8975, 12.5165))
        assertEquals(setOf(ZonaZtl.TESTACCIO), zone(41.8790, 12.4745))
        assertEquals(emptySet<ZonaZtl>(), zone(41.9022, 12.4539))
        assertTrue(dentroFasciaVerde(41.9010, 12.5018))
        assertTrue(dentroFasciaVerde(41.8650, 12.5300))
        assertFalse(dentroFasciaVerde(41.7300, 12.2800))
        assertFalse(dentroZtl(ZonaZtl.CENTRO_GIORNO, Double.NaN, 12.4))
    }

    @Test
    fun leDomenicheEcologicheDalleNotizie() {
        // il 16 settembre: tutte e cinque le date della stagione
        fun giorni(o: Long, fino: Long) = blocchiTraffico(notizie.filter { it.pubblicata <= fino }, o).map { it.giorno.toString() }
        val settembre = istanteARoma(2026, 9, 17, 12, 0)
        assertEquals(listOf("2026-11-15", "2026-12-06", "2027-01-24", "2027-02-21", "2027-03-21"), giorni(settembre, settembre))
        // il 6 dicembre il pomeriggio cominciava alle 17:30 (Lazio in casa): lo dice la notizia del giorno
        val sei = blocchiTraffico(notizie, istanteARoma(2026, 12, 6, 14, 30)).first()
        assertEquals("2026-12-06", sei.giorno.toString())
        assertEquals(listOf(450 to 750, 1050 to 1230), sei.fasce)
        assertTrue(sei.confermato)
        // dopo l'ultima fascia non serve piu'
        assertEquals("2027-01-24", blocchiTraffico(notizie, istanteARoma(2026, 12, 6, 20, 31)).first().giorno.toString())
        // il 22 febbraio 2026 finiva alle 19 (la Roma in casa), il 29 marzo gli orari soliti
        val febbraio = blocchiTraffico(notizie, istanteARoma(2026, 2, 22, 8, 0)).first()
        assertEquals(listOf(450 to 750, 960 to 1140), febbraio.fasce)
        assertEquals(listOf(450 to 750, 990 to 1230), blocchiTraffico(notizie, istanteARoma(2026, 3, 29, 8, 0)).first().fasce)
    }

    @Test
    fun domenicaRinviataESmog() {
        val adesso = istanteARoma(2027, 1, 20, 12, 0)
        fun n(titolo: String, testo: String = "") = NotiziaTraffico(titolo, testo, "", adesso - 3600_000, adesso - 3600_000)
        assertEquals("2027-02-21", blocchiTraffico(listOf(n("Rinviata la domenica ecologica del 24 gennaio")), adesso).first().giorno.toString())
        assertNotNull(avvisoSmog(listOf(n("Smog, domani blocco dei veicoli più inquinanti")), adesso))
        assertNull(avvisoSmog(listOf(n("A Vigna Pia una strada scolastica con vernici mangia smog")), adesso))
        assertNull(avvisoSmog(listOf(n("Smog, domani blocco dei veicoli più inquinanti")), adesso + 4 * 24 * 3600_000L))
    }

    @Test
    fun laSchermataEChiArrivaInAuto() {
        val lunedi = istanteARoma(2027, 1, 18, 17, 0)
        val s = schermataZtl(SituazioneZtl(pagina, blocchiTraffico(emptyList(), lunedi), null), Punto(41.8992, 12.4731), lunedi)
        assertEquals("Attiva fino alle 18:00", s.schede.first { it.codice == "centro" }.stato)
        assertEquals("Non attiva · venerdì dalle 21:30", s.schede.first { it.codice == "sanlorenzo" }.stato)
        assertEquals("Qui sei nella ZTL Centro Storico: attiva fino alle 18:00.", s.qui)
        assertEquals("Domenica ecologica il 24 gennaio", s.bloccoTitolo)
        assertFalse(s.bloccoVicino)
        assertTrue(s.contorni.count { it.attiva } >= 3)
        assertEquals("L'arrivo è nella ZTL Centro Storico, attiva fino alle 18:00: in auto non ci puoi entrare senza permesso.", ztlAllArrivo(pagina, 41.8992, 12.4731, lunedi))
        assertNull(ztlAllArrivo(pagina, 41.8992, 12.4731, istanteARoma(2027, 1, 18, 19, 0)))
        assertNotNull(ztlAllArrivo(pagina, 41.8992, 12.4731, istanteARoma(2027, 1, 22, 21, 0)))
        val b = blocchiTraffico(emptyList(), lunedi)
        assertNotNull(bloccoPerIlViaggio(b, istanteARoma(2027, 1, 24, 10, 0)))
        assertNull(bloccoPerIlViaggio(b, istanteARoma(2027, 1, 24, 21, 0)))
        assertEquals(istanteARoma(2027, 1, 23, 19, 0), avvisiBlocco(b, lunedi).first().alleMs)
    }
}
