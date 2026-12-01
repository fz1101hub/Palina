package it.palinaroma.dati

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TransitousTest {
    @Test
    fun leggeIlJson() {
        val v = Json.leggi("""{"a": [1, -2.5e2, true, null, "x\"y\\zè🚌"], "b": {}, "c": []}""").comeOggetto()
        val a = v["a"] as List<*>
        assertEquals(1.0, a[0])
        assertEquals(-250.0, a[1])
        assertEquals(true, a[2])
        assertNull(a[3])
        assertEquals("x\"y\\zè🚌", a[4])
        assertTrue(v.oggetto("b")!!.isEmpty())
        assertTrue(v.oggetti("c").isEmpty())
        assertTrue(runCatching { Json.leggi("{\"a\": }") }.isFailure)
        assertTrue(runCatching { Json.leggi("[1, 2") }.isFailure)
        assertTrue(runCatching { Json.leggi("{} x") }.isFailure)
    }

    @Test
    fun rifiutaIlJsonTroppoAnnidato() {
        assertEquals(1, (Json.leggi("[".repeat(150) + "]".repeat(150)) as List<*>).size)
        var errore: Exception? = null
        try {
            Json.leggi("[".repeat(100_000))
        } catch (e: IllegalArgumentException) {
            errore = e
        }
        assertTrue(errore?.message.orEmpty().contains("troppi livelli"))
        // dopo due valori annidati uno accanto all'altro il conteggio riparte
        assertEquals(2, (Json.leggi("[" + "[[[]]],".repeat(1) + "[[[]]]" + "]") as List<*>).size)
    }

    @Test
    fun decodificaLePolilinee() {
        // esempio della documentazione di Google (precisione 5)
        val punti = decodificaPolilinea("_p~iF~ps|U_ulLnnqC_mqNvxq`@", 5)
        assertEquals(3, punti.size)
        assertEquals(38.5, punti[0].lat, 1e-9)
        assertEquals(-120.2, punti[0].lon, 1e-9)
        assertEquals(43.252, punti[2].lat, 1e-9)
        assertEquals(-126.453, punti[2].lon, 1e-9)
        // stessa geometria a precisione 6 e 7: andata e ritorno
        listOf(6, 7).forEach { p ->
            val roma = listOf(Punto(41.901234, 12.501234), Punto(41.8986, 12.4768), Punto(41.890251, 12.492373))
            val ritorno = decodificaPolilinea(codificaPerTest(roma, p), p)
            assertEquals(roma.size, ritorno.size)
            roma.zip(ritorno).forEach { (x, y) ->
                assertEquals(x.lat, y.lat, 1e-6)
                assertEquals(x.lon, y.lon, 1e-6)
            }
        }
        // stringa troncata: niente eccezioni
        assertEquals(1, decodificaPolilinea("_p~iF~ps|U_ulL", 5).size)
    }

    @Test
    fun costruisceGliIndirizzi() {
        val da = Luogo("Casa", "", 41.9, 12.5, TipoLuogo.INDIRIZZO)
        val a = Luogo("Colosseo", "Roma", 41.890251, 12.492373, TipoLuogo.LUOGO)
        val url = urlTragitti(da, a, 1_793_740_320_456L, arrivaEntro = true, cursore = "abc=")
        assertTrue(url.startsWith("https://api.transitous.org/api/v5/plan?"))
        assertTrue(url.contains("fromPlace=41.900000%2C12.500000"))
        assertTrue(url.contains("toPlace=41.890251%2C12.492373"))
        assertTrue(url.contains("time=2026-11-03T21%3A12%3A00Z"))
        assertTrue(url.contains("arriveBy=true"))
        assertTrue(url.contains("pageCursor=abc%3D"))
        val adesso = urlTragitti(da, a, null, arrivaEntro = false, cursore = null)
        assertFalse(adesso.contains("time="))
        assertFalse(adesso.contains("arriveBy"))
        val cerca = urlLuoghi("via del corso 12", Punto(41.9028, 12.4964))
        assertEquals(
            "https://api.transitous.org/api/v1/geocode?text=via+del+corso+12&language=it&numResults=8&place=41.90%2C12.50",
            cerca,
        )
        // la posizione serve solo a preferire i risultati in zona: mai quella esatta
        assertFalse(urlLuoghi("bar", Punto(41.912345, 12.498765)).contains("41.912"))
    }

    @Test
    fun coordinateSempreColPunto() {
        val prima = java.util.Locale.getDefault()
        try {
            java.util.Locale.setDefault(java.util.Locale.ITALY)
            assertEquals("41.900000,12.500000", Luogo("x", "", 41.9, 12.5, TipoLuogo.LUOGO).coordinate)
        } finally {
            java.util.Locale.setDefault(prima)
        }
    }

    @Test
    fun leggeIRisultatiDellaRicerca() {
        val json = """[
          {"type":"ADDRESS","name":"Via del Corso","houseNumber":"12","id":"a1","lat":41.9,"lon":12.48,
           "tokens":[],"score":1,"areas":[{"name":"Italia","adminLevel":2,"matched":false},
           {"name":"Roma","adminLevel":8,"matched":false,"default":true},{"name":"Trevi","adminLevel":10,"matched":false,"unique":true}]},
          {"type":"STOP","name":"TERMINI (MA-MB-FS)","id":"s1","lat":41.901,"lon":12.501,"tokens":[],"score":1,
           "areas":[{"name":"Roma","adminLevel":8,"matched":false}]},
          {"type":"PLACE","name":"Colosseo","id":"p1","lat":41.8902,"lon":12.4922,"tokens":[],"score":1,"areas":[]},
          {"type":"PLACE","name":"Senza coordinate","id":"p2","tokens":[],"score":1,"areas":[]}
        ]"""
        val luoghi = leggiLuoghi(json)
        assertEquals(3, luoghi.size)
        assertEquals("Via del Corso, 12", luoghi[0].nome)
        assertEquals("Roma, Trevi", luoghi[0].dettaglio)
        assertEquals(TipoLuogo.INDIRIZZO, luoghi[0].tipo)
        assertEquals("Termini (MA-MB-FS)", luoghi[1].nome)
        assertEquals("Roma", luoghi[1].dettaglio)
        assertEquals(TipoLuogo.FERMATA, luoghi[1].tipo)
        assertEquals("", luoghi[2].dettaglio)
    }

    @Test
    fun indicazioniAPiediSenzaRipetizioni() {
        val passi = listOf(
            Passo("DEPART", "Via Marsala", 120.0),
            Passo("CONTINUE", "", 30.0),
            Passo("CONTINUE", "Via Marsala", 10.0),
            Passo("RIGHT", "Via Cavour", 200.0),
            Passo("CONTINUE", "Via Cavour", 40.0),
            Passo("CONTINUE", "Piazza del Colosseo", 90.0),
            Passo("CONTINUE", "", 5.0),
            Passo("STAIRS", "", 0.0),
        )
        assertEquals(
            listOf(
                Passo("DEPART", "Via Marsala", 160.0),
                Passo("RIGHT", "Via Cavour", 240.0),
                Passo("CONTINUE", "Piazza del Colosseo", 95.0),
                Passo("STAIRS", "", 0.0),
            ),
            passiUtili(passi),
        )
    }

    @Test
    fun senzaGradiniERitardoTipico() {
        val da = Luogo("Casa", "", 41.9, 12.5, TipoLuogo.INDIRIZZO)
        val a = Luogo("Colosseo", "", 41.89, 12.49, TipoLuogo.INDIRIZZO)
        try {
            assertFalse(urlTragitti(da, a, null, false, null).contains("pedestrianProfile"))
            OpzioniTragitti.senzaGradini = true
            assertTrue(urlTragitti(da, a, null, false, null).contains("pedestrianProfile=WHEELCHAIR"))
            val json = RISPOSTA.replace(
                "\"agencyName\": \"ATAC\",",
                "\"agencyName\": \"ATAC\", \"wheelchairAccessible\": true, \"routeId\": \"it-Lazio-Rome_714\",",
            )
            val t = leggiTragitti(json, "Casa", "Colosseo").tragitti[0]
            val bus = t.tratti[1]
            assertEquals(true, bus.accessibile)
            assertNull(t.tratti[2].accessibile)
            // il 714 alle 20:20 di martedi' (fascia F17): di solito 3 minuti di ritardo
            val d = leggiAffidabilita("""{"v":1,"aggiornato":1,"giorni":12,"linee":{"714":{"F17":[340,190,78,9]}}}""")
            assertEquals("mezzo accessibile · di solito +3′", noteTratto(bus, d))
            assertEquals("", noteTratto(t.tratti[2], d))
            OpzioniTragitti.senzaGradini = false
            assertEquals("di solito +3′", noteTratto(bus, d))
            assertEquals("di solito +3′", dettaglioTragitto(t, d).blocchi[1].note)
        } finally {
            OpzioniTragitti.senzaGradini = false
        }
    }

    @Test
    fun leggeITragitti() {
        val r = leggiTragitti(RISPOSTA, "Casa", "Colosseo")
        assertEquals(1, r.tragitti.size)
        assertEquals("CUR-PRIMA", r.cursorePrima)
        assertEquals("CUR-DOPO", r.cursoreDopo)
        val t = r.tragitti[0]
        assertEquals(1, t.cambi)
        assertEquals(1980, t.durata)
        assertEquals(4, t.tratti.size)
        assertEquals(listOf("714", "Metro B"), t.mezzi.map { it.linea })
        assertEquals(8, t.minutiAPiedi)

        val piedi = t.tratti[0]
        assertTrue(piedi.aPiedi)
        assertEquals("Casa", piedi.da.nome)
        assertEquals("Termini (MA-MB-FS)", piedi.a.nome)
        assertEquals(2, piedi.passi.size)
        assertEquals("Parti in Via Marsala", piedi.passi[0].testo)
        assertEquals("Gira a destra", piedi.passi[1].testo)
        assertEquals(2, piedi.forma.size)

        val bus = t.tratti[1]
        assertEquals("Bus", bus.nomeMezzo)
        assertEquals("Palazzo dello Sport", bus.direzione)
        assertEquals(2, bus.ritardoMinuti)
        assertTrue(bus.tempoReale)
        assertEquals("70243", bus.da.codice)
        assertEquals(1, bus.intermedie.size)
        assertEquals(listOf("Deviazione per lavori"), bus.avvisi)
        assertEquals(0xFF862633.toInt(), bus.colore)
        assertEquals("20261103_20:18_it-Lazio-Rome_T714A", bus.corsaId)
        val vettura = MezzoRT("T714A", "714", 0, 41.9, 12.5, "4521")
        assertEquals(vettura, mezzoDellaCorsa(listOf(MezzoRT("XT714A", "714", 0, 0.0, 0.0, "x"), vettura), bus.corsaId))
        assertNull(mezzoDellaCorsa(listOf(vettura), "T714"))
        assertNull(mezzoDellaCorsa(listOf(vettura), ""))

        val metro = t.tratti[2]
        assertEquals("Metro", metro.nomeMezzo)
        assertEquals("Colosseo", t.tratti[3].a.nome)

        val solo = r.soloAPiedi!!
        assertEquals(1, solo.tratti.size)
        assertEquals(2400.0, solo.metriAPiedi, 0.1)
    }

    @Test
    fun ricordaILuoghi() {
        val l = Luogo("Via A|B", "Roma", 41.9, 12.5, TipoLuogo.INDIRIZZO)
        val riletto = luogoDaRiga(l.inRiga())!!
        assertEquals("Via A/B", riletto.nome)
        assertEquals(41.9, riletto.lat, 1e-9)
        assertNull(luogoDaRiga(Luogo.posizione().inRiga()))
        assertNull(luogoDaRiga("rotta"))
    }

    @Test
    fun scriveDurateEDistanze() {
        assertEquals("1 min", testoDurata(20))
        assertEquals("35 min", testoDurata(35 * 60))
        assertEquals("1 h 05 min", testoDurata(65 * 60))
        assertEquals("450 m", testoMetri(456.0))
        assertEquals("meno di 10 m", testoMetri(4.0))
        assertEquals("10 m", testoMetri(10.0))
        assertEquals("3,2 km", testoMetri(3240.0))
        assertTrue(messaggioErrore(500, "").contains("non risponde"))
        assertTrue(messaggioErrore(400, """{"error":"no stop found"}""").contains("no stop found"))
        assertEquals("Metro A", nomeLinea("MEA", null, "SUBWAY"))
        assertEquals("MEA", nomeLinea("MEA", null, "BUS"))
        assertEquals("FL1", nomeLinea("FL1", null, "RAIL"))
        assertEquals("Termini-Lido", nomeLinea("", "Termini-Lido", "RAIL"))
    }

    @Test
    fun leggeLePartenzeDallaFermata() {
        val url = urlPartenze("70243", 41.9, 12.5)
        assertTrue(url.startsWith("https://api.transitous.org/api/v5/stoptimes?stopId=it-Lazio-Rome_70243&center=41.900000%2C12.500000"))
        assertTrue(url.contains("radius=30") && url.contains("window=5400"))
        fun voce(nome: String, codice: String, lat: Double?, lon: Double?, ora: String, linea: String, altro: String = "") =
            """{"place": {"name": "$nome", "stopId": "$codice"""" +
                (if (lat != null) ""","lat": $lat, "lon": $lon""" else "") +
                """, "departure": "2026-11-09T$ora:00Z"}, "mode": "BUS", "realTime": false, "headsign": "X",
                "tripId": "t-$linea-$ora", "routeId": "r", "directionId": "0", "routeShortName": "$linea",
                "cancelled": false, "tripCancelled": false, "pickupDropoffType": "NORMAL"$altro}"""
        val json = """{"place": {}, "previousPageCursor": "", "nextPageCursor": "", "stopTimes": [
          {"place": {"name": "Termini", "stopId": "it-Lazio-Rome_70243", "lat": 41.9, "lon": 12.5,
                     "departure": "2026-11-09T02:51:00Z", "scheduledDeparture": "2026-11-09T02:50:00Z"},
           "mode": "BUS", "realTime": true, "headsign": "PIAZZA VENEZIA", "tripId": "20261109_03:30_it-Lazio-Rome_N1#55",
           "routeId": "it-Lazio-Rome_n1", "directionId": "1", "routeShortName": "n1", "cancelled": false, "tripCancelled": false,
           "pickupDropoffType": "NORMAL"},
          ${voce("Termini", "it-Lazio-Rome_70243", null, null, "03:20", "n5")},
          ${voce("Termini", "it-Lazio-Rome_70243", 41.9, 12.5, "03:25", "n7", ""","pickupDropoffType2": 0""").replace("NORMAL", "NOT_ALLOWED")},
          ${voce("Termini lato opposto", "it-Lazio-Rome_70244", 41.9002, 12.5, "02:55", "n2")},
          ${voce("Termini", "it-Lazio-Cotral_70243", 41.95, 12.6, "02:56", "COTRAL")},
          ${voce("Termini (palo Cotral)", "it-Lazio-Cotral_9", 41.90004, 12.5, "02:57", "C9")},
          ${voce("Termini", "it-Lazio-Rome_70243-bis", 41.98, 12.40, "02:58", "lontano")}
        ]}"""
        val partenze = leggiPartenze(json, "70243", 41.9, 12.5)
        // la fermata stessa (anche senza coordinate) e il palo Cotral nello stesso punto; non l'altro lato
        // della strada (22 m), ne' le fermate con lo stesso numero o lo stesso nome in altre zone
        assertEquals(listOf("n1", "n5", "C9"), partenze.map { it.linea })
        val n1 = partenze[0]
        assertEquals("Piazza Venezia", n1.capolinea)
        assertEquals(1, n1.direzione)
        assertTrue(n1.tempoReale)
        assertEquals(60_000L, n1.orario - n1.previsto)
        assertEquals(0, partenze[1].direzione)
        // con un codice che Transitous non conosce restano solo le partenze nello stesso punto
        assertEquals(listOf("n1", "C9"), leggiPartenze(json, "99999", 41.9, 12.5).map { it.linea })
    }

    private fun codificaPerTest(punti: List<Punto>, precisione: Int): String {
        val fattore = Math.pow(10.0, precisione.toDouble())
        val sb = StringBuilder()
        var latPrec = 0L
        var lonPrec = 0L
        fun valore(v: Long) {
            var x = if (v < 0) (v shl 1).inv() else v shl 1
            while (x >= 0x20) {
                sb.append(((0x20 or (x and 0x1f).toInt()) + 63).toChar())
                x = x shr 5
            }
            sb.append((x.toInt() + 63).toChar())
        }
        punti.forEach { p ->
            val lat = Math.round(p.lat * fattore)
            val lon = Math.round(p.lon * fattore)
            valore(lat - latPrec)
            valore(lon - lonPrec)
            latPrec = lat
            lonPrec = lon
        }
        return sb.toString()
    }

    private val RISPOSTA = """{
      "requestParameters": {}, "debugOutput": {},
      "from": {"name": "START", "lat": 41.9, "lon": 12.5},
      "to": {"name": "END", "lat": 41.8902, "lon": 12.4922},
      "previousPageCursor": "CUR-PRIMA", "nextPageCursor": "CUR-DOPO",
      "direct": [{"duration": 1800, "startTime": "2026-11-03T19:10:00Z", "endTime": "2026-11-03T19:40:00Z",
        "transfers": 0, "id": "d", "legs": [{"mode": "WALK", "duration": 1800, "distance": 2400,
          "startTime": "2026-11-03T19:10:00Z", "endTime": "2026-11-03T19:40:00Z",
          "scheduledStartTime": "2026-11-03T19:10:00Z", "scheduledEndTime": "2026-11-03T19:40:00Z",
          "realTime": false, "scheduled": true,
          "from": {"name": "START", "lat": 41.9, "lon": 12.5}, "to": {"name": "END", "lat": 41.8902, "lon": 12.4922},
          "legGeometry": {"points": "", "precision": 6, "length": 0}}]}],
      "itineraries": [{
        "duration": 1980, "startTime": "2026-11-03T19:12:00Z", "endTime": "2026-11-03T19:45:00Z",
        "transfers": 1, "id": "i1",
        "legs": [
          {"mode": "WALK", "duration": 300, "distance": 380,
           "startTime": "2026-11-03T19:12:00Z", "endTime": "2026-11-03T19:17:00Z",
           "scheduledStartTime": "2026-11-03T19:12:00Z", "scheduledEndTime": "2026-11-03T19:17:00Z",
           "realTime": false, "scheduled": true,
           "from": {"name": "START", "lat": 41.9, "lon": 12.5, "vertexType": "NORMAL"},
           "to": {"name": "TERMINI (MA-MB-FS)", "stopId": "it-rome_70243", "stopCode": "70243", "lat": 41.901, "lon": 12.501, "vertexType": "TRANSIT"},
           "legGeometry": {"points": "_}j|nA_a}yVo}@o}@", "precision": 6, "length": 2},
           "steps": [
             {"relativeDirection": "DEPART", "distance": 120, "streetName": "Via Marsala", "fromLevel": 0, "toLevel": 0, "exit": "", "stayOn": false, "area": false, "polyline": {"points": "", "precision": 6, "length": 0}},
             {"relativeDirection": "RIGHT", "distance": 260, "streetName": "", "fromLevel": 0, "toLevel": 0, "exit": "", "stayOn": false, "area": false, "polyline": {"points": "", "precision": 6, "length": 0}},
             {"relativeDirection": "CONTINUE", "distance": 0, "streetName": "x", "fromLevel": 0, "toLevel": 0, "exit": "", "stayOn": false, "area": false, "polyline": {"points": "", "precision": 6, "length": 0}}
           ]},
          {"mode": "BUS", "duration": 720, "routeShortName": "714", "tripId": "20261103_20:18_it-Lazio-Rome_T714A", "headsign": "PALAZZO DELLO SPORT", "routeColor": "862633",
           "agencyName": "ATAC", "realTime": true, "scheduled": true,
           "startTime": "2026-11-03T19:20:00Z", "endTime": "2026-11-03T19:32:00Z",
           "scheduledStartTime": "2026-11-03T19:18:00Z", "scheduledEndTime": "2026-11-03T19:30:00Z",
           "from": {"name": "TERMINI (MA-MB-FS)", "stopId": "it-rome_70243", "stopCode": "70243", "lat": 41.901, "lon": 12.501,
                    "departure": "2026-11-03T19:20:00Z", "scheduledDeparture": "2026-11-03T19:18:00Z"},
           "to": {"name": "Piramide", "stopId": "it-rome_71111", "lat": 41.876, "lon": 12.481,
                  "arrival": "2026-11-03T19:32:00Z", "scheduledArrival": "2026-11-03T19:30:00Z"},
           "intermediateStops": [{"name": "Santa Maria Maggiore", "lat": 41.897, "lon": 12.498, "arrival": "2026-11-03T19:24:00Z"}],
           "alerts": [{"headerText": "Deviazione per lavori", "descriptionText": "..."}, {"headerText": "Deviazione per lavori", "descriptionText": "..."}],
           "legGeometry": {"points": "", "precision": 6, "length": 0}},
          {"mode": "SUBWAY", "duration": 360, "routeShortName": "MEB", "headsign": "Laurentina", "realTime": false, "scheduled": true,
           "startTime": "2026-11-03T19:35:00Z", "endTime": "2026-11-03T19:41:00Z",
           "scheduledStartTime": "2026-11-03T19:35:00Z", "scheduledEndTime": "2026-11-03T19:41:00Z",
           "from": {"name": "Piramide", "lat": 41.876, "lon": 12.481}, "to": {"name": "Colosseo", "lat": 41.8913, "lon": 12.4911},
           "legGeometry": {"points": "", "precision": 6, "length": 0}},
          {"mode": "WALK", "duration": 180, "distance": 200,
           "startTime": "2026-11-03T19:41:00Z", "endTime": "2026-11-03T19:45:00Z",
           "scheduledStartTime": "2026-11-03T19:41:00Z", "scheduledEndTime": "2026-11-03T19:45:00Z",
           "realTime": false, "scheduled": true,
           "from": {"name": "Colosseo", "lat": 41.8913, "lon": 12.4911}, "to": {"name": "END", "lat": 41.8902, "lon": 12.4922},
           "legGeometry": {"points": "", "precision": 6, "length": 0}}
        ]
      }]
    }"""
}
