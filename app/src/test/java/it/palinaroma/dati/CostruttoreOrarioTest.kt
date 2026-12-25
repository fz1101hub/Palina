package it.palinaroma.dati

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class CostruttoreOrarioTest {

    private class Raccolta : DestinazioneOrario {
        val linee = mutableMapOf<String, String>()
        val fermate = mutableMapOf<String, String>()
        val corse = mutableMapOf<String, String>()
        val direzioni = mutableMapOf<String, Int>()
        val percorsi = mutableMapOf<Pair<String, Int>, Pair<String, List<String>>>()
        val fermataLinee = mutableSetOf<Triple<String, String, Int>>()
        val forme = mutableMapOf<String, List<Punto>>()
        val schemi = mutableMapOf<Int, Pair<String, List<String>>>()
        val secondi = mutableMapOf<Int, List<Int>>()
        val durate = mutableMapOf<Int, List<Int>>()
        val partenze = mutableMapOf<Pair<Int, Int>, List<Int>>()
        val servizi = mutableSetOf<Pair<String, Int>>()

        override fun schema(id: Int, linea: String, direzione: Int, capolinea: String, fermate: List<String>, secondi: List<Int>, durate: List<Int>) {
            schemi[id] = "$linea/$direzione" to fermate
            this.secondi[id] = secondi
            this.durate[id] = durate
        }

        override fun partenze(schema: Int, servizio: Int, minuti: List<Int>) {
            partenze[schema to servizio] = minuti
        }

        override fun servizio(giorno: String, servizio: Int) {
            servizi.add(giorno to servizio)
        }

        override fun linea(id: String, nome: String, descrizione: String, tipo: Int, colore: String, coloreTesto: String) {
            linee[id] = nome
        }

        override fun fermata(id: String, codice: String, nome: String, lat: Double, lon: Double) {
            fermate[id] = nome
        }

        override fun corsa(id: String, linea: String, direzione: Int, capolinea: String) {
            corse[id] = capolinea
            direzioni[id] = direzione
        }

        override fun percorso(linea: String, direzione: Int, capolinea: String, forma: String, fermate: List<String>) {
            percorsi[linea to direzione] = capolinea to fermate
        }

        override fun fermataLinea(fermata: String, linea: String, direzione: Int, capolinea: String) {
            fermataLinee.add(Triple(fermata, linea, direzione))
        }

        override fun forma(id: String, punti: List<Punto>) {
            forme[id] = punti
        }
    }

    private fun zip(file: File, contenuti: Map<String, String>) {
        ZipOutputStream(file.outputStream()).use { z ->
            for ((nome, testo) in contenuti) {
                z.putNextEntry(ZipEntry(nome))
                z.write(testo.toByteArray())
                z.closeEntry()
            }
        }
    }

    @Test
    fun costruisceLeTabelle() {
        val file = File.createTempFile("orario", ".zip")
        zip(
            file,
            mapOf(
                "routes.txt" to "route_id,agency_id,route_short_name,route_long_name,route_type\n" +
                    "714,ATAC,714,,3\n8,ATAC,8,\"Casaletto - Venezia\",0\n",
                "stops.txt" to "﻿stop_id,stop_code,stop_name,stop_lat,stop_lon,location_type\n" +
                    "A,70001,TERMINI,41.90,12.50,\nB,70002,VIA NAZIONALE,41.90,12.49,0\n" +
                    "C,70003,PALASPORT,41.83,12.46,0\nS,,STAZIONE,41.90,12.50,1\n",
                "trips.txt" to "route_id,service_id,trip_id,trip_headsign,direction_id,shape_id\n" +
                    "714,F,t1,PALAZZO DELLO SPORT,0,s1\n714,F,t2,PALAZZO DELLO SPORT,0,s1\n" +
                    "714,F,t3,TERMINI,1,s2\n8,F,t4,CASALETTO,0,\n",
                "stop_times.txt" to "trip_id,arrival_time,departure_time,stop_id,stop_sequence\n" +
                    // t1 e' corta, t2 e' la corsa completa: il percorso tipico e' quello di t2
                    "t1,08:00:00,08:00:00,B,1\nt1,08:10:00,08:10:00,C,2\n" +
                    "t2,09:00:00,09:00:00,C,3\nt2,08:50:00,08:50:00,B,2\nt2,08:40:00,08:40:00,A,1\n" +
                    "t3,10:00:00,10:00:00,C,1\nt3,10:20:00,10:20:00,A,2\n" +
                    "t4,11:00:00,11:00:00,B,1\n",
                "shapes.txt" to "shape_id,shape_pt_lat,shape_pt_lon,shape_pt_sequence\n" +
                    "s1,41.83,12.46,3\ns1,41.90,12.50,1\ns1,41.90,12.49,2\ns1,41.900001,12.490001,2\n" +
                    "s9,1,1,1\n",
            ),
        )
        val raccolta = Raccolta()
        ZipFile(file).use { CostruttoreOrario(it, raccolta).costruisci() }
        file.delete()

        assertEquals(setOf("714", "8"), raccolta.linee.keys)
        assertEquals(setOf("A", "B", "C"), raccolta.fermate.keys)  // la stazione (tipo 1) non c'e'
        assertEquals(4, raccolta.corse.size)

        assertEquals(setOf("714" to 0, "714" to 1, "8" to 0), raccolta.percorsi.keys)
        val (capolinea, fermate) = raccolta.percorsi.getValue("714" to 0)
        assertEquals("PALAZZO DELLO SPORT", capolinea)
        assertEquals(listOf("A", "B", "C"), fermate)
        assertEquals(listOf("C", "A"), raccolta.percorsi.getValue("714" to 1).second)
        assertEquals(listOf("B"), raccolta.percorsi.getValue("8" to 0).second)

        assertTrue(Triple("B", "714", 0) in raccolta.fermataLinee)
        assertTrue(Triple("B", "8", 0) in raccolta.fermataLinee)
        assertTrue(Triple("A", "714", 1) in raccolta.fermataLinee)

        // solo i tracciati usati, ordinati e senza punti doppi
        assertEquals(setOf("s1"), raccolta.forme.keys)
        assertEquals(listOf(41.90, 41.90, 41.83), raccolta.forme.getValue("s1").map { it.lat })
    }

    @Test
    fun ricavaLaDirezioneSeManca() {
        val file = File.createTempFile("orario", ".zip")
        zip(
            file,
            mapOf(
                "routes.txt" to "route_id,route_short_name,route_type\n64,64,3\n3,3,0\n",
                "stops.txt" to "stop_id,stop_name,stop_lat,stop_lon\n" +
                    "T,TERMINI,41.900,12.500\nV,VENEZIA,41.896,12.482\nP,STAZ.NE S. PIETRO,41.893,12.454\n" +
                    "G,GIANICOLENSE,41.880,12.460\n",
                // niente direction_id per la 64; la 3 ce l'ha ma sempre uguale
                "trips.txt" to "route_id,service_id,trip_id,trip_headsign,shape_id\n" +
                    "64,F,a1,STAZ.NE S. PIETRO,\n64,F,a2,STAZ.NE S. PIETRO,\n64,F,a3,,\n" +
                    "64,F,r1,TERMINI,\n64,F,r2,,\n" +
                    "3,F,c1,GIANICOLENSE,\n",
                "stop_times.txt" to "trip_id,stop_id,stop_sequence\n" +
                    "a1,T,1\na1,V,2\na1,P,3\na2,T,1\na2,V,2\na2,P,3\n" +
                    // a3: corsa limitata che parte da Venezia, stessa direzione
                    "a3,V,1\na3,P,2\n" +
                    "r1,P,1\nr1,V,2\nr1,T,3\n" +
                    // r2: limitata al ritorno, senza capolinea scritto
                    "r2,P,1\nr2,V,2\n" +
                    "c1,T,1\nc1,G,2\n",
            ),
        )
        val raccolta = Raccolta()
        ZipFile(file).use { CostruttoreOrario(it, raccolta).costruisci() }
        file.delete()

        assertEquals(setOf("64" to 0, "64" to 1, "3" to 0), raccolta.percorsi.keys)
        assertEquals("STAZ.NE S. PIETRO" to listOf("T", "V", "P"), raccolta.percorsi.getValue("64" to 0))
        assertEquals("TERMINI" to listOf("P", "V", "T"), raccolta.percorsi.getValue("64" to 1))
        assertEquals(mapOf("a1" to 0, "a2" to 0, "a3" to 0, "r1" to 1, "r2" to 1, "c1" to 0), raccolta.direzioni)
        // senza trip_headsign il capolinea e' il nome dell'ultima fermata
        assertEquals("STAZ.NE S. PIETRO", raccolta.corse.getValue("a3"))
        assertEquals("VENEZIA", raccolta.corse.getValue("r2"))
        assertTrue(Triple("V", "64", 1) in raccolta.fermataLinee)
    }

    /** Le partenze per i tragitti senza rete: una sequenza di fermate per volta, compatte per giorno di servizio. */
    @Test
    fun partenzeProgrammate() {
        val file = File.createTempFile("orario", ".zip")
        zip(
            file,
            mapOf(
                "routes.txt" to "route_id,route_short_name,route_type\n64,64,3\n",
                "stops.txt" to "stop_id,stop_name,stop_lat,stop_lon\nA,A,41.90,12.50\nB,B,41.90,12.49\nC,C,41.89,12.46\n",
                "trips.txt" to "route_id,service_id,trip_id,direction_id\n" +
                    "64,F,t1,0\n64,F,t2,0\n64,S,t3,0\n64,F,corta,0\n64,N,notte,0\n64,F,rotta,0\n",
                "stop_times.txt" to "trip_id,arrival_time,departure_time,stop_id,stop_sequence\n" +
                    "t1,08:00:00,08:00:00,A,1\nt1,08:05:30,08:06:00,B,2\nt1,08:20:00,08:20:00,C,3\n" +
                    // la stessa sequenza, con le righe in disordine e piu' lenta
                    "t2,08:50:00,08:50:00,C,3\nt2,08:20:00,08:20:00,A,1\nt2,08:32:00,08:32:00,B,2\n" +
                    "t3,09:00:00,09:00:00,A,1\nt3,09:05:00,09:05:00,B,2\nt3,09:15:00,09:15:00,C,3\n" +
                    "corta,07:00:00,07:00:00,B,1\ncorta,07:10:00,07:10:00,C,2\n" +
                    // dopo mezzanotte resta nel giorno di servizio prima
                    "notte,25:10:00,25:10:00,A,1\nnotte,25:15:00,25:15:00,B,2\nnotte,25:25:00,25:25:00,C,3\n" +
                    "rotta,10:00:00,10:00:00,A,1\n",
                "calendar.txt" to "service_id,monday,tuesday,wednesday,thursday,friday,saturday,sunday,start_date,end_date\n" +
                    "F,1,1,1,1,1,0,0,20261221,20261227\nS,0,0,0,0,0,1,0,20261221,20261227\n" +
                    // cominciato piu' di quattro mesi fa e ancora in corso: deve arrivare a oggi
                    "N,1,1,1,1,1,1,1,20200101,20991231\n",
                "calendar_dates.txt" to "service_id,date,exception_type\nF,20261225,2\nS,20261225,1\nN,20261224,1\n",
            ),
        )
        val r = Raccolta()
        ZipFile(file).use { CostruttoreOrario(it, r).costruisci() }
        file.delete()

        assertEquals(setOf("64/0" to listOf("A", "B", "C"), "64/0" to listOf("B", "C")), r.schemi.values.toSet())
        val lungo = r.schemi.entries.single { it.value.second.size == 3 }.key
        val corto = r.schemi.entries.single { it.value.second.size == 2 }.key
        assertEquals(listOf(0, 360, 1200), r.secondi[lungo])
        assertEquals(30, r.durate.getValue(lungo).size)
        assertEquals("la media delle due corse delle 8", 1500, r.durate.getValue(lungo)[8])
        assertEquals(900, r.durate.getValue(lungo)[25])
        assertEquals(0, r.durate.getValue(lungo)[7])
        // i servizi sono numerati come compaiono: F 0, S 1, N 2
        assertEquals(mapOf((lungo to 0) to listOf(480, 500), (lungo to 1) to listOf(540), (lungo to 2) to listOf(1510), (corto to 0) to listOf(420)), r.partenze)
        val oggi = java.time.LocalDate.now()
        val lunghi = r.servizi.filter { it.second == 2 }.map { it.first }.toSet()
        assertTrue((-7L..100L).all { oggi.plusDays(it).toString().replace("-", "") in lunghi })
        assertTrue("al massimo quattro mesi", lunghi.size in 100..130)
        assertEquals(
            setOf("20261221" to 0, "20261222" to 0, "20261223" to 0, "20261224" to 0, "20261225" to 1, "20261226" to 1),
            r.servizi.filter { it.second != 2 }.toSet(),
        )
    }
}
