package de.m3n5ch.rohrpost

import de.m3n5ch.rohrpost.kern.Nachrichtenkennung
import java.util.concurrent.ConcurrentHashMap

/**
 * Welche Nachricht hinter dem Schlüssel einer Blase steht. Den Schlüssel einer Blase gibt es nur über [merken]: So ist
 * jede angezeigte Nachricht auffindbar, gleich welcher Art. Was mit ihr gehen darf, prüft der Kern.
 * Gemerkt wird auf dem Faden der Zentrale, gelesen auch von der Oberfläche.
 */
class Blasenziele {
    private val ziele = ConcurrentHashMap<String, Pair<String, Nachrichtenkennung>>()

    fun merken(konto: String, kennung: Nachrichtenkennung): String {
        val schluessel = kennung.toString()
        ziele[schluessel] = konto to kennung
        return schluessel
    }

    operator fun get(schluessel: String): Pair<String, Nachrichtenkennung>? = ziele[schluessel]
}
