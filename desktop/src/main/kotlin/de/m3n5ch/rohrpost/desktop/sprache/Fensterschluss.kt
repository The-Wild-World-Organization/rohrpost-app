package de.m3n5ch.rohrpost.desktop.sprache

import java.util.concurrent.CopyOnWriteArrayList

/**
 * Das Fenster wurde geschlossen, Rohrpost läuft im Infobereich weiter: Wer gerade zuhört, macht das Mikrofon zu. Direkter
 * Ruf statt Zustand in der Oberfläche, denn ein unsichtbares Fenster zeichnet nicht mehr und merkte es womöglich nie.
 */
internal object Fensterschluss {
    private val hoerer = CopyOnWriteArrayList<() -> Unit>()

    /** Meldet [wenn] an, die Rückgabe meldet es wieder ab. */
    fun hoeren(wenn: () -> Unit): () -> Unit {
        // Eigenes Objekt je Anmeldung, damit das Abmelden genau diese trifft.
        val eintrag = { wenn() }
        hoerer += eintrag
        return { hoerer -= eintrag }
    }

    fun geschlossen() = hoerer.forEach { it() }
}
