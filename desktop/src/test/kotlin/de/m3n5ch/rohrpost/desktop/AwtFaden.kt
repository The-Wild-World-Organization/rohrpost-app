package de.m3n5ch.rohrpost.desktop

import javax.swing.SwingUtilities

/**
 * Führt [block] auf dem AWT-Faden aus, dort, wo im Programm die Oberfläche läuft. Alles, was eine Szene anfasst, gehört
 * hierher: Compose meldet Lagen verzögert über diesen Faden (`RectManager`). Zeichnet gleichzeitig der Testfaden, arbeiten
 * zwei an derselben Liste, und unter Last scheitert das Zeichnen mit „Inserted child … parent … not found“.
 */
internal fun <T> aufDemAwtFaden(block: () -> T): T {
    if (SwingUtilities.isEventDispatchThread()) return block()
    var ergebnis: Result<T>? = null
    SwingUtilities.invokeAndWait { ergebnis = runCatching(block) }
    return ergebnis!!.getOrThrow()
}
