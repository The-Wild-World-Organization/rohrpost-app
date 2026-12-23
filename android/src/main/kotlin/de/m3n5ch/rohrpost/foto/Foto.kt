package de.m3n5ch.rohrpost.foto

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Fotos für Rohrpost (seit M6b): verkleinern, drehen, als schlichtes JPEG ohne Metadaten neu schreiben, und
 * angekommene Fotos verkleinert zum Zeigen lesen. Alles im Arbeitsspeicher, nichts landet unverschlüsselt in
 * einer Datei (AGENTS.md, Regel 5). Langsam, deshalb nie auf dem Faden der Oberfläche aufrufen.
 */
object Foto {
    /** MIME-Typ jedes gesendeten Fotos. */
    const val ART = "image/jpeg"

    /** Längste Kante eines gesendeten Fotos. Reicht für das Handy und hält Fotos bei einigen hundert KB. */
    const val KANTE = 1600

    /** Längste Kante der kleinen Kacheln, wenn die Vorschau mehrere Fotos zeigt (nur zum Ansehen, nicht zum Senden). */
    const val KACHEL = 480

    /** So viele Fotos lassen sich auf einmal aussuchen und schicken (wie „Teilen“ mit bis zu 10 Dateien). */
    const val MAX_FOTOS = 10

    /** JPEG-Qualität, wie sie Messenger üblicherweise nehmen. */
    const val QUALITAET = 82

    /** Mehr Bildpunkte liest Rohrpost aus keinem Bild, egal was der Kopf verspricht (etwa 16.000 × 12.000). */
    private const val PUNKTE_MAX = 200_000_000L

    /** Größe, auf die ein Bild von [breite] × [hoehe] verkleinert wird: längste Kante höchstens [kante], nie größer. */
    fun zielgroesse(breite: Int, hoehe: Int, kante: Int): Pair<Int, Int> {
        require(breite > 0 && hoehe > 0 && kante > 0) { "Größe ungültig" }
        val laengste = max(breite, hoehe)
        if (laengste <= kante) return breite to hoehe
        val faktor = kante.toDouble() / laengste
        return (breite * faktor).roundToInt().coerceAtLeast(1) to (hoehe * faktor).roundToInt().coerceAtLeast(1)
    }

    /** Ob ein Anhang als Foto gezeigt wird: ein Bild ohne Dateinamen (Dateien kommen mit M6d und tragen einen). */
    fun istFoto(art: String, name: String?): Boolean = name == null && art.startsWith("image/")

    /** Ein Bild aus der Bildauswahl von Android. Android dreht es dabei nach seinen EXIF-Angaben richtig. */
    fun ausAuswahl(kontext: Context, uri: Uri): ByteArray =
        jpeg(lesen(ImageDecoder.createSource(kontext.contentResolver, uri), KANTE))

    /** Ein Bild der Kamera, [drehung] im Uhrzeigersinn in Grad (aus CameraX). */
    fun ausKamera(bild: Bitmap, drehung: Int): ByteArray {
        val (b, h) = zielgroesse(bild.width, bild.height, KANTE)
        val matrix = Matrix().apply {
            postScale(b.toFloat() / bild.width, h.toFloat() / bild.height)
            postRotate(drehung.toFloat())
        }
        val gedreht = Bitmap.createBitmap(bild, 0, 0, bild.width, bild.height, matrix, true)
        return try {
            jpeg(gedreht)
        } finally {
            if (gedreht !== bild) gedreht.recycle()
        }
    }

    /** Ein Foto aus dem Verlauf zum Zeigen, längste Kante höchstens [kante]. */
    fun zeigen(bytes: ByteArray, kante: Int): Bitmap = lesen(ImageDecoder.createSource(ByteBuffer.wrap(bytes)), kante)

    private fun lesen(quelle: ImageDecoder.Source, kante: Int): Bitmap = ImageDecoder.decodeBitmap(quelle) { decoder, info, _ ->
        val breite = info.size.width
        val hoehe = info.size.height
        require(breite > 0 && hoehe > 0 && breite.toLong() * hoehe <= PUNKTE_MAX) { "Bild zu groß" }
        val (b, h) = zielgroesse(breite, hoehe, kante)
        decoder.setTargetSize(b, h)
        // sRGB, damit beim Schreiben kein Farbprofil nötig ist (es würde ohnehin entfernt).
        decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        // Bewegte Bilder (GIF, WebP) zeigen nur das erste Bild.
    }

    private fun jpeg(bild: Bitmap): ByteArray {
        val aus = ByteArrayOutputStream(256 * 1024)
        check(bild.compress(Bitmap.CompressFormat.JPEG, QUALITAET, aus)) { "JPEG ließ sich nicht schreiben" }
        return Jpeg.ohneMetadaten(aus.toByteArray())
    }
}
