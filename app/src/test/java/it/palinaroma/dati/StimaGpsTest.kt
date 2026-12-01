package it.palinaroma.dati

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** L'arrivo stimato dalla posizione GPS del bus, lungo le fermate della linea. */
class StimaGpsTest {
    // cinque fermate su via Nazionale, circa 300 m l'una dall'altra (verso ovest)
    private val percorso = (0 until 5).map { i -> Fermata("F$i", "$i", "Fermata $i", 41.9010, 12.4970 - i * 0.0036) }
    private val adesso = 1_793_700_000L

    private fun mezzo(lat: Double, lon: Double, fermata: String = "", rilevato: Long = adesso) =
        MezzoRT("corsa", "64", 0, lat, lon, "1234", rilevato = rilevato, fermataId = fermata)

    @Test
    fun prossimaFermata() {
        // a meta' tra F1 e F2: la prossima e' F2
        assertEquals(2, prossimaFermataSulPercorso(41.9010, 12.4970 - 1.5 * 0.0036, percorso))
        // ferma a F0 (inizio)
        assertEquals(0, prossimaFermataSulPercorso(41.9010, 12.4970, percorso))
        // a 1 km dal percorso: altrove
        assertNull(prossimaFermataSulPercorso(41.9100, 12.4900, percorso))
    }

    @Test
    fun stimaLungoIlPercorso() {
        // a meta' tra F1 e F2, verso F4: 2,5 tratti da ~300 m = ~750 m, a 3,9 m/s con le curve
        val stima = stimaArrivoGps(mezzo(41.9010, 12.4970 - 1.5 * 0.0036), percorso, "F4", adesso)!!
        val minuti = (stima - adesso) / 60.0
        assertTrue("minuti $minuti", minuti in 3.0..5.0)
        // la fermata detta dal feed (la stessa della posizione) da' la stessa stima
        assertEquals(stima, stimaArrivoGps(mezzo(41.9010, 12.4970 - 1.5 * 0.0036, fermata = "F2"), percorso, "F4", adesso))
        // se il feed dice che ha gia' passato la fermata, niente stima
        assertNull(stimaArrivoGps(mezzo(41.9010, 12.4970 - 1.5 * 0.0036, fermata = "F4"), percorso, "F3", adesso))
        // gia' passato, o fermata fuori dal percorso: niente stima (resta l'orario)
        assertNull(stimaArrivoGps(mezzo(41.9010, 12.4970 - 3.5 * 0.0036), percorso, "F2", adesso))
        assertNull(stimaArrivoGps(mezzo(41.9010, 12.4970), percorso, "ALTRA", adesso))
        // il rilevamento di 2 minuti fa: il bus e' gia' piu' avanti
        val vecchio = stimaArrivoGps(mezzo(41.9010, 12.4970 - 1.5 * 0.0036, rilevato = adesso - 120), percorso, "F4", adesso)!!
        assertEquals(stima - 120, vecchio)
        // arriva adesso, non prima
        assertEquals(adesso, stimaArrivoGps(mezzo(41.9010, 12.4970 - 4 * 0.0036), percorso, "F4", adesso))
        // lontanissima dall'orario: la corsa non e' quella giusta
        assertNull(stimaArrivoGps(mezzo(41.9010, 12.4970 - 1.5 * 0.0036), percorso, "F4", adesso, programmato = adesso + 3 * 3600))
    }

    @Test
    fun nelTabelloneSiVedeLaStima() {
        val a = Arrivo("64", "64", 0, "San Pietro", listOf(Passaggio(adesso + 240, "corsa", tracciato = true, gps = true, stimaGps = true)))
        assertEquals("stimato dal GPS", dettagliArrivo(a, adesso))
    }
}
