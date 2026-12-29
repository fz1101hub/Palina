package it.palinaroma.dati

import kotlinx.coroutines.withContext

/*
 * I tragitti senza rete: quando Transitous non risponde (niente internet, in
 * metropolitana, o il servizio e' fermo) Palina li calcola da sola con l'orario
 * programmato che ha nel telefono: metro, bus, tram, Metromare, Roma Nord e
 * Roma-Viterbo, con le strade a piedi stimate in linea d'aria. Niente tempo reale,
 * ne' treni di Trenitalia: e' un percorso di riserva, e la schermata lo dice.
 *
 * Il calcolo va a giri (algoritmo RAPTOR): al primo si vede dove si arriva con un
 * mezzo solo, al secondo con un cambio, e cosi' via. Resta, per ogni numero di cambi,
 * il modo di arrivare prima.
 */

/** Un pezzo con un mezzo: lo schema, quale corsa, dove si sale e dove si scende. */
private class Corsa(val schema: SchemaLinea, val partenza: Int, val sale: Int, val scende: Int) {
    val inizio: Int get() = schema.passaggio(partenza, sale)
    val fine: Int get() = schema.passaggio(partenza, scende)
}

/** Un percorso trovato: i mezzi in ordine, con i secondi a piedi all'inizio e alla fine. */
private class Percorso1(val corse: List<Corsa>, val metriPrima: Double, val metriDopo: Double) {
    val parte: Int get() = corse.first().inizio - secondiAPiedi(metriPrima) - attesa(corse.first().schema)
    val arriva: Int get() = corse.last().fine + secondiAPiedi(metriDopo)
}

/** Quanto prima bisogna essere alla fermata: in metropolitana ci sono le scale e i tornelli. */
private fun attesa(s: SchemaLinea): Int = when (s.modo) {
    "SUBWAY" -> 150
    "REGIONAL_RAIL" -> 180
    else -> 60
}

/** Fin dove si cammina per la prima fermata e dall'ultima. */
private const val METRI_ALLA_FERMATA = 900.0
private const val METRI_ALLA_FERMATA_LONTANA = 2_000.0
private const val GIRI = 4
private const val MAI = Int.MAX_VALUE / 2

/** Un giro del calcolo: come si e' arrivati a ogni fermata. */
private class Giro(n: Int) {
    /** Da quando si puo' salire su un altro mezzo a questa fermata: scesi qui, o arrivati a piedi da un'altra. */
    val quando = IntArray(n) { MAI }

    /** Quando ci si arriva con un mezzo: resta anche se a piedi da un'altra fermata si fa prima. */
    val colMezzo = IntArray(n) { MAI }

    /** Il mezzo di [colMezzo]: lo schema, la partenza della corsa, dove si e' saliti e scesi. */
    val schema = IntArray(n) { -1 }
    val partenza = IntArray(n)
    val sale = IntArray(n)
    val scende = IntArray(n)

    /** Per [quando]: a piedi da questa fermata, dove si era scesi nello stesso giro (-1: scesi qui). */
    val daFermata = IntArray(n) { -1 }
}

/**
 * La ricerca in una [rete], senza le linee e le fermate [evitate] e, con [senzaNotturni], senza i
 * bus della notte. [agio]: secondi in piu' a ogni cambio, quando perdere la coincidenza costa caro.
 */
class CercaLocale(private val rete: ReteOraria, evitate: List<LineaEvitata> = emptyList(), senzaNotturni: Boolean = false, private val agio: Int = 0) {
    private val n = rete.fermate.size

    private val vietati = BooleanArray(rete.schemi.size).also { v ->
        val linee = evitate.filter { !it.eFermata }
        if (linee.isNotEmpty() || senzaNotturni) for ((i, s) in rete.schemi.withIndex()) {
            v[i] = linee.any { stessaLinea(s.linea, it) } || (senzaNotturni && eNotturno(s.modo, s.linea.nome))
        }
    }

