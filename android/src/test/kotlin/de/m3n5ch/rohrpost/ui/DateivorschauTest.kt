package de.m3n5ch.rohrpost.ui

import org.junit.Test
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue

/** Wann der Chat über einer Datei ihr Bild zeigt (Paket „Bilder und Videos im Chat“). */
class DateivorschauTest {
    @Test
    fun bilderUndVideosMitVorschauAndereNicht() {
        assertTrue(dateiMitVorschau("image/png", 1000))
        assertTrue(dateiMitVorschau("video/mp4", DATEI_VIDEO_MAX))
        assertFalse(dateiMitVorschau("image/jpeg", DATEI_BILD_MAX + 1))
        assertFalse(dateiMitVorschau("video/mp4", DATEI_VIDEO_MAX + 1))
        assertFalse(dateiMitVorschau("application/pdf", 1000))
        assertFalse(dateiMitVorschau(null, 1000))
        assertFalse(dateiMitVorschau("image/png", 0))
    }
}
