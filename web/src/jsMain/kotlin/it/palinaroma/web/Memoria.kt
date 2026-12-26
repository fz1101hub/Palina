package it.palinaroma.web

import it.palinaroma.dati.CodificaNomi
import it.palinaroma.dati.CodificaPromemoria
import it.palinaroma.dati.Promemoria
import it.palinaroma.dati.adessoMs
import it.palinaroma.dati.conAperturaTesto
import it.palinaroma.dati.conNomeFermata
import kotlinx.browser.localStorage

/*
 * Preferite, linee fissate e nomi, salvati nel browser (localStorage) con le
 * stesse chiavi e lo stesso formato delle app.
 */
object Memoria {
    private fun leggiInsieme(chiave: String): Set<String> =
        runCatching { JSON.parse<Array<String>>(localStorage.getItem(chiave) ?: "[]").toSet() }.getOrDefault(emptySet())

    private fun scriviInsieme(chiave: String, valori: Set<String>) {
        runCatching { localStorage.setItem(chiave, JSON.stringify(valori.toTypedArray())) }
    }

    var preferite: Set<String> = leggiInsieme("preferiti")
        private set
    var fissate: Set<String> = leggiInsieme("linee_fissate")
        private set
    var nomi: Map<String, String> = CodificaNomi.leggi(runCatching { localStorage.getItem("nomi_fermate") }.getOrNull())
        private set

    fun ePreferita(id: String) = id in preferite

    fun alternaPreferita(id: String) {
        preferite = if (id in preferite) preferite - id else preferite + id
        scriviInsieme("preferiti", preferite)
    }

    /** [chiave] viene dal motore (MotoreFermata.chiaveDaFissare). */
    fun alternaFissata(chiave: String) {
        fissate = if (chiave in fissate) fissate - chiave else fissate + chiave
        scriviInsieme("linee_fissate", fissate)
    }

    fun nome(id: String): String? = nomi[id]

    /** Il nome della fermata [id] ("Lavoro"); vuoto lo toglie. */
    fun rinomina(id: String, nome: String) {
        nomi = conNomeFermata(nomi, id, nome)
        runCatching { localStorage.setItem("nomi_fermate", CodificaNomi.scrivi(nomi)) }
    }

    /** Quando si aprono le fermate (solo nel browser): per "Di solito a quest'ora". */
    var abitudini: String? = runCatching { localStorage.getItem("abitudini") }.getOrNull()
        private set

    /** Si e' aperta la fermata [id]: il browser lo ricorda (le ultime 4 settimane). */
    fun registraApertura(id: String) {
        val nuove = conAperturaTesto(abitudini, id, adessoMs())
        if (nuove == abitudini) return
        abitudini = nuove
        runCatching { localStorage.setItem("abitudini", nuove) }
    }

    /** Hai gia' detto si' alla posizione: le fermate vicine si cercano da sole. */
    var posizioneConcessa: Boolean
        get() = runCatching { localStorage.getItem("posizione") == "si" }.getOrDefault(false)
        set(valore) {
            runCatching { if (valore) localStorage.setItem("posizione", "si") else localStorage.removeItem("posizione") }
        }

    /** L'abbonamento Metrebus, scritto da chi lo ha (solo nel browser). */
    var abbonamento: String? = runCatching { localStorage.getItem("abbonamento") }.getOrNull()
        private set

    fun impostaAbbonamento(testo: String) {
        abbonamento = testo.ifEmpty { null }
        runCatching { if (testo.isEmpty()) localStorage.removeItem("abbonamento") else localStorage.setItem("abbonamento", testo) }
    }

    /** La lingua scelta ("en"...), o null per quella del browser. */
    val lingua: String? get() = runCatching { localStorage.getItem("lingua") }.getOrNull()
}

/** I promemoria delle linee, salvati come sulle app (le notifiche le manda il ponte). */
object PromemoriaSalvati {
    var elenco: List<Promemoria> =
        CodificaPromemoria.leggi(runCatching { localStorage.getItem("promemoria") }.getOrNull())
        private set

    fun salva(nuovo: List<Promemoria>) {
        elenco = nuovo
        runCatching { localStorage.setItem("promemoria", CodificaPromemoria.scrivi(nuovo)) }
    }
}