    /** Per ogni famiglia di mezzi, le fermate dove non si puo' salire ne' scendere. */
    private val chiuse: Map<String, Set<Int>> = evitate.filter { it.eFermata }.groupBy { famigliaMezzo(it.modo) }.mapValues { (_, elenco) ->
        elenco.flatMap { f ->
            val p = f.fermata!!
            rete.vicinoA(p.lat, p.lon, 450.0).map { it.first }.filter { i ->
                val x = rete.fermate[i]
                eFermataEvitata(Tappa(x.nome, x.lat, x.lon, null, null, null, null, null), f.modo, f)
            }
        }.toSet()
    }

    private val chiusePerSchema = arrayOfNulls<Set<Int>>(rete.schemi.size).also { v ->
        if (chiuse.isNotEmpty()) for ((i, s) in rete.schemi.withIndex()) v[i] = chiuse[famigliaMezzo(s.modo)]
    }

    private fun fermateIntorno(p: Punto): List<Pair<Int, Double>> =
        rete.vicinoA(p.lat, p.lon, METRI_ALLA_FERMATA).ifEmpty { rete.vicinoA(p.lat, p.lon, METRI_ALLA_FERMATA_LONTANA).take(6) }

    /**
     * I modi di arrivare da [da] ad [a] partendo non prima di [dopo] (secondi del giorno) e arrivando
     * prima di [nonOltre]: uno per numero di cambi, se conviene.
     */
    private fun cerca(da: List<Pair<Int, Double>>, a: List<Pair<Int, Double>>, dopo: Int, nonOltre: Int = MAI, tempi: IntArray? = null): List<Percorso1> {
        val giri = ArrayList<Giro>()
        // da quando si puo' ripartire da una fermata, e quando ci si scende da un mezzo: sono due cose,
        // perche' scendendo si puo' ancora camminare fino a un'altra fermata, arrivando a piedi no
        val migliore = IntArray(n) { MAI }
        val scesi = IntArray(n) { MAI }
        val inizio = Giro(n)
        var segnate = HashSet<Int>()
        for ((f, m) in da) {
            val t = dopo + secondiAPiedi(m)
            inizio.quando[f] = t
            migliore[f] = t
            segnate.add(f)
        }
        giri.add(inizio)
        val versoArrivo = HashMap<Int, Int>()
        for ((f, m) in a) versoArrivo[f] = secondiAPiedi(m)
        var entro = nonOltre
        val trovati = ArrayList<Percorso1>()

        for (giro in 1..GIRI) {
            val prima = giri.last()
            val ora = Giro(n)
            // le linee che passano dalle fermate raggiunte, dalla prima fermata utile
            val linee = HashMap<Int, Int>()
            for (f in segnate) {
                for (p in rete.passanoDa[f]) {
                    val s = p / ReteOraria.PASSO
                    if (vietati[s]) continue
                    val i = p % ReteOraria.PASSO
                    if (i < (linee[s] ?: MAI)) linee[s] = i
                }
            }
            val raggiunte = HashSet<Int>()
            val pronte = HashSet<Int>()
            for ((numero, da1) in linee) {
                val s = rete.schemi[numero]
                val chiuseQui = chiusePerSchema[numero]
                val margine = attesa(s) + if (giro > 1) agio else 0
                var corsa = -1
                var salita = 0
                for (i in da1 until s.fermate.size) {
                    val f = s.fermate[i]
                    val chiusa = chiuseQui != null && f in chiuseQui
                    if (corsa >= 0 && !chiusa) {
                        val t = s.passaggio(s.partenze[corsa], i)
                        if (t < scesi[f] && t < entro) {
                            scesi[f] = t
                            ora.colMezzo[f] = t
                            ora.schema[f] = numero
                            ora.partenza[f] = s.partenze[corsa]
                            ora.sale[f] = salita
                            ora.scende[f] = i
                            raggiunte.add(f)
                            if (t < migliore[f]) {
                                migliore[f] = t
                                ora.quando[f] = t
                                pronte.add(f)
                            }
                        }
                    }
                    if (chiusa || i == s.fermate.size - 1) continue
                    val pronto = prima.quando[f]
                    if (pronto >= MAI) continue
                    // restando a bordo (dalla fermata prima) non serve il margine
                    if (corsa >= 0 && s.passaggio(s.partenze[corsa], i) <= pronto + margine) continue
                    val k = s.primaCorsa(i, pronto + margine)
                    if (k >= 0 && (corsa < 0 || s.partenze[k] < s.partenze[corsa])) {
                        corsa = k
                        salita = i
                    }
                }
            }
            // l'arrivo, e i cambi a piedi
            var meglio = -1
            for ((f, passi) in versoArrivo) {
                if (f !in raggiunte) continue
                if (ora.colMezzo[f] + passi < entro) {
                    entro = ora.colMezzo[f] + passi
                    meglio = f
                }
            }
            for (f in raggiunte) {
                val vicine = rete.cambi(f)
                for (j in vicine.fermate.indices) {
                    val g = vicine.fermate[j]
                    // un cambio parte da dove si e' scesi, non da un'altra camminata
                    val t = ora.colMezzo[f] + vicine.secondi[j]
                    if (t < migliore[g] && t < entro) {
                        ora.quando[g] = t
                        ora.daFermata[g] = f
                        migliore[g] = t
                        pronte.add(g)
                    }
                }
            }
            giri.add(ora)
            if (meglio >= 0) ricostruisci(giri, giro, meglio, da, a)?.let { trovati.add(it) }
            segnate = pronte
            if (segnate.isEmpty()) break
        }
        tempi?.let { migliore.copyInto(it) }
        return trovati
    }

