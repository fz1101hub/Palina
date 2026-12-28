package it.palinaroma.ponte

import it.palinaroma.dati.cercaTragitti
import it.palinaroma.dati.oAPiedi
import it.palinaroma.dati.Transitous
import it.palinaroma.dati.Orario
import it.palinaroma.dati.Rete
import it.palinaroma.dati.TempoReale
import it.palinaroma.dati.adessoMs
import it.palinaroma.dati.distanzaMetri
import it.palinaroma.dati.dispatcherDati
import it.palinaroma.dati.normalizza
import it.palinaroma.dati.oraARoma
import it.palinaroma.dati.tx
import it.palinaroma.dati.txn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.ceil
import kotlin.math.max
import it.palinaroma.dati.Fermata
import kotlin.math.abs

/*
 * "Avvisami": quando uscire per prendere una linea a una fermata (contando i
 * minuti a piedi), il conto alla rovescia sulla schermata di blocco e poi,
 * a bordo, "Scendi alla prossima". Lo stesso calcolo e gli stessi testi per
 * Android (notifica in corso) e iPhone (Live Activity).
 */

/** Quando avvisare: all'ora di uscire, quando il mezzo e' a 10 minuti, a 5 o a 2. */
enum class QuandoAvvisare(val codice: String) {
    USCIRE("uscire"), DIECI("dieci"), CINQUE("cinque"), DUE("due");

    companion object {
        fun da(codice: String?): QuandoAvvisare = entries.firstOrNull { it.codice == codice } ?: CINQUE
    }
}

/** Velocita' a piedi (metri al minuto) e quanto si allunga la strada rispetto alla linea d'aria. */
private const val METRI_AL_MINUTO = 80.0
private const val GIRI = 1.3

/** I minuti a piedi per [metri] in linea d'aria (almeno 1). */
fun minutiAPiedi(metri: Double): Int = max(1, ceil(metri * GIRI / METRI_AL_MINUTO).toInt())

/** Quanti secondi prima del passaggio avvisare. */
fun anticipoAvviso(quando: QuandoAvvisare, aPiedi: Int): Long = when (quando) {
    QuandoAvvisare.USCIRE -> (aPiedi + 1) * 60L
    QuandoAvvisare.DIECI -> 600L
    QuandoAvvisare.CINQUE -> 300L
    QuandoAvvisare.DUE -> 120L
}

/** Una scelta nel foglio "Avvisami". */
data class OpzioneAvviso(val codice: String, val etichetta: String, val abilitata: Boolean)

/** Il foglio "Avvisami per il 64": cosa propone l'app. */
data class PropostaAvviso(
    /** "Avvisami per il 64". */
    val titolo: String,
    /** "verso Stazione S. Pietro, da P.za Venezia". */
    val sotto: String,
    /** "Quello tra 1 minuto non fai in tempo a prenderlo..." o null. */
    val nota: String?,
    val opzioni: List<OpzioneAvviso>,
    /** La scelta (codice), che puo' differire da quella chiesta se "uscire" non si puo'. */
    val scelta: String,
    /** "Ti avviso verso le 18:40: 2 minuti a piedi piu' 1 di margine...". */
    val spiegazione: String,
    /** Il passaggio per cui si avvisa (secondi), 0 se non ce n'e' uno. */
    val passaggio: Long,
    val aPiedi: Int,
    val possibile: Boolean,
    val linea: String,
    val colore: Long,
)

/** "1 minuto", "12 minuti". */
fun testoMinutiLungo(minuti: Int): String = txn("{0} minuto", "{0} minuti", minuti)

/**
 * Cosa propone "Avvisami" per la riga [riga] della fermata [fermata]:
 * [aPiedi] minuti a piedi (null se la posizione non si sa), la scelta
 * [quando]. [adesso] in secondi.
 */
fun propostaAvviso(riga: RigaOrologio, fermata: String, aPiedi: Int?, quando: QuandoAvvisare, adesso: Long): PropostaAvviso {
    val prossimi = riga.prossimi(adesso).filter { it > adesso + 30 }
    val scelta = if (quando == QuandoAvvisare.USCIRE && aPiedi == null) QuandoAvvisare.CINQUE else quando
    val opzioni = listOf(
        OpzioneAvviso(QuandoAvvisare.USCIRE.codice, tx("Ora di uscire"), aPiedi != null),
        OpzioneAvviso(QuandoAvvisare.DIECI.codice, tx("A 10 minuti"), true),
        OpzioneAvviso(QuandoAvvisare.CINQUE.codice, tx("A 5 minuti"), true),
        OpzioneAvviso(QuandoAvvisare.DUE.codice, tx("A 2 minuti"), true),
    )
    val base = PropostaAvviso(
        titolo = tx("Avvisami per il {0}", riga.linea),
        sotto = tx("verso {0}, da {1}", riga.capolinea, fermata),
        nota = null, opzioni = opzioni, scelta = scelta.codice, spiegazione = "", passaggio = 0L,
        aPiedi = aPiedi ?: 0, possibile = false, linea = riga.linea, colore = riga.colore.toLong() and 0xFFFFFFFFL,
    )
    // il primo passaggio che si fa in tempo a prendere, contando la strada a piedi
    val raggiungibile = if (aPiedi != null) prossimi.firstOrNull { it - adesso >= aPiedi * 60L } else prossimi.firstOrNull()
    if (raggiungibile == null) {
        return base.copy(
            spiegazione = if (prossimi.isNotEmpty() && aPiedi != null) {
                tx("Nei prossimi 90 minuti non c'è un passaggio che fai in tempo a prendere: fino alla fermata servono {0} a piedi.", testoMinutiLungo(aPiedi))
            } else {
                tx("Nessun passaggio nei prossimi 90 minuti.")
            },
        )
    }
    val primo = prossimi.first()
    val nota = if (raggiungibile != primo && aPiedi != null) {
        tx(
            "Quello tra {0} non fai in tempo a prenderlo: fino alla fermata servono {1} a piedi. Ti avviso per il successivo, alle {2}.",
            testoMinutiLungo(((primo - adesso) / 60).toInt().coerceAtLeast(1)), testoMinutiLungo(aPiedi), oraARoma(raggiungibile * 1000),
        )
    } else {
        null
    }
    val anticipo = anticipoAvviso(scelta, aPiedi ?: 0)
    val alle = raggiungibile - anticipo
    val spiegazione = when {
        alle <= adesso + 30 -> tx("Il {0} arriva tra {1}: ti avviso subito.", riga.linea, testoMinutiLungo(((raggiungibile - adesso) / 60).toInt().coerceAtLeast(1)))
        scelta == QuandoAvvisare.USCIRE -> tx(
            "Ti avviso verso le {0}: {1} a piedi più 1 di margine. Se il {2} rallenta, l'avviso si sposta con lui.",
            oraARoma(alle * 1000), testoMinutiLungo(aPiedi ?: 0), riga.linea,
        )
        scelta == QuandoAvvisare.DIECI -> tx("Ti avviso quando il {0} è a 10 minuti dalla fermata, verso le {1}.", riga.linea, oraARoma(alle * 1000))
        scelta == QuandoAvvisare.CINQUE -> tx("Ti avviso quando il {0} è a 5 minuti dalla fermata, verso le {1}.", riga.linea, oraARoma(alle * 1000))
        else -> tx("Ti avviso quando il {0} è a 2 minuti, verso le {1}: dovrai essere già alla fermata.", riga.linea, oraARoma(alle * 1000))
    }
    return base.copy(nota = nota, spiegazione = spiegazione, passaggio = raggiungibile, possibile = true)
}

