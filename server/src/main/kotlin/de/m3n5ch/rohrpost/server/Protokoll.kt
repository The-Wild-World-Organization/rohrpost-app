package de.m3n5ch.rohrpost.server

import java.time.Instant

/**
 * Protokoll des Servers auf der Standardfehlerausgabe (der Dienst schreibt sie ins Journal). Nur feste Texte:
 * keine Inhalte, keine Kennungen, keine Namen, keine Tokens, keine Meldungen von Ausnahmen, denn auch darin
 * kann etwas davon stehen (AGENTS.md, Regel 4). Von einer Ausnahme steht nur die Klasse da.
 */
object Protokoll {
    fun info(text: String) = schreiben("INFO", text)

    fun fehler(text: String, ursache: Throwable? = null) =
        schreiben("FEHLER", if (ursache == null) text else "$text (${ursache.javaClass.simpleName})")

    private fun schreiben(stufe: String, text: String) {
        System.err.println("${Instant.now()} $stufe $text")
    }
}
