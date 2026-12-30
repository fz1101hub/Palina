package it.palinaroma.dati

/*
 * Backup e sincronizzazione sul dispositivo, uguali su Android e iPhone: le app
 * danno una cartella (file di testo) e le chiavi di oggi; qui si tengono i dati
 * dell'utente, le copie di sicurezza, i dispositivi visti, l'esportazione e
 * l'importazione. I canali (iCloud, Google Drive) portano i file dei dispositivi:
 * ognuno scrive il proprio con tutti i dati gia' uniti e legge quelli degli altri.
 */

/** Le chiavi di oggi, scritte come le salvano le app. */
data class ChiaviUtente(
    val preferiti: List<String>,
    val fissate: List<String>,
    /** JSON di [CodificaNomi]. */
    val nomi: String,
    /** JSON di [CodificaTragittiSalvati]. */
    val tragitti: String,
    /** Una riga per luogo ([Luogo.inRiga]). */
    val luoghi: String,
    /** JSON di [CodificaPromemoria]. */
    val promemoria: String,
    val senzaGradini: Boolean,
)

fun vistaDaChiavi(
    preferiti: List<String>,
    fissate: List<String>,
    nomi: String?,
    tragitti: String?,
    luoghi: String?,
    promemoria: String?,
    senzaGradini: Boolean,
): VistaUtente = VistaUtente(
    preferiti = preferiti.toSet(),
    fissate = fissate.toSet(),
    nomi = CodificaNomi.leggi(nomi),
    tragitti = CodificaTragittiSalvati.leggi(tragitti),
    luoghi = luoghi.orEmpty().lines().mapNotNull { luogoDaRiga(it) }.take(MASSIMO_LUOGHI_RECENTI),
    promemoria = CodificaPromemoria.leggi(promemoria),
    senzaGradini = senzaGradini,
)

fun chiaviDaVista(v: VistaUtente): ChiaviUtente = ChiaviUtente(
    preferiti = v.preferiti.sorted(),
    fissate = v.fissate.sorted(),
    nomi = CodificaNomi.scrivi(v.nomi),
    tragitti = CodificaTragittiSalvati.scrivi(v.tragitti),
    luoghi = v.luoghi.joinToString("\n") { it.inRiga() },
    promemoria = CodificaPromemoria.scrivi(v.promemoria),
    senzaGradini = v.senzaGradini,
)

/** La cartella dei dati dell'utente su questo dispositivo (file di testo, scritti per intero). */
interface CartellaUtente {
    fun leggi(nome: String): String?
    fun scrivi(nome: String, testo: String)
    fun elenco(): List<String>
    fun cancella(nome: String)
}

/** Un dispositivo visto attraverso un canale. */
data class DispositivoVisto(val id: String, val nome: String, val sistema: String, val scrittoMs: Long, val canale: String)

/** Una riga dell'elenco dei dispositivi. */
data class VoceDispositivo(val id: String, val nome: String, val sotto: String, val avviso: String?, val questo: Boolean)

/** L'esito di un'importazione: la vista da applicare (se e' cambiato qualcosa) e cosa dire. */
data class EsitoImportazione(val vista: VistaUtente?, val messaggio: String, val riuscita: Boolean)

