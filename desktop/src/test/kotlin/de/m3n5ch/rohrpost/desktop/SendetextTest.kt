package de.m3n5ch.rohrpost.desktop

import de.m3n5ch.rohrpost.kern.Sendefortschritt
import kotlin.test.Test
import kotlin.test.assertEquals

class SendetextTest {
    private val mb = 1024L * 1024

    @Test
    fun wieAmHandy() {
        assertEquals("Wird gesendet · 120 von 320 MB", sendetext(Sendefortschritt(120 * mb, 320 * mb, laeuft = true)))
        assertEquals("Wird gesendet · 72 %", sendetext(Sendefortschritt(72, 100, laeuft = true)))
        assertEquals("Unterbrochen · geht bei 15 % weiter", sendetext(Sendefortschritt(50 * mb, 330 * mb, laeuft = false)))
    }
}