/** Una fermata dove si puo' scendere, con l'ora stimata se il tempo reale la dice. */
data class FermataDiscesa(val id: String, val nome: String, val ora: String)

/** Un avviso da mostrare adesso (notifica con suono), con un identificativo per non ripeterlo. */
data class AvvisoOra(val id: String, val titolo: String, val testo: String)

/** Cosa mostrare di una linea seguita o di un "Avvisami". */
data class StatoSegui(
    val fermataId: String,
    val lineaId: String,
    val fermata: String,
    val linea: String,
    val capolinea: String,
    val colore: Long,
    /** Il passaggio seguito, in millisecondi. */
    val arrivoMs: Long,
    val tempoReale: Boolean,
    /** "64 → Stazione San Pietro". */
    val titolo: String,
    /** "Piazza Venezia · tra 4' (14:05) · tempo reale". */
    val testo: String,
    /** "tempo reale" o "da orario". */
    val fonte: String,
    /**
     * Il primo avviso (uscire, o il mezzo vicino): quando (millisecondi), titolo e
     * testo. 0 se non va (piu') dato: l'iPhone allora toglie quello programmato.
     */
    val avvisoAlleMs: Long,
    val avvisoTitolo: String,
    val avvisoTesto: String,
    /** Per riprendere il seguimento se l'app si riapre. */
    val json: String,
    /** "attesa", "esci", "arrivo", "scegli" (dove scendi?), "bordo", "scendi". */
    val fase: String,
    /** La scheda della schermata di blocco: "Esci ora", "64 tra 3 min", "Scendi alla prossima". */
    val titoloScheda: String,
    val testoScheda: String,
    /** Il numero grande e la sua unita': "3" "min", oppure "" "ora". */
    val numero: String,
    val unita: String,
    /** "a 2 fermate · tempo reale". */
    val dettaglio: String,
    /** Il momento a cui va il conto alla rovescia, in millisecondi (0: nessuno). */
    val contoMs: Long,
    /** La barra di avanzamento: da quando a quando (millisecondi). */
    val inizioMs: Long,
    val fineMs: Long,
    val mostraSuccessivo: Boolean,
    val mostraUscito: Boolean,
    val mostraScegli: Boolean,
    val mostraFine: Boolean,
    /** Il secondo avviso ("Scendi alla prossima"): quando (millisecondi, 0 se non c'e'), titolo e testo. */
    val discesaAlleMs: Long,
    val discesaTitolo: String,
    val discesaTesto: String,
    /** Dove si scende, se scelto. */
    val discesa: String?,
    /** La scelta di "Avvisami" ("" per "Segui"). */
    val quando: String,
    /** "Palina Roma · avviso per il 64". */
    val intestazione: String,
    /** "Seguilo sulla schermata di blocco". */
    val blocco: Boolean,
    /** A quante fermate e' il mezzo (-1 se non si sa): i pallini sulla barra. */
    val fermateMancanti: Int,
    /** A bordo: da dove a dove, con le ore ("Plebiscito · 18:41", "Colosseo · 18:46"). */
    val daTesto: String,
    val aTesto: String,
    /** A bordo: "Verso Labicana/Colosseo" e "arrivi 18:46" (vuoti prima di salire). */
    val verso: String,
    val arrivi: String,
    /** Il messaggio da mandare a chi ti aspetta ([testoCondividi]). */
    val condividi: String = "",
    /** Il pulsante per il mezzo perso: "Prendo il successivo", o "L'ho perso" nel viaggio guidato. */
    val testoSuccessivo: String = tx("Prendo il successivo"),
    /** Il viaggio guidato con tutti i passi (null: si segue una linea sola). */
    val viaggio: SchedaViaggio? = null,
    /** Gli avvisi del viaggio guidato ancora da dare: l'iPhone li programma tutti. */
    val futuri: List<AvvisoFuturo> = emptyList(),
    /** "Svegliami alla fermata": la prossima volta che suona (null: spenta, o non serve piu'). */
    val sveglia: AvvisoFuturo? = null,
)