/** I testi della sezione "Backup e sincronizzazione", uguali su Android e iPhone. */
object TestiBackup {
    val TITOLO: String get() = tx("Backup e sincronizzazione")
    val SOTTO: String get() = tx("Preferiti, nomi, linee fissate, tragitti salvati, luoghi recenti e promemoria, uguali su tutti i tuoi dispositivi.")
    val DISPOSITIVI: String get() = tx("Dispositivi")
    val RIMUOVI: String get() = tx("Rimuovi")
    val NOTA_RIMUOVI: String get() = tx("Un dispositivo ancora in uso ricompare alla sua prossima sincronizzazione.")
    val SINCRONIZZA_ORA: String get() = tx("Sincronizza ora")
    val ESPORTA: String get() = tx("Esporta in un file")
    val ESPORTA_SOTTO: String get() = tx("Per portare i dati su un altro telefono o tenerne una copia: con la condivisione del telefono (Quick Share, AirDrop, un messaggio).")
    val IMPORTA: String get() = tx("Importa da un file")
    val IMPORTA_SOTTO: String get() = tx("Unisce i dati del file a quelli di questo dispositivo; prima ne salva una copia.")
    val COPIE: String get() = tx("Copie di sicurezza")
    val COPIE_SOTTO: String get() = tx("Una al giorno per 7 giorni e una prima di ogni importazione, su questo dispositivo.")
    val NESSUNA_COPIA: String get() = tx("Ancora nessuna copia.")
    val RIPRISTINA: String get() = tx("Ripristina")
    val RIPRISTINATA: String get() = tx("Copia ripristinata: arriva anche agli altri dispositivi.")
    val CONFERMA_RIPRISTINO: String get() = tx("I dati della copia prendono il posto di quelli di adesso, anche sugli altri dispositivi. Quelli di adesso restano in una copia di sicurezza.")
    val ANNULLA: String get() = tx("Annulla")
    val PROMEMORIA_QUI: String get() = tx("Promemoria su questo dispositivo")
    val PROMEMORIA_QUI_SOTTO: String get() = tx("I promemoria sono su tutti i tuoi dispositivi: scegli dove suonano.")
    val ICLOUD: String get() = tx("iCloud")
    val ICLOUD_ATTIVO: String get() = tx("Attivo: iPhone e iPad con il tuo Apple ID si allineano da soli.")
    val ICLOUD_NON_DISPONIBILE: String get() = tx("Non disponibile in questa versione: serve l'app firmata con l'account sviluppatore Apple.")
    val ICLOUD_SPENTO: String get() = tx("Entra in iCloud nelle Impostazioni del telefono per allineare i tuoi dispositivi Apple.")
    val BACKUP_ANDROID: String get() = tx("Backup di Android")
    val BACKUP_ANDROID_SOTTO: String get() = tx("Con il backup del telefono attivo, i dati tornano da soli su un telefono nuovo.")
    val GOOGLE: String get() = tx("Google Drive")
    val GOOGLE_NON_DISPONIBILE: String get() = tx("Non disponibile in questa versione.")
    val GOOGLE_SOTTO: String get() = tx("I dati in una cartella «Palina» del tuo Google Drive, anche tra Android e iPhone. Palina vede solo i file che crea lei.")
    val GOOGLE_COLLEGA: String get() = tx("Collega Google Drive")
    val GOOGLE_SCOLLEGA: String get() = tx("Scollega")
    val GOOGLE_COLLEGATO: String get() = tx("Collegato: si allinea quando apri Palina e ogni 15 minuti.")
    val GOOGLE_NON_RISPONDE: String get() = tx("Google Drive non risponde: riprovo più tardi.")
    val GOOGLE_NON_SALVA: String get() = tx("Google Drive non ha salvato i dati: riprovo più tardi.")
    val GOOGLE_PERMESSO: String get() = tx("Google Drive chiede di nuovo il permesso: tocca «Collega Google Drive».")
    val GOOGLE_NEGATO: String get() = tx("Permesso non concesso: i dati restano su questo dispositivo.")
    val SOLO_QUI: String get() = tx("I dati sono su questo dispositivo e nelle sue copie di sicurezza.")
    val FILE_NON_VALIDO: String get() = tx("Questo file non contiene dati di Palina.")
    val FILE_VECCHIO: String get() = tx("Il file ha più di un anno: per non far ricomparire dati cancellati non si importa.")
    val IMPORTATO_NIENTE: String get() = tx("Importato: i dati erano già tutti qui.")

    /** Importando un file: quello che era stato cancellato qui dopo l'esportazione. */
    fun restanoCancellati(n: Int): String = txn(
        "{0} elemento del file era stato cancellato su questo dispositivo: resta cancellato.",
        "{0} elementi del file erano stati cancellati su questo dispositivo: restano cancellati.", n,
    )

    fun importato(v: VistaUtente): String = tx("Importato: {0}.", riassuntoDati(v))

    fun allineato(ms: Long, adessoMs: Long): String = if (ms <= 0) SOLO_QUI else tx("Allineato {0}", tempoFa(ms, adessoMs))

    /** "adesso", "2 minuti fa", "3 ore fa", "il 1 dicembre 2026". */
    fun tempoFa(ms: Long, adessoMs: Long): String {
        val secondi = ((adessoMs - ms) / 1000).coerceAtLeast(0)
        return when {
            secondi < 60 -> tx("adesso")
            secondi < 3600 -> txn("{0} minuto fa", "{0} minuti fa", (secondi / 60).toInt())
            secondi < 86_400 -> txn("{0} ora fa", "{0} ore fa", (secondi / 3600).toInt())
            else -> tx("il {0}", giornoLungo(ms))
        }
    }

