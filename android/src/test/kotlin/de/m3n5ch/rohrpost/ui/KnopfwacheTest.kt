package de.m3n5ch.rohrpost.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KnopfwacheTest {
    @Test
    fun amAnfangSindDieKnoepfeDaUndZaehlen() {
        val w = Knopfwache()
        assertTrue(w.sichtbar)
        assertTrue(w.knopfZaehlt(0))
    }

    @Test
    fun tippAufsBildBlendetAusUndWiederEin() {
        val w = Knopfwache()
        w.tippAufsBild(1_000)
        assertFalse(w.sichtbar)
        w.tippAufsBild(2_000)
        assertTrue(w.sichtbar)
    }

    @Test
    fun ausgeblendeteKnoepfeZaehlenNie() {
        val w = Knopfwache()
        w.ausblenden()
        assertFalse(w.knopfZaehlt(10_000))
    }

    @Test
    fun kurzNachDemEinblendenZaehltKeinKnopf() {
        val w = Knopfwache()
        w.ausblenden()
        w.tippAufsBild(5_000)
        assertFalse(w.knopfZaehlt(5_000 + Knopfwache.SPERRE_MS - 1))
        assertTrue(w.knopfZaehlt(5_000 + Knopfwache.SPERRE_MS))
    }

    @Test
    fun einblendenWennSchonDaVerlaengertKeineSperre() {
        val w = Knopfwache()
        w.einblenden(7_000)
        assertTrue(w.knopfZaehlt(7_001))
    }

    @Test
    fun jedeBeruehrungBeginntDieFristNeu() {
        val w = Knopfwache()
        val vorher = w.anstoss
        w.knopfZaehlt(100)
        assertEquals(vorher + 1, w.anstoss)
        w.ausblenden()
        w.einblenden(200)
        assertEquals(vorher + 2, w.anstoss)
    }

    @Test
    fun zeitenWieBesprochen() {
        assertEquals(5_000L, Knopfwache.AUSBLENDEN_MS)
        assertEquals(1_000L, Knopfwache.AUFLEGEN_HALTEN_MS)
    }
}
