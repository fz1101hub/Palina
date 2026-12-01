package it.palinaroma.dati

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** Backup e sincronizzazione dei dati dell'utente: voci, unione, migrazione, copie. */
class DatiUtenteTest {
    private val t0 = 1_793_700_000_000L
    private val casa = Luogo("Casa", "Via Merulana 10", 41.8950, 12.5010, TipoLuogo.INDIRIZZO)
    private val lavoro = Luogo("P.za Venezia", "Palina 70078", 41.8960, 12.4830, TipoLuogo.FERMATA)
    private val colosseo = Luogo("Colosseo", "Roma", 41.8902, 12.4922, TipoLuogo.LUOGO)

    private fun tragitto(da: Luogo, a: Luogo, nome: String = nomeTragittoSalvato(da, a)) =
        TragittoSalvato(idTragittoSalvato(da, a), nome, da, a)

    private val il64 = promemoriaPerLinea("70078", "64", "Stazione S. Pietro", "64", "cinque", 8 * 60 + 10).copy(id = "p1")

    private val vistaA = VistaUtente(
        preferiti = setOf("70078", "05000"),
        fissate = setOf("70078|64"),
        nomi = mapOf("70078" to "Lavoro"),
        tragitti = listOf(tragitto(casa, lavoro), tragitto(lavoro, casa)),
        luoghi = listOf(colosseo, casa),
        promemoria = listOf(il64),
        senzaGradini = true,
    )

    @Test
    fun migrazioneEVista() {
        val d = datiDaVista(vistaA, t0, "a")
        assertEquals(vistaA.firma, vista(d).firma)
        // senza modifiche non si scrive niente
        assertEquals(d, conVista(d, vista(d), t0 + 1000, "a"))
        // il file si rilegge uguale
        val file = FileDatiUtente(d, InfoDispositivo("a", "Pixel 7", "android"), t0, VERSIONE_DATI_UTENTE)
        val riletto = CodificaDatiUtente.leggi(CodificaDatiUtente.scrivi(file))!!
        assertEquals(d, riletto.dati)
        assertEquals("Pixel 7", riletto.dispositivo?.nome)
        assertNull(CodificaDatiUtente.leggi("{\"formato\":\"altro\"}"))
        assertNull(CodificaDatiUtente.leggi("non json"))
        // "senza gradini" spento non diventa una voce: non vince sulla scelta di un altro dispositivo
        assertNull(datiDaVista(VistaUtente(), t0, "b").voce(SezioniUtente.OPZIONI, "senza_gradini"))
    }

    @Test
    fun modificheECancellazioni() {
        val d = datiDaVista(vistaA, t0, "a")
        val dopo = conVista(d, vistaA.copy(preferiti = setOf("70078"), nomi = mapOf("70078" to "Ufficio")), t0 + 5000, "a")
        assertTrue(dopo.voce(SezioniUtente.PREFERITI, "05000")!!.cancellata)
        assertEquals("Ufficio", dopo.voce(SezioniUtente.NOMI, "70078")!!.valore)
        // solo le voci cambiate hanno la data nuova
        assertEquals(d.voce(SezioniUtente.PREFERITI, "70078"), dopo.voce(SezioniUtente.PREFERITI, "70078"))
        // la cancellazione arriva agli altri: la preferita non ricompare
        val altro = datiDaVista(vistaA, t0 - 60_000, "b")
        assertEquals(setOf("70078"), vista(unisci(altro, dopo)).preferiti)
        assertEquals(setOf("70078"), vista(unisci(dopo, altro)).preferiti)
    }

