package de.m3n5ch.rohrpost.video

import android.graphics.Bitmap
import android.media.MediaDataSource
import android.media.MediaMetadataRetriever

/** Das erste Bild einer Videonotiz für Blase und Vorschau, nur im Arbeitsspeicher, nie als Datei. */
object Videobild {
    /** Erstes Bild aus [mp4], höchstens [kante] Pixel breit, sonst `null`. [mp4] bleibt unverändert. */
    fun erstes(mp4: ByteArray, kante: Int): Bitmap? {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(Speicher(mp4))
            val b = r.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: return null
            if (b.width <= kante) {
                b
            } else {
                Bitmap.createScaledBitmap(b, kante, maxOf(1, b.height * kante / b.width), true).also { if (it !== b) b.recycle() }
            }
        } catch (_: Exception) {
            null
        } finally {
            try {
                r.release()
            } catch (_: Exception) {
            }
        }
    }

    /** Liest aus dem Arbeitsspeicher. Überschreibt nichts, [daten] gehört dem Aufrufer. */
    private class Speicher(private val daten: ByteArray) : MediaDataSource() {
        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
            if (position >= daten.size) return -1
            val n = minOf(size.toLong(), daten.size - position).toInt()
            daten.copyInto(buffer, offset, position.toInt(), position.toInt() + n)
            return n
        }

        override fun getSize(): Long = daten.size.toLong()

        override fun close() {}
    }
}
