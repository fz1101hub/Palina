package it.palinaroma.dati

import it.palinaroma.ponte.testoJson
import it.palinaroma.ponte.viaggioDaTragitto
import it.palinaroma.ponte.viaggioPossibile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/*
 * I tragitti visti dall'iPhone e dal web: la stessa ricerca, gli stessi testi e
 * gli stessi errori dell'app Android (Tragitti.kt); SwiftUI e il web disegnano soltanto.
 */

/** La schermata dei tragitti in un momento. */
data class StatoTragitti(
    val da: Luogo?,
    val a: Luogo?,
    /** 0 adesso, 1 parti alle, 2 arriva entro. */
    val quando: Int,
    val istante: Long,
    val etichettaParti: String,
    val etichettaArriva: String,
    val inCorso: Boolean,
    /** Un invito, un errore (con [riprova]) o "nessun tragitto". */
    val messaggio: String?,
    val riprova: Boolean,
    val carte: List<CartaTragitto>,
    val aPiedi: CartaTragitto?,
    val prima: Boolean,
    val dopo: Boolean,
    val caricandoAltri: Boolean,
    val calcolato: String?,
    /** L'ordine dei risultati ("", "cambi", "piedi") e le scelte possibili (codici e nomi). */
    val ordine: String,
    val ordini: List<String>,
    val nomiOrdini: List<String>,
    /** Senza gradini: percorsi e mezzi per sedia a rotelle (scelta che resta). */
    val senzaGradini: Boolean = false,
    /** Le linee e le fermate evitate ("Senza Metro A", per 24 ore) e quelle dei risultati che si possono evitare. */
    val evitate: List<LineaEvitata> = emptyList(),
    val daEvitare: List<LineaEvitata> = emptyList(),
    val fermateDaEvitare: List<LineaEvitata> = emptyList(),
    /** Le linee e le fermate dei risultati sospese o chiuse adesso (avvisi di Roma Mobilita'), con "Evitala". */
    val interruzioni: List<Interruzione> = emptyList(),
    /** Lo sciopero nel giorno del viaggio, o null. */
    val sciopero: ScioperoViaggio? = null,
    /** Da leggere sopra i risultati: calcolati senza rete, ordinati per la pioggia. */
    val note: List<String> = emptyList(),
    /** La sosta scelta ("Passa per Farmacia · 15 min di sosta"), o null. */
    val sosta: SostaRichiesta? = null,
    val etichettaSosta: String? = null,
) {
    /** Con i mezzi non ci si arriva: sotto al messaggio si propone il taxi piu' vicino. */
    val conTaxi: Boolean get() = messaggio != null && !riprova && !inCorso && da != null && a != null
}

/** Un pezzo della mappa del tragitto: a piedi (tratteggiato) o con un mezzo. */
data class PezzoMappa(val aPiedi: Boolean, val colore: Long, val punti: List<Punto>)

/** Una vettura seguita col GPS su un tratto del tragitto. */
data class VetturaTragitto(val blocco: Int, val lat: Double, val lon: Double, val colore: Long, val linea: String, val testo: String)

/** I luoghi trovati per un testo: fermate dell'orario e indirizzi di Transitous. */
data class LuoghiTrovati(val fermate: List<Luogo>, val luoghi: List<Luogo>, val errore: String?, val nessuno: String?)

/**
 * Le scelte dei tragitti salvate dall'app, all'avvio e prima di ogni calcolo in sottofondo:
 * valgono anche per i tragitti salvati in Home, i widget e i promemoria.
 */
fun impostaOpzioniTragitti(senzaGradini: Boolean, evitate: String?) {
    OpzioniTragitti.senzaGradini = senzaGradini
    OpzioniTragitti.lineeEvitate = lineeEvitateAttive(CodificaLineeEvitate.leggi(evitate), adessoMs())
}

class MotoreTragitti(private var orario: Orario) {
    /** Un orario nuovo (scaricato con l'app aperta): la ricerca in corso, i luoghi e i risultati restano. */
    fun cambiaOrario(nuovo: Orario) {
        orario = nuovo
    }