    fun orologio(nome: String): String = tx("L'orologio di {0} sembra avanti: le sue modifiche vincono finché non lo correggi.", nome)
}

/**
 * Il backup e la sincronizzazione su questo dispositivo. Le app chiamano [avvia]
 * all'apertura, [registra] dopo ogni modifica e [ricevi] con i file dei canali;
 * quando ricevono una vista nuova riscrivono le loro chiavi ([chiaviDaVista]).
 */
class MotoreSincronia(private val cartella: CartellaUtente, val dispositivo: InfoDispositivo) {
    private var file: FileDatiUtente = FileDatiUtente(DatiUtente(), dispositivo, 0L, VERSIONE_DATI_UTENTE)

    /** I dati dell'utente adesso. */
    val dati: DatiUtente get() = file.dati

    /** L'ultima volta che un canale ha portato o preso i dati (0: mai). */
    var allineatoMs: Long = 0L
        private set

    private var dispositivi: Map<String, DispositivoVisto> = emptyMap()

    /**
     * L'impronta degli ultimi dati presi da ogni canale: finche' e' diversa da quella di
     * adesso c'e' qualcosa da mandare, anche se la modifica e' arrivata durante un invio.
     */
    private var inviate: Map<String, String> = emptyMap()

    /** Quando ogni canale ha preso il file l'ultima volta. */
    private var inviateMs: Map<String, Long> = emptyMap()

    /** L'impronta dei dati di adesso, da dare a [inviato] insieme al file mandato. */
    fun improntaDati(): String = impronta(file.dati.firma)

    /**
     * Ci sono modifiche che [canale] non ha ancora preso; oppure il file e' li' da un mese: dopo
     * un anno gli altri dispositivi non lo leggerebbero piu', anche se i dati non sono mai cambiati.
     */
    fun daInviare(canale: String, adessoMs: Long): Boolean =
        inviate[canale] != improntaDati() || adessoMs - (inviateMs[canale] ?: 0L) !in 0..30 * UN_GIORNO_MS

    /**
     * Quando ci si era allineati l'ultima volta, se e' piu' di un anno fa (0: no): gli altri hanno
     * gia' dimenticato cosa e' stato cancellato. Si decide aprendo i dati e vale fino alla prima unione.
     */
    private var fermoDal: Long = 0L

    /**
     * L'impronta di quello che l'app mostrava prima dell'ultima unione. Se l'app si chiude
     * prima di aver riscritto le sue chiavi, alla riapertura si riconosce: sono i dati
     * nuovi a mancare nelle chiavi, non l'utente ad averli tolti.
     */
    private var vistaPrima: String = ""

    /** Vero dopo [avvia]: prima i dati sono vuoti e non si tocca niente. */
    var avviato: Boolean = false
        private set

    /**
     * All'apertura: legge i dati salvati o, la prima volta, li crea dalle chiavi di
     * oggi ([attuale]). Le modifiche fatte alle chiavi intanto (una versione precedente
     * dell'app) diventano voci. Fa la copia del giorno. Se nelle chiavi manca l'ultima
     * unione (l'app si e' chiusa prima di scriverla) restituisce la vista da applicare.
     */
    fun avvia(attuale: VistaUtente, adessoMs: Long): VistaUtente? {
        val testo = cartella.leggi(FILE_DATI)
        val intero = CodificaDatiUtente.leggi(testo)
        // il file rovinato: si riparte dalla copia di sicurezza piu' recente, che ricorda anche cosa e' stato cancellato
        val letto = intero ?: if (testo == null) null else ultimaCopiaBuona()
        leggiStato()
        if (fermoDal == 0L && allineatoMs in 1 until adessoMs - UN_ANNO_MS) fermoDal = allineatoMs
        avviato = true
        if (letto == null) {
            file = FileDatiUtente(datiDaVista(attuale, adessoMs, dispositivo.id), dispositivo, adessoMs, VERSIONE_DATI_UTENTE)
            salva(adessoMs)
            return null
        }
        file = letto
        val salvata = vista(letto.dati)
        return when {
            salvata.firma == attuale.firma -> {
                applicata()
                copiaDelGiorno(adessoMs)
                null
            }
            // con la copia di sicurezza no: e' piu' vecchia delle chiavi, che hanno le ultime modifiche
            intero != null && vistaPrima.isNotEmpty() && impronta(attuale.firma) == vistaPrima -> salvata
            else -> {
                registra(attuale, adessoMs)
                null
            }
        }
    }

