package de.m3n5ch.rohrpost.foto

import java.io.ByteArrayOutputStream

/**
 * Entfernt aus einem JPEG alles, was nicht zum Bild gehört (seit M6b): EXIF und XMP (APP1, darin Ort, Zeit,
 * Kamera), ICC-Profile (APP2), alle anderen APPn-Abschnitte und Kommentare (COM). Übrig bleiben nur die
 * Abschnitte, die ein Decoder braucht, und ein schlichter JFIF-Kopf ohne Vorschaubild.
 *
 * Android schreibt mit `Bitmap.compress` ohnehin keine Ortsangaben. Das hier ist die zweite Sicherung, damit
 * nie etwas von der Kamera oder aus der Galerie mitreist, auch wenn sich das Verhalten von Android ändert.
 * Ein JPEG, das sich nicht sauber lesen lässt, wird abgelehnt statt halb bereinigt.
 */
object Jpeg {
    /** Liefert das bereinigte JPEG. Wirft [IllegalArgumentException], wenn [bytes] kein vollständiges JPEG ist. */
    fun ohneMetadaten(bytes: ByteArray): ByteArray {
        require(bytes.size >= 4 && u(bytes, 0) == 0xFF && u(bytes, 1) == SOI) { "Kein JPEG" }
        val aus = ByteArrayOutputStream(bytes.size)
        aus.write(0xFF)
        aus.write(SOI)
        var i = 2
        while (true) {
            require(i < bytes.size && u(bytes, i) == 0xFF) { "JPEG kaputt" }
            // Füllbytes 0xFF vor einem Marker sind erlaubt.
            while (i < bytes.size && u(bytes, i) == 0xFF) i++
            require(i < bytes.size) { "JPEG kaputt" }
            val marker = u(bytes, i)
            i++
            require(marker != SOI && marker != 0x00) { "JPEG kaputt" }
            if (marker == EOI) {
                aus.write(0xFF)
                aus.write(EOI)
                return aus.toByteArray()
            }
            if (marker in 0xD0..0xD7 || marker == 0x01) {
                // Ohne Länge, vor dem Bildteil eigentlich nicht üblich, aber gültig.
                aus.write(0xFF)
                aus.write(marker)
                continue
            }
            require(i + 2 <= bytes.size) { "JPEG kaputt" }
            val laenge = (u(bytes, i) shl 8) or u(bytes, i + 1)
            require(laenge >= 2 && i + laenge <= bytes.size) { "JPEG kaputt" }
            if (marker == SOS) {
                // Ab hier kommen die Bilddaten bis zum Ende. Sie enthalten keine Abschnitte mit Metadaten mehr.
                require(bytes.size >= 2 && u(bytes, bytes.size - 2) == 0xFF && u(bytes, bytes.size - 1) == EOI) { "JPEG unvollständig" }
                aus.write(0xFF)
                aus.write(marker)
                aus.write(bytes, i, bytes.size - i)
                return aus.toByteArray()
            }
            if (behalten(marker, bytes, i, laenge)) {
                aus.write(0xFF)
                aus.write(marker)
                aus.write(bytes, i, laenge)
            }
            i += laenge
        }
    }

    /** Ob [bytes] keinen Abschnitt mehr enthält, den [ohneMetadaten] entfernt (für Tests und als Gegenprobe). */
    fun istSauber(bytes: ByteArray): Boolean = runCatching { ohneMetadaten(bytes).contentEquals(bytes) }.getOrDefault(false)

    private fun behalten(marker: Int, bytes: ByteArray, start: Int, laenge: Int): Boolean = when {
        // JFIF-Kopf nur ohne Vorschaubild: genau 16 Bytes, „JFIF\0“, Vorschau 0 × 0.
        marker == APP0 -> laenge == 16 && JFIF.indices.all { bytes[start + 2 + it] == JFIF[it] } &&
            bytes[start + 14] == 0.toByte() && bytes[start + 15] == 0.toByte()
        marker in 0xE1..0xEF -> false
        marker == COM -> false
        else -> true
    }

    private fun u(b: ByteArray, i: Int) = b[i].toInt() and 0xFF

    private const val SOI = 0xD8
    private const val EOI = 0xD9
    private const val SOS = 0xDA
    private const val APP0 = 0xE0
    private const val COM = 0xFE
    private val JFIF = byteArrayOf(0x4A, 0x46, 0x49, 0x46, 0x00)
}