    /** Quando si arriva a ogni fermata della rete (secondi del giorno), partendo da [da] a [istante]: MAI dove non si arriva. */
    fun arriviOvunque(da: Punto, istante: Long): IntArray {
        val tempi = IntArray(n) { MAI }
        cerca(fermateIntorno(da), emptyList(), rete.secondi(istante), tempi = tempi)
        return tempi
    }

    /** Dal giro [giro], i mezzi presi per arrivare a [fermata]. */
    private fun ricostruisci(giri: List<Giro>, giro: Int, fermata: Int, da: List<Pair<Int, Double>>, a: List<Pair<Int, Double>>): Percorso1? {
        val corse = ArrayList<Corsa>()
        var f = fermata
        for (k in giro downTo 1) {
            val g = giri[k]
            // all'arrivo si scende dal mezzo; prima di un altro mezzo si puo' essere arrivati a piedi
            if (k < giro && g.daFermata[f] >= 0) f = g.daFermata[f]
            if (g.schema[f] < 0) return null
            val s = rete.schemi[g.schema[f]]
            corse.add(Corsa(s, g.partenza[f], g.sale[f], g.scende[f]))
            f = s.fermate[g.sale[f]]
        }
        val metriPrima = da.firstOrNull { it.first == f }?.second ?: return null
        val metriDopo = a.firstOrNull { it.first == fermata }?.second ?: return null
        return stringi(Percorso1(corse.asReversed().toList(), metriPrima, metriDopo))
    }

    private fun metriCambio(da: Corsa, a: Corsa): Double {
        val x = rete.fermate[da.schema.fermate[da.scende]]
        val y = rete.fermate[a.schema.fermate[a.sale]]
        return if (x === y) 0.0 else metriVicini(x.lat, x.lon, y.lat, y.lon)
    }

