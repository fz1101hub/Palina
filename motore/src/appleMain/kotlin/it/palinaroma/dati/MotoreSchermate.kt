package it.palinaroma.dati


/*
 * Il motore visto dalle schermate SwiftUI (iPhone, poi Apple Watch). Ogni
 * schermata ha il suo oggetto: le funzioni sospese si chiamano dal thread
 * principale e lavorano li' (le letture e la rete vanno da sole sui loro
 * thread); le altre ricalcolano subito con i dati gia' letti.
 */

/** Da chiamare una volta all'avvio dell'app per iPhone (o Apple Watch): rete e nome dell'app. */
fun preparaMotore(agenteUtente: String) {
    Collegamento.http = HttpApple
    Collegamento.sistema = Sistema.IOS
    Collegamento.agenteUtente = agenteUtente
}
