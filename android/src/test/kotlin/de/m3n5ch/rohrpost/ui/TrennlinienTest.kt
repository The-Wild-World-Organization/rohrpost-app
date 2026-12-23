package de.m3n5ch.rohrpost.ui

import de.m3n5ch.rohrpost.kern.Zustand
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

// Tageszeilen und die Linie „Neue Nachrichten“ im Chat (Paket „Trennlinien im Chat“). Nur erfundene Texte.
class TrennlinienTest {
    private val zone = ZoneId.of("Europe/Berlin")
    private val heute = LocalDate.of(2026, 12, 8)

    private fun blase(id: String, zeit: LocalDateTime, eigen: Boolean = false) = Blase(
        schluessel = id,
        eigen = eigen,
        art = Blasenart.TEXT,
        text = "Text $id",
        zeit = zeit.atZone(zone).toInstant().toEpochMilli(),
        zustand = Zustand.GELESEN,
    )

    private fun art(e: Eintrag): String = when (e) {
        is Eintrag.Tag -> "Tag:${e.art}"
        is Eintrag.Neu -> "Neu"
        is Eintrag.Nachricht -> e.blase.schluessel
    }

    @Test
    fun tageszeilenVorJedemNeuenTag() {
        val blasen = listOf(
            blase("a", LocalDateTime.of(2026, 12, 1, 9, 0)),
            blase("b", LocalDateTime.of(2026, 12, 7, 23, 59)),
            blase("c", LocalDateTime.of(2026, 12, 8, 0, 1)),
            blase("d", LocalDateTime.of(2026, 12, 8, 7, 30), eigen = true),
        )
        val e = eintraege(blasen, zone, heute)
        assertEquals(listOf("Tag:DATUM", "a", "Tag:GESTERN", "b", "Tag:HEUTE", "c", "d"), e.map(::art))
        assertEquals("Dienstag, 1. Dezember", (e[0] as Eintrag.Tag).text)
    }

    @Test
    fun neueNachrichtenNachDerTageszeile() {
        val blasen = listOf(
            blase("a", LocalDateTime.of(2026, 12, 7, 20, 0), eigen = true),
            blase("b", LocalDateTime.of(2026, 12, 8, 6, 0)),
            blase("c", LocalDateTime.of(2026, 12, 8, 6, 5)),
        )
        val e = eintraege(blasen, zone, heute, neuAb = "b")
        assertEquals(listOf("Tag:GESTERN", "a", "Tag:HEUTE", "Neu", "b", "c"), e.map(::art))
    }

    @Test
    fun neueNachrichtenMittenImTag() {
        val blasen = listOf(
            blase("a", LocalDateTime.of(2026, 12, 8, 6, 0), eigen = true),
            blase("b", LocalDateTime.of(2026, 12, 8, 6, 5)),
        )
        val e = eintraege(blasen, zone, heute, neuAb = "b")
        assertEquals(listOf("Tag:HEUTE", "a", "Neu", "b"), e.map(::art))
        assertIs<Eintrag.Neu>(e[2])
    }

    @Test
    fun ohneUnbekannteLinie() {
        val blasen = listOf(blase("a", LocalDateTime.of(2026, 12, 8, 6, 0)))
        assertTrue(eintraege(blasen, zone, heute, neuAb = "weg").none { it is Eintrag.Neu })
    }

    @Test
    fun andereJahreMitJahr() {
        assertEquals("Samstag, 5. Dezember", tagestext(LocalDate.of(2026, 12, 5), heute))
        assertEquals("Mittwoch, 31. Dezember 2025", tagestext(LocalDate.of(2025, 12, 31), heute))
    }

    @Test
    fun schluesselEindeutig() {
        val blasen = listOf(
            blase("a", LocalDateTime.of(2026, 12, 7, 6, 0)),
            blase("b", LocalDateTime.of(2026, 12, 8, 6, 0)),
        )
        val e = eintraege(blasen, zone, heute, neuAb = "b")
        assertEquals(e.size, e.map { it.schluessel }.toSet().size)
    }

    @Test
    fun uhrZurueckGibtKeineDoppeltenSchluessel() {
        val blasen = listOf(
            blase("a", LocalDateTime.of(2026, 12, 7, 23, 50)),
            blase("b", LocalDateTime.of(2026, 12, 8, 0, 10)),
            blase("c", LocalDateTime.of(2026, 12, 7, 23, 55)),
        )
        val e = eintraege(blasen, zone, heute)
        assertEquals(listOf("Tag:GESTERN", "a", "Tag:HEUTE", "b", "Tag:GESTERN", "c"), e.map(::art))
        assertEquals(e.size, e.map { it.schluessel }.toSet().size)
    }
}
