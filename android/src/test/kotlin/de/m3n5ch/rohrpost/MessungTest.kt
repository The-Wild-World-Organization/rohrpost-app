package de.m3n5ch.rohrpost

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

// Zustellzeiten wie in M0 für Signal: Schreiben beim Absender bis Ankunft hier. Synthetische Zeiten.
class MessungTest {
    private val jetzt = 1_800_000_000_000L
    private val tag = 24 * 60 * 60 * 1000L

    @Test
    fun ohneNachrichtenKeineWerte() {
        val z = Zustellzeiten.auswerten(emptyList(), jetzt)
        assertEquals(0, z.anzahl)
        assertNull(z.median)
        assertNull(z.p95)
        assertNull(z.laengste)
    }

    @Test
    fun medianPerzentilUndLaengste() {
        // Dauern 1 s bis 20 s, dazu eine nach 2 Minuten
        val paare = (1..20).map { s -> (jetzt - 1000L * s - s * 1000L) to (jetzt - s * 1000L) } +
            ((jetzt - 200_000L) to (jetzt - 80_000L))
        val z = Zustellzeiten.auswerten(paare, jetzt)
        assertEquals(21, z.anzahl)
        assertEquals(11_000L, z.median)
        assertEquals(20_000L, z.p95)
        assertEquals(120_000L, z.laengste)
        assertEquals(1, z.ueberMinute)
        assertEquals(Zustellzeiten.LETZTE, z.letzte.size)
        assertEquals(jetzt - 1000L, z.letzte.first().eingang, "neueste zuerst")
    }

    @Test
    fun nurDieLetztenTageUndNieNegativ() {
        val alt = (jetzt - 8 * tag - 5000) to (jetzt - 8 * tag)
        val uhrVor = (jetzt - 1000) to (jetzt - 3000) // Uhr des Absenders geht vor
        val z = Zustellzeiten.auswerten(listOf(alt, uhrVor), jetzt)
        assertEquals(1, z.anzahl)
        assertEquals(0L, z.median)
    }

    @Test
    fun rangwertNachNearestRank() {
        assertEquals(1L, Zustellzeiten.rang(listOf(1L), 95))
        assertEquals(1L, Zustellzeiten.rang(listOf(1L, 2L), 50))
        assertEquals(3L, Zustellzeiten.rang(listOf(1L, 2L, 3L, 4L), 75))
    }
}
