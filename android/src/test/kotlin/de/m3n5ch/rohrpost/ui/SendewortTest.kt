package de.m3n5ch.rohrpost.ui

import de.m3n5ch.rohrpost.kern.Sendefortschritt
import kotlin.test.Test
import kotlin.test.assertEquals

class SendewortTest {
    private val mb = 1024L * 1024

    @Test
    fun grosseAnhaengeInMegabyte() {
        assertEquals(Sendewort.Megabyte(120, 320), Sendewort.aus(Sendefortschritt(120 * mb, 320 * mb, laeuft = true)))
        // Angefangene MB zählen beim Ganzen mit, damit es nie „320 von 319“ heißt.
        assertEquals(Sendewort.Megabyte(0, 11), Sendewort.aus(Sendefortschritt(0, 10 * mb + 1, laeuft = true)))
    }

    @Test
    fun kleineInProzent() {
        assertEquals(Sendewort.Prozent(72), Sendewort.aus(Sendefortschritt(72, 100, laeuft = true)))
        assertEquals(Sendewort.Prozent(0), Sendewort.aus(Sendefortschritt(0, 0, laeuft = true)))
    }

    @Test
    fun unterbrochenSagtWoEsWeitergeht() {
        assertEquals(Sendewort.Unterbrochen(15), Sendewort.aus(Sendefortschritt(50 * mb, 330 * mb, laeuft = false)))
    }
}
