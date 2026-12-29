package it.palinaroma.dati

import it.palinaroma.ponte.ArrivoDalVivo
import it.palinaroma.ponte.TestiArrivo
import it.palinaroma.ponte.TestiGuidaVoce
import it.palinaroma.ponte.TestiSveglia
import it.palinaroma.ponte.TestiVeglia

/*
 * Le Impostazioni divise per argomento, e la ricerca: ogni voce dice in che sezione sta e dove
 * scorrere ([VoceImpostazioni.ancora]). Le schermate le disegna ogni app; ordine, nomi e parole
 * da cercare sono qui, uguali per tutte.
 */

/** Una sezione: [codice] e' "notifiche", "viaggio", "biglietti", "aspetto" o "dati". */
data class SezioneImpostazioni(val codice: String, val titolo: String, val sotto: String)

/** Una voce da trovare con la ricerca. [apri]: se non sta in una sezione, cosa apre (come le richieste dell'app). */
data class VoceImpostazioni(val titolo: String, val sezione: String, val ancora: String, val dove: String, val apri: String, internal val parole: String)

object SezioniImpostazioni {
    const val NOTIFICHE = "notifiche"
    const val VIAGGIO = "viaggio"
    const val BIGLIETTI = "biglietti"
    const val ASPETTO = "aspetto"
    const val DATI = "dati"

    val CERCA: String get() = tx("Cerca nelle impostazioni")
    fun nessuna(testo: String): String = tx("Niente con «{0}».", testo.trim())

    fun tutte(): List<SezioneImpostazioni> = listOf(
        SezioneImpostazioni(NOTIFICHE, tx("Notifiche"), tx("Avvisi sulle linee, buongiorno, settimana, ultimo mezzo")),
        SezioneImpostazioni(VIAGGIO, tx("In viaggio"), tx("Guida a voce, sveglia, suggerimenti, pioggia")),
        SezioneImpostazioni(BIGLIETTI, tx("Biglietti e abbonamento"), tx("Quando scadono, e quando avvisarti")),
        SezioneImpostazioni(ASPETTO, tx("Aspetto e lingua"), tx("Chiaro o scuro, pulsanti della Home, lingua")),
        SezioneImpostazioni(DATI, tx("Dati e informazioni"), tx("Backup, orario, privacy, novità")),
    )

    fun titolo(codice: String): String = tutte().firstOrNull { it.codice == codice }?.titolo ?: TestiImpostazioni.TITOLO

