package it.palinaroma.dati

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Le notizie di Roma Mobilita' su metro, ferrovie, tram e scioperi: titoli e
 * testi veri del sito, da agosto 2025 a dicembre 2026.
 */
class InfomobilitaTest {
    private val fermo = StatoServizio.INTERROTTA
    private val chiusa = StatoServizio.STAZIONE_CHIUSA
    private val lavori = StatoServizio.MODIFICATA
    private val bene = StatoServizio.REGOLARE

    private fun prova(atteso: Map<String, StatoServizio>, titolo: String, testo: String = "") =
        assertEquals(titolo, atteso, statiDellaNotizia(titolo, testo))

    private fun a(s: StatoServizio) = mapOf("MEA" to s)
    private fun b(s: StatoServizio) = mapOf("MEB" to s, "MEB1" to s)
    private fun c(s: StatoServizio) = mapOf("MEC" to s)

    @Test
    fun lineeFerme() {
        prova(a(fermo), "Metro A, stop Battistini-Ottaviano. Bus sostitutivi", "Per prestare soccorso a un viaggiatore nella stazione Baldo degli Ubaldi, la circolazione sulla linea A della metropolitana è interrotta tra Battistini e Ottaviano.")
        prova(a(fermo), "Metro A, bus navetta tra Termini e Ottaviano", "Metro A, circolazione interrotta tratta Termini-Ottaviano. Attivi bus sostitutivi. Lo ha fatto sapere Atac.")
        prova(a(fermo), "Metro A: servizio interrotto tra le stazioni Termini e Ottaviano")
        prova(a(fermo), "Metro A, bus sostitutivi tra Arco di Travertino e Anagnina per danni da maltempo")
        // il titolo dice cosa va, il testo cosa no
        prova(a(fermo), "Metro A, servizio attivo Battistini-Colli Albani", "Metro A aggiornamento alle 21,53: servizio attivo tra Battistini e Colli Albani, servizio sostitutivo Colli Albani-Anagnina.")
        prova(b(fermo), "Metro B, bus navetta tratta Laurentina-Castro Pretorio")
        // oltre Bologna la B1 non c'entra
        prova(mapOf("MEB" to fermo), "Metro B, bus navetta tra Tiburtina e Rebibbia", "Metro B sostituita da bus tra Tiburtina e Rebibbia per la rimozione del ramo di un albero.")
        prova(c(fermo), "Metro C: servizio bus sostitutivi lungo la tratta Malatesta – Giardinetti nelle due direzioni")
        prova(c(fermo), "Metro C, giornata di stop tra Giardinetti e Pantano. Bus navetta", "Oggi, sabato 21 febbraio, sono in programma lavori di rinnovo dell’infrastruttura ferroviaria della linea C della metropolitana.")
        prova(c(fermo), "Metro C, per lavori oggi bus al posto dei treni tra Giardinetti e Pantano")
        prova(c(fermo), "Metro C chiusa")
        prova(mapOf("F:ROMALIDO" to fermo), "Metromare, servizio sospeso tra Acilia e Colombo")
        prova(mapOf("F:ROMALIDO" to fermo), "Ferrovia Metromare, bus navetta Acilia-Colombo", "Sulla ferrovia Metromare, la linea è interrotta tra Acilia e Colombo per la caduta di alberi.")
        prova(mapOf("RMG" to fermo), "Ferrovia Termini-Centocelle, al momento il servizio resta sospeso", "Al momento resta non attiva la ferro tranvia Termini-Centocelle. Utilizzabile, in alternativa, la linea bus 105.")
        prova(mapOf("FL1" to fermo), "FL1, circolazione ferroviaria sospesa tra Ostiense e Fiumicino sino a domenica")
        prova(mapOf("FL1" to fermo), "Ferrovie, per incendio la FL1 è interrotta tra Monterotondo e Tiburtina")
        // i tram
        prova(mapOf("8" to fermo), "Linea 8, tram limitati a largo Ravizza. Bus Casaletto- stazione Trastevere")
        prova(mapOf("3" to fermo, "3L" to fermo), "Linea tram 3L: servizio navetta tra piazzale ostiense e stazione Trastevere nelle due direzioni")
        prova(mapOf("2" to fermo, "3" to fermo, "8" to fermo), "Oggi bus al posto dei tram sulle linee 2, 3 e 8")
    }