    private var da: Luogo? = Luogo.posizione()
    private var a: Luogo? = null
    private var quando = 0
    private var istante = 0L
    private var risultato: EsitoRicercaTragitti? = null
    private var inCorso = false
    private var caricandoAltri = false
    private var chiaveUltima: String? = null

    private data class Richiesta(val da: Luogo, val a: Luogo, val istante: Long?, val arrivaEntro: Boolean)

    private var richiesta: Richiesta? = null

    fun scegliDa(luogo: Luogo) {
        da = luogo
    }

    fun scegliA(luogo: Luogo) {
        a = luogo
    }

    /** "Come arrivare" da una fermata: l'arrivo e' la fermata, la partenza resta (o e' la posizione). */
    fun versoFermata(fermataId: String) {
        val f = orario.fermata(fermataId) ?: return
        daCapo()
        a = luogoDaFermata(f)
        if (da == null) da = Luogo.posizione()
    }

    private var sosta: SostaRichiesta? = null

    /** "Passa per...": un posto dove fermarsi [minuti] lungo il tragitto. */
    fun impostaSosta(luogo: Luogo, minuti: Int) {
        sosta = SostaRichiesta(luogo, minuti)
    }

    fun togliSosta() {
        sosta = null
    }

    /** Verso [arrivo] dalla posizione, dalle notifiche ("Ultimo mezzo per casa", un appuntamento): [entro] e' l'ora d'arrivo. */
    fun vai(richiesta: RichiestaVai) {
        da = Luogo.posizione()
        a = richiesta.arrivo
        sosta = null
        // la notifica toccata tardi: "arriva entro" un'ora gia' passata non trova niente
        if (richiesta.entro == null || richiesta.entro <= adessoMs()) adesso() else arriva(richiesta.entro)
    }

    fun inverti() {
        val vecchio = da
        da = a
        a = vecchio
    }

    fun adesso() {
        quando = 0
    }

    fun parti(istante: Long) {
        quando = 1
        this.istante = istante
    }

    fun arriva(istante: Long) {
        quando = 2
        this.istante = istante
    }

    private fun chiave(): String =
        listOf(
            da?.inRiga(), a?.inRiga(), quando.toString(), istante.toString(), OpzioniTragitti.senzaGradini.toString(),
            evitateAdesso().joinToString(",") { it.chiave }, sosta?.let { it.luogo.inRiga() + it.minuti }, OpzioniTragitti.conPioggia.toString(),
        ).joinToString("#")

    /** Senza gradini (l'app la salva e la reimposta all'avvio): la prossima ricerca ne tiene conto. */
    fun impostaSenzaGradini(si: Boolean) {
        OpzioniTragitti.senzaGradini = si
    }

    private fun evitateAdesso(): List<LineaEvitata> = lineeEvitateAttive(OpzioniTragitti.lineeEvitate, adessoMs())

    /** "Evita una linea" o una fermata (o "Usa di nuovo"): la prossima ricerca ne tiene conto. Da salvare con [testoLineeEvitate]. */
    fun evita(linea: LineaEvitata) {
        OpzioniTragitti.lineeEvitate = cambiaLineaEvitata(evitateAdesso(), linea, adessoMs())
    }

    /** Il piano B: la prossima ricerca senza la linea ferma, che torna da sola dopo tre ore. Da salvare con [testoLineeEvitate]. */
    fun applicaPianoB(evitate: List<LineaEvitata>) {
        OpzioniTragitti.lineeEvitate = conPianoB(evitateAdesso(), evitate, adessoMs())
    }

    fun testoLineeEvitate(): String = CodificaLineeEvitate.scrivi(evitateAdesso())

    /** Il ritardo tipico delle linee di Roma, per il dettaglio (si legge dopo i risultati). */
    private var affidabilita: DatiAffidabilita? = null

    /** Serve la posizione per cercare (partenza o arrivo "La mia posizione"). */
    fun servePosizione(): Boolean = da?.tipo == TipoLuogo.POSIZIONE || a?.tipo == TipoLuogo.POSIZIONE

