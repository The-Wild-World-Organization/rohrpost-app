package de.m3n5ch.rohrpost

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

// Ein Absturz behält Klassen und Stellen im Code, verliert aber jede Meldung (Regel 4). Synthetische Texte.
class AbsturzTest {
    @Test
    fun meldungenFallenWeg() {
        val innen = NumberFormatException("For input string: \"Geheimer Text\"")
        val aussen = IllegalStateException("Hallo Mia", innen)
        val sauber = Absturz.ohneInhalt(aussen)
        val text = sauber.stackTraceToString()
        assertFalse("Geheimer Text" in text)
        assertFalse("Hallo Mia" in text)
        assertEquals("java.lang.IllegalStateException", sauber.message)
        assertEquals("java.lang.NumberFormatException", sauber.cause?.message)
        assertEquals(aussen.stackTrace.toList(), sauber.stackTrace.toList())
    }

    @Test
    fun ursachenBegrenzt() {
        var f: Throwable = RuntimeException("x")
        repeat(50) { f = RuntimeException("x", f) }
        var tiefe = 0
        var c: Throwable? = Absturz.ohneInhalt(f)
        while (c != null) {
            tiefe++
            c = c.cause
        }
        assertEquals(9, tiefe)
        assertNull(Absturz.ohneInhalt(IllegalArgumentException()).cause)
    }
}
