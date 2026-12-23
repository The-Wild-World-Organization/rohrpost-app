package de.m3n5ch.rohrpost.foto

import java.io.ByteArrayOutputStream
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Prüft [Jpeg.ohneMetadaten] mit JPEGs, die hier von Hand aus der Norm gebaut sind (ITU-T T.81, Anhang B;
 * JFIF 1.02; EXIF 2.3 für APP1). Die Bilddaten sind erfunden, gelesen wird nur die Abschnittsstruktur.
 */
class JpegTest {
    private fun abschnitt(marker: Int, inhalt: ByteArray): ByteArray {
        val laenge = inhalt.size + 2
        return byteArrayOf(0xFF.toByte(), marker.toByte(), (laenge shr 8).toByte(), laenge.toByte()) + inhalt
    }

    private val soi = byteArrayOf(0xFF.toByte(), 0xD8.toByte())
    private val eoi = byteArrayOf(0xFF.toByte(), 0xD9.toByte())

    /** JFIF 1.01, 72 dpi, ohne Vorschaubild: genau das, was `Bitmap.compress` schreibt. */
    private val jfif = abschnitt(0xE0, byteArrayOf(0x4A, 0x46, 0x49, 0x46, 0x00, 0x01, 0x01, 0x01, 0x00, 0x48, 0x00, 0x48, 0x00, 0x00))

    /** EXIF mit einem erfundenen GPS-Eintrag (Kennung 0x8825), wie ihn Kameras schreiben. */
    private val exif = abschnitt(0xE1, "Exif".encodeToByteArray() + byteArrayOf(0, 0) + "MM".encodeToByteArray() + byteArrayOf(0, 42, 0, 0, 0, 8, 0, 1, 0x88.toByte(), 0x25, 0, 4, 0, 0, 0, 1, 0, 0, 0, 26))
    private val xmp = abschnitt(0xE1, "http://ns.adobe.com/xap/1.0/\u0000<x:xmpmeta/>".encodeToByteArray())
    private val icc = abschnitt(0xE2, "ICC_PROFILE".encodeToByteArray() + byteArrayOf(0, 1, 1) + ByteArray(20))
    private val kommentar = abschnitt(0xFE, "Synthetischer Kommentar".encodeToByteArray())
    private val adobe = abschnitt(0xEE, "Adobe".encodeToByteArray() + ByteArray(7))
    private val dqt = abschnitt(0xDB, byteArrayOf(0) + ByteArray(64) { 1 })
    private val sof = abschnitt(0xC0, byteArrayOf(8, 0, 16, 0, 16, 1, 1, 0x11, 0))
    private val dht = abschnitt(0xC4, byteArrayOf(0) + ByteArray(16).also { it[0] = 1 } + byteArrayOf(0))

    /** Scan-Kopf und erfundene Bilddaten, darin ein gestopftes 0xFF 0x00 und ein Neustartmarker. */
    private val scan = abschnitt(0xDA, byteArrayOf(1, 1, 0, 0, 63, 0)) +
        byteArrayOf(0x12, 0xFF.toByte(), 0x00, 0x34, 0xFF.toByte(), 0xD0.toByte(), 0x56)

    private fun jpeg(vararg teile: ByteArray): ByteArray {
        val aus = ByteArrayOutputStream()
        teile.forEach { aus.write(it) }
        return aus.toByteArray()
    }

    @Test
    fun entferntOrtUndAlleAnderenMetadaten() {
        val roh = jpeg(soi, jfif, exif, xmp, icc, adobe, kommentar, dqt, sof, dht, scan, eoi)
        val sauber = Jpeg.ohneMetadaten(roh)
        assertContentEquals(jpeg(soi, jfif, dqt, sof, dht, scan, eoi), sauber)
        assertTrue(Jpeg.istSauber(sauber))
        assertFalse(Jpeg.istSauber(roh))
    }

    @Test
    fun saubereBilderBleibenGleich() {
        val roh = jpeg(soi, jfif, dqt, sof, dht, scan, eoi)
        assertContentEquals(roh, Jpeg.ohneMetadaten(roh))
    }

    @Test
    fun jfifMitVorschaubildFaellt() {
        // Vorschau 1 × 1 Pixel (3 Bytes RGB): könnte ein anderes Bild zeigen als das gesendete.
        val mitVorschau = abschnitt(0xE0, byteArrayOf(0x4A, 0x46, 0x49, 0x46, 0x00, 0x01, 0x01, 0x01, 0x00, 0x48, 0x00, 0x48, 0x01, 0x01, 9, 9, 9))
        val sauber = Jpeg.ohneMetadaten(jpeg(soi, mitVorschau, dqt, sof, dht, scan, eoi))
        assertContentEquals(jpeg(soi, dqt, sof, dht, scan, eoi), sauber)
    }

    @Test
    fun fuellbytesVorMarkernSindErlaubt() {
        val roh = jpeg(soi, byteArrayOf(0xFF.toByte()), exif, dqt, sof, dht, scan, eoi)
        assertContentEquals(jpeg(soi, dqt, sof, dht, scan, eoi), Jpeg.ohneMetadaten(roh))
    }

    @Test
    fun kaputteBilderWerdenAbgelehnt() {
        val gut = jpeg(soi, jfif, dqt, sof, dht, scan, eoi)
        assertFailsWith<IllegalArgumentException> { Jpeg.ohneMetadaten(ByteArray(0)) }
        assertFailsWith<IllegalArgumentException> { Jpeg.ohneMetadaten("GIF89a".encodeToByteArray()) }
        // ohne Ende
        assertFailsWith<IllegalArgumentException> { Jpeg.ohneMetadaten(gut.copyOf(gut.size - 2)) }
        // Länge über das Ende hinaus
        assertFailsWith<IllegalArgumentException> { Jpeg.ohneMetadaten(jpeg(soi, byteArrayOf(0xFF.toByte(), 0xE1.toByte(), 0x7F, 0x00, 1, 2))) }
        // Länge kleiner als 2
        assertFailsWith<IllegalArgumentException> { Jpeg.ohneMetadaten(jpeg(soi, byteArrayOf(0xFF.toByte(), 0xDB.toByte(), 0, 1), scan, eoi)) }
        // Abschnitt beginnt nicht mit 0xFF
        assertFailsWith<IllegalArgumentException> { Jpeg.ohneMetadaten(jpeg(soi, byteArrayOf(0x00), dqt, scan, eoi)) }
        // zweiter Anfang
        assertFailsWith<IllegalArgumentException> { Jpeg.ohneMetadaten(jpeg(soi, soi, scan, eoi)) }
    }

    @Test
    fun zielgroesseVerkleinertNurUndHaeltDasVerhaeltnis() {
        assertEquals(1600 to 1200, Foto.zielgroesse(4000, 3000, 1600))
        assertEquals(900 to 1600, Foto.zielgroesse(2250, 4000, 1600))
        assertEquals(800 to 600, Foto.zielgroesse(800, 600, 1600))
        assertEquals(1600 to 1, Foto.zielgroesse(20000, 3, 1600))
        assertFailsWith<IllegalArgumentException> { Foto.zielgroesse(0, 10, 1600) }
    }

    @Test
    fun nurBilderOhneDateinamenSindFotos() {
        assertTrue(Foto.istFoto("image/jpeg", null))
        assertTrue(Foto.istFoto("image/heic", null))
        assertFalse(Foto.istFoto("image/jpeg", "urlaub.jpg"))
        assertFalse(Foto.istFoto("audio/mp4", null))
        assertFalse(Foto.istFoto("application/pdf", null))
    }
}
