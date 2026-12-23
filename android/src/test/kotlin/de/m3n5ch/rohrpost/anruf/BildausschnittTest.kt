package de.m3n5ch.rohrpost.anruf

import kotlin.test.Test
import kotlin.test.assertEquals

/** Wie groß das fremde Bild im Videoanruf steht. */
class BildausschnittTest {
    private fun pruefe(erwartet: Pair<Float, Float>, ist: Pair<Float, Float>) {
        assertEquals(erwartet.first, ist.first, 0.01f)
        assertEquals(erwartet.second, ist.second, 0.01f)
    }

    @Test
    fun hochformatAufHohemHandy() {
        // 4:3 hoch (720 × 960) auf 360 × 800: Füllen zeigte nur 60 % der Breite, jetzt 85 %.
        val (b, h) = Bildausschnitt.flaeche(360f, 800f, 720, 960)
        pruefe(360f to 360f * 960 / 720 / 0.85f, b to h)
        assertEquals(0.85f, (b / h) / (720f / 960), 0.001f)
    }

    @Test
    fun querformatBleibtFastGanz() {
        // Der andere hält das Handy quer (16:9): volle Breite, Höhe so, dass 85 % der Breite zu sehen sind.
        pruefe(360f to 360f / (16f / 9 * 0.85f), Bildausschnitt.flaeche(360f, 800f, 1280, 720))
    }

    @Test
    fun passendesBildFuelltAlles() {
        pruefe(360f to 800f, Bildausschnitt.flaeche(360f, 800f, 900, 2000))
        // Knapp daneben, aber über 85 %: füllt weiter den ganzen Bildschirm.
        pruefe(360f to 800f, Bildausschnitt.flaeche(360f, 800f, 1000, 2000))
    }

    @Test
    fun bildHoeherAlsPlatz() {
        // Handy quer, Bild hoch: volle Höhe, Breite so, dass 85 % der Höhe zu sehen sind.
        pruefe(600f * 0.75f / 0.85f to 600f, Bildausschnitt.flaeche(1000f, 600f, 720, 960))
    }

    @Test
    fun ohneBildgroesseDerGanzePlatz() {
        pruefe(360f to 800f, Bildausschnitt.flaeche(360f, 800f, 0, 0))
        pruefe(0f to 0f, Bildausschnitt.flaeche(0f, 0f, 720, 960))
    }
}