    private fun ultimaCopiaBuona(): FileDatiUtente? =
        vociCopie(cartella.elenco().filter { leggiCopiaSicurezza(it) != null }, emptyMap())
            .firstNotNullOfOrNull { CodificaDatiUtente.leggi(cartella.leggi(it.nome)) }

    /** Dopo una modifica nell'app: scrive le voci cambiate. Vero se e' cambiato qualcosa. */
    fun registra(nuova: VistaUtente, adessoMs: Long): Boolean {
        if (!avviato) return false
        val dati = conVista(file.dati, nuova, adessoMs, dispositivo.id)
        if (dati == file.dati) return false
        file = FileDatiUtente(dati, dispositivo, adessoMs, file.versione, file.altro)
        // le chiavi dell'app sono questi dati
        vistaPrima = ""
        salva(adessoMs)
        return true
    }

    /**
     * I file arrivati da un canale (Drive, iCloud): li unisce. Restituisce la vista
     * nuova se e' cambiato quello che si vede (le app riscrivono le chiavi), o null.
     */
    fun ricevi(arrivati: List<FileDatiUtente>, canale: String, adessoMs: Long): VistaUtente? {
        // senza i dati di questo dispositivo l'unione cancellerebbe quelli non ancora mandati
        if (!avviato) return null
        val altri = arrivati.filter { it.dispositivo?.id != dispositivo.id }
        dispositivi = dispositivi + altri.mapNotNull { f ->
            f.dispositivo?.let { it.id to DispositivoVisto(it.id, it.nome, it.sistema, f.scrittoMs, canale) }
        }
        val prima = vista(file.dati)
        // fermo da piu' di un anno: quello che gli altri avevano gia' farebbe ricomparire cose cancellate
        // intanto. Come per i file degli altri non conta; le modifiche fatte qui dopo si'
        val qui = if (fermoDal > 0 && altri.any { fileDaConsiderare(it, adessoMs) }) {
            soloDopo(file.dati, fermoDal).also { fermoDal = 0L }
        } else {
            file.dati
        }
        val dati = unisciFile(qui, altri, adessoMs)
        allineatoMs = adessoMs
        val dopo = vista(dati)
        val cambiata = dopo.firma != prima.firma
        if (cambiata) aspettaLeChiavi(prima)
        if (dati != file.dati) {
            file = FileDatiUtente(dati, dispositivo, adessoMs, file.versione, file.altro)
            salva(adessoMs)
        } else {
            // niente di nuovo: basta ricordare quando ci si e' allineati
            salvaStato()
            copiaDelGiorno(adessoMs)
        }
        return if (cambiata) dopo else null
    }

    /**
     * L'app deve ancora riscrivere le sue chiavi (adesso mostrano [prima]): se si chiude intanto,
     * alla riapertura si riconosce. Con due unioni di fila le chiavi sono ferme alla prima.
     */
    private fun aspettaLeChiavi(prima: VistaUtente) {
        if (vistaPrima.isEmpty()) vistaPrima = impronta(prima.firma)
    }

    /** L'app ha riscritto le sue chiavi con la vista di [ricevi] (e il sistema le ha salvate). */
    fun applicata() {
        if (vistaPrima.isEmpty()) return
        vistaPrima = ""
        salvaStato()
    }

    /** Come [ricevi], con i testi dei file (quelli rovinati si saltano). */
    fun riceviTesti(testi: List<String>, canale: String, adessoMs: Long): VistaUtente? =
        ricevi(testi.mapNotNull { CodificaDatiUtente.leggi(it) }, canale, adessoMs)

    /** Il file di questo dispositivo da mandare ai canali: tutti i dati gia' uniti. */
    fun fileDaInviare(adessoMs: Long): String =
        CodificaDatiUtente.scrivi(FileDatiUtente(file.dati, dispositivo, adessoMs, file.versione, file.altro))

    /**
     * Il [canale] ha preso il file con l'impronta [mandata] ([improntaDati] quando si e'
     * preparato): le modifiche fatte durante l'invio restano da mandare.
     */
    fun inviato(canale: String, mandata: String, adessoMs: Long) {
        inviate = inviate + (canale to mandata)
        inviateMs = inviateMs + (canale to adessoMs)
        allineatoMs = adessoMs
        salvaStato()
    }