    /**
     * Tutte le voci. [iphone]: ce n'e' qualcuna che c'e' solo li'. Le parole in piu' sono in italiano e
     * si traducono: chi cerca "sciopero" o "strike" trova la stessa voce.
     */
    fun voci(iphone: Boolean): List<VoceImpostazioni> {
        val nomi = tutte().associate { it.codice to it.titolo }
        fun v(titolo: String, sezione: String, ancora: String, parole: String = "", apri: String = "") =
            VoceImpostazioni(titolo, sezione, ancora, nomi[sezione].orEmpty(), apri, parole)
        return listOfNotNull(
            v(tx("Le tue linee e fermate"), NOTIFICHE, "avvisi", tx("avvisi deviazioni chiusure lavori metro ferma")),
            v(tx("Le linee che usi spesso"), NOTIFICHE, "avvisi", tx("avvisi deviazioni chiusure lavori metro ferma")),
            v(tx("Tutta la metro e le ferrovie"), NOTIFICHE, "avvisi", tx("avvisi deviazioni chiusure lavori metro ferma")),
            v(tx("Scioperi"), NOTIFICHE, "avvisi", tx("sciopero fasce garantite")),
            v(tx("Avvisi per domani"), NOTIFICHE, "avvisi", tx("cortei manifestazioni lavori")),
            v(tx("Solo in certi orari"), NOTIFICHE, "avvisi", tx("orario giorni silenzio ore")),
            v(TestiBuongiorno.TITOLO, NOTIFICHE, "buongiorno", tx("mattina sveglia pioggia meteo ora")),
            v(TestiSettimana.TITOLO, NOTIFICHE, "settimana", tx("riepilogo domenica scioperi lavori")),
            v(TestiUltimoMezzo.TITOLO, NOTIFICHE, "ultimo-mezzo", tx("notte sera casa notturni tornare")),
            v(TestiCalendario.TITOLO, NOTIFICHE, "calendario", tx("calendario appuntamento uscire")),
            v(tx("Promemoria ricorrenti"), NOTIFICHE, "promemoria", tx("ripeti ogni settimana ricordami")),
            v(TestiMioTreno.TITOLO, NOTIFICHE, "treno", tx("ritardo binario soppresso pendolare stazione")),
            v(TestiStorico.TITOLO, NOTIFICHE, "storico", tx("storico notifiche passate"), "storico"),
            v(TestiZtl.TITOLO, NOTIFICHE, "", tx("domenica ecologica blocco del traffico auto"), "ztl"),
            v(TestiGuidaVoce.TITOLO, VIAGGIO, "voce", tx("cuffie parla audio leggere ad alta voce")),
            v(TestiSveglia.TITOLO, VIAGGIO, "svegliami", tx("sveglia dormire suona scendere")),
            if (ArrivoDalVivo.acceso) v(TestiArrivo.TITOLO, VIAGGIO, "arrivo", tx("condividi posizione link dove sono")) else null,
            v(TestiSuggerimenti.TITOLO, VIAGGIO, "suggerimenti", tx("a piedi prima pieno affollato prossimo attesa")),
            if (iphone) v(TestiVeglia.TITOLO, VIAGGIO, "veglia", tx("schermo spento batteria posizione")) else null,
            v(TestiPioggia.TITOLO, VIAGGIO, "pioggia", tx("meteo ombrello a piedi")),
            v(TestiMezziVicini.TITOLO, VIAGGIO, "mappa", tx("gps mezzi bus intorno")),
            v(TestiAbbonamento.TITOLO, BIGLIETTI, "abbonamento", tx("metrebus tessera scadenza mensile annuale")),
            v(TestiConto.TITOLO, BIGLIETTI, "", tx("prezzo costo risparmiare mensile annuale"), "conviene"),
            v(TestiPunti.DOVE_BIGLIETTI, BIGLIETTI, "", tx("tabacchi edicola macchinetta biglietteria"), "acqua:biglietti"),
            v(TestiOrari.BIGLIETTO, BIGLIETTI, "biglietto", tx("bit timbrato scade")),
            v(TestiImpostazioni.ASPETTO, ASPETTO, "aspetto", tx("tema scuro chiaro notte colori")),
            v(TestiImpostazioni.CIFRE, ASPETTO, "aspetto", tx("caratteri numeri led")),
            v(TestiSemplice.TITOLO, ASPETTO, "semplice", tx("pulsanti grandi anziani facile")),
            v(TestiPulsantiHome.TITOLO, ASPETTO, "pulsanti-home", tx("ordine nascondi altro schermata principale")),
            v(TestiPulsanti.TITOLO, ASPETTO, "pulsanti", tx("tendina centro di controllo widget scorciatoia casa")),
            v(TestiImpostazioni.LINGUA, ASPETTO, "lingua", "language langue idioma sprache italiano english français español deutsch português"),
            v(TestiBackup.TITOLO, DATI, "backup", tx("copia esporta importa google drive telefono nuovo"), "backup"),
            v(TestiImpostazioni.ORARIO, DATI, "orario", tx("aggiorna scarica megabyte")),
            v(TestiDiario.TITOLO, DATI, "mese", tx("statistiche viaggi conta")),
            v(TestiNovita.TITOLO, DATI, "novita", tx("versione aggiornamento funzioni"), "novita"),
            v(TestiPrimoAvvio.RIVEDI, DATI, "primo-avvio", tx("inizio casa lavoro"), "primo-avvio"),
        ) + TestiImpostazioni.schede.mapIndexed { i, s -> v(s.titolo, DATI, "scheda-$i", tx("privacy dati fonti licenza internet")) }
    }

    /** Le voci che hanno tutte le parole di [testo] (anche a meta': "sciop"), prima quelle che le hanno nel titolo. */
    fun cerca(testo: String, iphone: Boolean): List<VoceImpostazioni> {
        val parole = normalizza(testo).split(' ').filter { it.isNotEmpty() }
        if (parole.isEmpty()) return emptyList()
        fun ha(dove: String): Boolean {
            val pezzi = " " + normalizza(dove)
            return parole.all { " $it" in pezzi }
        }
        val tutte = voci(iphone)
        val nelTitolo = tutte.filter { ha(it.titolo) }
        return (nelTitolo + tutte.filter { it !in nelTitolo && ha(it.titolo + " " + it.parole + " " + it.dove) }).distinctBy { it.titolo }
    }
}