    @Test
    fun voceAVoceVinceLaPiuRecente() {
        val base = datiDaVista(vistaA, t0, "a")
        // sul telefono A si cambia il nome del tragitto, sul B l'arrivo: restano tutte e due
        val t = vistaA.tragitti.first()
        val a = conVista(base, vistaA.copy(tragitti = listOf(t.copy(nome = "Al lavoro"), vistaA.tragitti[1])), t0 + 10_000, "a")
        val b = conVista(base, vistaA.copy(tragitti = listOf(t.copy(arrivo = colosseo), vistaA.tragitti[1])), t0 + 20_000, "b")
        val unito = vista(unisci(a, b)).tragitti.first { it.id == t.id }
        assertEquals("Al lavoro", unito.nome)
        assertEquals("Colosseo", unito.arrivo.nome)
        // lo stesso promemoria: ora su A, giorni su B
        val pa = conVista(base, vistaA.copy(promemoria = listOf(il64.copy(minuti = 8 * 60 + 30))), t0 + 10_000, "a")
        val pb = conVista(base, vistaA.copy(promemoria = listOf(il64.copy(giorni = setOf(1, 3)))), t0 + 20_000, "b")
        val p = vista(unisci(pa, pb)).promemoria.single()
        assertEquals(8 * 60 + 30, p.minuti)
        assertEquals(setOf(1, 3), p.giorni)
        // a parita' di data decide il dispositivo, uguale per tutti
        val x = conVista(base, vistaA.copy(nomi = mapOf("70078" to "X")), t0 + 30_000, "x")
        val y = conVista(base, vistaA.copy(nomi = mapOf("70078" to "Y")), t0 + 30_000, "y")
        assertEquals("Y", vista(unisci(x, y)).nomi["70078"])
        assertEquals("Y", vista(unisci(y, x)).nomi["70078"])
    }

    @Test
    fun cancellareUnTragittoVinceSulleModificheFattePrima() {
        val base = datiDaVista(vistaA, t0, "a")
        val t = vistaA.tragitti.first()
        val rinominato = conVista(base, vistaA.copy(tragitti = listOf(t.copy(nome = "Nuovo"), vistaA.tragitti[1])), t0 + 10_000, "a")
        val cancellato = conVista(base, vistaA.copy(tragitti = listOf(vistaA.tragitti[1])), t0 + 20_000, "b")
        assertEquals(listOf(vistaA.tragitti[1].id), vista(unisci(rinominato, cancellato)).tragitti.map { it.id })
    }

    @Test
    fun orologioVisto() {
        val base = datiDaVista(vistaA, t0, "a")
        // il telefono B ha l'orologio 10 minuti indietro: modifica dopo aver visto i dati di A, e vince
        val b = conVista(base, vistaA.copy(nomi = mapOf("70078" to "Ufficio")), t0 - 600_000, "b")
        assertEquals("Ufficio", vista(unisci(base, b)).nomi["70078"])
        // un telefono nel 2030 non trascina gli altri: le sue date non contano per l'orologio visto
        val futuro = conVista(base, vistaA.copy(nomi = mapOf("05000" to "Termini")), t0 + 3 * UN_ANNO_MS, "z")
        assertEquals(t0 + 1, unisci(base, futuro).dataPiuAlta(t0))
        // ma una modifica locale vince comunque sulla voce che sostituisce
        val locale = conVista(unisci(base, futuro), vistaA.copy(nomi = mapOf("70078" to "Lavoro", "05000" to "Stazione")), t0 + 1000, "a")
        assertEquals("Stazione", vista(locale).nomi["05000"])
        val file = FileDatiUtente(futuro, InfoDispositivo("z", "Z", "android"), t0 + 3 * UN_ANNO_MS, 1)
        assertTrue(orologioAvanti(file, t0))
    }