    /** Il file di questo dispositivo sul [canale] non c'e' piu': e' tutto da rimandare. */
    fun nonInviato(canale: String) {
        inviate = inviate - canale
        salvaStato()
    }

    /** Il file da esportare (lo stesso formato dei canali). */
    fun esporta(adessoMs: Long): String = fileDaInviare(adessoMs)

    /** Il nome del file esportato: "Palina-dati-2026-12-01.json". */
    fun nomeEsportazione(adessoMs: Long): String = "Palina-dati-" + giornoARoma(adessoMs).toString() + ".json"

    /** Importa un file: prima una copia di sicurezza, poi l'unione (la stessa regola dei canali). */
    fun importa(testo: String, adessoMs: Long): EsitoImportazione {
        val f = CodificaDatiUtente.leggi(testo) ?: return EsitoImportazione(null, TestiBackup.FILE_NON_VALIDO, false)
        if (!fileDaConsiderare(f, adessoMs)) return EsitoImportazione(null, TestiBackup.FILE_VECCHIO, false)
        cartella.scrivi(nomeCopiaSicurezza(adessoMs, primaDiImportare = true), CodificaDatiUtente.scrivi(file))
        val prima = vista(file.dati)
        val dati = unisciFile(file.dati, listOf(f), adessoMs)
        if (dati != file.dati) file = FileDatiUtente(dati, dispositivo, adessoMs, file.versione, file.altro)
        val dopo = vista(dati)
        if (dopo.firma != prima.firma) aspettaLeChiavi(prima)
        salva(adessoMs)
        val nelFile = vista(f.dati)
        // quello che nel file c'e' e qui e' stato cancellato dopo resta cancellato: si dice
        val cancellati = (nelFile.preferiti - dopo.preferiti).size + (nelFile.fissate - dopo.fissate).size +
            // un quasi doppione si unisce al tragitto che c'e' gia': non e' cancellato
            (nelFile.tragitti.map { idTragittoAttuale(dati, it.id) }.toSet() - dopo.tragitti.map { it.id }.toSet()).size +
            (nelFile.promemoria.map { it.id } - dopo.promemoria.map { it.id }.toSet()).size
        val messaggio = when {
            dopo.firma != prima.firma -> TestiBackup.importato(nelFile)
            cancellati == 0 -> TestiBackup.IMPORTATO_NIENTE
            else -> null
        }
        return EsitoImportazione(
            dopo.takeIf { it.firma != prima.firma },
            listOfNotNull(messaggio, TestiBackup.restanoCancellati(cancellati).takeIf { cancellati > 0 }).joinToString(" "),
            true,
        )
    }

    /** Le copie di sicurezza, dalla piu' recente. */
    fun copie(): List<VoceCopia> {
        val nomi = cartella.elenco().filter { leggiCopiaSicurezza(it) != null }
        return vociCopie(nomi, nomi.associateWith { n -> CodificaDatiUtente.leggi(cartella.leggi(n))?.let { vista(it.dati) } })
    }

    /** Riporta i dati alla copia [nome]; la vista da applicare, o null se la copia non c'e'. */
    fun ripristinaCopia(nome: String, adessoMs: Long): VistaUtente? {
        val copia = CodificaDatiUtente.leggi(cartella.leggi(nome)) ?: return null
        // anche i dati di adesso restano in una copia, come prima di un'importazione
        cartella.scrivi(nomeCopiaSicurezza(adessoMs, primaDiImportare = true), CodificaDatiUtente.scrivi(file))
        val prima = vista(file.dati)
        val dati = ripristina(file.dati, copia.dati, adessoMs, dispositivo.id)
        file = FileDatiUtente(dati, dispositivo, adessoMs, file.versione, file.altro)
        aspettaLeChiavi(prima)
        salva(adessoMs)
        return vista(dati)
    }

