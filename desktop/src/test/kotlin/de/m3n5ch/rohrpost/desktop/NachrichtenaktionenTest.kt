package de.m3n5ch.rohrpost.desktop

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NachrichtenaktionenTest {
    @Test
    fun reihenfolgeFestLoeschenZuletzt() {
        assertEquals(
            listOf(Aktion.ANTWORTEN, Aktion.BEARBEITEN, Aktion.BEI_MIR_LOESCHEN, Aktion.FUER_ALLE_LOESCHEN),
            aktionen(antworten = true, bearbeiten = true, abstimmung = false, abstimmungBearbeiten = false, beenden = false, beiMirLoeschen = true, fuerAlleLoeschen = true),
        )
        assertEquals(
            listOf(Aktion.WAEHLER, Aktion.ABSTIMMUNG_BEARBEITEN, Aktion.ABSTIMMUNG_BEENDEN, Aktion.BEI_MIR_LOESCHEN),
            aktionen(antworten = false, bearbeiten = false, abstimmung = true, abstimmungBearbeiten = true, beenden = true, beiMirLoeschen = true, fuerAlleLoeschen = false),
        )
        assertTrue(aktionen(false, false, false, false, false, false, false).isEmpty())
    }

    @Test
    fun kopierenUndWeiterleitenStehenNachAntworten() {
        assertEquals(
            listOf(Aktion.ANTWORTEN, Aktion.KOPIEREN, Aktion.WEITERLEITEN, Aktion.BEARBEITEN, Aktion.BEI_MIR_LOESCHEN),
            aktionen(antworten = true, bearbeiten = true, abstimmung = false, abstimmungBearbeiten = false, beenden = false, beiMirLoeschen = true, fuerAlleLoeschen = false, kopieren = true, weiterleiten = true),
        )
    }

    @Test
    fun abstimmungNurGueltig() {
        val e = assertNotNull(abstimmungsentwurf("  Was gibt es? ", listOf(" Pizza", "", "Salat ", " "), mehrere = true))
        assertEquals("Was gibt es?", e.frage)
        assertEquals(listOf("Pizza", "Salat"), e.antworten)
        assertTrue(e.mehrere)
        assertNull(abstimmungsentwurf("Frage", listOf("nur eine", ""), false))
        assertNull(abstimmungsentwurf(" ", listOf("a", "b"), false))
        assertNull(abstimmungsentwurf("Frage", List(11) { "a$it" }, false))
        assertNull(abstimmungsentwurf("x".repeat(1025), listOf("a", "b"), false))
    }

    @Test
    fun antwortzeilenWachsenVonSelbst() {
        assertEquals(listOf("", ""), antwortzeilen(emptyList()))
        assertEquals(listOf("a", ""), antwortzeilen(listOf("a")))
        assertEquals(listOf("a", "b", ""), antwortzeilen(listOf("a", "b")))
        // Leere Zeilen am Ende schrumpfen auf eine, in der Mitte bleiben sie stehen.
        assertEquals(listOf("a", "", "c", ""), antwortzeilen(listOf("a", "", "c", "", "")))
        // Bei zehn Antworten kommt keine weitere Zeile.
        assertEquals(10, antwortzeilen(List(10) { "a$it" }).size)
    }

    @Test
    fun balkenUndGruppe() {
        assertEquals(0f, anteil(0, 0))
        assertEquals(0.5f, anteil(1, 2))
        assertEquals(1f, anteil(3, 2))
        assertTrue(gruppeGueltig(" Familie ", 2))
        assertFalse(gruppeGueltig("  ", 2))
        assertFalse(gruppeGueltig("Familie", 0))
        assertFalse(gruppeGueltig("x".repeat(65), 1))
        assertFalse(gruppeGueltig("Familie", 50))
    }

    @Test
    fun stimmnamen() {
        assertEquals("Ich", stimmname("k1", "k1", null))
        assertEquals("Unbekannt", stimmname("k2", "k1", null))
    }
}
