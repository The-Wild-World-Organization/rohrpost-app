package de.m3n5ch.rohrpost.galerie

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import java.io.FilterOutputStream
import java.io.IOException
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Wohin ein Medium in der Galerie kommt (seit dem Paket „Fotos und Videos in der Galerie“). */
enum class Medienart { BILD, VIDEO }

/** Ordner, Art und Endung eines Fotos oder Videos, das in die Galerie darf. */
data class Galerieziel(val medienart: Medienart, val mime: String, val endung: String)

/**
 * Fotos und Videos aus Rohrpost, gesendet und empfangen, landen von selbst in eigenen Ordnern der Galerie
 * (Entscheidung des Eigentümers vom 08.12.2026): `Pictures/Rohrpost Bilder` und `Movies/Rohrpost Videos`, damit
 * die Fotos-App sie zeigt und sichern kann. Sprachnachrichten und Dateien bleiben verschlüsselt in der App.
 *
 * Nur bekannte Arten, und die ersten Bytes müssen zur Art passen ([kopfPasst]). Der Dateiname kommt nie vom
 * Absender: `Rohrpost_<Datum>_<Uhrzeit>_<Kennung>.<Endung>`, Zeit ist der Eingang auf diesem Handy, die Endung
 * folgt der Art. Geschrieben wird über den MediaStore von Android, ohne Berechtigung.
 */
object Galerie {
    const val BILDER = "Rohrpost Bilder"
    const val VIDEOS = "Rohrpost Videos"

    private val BILDARTEN = mapOf(
        "image/jpeg" to "jpg",
        "image/png" to "png",
        "image/webp" to "webp",
        "image/heic" to "heic",
        "image/heif" to "heif",
        "image/gif" to "gif",
    )

    private val VIDEOARTEN = mapOf(
        "video/mp4" to "mp4",
        "video/3gpp" to "3gp",
        "video/webm" to "webm",
        "video/quicktime" to "mov",
        "video/x-matroska" to "mkv",
    )

    /**
     * Ob ein Anhang in die Galerie kommt: Fotos (Anhang mit Bildart ohne Dateinamen, wie `Foto.istFoto`) und
     * Videos (Datei mit Videoart). Unbekannte Arten bleiben in der App. [art] ist die Angabe des Absenders.
     */
    fun ziel(art: String, name: String?): Galerieziel? {
        val a = art.substringBefore(';').trim().lowercase(Locale.ROOT)
        if (name == null) return BILDARTEN[a]?.let { Galerieziel(Medienart.BILD, a, it) }
        return VIDEOARTEN[a]?.let { Galerieziel(Medienart.VIDEO, a, it) }
    }

    /** Dateiname aus Zeit und den ersten 8 Zeichen der Kennung der Nachricht (nicht geheim, macht ihn eindeutig). */
    fun dateiname(zeit: Long, kennung: String, endung: String): String {
        val uhr = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(Date(zeit))
        return "Rohrpost_${uhr}_${kennung.take(8)}.$endung"
    }

    /** So viele Bytes vom Anfang braucht [kopfPasst]. */
    const val KOPF = 12

    /**
     * Ob die ersten Bytes zur angegebenen Art passen (Signaturen der Formate), damit nichts anderes unter einem
     * Bild- oder Videonamen in die Galerie kommt.
     */
    fun kopfPasst(kopf: ByteArray, mime: String): Boolean {
        if (kopf.size < KOPF) return false
        fun ist(ab: Int, vararg b: Int) = b.indices.all { kopf[ab + it] == b[it].toByte() }
        fun text(ab: Int, t: String) = t.indices.all { kopf[ab + it] == t[it].code.toByte() }
        val ftyp = text(4, "ftyp")
        return when (mime) {
            "image/jpeg" -> ist(0, 0xFF, 0xD8, 0xFF)
            "image/png" -> ist(0, 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
            "image/webp" -> text(0, "RIFF") && text(8, "WEBP")
            "image/gif" -> text(0, "GIF87a") || text(0, "GIF89a")
            "image/heic", "image/heif", "video/mp4", "video/3gpp", "video/quicktime" -> ftyp
            "video/webm", "video/x-matroska" -> ist(0, 0x1A, 0x45, 0xDF, 0xA3)
            else -> false
        }
    }

    /** Ordner unter dem gemeinsamen Speicher, wie der MediaStore ihn als `RELATIVE_PATH` will. */
    fun ordner(medienart: Medienart): String = when (medienart) {
        Medienart.BILD -> Environment.DIRECTORY_PICTURES + "/" + BILDER
        Medienart.VIDEO -> Environment.DIRECTORY_MOVIES + "/" + VIDEOS
    }

    /**
     * Legt ein Medium in die Galerie. [schreiben] bekommt den Strom der neuen Datei und schreibt den geprüft
     * entschlüsselten Inhalt hinein, passt der Anfang nicht zur Art, bricht es ab. [fertig] merkt sich das Ablegen,
     * bevor die Datei sichtbar wird, damit kein Absturz dazwischen sie doppelt ablegt. Bis dahin ist sie für andere
     * Apps unsichtbar (`IS_PENDING`), scheitert etwas, verschwindet sie wieder. `true` heißt abgelegt.
     */
    fun ablegen(
        kontext: Context,
        ziel: Galerieziel,
        zeit: Long,
        kennung: String,
        schreiben: (OutputStream) -> Unit,
        fertig: () -> Unit,
    ): Boolean {
        val aufloeser = kontext.contentResolver
        val sammlung: Uri = when (ziel.medienart) {
            Medienart.BILD -> MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            Medienart.VIDEO -> MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        }
        val werte = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, dateiname(zeit, kennung, ziel.endung))
            put(MediaStore.MediaColumns.MIME_TYPE, ziel.mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, ordner(ziel.medienart))
            put(MediaStore.MediaColumns.DATE_TAKEN, zeit)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = try {
            aufloeser.insert(sammlung, werte)
        } catch (_: Exception) {
            null
        } ?: return false
        return try {
            val aus = aufloeser.openOutputStream(uri, "w") ?: throw IllegalStateException()
            Kopfpruefer(aus, ziel.mime).use(schreiben)
            fertig()
            aufloeser.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            true
        } catch (_: Exception) {
            // ohne Einzelheiten (Regel 4): Speicher voll, Prüfsumme oder MAC falsch
            try {
                aufloeser.delete(uri, null, null)
            } catch (_: Exception) {
                // bewusst still, Android räumt unfertige Dateien selbst nach einer Woche weg
            }
            false
        }
    }
}

/** Lässt nur durch, was mit der Signatur der Art beginnt ([Galerie.kopfPasst]), sonst wirft er. */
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
            if (!Galerie.kopfPasst(kopf, mime)) throw IOException("Art passt nicht")
            out.write(kopf)
        }
        if (l > 0) out.write(b, o, l)
    }

    override fun close() {
        // Kürzer als der Kopf: nichts geschrieben, und so bleibt es (ablegen löscht die leere Datei).
        val passt = gelesen == kopf.size
        super.close()
        if (!passt) throw IOException("zu kurz")
    }
}
