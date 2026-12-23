package de.m3n5ch.rohrpost.anruf

/**
 * Wie groß das fremde Bild im Videoanruf steht (Wunsch des Eigentümers vom 10.12.2026: „Bild zu nah, nur das
 * Gesicht“). Der Renderer füllt seine Fläche und schneidet ab, was übersteht. Auf einem hohen Handy blieb so von
 * einem Bild im Hochformat nur ein Streifen in der Mitte. Hier wird die Fläche nur so groß, dass in jeder Richtung
 * mindestens [ANTEIL] des Bilds zu sehen ist, der Rest des Bildschirms bleibt schwarz.
 */
internal object Bildausschnitt {
    /** Mindestens so viel von Breite und Höhe des Bilds bleibt zu sehen. */
    const val ANTEIL = 0.85f

    /**
     * Breite und Höhe der Bildfläche in einem Platz von [breite] × [hoehe] für ein Bild von [bildBreite] ×
     * [bildHoehe] (schon gedreht, wie es zu sehen ist). Ohne bekannte Bildgröße der ganze Platz.
     */
    fun flaeche(breite: Float, hoehe: Float, bildBreite: Int, bildHoehe: Int, anteil: Float = ANTEIL): Pair<Float, Float> {
        if (breite <= 0f || hoehe <= 0f || bildBreite <= 0 || bildHoehe <= 0) return breite to hoehe
        val bild = bildBreite.toFloat() / bildHoehe
        val platz = breite / hoehe
        return if (bild >= platz) {
            // Bild breiter als der Platz: Füllen schneidet links und rechts, sichtbar ist platz / bild der Breite.
            if (platz / bild >= anteil) breite to hoehe else breite to breite / (bild * anteil)
        } else {
            // Bild höher als der Platz: Füllen schneidet oben und unten.
            if (bild / platz >= anteil) breite to hoehe else hoehe * bild / anteil to hoehe
        }
    }
}
