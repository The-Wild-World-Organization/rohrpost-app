package de.m3n5ch.rohrpost

/**
 * Wo im offenen Gespräch die Linie „Neue Nachrichten“ steht (Paket „Trennlinien im Chat“): über der ersten
 * Nachricht, die beim Öffnen des Gesprächs oder beim Zurückkommen in die App noch ungelesen war. Nur der Schlüssel
 * der Blase, im Arbeitsspeicher. Die [Zentrale] ruft alles auf ihrem eigenen Faden auf.
 */
internal class NeueLinie {
    /** Schlüssel der Blase, über der die Linie steht, sonst `null`. */
    var ab: String? = null
        private set

    /** Das Gespräch wurde gerade geöffnet oder die App war weg: Das nächste [lesen] setzt [ab] neu. */
    private var frisch = false

    /** Ein anderes Gespräch ist offen: Die alte Linie gilt nicht mehr. */
    fun gespraechGewechselt() {
        ab = null
        frisch = true
    }

    /**
     * Die App war nicht mehr zu sehen (`onStop`): Das nächste [lesen] nach dem Zurückkommen setzt [ab] neu. Eine bloße
     * Pause (Erlaubnisfrage, Bildauswahl, Dateidialog, Teilen) zählt nicht, sonst verschwände die Linie mitten im
     * Lesen oder spränge zu einer Nachricht, die währenddessen kam.
     */
    fun appWarWeg() {
        frisch = true
    }

    /**
     * Das offene Gespräch wird gelesen. Nur nach Öffnen oder Zurückkommen fragt sie [ersteNeue], nicht bei jeder
     * Nachricht, die ankommt, während der Chat offen ist. Ist dann nichts ungelesen, verschwindet die Linie.
     */
    fun lesen(ersteNeue: () -> String?) {
        if (!frisch) return
        frisch = false
        ab = ersteNeue()
    }
}