    @Test
    fun stazioniChiuse() {
        prova(a(chiusa), "Metro A, chiusa stazione Re di Roma", "Metro A, al momento, la stazione Re di Roma è chiusa al servizio viaggiatori. Lo ha fatto sapere Atac.")
        prova(a(chiusa), "Linea metro A : stazione Lepanto chiusa al servizio viaggiatori")
        prova(a(chiusa), "Metro A: chiusa fermata Vittorio Emanuele", "Metro A: la fermata Vittorio Emanuele è attiva al servizio viaggiatori solo in uscita.")
        prova(a(chiusa), "Metro A, dalle 23 chiusura per stazioni Re di Roma, Manzoni. Anche San Giovanni in accesso")
        prova(a(chiusa), "Metro A, stazione Barberini attiva solo per l'uscita dei viaggiatori")
        prova(a(chiusa), "Metro A, stazione Manzoni attiva solo in uscita")
        prova(a(chiusa), "Metro A, chiusa la stazione Subaugusta per danni da maltempo")
        prova(a(chiusa), "Stazione Lepanto/MA, fino al 30 agosto chiusa per lavori di riqualificazione")
        prova(b(chiusa), "Metro B, chiusa stazione Circo Massimo")
        // il servizio e' ripreso ma una stazione no
        prova(c(chiusa), "Metro C, servizio ripristinato ma chiusa la stazione di Torre Angela")
        prova(mapOf("MEB" to chiusa, "MEB1" to chiusa, "MEC" to chiusa), "Linee metro, chiuse stazioni Colosseo e Circo Massimo", "Chiuse le stazioni Colosseo di Metro B e Metro C e Circo Massimo (metro B).")
        prova(mapOf("F:ROMALIDO" to chiusa), "Metromare, lavori in corso nella stazione di Acilia: fermata chiusa in direzione Porta San Paolo")
    }

    @Test
    fun servizioRipreso() {
        for (t in listOf(
            "Metro A, ripristinato il servizio sulla tratta San Giovanni-Ottaviano",
            "Metro A, riaperta stazione Re di Roma",
            "Metro A, riaperta la stazione Manzoni",
            "Metro A, servizio riattivato su intera tratta",
            "Metro A, accesso regolare alla stazione Furio Camillo",
            "Metro A: riattivato il servizio della stazione Barberini",
            "Metro A, riaperta stazione Repubblica. Deviate sei linee bus per intervento Vigili del Fuoco in via Nazionale",
            "Metro A, regolare stazione Manzoni",
            "Metro A, stazione Manzoni attiva anche in entrata",
            "Riaperta stazione San Giovanni/metro A".replace("metro A", "Metro A"),
            "Metro A di nuovo attiva tra Colli Albani e Anagnina",
            "Metro A, servizio regolare su tutta la linea",
            "Metro A, riapre stazione Lepanto",
            "Metro A, circolazione riattivata su intera tratta",
            "Linea metro A: riaperta la stazione Lepanto",
        )) prova(a(bene), t)
        prova(b(bene), "Metro B, riaperta stazione Circo Massimo")
        prova(b(bene), "Metro B: servizio regolare")
        prova(mapOf("MEB1" to bene), "Metro B1, riaperta completamente la stazione Libia")
        prova(c(bene), "Metro C, servizio verso normalità")
        prova(c(bene), "Metro C, riattivata circolazione Grotte Celoni-Pantano")
        prova(a(bene) + c(bene), "Metro A e Metro C, riapertura stazioni")
        prova(a(bene) + b(bene), "Linee metro, riaperta fermata Termini", "Riaperta la fermata Termini di Metro A/Metro B.")
        prova(mapOf("F:ROMALIDO" to bene), "Metromare servizio riattivato")
        prova(mapOf("FL1" to bene), "Ferrovia FL1, ripresa circolazione tra Tiburtina e Fiumicino Aeroporto")
        prova(mapOf("8" to bene), "Tram 8 ripristinato su intera linea")
        prova(mapOf("3" to bene, "19" to bene, "19L" to bene), "Linee tram 3 e 19L servizio ripristinato su intera tratta")
        prova(mapOf("2" to bene), "Linea 2: il servizio è tornato su tram lungo tutto il percorso")
    }

