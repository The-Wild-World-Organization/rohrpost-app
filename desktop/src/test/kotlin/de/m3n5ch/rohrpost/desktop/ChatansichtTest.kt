package de.m3n5ch.rohrpost.desktop

import de.m3n5ch.rohrpost.kern.Anrufausgang
import de.m3n5ch.rohrpost.kern.Anrufvermerk
import kotlin.test.Test
import kotlin.test.assertEquals

class ChatansichtTest {
    @Test
    fun gespraechsnameUnterscheidetUnbekannte() {
        assertEquals("Mia", gespraechsname("5c1d2e3f-0000", "Mia", false))
        assertEquals("Unbekannt (5c1d)", gespraechsname("5c1d2e3f-0000", " ", false))
        assertEquals("Familie (Gruppe)", gespraechsname("g", "Familie", true))
    }

    @Test
    fun reaktionenWerdenGezaehlt() {
        assertEquals("👍 2  ❤️", reaktionszeile(listOf("👍", "❤️", "👍")))
        assertEquals("", reaktionszeile(emptyList()))
    }

    @Test
    fun uhrzeitInBerlin() {
        // 2026-12-18 19:25 UTC ist 20:25 in Berlin.
        assertEquals("18.12. 20:25", uhrzeit(1_797_621_900_000L))
    }

    @Test
    fun anrufeInWortenWieAmHandy() {
        assertEquals("Verpasster Videoanruf", anruftext(Anrufvermerk(Anrufausgang.VERPASST, 0, true), eigen = false))
        assertEquals("Du hast angerufen · 3:07", anruftext(Anrufvermerk(Anrufausgang.GESPROCHEN, 187_000, false), eigen = true))
        assertEquals("Videoanruf · 1:02:03", anruftext(Anrufvermerk(Anrufausgang.GESPROCHEN, 3_723_000, true), eigen = false))
        assertEquals("Nicht angenommen", anruftext(Anrufvermerk(Anrufausgang.NICHT_ANGENOMMEN, 0, false), eigen = true))
    }
}