    /** Cercare solo se e' cambiato qualcosa o se i risultati hanno piu' di due minuti. */
    fun serveRicerca(posizioneNota: Boolean = false): Boolean {
        if (da == null || a == null) return false
        // l'ultima si era fermata perche' non si sapeva dove sei, e adesso si sa
        if (senzaPosizione && posizioneNota) return true
        val r = risultato ?: return true
        // dopo un errore (senza rete, posizione non trovata) si riprova presto, ma non di continuo
        val vale = if (r.errore != null) 30_000 else 120_000
        return chiave() != chiaveUltima || adessoMs() - r.calcolatoAlle >= vale
    }

    /**
     * Ogni ricerca ha il suo numero: una ricerca vecchia che finisce dopo una nuova
     * (da Swift la cancellazione non arriva fino a qui) non scrive i suoi risultati.
     */
    private var generazione = 0
    private var senzaPosizione = false

    /** Cerca i tragitti; [lat] e [lon] sono la posizione (NaN se non la si conosce). */
    suspend fun cerca(lat: Double, lon: Double): StatoTragitti = withContext(Dispatchers.Main) {
        val daScelto = da
        val aScelto = a
        if (daScelto == null || aScelto == null) return@withContext stato()
        val mia = ++generazione
        chiaveUltima = chiave()
        inCorso = true
        val qui = Luogo(tx("La mia posizione"), "", lat, lon, TipoLuogo.POSIZIONE)
        val partenza = if (daScelto.tipo == TipoLuogo.POSIZIONE) qui.takeIf { it.haCoordinate } else daScelto
        val arrivo = if (aScelto.tipo == TipoLuogo.POSIZIONE) qui.takeIf { it.haCoordinate } else aScelto
        senzaPosizione = partenza == null || arrivo == null
        val ist = if (quando == 0) null else istante
        ultime = emptyMap()
        condivisione = emptyMap()
        cambi = emptyMap()
        interruzioni = emptyList()
        sciopero = null
        val r = cercaPerSchermata(partenza, arrivo, sosta, ist, quando == 2, orario)
        if (mia != generazione) return@withContext stato()
        risultato = r
        if (r.errore == null && partenza != null && arrivo != null) richiesta = Richiesta(partenza, arrivo, ist, quando == 2)
        inCorso = false
        stato()
    }

    /** Le partenze precedenti o successive. */
    suspend fun altri(dopo: Boolean): StatoTragitti = withContext(Dispatchers.Main) {
        val r = risultato
        val q = richiesta
        if (r == null || q == null || r.errore != null) return@withContext stato()
        val mia = generazione
        caricandoAltri = true
        val altri = altriTragitti(r, q.da, q.a, q.istante, q.arrivaEntro, dopo, orario)
        caricandoAltri = false
        // nel frattempo e' partita un'altra ricerca: questi sono di quella vecchia
        if (mia == generazione) risultato = altri
        stato()
    }

    private var ordine = ""

    /** Dalla sera: per ogni tragitto "64: ultima corsa" (dopo i risultati, con [ultimeCorse]). */
    private var ultime: Map<String, String> = emptyMap()

    /** Monopattini o bici vicino alla partenza (con [ultimeCorse]). */
    private var condivisione: Map<String, String> = emptyMap()

    /** I cambi stretti o a rischio (con [ultimeCorse]). */
    private var cambi: Map<String, List<CambioTragitto>> = emptyMap()

    /** Linee e fermate sospese secondo gli avvisi (con [ultimeCorse]). */
    private var interruzioni: List<Interruzione> = emptyList()
    private var sciopero: ScioperoViaggio? = null