    @Test
    fun lavoriENienteDaDire() {
        prova(LineeFerro.ROMA_NORD.associateWith { lavori }, "Ferrovia Roma-Nord, per lavori anticipato termine del servizio anche in due giornate a gennaio")
        prova(mapOf("FL5" to lavori), "Ferrovie regionali, modifiche sulla FL5 per lavori di manutenzione e potenziamento")
        prova(mapOf("F:ROMALIDO" to lavori), "Ferrovia Metromare, cantiere serale: dal lunedì al venerdì ultime corse dei treni alle 22,30. Poi bus")
        for (t in listOf(
            "Atac: Natale in metro a ritmo di swing",
            "Metropolitane, l’orario di servizio del fine settimana",
            "Metropolitane, oggi ultime corse dai capolinea all’1,30 di notte",
            "Oggi per le metropolitane ultime corse dai capolinea all’1,30 di notte",
            "Metromare, nuovo orario con treni ogni 15 minuti",
            "Metromare, chiusure notturne sulla via Ostiense per la riqualificazione della stazione Ostia Antica",
            "Roma-Ostia, oggi 6 corse in più sulla Metromare",
            "Stazione Colosseo/Metro C, Atac: “Completati i lavori per ascensore al piano museale”",
            "Stazione Colosseo/Metro C, ultimo giorno di modifica per l’accessibilità con gli ascensori",
            "Lavori Metro C, chiusa via Sannio",
            "Linea 654, bus deviati per chiusura su via Siderno",
            "Linee 447 e n543 deviate per lavori in via Dameta/via Naide",
            "Lavori Fs per la nuova fermata Pigneto, ad agosto stop circolazione ferroviaria tra Tiburtina e Ostiense",
            "Piazza di Porta Metronia, questa notte chiusure per lavori. Modifiche per le linee bus 628 e 671",
            "Linea 912, nuovi orari per migliorare coincidenza con ferrovia FL3",
            "Corteo a Centocelle, possibili rallentamenti",
        )) prova(emptyMap(), t)
    }

    private val sito by lazy { leggiNotizieMobilita(javaClass.classLoader!!.getResource("infomobilita.json")!!.readText()) }

