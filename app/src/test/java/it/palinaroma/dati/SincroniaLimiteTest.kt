package it.palinaroma.dati

import it.palinaroma.ponte.Discesa
import it.palinaroma.ponte.DURATA_MASSIMA_MS
import it.palinaroma.ponte.DURATA_MASSIMA_VIAGGIO_MS
import it.palinaroma.ponte.FermataOrologio
import it.palinaroma.ponte.RigaOrologio
import it.palinaroma.ponte.Seguimento
import it.palinaroma.ponte.TabelloneOrologio
import it.palinaroma.ponte.finito
import it.palinaroma.ponte.ricalcola
import it.palinaroma.ponte.tabelloneDaTenere
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** I casi limite della sincronizzazione trovati nella revisione della 0.33: app chiusa a meta', file rovinati, dispositivi fermi. */
class SincroniaLimiteTest {
    private class Cartella : CartellaUtente {
        val file = LinkedHashMap<String, String>()
        override fun leggi(nome: String) = file[nome]
        override fun scrivi(nome: String, testo: String) {
            file[nome] = testo
        }
        override fun elenco() = file.keys.toList()
        override fun cancella(nome: String) {
            file.remove(nome)
        }
    }

    private val t0 = 1_793_700_000_000L
    private fun android(c: Cartella) = MotoreSincronia(c, InfoDispositivo("aaaa", "Pixel 7", "android"))
    private fun iphone(c: Cartella) = MotoreSincronia(c, InfoDispositivo("bbbb", "iPhone", "ios"))
    private fun luogo(nome: String) = Luogo(nome, "Roma", 41.9, 12.5, TipoLuogo.INDIRIZZO)

    @Test
    fun laModificaFattaDuranteLInvioRestaDaMandare() {
        val m = android(Cartella())
        m.avvia(VistaUtente(preferiti = setOf("70078")), t0)
        assertTrue(m.daInviare("Google Drive", t0 + 400))
        val mandata = m.improntaDati()
        // mentre il file parte, l'utente aggiunge una preferita
        m.registra(VistaUtente(preferiti = setOf("70078", "05000")), t0 + 100)
        m.inviato("Google Drive", mandata, t0 + 200)
        assertTrue(m.daInviare("Google Drive", t0 + 400))
        m.inviato("Google Drive", m.improntaDati(), t0 + 300)
        assertFalse(m.daInviare("Google Drive", t0 + 400))
        // ogni canale ha il suo
        assertTrue(m.daInviare("iCloud", t0 + 400))
    }

    @Test
    fun unioneNonAncoraScrittaNelleImpostazioni() {
        val c = Cartella()
        val m = android(c)
        val prima = VistaUtente(preferiti = setOf("70078"))
        m.avvia(prima, t0)
        val altro = iphone(Cartella())
        altro.avvia(VistaUtente(preferiti = setOf("05000")), t0 + 10)
        assertEquals(setOf("70078", "05000"), m.riceviTesti(listOf(altro.fileDaInviare(t0 + 20)), "Google Drive", t0 + 30)?.preferiti)
        // l'app si chiude prima di scrivere le impostazioni: alla riapertura hanno ancora i dati di prima
        val dopo = android(c)
        assertEquals(setOf("70078", "05000"), dopo.avvia(prima, t0 + 1000)?.preferiti)
        assertEquals(setOf("70078", "05000"), vista(dopo.dati).preferiti)
        // scritte: una preferita tolta davvero resta tolta
        dopo.applicata()
        val ancora = android(c)
        assertNull(ancora.avvia(prima, t0 + 2000))
        assertEquals(setOf("70078"), vista(ancora.dati).preferiti)
    }

