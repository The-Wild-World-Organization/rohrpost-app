package de.m3n5ch.rohrpost

/**
 * Welche Links die exportierte Activity annimmt. Der Intent-Filter im Manifest begrenzt nur, was Android zur Auswahl
 * anbietet, ein ausdrücklicher Aufruf der Activity käme sonst mit jeder Adresse durch. Hier steht darum die Prüfung:
 * `rohrpost:…` oder https vom eigenen Linkrechner (App Link).
 */
object Linkregeln {
    fun eigener(schema: String?, rechner: String?, linkRechner: String): Boolean = when (schema) {
        "rohrpost" -> true
        "https" -> rechner != null && rechner.equals(linkRechner, ignoreCase = true)
        else -> false
    }
}