    @Test
    fun scadenzeDiUnAnno() {
        val base = datiDaVista(vistaA, t0, "a")
        val senza = conVista(base, vistaA.copy(preferiti = setOf("70078"), tragitti = listOf(vistaA.tragitti[1])), t0 + 1000, "a")
        // per un anno le cancellate restano
        assertNotNull(compatta(senza, t0 + 300 * UN_GIORNO_MS).voce(SezioniUtente.PREFERITI, "05000"))
        // dopo un anno si tolgono, con i campi del tragitto cancellato
        val dopo = compatta(senza, t0 + 400 * UN_GIORNO_MS)
        assertNull(dopo.voce(SezioniUtente.PREFERITI, "05000"))
        assertTrue(dopo.sezione(SezioniUtente.TRAGITTI).keys.none { it.startsWith(vistaA.tragitti[0].id + "/") })
        assertEquals(vista(senza).firma, vista(dopo).firma)
        // e il file di un dispositivo fermo da piu' di un anno non le fa ricomparire
        val vecchio = FileDatiUtente(base, InfoDispositivo("v", "Vecchio", "ios"), t0, 1)
        assertEquals(vista(dopo).firma, vista(unisciFile(dopo, listOf(vecchio), t0 + 400 * UN_GIORNO_MS)).firma)
    }

    @Test
    fun idNaturaliEDoppioni() {
        // lo stesso tragitto salvato su due telefoni e' la stessa voce
        assertEquals(idTragittoSalvato(casa, lavoro), idTragittoSalvato(casa.copy(lat = 41.89501), lavoro))
        val a = datiDaVista(VistaUtente(tragitti = listOf(tragitto(casa, lavoro, "A"))), t0, "a")
        val b = datiDaVista(VistaUtente(tragitti = listOf(tragitto(casa, lavoro, "B"))), t0 + 1, "b")
        assertEquals(1, vista(unisci(a, b)).tragitti.size)
        // con le coordinate un po' diverse (20 m) e' un quasi doppione: ne resta uno, sempre lo stesso
        val vicino = casa.copy(lat = casa.lat + 0.00018)
        val c = datiDaVista(VistaUtente(tragitti = listOf(TragittoSalvato("t-vecchio", "Vecchio", vicino, lavoro))), t0, "c")
        val unito = unisci(a, c)
        val ids = vista(unito).tragitti.map { it.id }
        assertEquals(1, ids.size)
        assertEquals(ids, vista(unisci(c, a)).tragitti.map { it.id })
        val nascosto = listOf(idTragittoSalvato(casa, lavoro), "t-vecchio").first { it != ids.single() }
        assertEquals(ids.single(), idTragittoAttuale(unito, nascosto))
        // il promemoria del tragitto nascosto segue quello rimasto
        val p = promemoriaPerTragitto(nascosto, 480).copy(id = "p2")
        val conP = conVista(unito, vista(unito).copy(promemoria = listOf(p)), t0 + 10, "c")
        assertEquals(ids.single(), vista(conP).promemoria.single().tragittoId)
        // cancellare il tragitto toglie anche il doppione nascosto
        val vuoto = conVista(conP, vista(conP).copy(tragitti = emptyList()), t0 + 20, "c")
        assertTrue(vista(vuoto).tragitti.isEmpty())
    }

    @Test
    fun ordineDeiTragitti() {
        val base = datiDaVista(vistaA, t0, "a")
        val nuovo = tragitto(colosseo, casa)
        // un tragitto nuovo in cima: gli altri non cambiano posizione
        val conNuovo = conVista(base, vistaA.copy(tragitti = listOf(nuovo) + vistaA.tragitti), t0 + 1000, "a")
        assertEquals(listOf(nuovo.id) + vistaA.tragitti.map { it.id }, vista(conNuovo).tragitti.map { it.id })
        vistaA.tragitti.forEach { t ->
            assertEquals(
                base.voce(SezioniUtente.TRAGITTI, "${t.id}/posizione"),
                conNuovo.voce(SezioniUtente.TRAGITTI, "${t.id}/posizione"),
            )
        }
        // uno spostamento su un telefono e un tragitto nuovo sull'altro: restano tutti e due
        val spostato = conVista(base, vistaA.copy(tragitti = vistaA.tragitti.reversed()), t0 + 2000, "b")
        val unito = vista(unisci(conNuovo, spostato)).tragitti.map { it.id }
        assertEquals(listOf(nuovo.id, vistaA.tragitti[1].id, vistaA.tragitti[0].id), unito)
    }