    /**
     * Da chiamare dopo [cerca] e [altri]: segna i mezzi che sono l'ultima o la penultima
     * corsa e cerca negli avvisi le linee e le fermate sospese.
     */
    suspend fun ultimeCorse(): StatoTragitti = withContext(Dispatchers.Main) {
        val r = risultato
        if (r != null && r.errore == null) {
            val mia = generazione
            val interrotte = interruzioniPerTragitti(orario, r.tragitti, evitateAdesso())
            val sciopera = scioperoPerTragitti(r.tragitti)
            // nel frattempo e' partita un'altra ricerca: questi avvisi sono di quella vecchia
            if (mia != generazione) return@withContext stato()
            interruzioni = interrotte
            sciopero = sciopera
            val vicini = try {
                suggerimentiCondivisione(r.tragitti)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyMap()
            }
            condivisione = condivisione + vicini
            // calcolati nel telefono: Transitous non risponde, e l'orario lo si e' gia' letto
            val trovate = if (r.senzaRete) emptyMap() else try {
                ultimeCorseTragitti(r.tragitti)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyMap()
            }
            ultime = ultime + trovate
            if (affidabilita == null) affidabilita = Affidabilita.dati()
            val stretti = cambiDeiTragitti(orario, r.tragitti, affidabilita)
            if (mia == generazione) cambi = cambi + stretti
        }
        stato()
    }

    /** Cambia quando [quandoPartire] darebbe un'altra risposta: un'altra ricerca, altre linee evitate o, partendo "adesso", un altro quarto d'ora. */
    fun chiaveQuando(): String = richiesta?.let { "${it.da.lat},${it.da.lon},${it.a.lat},${it.a.lon},${it.istante ?: ("adesso" + (risultato?.calcolatoAlle ?: 0L) / 900_000)}," + evitateAdesso().joinToString("+") { e -> e.nome } }.orEmpty()

    /** "Prima o dopo?": quanto dura lo stesso viaggio partendo intorno all'ora cercata. Null con un'ora di arrivo. */
    suspend fun quandoPartire(): EsitoQuandoPartire? = withContext(Dispatchers.Main) {
        val q = richiesta?.takeIf { !it.arrivaEntro } ?: return@withContext null
        quandoPartire(orario, q.da, q.a, q.istante, evitateAdesso())
    }

    /** L'ordine dei risultati: "" (prima le partenze piu' vicine), "cambi", "piedi". */
    fun ordina(ordine: String) {
        this.ordine = ordine
    }

    /** I tragitti nell'ordine scelto (l'elenco e il dettaglio usano questo). */
    private fun ordinati(): List<Tragitto> = risultato?.let { ordinaTragitti(it.tragitti, ordine, it.piove) }.orEmpty()

    /** Il tragitto [indice] in testo semplice, da condividere. */
    fun condividi(indice: Int): String? {
        val t = tragitto(indice) ?: return null
        return testoCondivisione(t, da?.nome ?: t.tratti.first().da.nome, a?.nome ?: t.tratti.last().a.nome)
    }

    /** Gli avvisi di Roma Mobilita' sulle linee e le fermate del tragitto [indice]. */
    suspend fun avvisi(indice: Int): List<SchedaAvviso> = withContext(Dispatchers.Main) {
        val t = tragitto(indice) ?: return@withContext emptyList()
        if (t.mezzi.isEmpty()) emptyList() else avvisiPerTragitto(orario, t)
    }

    /** Che biglietto serve per il tragitto [indice], anche con quello gia' timbrato o con l'abbonamento (i testi salvati). */
    suspend fun biglietto(indice: Int, biglietto: String?, abbonamento: String?): BigliettoTragitto? = withContext(Dispatchers.Main) {
        tragitto(indice)?.let { bigliettoDelTragitto(it, orario, CodificaBiglietto.leggi(biglietto), CodificaAbbonamento.leggi(abbonamento)) }
    }

    /** Le linee dell'app del tragitto [indice], da ricordare tra quelle che si usano. */
    fun lineeUsate(indice: Int): List<String> = tragitto(indice)?.let { lineeUsateNelTragitto(orario, it) }.orEmpty()

    /** Un tragitto nuovo (salvato, di ritorno, da una fermata): la sosta e l'ora di quello di prima non c'entrano. */
    private fun daCapo() {
        sosta = null
        adesso()
    }