/** Il testo dell'avviso per uscire o per il mezzo vicino. [adesso] in secondi. */
fun titoloPrimoAvviso(s: Seguimento): String = when {
    s.quando == QuandoAvvisare.USCIRE.codice -> tx("Esci ora: il {0} passa alle {1}", s.linea, oraARoma(s.obiettivo * 1000))
    else -> titoloAvvisoSegui(s)
}

fun testoPrimoAvviso(s: Seguimento, adesso: Long): String = when {
    s.quando == QuandoAvvisare.USCIRE.codice ->
        tx("A piedi fino a {0} servono {1}. Il {2} va verso {3}.", s.fermata, testoMinutiLungo(s.aPiedi), s.linea, s.capolinea)
    else -> testoAvvisoSegui(s, adesso)
}

/**
 * Lo stato da mostrare per il seguimento [s] adesso ([adesso] in secondi);
 * [fermateMancanti] se il tempo reale dice a quante fermate e' il mezzo.
 */
fun statoSegui(s: Seguimento, adesso: Long, fermateMancanti: Int?): StatoSegui {
    val fonte = if (s.tempoReale) tx("tempo reale") else tx("da orario")
    val ora = oraARoma(s.obiettivo * 1000)
    val discesa = s.discesa
    val passato = s.obiettivo < adesso - 60
    val minutiA = { alle: Long -> ((alle - adesso) / 60).toInt() }
    var mostraSuccessivo = false
    var mostraUscito = false
    var mostraScegli = false
    var mostraFine = false
    val fase: String
    val titoloScheda: String
    val testoScheda: String
    val conto: Long
    val inizio: Long
    val fine: Long
    var dettaglio = listOfNotNull(
        fermateMancanti?.takeIf { it > 0 && !passato }?.let { txn("a {0} fermata", "a {0} fermate", it) },
        fonte,
    ).joinToString(" · ")
    if (discesa != null) {
        fase = if (adesso >= discesa.avvisoAlle) "scendi" else "bordo"
        titoloScheda = if (fase == "scendi") tx("Scendi alla prossima") else tx("Verso {0}", discesa.nome)
        testoScheda = if (fase == "scendi") {
            tx("{0} · prenota la fermata", discesa.nome)
        } else {
            tx("Arrivi a {0} alle {1}. Ti avviso alla fermata prima.", discesa.nome, oraARoma(discesa.arrivo * 1000))
        }
        conto = discesa.arrivo
        inizio = s.obiettivo
        fine = discesa.arrivo
        mostraFine = true
        dettaglio = tx("arrivi {0}", oraARoma(discesa.arrivo * 1000)) + " · " + (if (discesa.tempoReale) tx("tempo reale") else tx("da orario"))
    } else if (passato && s.scendiAttivo) {
        fase = "scegli"
        titoloScheda = tx("Sei sul {0}?", s.linea)
        testoScheda = tx("Scegli dove scendi: ti avviso alla fermata prima.")
        conto = 0L
        inizio = s.obiettivo
        fine = s.obiettivo
        mostraScegli = true
        mostraFine = true
        dettaglio = tx("verso {0}", s.capolinea)
    } else {
        val alle = s.obiettivo - s.anticipo
        val uscire = s.quando == QuandoAvvisare.USCIRE.codice && !s.uscito
        fase = when {
            uscire && adesso >= alle -> "esci"
            uscire -> "attesa"
            else -> "arrivo"
        }
        titoloScheda = when {
            fase == "esci" -> tx("Esci ora")
            fase == "attesa" -> tx("Esci alle {0}", oraARoma(alle * 1000))
            s.obiettivo - adesso < 60 -> tx("{0} in arrivo", s.linea)
            else -> tx("{0} tra {1}", s.linea, testoMinutiLungo(minutiA(s.obiettivo)))
        }
        testoScheda = if (s.quando == QuandoAvvisare.USCIRE.codice) {
            tx("Il {0} per {1} arriva a {2} alle {3}. A piedi ti servono {4}.", s.linea, s.capolinea, s.fermata, ora, testoMinutiLungo(s.aPiedi))
        } else {
            tx("Il {0} per {1} arriva a {2} alle {3}.", s.linea, s.capolinea, s.fermata, ora)
        }
        conto = s.obiettivo
        inizio = s.inizio / 1000
        fine = s.obiettivo
        mostraSuccessivo = s.quando.isNotEmpty()
        mostraUscito = uscire
    }
    val minuti = if (conto > 0) minutiA(conto) else -1
    val avviso = s.copy(avvisato = true)
    return StatoSegui(
        fermataId = s.fermataId,
        lineaId = s.lineaId,
        fermata = s.fermata,
        linea = s.linea,
        capolinea = s.capolinea,
        colore = s.colore.toLong() and 0xFFFFFFFFL,
        arrivoMs = s.obiettivo * 1000,
        tempoReale = s.tempoReale,
        titolo = titoloSegui(s),
        testo = if (discesa != null || fase == "scegli") "${s.linea} · $titoloScheda" else testoSegui(s, adesso),
        fonte = fonte,
        // 0 quando non serve piu': gia' avvisato, "Sto uscendo", o gia' a bordo (allora vale la discesa)
        avvisoAlleMs = if (s.uscito || s.avvisato || discesa != null) 0L else (s.obiettivo - s.anticipo) * 1000,
        avvisoTitolo = titoloPrimoAvviso(avviso),
        avvisoTesto = testoPrimoAvviso(avviso, max(adesso, s.obiettivo - s.anticipo)),
        json = s.testoJson(),
        fase = fase,
        titoloScheda = titoloScheda,
        testoScheda = testoScheda,
        numero = if (minuti >= 1) "$minuti" else "",
        unita = when {
            minuti >= 1 -> "min"
            conto > 0 -> tx("ora§adesso")
            else -> ""
        },
        dettaglio = dettaglio,
        contoMs = conto * 1000,
        inizioMs = inizio * 1000,
        fineMs = fine * 1000,
        mostraSuccessivo = mostraSuccessivo,
        mostraUscito = mostraUscito,
        mostraScegli = mostraScegli,
        mostraFine = mostraFine,
        discesaAlleMs = discesa?.takeIf { !it.avvisato }?.let { it.avvisoAlle * 1000 } ?: 0L,
        discesaTitolo = tx("Scendi alla prossima"),
        discesaTesto = discesa?.let { tx("{0} · prenota la fermata", it.nome) }.orEmpty(),
        discesa = discesa?.nome,
        quando = s.quando,
        intestazione = if (s.quando.isEmpty()) "Palina · " + s.fermata else tx("Palina Roma · avviso per il {0}", s.linea),
        blocco = s.blocco,
        fermateMancanti = if (discesa == null && !passato) fermateMancanti ?: -1 else -1,
        daTesto = if (discesa != null) s.fermata + " · " + oraARoma(s.obiettivo * 1000) else s.fermata,
        aTesto = discesa?.let { it.nome + " · " + oraARoma(it.arrivo * 1000) }.orEmpty(),
        verso = discesa?.let { tx("Verso {0}", it.nome) }.orEmpty(),
        arrivi = discesa?.let { tx("arrivi {0}", oraARoma(it.arrivo * 1000)) }.orEmpty(),
        condividi = testoCondividi(s),
    )
}

