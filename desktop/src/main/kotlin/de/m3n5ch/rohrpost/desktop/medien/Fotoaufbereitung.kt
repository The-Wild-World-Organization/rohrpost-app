package de.m3n5ch.rohrpost.desktop.medien

import org.jetbrains.skia.Codec
import org.jetbrains.skia.Data
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.EncodedOrigin
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.Matrix33
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface

/**
 * Ein Bild vom PC als Foto, wie das Handy es aus „Fotos aussuchen“ schickt (`android/…/foto/Foto.kt`): JPEG,
 * längste Kante höchstens [KANTE], aufrecht gedreht nach der EXIF-Angabe, ohne Metadaten (Ort, Kamera, Zeit), weil
 * nur die Bildpunkte neu kodiert werden. So zeigen es auch ältere App-Fassungen als Foto.
 */
internal object Fotoaufbereitung {
    /** Wie `Foto.KANTE` und `Foto.QUALITAET` am Handy. */
    const val KANTE = 1600
    const val QUALITAET = 82
    const val ART = "image/jpeg"

    /** Mehr Bildpunkte liest der PC nicht (wie `Foto.PUNKTE_MAX` am Handy), sonst geht das Bild als Datei. */
    private const val PUNKTE_MAX = 200_000_000L

    /** Das Foto als JPEG, oder `null`, wenn sich die Bytes nicht als Bild lesen lassen (dann geht es als Datei). */
    fun aufbereiten(bytes: ByteArray): ByteArray? = runCatching {
        Data.makeFromBytes(bytes).use { daten ->
            Codec.makeFromData(daten).use { codec ->
                require(codec.width.toLong() * codec.height <= PUNKTE_MAX) { "Bild zu groß" }
                val bitmap = codec.readPixels()
                val roh = Image.makeFromBitmap(bitmap)
                try {
                    aufrecht(roh, codec.encodedOrigin)
                } finally {
                    roh.close()
                    bitmap.close()
                }
            }
        }
    }.getOrNull()

    private fun aufrecht(roh: Image, herkunft: EncodedOrigin): ByteArray {
        val dreht = herkunft.swapsWidthHeight()
        val breit = if (dreht) roh.height else roh.width
        val hoch = if (dreht) roh.width else roh.height
        val (b, h) = zielgroesse(breit, hoch, KANTE)
        val flaeche = Surface.makeRasterN32Premul(b, h)
        try {
            val leinwand = flaeche.canvas
            // Erst auf die Zielgröße (in aufrechten Maßen), dann die EXIF-Drehung auf die rohen Maße.
            leinwand.scale(b.toFloat() / breit, h.toFloat() / hoch)
            leinwand.concat(ausrichtung(herkunft, roh.width.toFloat(), roh.height.toFloat()))
            leinwand.drawImageRect(
                roh,
                Rect.makeWH(roh.width.toFloat(), roh.height.toFloat()),
                Rect.makeWH(roh.width.toFloat(), roh.height.toFloat()),
                FilterMipmap(FilterMode.LINEAR, MipmapMode.LINEAR),
                null,
                true,
            )
            val bild = flaeche.makeImageSnapshot()
            try {
                return bild.encodeToData(EncodedImageFormat.JPEG, QUALITAET)!!.use { it.bytes }
            } finally {
                bild.close()
            }
        } finally {
            flaeche.close()
        }
    }

    /**
     * Bildet die rohen Bildpunkte ([w]×[h]) auf das aufrechte Bild ab, je EXIF-Ausrichtung. Selbst gerechnet, weil
     * `EncodedOrigin.toMatrix` aus Skiko bei den Drehungen danebenliegt (`MedienTest` prüft alle acht).
     */
    internal fun ausrichtung(herkunft: EncodedOrigin, w: Float, h: Float): Matrix33 = when (herkunft) {
        EncodedOrigin.TOP_LEFT, EncodedOrigin.UNUSED -> Matrix33.IDENTITY
        EncodedOrigin.TOP_RIGHT -> Matrix33(-1f, 0f, w, 0f, 1f, 0f, 0f, 0f, 1f)
        EncodedOrigin.BOTTOM_RIGHT -> Matrix33(-1f, 0f, w, 0f, -1f, h, 0f, 0f, 1f)
        EncodedOrigin.BOTTOM_LEFT -> Matrix33(1f, 0f, 0f, 0f, -1f, h, 0f, 0f, 1f)
        EncodedOrigin.LEFT_TOP -> Matrix33(0f, 1f, 0f, 1f, 0f, 0f, 0f, 0f, 1f)
        EncodedOrigin.RIGHT_TOP -> Matrix33(0f, -1f, h, 1f, 0f, 0f, 0f, 0f, 1f)
        EncodedOrigin.RIGHT_BOTTOM -> Matrix33(0f, -1f, h, -1f, 0f, w, 0f, 0f, 1f)
        EncodedOrigin.LEFT_BOTTOM -> Matrix33(0f, 1f, 0f, -1f, 0f, w, 0f, 0f, 1f)
    }

    /** Maße mit längster Kante höchstens [kante], nie vergrößert, nie unter 1. */
    fun zielgroesse(breit: Int, hoch: Int, kante: Int): Pair<Int, Int> {
        val laengste = maxOf(breit, hoch)
        if (laengste <= kante) return breit to hoch
        val f = kante.toDouble() / laengste
        return maxOf(1, Math.round(breit * f).toInt()) to maxOf(1, Math.round(hoch * f).toInt())
    }
}
