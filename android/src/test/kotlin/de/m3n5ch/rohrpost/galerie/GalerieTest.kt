package de.m3n5ch.rohrpost.galerie

import java.util.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GalerieTest {
    @Test
    fun fotosOhneNamenSindBilder() {
        assertEquals(Galerieziel(Medienart.BILD, "image/jpeg", "jpg"), Galerie.ziel("image/jpeg", null))
        assertEquals(Galerieziel(Medienart.BILD, "image/png", "png"), Galerie.ziel("IMAGE/PNG; x=1", null))
    }

    @Test
    fun videosSindDateienMitVideoart() {
        assertEquals(Galerieziel(Medienart.VIDEO, "video/mp4", "mp4"), Galerie.ziel("video/mp4", "Urlaub.mp4"))
        assertEquals("mov", Galerie.ziel("video/quicktime", "a")?.endung)
    }

    @Test
    fun anderesBleibtInDerApp() {
        assertNull(Galerie.ziel("audio/aac", null), "Sprachnachricht")
        assertNull(Galerie.ziel("application/pdf", "brief.pdf"), "Datei")
        assertNull(Galerie.ziel("image/jpeg", "foto.jpg"), "Bild als Datei")
        assertNull(Galerie.ziel("image/svg+xml", null), "Zeichnung")
        assertNull(Galerie.ziel("video/mp4", null), "Video ohne Namen gibt es nicht")
        assertNull(Galerie.ziel("video/x-unbekannt", "a.xyz"))
    }

    @Test
    fun dateinameKommtNieVomAbsender() {
        val vorher = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        try {
            val name = Galerie.dateiname(1_796_000_000_000L, "0123456789abcdef0123456789abcdef", "jpg")
            assertEquals("Rohrpost_20261130_005320_01234567.jpg", name)
            assertTrue(name.none { it == '/' })
        } finally {
            TimeZone.setDefault(vorher)
        }
    }
}

class KopfTest {
    private fun kopf(vararg b: Int) = ByteArray(Galerie.KOPF).also { b.forEachIndexed { i, v -> it[i] = v.toByte() } }
    private fun kopf(text: String, ab: Int = 0) = ByteArray(Galerie.KOPF).also { text.forEachIndexed { i, c -> it[ab + i] = c.code.toByte() } }

    @Test
    fun signaturenDerArten() {
        assertTrue(Galerie.kopfPasst(kopf(0xFF, 0xD8, 0xFF, 0xE0), "image/jpeg"))
        assertTrue(Galerie.kopfPasst(kopf(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A), "image/png"))
        assertTrue(Galerie.kopfPasst(kopf("RIFF\u0000\u0000\u0000\u0000WEBP"), "image/webp"))
        assertTrue(Galerie.kopfPasst(kopf("GIF89a"), "image/gif"))
        assertTrue(Galerie.kopfPasst(kopf("ftyp", 4), "video/mp4"))
        assertTrue(Galerie.kopfPasst(kopf("ftyp", 4), "image/heic"))
        assertTrue(Galerie.kopfPasst(kopf(0x1A, 0x45, 0xDF, 0xA3), "video/webm"))
    }

    @Test
    fun falscheArtOderZuKurz() {
        kotlin.test.assertFalse(Galerie.kopfPasst(kopf(0xFF, 0xD8, 0xFF), "video/mp4"))
        kotlin.test.assertFalse(Galerie.kopfPasst(kopf("ftyp", 4), "image/jpeg"))
        kotlin.test.assertFalse(Galerie.kopfPasst(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte()), "image/jpeg"))
        kotlin.test.assertFalse(Galerie.kopfPasst(kopf(0xFF, 0xD8, 0xFF), "audio/aac"))
    }

    @Test
    fun prueferLaesstPassendesDurch() {
        val inhalt = kopf(0xFF, 0xD8, 0xFF, 0xE0) + ByteArray(100) { it.toByte() }
        val aus = java.io.ByteArrayOutputStream()
        Kopfpruefer(aus, "image/jpeg").use { p ->
            p.write(inhalt, 0, 5)
            p.write(inhalt[5].toInt())
            p.write(inhalt, 6, inhalt.size - 6)
        }
        kotlin.test.assertContentEquals(inhalt, aus.toByteArray())
    }

    @Test
    fun prueferWirftBeiFalschemKopf() {
        val aus = java.io.ByteArrayOutputStream()
        kotlin.test.assertFailsWith<java.io.IOException> {
            Kopfpruefer(aus, "video/mp4").use { it.write(kopf(0xFF, 0xD8, 0xFF) + ByteArray(20)) }
        }
        assertEquals(0, aus.size(), "nichts geschrieben")
        kotlin.test.assertFailsWith<java.io.IOException> {
            Kopfpruefer(java.io.ByteArrayOutputStream(), "image/jpeg").use { it.write(byteArrayOf(0xFF.toByte(), 0xD8.toByte())) }
        }
    }
}