    /** Senza attese inutili: ogni mezzo prima dell'ultimo e' il piu' tardi che fa prendere quello dopo. */
    private fun stringi(p: Percorso1): Percorso1 {
        val corse = p.corse.toMutableList()
        for (i in corse.size - 2 downTo 0) {
            val dopo = corse[i + 1]
            val c = corse[i]
            val entro = dopo.inizio - attesa(dopo.schema) - agio - secondiAPiedi(metriCambio(c, dopo))
            val k = c.schema.ultimaCorsa(c.scende, entro)
            if (k >= 0 && c.schema.partenze[k] > c.partenza) corse[i] = Corsa(c.schema, c.schema.partenze[k], c.sale, c.scende)
        }
        return Percorso1(corse, p.metriPrima, p.metriDopo)
    }

    /** I percorsi da [da] ad [a] partendo da [dopo] in poi (secondi del giorno), senza quelli che non convengono. */
    private fun partendo(da: Punto, a: Punto, dopo: Int, quanti: Int): List<Percorso1> {
        val partenze = fermateIntorno(da)
        val arrivi = fermateIntorno(a)
        if (partenze.isEmpty() || arrivi.isEmpty()) return emptyList()
        val tutti = ArrayList<Percorso1>()
        var t = dopo
        repeat(quanti + 2) {
            val trovati = cerca(partenze, arrivi, t)
            // da qui in poi non parte piu' niente: rifare la stessa ricerca non serve
            if (trovati.isEmpty()) return convenienti(tutti).take(quanti)
            tutti.addAll(trovati)
            t = maxOf(t, trovati.minOf { it.parte }) + 60
            if (convenienti(tutti).size >= quanti) return convenienti(tutti).take(quanti)
        }
        return convenienti(tutti).take(quanti)
    }

    /** Quelli che arrivano entro [entro]: gli ultimi [quanti]. */
    private fun arrivando(da: Punto, a: Punto, entro: Int, quanti: Int): List<Percorso1> {
        val partenze = fermateIntorno(da)
        val arrivi = fermateIntorno(a)
        if (partenze.isEmpty() || arrivi.isEmpty()) return emptyList()
        val tutti = ArrayList<Percorso1>()
        fun inTempo(t: Int): Boolean {
            val trovati = cerca(partenze, arrivi, t, entro + 1)
            tutti.addAll(trovati)
            return trovati.isNotEmpty()
        }
        // piu' tardi si parte e piu' tardi si arriva: l'ultimo momento buono si trova dimezzando
        var basso = entro - ORE_INDIETRO * 3600
        var alto = entro
        if (!inTempo(basso)) return emptyList()
        while (alto - basso > 45) {
            val meta = (basso + alto) / 2
            if (inTempo(meta)) basso = meta else alto = meta
        }
        // poi quelli prima, un po' alla volta
        for (passo in 1..10) {
            if (convenienti(tutti).size >= quanti) break
            inTempo(basso - passo * 8 * 60)
        }
        return convenienti(tutti).takeLast(quanti)
    }

    /** Senza doppioni e senza chi parte prima, arriva dopo e cambia di piu' di un altro. */
    private fun convenienti(tutti: List<Percorso1>): List<Percorso1> {
        val unici = tutti.distinctBy { p -> p.corse.joinToString("|") { "${it.schema.linea.id}@${it.inizio}" } }
        return unici.filter { p ->
            unici.none { q ->
                q !== p && q.corse.size <= p.corse.size && q.parte >= p.parte && q.arriva <= p.arriva + 60 &&
                    (q.parte > p.parte || q.arriva < p.arriva || q.corse.size < p.corse.size)
            } &&
                // un cambio in piu' deve far guadagnare qualcosa
                unici.none { q -> q.corse.size < p.corse.size && q.parte >= p.parte - 120 && q.arriva <= p.arriva + 180 }
        }.sortedBy { it.parte }
    }

