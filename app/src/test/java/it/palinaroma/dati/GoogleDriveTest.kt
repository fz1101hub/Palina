package it.palinaroma.dati

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLDecoder

/**
 * "Sincronizza con Google" contro un Drive finto in memoria, con le stesse API
 * REST: un telefono Android e un iPhone dello stesso progetto si scambiano i dati.
 */
class GoogleDriveTest {
    private class DriveFinto : Http {
        val file = LinkedHashMap<String, MutableMap<String, Any?>>()
        var prossimo = 1
        var richieste = 0
        var token = "giusto"

        override suspend fun richiedi(url: String, intestazioni: Map<String, String>, attesa: Attesa, corpo: ByteArray?, tipoCorpo: String?) =
            richiediConMetodo(if (corpo != null) "POST" else "GET", url, intestazioni, attesa, corpo, tipoCorpo)

        override suspend fun richiediConMetodo(
            metodo: String,
            url: String,
            intestazioni: Map<String, String>,
            attesa: Attesa,
            corpo: ByteArray?,
            tipoCorpo: String?,
        ): RispostaHttp {
            richieste++
            if (intestazioni["Authorization"] != "Bearer $token") return risposta(401, "{}")
            val percorso = url.substringAfter("googleapis.com").substringBefore('?')
            val parametri = url.substringAfter('?', "").split('&').filter { it.isNotEmpty() }
                .associate { it.substringBefore('=') to URLDecoder.decode(it.substringAfter('='), "UTF-8") }
            return when {
                metodo == "GET" && percorso == "/drive/v3/files" -> {
                    val q = parametri["q"].orEmpty()
                    val trovati = file.filter { (_, f) -> f["cestino"] != true }.filter { (_, f) ->
                        when {
                            "in parents" in q && "'root'" !in q -> q.substringAfter("'").substringBefore("'") in (f["parents"] as List<*>)
                            else -> f["name"] == "Palina" && f["mimeType"] == "application/vnd.google-apps.folder"
                        }
                    }
                    risposta(200, ScriviJson.testo(mapOf("files" to trovati.map { (id, f) -> mapOf("id" to id, "name" to f["name"], "version" to f["version"].toString()) })))
                }
                metodo == "POST" && percorso == "/drive/v3/files" -> {
                    val m = Json.leggi(corpo!!.decodeToString()).comeOggetto()
                    val id = "f" + prossimo++
                    file[id] = mutableMapOf("name" to m["name"], "mimeType" to m["mimeType"], "parents" to (m["parents"] as? List<*> ?: listOf("root")), "version" to 1, "contenuto" to "")
                    risposta(200, ScriviJson.testo(mapOf("id" to id)))
                }
                metodo == "PATCH" && percorso.startsWith("/upload/drive/v3/files/") -> {
                    val f = file[percorso.substringAfterLast('/')] ?: return risposta(404, "{}")
                    f["contenuto"] = corpo!!.decodeToString()
                    f["version"] = (f["version"] as Int) + 1
                    risposta(200, ScriviJson.testo(mapOf("id" to percorso.substringAfterLast('/'), "version" to f["version"].toString())))
                }
                metodo == "GET" && percorso.startsWith("/drive/v3/files/") -> {
                    val f = file[percorso.substringAfterLast('/')] ?: return risposta(404, "{}")
                    risposta(200, f["contenuto"] as String)
                }
                metodo == "DELETE" && percorso.startsWith("/drive/v3/files/") -> {
                    file.remove(percorso.substringAfterLast('/'))
                    risposta(204, "")
                }
                else -> risposta(400, "{}")
            }
        }

        private fun risposta(codice: Int, testo: String) = RispostaHttp(codice, testo.encodeToByteArray(), emptyMap())
    }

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

    @Test
    fun androidEIphoneSiScambianoIDati() = runBlocking {
        val drive = DriveFinto()
        Collegamento.http = drive
        val android = MotoreSincronia(Cartella(), InfoDispositivo("aaaa", "Pixel 7", "android"))
        val iphone = MotoreSincronia(Cartella(), InfoDispositivo("bbbb", "iPhone", "ios"))
        android.avvia(VistaUtente(preferiti = setOf("70078"), nomi = mapOf("70078" to "Lavoro")), t0)
        iphone.avvia(VistaUtente(preferiti = setOf("05000")), t0 + 10)
        var permessoA = "giusto"
        val canaleA = CanaleDrive({ permessoA })
        val canaleB = CanaleDrive({ "giusto" })

        // Android crea la cartella "Palina" e il suo file
        val a1 = canaleA.sincronizza(android, t0 + 1000)
        assertNull(a1.errore)
        assertEquals(setOf("Palina", "dispositivo-aaaa.json"), drive.file.values.map { it["name"] }.toSet())
        // l'iPhone lo legge, unisce e scrive il suo
        val b1 = canaleB.sincronizza(iphone, t0 + 2000)
        assertEquals(setOf("70078", "05000"), b1.vista?.preferiti)
        assertEquals("Lavoro", b1.vista?.nomi?.get("70078"))
        assertEquals(3, drive.file.size)
        // Android legge quello dell'iPhone
        val a2 = canaleA.sincronizza(android, t0 + 3000)
        assertEquals(setOf("70078", "05000"), a2.vista?.preferiti)
        assertEquals(listOf("Pixel 7", "iPhone"), android.dispositivi(t0 + 3000).map { it.nome })
        // senza modifiche: si controlla solo l'elenco, niente da scaricare ne' da scrivere
        drive.richieste = 0
        assertNull(canaleA.sincronizza(android, t0 + 4000).vista)
        assertEquals(1, drive.richieste)

        // l'utente cancella il file dell'iPhone: l'iPhone lo ricrea al giro dopo
        drive.file.entries.removeAll { it.value["name"] == "dispositivo-bbbb.json" }
        canaleB.sincronizza(iphone, t0 + 5000)
        assertTrue(drive.file.values.any { it["name"] == "dispositivo-bbbb.json" })

        // "Rimuovi" su Android: il file dell'iPhone sparisce e l'iPhone esce dall'elenco
        canaleA.rimuovi("bbbb")
        android.rimuoviDispositivo("bbbb")
        canaleA.sincronizza(android, t0 + 6000)
        assertEquals(listOf("Pixel 7"), android.dispositivi(t0 + 6000).map { it.nome })

        // la cartella cancellata si ricrea
        drive.file.clear()
        assertNull(canaleA.sincronizza(android, t0 + 7000).errore)
        assertNotNull(drive.file.values.firstOrNull { it["name"] == "Palina" })
        assertNotNull(drive.file.values.firstOrNull { it["name"] == "dispositivo-aaaa.json" })

        // permesso scaduto: si chiede di ricollegare
        permessoA = "scaduto"
        val scaduto = canaleA.sincronizza(android, t0 + 8000)
        assertTrue(scaduto.riautorizza)
        // senza permesso
        assertTrue(CanaleDrive({ null }).sincronizza(android, t0 + 9000).riautorizza)
    }
}
