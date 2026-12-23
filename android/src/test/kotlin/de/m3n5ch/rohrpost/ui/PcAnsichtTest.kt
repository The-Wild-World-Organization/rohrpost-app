package de.m3n5ch.rohrpost.ui

import de.m3n5ch.rohrpost.kern.GekoppelterPc
import java.time.Instant
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PcAnsichtTest {
    @Test
    fun koppeltagInDerZeitzoneDesHandys() {
        val spaetabends = Instant.parse("2026-12-18T23:30:00Z").toEpochMilli()
        assertEquals("19. Dezember 2026", koppeltag(spaetabends, ZoneId.of("Europe/Berlin")))
        assertEquals("18. Dezember 2026", koppeltag(spaetabends, ZoneId.of("UTC")))
    }

    @Test
    fun abmeldenGiltNurAlsGescheitertWennDerPcNochDaIst() {
        val liste = listOf(GekoppelterPc(2, null))
        assertTrue(gescheitert(2, liste))
        assertFalse(gescheitert(3, liste))
        assertFalse(gescheitert(null, liste))
        // Ohne Liste sagt die Seite schon, dass kein Netz da ist.
        assertFalse(gescheitert(2, null))
    }
}