    /** I dispositivi visti dai canali (e questo), dal piu' recente; [canali] limita a quelli ancora collegati. */
    fun dispositivi(adessoMs: Long, canali: Set<String>? = null): List<VoceDispositivo> {
        val altri = dispositivi.values.filter { canali == null || it.canale in canali }.sortedByDescending { it.scrittoMs }
        val nomiDoppi = (altri.map { it.nome } + dispositivo.nome).groupingBy { it }.eachCount().filterValues { it > 1 }.keys
        fun nome(id: String, n: String) = if (n in nomiDoppi) "$n (${id.take(4)})" else n
        val questo = VoceDispositivo(
            dispositivo.id, nome(dispositivo.id, dispositivo.nome),
            tx("questo dispositivo") + " · " + TestiBackup.allineato(allineatoMs, adessoMs), null, true,
        )
        return listOf(questo) + altri.map { d ->
            val avanti = d.scrittoMs > adessoMs + UN_GIORNO_MS
            VoceDispositivo(
                d.id, nome(d.id, d.nome),
                listOf(d.canale, if (avanti) null else tx("ultimo allineamento {0}", TestiBackup.tempoFa(d.scrittoMs, adessoMs)))
                    .filterNotNull().joinToString(" · "),
                if (avanti) TestiBackup.orologio(d.nome) else null,
                false,
            )
        }
    }

    /** I dispositivi di [canale] che non hanno piu' un file li' escono dall'elenco. */
    fun soloDispositivi(canale: String, presenti: Set<String>) {
        val prima = dispositivi
        dispositivi = dispositivi.filter { (id, d) -> d.canale != canale || id in presenti }
        if (dispositivi != prima) salvaStato()
    }

    /** "Rimuovi": il dispositivo esce dall'elenco (il canale cancella il suo file). */
    fun rimuoviDispositivo(id: String) {
        dispositivi = dispositivi - id
        salvaStato()
    }

    /** Lo stato in una riga: "Allineato 2 min fa" o "I dati sono su questo dispositivo...". */
    fun stato(adessoMs: Long): String = TestiBackup.allineato(allineatoMs, adessoMs)

    // --- file sul dispositivo

    private fun salva(adessoMs: Long) {
        // prima lo stato: se l'app si chiude tra i due, [vistaPrima] c'e' gia' quando i dati sono quelli nuovi
        salvaStato()
        cartella.scrivi(FILE_DATI, CodificaDatiUtente.scrivi(file))
        copiaDelGiorno(adessoMs)
    }

    private fun copiaDelGiorno(adessoMs: Long) {
        val nomi = cartella.elenco()
        if (serveCopiaDelGiorno(nomi, adessoMs)) cartella.scrivi(nomeCopiaSicurezza(adessoMs, primaDiImportare = false), CodificaDatiUtente.scrivi(file))
        copieDaTogliere(cartella.elenco(), adessoMs).forEach { cartella.cancella(it) }
    }

    private fun salvaStato() {
        cartella.scrivi(
            FILE_STATO,
            ScriviJson.testo(
                mapOf(
                    "allineato" to allineatoMs,
                    "inviate" to inviate,
                    "inviateMs" to inviateMs,
                    "fermoDal" to fermoDal,
                    "vistaPrima" to vistaPrima,
                    "dispositivi" to dispositivi.values.map {
                        mapOf("id" to it.id, "nome" to it.nome, "sistema" to it.sistema, "scritto" to it.scrittoMs, "canale" to it.canale)
                    },
                ),
            ),
        )
    }

    private fun leggiStato() {
        val o = try {
            Json.leggi(cartella.leggi(FILE_STATO) ?: return).comeOggetto()
        } catch (_: Exception) {
            return
        }
        allineatoMs = o.numero("allineato")?.toLong() ?: 0L
        inviate = o.oggetto("inviate").orEmpty().mapNotNull { (c, v) -> (v as? String)?.let { c to it } }.toMap()
        inviateMs = o.oggetto("inviateMs").orEmpty().mapNotNull { (c, v) -> (v as? Number)?.let { c to it.toLong() } }.toMap()
        fermoDal = o.numero("fermoDal")?.toLong() ?: 0L
        vistaPrima = o.testo("vistaPrima").orEmpty()
        dispositivi = o.oggetti("dispositivi").mapNotNull { d ->
            val id = d.testo("id") ?: return@mapNotNull null
            id to DispositivoVisto(id, d.testo("nome").orEmpty(), d.testo("sistema").orEmpty(), d.numero("scritto")?.toLong() ?: 0L, d.testo("canale").orEmpty())
        }.toMap()
    }

    companion object {
        const val FILE_DATI = "dati-utente.json"
        const val FILE_STATO = "stato-sincronia.json"
    }
}
