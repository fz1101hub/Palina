package it.palinaroma.dati

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ComandiAVoceTest {
    @Test
    fun siCapisceCosaSiChiede() {
        mapOf(
            "Portami a casa" to "casa",
            "come torno a casa?" to "casa",
            "Take me home" to "casa",
            "Ramène-moi à la maison" to "casa",
            "Bring mich nach Hause." to "casa",
            "Quanto manca a Lavoro" to "voce:Lavoro",
            "quanto manca alla fermata Piazza Venezia" to "voce:Piazza Venezia",
            "¿Cuánto falta en Trabajo?" to "voce:Trabajo",
            "Quand passe le bus à Termini" to "voce:Termini",
            "Portami al Colosseo" to "verso:Colosseo",
            "come arrivo all'Eur Magliana" to "verso:Eur Magliana",
            "How do I get to Piazza Navona?" to "verso:Piazza Navona",
            "Wie komme ich zum Kolosseum" to "verso:Kolosseum",
            "Como chego ao Coliseu" to "verso:Coliseu",
            // una fermata, una linea, una palina: si cercano
            "Termini" to "cerca:Termini",
            "64" to "cerca:64",
            "Casa" to "cerca:Casa",
            // manca il resto della frase
            "portami a" to "cerca:portami a",
            "  " to "",
        ).forEach { (detto, comando) -> assertEquals(detto, comando, comandoAVoce(detto)) }
    }

    @Test
    fun ilNomeDatoAUnaFermata() {
        val nomi = mapOf("70078" to "Lavoro", "05000" to "Casa di nonna")
        assertEquals("70078", fermataConNome("lavoro", nomi))
        assertEquals("05000", fermataConNome("Casa di Nonna", nomi))
        assertNull(fermataConNome("casa", nomi))
        assertNull(fermataConNome("", nomi))
    }
}
