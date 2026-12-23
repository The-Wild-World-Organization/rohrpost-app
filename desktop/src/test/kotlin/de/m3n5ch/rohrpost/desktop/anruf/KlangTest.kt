package de.m3n5ch.rohrpost.desktop.anruf

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class KlangTest {
    private fun stand(p: Anrufphase, grund: String? = null) = Anrufstand("k", p == Anrufphase.KLINGELT_HIER, false, p, grund)

    @Test
    fun einTonJeStand() {
        assertNull(klangFuer(null))
        assertEquals(Klang.KLINGELN, klangFuer(stand(Anrufphase.KLINGELT_HIER)))
        assertEquals(Klang.RUFTON, klangFuer(stand(Anrufphase.KLINGELT_DORT)))
        assertEquals(Klang.BESETZT, klangFuer(stand(Anrufphase.VORBEI, "Besetzt")))
        assertNull(klangFuer(stand(Anrufphase.VORBEI, "Aufgelegt")))
        assertNull(klangFuer(stand(Anrufphase.LAEUFT)))
    }

    @Test
    fun tonLaengeStimmt() {
        // 16 Bit mono: 2 Byte je Probe. Klingeln 2 s, Besetzt 0,96 s.
        assertTrue(kotlin.math.abs(Klaenge.pcm(Klang.KLINGELN).size - (22_050 * 2.0).toInt() * 2) < 400)
        assertTrue(kotlin.math.abs(Klaenge.pcm(Klang.BESETZT).size - (22_050 * 0.96).toInt() * 2) < 10)
        assertTrue(Klaenge.pcm(Klang.RUFTON).any { it != 0.toByte() })
    }

    @Test
    fun ohneTonausgabeKeinFehler() {
        Klaenge().use { it.spielen(Klang.BESETZT); it.spielen(null) }
    }
}