    @Test
    fun loSciopero() {
        val quattro = sito.single { it.id == 282465L }
        assertEquals(mapOf("MEA" to fermo, "MEB" to lavori, "MEB1" to lavori, "MEC" to fermo), quattro.stati)
        assertEquals("2026-12-04", quattro.sciopero)
        val venti = sito.single { it.id == 281794L }
        assertEquals(mapOf("MEA" to lavori, "MEB" to lavori, "MEB1" to lavori, "MEC" to fermo), venti.stati)
        // senza le righe conta il titolo
        prova(c(fermo), "Metro C, iniziato sciopero: stop linea")
        prova(a(fermo) + c(fermo) + b(bene), "Sciopero, dalle 20 ripresa l’agitazione. Stop su Metro A e Metro C, aperta la Metro B", "Alle 20 è iniziata l’ultima fase dello sciopero.")
        // "Oggi lo sciopero generale": il giorno e' nell'indirizzo
        assertEquals("2026-11-20", sito.single { it.id == 281529L }.sciopero)

        fun giorno(titolo: String, slug: String, testo: String = "", quando: Long = istanteARoma(2026, 11, 15, 12, 0) / 1000) =
            giornoDelloSciopero(titolo, testo, "https://romamobilita.it/primo-piano/$slug/", quando, quando)
        assertEquals("2026-12-04", giorno("Sciopero, trasporti pubblici a rischio", "sciopero-venerdi-4-dicembre-trasporti-pubblici-a-rischio"))
        assertEquals("2027-01-09", giorno("Sabato 9 gennaio sciopero di 24 ore", "sciopero", quando = istanteARoma(2026, 12, 28, 9, 0) / 1000))
        assertEquals("2026-11-20", giorno("Venerdì sciopero nazionale del trasporto pubblico", "venerdi-sciopero", "Venerdì, 20 novembre, trasporto pubblico a rischio"))
        assertEquals("2026-11-16", giorno("Domani sciopero di 4 ore", "sciopero-4-ore"))
        assertNull(giorno("Taxi, oggi sciopero dalle 8 alle 22", "taxi-oggi-sciopero"))
        assertNull(giorno("Oggi sciopero dei taxi. Previsto un corteo di auto bianche da Fiumicino a Bocca della Verità", "oggi-sciopero-dei-taxi"))
        assertNull(giorno("Linee 045 e 773, questa sera quattro ore di sciopero dalle 20", "linea-045"))
        assertNull(giorno("Venerdì sit-in a piazzale di Porta Pia", "venerdi-sit-in", "in occasione dello sciopero"))

        // la sera prima: un avviso solo per il giorno, dalla notizia che lo annuncia
        val sera = istanteARoma(2026, 11, 19, 18, 0) / 1000
        val annuncio = scioperiDalleNotizie(sito, sera)
        assertEquals(listOf("info-sciopero-2026-11-20", "info-sciopero-2026-12-04"), annuncio.map { it.id }.sorted())
        val trovati = scioperi(annuncio, sera)
        assertTrue(trovati.single().domani)
        assertEquals("venerdì 20 novembre", trovati.single().giorno)
        val n = notificaSciopero(trovati, emptySet(), sera)!!
        assertEquals("Sciopero domani", n.titolo)
        // la mattina dopo, con il titolo cambiato, non si ripete
        val mattina = istanteARoma(2026, 11, 20, 7, 0) / 1000
        assertNull(notificaSciopero(scioperi(scioperiDalleNotizie(sito, mattina), mattina), setOf(n.id), mattina))
        // il giorno dopo non c'e' piu'
        assertTrue(scioperiDalleNotizie(sito, istanteARoma(2026, 12, 5, 0, 30) / 1000).isEmpty())
    }

    @Test
    fun dalSito() {
        // le notizie che non parlano di linee ne' di scioperi si scartano
        val ferro = sito.filter { it.stati.isNotEmpty() || it.sciopero != null }
        assertEquals(setOf(282391L, 283175L, 283149L, 283143L, 283224L, 282465L, 281529L, 281482L, 281794L), ferro.map { it.id }.toSet())
        assertFalse(sito.any { it.id == 283239L })
        // la deviazione del 654: la linea e le fermate disattivate, non un avviso in piu'
        val devia = sito.single { it.id == 283264L }
        assertEquals(setOf("654"), devia.bus)
        assertEquals(setOf("72702", "72703", "72704"), devia.saltate)
        assertNull(devia.comeAvviso())
        assertEquals(setOf("654"), devia.comeAvvisoFermate()!!.linee)
        val n = sito.single { it.id == 283149L }
        assertEquals("Metro A, ripristinato il servizio sulla tratta San Giovanni-Ottaviano", n.titolo)
        assertEquals(istanteARoma(2026, 12, 20, 21, 7) / 1000, n.aggiornata / 60 * 60)
        assertTrue(n.archiviata)
        assertNull(n.comeAvviso())
        val nord = sito.single { it.id == 282391L }
        assertFalse(nord.archiviata)
        val avviso = nord.comeAvviso()!!
        assertEquals(6, avviso.effetto)
        assertEquals(1, avvisiDellaLinea(listOf(avviso), "F:RVURB", 0).size)
        assertTrue(leggiNotizieMobilita("[]").isEmpty())
        assertTrue(leggiNotizieMobilita("{\"code\":\"rest_error\"}").isEmpty())
    }

