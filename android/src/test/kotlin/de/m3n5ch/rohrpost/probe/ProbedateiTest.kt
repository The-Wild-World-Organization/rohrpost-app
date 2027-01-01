package de.m3n5ch.rohrpost.probe

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.TimeZone

class ProbedateiTest {
    private fun datei(stand: Int, laenge: Long) =
        ByteArrayOutputStream().also { Probedatei.schreiben(it, stand, laenge) }.toByteArray()

    @Test
    fun `Nachtlauf zielt auf das naechste Mal 1 Uhr`() {
        val utc = TimeZone.getTimeZone("UTC")
        val stunde = 60 * 60 * 1000L
        assertEquals(5 * stunde, Driveprobe.bisNacht(20 * stunde, utc))
        assertEquals(stunde, Driveprobe.bisNacht(24 * stunde, utc))
        assertEquals(24 * stunde, Driveprobe.bisNacht(25 * stunde, utc))
    }

    @Test
    fun `ganze Datei wird als ganz erkannt`() {
        assertEquals("Stand 3, ganz (200000 von 200000 Bytes)", Probedatei.lesen(datei(3, 200_000).inputStream()))
    }

    @Test
    fun `abgeschnittene Datei faellt auf`() {
        val halb = datei(4, 1000).copyOf(64 + 500)
        assertEquals("Stand 4, UNVOLLSTÄNDIG (500 von 1000 Bytes)", Probedatei.lesen(halb.inputStream()))
    }

    @Test
    fun `leere Datei hat keinen Kopf`() {
        assertEquals("kein Probekopf, 0 Bytes am Anfang", Probedatei.lesen(ByteArray(0).inputStream()))
    }
}
