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

    /** Le modifiche non ancora mandate ai canali. */
    var daInviare: Boolean = false
        private set

    /**
     * All'apertura: legge i dati salvati o, la prima volta, li crea dalle chiavi di
     * oggi ([attuale]). Le modifiche fatte alle chiavi intanto (una versione precedente
     * dell'app) diventano voci. Fa la copia del giorno.
     */
    fun avvia(attuale: VistaUtente, adessoMs: Long) {
        val letto = CodificaDatiUtente.leggi(cartella.leggi(FILE_DATI))
        leggiStato()
        if (letto == null) {
            file = FileDatiUtente(datiDaVista(attuale, adessoMs, dispositivo.id), dispositivo, adessoMs, VERSIONE_DATI_UTENTE)
            daInviare = true
            salva(adessoMs)
        } else {
            file = letto
            if (vista(letto.dati).firma != attuale.firma) registra(attuale, adessoMs) else copiaDelGiorno(adessoMs)
        }
    }

    /** Dopo una modifica nell'app: scrive le voci cambiate. Vero se e' cambiato qualcosa. */
    fun registra(nuova: VistaUtente, adessoMs: Long): Boolean {
        val dati = conVista(file.dati, nuova, adessoMs, dispositivo.id)
        if (dati == file.dati) return false
        file = FileDatiUtente(dati, dispositivo, adessoMs, file.versione, file.altro)
        daInviare = true
        salva(adessoMs)
        return true
    }

    /**
     * I file arrivati da un canale (Drive, iCloud): li unisce. Restituisce la vista
     * nuova se e' cambiato quello che si vede (le app riscrivono le chiavi), o null.
     */
    fun ricevi(arrivati: List<FileDatiUtente>, canale: String, adessoMs: Long): VistaUtente? {
        val altri = arrivati.filter { it.dispositivo?.id != dispositivo.id }
        dispositivi = dispositivi + altri.mapNotNull { f ->
            f.dispositivo?.let { it.id to DispositivoVisto(it.id, it.nome, it.sistema, f.scrittoMs, canale) }
        }
        val prima = vista(file.dati)
        val dati = unisciFile(file.dati, altri, adessoMs)
        allineatoMs = adessoMs
        if (dati != file.dati) {
            file = FileDatiUtente(dati, dispositivo, adessoMs, file.versione, file.altro)
            daInviare = true
        }
        salva(adessoMs)
        val dopo = vista(dati)
        return if (dopo.firma != prima.firma) dopo else null
    }

    /** Come [ricevi], con i testi dei file (quelli rovinati si saltano). */
    fun riceviTesti(testi: List<String>, canale: String, adessoMs: Long): VistaUtente? =
        ricevi(testi.mapNotNull { CodificaDatiUtente.leggi(it) }, canale, adessoMs)

    /** Il file di questo dispositivo da mandare ai canali: tutti i dati gia' uniti. */
    fun fileDaInviare(adessoMs: Long): String =
        CodificaDatiUtente.scrivi(FileDatiUtente(file.dati, dispositivo, adessoMs, file.versione, file.altro))

    /** Il canale ha preso il file: niente da mandare fino alla prossima modifica. */
    fun inviato(adessoMs: Long) {
        daInviare = false
        allineatoMs = adessoMs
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
        if (dati != file.dati) {
            file = FileDatiUtente(dati, dispositivo, adessoMs, file.versione, file.altro)
            daInviare = true
        }
        salva(adessoMs)
        val dopo = vista(dati)
        return if (dopo.firma != prima.firma) {
            EsitoImportazione(dopo, TestiBackup.importato(vista(f.dati)), true)
        } else {
            EsitoImportazione(null, TestiBackup.IMPORTATO_NIENTE, true)
        }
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
        val dati = ripristina(file.dati, copia.dati, adessoMs, dispositivo.id)
        file = FileDatiUtente(dati, dispositivo, adessoMs, file.versione, file.altro)
        daInviare = true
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
        cartella.scrivi(FILE_DATI, CodificaDatiUtente.scrivi(file))
        salvaStato()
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
                    "daInviare" to daInviare,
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
        daInviare = o["daInviare"] == true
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
