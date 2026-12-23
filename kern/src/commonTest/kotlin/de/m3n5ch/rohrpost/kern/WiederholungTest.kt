package de.m3n5ch.rohrpost.kern

import kotlin.test.Test
import kotlin.test.assertEquals

/** Pause vor dem nächsten Verbindungsversuch (Websocket), mit künstlicher Uhr. */
class WiederholungTest {
    private var jetzt = 0L
    private val w = Wiederholung(1_000, 60_000, 30_000) { jetzt }

    @Test
    fun schliesstDerServerSofortWiederWaechstDiePause() {
        val pausen = List(8) { w.geoeffnet(); jetzt += 50; w.naechste() }
        assertEquals(listOf(1_000, 2_000, 4_000, 8_000, 16_000, 32_000, 60_000, 60_000), pausen)
    }

    @Test
    fun stabileVerbindungSetztDiePauseZurueck() {
        repeat(3) { w.geoeffnet(); jetzt += 50; w.naechste() }
        w.geoeffnet()
        jetzt += 30_000
        assertEquals(1_000, w.naechste())
        assertEquals(2_000, w.naechste())
    }

    @Test
    fun ohneVerbindungWaechstDiePauseWeiter() {
        assertEquals(1_000, w.naechste())
        assertEquals(2_000, w.naechste())
    }
}
