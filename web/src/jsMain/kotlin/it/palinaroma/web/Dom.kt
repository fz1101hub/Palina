package it.palinaroma.web

import kotlinx.browser.document
import org.w3c.dom.Element
import org.w3c.dom.HTMLElement
import org.w3c.dom.HTMLSelectElement

/*
 * Due attrezzi per scrivere il DOM in Kotlin: el("div", "classe") { ... } crea
 * un elemento e ci mette dentro i figli, come una schermata Compose o SwiftUI.
 */

fun el(tag: String, classe: String? = null, testo: String? = null, figli: HTMLElement.() -> Unit = {}): HTMLElement {
    val e = document.createElement(tag) as HTMLElement
    if (classe != null) e.className = classe
    if (testo != null) e.textContent = testo
    e.figli()
    return e
}

/** Crea un elemento e lo aggiunge a questo. */
fun HTMLElement.dentro(tag: String, classe: String? = null, testo: String? = null, figli: HTMLElement.() -> Unit = {}): HTMLElement {
    val e = el(tag, classe, testo, figli)
    appendChild(e)
    return e
}

/** Toglie tutti i figli e mette quelli nuovi (una schermata ridisegnata). */
fun HTMLElement.sostituisci(vararg figli: HTMLElement) {
    while (firstChild != null) removeChild(firstChild!!)
    figli.forEach { appendChild(it) }
}

/**
 * Come [sostituisci], ma solo se cambia qualcosa: ridisegnando ogni 5 secondi gli
 * stessi contenuti, chi usa il lettore dello schermo o la tastiera perderebbe il punto.
 */
fun HTMLElement.aggiorna(vararg figli: HTMLElement) {
    val prova = el("div")
    figli.forEach { prova.appendChild(it) }
    // "aggiornato 20 s fa" cambia sempre: si riscrive sul posto, senza rifare la schermata
    val vivi = querySelectorAll("[data-vivo]")
    val nuovi = prova.querySelectorAll("[data-vivo]")
    if (vivi.length == nuovi.length) {
        for (i in 0 until vivi.length) {
            val testo = nuovi.item(i)?.textContent
            if (vivi.item(i)?.textContent != testo) vivi.item(i)?.textContent = testo
        }
    }
    if (prova.innerHTML == innerHTML) return
    // con la tastiera si resta sullo stesso collegamento o pulsante anche se la schermata si rifa'
    val attivo = document.activeElement?.takeIf { it != this && contains(it) }
    val quale = attivo?.let { impronta(it) }
    sostituisci(*figli)
    if (quale == null) return
    val candidati = querySelectorAll("a[href], button, input, select")
    for (i in 0 until candidati.length) {
        val c = candidati.item(i) as? HTMLElement ?: continue
        if (impronta(c) == quale) {
            c.asDynamic().focus(js("({ preventScroll: true })"))
            return
        }
    }
}

/** Per ritrovare un elemento dopo aver ridisegnato: dove porta, come si chiama o il suo testo. */
private fun impronta(e: Element): String =
    e.tagName + "|" + (e.getAttribute("href") ?: e.getAttribute("aria-label") ?: e.getAttribute("type")?.takeIf { it == "checkbox" } ?: e.textContent.orEmpty())

/**
 * Un menu a scelta. Con il menu chiuso le frecce della tastiera cambiano subito il valore: per
 * non agire a ogni freccia, con la tastiera si aspetta Invio o l'uscita dal campo.
 */
fun HTMLSelectElement.allaScelta(azione: () -> Unit) {
    var daTastiera = false
    var cambiata = false
    fun applica() {
        if (!cambiata) return
        cambiata = false
        azione()
    }
    addEventListener("keydown", { e ->
        if (e.asDynamic().key == "Enter") {
            if (cambiata) {
                e.preventDefault()
                applica()
            }
        } else {
            // Spazio, F4 e Alt+freccia aprono il menu: la scelta si conferma li'
            val tasto = e.asDynamic().key as? String
            daTastiera = !(tasto == " " || tasto == "F4" || e.asDynamic().altKey == true)
        }
    })
    addEventListener("pointerdown", { daTastiera = false })
    addEventListener("change", {
        cambiata = true
        if (!daTastiera) applica()
    })
    addEventListener("blur", { applica() })
}

fun HTMLElement.alClic(azione: () -> Unit) {
    addEventListener("click", { e ->
        e.preventDefault()
        e.stopPropagation()
        azione()
    })
}

fun HTMLElement.etichetta(testo: String) {
    setAttribute("aria-label", testo)
    setAttribute("title", testo)
}

/** Il colore ARGB del motore come colore CSS. */
fun coloreCss(argb: Long): String = "#" + (argb and 0xFFFFFFL).toString(16).padStart(6, '0')

/** Un collegamento interno (#/fermata/70078). */
fun indirizzoFermata(id: String): String = "#/fermata/" + encodeURIComponent(id)

external fun encodeURIComponent(testo: String): String
external fun decodeURIComponent(testo: String): String