/**
 * Il messaggio per chi ti aspetta: "Prendo il 64 delle 18:31 a P.za Venezia,
 * verso Termini." prima di salire, "Sono sul 64 verso Termini: arrivo a Termini
 * verso le 18:42." quando si sa dove scendi.
 */
fun testoCondividi(s: Seguimento): String {
    val d = s.discesa
    val capolinea = s.capolinea.ifEmpty { s.linea }
    return if (d != null) {
        tx("Sono sul {0} verso {1}: arrivo a {2} verso le {3}.", s.linea, capolinea, d.nome, oraARoma(d.arrivo * 1000))
    } else {
        tx("Prendo il {0} delle {1} a {2}, verso {3}.", s.linea, oraARoma(s.obiettivo * 1000), s.fermata, capolinea)
    }
}

/**
 * "Segui" e "Avvisami" sul telefono, per Android e iPhone: tiene il
 * seguimento, chiede i tempi della fermata (e poi di quella dove si scende) e
 * dice cosa mostrare e quando avvisare.
 */
class MotoreSegui(private val orario: Orario) {
    private var seguito: Seguimento? = null
    private var mancanti: Int? = null

    /** Il viaggio guidato (allora [seguito] e' null: si segue una cosa sola). */
    private var viaggio: Viaggio? = null
    private var ultimiTempi = 0L
    private var ultimoGiro = 0L
    private var dubbio: String? = null
    private var quandoSveglia: SvegliaDiscesa? = null
    private val guida = Guida()

    /**
     * La frase della guida a voce da dire adesso, una volta sola; null se non c'e' niente da dire. Va
     * chiesta anche quando non si parla (cuffie staccate): quello passato non si dice dopo.
     */
    fun fraseGuida(): String? {
        val adesso = adessoMs()
        return guida.daDire(viaggio?.let { fraseViaggio(it, adesso) } ?: seguito?.let { fraseSeguito(it, adesso) }, adesso)
    }

    /** "Svegliami alla fermata": [codice] di [SvegliaDiscesa], o vuoto se e' spenta. Vale da subito, anche a viaggio cominciato. */
    fun impostaSveglia(codice: String) {
        quandoSveglia = SvegliaDiscesa.da(codice)
    }

    /**
     * La sveglia da far suonare adesso, una volta per mezzo; null se non e' il momento. A parte
     * dagli avvisi: quelli passano, questa suona finche' non la si ferma.
     */
    fun svegliaAdesso(): AvvisoOra? {
        val quando = quandoSveglia ?: return null
        val adesso = adessoMs()
        viaggio?.let { v ->
            val fase = v.momento(adesso)?.fase
            if (fase != "bordo" && fase != "scendi") return null
            val s = sveglieViaggio(v, quando).lastOrNull { it.alleMs in (adesso - SVEGLIA_ENTRO_MS)..adesso } ?: return null
            viaggio = v.copy(detti = v.detti + s.id)
            return AvvisoOra(s.id, s.titolo, s.testo)
        }
        val s = seguito ?: return null
        val prossima = svegliaSeguito(s, quando)?.takeIf { it.alleMs in (adesso - SVEGLIA_ENTRO_MS)..adesso } ?: return null
        seguito = s.copy(discesa = s.discesa?.copy(svegliato = true))
        return AvvisoOra(prossima.id, prossima.titolo, prossima.testo)
    }

    private fun conSveglia(s: StatoSegui): StatoSegui {
        val quando = quandoSveglia ?: return s
        val adesso = adessoMs()
        val prossima = viaggio?.let { v -> sveglieViaggio(v, quando).firstOrNull { it.alleMs > adesso } } ?: seguito?.let { svegliaSeguito(it, quando) }?.takeIf { it.alleMs > adesso }
        return s.copy(sveglia = prossima)
    }

    /** Riprende un seguimento o un viaggio salvato (null se e' gia' finito). */
    fun riprendi(json: String): StatoSegui? {
        viaggio = viaggioDaJson(json)
        seguito = if (viaggio != null) null else seguimentoDaJson(json)?.let { ricalcola(it, null, adessoMs() / 1000) }
        return stato()
    }

