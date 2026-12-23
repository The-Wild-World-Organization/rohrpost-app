package de.m3n5ch.rohrpost.desktop

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class KoppelnVorbelegungTest {
    @Test
    fun serveradresseKommtAusDemBau() {
        assertTrue(serverAdresse().startsWith("https://"), "Ressource serveradresse.txt fehlt oder ist leer")
    }

    @Test
    fun pcNameErsatzUndKuerzung() {
        assertEquals("Mein PC", nameBereinigt(null))
        assertEquals("Mein PC", nameBereinigt(" \u0000 "))
        assertEquals("PC-1", nameBereinigt(" PC-1\n"))
        assertEquals(40, nameBereinigt("a".repeat(50)).length)
        assertEquals(40, nameBereinigt("😀".repeat(50)).codePointCount(0, nameBereinigt("😀".repeat(50)).length))
    }
}
