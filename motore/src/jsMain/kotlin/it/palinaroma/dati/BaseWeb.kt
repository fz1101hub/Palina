package it.palinaroma.dati

import kotlinx.coroutines.await
import org.khronos.webgl.Uint8Array
import kotlin.js.Promise

/*
 * L'orario nel browser: lo stesso file SQLite delle app, aperto in memoria con
 * sql.js (SQLite compilato in WebAssembly, caricato dalla pagina con
 * sql-wasm.js).
 */

/** initSqlJs di sql.js (la funzione globale di sql-wasm.js). */
external fun initSqlJs(config: dynamic): Promise<dynamic>

/** Una riga letta da sql.js: numeri, testo o null, come li legge Android (getString, getInt, getDouble). */
private class RigaWeb(private val valori: Array<dynamic>) : Riga {
    override fun testo(colonna: Int): String {
        val v: dynamic = valori[colonna]
        return if (v == null) "" else v.toString() as String
    }

    private fun numero(colonna: Int): Double {
        val v: dynamic = valori[colonna]
        return when {
            v == null -> 0.0
            jsTypeOf(v) == "number" -> v.unsafeCast<Double>()
            else -> (v.toString() as String).trim().toDoubleOrNull() ?: 0.0
        }
    }

    override fun intero(colonna: Int): Int = numero(colonna).toInt()
    override fun decimale(colonna: Int): Double = numero(colonna)
}

class BaseWeb(private val db: dynamic) : BaseDati {
    override fun <T> elenco(sql: String, argomenti: List<String>, leggi: (Riga) -> T): List<T> {
        val istruzione = db.prepare(sql)
        try {
            if (argomenti.isNotEmpty()) istruzione.bind(argomenti.toTypedArray())
            val righe = ArrayList<T>()
            while (istruzione.step() as Boolean) {
                righe += leggi(RigaWeb(istruzione.get().unsafeCast<Array<dynamic>>()))
            }
            return righe
        } finally {
            istruzione.free()
        }
    }

    override fun chiudi() {
        db.close()
    }
}

/** Il modulo di sql.js, caricato una volta (il file .wasm sta accanto alla pagina). */
private var sqlJs: dynamic = null

/** Apre un file SQLite gia' scaricato (i byte del file) con sql.js. */
suspend fun apriBaseWeb(dati: Uint8Array): BaseWeb {
    if (sqlJs == null) {
        val config: dynamic = js("({})")
        config.locateFile = { file: String -> file }
        sqlJs = initSqlJs(config).await()
    }
    val costruttore = sqlJs.Database
    return BaseWeb(js("new costruttore(dati)"))
}

/** L'orario dei due file (Roma e le altre reti), aperto per il web. */
suspend fun apriOrarioWeb(roma: Uint8Array, reti: Uint8Array?): Orario =
    Orario(apriBaseWeb(roma), reti?.let { apriBaseWeb(it) })