    /** Quello che si segue adesso, da passare a un altro motore ([riprendi]) quando cambia l'orario. */
    fun testoAttuale(): String? = viaggio?.testoJson() ?: seguito?.testoJson()

    /** Il viaggio guidato [json] (da [MotoreTragitti.viaggio] o [viaggioDaTragitto]). Null se non si puo' piu' fare. */
    fun avviaViaggio(json: String): StatoSegui? {
        val nuovo = viaggioDaJson(json)?.takeIf { it.momento(adessoMs()) != null } ?: return null
        viaggio = nuovo
        guida.ricomincia()
        seguito = null
        mancanti = null
        ultimiTempi = 0L
        ultimoGiro = 0L
        dubbio = null
        return stato()
    }

    /** Dove si e', con Palina davanti: serve solo a chiedere "Sei ancora a Termini?". */
    fun posizioneViaggio(lat: Double, lon: Double, precisione: Double): StatoSegui? {
        val v = viaggio ?: return stato()
        dubbio = dubbioViaggio(v, lat, lon, precisione, adessoMs())
        return stato()
    }

    /**
     * Cosa propone "Avvisami" per la linea [lineaId] verso [capolinea] alla
     * fermata [fermataId], con la posizione (se [conPosizione]) per i minuti a piedi.
     */
    suspend fun proposta(
        fermataId: String,
        lineaId: String,
        capolinea: String,
        quando: String,
        conPosizione: Boolean,
        lat: Double,
        lon: Double,
    ): PropostaAvviso? = withContext(Dispatchers.Main) {
        val adesso = adessoMs()
        val t = tabellone(fermataId, lineaId, adesso) ?: return@withContext null
        val f = t.fermate.firstOrNull { it.id == fermataId } ?: return@withContext null
        val r = riga(f, lineaId, capolinea) ?: return@withContext null
        val aPiedi = if (conPosizione) minutiAPiediFino(fermataId, lat, lon) else null
        propostaAvviso(r, f.nome, aPiedi, QuandoAvvisare.da(quando), adesso / 1000)
    }

    /** "Segui" (avviso 2 minuti prima, come sull'orologio). Null se la linea non ha passaggi. */
    suspend fun inizia(fermataId: String, lineaId: String, capolinea: String): StatoSegui? =
        avvisami(fermataId, lineaId, capolinea, "", false, 0.0, 0.0, false, true)

    /**
     * "Avvisami" con la scelta [quando] ("" = come "Segui"), la posizione per i
     * minuti a piedi e [scendi] = "Poi avvisami quando scendere". Null se non si puo'
     * (senza rete, nessun passaggio): quello che si seguiva prima resta.
     */
    suspend fun avvisami(
        fermataId: String,
        lineaId: String,
        capolinea: String,
        quando: String,
        conPosizione: Boolean,
        lat: Double,
        lon: Double,
        scendi: Boolean,
        blocco: Boolean,
    ): StatoSegui? = withContext(Dispatchers.Main) {
        val adesso = adessoMs()
        val t = tabellone(fermataId, lineaId, adesso)
        val f = t?.fermate?.firstOrNull { it.id == fermataId }
        val r = f?.let { riga(it, lineaId, capolinea) }
        if (t == null || f == null || r == null) return@withContext null
        val base = seguimento(f, r, t, adesso / 1000) ?: return@withContext null
        val nuovo = if (quando.isEmpty()) {
            base
        } else {
            val aPiedi = if (conPosizione) minutiAPiediFino(fermataId, lat, lon) else null
            val scelta = QuandoAvvisare.da(quando)
            val p = propostaAvviso(r, f.nome, aPiedi, scelta, adesso / 1000)
            if (!p.possibile) {
                null
            } else {
                base.copy(
                    obiettivo = p.passaggio,
                    tempoReale = r.tempoReale && p.passaggio == r.prossimi(adesso / 1000).firstOrNull(),
                    corsaId = r.corsa(p.passaggio),
                    quando = p.scelta,
                    aPiedi = p.aPiedi,
                    anticipo = anticipoAvviso(QuandoAvvisare.da(p.scelta), p.aPiedi),
                    scendiAttivo = scendi,
                    blocco = blocco,
                    // se l'ora di avvisare e' gia' passata si avvisa subito
                    avvisato = false,
                )
            }
        }
        if (nuovo == null) return@withContext null
        seguito = nuovo
        viaggio = null
        guida.ricomincia()
        mancanti = null
        mancanti = fermateMancanti(nuovo)
        stato()
    }

    /** Chiede di nuovo i tempi: il passaggio seguito si sposta col tempo reale. Null quando e' finito. */
    suspend fun aggiorna(): StatoSegui? = withContext(Dispatchers.Main) {
        if (viaggio != null) {
            aggiornaViaggio()
            return@withContext stato()
        }
        val s = seguito ?: return@withContext null
        val adesso = adessoMs()
        val d = s.discesa
        if (d != null) {
            val stima = stimaArrivo(s, d.fermataId, adesso / 1000)
            seguito = seguito?.let { attuale ->
                val dd = attuale.discesa ?: return@let attuale
                // senza una stima nuova (o se intanto si e' scelta un'altra fermata) resta quella di prima
                if (stima == null || dd.fermataId != d.fermataId) {
                    attuale
                } else {
                    attuale.copy(
                        discesa = dd.copy(
                            arrivo = stima.arrivo,
                            avvisoAlle = stima.avvisoAlle,
                            tempoReale = stima.tempoReale,
                            // se il mezzo rallenta si avvisa di nuovo quando si avvicina
                            avvisato = dd.avvisato && (stima.avvisoAlle <= adesso / 1000 + 30 || dd.arrivo <= adesso / 1000 + 30),
                            // la sveglia invece suona di nuovo solo se manca ancora parecchio
                            svegliato = dd.svegliato && stima.avvisoAlle <= adesso / 1000 + (5 + (quandoSveglia?.minuti ?: 0)) * 60,
                        ),
                    )
                }
            }
        } else if (s.obiettivo > adesso / 1000 - 60) {
            val t = tabellone(s.fermataId, s.lineaId, adesso)
            seguito = seguito?.let { ricalcola(it, t, adesso / 1000) }
            mancanti = seguito?.let { fermateMancanti(it) }
        }
        stato()
    }