    @Test
    fun luoghiRecentiAlMassimoOtto() {
        fun luogo(n: Int) = Luogo("Luogo $n", "Roma", 41.9 + n / 1000.0, 12.5, TipoLuogo.LUOGO)
        val a = datiDaVista(VistaUtente(luoghi = (1..8).map { luogo(it) }), t0, "a")
        val b = datiDaVista(VistaUtente(luoghi = (11..18).map { luogo(it) }), t0 + 100, "b")
        val unito = unisci(a, b)
        assertEquals((11..18).map { "Luogo $it" }, vista(unito).luoghi.map { it.nome })
        assertEquals(8, unito.sezione(SezioniUtente.LUOGHI).size)
        // usare di nuovo un luogo lo riporta in cima
        val usato = conVista(unito, vista(unito).copy(luoghi = listOf(luogo(1)) + vista(unito).luoghi.take(7)), t0 + 200, "a")
        assertEquals("Luogo 1", vista(usato).luoghi.first().nome)
    }

    @Test
    fun campiESezioniSconosciutiSiConservano() {
        val base = datiDaVista(vistaA, t0, "a")
        val id = vistaA.tragitti.first().id
        // una versione futura aggiunge una sezione e un campo ai tragitti
        val futuro = DatiUtente(
            base.sezioni + ("abbonamenti" to mapOf("metrebus" to Voce("annuale", t0 + 5, "f"))) +
                (SezioniUtente.TRAGITTI to base.sezione(SezioniUtente.TRAGITTI) + ("$id/colore" to Voce("verde", t0 + 5, "f"))),
        )
        val testo = CodificaDatiUtente.scrivi(FileDatiUtente(futuro, null, t0, 2, mapOf("novita" to 1)))
        val letto = CodificaDatiUtente.leggi(testo)!!
        assertEquals(2, letto.versione)
        assertEquals(1.0, (letto.altro["novita"] as Number).toDouble(), 0.0)
        // questa versione modifica il nome: il campo e la sezione nuovi restano
        val v = vista(letto.dati)
        val dopo = conVista(letto.dati, v.copy(tragitti = listOf(v.tragitti[0].copy(nome = "Altro"), v.tragitti[1])), t0 + 100, "a")
        assertEquals("verde", dopo.voce(SezioniUtente.TRAGITTI, "$id/colore")?.valore)
        assertEquals("annuale", dopo.voce("abbonamenti", "metrebus")?.valore)
        assertTrue(CodificaDatiUtente.scrivi(FileDatiUtente(dopo, null, t0, letto.versione, letto.altro)).contains("\"novita\""))
    }

    @Test
    fun copieDiSicurezza() {
        val giorno = t0 // 1 novembre 2026
        val nomi = (0..9).map { nomeCopiaSicurezza(giorno - it * UN_GIORNO_MS, false) } +
            nomeCopiaSicurezza(giorno - 2 * UN_GIORNO_MS, true) + nomeCopiaSicurezza(giorno - 9 * UN_GIORNO_MS, true) + "altro.json"
        assertFalse(serveCopiaDelGiorno(nomi, giorno + 1000))
        assertTrue(serveCopiaDelGiorno(nomi, giorno + UN_GIORNO_MS))
        val via = copieDaTogliere(nomi, giorno)
        assertEquals(
            (7..9).map { nomeCopiaSicurezza(giorno - it * UN_GIORNO_MS, false) } + nomeCopiaSicurezza(giorno - 9 * UN_GIORNO_MS, true),
            via,
        )
        // il ripristino riporta la copia, con la data di adesso (arriva agli altri)
        val copia = datiDaVista(vistaA, t0, "a")
        val oggi = conVista(copia, vistaA.copy(preferiti = setOf("90000"), nomi = emptyMap()), t0 + 10_000, "a")
        val ripristinati = ripristina(oggi, copia, t0 + 20_000, "a")
        assertEquals(vistaA.firma, vista(ripristinati).firma)
        assertTrue(ripristinati.voce(SezioniUtente.PREFERITI, "05000")!!.ms >= t0 + 20_000)
        assertEquals(vistaA.firma, vista(unisci(oggi, ripristinati)).firma)
        assertEquals("2 preferite, 2 tragitti, 1 promemoria", riassuntoDati(vistaA))
    }

