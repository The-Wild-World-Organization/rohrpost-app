package de.m3n5ch.rohrpost.gestaltung

/**
 * Kopffarbe je Projekt in den „Neuigkeiten“, auf beiden Geräten dieselbe: Startplatz nach dem Namen, bei Gleichstand
 * rückt das spätere (alphabetisch) zur nächsten freien Farbe. So haben bis zu 30 Projekte garantiert verschiedene
 * Farben. Die Farbe hängt von der Menge der Projekte ab, ein neues Projekt kann also andere verschieben.
 */
object Projektfarben {
    fun verteilen(projekte: Collection<String>): Map<String, Long> {
        val farben = Festwerte.kopfFarben
        val belegt = mutableSetOf<Int>()
        val ergebnis = mutableMapOf<String, Long>()
        for (p in projekte.distinct().sortedBy { it.lowercase() }) {
            var i = Math.floorMod(p.lowercase().hashCode(), farben.size)
            if (belegt.size < farben.size) while (i in belegt) i = (i + 1) % farben.size
            belegt += i
            ergebnis[p] = farben[i]
        }
        return ergebnis
    }
}
