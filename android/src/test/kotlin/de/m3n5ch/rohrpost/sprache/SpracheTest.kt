package de.m3n5ch.rohrpost.sprache

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SpracheTest {
    @Test
    fun dauerZumLesen() {
        assertEquals("0:00", Sprache.dauer(0))
        assertEquals("0:00", Sprache.dauer(-5))
        assertEquals("0:07", Sprache.dauer(7_999))
        assertEquals("1:30", Sprache.dauer(90_000))
        assertEquals("15:00", Sprache.dauer(Sprache.MAX_MS))
    }

    @Test
    fun dauerZumVorlesen() {
        assertEquals("0 Sekunden", Sprache.dauerGesprochen(-5))
        assertEquals("1 Sekunde", Sprache.dauerGesprochen(1_999))
        assertEquals("12 Sekunden", Sprache.dauerGesprochen(12_000))
        assertEquals("1 Minute", Sprache.dauerGesprochen(60_000))
        assertEquals("1 Minute 1 Sekunde", Sprache.dauerGesprochen(61_000))
        assertEquals("2 Minuten 5 Sekunden", Sprache.dauerGesprochen(125_500))
        assertEquals("15 Minuten", Sprache.dauerGesprochen(Sprache.MAX_MS))
    }

    @Test
    fun spracheIstTonOhneDateinamen() {
        assertTrue(Sprache.istSprache(Sprache.ART, null))
        assertTrue(Sprache.istSprache("audio/mp4", null))
        assertFalse(Sprache.istSprache("audio/aac", "lied.aac"))
        assertFalse(Sprache.istSprache("image/jpeg", null))
    }

    @Test
    fun grenzenPassenZumKern() {
        // 15 Minuten bei 32 kbit/s und ADTS-Köpfen bleiben weit unter dem automatischen Laden (25 MiB).
        val rahmen = Sprache.MAX_MS * Sprache.RATE / 1000 / Adts.PROBEN
        val bytes = Sprache.MAX_MS / 1000 * Sprache.BITRATE / 8 + rahmen * Adts.KOPF
        assertTrue(bytes < 25L * 1024 * 1024)
        Adts.rateIndex(Sprache.RATE)
    }
}
