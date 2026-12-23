package de.m3n5ch.rohrpost.ui

/**
 * Entscheidet, ob ein Finger auf „Sprechen“ weit genug nach oben gezogen wurde (Wunsch des Eigentümers vom
 * 08.12.2026: ein versehentlicher Tipp nimmt nichts auf). Gerechnet wird in Bildpunkten über dem ganzen Fenster,
 * nicht über dem Knopf: Verschiebt sich die Ansicht, während der Finger liegt (etwa weil die Tastatur zugeht),
 * wandert der Knopf unter dem Finger, der Finger selbst aber nicht. Das darf weder eine Aufnahme beginnen noch
 * eine beenden (Befund vom 07.12.2026). Nach dem Beginn zählt nichts mehr, die Aufnahme endet nur mit „Stopp“
 * oder „Verwerfen“.
 */
class Hochzug(var schwellePx: Float) {
    private var startY = 0f

    /** Wie weit der Finger schon oben ist, 0 bis 1. */
    var anteil = 0f
        private set

    /** Wahr, sobald die Schwelle einmal erreicht war. Bleibt dann so. */
    var begonnen = false
        private set

    fun aufsetzen(fensterY: Float) {
        startY = fensterY
        anteil = 0f
        begonnen = false
    }

    /** Der Finger steht jetzt bei [fensterY]. Liefert genau einmal wahr: in dem Moment, in dem die Aufnahme beginnt. */
    fun ziehen(fensterY: Float): Boolean {
        if (begonnen) return false
        anteil = ((startY - fensterY) / schwellePx).coerceIn(0f, 1f)
        if (anteil >= 1f) {
            begonnen = true
            return true
        }
        return false
    }
}
