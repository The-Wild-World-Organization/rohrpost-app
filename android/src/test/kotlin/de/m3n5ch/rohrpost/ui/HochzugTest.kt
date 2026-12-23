package de.m3n5ch.rohrpost.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HochzugTest {
    @Test
    fun tippOhneZiehenBeginntNichts() {
        val z = Hochzug(100f)
        z.aufsetzen(500f)
        assertFalse(z.ziehen(500f))
        assertFalse(z.ziehen(502f))
        assertFalse(z.begonnen)
        assertEquals(0f, z.anteil)
    }

    @Test
    fun knappUnterDerSchwelleBeginntNichts() {
        val z = Hochzug(100f)
        z.aufsetzen(500f)
        assertFalse(z.ziehen(401f))
        assertFalse(z.begonnen)
        assertEquals(0.99f, z.anteil, 0.001f)
    }

    @Test
    fun hochziehenBeginntGenauEinmal() {
        val z = Hochzug(100f)
        z.aufsetzen(500f)
        assertFalse(z.ziehen(450f))
        assertTrue(z.ziehen(400f))
        assertFalse(z.ziehen(300f))
        assertFalse(z.ziehen(600f))
        assertTrue(z.begonnen)
    }

    @Test
    fun nachUntenZiehenBeginntNie() {
        val z = Hochzug(100f)
        z.aufsetzen(500f)
        assertFalse(z.ziehen(900f))
        assertEquals(0f, z.anteil)
    }

    @Test
    fun neuesAufsetzenFaengtVonVorneAn() {
        val z = Hochzug(100f)
        z.aufsetzen(500f)
        assertTrue(z.ziehen(390f))
        z.aufsetzen(390f)
        assertFalse(z.begonnen)
        assertFalse(z.ziehen(350f))
    }
}
