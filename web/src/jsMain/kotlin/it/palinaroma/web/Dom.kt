package it.palinaroma.web

import kotlinx.browser.document
import org.w3c.dom.HTMLElement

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
