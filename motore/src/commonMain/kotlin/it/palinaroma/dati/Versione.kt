package it.palinaroma.dati

/*
 * "E' uscita una nuova versione": Palina non passa da uno store, quindi lo dice
 * lei. La compilazione pubblica nella release "ultima" versione.json (Android)
 * e altstore.json (la sorgente di AltStore per l'iPhone); l'app li legge al
 * massimo una volta al giorno e confronta il numero di build con il suo.
 */

const val INDIRIZZO_ULTIMA = "https://github.com/fz1101hub/Palina/releases/download/ultima/"
const val INDIRIZZO_VERSIONE_ANDROID = INDIRIZZO_ULTIMA + "versione.json"
const val INDIRIZZO_SORGENTE_ALTSTORE = INDIRIZZO_ULTIMA + "altstore.json"

/** Una versione pubblicata: numero di build, nome ("0.30") e da dove si scarica. */
data class VersionePubblicata(val codice: Int, val nome: String, val scarica: String, val provvisoria: Boolean = false)

object CodificaVersione {
    /** versione.json della compilazione Android. */
    fun leggiAndroid(testo: String?): VersionePubblicata? = runCatching {
        val o = Json.leggi(testo ?: return null).comeOggetto()
        if (o.testo("formato") != "palina-versione") return null
        VersionePubblicata(
            codice = o.numero("codice")?.toInt() ?: return null,
            nome = o.testo("nome") ?: return null,
            scarica = o.testo("apk") ?: (INDIRIZZO_ULTIMA + "app-release.apk"),
            provvisoria = o["firmata"] == false,
        )
    }.getOrNull()

    /** La sorgente di AltStore: l'app it.palinaroma e la sua versione piu' recente. */
    fun leggiAltStore(testo: String?): VersionePubblicata? = runCatching {
        val app = Json.leggi(testo ?: return null).comeOggetto().oggetti("apps")
            .firstOrNull { it.testo("bundleIdentifier") == "it.palinaroma" } ?: return null
        val v = app.oggetti("versions").firstOrNull() ?: return null
        VersionePubblicata(
            codice = v.testo("buildVersion")?.toIntOrNull() ?: return null,
            nome = v.testo("version") ?: return null,
            scarica = v.testo("downloadURL") ?: return null,
        )
    }.getOrNull()
}

/** Cosa mostrare: niente se l'app e' gia' aggiornata o se l'utente ha chiuso l'avviso di questa versione. */
data class AvvisoVersione(val titolo: String, val testo: String, val azione: String, val indirizzo: String, val codice: Int)

object TestiVersione {
    val CHIUDI: String get() = tx("Chiudi")
    val SCARICA: String get() = tx("Scarica")
    val ALTSTORE: String get() = tx("Apri AltStore")
    fun titolo(nome: String): String = tx("È uscita Palina {0}", nome)
    val TESTO_ANDROID: String get() = tx("Scarica l'APK e installalo sopra questa versione: preferite e impostazioni restano.")
    val TESTO_ANDROID_PROVVISORIA: String get() = tx("È una versione di prova: per installarla disinstalla prima questa (esporta i dati in Backup e sincronizzazione, poi reimportali).")
    val TESTO_IPHONE: String get() = tx("Aggiornala da AltStore (con la sorgente di Palina) o reinstalla l'IPA con Sideloadly.")
}

/**
 * L'avviso per [pubblicata] su questo dispositivo ([codiceAttuale] e' il numero di
 * build dell'app), se e' piu' nuova e non e' stata chiusa ([chiusaFinoA]).
 */
fun avvisoVersione(pubblicata: VersionePubblicata?, codiceAttuale: Int, chiusaFinoA: Int, iphone: Boolean): AvvisoVersione? {
    val p = pubblicata ?: return null
    if (p.codice <= codiceAttuale || p.codice <= chiusaFinoA) return null
    return if (iphone) {
        AvvisoVersione(TestiVersione.titolo(p.nome), TestiVersione.TESTO_IPHONE, TestiVersione.ALTSTORE, indirizzoAltStore(), p.codice)
    } else {
        val testo = if (p.provvisoria) TestiVersione.TESTO_ANDROID_PROVVISORIA else TestiVersione.TESTO_ANDROID
        AvvisoVersione(TestiVersione.titolo(p.nome), testo, TestiVersione.SCARICA, p.scarica, p.codice)
    }
}

/** Apre AltStore e aggiunge la sorgente di Palina (se c'e' gia', AltStore mostra l'app). */
fun indirizzoAltStore(): String = "altstore://source?url=" + codificaUrl(INDIRIZZO_SORGENTE_ALTSTORE)

/** Si controlla al massimo una volta al giorno. */
fun serveControllareVersione(ultimoControlloMs: Long, adessoMs: Long): Boolean =
    adessoMs - ultimoControlloMs > UN_GIORNO_MS || adessoMs < ultimoControlloMs

/** Legge la versione pubblicata (null senza rete o se il file non c'e'). */
suspend fun leggiVersionePubblicata(iphone: Boolean): VersionePubblicata? {
    val r = try {
        Collegamento.http.richiedi(
            if (iphone) INDIRIZZO_SORGENTE_ALTSTORE else INDIRIZZO_VERSIONE_ANDROID,
            mapOf("Accept" to "application/json", "User-Agent" to Collegamento.agenteUtente),
            Attesa.BREVE,
        )
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (_: Exception) {
        // senza rete ogni piattaforma ha il suo errore (su Android un'IOException): mai fermare l'app per questo
        return null
    }
    if (!r.riuscita) return null
    return if (iphone) CodificaVersione.leggiAltStore(r.testo()) else CodificaVersione.leggiAndroid(r.testo())
}

/** La versione ricordata dall'ultimo controllo, come testo da salvare (e da rileggere con [versioneDaTesto]). */
fun testoVersione(v: VersionePubblicata): String =
    ScriviJson.testo(mapOf("codice" to v.codice, "nome" to v.nome, "scarica" to v.scarica, "provvisoria" to v.provvisoria))

fun versioneDaTesto(testo: String?): VersionePubblicata? = runCatching {
    val o = Json.leggi(testo ?: return null).comeOggetto()
    VersionePubblicata(o.numero("codice")?.toInt() ?: return null, o.testo("nome") ?: return null, o.testo("scarica") ?: return null, o["provvisoria"] == true)
}.getOrNull()
