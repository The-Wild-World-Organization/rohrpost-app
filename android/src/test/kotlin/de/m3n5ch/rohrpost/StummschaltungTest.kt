package de.m3n5ch.rohrpost

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StummschaltungTest {
    private val jetzt = 1_000_000L

    @Test
    fun achtStundenEndenGenau() {
        val s = Stummschaltung.KEINE.setzen("a", Stummdauer.ACHT_STUNDEN, jetzt)
        assertTrue(s.stumm("a", jetzt))
        assertTrue(s.stumm("a", jetzt + 8 * 3_600_000L - 1))
        assertFalse(s.stumm("a", jetzt + 8 * 3_600_000L))
        assertFalse(s.stumm("b", jetzt))
    }

    @Test
    fun immerBleibtStumm() {
        val s = Stummschaltung.KEINE.setzen("a", Stummdauer.IMMER, jetzt)
        assertTrue(s.stumm("a", Long.MAX_VALUE - 1))
        assertEquals(Stummschaltung.IMMER, s.bis("a", jetzt))
    }

    @Test
    fun aufhebenUndBereinigen() {
        val s = Stummschaltung.KEINE.setzen("a", Stummdauer.EINE_WOCHE, jetzt).setzen("b", Stummdauer.ACHT_STUNDEN, jetzt)
        assertFalse(s.aufheben("a").stumm("a", jetzt))
        assertNull(s.bis("b", jetzt + 9 * 3_600_000L))
        assertTrue(s.bereinigt(jetzt + 9 * 3_600_000L).stumm("a", jetzt + 9 * 3_600_000L))
        assertTrue(s.bereinigt(jetzt + 8 * 24 * 3_600_000L).leer())
    }

    @Test
    fun speichernUndLesenHinUndZurueck() {
        val s = Stummschaltung.KEINE.setzen("a", Stummdauer.IMMER, jetzt).setzen("b", Stummdauer.ACHT_STUNDEN, jetzt)
        val r = Stummschaltung.lesen(s.speichern())
        assertTrue(r.stumm("a", jetzt))
        assertTrue(r.stumm("b", jetzt))
        assertEquals(s.bis("b", jetzt), r.bis("b", jetzt))
    }

    @Test
    fun kaputteZeilenWerdenUebergangen() {
        val r = Stummschaltung.lesen("a 5\nmüll\nb x\n c 7\nd 9999999999".encodeToByteArray())
        assertTrue(r.stumm("a", 1))
        assertFalse(r.stumm("b", 1))
        assertTrue(r.stumm("d", 1))
        assertFalse(Stummschaltung.lesen(null).stumm("a", 1))
    }

    @Test
    fun toStringNenntNichts() {
        assertFalse(Stummschaltung.KEINE.setzen("geheim", Stummdauer.IMMER, jetzt).toString().contains("geheim"))
    }
}
