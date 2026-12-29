package it.palinaroma.dati

/*
 * I pulsanti in cima alla Home: quali si vedono e in che ordine li sceglie la persona, gli altri stanno
 * dietro "Altro". L'ordine e i nomi sono qui; ogni app li disegna. La scelta vale per il dispositivo.
 */

/** [ordine]: i codici come li ha messi la persona; [nascosti]: quelli che stanno in "Altro". */
data class SceltaPulsanti(val ordine: List<String> = TastiHome.TUTTI, val nascosti: Set<String> = TastiHome.TUTTI.toSet() - TastiHome.IN_VISTA)

/** Un pulsante nell'elenco delle Impostazioni. */
data class VocePulsante(val codice: String, val titolo: String, val inHome: Boolean, val primo: Boolean, val ultimo: Boolean)

object TastiHome {
    const val STATO = "stato"
    const val RETE = "rete"
    const val MAPPA = "mappa"
    const val INQUADRA = "inquadra"
    const val TIMBRA = "timbra"
    const val RAGGIO = "raggio"
    const val INCONTRO = "incontro"
    const val ACQUA = "acqua"
    const val VEDERE = "vedere"
    const val ZTL = "ztl"
    const val VOLO = "volo"
    const val SETTIMANA = "settimana"
    const val MESE = "mese"

    val TUTTI = listOf(STATO, RETE, MAPPA, TIMBRA, INQUADRA, ACQUA, RAGGIO, VEDERE, SETTIMANA, INCONTRO, ZTL, VOLO, MESE)

    /** Quelli che si vedono finche' non si sceglie. */
    val IN_VISTA = setOf(STATO, RETE, MAPPA, TIMBRA)

    fun titolo(codice: String): String = when (codice) {
        STATO -> TestiStatoMetro.TITOLO
        RETE -> TestiMappaRete.TITOLO
        MAPPA -> TestiMezziVicini.BREVE
        INQUADRA -> TestiInquadra.TITOLO
        TIMBRA -> TestiBiglietto.TIMBRATO
        RAGGIO -> TestiRaggio.TITOLO
        INCONTRO -> TestiIncontro.TITOLO
        ACQUA -> TestiPunti.TITOLO
        VEDERE -> TestiDaVedere.TITOLO
        ZTL -> TestiZtl.TITOLO
        VOLO -> TestiVolo.TITOLO
        SETTIMANA -> TestiSettimana.TITOLO
        MESE -> TestiDiario.TITOLO
        else -> codice
    }

    /** Come si chiama sul pulsante, dove c'e' poco posto. */
    fun breve(codice: String): String = when (codice) {
        STATO -> TestiStatoMetro.BREVE
        ZTL -> "ZTL"
        else -> titolo(codice)
    }

    /** I pulsanti da mostrare in Home, in ordine. [assenti]: quelli che adesso non servono (il biglietto con l'abbonamento, "Il tuo mese" spento). */
    fun inHome(s: SceltaPulsanti, assenti: Set<String>): List<String> = s.ordine.filter { it !in s.nascosti && it !in assenti }

    /** Quelli dietro "Altro". */
    fun inAltro(s: SceltaPulsanti, assenti: Set<String>): List<String> = s.ordine.filter { it in s.nascosti && it !in assenti }

    /** L'elenco per le Impostazioni: prima quelli in Home, poi gli altri. */
    fun voci(s: SceltaPulsanti): List<VocePulsante> {
        val sopra = s.ordine.filter { it !in s.nascosti }
        return sopra.mapIndexed { i, c -> VocePulsante(c, titolo(c), true, i == 0, i == sopra.lastIndex) } +
            s.ordine.filter { it in s.nascosti }.map { VocePulsante(it, titolo(it), inHome = false, primo = true, ultimo = true) }
    }

    /** In Home (in fondo agli altri) o in "Altro". */
    fun mostra(s: SceltaPulsanti, codice: String, si: Boolean): SceltaPulsanti {
        val nascosti = if (si) s.nascosti - codice else s.nascosti + codice
        if (!si) return s.copy(nascosti = nascosti)
        val visibili = s.ordine.filter { it !in s.nascosti }
        return SceltaPulsanti(visibili + codice + s.ordine.filter { it != codice && it !in visibili }, nascosti)
    }

    /** Un posto prima ([su]) o dopo, tra quelli in Home. */
    fun sposta(s: SceltaPulsanti, codice: String, su: Boolean): SceltaPulsanti {
        val visibili = s.ordine.filter { it !in s.nascosti }.toMutableList()
        val da = visibili.indexOf(codice)
        val a = if (su) da - 1 else da + 1
        if (da < 0 || a !in visibili.indices) return s
        visibili.removeAt(da)
        visibili.add(a, codice)
        return s.copy(ordine = visibili + s.ordine.filter { it in s.nascosti })
    }

    /** L'ordine scelto trascinando (iPhone): [codici] sono quelli in Home, come li si e' messi. */
    fun conOrdine(s: SceltaPulsanti, codici: List<String>): SceltaPulsanti {
        val buoni = codici.filter { it in s.ordine && it !in s.nascosti }.distinct()
        return s.copy(ordine = buoni + s.ordine.filter { it !in buoni })
    }
}

object CodificaPulsanti {
    fun scrivi(s: SceltaPulsanti): String = ScriviJson.testo(mapOf("ordine" to s.ordine, "nascosti" to s.nascosti.sorted()))

    /** I pulsanti arrivati con una versione nuova stanno in "Altro" (o in Home, se di partenza ci sono); quelli tolti spariscono. */
    fun leggi(json: String?): SceltaPulsanti {
        if (json.isNullOrBlank()) return SceltaPulsanti()
        return runCatching {
            val o = Json.leggi(json).comeOggetto()
            val ordine = (o["ordine"] as? List<*>).orEmpty().filterIsInstance<String>().filter { it in TastiHome.TUTTI }.distinct()
            if (ordine.isEmpty()) return SceltaPulsanti()
            val nascosti = (o["nascosti"] as? List<*>).orEmpty().filterIsInstance<String>().toSet()
            val nuovi = TastiHome.TUTTI.filter { it !in ordine }
            SceltaPulsanti(ordine + nuovi, nascosti.filterTo(HashSet()) { it in ordine } + nuovi.filter { it !in TastiHome.IN_VISTA })
        }.getOrDefault(SceltaPulsanti())
    }
}

object TestiPulsantiHome {
    val TITOLO: String get() = tx("Pulsanti della Home")
    val ALTRO: String get() = tx("Altro")
    val SCEGLI: String get() = tx("Scegli i pulsanti")
    val SPIEGAZIONE: String get() = tx("Quelli che scegli stanno in cima alla Home, nell'ordine che vuoi. Gli altri li trovi in «Altro».")
    val DI_PARTENZA: String get() = tx("Rimetti come all'inizio")
    fun prima(nome: String): String = tx("Sposta {0} prima", nome)
    fun dopo(nome: String): String = tx("Sposta {0} dopo", nome)
}