    @Test
    fun annunciatePrima() {
        fun giorni(slug: String, titolo: String, uscita: Long, testo: String = "") =
            giorniAnnunciati(titolo, testo, "https://romamobilita.it/infomobilita/$slug/", uscita / 1000)
        // vere: uscite prima, con il titolo di quando sono uscite o di dopo
        val m17 = istanteARoma(2026, 2, 17, 18, 9)
        assertEquals("2026-02-21" to "2026-02-21", giorni("metro-c-sabato-stop-tra-giardinetti-e-pantano-bus-navetta", "Metro C, sabato stop tra Giardinetti e Pantano. Bus navetta", m17))
        // quel giorno il titolo dice che e' cominciata
        assertNull(giorni("metro-c-sabato-stop-tra-giardinetti-e-pantano-bus-navetta", "Metro C, giornata di stop tra Giardinetti e Pantano. Bus navetta", m17))
        assertEquals("2026-04-18" to "2026-04-18", giorni("metro-c-per-lavori-sabato-18-aprile-bus-al-posto-dei-treni", "Metro C, per lavori bus al posto dei treni tra Giardinetti e Pantano", istanteARoma(2026, 4, 13, 12, 34)))
        assertEquals("2026-07-18" to "2026-08-30", giorni("stazione-lepanto-ma-dal-18-luglio-al-30-agosto-chiusa-per-lavori", "Stazione Lepanto/MA, dal 18 luglio al 30 agosto chiusa per lavori", istanteARoma(2026, 7, 6, 10, 34)))
        assertEquals("2026-12-28" to null, giorni("linea-di-bus-280-parziale-modifica-di-percorso-dal-28-dicembre", "Linea di bus 280, parziale modifica di percorso dal 28 dicembre", istanteARoma(2026, 12, 23, 16, 6)))
        assertEquals("2027-01-02", giorni("x", "Sabato 2 gennaio deviazioni", istanteARoma(2026, 12, 29, 9, 0))!!.first)
        // solo nel testo, al futuro
        assertEquals("2026-12-28", giorni("linea-280", "Linea 280, parziale modifica di percorso", istanteARoma(2026, 12, 23, 9, 0), "Da lunedì 28 dicembre sarà modificato il percorso della linea.")!!.first)
        // queste valgono gia'
        for (t in listOf(
            "FL1, circolazione ferroviaria sospesa tra Ostiense e Fiumicino sino a domenica",
            "Metro A, chiusa stazione Re di Roma",
            "Stazione Lepanto/MA, fino al 30 agosto chiusa per lavori di riqualificazione",
            "Ferrovia Metromare, cantiere serale: dal lunedì al venerdì ultime corse dei treni alle 22,30. Poi bus",
            "Metropolitane, il venerdì e il sabato ultime corse all’1,30 di notte",
            "Linea 982D, modifica di percorso nelle giornate del venerdì",
        )) assertNull(t, giorni("x", t, istanteARoma(2026, 11, 20, 12, 0)))
        assertNull(giorni("metro-a-chiusa-stazione-re-di-roma", "Metro A, chiusa stazione Re di Roma", istanteARoma(2026, 11, 16, 11, 0), "La riapertura è prevista il 20 novembre."))

        // annunciata: non e' chiusa adesso, ma per un viaggio di sabato si'
        val titolo = "Metro C, sabato stop tra Giardinetti e Pantano. Bus navetta"
        val n = NotiziaMobilita(5, m17 / 1000, m17 / 1000, titolo, "", "", false, statiDellaNotizia(titolo, ""), titolo, inizio = "2026-02-21", fine = "2026-02-21")
        assertTrue(notizieDaDire(listOf(n), setOf("MEC"), emptySet(), null, m17).notifiche.isEmpty())
        assertTrue(schedeChiusure(listOf(n), setOf("MEC"), null, m17).isEmpty())
        val sabato = istanteARoma(2026, 2, 21, 9, 0)
        assertEquals("Metro C: servizio interrotto", notizieDaDire(listOf(n), setOf("MEC"), emptySet(), null, sabato).notifiche.single().titolo)
        val a = n.comeAvviso()!!
        assertFalse(a.attivo(m17 / 1000))
        assertTrue(a.futuro(m17 / 1000))
        assertTrue(a.attivo(sabato / 1000))
        assertFalse(a.attivo(istanteARoma(2026, 2, 22, 9, 0) / 1000))
    }