    @Test
    fun ilFileRovinatoRipartedallaCopiaDelGiorno() {
        val c = Cartella()
        val m = android(c)
        m.avvia(VistaUtente(preferiti = setOf("70078", "05000")), t0)
        m.registra(VistaUtente(preferiti = setOf("70078")), t0 + 1000)
        // il giorno dopo si fa la copia, con la cancellazione
        android(c).avvia(VistaUtente(preferiti = setOf("70078")), t0 + 26 * 3600_000L)
        val nomeDati = c.file.keys.first { !it.startsWith("copia-") && it != "stato-sincronia.json" }
        c.file[nomeDati] = "{\"rotto"
        val nuovo = android(c)
        nuovo.avvia(VistaUtente(preferiti = setOf("70078")), t0 + 27 * 3600_000L)
        assertEquals(setOf("70078"), vista(nuovo.dati).preferiti)
        // la preferita cancellata non torna da un dispositivo che ce l'ha ancora
        val altro = iphone(Cartella())
        altro.avvia(VistaUtente(preferiti = setOf("05000")), t0 - 5000)
        nuovo.riceviTesti(listOf(altro.fileDaInviare(t0)), "Google Drive", t0 + 27 * 3600_000L + 1)
        assertEquals(setOf("70078"), vista(nuovo.dati).preferiti)
    }

    @Test
    fun primaDiAvviareNonSiToccaNiente() {
        val m = iphone(Cartella())
        val altro = android(Cartella())
        altro.avvia(VistaUtente(preferiti = setOf("70078")), t0)
        assertNull(m.riceviTesti(listOf(altro.fileDaInviare(t0 + 1)), "iCloud", t0 + 2))
        assertFalse(m.registra(VistaUtente(preferiti = setOf("05000")), t0 + 3))
    }

    @Test
    fun ilLuogoUsatoAdessoNonInvecchiaQuelliDegliAltri() {
        val a = android(Cartella())
        val b = iphone(Cartella())
        a.avvia(VistaUtente(luoghi = listOf(luogo("Casa"), luogo("Lavoro"))), t0)
        b.avvia(VistaUtente(), t0)
        val suB = b.riceviTesti(listOf(a.fileDaInviare(t0 + 1)), "iCloud", t0 + 2)!!
        b.applicata()
        assertEquals(listOf("Casa", "Lavoro"), suB.luoghi.map { it.nome })
        // sull'iPhone si cerca la palestra, poco dopo su Android il cinema
        b.registra(suB.copy(luoghi = listOf(luogo("Palestra")) + suB.luoghi), t0 + 60_000)
        a.registra(VistaUtente(luoghi = listOf(luogo("Cinema"), luogo("Casa"), luogo("Lavoro"))), t0 + 120_000)
        val insieme = a.riceviTesti(listOf(b.fileDaInviare(t0 + 130_000)), "iCloud", t0 + 140_000)!!
        assertEquals(listOf("Cinema", "Palestra", "Casa", "Lavoro"), insieme.luoghi.map { it.nome })
        // riusato: torna in cima
        a.registra(insieme.copy(luoghi = listOf(luogo("Lavoro"), luogo("Cinema"), luogo("Palestra"), luogo("Casa"))), t0 + 200_000)
        assertEquals(listOf("Lavoro", "Cinema", "Palestra", "Casa"), vista(a.dati).luoghi.map { it.nome })
    }

    @Test
    fun importandoSiDiceCosaRestaCancellato() {
        val m = android(Cartella())
        m.avvia(VistaUtente(preferiti = setOf("70078", "05000")), t0)
        val file = m.esporta(t0 + 10)
        m.registra(VistaUtente(preferiti = setOf("70078")), t0 + 1000)
        val esito = m.importa(file, t0 + 2000)
        assertTrue(esito.riuscita)
        assertNull(esito.vista)
        assertEquals(TestiBackup.restanoCancellati(1), esito.messaggio)
        // niente di cancellato: "niente di nuovo"
        assertEquals(TestiBackup.IMPORTATO_NIENTE, m.importa(m.esporta(t0 + 3000), t0 + 4000).messaggio)
    }

    @Test
    fun fermoDaPiuDiUnAnnoPrendeIDatiDegliAltri() {
        val c = Cartella()
        val vecchio = android(c)
        vecchio.avvia(VistaUtente(preferiti = setOf("70078", "99999")), t0)
        vecchio.inviato("Google Drive", vecchio.improntaDati(), t0)
        val adesso = t0 + UN_ANNO_MS + 40 * 24 * 3600_000L
        val altro = iphone(Cartella())
        altro.avvia(VistaUtente(preferiti = setOf("70078", "05000")), adesso - 1000)
        val riaperto = android(c)
        riaperto.avvia(VistaUtente(preferiti = setOf("70078", "99999")), adesso)
        assertEquals(setOf("70078", "05000"), riaperto.riceviTesti(listOf(altro.fileDaInviare(adesso)), "Google Drive", adesso)?.preferiti)
    }