    /** Da [partenza] ad [arrivo], adesso (il ritorno di un tragitto salvato). */
    fun scegliTragitto(partenza: Luogo, arrivo: Luogo) {
        daCapo()
        da = partenza
        a = arrivo
    }

    /** Parte e arriva come il tragitto salvato [t]. */
    fun scegliSalvato(t: TragittoSalvato) {
        daCapo()
        da = t.partenza
        a = t.arrivo
    }

    fun stato(): StatoTragitti {
        val r = risultato
        val adesso = adessoMs()
        val pronto = r != null && r.errore == null && !inCorso
        return StatoTragitti(
            da = da,
            a = a,
            quando = quando,
            istante = if (quando == 0) adesso else istante,
            etichettaParti = if (quando == 1) tx("Parti {0}", giornoEOra(istante)) else tx("Parti alle…"),
            etichettaArriva = if (quando == 2) tx("Arriva {0}", giornoEOra(istante)) else tx("Arriva entro…"),
            inCorso = inCorso,
            messaggio = when {
                a == null || da == null -> tx("Scegli dove vuoi andare: cerca un indirizzo, un luogo o una fermata.")
                inCorso -> null
                r?.errore != null -> r.errore
                pronto && r.tragitti.isEmpty() && evitateAdesso().isNotEmpty() -> TestiLineeEvitate.NESSUN_TRAGITTO
                pronto && r.tragitti.isEmpty() -> tx("Nessun tragitto con i mezzi in questo orario. Prova a cambiare l'ora o il luogo.")
                else -> null
            },
            riprova = !inCorso && r?.errore != null && a != null,
            carte = if (pronto) ordinati().map { cartaTragitto(it, adesso, ultime, condivisione, cambi) } else emptyList(),
            aPiedi = if (pronto) r.soloAPiedi?.let { cartaAPiedi(it) } else null,
            prima = pronto && r.cursorePrima != null && r.tragitti.isNotEmpty(),
            dopo = pronto && r.cursoreDopo != null && r.tragitti.isNotEmpty(),
            caricandoAltri = caricandoAltri,
            calcolato = if (pronto) tx("Calcolato alle {0}. Tocca un tragitto per la mappa e le fermate.", oraARoma(r.calcolatoAlle)) else null,
            ordine = ordine,
            ordini = ordiniTragitti().map { it.first },
            nomiOrdini = ordiniTragitti().map { it.second },
            senzaGradini = OpzioniTragitti.senzaGradini,
            evitate = evitateAdesso(),
            daEvitare = if (pronto) lineeDaEvitare(r.tragitti, evitateAdesso()) else emptyList(),
            fermateDaEvitare = if (pronto) fermateDaEvitare(r.tragitti, evitateAdesso()) else emptyList(),
            interruzioni = if (pronto) evitateAdesso().map { it.chiave }.toSet().let { gia -> interruzioni.filter { it.evitata.chiave !in gia } } else emptyList(),
            sciopero = if (pronto) sciopero else null,
            note = if (pronto) noteRicerca(r, ordine) else emptyList(),
            sosta = sosta,
            etichettaSosta = sosta?.let { TestiSosta.etichetta(it) },
        )
    }

    /** Il tragitto [indice] dell'elenco (-1 = tutto a piedi). */
    private fun tragitto(indice: Int): Tragitto? {
        val r = risultato ?: return null
        return if (indice < 0) r.soloAPiedi else ordinati().getOrNull(indice)
    }

    /** Il viaggio guidato sul tragitto [indice], da dare a MotoreSegui.avviaViaggio. Null se e' troppo presto o e' gia' passato. */
    fun viaggio(indice: Int): String? {
        val t = tragitto(indice)?.takeIf { viaggioPossibile(it, adessoMs()) } ?: return null
        return viaggioDaTragitto(t, a ?: return null, adessoMs()).testoJson()
    }

    fun dettaglio(indice: Int): DettaglioTragitto? = tragitto(indice)?.let { dettaglioTragitto(it, affidabilita, cambi[it.chiave].orEmpty()) }