    @Test
    fun leLineeDeiBus() {
        assertEquals(setOf("3L", "23", "30", "780"), busNominati("Possibili deviazioni per le linee 3L, 23, 30 e 780."))
        assertEquals(setOf("H", "40", "60"), busNominati("Deviate le linee bus H, 40, 60 per l'intervento"))
        assertEquals(setOf("01", "05B", "C4", "C13"), busNominati("le linee 01, 05B, C4 e C13 sono tornate"))
        assertEquals(setOf("61", "n5", "nMA"), busNominati("delle linee 61 , n5 e nMA lungo via Bissolati"))
        assertEquals(setOf("654"), busNominati("E' deviata la linea bus 654 in arrivo da Campo Farnia, 72 metri"))
        assertTrue(busNominati("Metro A, chiusa stazione. Dalle 19,10 circa").isEmpty())
        // le fermate: solo quelle sospese adesso
        assertEquals(setOf("75966"), fermateSaltate(AvvisoServizio("x", emptyList(), setOf("030"), emptySet(), false, 4, mapOf("" to "x"), mapOf("" to "La fermata 75966 è al momento soppressa e i bus fermano a venti metri."), null)))
        assertTrue(fermateSaltate(AvvisoServizio("x", emptyList(), setOf("05B"), emptySet(), false, 4, mapOf("" to "x"), mapOf("" to "Riattivata la fermata 77057."), null)).isEmpty())
    }

    // --- nei tragitti

    private val lineaA = listOf(
        "BATTISTINI", "CORNELIA", "BALDO DEGLI UBALDI", "VALLE AURELIA", "CIPRO", "OTTAVIANO - S. PIETRO - MUSEI VATICANI", "LEPANTO", "FLAMINIO",
        "SPAGNA", "BARBERINI", "REPUBBLICA", "TERMINI (MA)", "VITTORIO EMANUELE", "MANZONI", "S. GIOVANNI", "RE DI ROMA", "ANAGNINA",
    )

    @Test
    fun qualeTratta() {
        assertEquals(5 to 11, trattaChiusa("Metro A, bus navetta tra Termini e Ottaviano", lineaA))
        assertEquals(5 to 14, trattaChiusa("circolazione interrotta tratta San Giovanni-Ottaviano", lineaA))
        assertNull(trattaChiusa("Metro A chiusa", lineaA))
        val n = NotiziaMobilita(1, 0, 0, "Metro A, stop Battistini-Ottaviano. Bus sostitutivi", "", "", false, a(fermo))
        assertTrue(n.chiude("MEA"))

        fun tratto(vararg nomi: String): Tratto {
            val tappe = nomi.map { Tappa(it, 0.0, 0.0, null, null, null, null, null) }
            return tappe.first().let { da -> trattoDiProva(da, tappe.last(), tappe.drop(1).dropLast(1)) }
        }
        val chiusura = "Metro A, stop Battistini-Ottaviano"
        assertTrue(passaDallaTratta(tratto("Termini", "Ottaviano", "Cipro"), chiusura, lineaA))
        assertTrue(passaDallaTratta(tratto("Cornelia", "Cipro"), chiusura, lineaA))
        assertFalse(passaDallaTratta(tratto("Termini", "Barberini", "Ottaviano"), chiusura, lineaA))
        assertFalse(passaDallaTratta(tratto("San Giovanni", "Re di Roma"), chiusura, lineaA))
        // senza sapere la tratta o le stazioni, nel dubbio si avvisa
        assertTrue(passaDallaTratta(tratto("San Giovanni", "Re di Roma"), "Metro A chiusa", lineaA))
        assertTrue(passaDallaTratta(tratto("San Giovanni", "Re di Roma"), chiusura, emptyList()))
    }

    private fun trattoDiProva(da: Tappa, a: Tappa, intermedie: List<Tappa>) = Tratto(
        "SUBWAY", 0, 0, 0, 0, false, 0, null, da, a, "Metro A", "", null, "", intermedie, emptyList(), emptyList(), false, emptyList(),
        lineaId = "it-Lazio-Rome_MEA",
    )

    @Test
    fun nomi() {
        assertEquals("Metro A", nomeLineaPerTe("MEA", null))
        assertEquals("Metro B1", nomeLineaPerTe("MEB1", null))
        assertEquals("Metromare", nomeLineaPerTe("F:ROMALIDO", null))
        assertEquals("Roma Nord", nomeLineaPerTe("F:RVURB", null))
        assertEquals("64", nomeLineaPerTe("64", null))
        assertNotNull(Infomobilita.URL_ULTIME)
    }
}