    /** I tragitti pronti da mostrare. [istante] in millisecondi; [arrivaEntro]: e' l'arrivo. */
    fun tragitti(da: Luogo, a: Luogo, istante: Long, arrivaEntro: Boolean, quanti: Int = 5, forma: (SchemaLinea) -> List<Punto> = { emptyList() }): List<Tragitto> {
        val t = rete.secondi(istante)
        val p = Punto(da.lat, da.lon)
        val q = Punto(a.lat, a.lon)
        val percorsi = if (arrivaEntro) arrivando(p, q, t, quanti) else partendo(p, q, t, quanti)
        return percorsi.map { inTragitto(it, da, a, forma) }
    }

    /**
     * L'ultimo modo di arrivare a [a] partendo da [da] tra [dopo] e [fino] in non piu' di
     * [durata] secondi (per l'ultimo mezzo per casa: senza aspettare un'ora a meta' strada).
     */
    fun ultimo(da: Luogo, a: Luogo, dopo: Long, fino: Long, durata: Int, forma: (SchemaLinea) -> List<Punto> = { emptyList() }): Tragitto? {
        val partenze = fermateIntorno(Punto(da.lat, da.lon))
        val arrivi = fermateIntorno(Punto(a.lat, a.lon))
        if (partenze.isEmpty() || arrivi.isEmpty()) return null
        val inizio = rete.secondi(dopo)
        val fine = rete.secondi(fino)
        fun buono(t: Int): Percorso1? =
            cerca(partenze, arrivi, t, t + PASSO_ULTIMO + durata).filter { it.parte <= fine && it.arriva - it.parte <= durata }.maxByOrNull { it.parte }
        // all'indietro dalla fine: il primo che va bene e' l'ultimo, a meno di qualche minuto
        var t = fine
        var trovato = buono(t)
        while (trovato == null && t > inizio) {
            t = maxOf(inizio, t - PASSO_ULTIMO)
            trovato = buono(t)
        }
        if (trovato == null) return null
        for (dopoDi in 60 until PASSO_ULTIMO step 60) buono(t + dopoDi)?.let { if (it.parte > trovato!!.parte) trovato = it }
        return inTragitto(trovato!!, da, a, forma)
    }

    private fun tappa(f: Fermata, istante: Long): Tappa =
        Tappa(f.nome, f.lat, f.lon, fermataTransitous(f.id), f.codice.takeIf { Rete.di(f.id) == Rete.ROMA }, null, istante, istante)

    private fun tappa(l: Luogo, istante: Long): Tappa = Tappa(l.nome, l.lat, l.lon, null, null, null, istante, istante)

    private fun aPiedi(da: Tappa, a: Tappa, inizio: Long, metri: Double): Tratto {
        val durata = secondiAPiedi(metri)
        return Tratto(
            modo = "WALK", partenza = inizio, arrivo = inizio + durata * 1000L, partenzaPrevista = inizio, arrivoPrevisto = inizio + durata * 1000L,
            tempoReale = false, durata = durata, metri = metriAPiedi(metri), da = da, a = a, linea = "", direzione = "", colore = null, gestore = "",
            intermedie = emptyList(), forma = listOf(Punto(da.lat, da.lon), Punto(a.lat, a.lon)), passi = emptyList(), cancellato = false, avvisi = emptyList(),
        )
    }

    private fun conMezzo(c: Corsa, forma: List<Punto>): Tratto {
        val s = c.schema
        fun t(i: Int) = rete.istante(s.passaggio(c.partenza, i))
        val fermate = (c.sale..c.scende).map { rete.fermate[s.fermate[it]] }
        val rete1 = Rete.di(s.linea.id)
        return Tratto(
            modo = s.modo, partenza = t(c.sale), arrivo = t(c.scende), partenzaPrevista = t(c.sale), arrivoPrevisto = t(c.scende),
            tempoReale = false, durata = ((t(c.scende) - t(c.sale)) / 1000).toInt(), metri = null,
            da = tappa(fermate.first(), t(c.sale)), a = tappa(fermate.last(), t(c.scende)),
            linea = nomeLinea(s.linea.nome, s.linea.descrizione, s.modo), direzione = s.capolinea, colore = leggiColore(s.linea.colore), gestore = "",
            intermedie = (c.sale + 1 until c.scende).map { tappa(rete.fermate[s.fermate[it]], t(it)) },
            forma = pezzoDiForma(forma, fermate.map { Punto(it.lat, it.lon) }), passi = emptyList(), cancellato = false, avvisi = emptyList(),
            lineaId = rete1.datiTransitous + "_" + idOriginale(s.linea.id), direzioneId = s.direzione,
        )
    }