    fun smetti() {
        seguito = null
        viaggio = null
        dubbio = null
        mancanti = null
    }

    /** "Sto uscendo": niente piu' "Esci ora", resta il conto alla rovescia del mezzo. */
    fun stoUscendo(): StatoSegui? {
        viaggio?.let { viaggio = it.copy(uscito = adessoMs()) }
        seguito = seguito?.copy(uscito = true, avvisato = true)
        return stato()
    }

    /** "Prendo il successivo": si segue il passaggio dopo quello di adesso. */
    suspend fun prendiSuccessivo(): StatoSegui? = withContext(Dispatchers.Main) {
        viaggio?.let { v ->
            val adesso = adessoMs()
            v.mezzoDaPerdere(adesso)?.let { k -> cambiaPercorso(v, k, true, maxOf(adesso, v.tratti[k].partenza + 60_000)) }
            dubbio = null
            return@withContext stato()
        }
        val s = seguito ?: return@withContext null
        val adesso = adessoMs()
        val t = tabellone(s.fermataId, s.lineaId, adesso)
        val r = t?.riga(s.fermataId, s.chiaveLinea, s.capolinea)
        // "Smetti" mentre si aspettavano i tempi: non si ricomincia
        if (seguito == null) return@withContext null
        val dopo = r?.prossimi(adesso / 1000)?.firstOrNull { it > s.obiettivo + 60 }
        if (r != null && dopo != null) {
            seguito = s.copy(
                obiettivo = dopo,
                tempoReale = false,
                corsaId = r.corsa(dopo),
                aggiornato = t.creato,
                avvisato = false,
                uscito = false,
                inizio = adesso,
            )
            mancanti = null
        }
        stato()
    }

    /** Le fermate dove si puo' scendere: quelle della linea dopo dove si e' saliti. */
    suspend fun fermateDiscesa(): List<FermataDiscesa> = try {
        fermateDiscesaDalPercorso()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Throwable) {
        emptyList()
    }

    private suspend fun fermateDiscesaDalPercorso(): List<FermataDiscesa> {
        val s = seguito ?: return emptyList()
        val dopo = fermateDopo(s)
        val tempi = tempiDellaCorsa(s)
        return dopo.map { f -> FermataDiscesa(f.id, f.nome, tempi[f.id]?.let { oraARoma(it * 1000) }.orEmpty()) }
    }

    /** Le fermate della linea dopo quella dove si sale (dall'orario, senza rete). */
    private suspend fun fermateDopo(s: Seguimento): List<Fermata> = withContext(dispatcherDati) {
        val direzione = orario.corse(listOf(s.corsaId).filter { it.isNotEmpty() })[s.corsaId]?.direzione
            ?: orario.percorsi(s.lineaId).firstOrNull { normalizza(it.capolinea) == normalizza(s.capolinea) }?.direzione
            ?: orario.percorsi(s.lineaId).firstOrNull()?.direzione
            ?: return@withContext emptyList()
        val fermate = orario.fermateDelPercorso(s.lineaId, direzione)
        val qui = orario.stazioneUnita(s.fermataId).toSet() + s.fermataId
        val da = fermate.indexOfFirst { it.id in qui }
        val dopo = if (da >= 0) fermate.drop(da + 1) else fermate
        // le linee circolari ripassano dalle stesse fermate: vale la prima volta
        dopo.distinctBy { it.id }
    }

