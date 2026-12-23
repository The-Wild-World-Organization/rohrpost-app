package de.m3n5ch.rohrpost.desktop

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SchluesselwechselTest {
    @Test
    fun aufzaehlungWieAmHandy() {
        assertEquals("Anna", aufzaehlen(listOf("Anna")))
        assertEquals("Anna und Ben", aufzaehlen(listOf("Anna", "Ben")))
        assertEquals("Anna, Ben und Cleo", aufzaehlen(listOf("Anna", "Ben", "Cleo")))
    }

    @Test
    fun hinweistexteSindDieselbenWieAmHandy() {
        assertEquals("Neues Handy bei Mia?", wechseltitel("Mia"))
        assertTrue(wechseltext("Mia", true).startsWith("Rohrpost bei Mia hat sich geändert."))
        assertTrue("in dieser Gruppe" in wechseltext("Mia", false))
    }

    @Test
    fun keinGespraechKeinHinweis() {
        assertEquals(0, schluesselwechsel(null, "ich") { null }.size)
    }
}