    private fun inTragitto(p: Percorso1, da: Luogo, a: Luogo, forma: (SchemaLinea) -> List<Punto>): Tragitto {
        val tratti = ArrayList<Tratto>()
        val primo = p.corse.first()
        val sali = rete.fermate[primo.schema.fermate[primo.sale]]
        val parte = rete.istante(p.parte)
        if (p.metriPrima >= METRI_DA_DIRE) tratti.add(aPiedi(tappa(da, parte), tappa(sali, parte), parte, p.metriPrima))
        for ((i, c) in p.corse.withIndex()) {
            val tratto = conMezzo(c, forma(c.schema))
            if (i > 0) {
                val prima = p.corse[i - 1]
                val metri = metriCambio(prima, c)
                if (metri >= METRI_DA_DIRE) tratti.add(aPiedi(tratti.last().a, tratto.da, rete.istante(prima.fine), metri))
            }
            tratti.add(tratto)
        }
        val fine = rete.istante(p.corse.last().fine)
        val arriva = rete.istante(p.arriva)
        if (p.metriDopo >= METRI_DA_DIRE) tratti.add(aPiedi(tratti.last().a, tappa(a, arriva), fine, p.metriDopo))
        return Tragitto(parte, arriva, ((arriva - parte) / 1000).toInt(), p.corse.size - 1, tratti)
    }

    companion object {
        /** Sotto questa distanza si e' gia' li'. */
        private const val METRI_DA_DIRE = 25.0

        /** Per "arriva entro": da quante ore prima si comincia a cercare. */
        private const val ORE_INDIETRO = 4

        /** L'ultimo mezzo si cerca di cinque minuti in cinque minuti, poi al minuto. */
        private const val PASSO_ULTIMO = 300
    }
}

/** Il pezzo di tracciato tra la prima e l'ultima delle [fermate]; se non si trova, le fermate unite. */
fun pezzoDiForma(forma: List<Punto>, fermate: List<Punto>): List<Punto> {
    if (forma.size < 2 || fermate.size < 2) return fermate
    fun vicino(p: Punto, da: Int): Pair<Int, Double> {
        var i = da
        var d = Double.MAX_VALUE
        for (k in da until forma.size) {
            val x = metriVicini(p.lat, p.lon, forma[k].lat, forma[k].lon)
            if (x < d) {
                d = x
                i = k
            }
        }
        return i to d
    }
    val (i, di) = vicino(fermate.first(), 0)
    val (j, dj) = vicino(fermate.last(), i)
    if (di > 250 || dj > 250 || j <= i) return fermate
    return forma.subList(i, j + 1).toList()
}

/** Tutto a piedi, se e' una passeggiata ragionevole. */
private fun tuttoAPiedi(da: Luogo, a: Luogo, istante: Long, arrivaEntro: Boolean): Tragitto? {
    val metri = metriVicini(da.lat, da.lon, a.lat, a.lon)
    if (metriAPiedi(metri) > 3_500) return null
    val durata = secondiAPiedi(metri)
    val parte = if (arrivaEntro) istante - durata * 1000L else istante
    val arriva = parte + durata * 1000L
    val x = Tappa(da.nome, da.lat, da.lon, null, null, null, parte, parte)
    val y = Tappa(a.nome, a.lat, a.lon, null, null, null, arriva, arriva)
    val tratto = Tratto(
        "WALK", parte, arriva, parte, arriva, false, durata, metriAPiedi(metri), x, y, "", "", null, "", emptyList(),
        listOf(Punto(da.lat, da.lon), Punto(a.lat, a.lon)), emptyList(), false, emptyList(),
    )
    return Tragitto(parte, arriva, durata, 0, listOf(tratto))
}

