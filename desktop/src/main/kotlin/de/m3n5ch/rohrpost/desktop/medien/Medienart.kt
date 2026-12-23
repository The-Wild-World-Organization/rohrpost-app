package de.m3n5ch.rohrpost.desktop.medien

/**
 * Was eine Datei ist, erkannt an ihren ersten Bytes statt an der Endung: Windows kennt nicht jede Endung, und eine
 * Endung kann lügen. Ohne Oberfläche testbar (`MedienartTest`, Testvektoren aus echten Dateiköpfen).
 */
internal enum class Medienart(val mime: String) {
    JPEG("image/jpeg"),
    PNG("image/png"),
    GIF("image/gif"),
    WEBP("image/webp"),
    BMP("image/bmp"),
    HEIC("image/heic"),
    AVIF("image/avif"),
    MP4("video/mp4"),
    MOV("video/quicktime"),
    GP3("video/3gpp"),
    WEBM("video/webm"),
    MKV("video/x-matroska"),
    AVI("video/x-msvideo"),
    ;

    val bild: Boolean get() = mime.startsWith("image/")
    val video: Boolean get() = mime.startsWith("video/")

    /** Als Foto (verkleinert, ohne Metadaten) schicken? Bewegte GIFs und HEIC (kann Skia nicht lesen) bleiben Dateien. */
    val alsFoto: Boolean get() = this == JPEG || this == PNG || this == WEBP || this == BMP

    companion object {
        /** So viele Bytes vom Anfang reichen zum Erkennen. */
        const val KOPF = 64

        /** Die Art aus dem Anfang einer Datei, `null` wenn sie weder Bild noch Video ist. */
        fun erkennen(kopf: ByteArray): Medienart? {
            fun ist(ab: Int, vararg b: Int) = kopf.size >= ab + b.size && b.indices.all { kopf[ab + it] == b[it].toByte() }
            fun text(ab: Int, t: String) = ist(ab, *t.map { it.code }.toIntArray())
            return when {
                ist(0, 0xFF, 0xD8, 0xFF) -> JPEG
                ist(0, 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) -> PNG
                text(0, "GIF87a") || text(0, "GIF89a") -> GIF
                text(0, "RIFF") && text(8, "WEBP") -> WEBP
                text(0, "RIFF") && text(8, "AVI ") -> AVI
                text(0, "BM") && kopf.size >= 14 && ist(6, 0, 0, 0, 0) -> BMP
                ist(0, 0x1A, 0x45, 0xDF, 0xA3) -> if (enthaelt(kopf, "webm")) WEBM else MKV
                text(4, "ftyp") -> ftyp(String(kopf, 8, minOf(4, kopf.size - 8).coerceAtLeast(0), Charsets.ISO_8859_1))
                else -> null
            }
        }

        /** ISO-Mediendatei (MP4, MOV, HEIC …): die Marke hinter `ftyp`. */
        private fun ftyp(marke: String): Medienart? = when (marke) {
            "heic", "heix", "heim", "heis", "hevc", "hevx", "mif1", "msf1" -> HEIC
            "avif", "avis" -> AVIF
            "qt  " -> MOV
            "3gp4", "3gp5", "3gp6", "3g2a" -> GP3
            "isom", "iso2", "iso4", "iso5", "iso6", "mp41", "mp42", "avc1", "M4V ", "M4VP", "dash", "MSNV", "XAVC", "mmp4" -> MP4
            else -> null
        }

        private fun enthaelt(kopf: ByteArray, t: String): Boolean = String(kopf, Charsets.ISO_8859_1).contains(t)
    }
}
