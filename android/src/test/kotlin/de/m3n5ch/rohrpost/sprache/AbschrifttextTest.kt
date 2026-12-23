package de.m3n5ch.rohrpost.sprache

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AbschrifttextTest {
    @Test
    fun `zusammen zieht Leerraum zusammen und verbindet die Teile`() {
        assertEquals("Hallo Welt, wie geht's?", Abschrifttext.zusammen(listOf("  Hallo\n Welt, ", "wie\tgeht's? ")))
    }

    @Test
    fun `zusammen wirft Steuerzeichen und leere Teile weg`() {
        assertEquals("Ein Text", Abschrifttext.zusammen(listOf("", "Ein\u0000 Text", "   ")))
    }

    @Test
    fun `zusammen ohne Inhalt ist null`() {
        assertNull(Abschrifttext.zusammen(emptyList()))
        assertNull(Abschrifttext.zusammen(listOf(" ", "\n")))
    }

    @Test
    fun `zusammen kuerzt lange Texte und haengt Punkte an`() {
        val text = Abschrifttext.zusammen(listOf("wort ".repeat(1_000)))!!
        assertTrue(text.endsWith(Abschrifttext.WEITER))
        assertTrue(text.length <= Abschrifttext.MAX_ZEICHEN + 1)
    }

    @Test
    fun `zusammen schneidet kein Emoji entzwei`() {
        val text = Abschrifttext.zusammen(listOf("a".repeat(Abschrifttext.MAX_ZEICHEN - 1) + "😀😀"))!!
        assertTrue(text.none { Character.isHighSurrogate(it) && !Character.isLowSurrogate(text[text.indexOf(it) + 1]) })
        assertTrue(text.endsWith(Abschrifttext.WEITER))
    }

    @Test
    fun `zusammen markiert abgeschnittene Aufnahmen`() {
        assertEquals("Hallo…", Abschrifttext.zusammen(listOf("Hallo."), abgeschnitten = true))
    }

    @Test
    fun `Umtaster 48 kHz auf 16 kHz gibt jeden dritten Wert als Mittelwert`() {
        val u = Abschrifttext.Umtaster(48_000)
        val aus = ArrayList<Float>()
        for (x in listOf(0.3f, 0.6f, 0.9f, 0.0f, 0.3f, 0.0f)) u.schritt(x).takeIf { !it.isNaN() }?.let(aus::add)
        assertEquals(2, aus.size)
        assertEquals(0.6f, aus[0], 1e-6f)
        assertEquals(0.1f, aus[1], 1e-6f)
    }

    @Test
    fun `Umtaster 44,1 kHz liefert die richtige Anzahl und erhaelt einen Sinus`() {
        val u = Abschrifttext.Umtaster(44_100)
        val aus = ArrayList<Float>()
        for (i in 0 until 44_100) {
            u.schritt(sin(2 * PI * 440 * i / 44_100).toFloat()).takeIf { !it.isNaN() }?.let(aus::add)
        }
        assertTrue(abs(aus.size - 16_000) <= 1)
        assertTrue(aus.maxOf { abs(it) } > 0.9f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `Umtaster rechnet nur nach unten`() {
        Abschrifttext.Umtaster(8_000)
    }

    @Test
    fun `schnittstelle schneidet an der leisesten Stelle und am Ende`() {
        val rate = Abschrifttext.RATE
        val pcm = ShortArray(30 * rate) { 10_000 }
        // Stille von 18,0 bis 18,5 s, Ziel ist 20 s: geschnitten wird mitten in der Stille.
        for (i in 18 * rate until 18 * rate + rate / 2) pcm[i] = 0
        val ende = Abschrifttext.schnittstelle(pcm, 0, 20 * rate)
        assertTrue(ende in 18 * rate..(18 * rate + rate / 2))
        // Kurzer Rest: bis zum Ende der Daten.
        assertEquals(pcm.size, Abschrifttext.schnittstelle(pcm, 15 * rate, 20 * rate))
    }
}
