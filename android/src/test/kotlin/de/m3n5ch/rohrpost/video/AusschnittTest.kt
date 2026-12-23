package de.m3n5ch.rohrpost.video

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Ein Kamerabild 4 × 2, jedes Pixel trägt seine Stelle im Puffer. Die Mitte als Quadrat ist
 * `[[1, 2], [5, 6]]`, gedreht im Uhrzeigersinn von Hand ausgerechnet.
 */
class AusschnittTest {
    private val bild = ByteArray(8) { it.toByte() }

    private fun video(drehung: Int, spiegeln: Boolean = false): List<Int> {
        val a = Ausschnitt(2, 4, 2, drehung, spiegeln, zeile = 4, schritt = 1)
        val aus = ByteArray(4)
        a.kopieren(bild, bild.size, aus)
        return aus.map { it.toInt() }
    }

    @Test
    fun ohneDrehungDieMitte() = assertContentEquals(listOf(1, 2, 5, 6), video(0))

    @Test
    fun um90Grad() = assertContentEquals(listOf(5, 1, 6, 2), video(90))

    @Test
    fun um180Grad() = assertContentEquals(listOf(6, 5, 2, 1), video(180))

    @Test
    fun um270Grad() = assertContentEquals(listOf(2, 6, 1, 5), video(270))

    @Test
    fun gespiegeltWieDieVorschauVorn() {
        assertContentEquals(listOf(2, 1, 6, 5), video(0, spiegeln = true))
        assertContentEquals(listOf(1, 5, 2, 6), video(90, spiegeln = true))
        assertContentEquals(listOf(6, 2, 5, 1), video(270, spiegeln = true))
    }

    @Test
    fun abstaendeImPuffer() {
        // Farbebene mit zwei Bytes je Pixel (NV21/NV12) und längerer Zeile: Stelle = y * 8 + x * 2.
        val a = Ausschnitt(2, 4, 2, 0, false, zeile = 8, schritt = 2)
        assertContentEquals(intArrayOf(2, 4, 10, 12), a.stellen)
    }

    @Test
    fun zuGrossOderSchief() {
        assertFailsWith<IllegalArgumentException> { Ausschnitt(3, 4, 2, 0, false, 4, 1) }
        assertFailsWith<IllegalArgumentException> { Ausschnitt(2, 4, 2, 45, false, 4, 1) }
    }

    @Test
    fun kurzerPufferGibtSchwarzStattAbsturz() {
        val a = Ausschnitt(2, 4, 2, 0, false, zeile = 4, schritt = 1)
        val aus = ByteArray(4) { 9 }
        a.kopieren(ByteArray(3) { 7 }, 3, aus)
        assertContentEquals(byteArrayOf(7, 7, 0, 0), aus)
        // Ein längerer, wiederverwendeter Puffer zählt nur bis zur gültigen Länge.
        a.kopieren(ByteArray(8) { 7 }, 3, aus)
        assertContentEquals(byteArrayOf(7, 7, 0, 0), aus)
    }

    @Test
    fun videonotizNurOhneDateinamen() {
        assertTrue(Video.istVideonotiz("video/mp4", null))
        assertFalse(Video.istVideonotiz("video/mp4", "urlaub.mp4"))
        assertFalse(Video.istVideonotiz("audio/aac", null))
    }
}
