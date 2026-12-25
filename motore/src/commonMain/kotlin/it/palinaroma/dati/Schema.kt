package it.palinaroma.dati

/**
 * Le tabelle del database dell'orario. Le usano sia il telefono quando scarica
 * l'orario ([ScrittoreDb]) sia la compilazione su GitHub, che prepara l'orario
 * da includere nell'APK.
 */
val SCHEMA_ORARIO = listOf(
    "CREATE TABLE linee(id TEXT PRIMARY KEY, nome TEXT, descrizione TEXT, tipo INTEGER, colore TEXT, colore_testo TEXT)",
    "CREATE TABLE fermate(id TEXT PRIMARY KEY, codice TEXT, nome TEXT, nome_norm TEXT, lat REAL, lon REAL)",
    "CREATE TABLE corse(id TEXT PRIMARY KEY, linea TEXT, direzione INTEGER, capolinea TEXT) WITHOUT ROWID",
    "CREATE TABLE percorsi(linea TEXT, direzione INTEGER, capolinea TEXT, forma TEXT, PRIMARY KEY(linea, direzione))",
    "CREATE TABLE percorso_fermate(linea TEXT, direzione INTEGER, posizione INTEGER, fermata TEXT, " +
        "PRIMARY KEY(linea, direzione, posizione))",
    "CREATE TABLE fermata_linee(fermata TEXT, linea TEXT, direzione INTEGER, capolinea TEXT, " +
        "PRIMARY KEY(fermata, linea, direzione))",
    "CREATE TABLE forme(id TEXT PRIMARY KEY, punti TEXT)",
    "CREATE TABLE info(chiave TEXT PRIMARY KEY, valore TEXT)",
    // le partenze programmate, per i tragitti senza rete (vedi TragittiLocali.kt): ogni sequenza
    // di fermate di una linea con i suoi tempi, e per ogni giorno di servizio i minuti dal capolinea
    "CREATE TABLE schemi(id INTEGER PRIMARY KEY, linea TEXT, direzione INTEGER, capolinea TEXT, " +
        "fermate TEXT, secondi TEXT, durate TEXT)",
    "CREATE TABLE partenze(schema INTEGER, servizio INTEGER, minuti TEXT, PRIMARY KEY(schema, servizio)) WITHOUT ROWID",
    "CREATE TABLE servizi(giorno TEXT, servizio INTEGER, PRIMARY KEY(giorno, servizio)) WITHOUT ROWID",
)

/** Indici creati dopo aver inserito tutti i dati. */
val INDICI_ORARIO = listOf(
    "CREATE INDEX fermate_lat ON fermate(lat)",
    "CREATE INDEX fermate_codice ON fermate(codice)",
)

/** Valore della chiave "origine" in info per l'orario incluso nell'APK. */
const val ORIGINE_INCLUSA = "app"
