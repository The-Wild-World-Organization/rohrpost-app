package de.m3n5ch.rohrpost.desktop.galerie

import java.io.FilterOutputStream
import java.io.IOException
import java.io.OutputStream
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Ordner und Endung eines Fotos oder Videos, das in die Galerie darf. */
internal data class Galerieziel(val video: Boolean, val mime: String, val endung: String)

/**
 * Was in die Galerie am PC kommt und wie es heißt, dieselben Regeln wie am Handy (`galerie/Galerie.kt` in der
 * Android-App): Fotos (Bild ohne Dateinamen) und Videos (Datei mit Videoart), nur feste Arten, und die ersten Bytes
 * müssen zur Art passen. Der Dateiname kommt nie vom Absender. Alles andere bleibt verschlüsselt in Rohrpost.
 */
internal object Galerie {
    private val BILDARTEN = mapOf(
        "image/jpeg" to "jpg", "image/png" to "png", "image/webp" to "webp",
        "image/heic" to "heic", "image/heif" to "heif", "image/gif" to "gif",
    )
    private val VIDEOARTEN = mapOf(
        "video/mp4" to "mp4", "video/3gpp" to "3gp", "video/webm" to "webm",
        "video/quicktime" to "mov", "video/x-matroska" to "mkv",
    )
    private val ZEIT = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss", Locale.ROOT)

    /** Wohin ein Anhang gehört, `null` wenn er in Rohrpost bleibt. [art] ist die Angabe des Absenders. */
    fun ziel(art: String, name: String?): Galerieziel? {
        val a = art.substringBefore(';').trim().lowercase(Locale.ROOT)
        if (name == null) return BILDARTEN[a]?.let { Galerieziel(false, a, it) }
        return VIDEOARTEN[a]?.let { Galerieziel(true, a, it) }
    }

    /** `Rohrpost_<Datum>_<Uhrzeit>_<8 Zeichen Kennung>.<Endung>`, Zeit ist die Sendezeit der Nachricht. */
    fun dateiname(zeit: Long, kennung: String, endung: String, zone: ZoneId = ZoneId.systemDefault()): String =
        "Rohrpost_${ZEIT.format(Instant.ofEpochMilli(zeit).atZone(zone))}_${kennung.take(8)}.$endung"

    /** So viele Bytes vom Anfang braucht [kopfPasst]. */
    const val KOPF = 12

    fun kopfPasst(kopf: ByteArray, mime: String): Boolean {
        if (kopf.size < KOPF) return false
        fun ist(ab: Int, vararg b: Int) = b.indices.all { kopf[ab + it] == b[it].toByte() }
        fun text(ab: Int, t: String) = t.indices.all { kopf[ab + it] == t[it].code.toByte() }
        return when (mime) {
            "image/jpeg" -> ist(0, 0xFF, 0xD8, 0xFF)
            "image/png" -> ist(0, 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
            "image/webp" -> text(0, "RIFF") && text(8, "WEBP")
            "image/gif" -> text(0, "GIF87a") || text(0, "GIF89a")
            "image/heic", "image/heif", "video/mp4", "video/3gpp", "video/quicktime" -> text(4, "ftyp")
            "video/webm", "video/x-matroska" -> ist(0, 0x1A, 0x45, 0xDF, 0xA3)
            else -> false
        }
    }
}

/** Der Inhalt ist nicht, was die angegebene Art verspricht. Ein neuer Versuch ändert daran nichts. */
internal class Artfehler : IOException("Art passt nicht")

/** Lässt nur durch, was mit der Signatur der Art beginnt ([Galerie.kopfPasst]), sonst wirft er [Artfehler]. */
internal class Kopfpruefer(aus: OutputStream, private val mime: String) : FilterOutputStream(aus) {
    private val kopf = ByteArray(Galerie.KOPF)
    private var gelesen = 0

    override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

    override fun write(b: ByteArray, off: Int, len: Int) {
        var o = off
        var l = len
        if (gelesen < kopf.size) {
            val n = minOf(l, kopf.size - gelesen)
            System.arraycopy(b, o, kopf, gelesen, n)
            gelesen += n
            o += n
            l -= n
            if (gelesen < kopf.size) return
            if (!Galerie.kopfPasst(kopf, mime)) throw Artfehler()
            out.write(kopf)
        }
        if (l > 0) out.write(b, o, l)
    }

    /** Nach dem letzten Byte: Kürzer als der Kopf ist kein Bild und kein Video. */
    fun fertig() {
        if (gelesen < kopf.size) throw Artfehler()
        flush()
    }
}