    /** Le linee del tragitto sulla mappa, dalla partenza all'arrivo. */
    fun mappa(indice: Int): List<PezzoMappa> = tragitto(indice)?.tratti.orEmpty().map { t ->
        val punti = t.forma.ifEmpty { listOf(Punto(t.da.lat, t.da.lon), Punto(t.a.lat, t.a.lon)) }
            .filter { !it.lat.isNaN() && !it.lon.isNaN() }
        PezzoMappa(t.aPiedi, if (t.aPiedi) Colori.INCHIOSTRO else coloreTratto(t), punti)
    }

    /** Il punto di partenza e quello d'arrivo del tragitto. */
    fun estremi(indice: Int): List<Punto> {
        val t = tragitto(indice) ?: return emptyList()
        val primo = t.tratti.first().da
        val ultimo = t.tratti.last().a
        return listOf(Punto(primo.lat, primo.lon), Punto(ultimo.lat, ultimo.lon))
    }

    /** La fermata dell'app dove si sale nel blocco [blocco], per aprirne i tempi ("Tempi d'attesa a …"). */
    suspend fun fermataSalita(indice: Int, blocco: Int): VoceFermata? {
        val t = tragitto(indice)?.tratti?.getOrNull(blocco) ?: return null
        if (t.aPiedi) return null
        return withContext(dispatcherDati) {
            runCatching { fermataLocale(orario, t.da) }.getOrNull()?.let { voceFermata(it, null, orario) }
        }
    }

    /** Le vetture dei bus e tram del tragitto seguite col GPS (Roma Mobilita', BusOne per Cotral). */
    suspend fun vetture(indice: Int): List<VetturaTragitto> = withContext(Dispatchers.Main) {
        val t = tragitto(indice) ?: return@withContext emptyList()
        val adesso = adessoMs() / 1000
        val trovate = try {
            vettureTragitto(t)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            return@withContext emptyList()
        }
        trovate.map { (i, v) ->
            val tr = t.tratti[i]
            VetturaTragitto(i, v.lat, v.lon, coloreTratto(tr), tr.linea.ifEmpty { tr.nomeMezzo }, testoVetturaTragitto(tr, v, adesso))
        }
    }

    // --- scelta della partenza e dell'arrivo

    /** Le fermate dell'orario che corrispondono al testo (le prime 5). */
    fun fermateTrovate(testo: String): List<Luogo> =
        if (testo.trim().length < 3) emptyList() else orario.cercaFermate(testo.trim()).take(5).map { luogoDaFermata(it) }

    /** Indirizzi e luoghi da Transitous, vicino a dove sei ([lat] NaN se non lo si sa). */
    suspend fun cercaLuoghi(testo: String, lat: Double, lon: Double): LuoghiTrovati = withContext(Dispatchers.Main) {
        val t = testo.trim()
        val fermate = withContext(dispatcherDati) { fermateTrovate(t) }
        try {
            val luoghi = Transitous.cerca(t, if (lat.isNaN()) null else Punto(lat, lon))
            LuoghiTrovati(fermate, luoghi, null, if (fermate.isEmpty() && luoghi.isEmpty()) tx("Nessun risultato per \"{0}\".", t) else null)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            LuoghiTrovati(fermate, emptyList(), tx("La ricerca degli indirizzi non è disponibile: controlla la connessione."), null)
        }
    }

    /** Le fermate preferite come luoghi, per nome. */
    fun preferite(ids: Set<String>): List<Luogo> =
        orario.fermate(ids.toList()).values.sortedWith(compareBy({ it.nome }, { it.id })).map { luogoDaFermata(it) }

    /** I luoghi recenti salvati (uno per riga, come su Android). */
    fun recenti(salvati: String): List<Luogo> = salvati.lines().mapNotNull { luogoDaRiga(it) }

    /** Il testo da salvare dopo aver scelto [luogo]. */
    fun ricorda(salvati: String, luogo: Luogo): String =
        ricordaLuogo(recenti(salvati), luogo).joinToString("\n") { it.inRiga() }
}