    /**
     * Tre dispositivi con gli orologi sfasati fanno modifiche a caso e si scambiano i dati
     * ogni tanto. Alla fine, in qualunque ordine arrivino i file e anche unendo due
     * volte, tutti hanno gli stessi dati.
     */
    @Test
    fun convergenzaConTreDispositivi() {
        val fermate = listOf("70078", "05000", "70100", "80000", "AD12")
        val luoghi = (1..12).map { Luogo("Luogo $it", "Roma", 41.88 + it / 500.0, 12.48, TipoLuogo.LUOGO) }
        repeat(20) { prova ->
            val caso = Random(prova)
            val sfasamento = mapOf("a" to -180_000L, "b" to 0L, "c" to 120_000L)
            val stati = sfasamento.keys.associateWith { DatiUtente() }.toMutableMap()
            var adesso = t0
            repeat(60) {
                adesso += caso.nextLong(500, 20_000)
                val chi = sfasamento.keys.random(caso)
                val d = stati.getValue(chi)
                val v = vista(d)
                val nuova = when (caso.nextInt(7)) {
                    0 -> v.copy(preferiti = v.preferiti + fermate.random(caso))
                    1 -> v.copy(preferiti = v.preferiti - fermate.random(caso))
                    2 -> v.copy(nomi = v.nomi + (fermate.random(caso) to listOf("Casa", "Lavoro", "Scuola", "").random(caso)))
                    3 -> v.copy(tragitti = (listOf(tragitto(luoghi.random(caso), luoghi.random(caso))) + v.tragitti).distinctBy { it.id }.take(8))
                    4 -> v.copy(tragitti = v.tragitti.shuffled(caso).drop(caso.nextInt(2)))
                    5 -> v.copy(luoghi = (listOf(luoghi.random(caso)) + v.luoghi).distinctBy { chiaveLuogo(it) }.take(8))
                    else -> v.copy(senzaGradini = !v.senzaGradini)
                }
                stati[chi] = conVista(d, nuova, adesso + sfasamento.getValue(chi), chi)
                // ogni tanto due dispositivi si allineano
                if (caso.nextInt(3) == 0) {
                    val (x, y) = sfasamento.keys.shuffled(caso).take(2)
                    val unito = unisci(stati.getValue(x), stati.getValue(y))
                    stati[x] = unito
                    stati[y] = unito
                }
            }
            val elenco = stati.values.toList()
            val ordini = listOf(listOf(0, 1, 2), listOf(0, 2, 1), listOf(1, 0, 2), listOf(1, 2, 0), listOf(2, 0, 1), listOf(2, 1, 0))
            val risultati = ordini.map { o -> unisciTutti(o.map { elenco[it] }) }
            risultati.forEach { assertEquals("prova $prova", risultati.first(), it) }
            val finale = risultati.first()
            // unire di nuovo non cambia niente, ne' con se stesso ne' con le copie di prima
            assertEquals(finale, unisci(finale, finale))
            elenco.forEach { assertEquals(finale, unisci(it, finale)) }
            // e il file con tutto si rilegge identico
            val file = CodificaDatiUtente.scrivi(FileDatiUtente(finale, null, adesso, 1))
            assertEquals(finale, CodificaDatiUtente.leggi(file)!!.dati)
        }
    }
}

/** Il backup sul dispositivo: avvio, modifiche, esportazione e importazione, copie, file di altri dispositivi. */
class MotoreSincroniaTest {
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
    private val iniziale = VistaUtente(preferiti = setOf("70078", "05000"), nomi = mapOf("70078" to "Lavoro"))