/** Il giorno di servizio di un istante: prima delle 3 di notte e' ancora la sera prima. */
internal fun giornoDiServizio(istante: Long) = if (oraDelGiornoARoma(istante) < 3) giornoARoma(istante - 4 * 3600_000L) else giornoARoma(istante)

/** L'orario programmato del giorno di servizio di un istante. Legge il database: fuori dall'interfaccia. */
fun reteDiServizio(orario: Orario, istante: Long): ReteOraria? = runCatching { orario.reteOraria(giornoDiServizio(istante)) }.getOrNull()

/** L'orario ha le partenze programmate (non e' di una versione vecchia dell'app)? */
suspend fun conPartenzeProgrammate(orario: Orario, adessoMs: Long): Boolean = orario.caricaReteOraria(giornoDiServizio(adessoMs)) != null

/** Il tracciato di uno schema dall'orario (quello del percorso tipico della linea nella stessa direzione). */
internal fun formeDellOrario(orario: Orario): (SchemaLinea) -> List<Punto> {
    val lette = HashMap<String, List<Punto>>()
    return { s ->
        lette.getOrPut(s.linea.id + "/" + s.direzione) {
            runCatching { orario.percorsi(s.linea.id).firstOrNull { it.direzione == s.direzione }?.let { orario.forma(it.forma) } }.getOrNull().orEmpty()
        }
    }
}

/** I cursori dei risultati calcolati qui: "orario:" e da quando cercare. */
internal const val CURSORE_LOCALE = "orario:"

/**
 * I tragitti con l'orario del telefono, o null se non ce ne sono (o se questo orario
 * non ha le partenze: e' stato scaricato da una versione vecchia).
 */
suspend fun tragittiSenzaRete(
    orario: Orario,
    partenza: Luogo,
    arrivo: Luogo,
    istante: Long?,
    arrivaEntro: Boolean,
    evitate: List<LineaEvitata>,
): EsitoRicercaTragitti? = withContext(dispatcherDati) {
    val quando = istante ?: adessoMs()
    val rete = orario.caricaReteOraria(giornoDiServizio(quando)) ?: return@withContext null
    val senzaEvitare = CercaLocale(rete)
    val forme = formeDellOrario(orario)
    val trovati = (if (evitate.isEmpty()) senzaEvitare else CercaLocale(rete, evitate)).tragitti(partenza, arrivo, quando, arrivaEntro, forma = forme)
    val piedi = tuttoAPiedi(partenza, arrivo, quando, arrivaEntro)
    if (trovati.isEmpty() && piedi == null) return@withContext null
    val usate = if (evitate.isEmpty()) emptyList() else {
        val come = senzaEvitare.tragitti(partenza, arrivo, quando, arrivaEntro)
        evitate.filter { e -> come.any { usaLineeEvitate(it, listOf(e)) } }
    }
    EsitoRicercaTragitti(
        tragitti = trovati,
        soloAPiedi = piedi,
        cursorePrima = null,
        cursoreDopo = if (arrivaEntro) null else trovati.maxOfOrNull { it.partenza }?.let { CURSORE_LOCALE + (it + 60_000) },
        calcolatoAlle = adessoMs(),
        errore = null,
        evitateUsate = usate,
        nota = notaSenzaRete(),
    )
}

/** Quello che si legge sopra i risultati calcolati nel telefono. */
fun notaSenzaRete(): String =
    tx("Transitous non risponde: questi tragitti li ha calcolati Palina con l'orario nel telefono. Sono orari programmati, senza ritardi, deviazioni e treni di Trenitalia.") +
        if (OpzioniTragitti.senzaGradini) " " + tx("Non si sa se sono senza gradini.") else ""