    /** Dopo un anno valgono i dati degli altri anche se il primo tentativo non ha letto niente; quello fatto qui dopo resta. */
    @Test
    fun fermoDaUnAnnoAncheSeLaPrimaLetturaVaAVuoto() {
        val c = Cartella()
        val vecchio = android(c)
        vecchio.avvia(VistaUtente(preferiti = setOf("70078", "99999")), t0)
        vecchio.inviato("Google Drive", vecchio.improntaDati(), t0)
        val adesso = t0 + UN_ANNO_MS + 40 * 24 * 3600_000L
        val altro = iphone(Cartella())
        altro.avvia(VistaUtente(preferiti = setOf("70078", "05000")), adesso - 1000)
        val riaperto = android(c)
        riaperto.avvia(VistaUtente(preferiti = setOf("70078", "99999")), adesso)
        // una preferita aggiunta prima di allinearsi, poi un giro senza file (il server non risponde) e l'app chiusa
        riaperto.registra(VistaUtente(preferiti = setOf("70078", "99999", "70500")), adesso + 10)
        assertNull(riaperto.riceviTesti(emptyList(), "Google Drive", adesso + 20))
        val ancora = android(c)
        ancora.avvia(VistaUtente(preferiti = setOf("70078", "99999", "70500")), adesso + 30)
        val vista = ancora.riceviTesti(listOf(altro.fileDaInviare(adesso)), "Google Drive", adesso + 40)
        assertEquals(setOf("70078", "05000", "70500"), vista?.preferiti)
        // una volta sola: dal giro dopo e' un dispositivo come gli altri
        ancora.applicata()
        assertNull(ancora.riceviTesti(listOf(altro.fileDaInviare(adesso)), "Google Drive", adesso + 50))
    }

    @Test
    fun ilFileSiRimandaOgniMeseAncheSenzaModifiche() {
        val m = android(Cartella())
        m.avvia(VistaUtente(preferiti = setOf("70078")), t0)
        m.inviato("Google Drive", m.improntaDati(), t0)
        assertFalse(m.daInviare("Google Drive", t0 + 20 * 24 * 3600_000L))
        assertTrue(m.daInviare("Google Drive", t0 + 31 * 24 * 3600_000L))
    }

    @Test
    fun dueUnioniEUnImportazionePrimaDiScrivereLeImpostazioni() {
        val c = Cartella()
        val m = android(c)
        val prima = VistaUtente(preferiti = setOf("70078"))
        m.avvia(prima, t0)
        val altro = iphone(Cartella())
        altro.avvia(VistaUtente(preferiti = setOf("05000")), t0 + 10)
        m.riceviTesti(listOf(altro.fileDaInviare(t0 + 20)), "Google Drive", t0 + 30)
        altro.registra(VistaUtente(preferiti = setOf("05000", "70500")), t0 + 40)
        m.riceviTesti(listOf(altro.fileDaInviare(t0 + 50)), "Google Drive", t0 + 60)
        // l'app si chiude: le impostazioni hanno ancora solo la prima preferita
        assertEquals(setOf("70078", "05000", "70500"), android(c).avvia(prima, t0 + 100)?.preferiti)
        // lo stesso per un file importato
        val c2 = Cartella()
        val nuovo = android(c2)
        nuovo.avvia(prima, t0)
        nuovo.importa(altro.esporta(t0 + 70), t0 + 80)
        assertEquals(setOf("70078", "05000", "70500"), android(c2).avvia(prima, t0 + 100)?.preferiti)
    }

    @Test
    fun ripristinandoUnaCopiaILuoghiTornanoComErano() {
        val c = Cartella()
        val m = android(c)
        m.avvia(VistaUtente(luoghi = listOf(luogo("Casa"), luogo("Lavoro"))), t0)
        val copia = c.file.keys.first { it.startsWith("copia-giorno-") }
        m.registra(VistaUtente(luoghi = listOf(luogo("Palestra"), luogo("Lavoro"), luogo("Casa"))), t0 + 1000)
        assertEquals(listOf("Casa", "Lavoro"), m.ripristinaCopia(copia, t0 + 2000)?.luoghi?.map { it.nome })
    }