    @Test
    fun esportaCancellaReimporta() {
        val cartella = Cartella()
        val m = MotoreSincronia(cartella, InfoDispositivo("aaaa", "Pixel 7", "android"))
        m.avvia(iniziale, t0)
        assertEquals(iniziale.firma, vista(m.dati).firma)
        assertTrue(cartella.file.keys.any { it.startsWith("copia-giorno-") })
        val esportato = m.esporta(t0 + 1000)
        assertEquals("Palina-dati-2026-11-03.json", m.nomeEsportazione(t0))
        // si cancellano le preferite...
        m.registra(iniziale.copy(preferiti = emptySet()), t0 + 2000)
        assertTrue(vista(m.dati).preferiti.isEmpty())
        // ...e il file esportato prima non le riporta: le cancellazioni sono piu' recenti
        val esito = m.importa(esportato, t0 + 3000)
        assertTrue(esito.riuscita)
        assertTrue(vista(m.dati).preferiti.isEmpty())
        assertTrue(cartella.file.keys.any { it.startsWith("copia-importazione-") })
        // per riaverle si ripristina la copia fatta prima dell'importazione... che non le ha:
        // si ripristina la copia del giorno, che le ha
        val copiaDelGiorno = cartella.file.keys.first { it.startsWith("copia-giorno-") }
        val ripristinata = m.ripristinaCopia(copiaDelGiorno, t0 + 4000)!!
        assertEquals(setOf("70078", "05000"), ripristinata.preferiti)
        // un file di Palina su un telefono nuovo (dopo aver reinstallato l'app) le riporta
        val nuovo = MotoreSincronia(Cartella(), InfoDispositivo("bbbb", "iPhone", "ios"))
        nuovo.avvia(VistaUtente(), t0 + 5000)
        val importato = nuovo.importa(m.esporta(t0 + 5000), t0 + 6000)
        assertEquals(setOf("70078", "05000"), importato.vista?.preferiti)
        assertEquals("Lavoro", importato.vista?.nomi?.get("70078"))
        // file sbagliati
        assertFalse(nuovo.importa("{}", t0).riuscita)
        assertEquals(TestiBackup.FILE_VECCHIO, nuovo.importa(m.esporta(t0), t0 + 2 * UN_ANNO_MS).messaggio)
    }

    @Test
    fun dueDispositiviAttraversoUnCanale() {
        val a = MotoreSincronia(Cartella(), InfoDispositivo("aaaa", "Pixel 7", "android"))
        val b = MotoreSincronia(Cartella(), InfoDispositivo("bbbb", "iPhone", "ios"))
        a.avvia(iniziale, t0)
        b.avvia(VistaUtente(preferiti = setOf("80000")), t0 + 100)
        // ognuno scrive il proprio file con tutto e legge quello dell'altro
        val vb = b.riceviTesti(listOf(a.fileDaInviare(t0 + 200)), "Google Drive", t0 + 200)
        assertEquals(setOf("70078", "05000", "80000"), vb?.preferiti)
        val va = a.riceviTesti(listOf(b.fileDaInviare(t0 + 300)), "Google Drive", t0 + 300)
        assertEquals(setOf("70078", "05000", "80000"), va?.preferiti)
        // niente di nuovo: nessuna vista da applicare
        assertNull(a.riceviTesti(listOf(b.fileDaInviare(t0 + 400)), "Google Drive", t0 + 400))
        val elenco = a.dispositivi(t0 + 60_000 * 3)
        assertEquals(listOf("Pixel 7", "iPhone"), elenco.map { it.nome })
        assertTrue(elenco[0].questo)
        assertEquals("Google Drive · ultimo allineamento 2 minuti fa", elenco[1].sotto)
        a.rimuoviDispositivo("bbbb")
        assertEquals(1, a.dispositivi(t0).size)
        // la cartella di a, riaperta, ha gli stessi dati
        assertEquals("Allineato adesso", a.stato(t0 + 400))
    }
}