    /** Si scende a [fermataId]: avviso alla fermata prima. */
    suspend fun scendiA(fermataId: String): StatoSegui? = withContext(Dispatchers.Main) {
        val s = seguito ?: return@withContext null
        val f = try {
            withContext(dispatcherDati) { orario.fermata(fermataId) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        } ?: return@withContext stato()
        val adesso = adessoMs() / 1000
        fun conDiscesa(x: Seguimento, stima: Stima) =
            x.copy(scendiAttivo = true, discesa = Discesa(fermataId, f.nome, stima.arrivo, stima.avvisoAlle, stima.tempoReale))
        // la scelta si salva subito con la stima del percorso (senza rete): con poca rete non si perde
        val prima = stimaDalPercorso(s, fermataId, adesso)
        // "Fine viaggio" toccato intanto: non si ricomincia
        seguito = seguito?.let { conDiscesa(it, prima) } ?: return@withContext null
        val precisa = stimaArrivo(s, fermataId, adesso)
        if (precisa != null) seguito = seguito?.let { if (it.discesa?.fermataId == fermataId) conDiscesa(it, precisa) else it }
        stato()
    }

    /** Lo stato per adesso (null se non si segue niente o e' finito). */
    fun stato(): StatoSegui? {
        viaggio?.let { v ->
            val s = statoViaggio(v, adessoMs())
            if (s == null) viaggio = null
            val d = dubbio
            return (if (s != null && d != null) s.copy(viaggio = s.viaggio?.copy(nota = d)) else s)?.let { conSveglia(it) }
        }
        val adesso = adessoMs() / 1000
        val s = seguito?.let { ricalcola(it, null, adesso) } ?: run {
            seguito = null
            return null
        }
        return conSveglia(statoSegui(s, adesso, mancanti))
    }

    /**
     * Gli avvisi da mostrare adesso (Android li mostra cosi'; l'iPhone li
     * programma prima con [StatoSegui.avvisoAlleMs]). Ognuno una volta sola.
     */
    fun avvisiDaMostrare(): List<AvvisoOra> {
        viaggio?.let { v ->
            val adesso = avvisiViaggioAdesso(v, adessoMs())
            viaggio = v.copy(detti = v.detti + adesso.map { it.id }, daDire = null)
            return listOfNotNull(v.daDire) + adesso.map { AvvisoOra(it.id, it.titolo, it.testo) }
        }
        val s = seguito ?: return emptyList()
        val adesso = adessoMs() / 1000
        val avvisi = ArrayList<AvvisoOra>()
        var nuovo = s
        val d = s.discesa
        if (d != null) {
            if (!d.avvisato && adesso >= d.avvisoAlle && adesso <= d.arrivo + 60) {
                avvisi.add(AvvisoOra("scendi", tx("Scendi alla prossima"), tx("{0} · prenota la fermata", d.nome)))
                nuovo = nuovo.copy(discesa = d.copy(avvisato = true))
            }
        } else if (!s.avvisato && adesso >= s.obiettivo - s.anticipo && adesso <= s.obiettivo + 30 && !s.uscito) {
            val avviso = s.copy(avvisato = true)
            avvisi.add(AvvisoOra("arrivo", titoloPrimoAvviso(avviso), testoPrimoAvviso(avviso, adesso)))
            nuovo = nuovo.copy(avvisato = true)
        }
        seguito = nuovo
        return avvisi
    }

    // --- il viaggio guidato

    /** I tempi veri dei mezzi del viaggio; se si perde una coincidenza, un percorso nuovo. */
    private suspend fun aggiornaViaggio() {
        val v = viaggio ?: return
        val adesso = adessoMs()
        // finche' manca piu' di mezz'ora all'uscita bastano i tempi ogni cinque minuti
        if (v.uscito == 0L && v.daQui == 0L && v.esci() - adesso > 30 * 60_000L && adesso - ultimoGiro in 0 until 5 * 60_000L) return
        ultimoGiro = adesso
        val tempi = tempiViaggio(v, adesso)
        // intanto si puo' aver toccato "Sto uscendo" o "L'ho perso": i tempi valgono solo per gli stessi tratti
        val attuale = viaggio ?: return
        if (attuale.tratti.map { it.corsaId } != v.tratti.map { it.corsaId }) return
        val nuovo = attuale.conTempi(tempi)
        viaggio = nuovo
        val saltato = tempi.entries.firstOrNull { (i, t) -> t.saltato && nuovo.tratti[i].partenza + 60_000 > adesso }?.key
        val perso = saltato ?: nuovo.coincidenzaPersa(adesso) ?: return
        // al massimo un ricalcolo ogni due minuti
        if (adesso - nuovo.ricalcolato < 120_000) return
        val prima = nuovo.tratti.take(perso).lastOrNull { !it.aPiedi }
        // il primo mezzo soppresso: si riparte da dove si doveva salire
        if (prima == null) cambiaPercorso(nuovo, perso, true, adesso) else cambiaPercorso(nuovo, perso, false, maxOf(prima.arrivo, adesso))
    }

    /** Un percorso nuovo verso l'arrivo senza il mezzo [perso], da [daMs]: da dove si doveva salire, o da dove si scende dal mezzo prima. */
    private suspend fun cambiaPercorso(v: Viaggio, perso: Int, daQui: Boolean, daMs: Long) {
        val partenza = if (daQui) v.tratti[perso].da else v.tratti.take(perso).last { !it.aPiedi }.a
        val esito = try {
            cercaTragitti(partenza, v.arrivo, daMs, false, orario)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        val persa = v.tratti[perso].corsaId
        val scelto = esito?.tragitti.orEmpty()
            .filter { t -> t.partenza >= daMs - 60_000 && (persa.isEmpty() || t.mezzi.none { it.corsaId == persa }) }
            .minWithOrNull(compareBy({ it.arrivo }, { it.cambi }))
            .let { oAPiedi(it, esito?.soloAPiedi, daMs) }
        // "Fine viaggio" o un altro cambio mentre si cercava
        val attuale = viaggio ?: return
        if (attuale.tratti.map { it.corsaId } != v.tratti.map { it.corsaId }) return
        val adesso = adessoMs()
        viaggio = if (scelto == null) attuale.senzaAlternativa(perso, adesso) else attuale.conPercorso(scelto, perso, daQui, daMs, adesso)
        ultimiTempi = 0L
    }

    /** I tempi veri dei tratti in corso e di quelli entro un'ora e mezza: dal feed di Roma, e per gli altri da Transitous (una volta al minuto). */
    private suspend fun tempiViaggio(v: Viaggio, adesso: Long): Map<Int, TempiTratto> {
        val daGuardare = v.tratti.indices.filter { i ->
            val t = v.tratti[i]
            !t.aPiedi && t.corsaId.isNotEmpty() && t.arrivo > adesso - 60_000 && t.partenza < adesso + 90 * 60_000L
        }
        if (daGuardare.isEmpty()) return emptyMap()
        val trovati = HashMap<Int, TempiTratto>()
        if (daGuardare.any { v.tratti[it].diRoma() }) {
            val corse = try {
                TempoReale.utili(TempoReale.corse()).orEmpty()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }
            for (i in daGuardare) if (v.tratti[i].diRoma()) tempiDaRoma(v.tratti[i], corse)?.let { trovati[i] = it }
        }
        if (adesso - ultimiTempi >= 60_000) {
            ultimiTempi = adesso
            // quelli di Roma che nel feed non ci sono ancora restano come da orario
            for (i in daGuardare) {
                if (v.tratti[i].diRoma()) continue
                try {
                    Transitous.corsa(v.tratti[i].corsaId)?.let { c -> tempiDaTransitous(v.tratti[i], c) }?.let { trovati[i] = it }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // senza rete restano i tempi di prima
                }
            }
        }
        return trovati
    }

    // --- calcoli

    private fun riga(f: FermataOrologio, lineaId: String, capolinea: String): RigaOrologio? =
        f.righe.firstOrNull { it.lineaId == lineaId && it.capolinea == capolinea } ?: f.righe.firstOrNull { it.lineaId == lineaId }

    private suspend fun minutiAPiediFino(fermataId: String, lat: Double, lon: Double): Int? {
        val f = try {
            withContext(dispatcherDati) { orario.fermata(fermataId) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        } ?: return null
        val metri = distanzaMetri(lat, lon, f.lat, f.lon)
        // oltre 3 km non e' "uscire di casa": i minuti a piedi non servono
        return if (metri > 3000) null else minutiAPiedi(metri)
    }

    /** Il tabellone della sola fermata (come lo chiede l'orologio Wear OS); null senza rete. */
    private suspend fun tabellone(fermataId: String, lineaId: String, adesso: Long): TabelloneOrologio? = try {
        calcolaTabelloneOrologio(orario, emptySet(), emptySet(), null, adesso, listOf(LineaSeguita(fermataId, lineaId)))
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    /** I tempi della corsa seguita alle sue prossime fermate (id -> secondi), dal tempo reale di Roma. */
    private suspend fun tempiDellaCorsa(s: Seguimento): Map<String, Long> {
        if (s.corsaId.isEmpty() || Rete.di(s.lineaId) != Rete.ROMA) return emptyMap()
        val corse = try {
            TempoReale.utili(TempoReale.corse()).orEmpty()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return emptyMap()
        }
        return corse.firstOrNull { it.corsaId == s.corsaId }?.fermate?.filter { !it.saltata }?.associate { it.fermataId to it.orario }.orEmpty()
    }

    /** A quante fermate e' il mezzo seguito (dal tempo reale di Roma), se si sa. */
    private suspend fun fermateMancanti(s: Seguimento): Int? {
        if (s.corsaId.isEmpty() || Rete.di(s.lineaId) != Rete.ROMA) return null
        val corse = try {
            TempoReale.utili(TempoReale.corse()).orEmpty()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return null
        }
        val c = corse.firstOrNull { it.corsaId == s.corsaId } ?: return null
        val qui = orario.stazioneUnita(s.fermataId).toSet() + s.fermataId
        val i = c.fermate.indexOfFirst { it.fermataId in qui }
        if (i < 0) return null
        val adesso = adessoMs() / 1000
        return c.fermate.take(i).count { it.orario >= adesso - 20 }
    }

    private data class Stima(val arrivo: Long, val avvisoAlle: Long, val tempoReale: Boolean)

    /**
     * Quando la corsa seguita arriva alla fermata [destinazione]: dal tempo
     * reale (e la fermata prima per l'avviso), o dal tabellone di quella fermata.
     */
    private suspend fun stimaArrivo(s: Seguimento, destinazione: String, adesso: Long): Stima? {
        val tempi = tempiDellaCorsa(s)
        val qui = orario.stazioneUnita(destinazione).toSet() + destinazione
        val arrivoRT = tempi.entries.firstOrNull { it.key in qui }?.value
        if (arrivoRT != null) {
            val ordinati = tempi.values.sorted()
            val prima = ordinati.lastOrNull { it < arrivoRT }
            return Stima(arrivoRT, avvisoPrima(prima, arrivoRT), true)
        }
        val t = tabellone(destinazione, s.lineaId, adessoMs()) ?: return null
        val r = t.riga(destinazione, s.chiaveLinea, s.capolinea) ?: return null
        val prossimi = r.prossimi(adesso)
        val attesa = s.discesa?.takeIf { it.fermataId == destinazione }?.arrivo
        val passaggio = prossimi.firstOrNull { s.corsaId.isNotEmpty() && r.corsa(it) == s.corsaId }
            ?: if (attesa == null) {
                prossimi.firstOrNull { it > s.obiettivo }
            } else {
                // la corsa non c'e' piu' sul tabellone (e' arrivata, o non si riconosce): il mezzo dopo non e' il tuo.
                // Vale solo un passaggio vicino a quello atteso, e mai quando si dovrebbe essere arrivati
                val riconoscibili = s.corsaId.isNotEmpty() && r.corse.any { it.isNotEmpty() }
                if (riconoscibili || attesa <= adesso + 60) null else prossimi.minByOrNull { abs(it - attesa) }?.takeIf { abs(it - attesa) <= 150 }
            }
            ?: return null
        return Stima(passaggio, avvisoPrima(null, passaggio), r.tempoReale && passaggio == prossimi.firstOrNull())
    }

    /** Senza tempi: un minuto e mezzo per fermata dal passaggio dove si e' saliti. */
    private suspend fun stimaDalPercorso(s: Seguimento, destinazione: String, adesso: Long): Stima {
        val fermate = try {
            fermateDopo(s)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            emptyList()
        }
        val n = fermate.indexOfFirst { it.id == destinazione }.let { if (it < 0) 5 else it + 1 }
        val arrivo = max(adesso + 60, s.obiettivo + n * 90L)
        return Stima(arrivo, avvisoPrima(null, arrivo), false)
    }

    /** "Scendi alla prossima" quando il mezzo lascia la fermata prima, o un minuto e mezzo prima dell'arrivo. */
    private fun avvisoPrima(fermataPrima: Long?, arrivo: Long): Long =
        fermataPrima?.takeIf { arrivo - it in 20..600 } ?: (arrivo - 90)
}