    @Test
    fun salvareUnTragittoNonNeCancellaAltri() {
        var elenco = (1..11).map { TragittoSalvato("t$it", "T$it", luogo("A$it").copy(lat = 41.8 + it / 100.0), luogo("B$it")) }
        elenco = aggiungiTragittoSalvato(elenco, luogo("Casa").copy(lat = 41.7), luogo("Mare"), "Mare", "nuovo")
        assertEquals(12, elenco.size)
        assertEquals("nuovo", elenco.first().id)
    }

    @Test
    fun ilTragittoToltoPortaViaISuoiPromemoria() {
        val elenco = listOf(
            promemoriaPerTragitto("t1", 490).copy(id = "p1"),
            promemoriaPerTragitto("t2", 490).copy(id = "p2"),
            promemoriaPerLinea("70078", "64", "Termini", "64", "cinque", 490).copy(id = "p3"),
        )
        assertEquals(listOf("p2", "p3"), senzaPromemoriaDelTragitto(elenco, "t1").map { it.id })
    }

    // --- "Scendi alla prossima" su un viaggio lungo

    private fun seguimento(inizio: Long, discesa: Discesa?) = Seguimento(
        "70078", "Venezia", "64", "64", "64", "Termini", 0, obiettivo = inizio / 1000 + 300, tempoReale = true,
        inizio = inizio, aggiornato = inizio, scendiAttivo = true, discesa = discesa,
    )

    @Test
    fun scendiAllaProssimaAncheDopoDueOre() {
        val inizio = t0
        val dopo = (inizio + DURATA_MASSIMA_MS) / 1000 + 600
        val inViaggio = seguimento(inizio, Discesa("05000", "Viterbo", arrivo = dopo + 900, avvisoAlle = dopo + 600, tempoReale = false))
        assertFalse(finito(inViaggio, dopo))
        assertNotNull(ricalcola(inViaggio, null, dopo))
        // arrivati da piu' di un minuto: finito
        assertTrue(finito(inViaggio, dopo + 900 + 61))
        // senza sapere dove si scende, dopo due ore si smette
        assertTrue(finito(seguimento(inizio, null), dopo))
        // e mai oltre il massimo
        val infinito = seguimento(inizio, Discesa("05000", "Viterbo", arrivo = dopo + 100_000, avvisoAlle = dopo + 99_000, tempoReale = false))
        assertTrue(finito(infinito, (inizio + DURATA_MASSIMA_VIAGGIO_MS) / 1000 + 1))
    }

    // --- senza rete resta il tabellone di prima

    private fun tabellone(creato: Long, vararg orari: Long) = TabelloneOrologio(
        creato,
        listOf(
            FermataOrologio(
                id = "70078", nome = "Venezia", sotto = "", preferita = true, distanza = null,
                righe = if (orari.isEmpty()) emptyList() else listOf(
                    RigaOrologio(linea = "64", lineaId = "64", capolinea = "Termini", colore = 0, orari = orari.toList(), tempoReale = true),
                ),
            ),
        ),
    )

    @Test
    fun ilTabelloneVuotoNonCopreQuelloDiPoco() {
        val adesso = t0 / 1000
        val prima = tabellone(t0 - 10 * 60_000, adesso + 300)
        val vuoto = tabellone(t0)
        assertSame(prima, tabelloneDaTenere(prima, vuoto, t0))
        assertSame(prima, tabelloneDaTenere(prima, null, t0))
        val pieno = tabellone(t0, adesso + 600)
        assertSame(pieno, tabelloneDaTenere(prima, pieno, t0))
        // di piu' di un'ora fa, o con i passaggi gia' tutti andati: vale quello nuovo
        assertSame(vuoto, tabelloneDaTenere(tabellone(t0 - 2 * 3600_000, adesso + 300), vuoto, t0))
        assertSame(vuoto, tabelloneDaTenere(tabellone(t0 - 10 * 60_000, adesso - 300), vuoto, t0))
    }
}
