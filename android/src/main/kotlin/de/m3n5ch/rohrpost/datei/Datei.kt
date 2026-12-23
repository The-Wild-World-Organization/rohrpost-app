package de.m3n5ch.rohrpost.datei

import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

/**
 * Dateien (seit M6d): alles, was weder Foto noch Sprachnachricht ist. Eine Datei trägt immer einen Namen, daran
 * erkennt die App sie ([de.m3n5ch.rohrpost.foto.Foto.istFoto], [de.m3n5ch.rohrpost.sprache.Sprache.istSprache]).
 * Rohrpost öffnet Dateien nicht selbst, es legt sie nur über den Dateidialog von Android dort ab, wo der Mensch
 * es will. Auf dem Handy liegen sie wie jeder Anhang nur verschlüsselt (AGENTS.md, Regel 5).
 */
object Datei {
    /** Höchstens so viele Dateien auf einmal über „Teilen“. */
    const val MAX_TEILEN = 10

    /** Name, wenn die andere App keinen nennt. */
    const val OHNE_NAMEN = "Datei"

    /** Art, wenn die andere App keine oder eine ungültige nennt. */
    const val UNBEKANNT = "application/octet-stream"

    private const val MAX_NAME_BYTES = 255
    private const val MAX_ART_BYTES = 128
    private val ART = Regex("[a-z0-9][a-z0-9!#$&^_.+-]{0,63}/[a-z0-9][a-z0-9!#$&^_.+-]{0,63}")

    /**
     * Ein Dateiname, wie Rohrpost ihn schickt, zeigt und zum Speichern vorschlägt: ohne Pfad, ohne Steuer- und
     * Formatzeichen (darunter die Umkehr der Schreibrichtung, mit der `rechnung‮fdp.exe` wie `rechnung.exe…`
     * aussähe), höchstens 255 Bytes in UTF-8, die Endung bleibt dabei. `null`, wenn nichts übrig bleibt.
     */
    fun name(roh: String?): String? {
        if (roh == null) return null
        val ohnePfad = roh.substringAfterLast('/').substringAfterLast('\\')
        val sauber = buildString {
            var i = 0
            while (i < ohnePfad.length) {
                val c = ohnePfad.codePointAt(i)
                i += Character.charCount(c)
                val typ = Character.getType(c)
                if (Character.isISOControl(c) || typ == Character.FORMAT.toInt() || typ == Character.SURROGATE.toInt() ||
                    typ == Character.LINE_SEPARATOR.toInt() || typ == Character.PARAGRAPH_SEPARATOR.toInt()
                ) {
                    continue
                }
                appendCodePoint(c)
            }
        }.trim().trimStart('.').trim()
        if (sauber.isEmpty()) return null
        return kuerzen(sauber)
    }

    /** Kürzt auf [MAX_NAME_BYTES] Bytes, ohne ein Zeichen zu zerschneiden, und behält eine kurze Endung. */
    private fun kuerzen(name: String): String {
        if (name.encodeToByteArray().size <= MAX_NAME_BYTES) return name
        val punkt = name.lastIndexOf('.')
        val endung = if (punkt > 0 && name.length - punkt <= 16) name.substring(punkt) else ""
        val budget = MAX_NAME_BYTES - endung.encodeToByteArray().size
        val vorne = StringBuilder()
        var bytes = 0
        var i = 0
        val stamm = name.substring(0, name.length - endung.length)
        while (i < stamm.length) {
            val c = stamm.codePointAt(i)
            val laenge = String(Character.toChars(c)).encodeToByteArray().size
            if (bytes + laenge > budget) break
            vorne.appendCodePoint(c)
            bytes += laenge
            i += Character.charCount(c)
        }
        return vorne.toString() + endung
    }

    /** Der MIME-Typ laut der anderen App, klein geschrieben, ohne Parameter. Alles Fremde wird [UNBEKANNT]. */
    fun art(roh: String?): String {
        val a = roh?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT) ?: return UNBEKANNT
        return if (a.length <= MAX_ART_BYTES && ART.matches(a)) a else UNBEKANNT
    }

    /**
     * Ob ein geteiltes Bild als Foto geht (verkleinert, ohne Metadaten) statt als Datei. Nur gewöhnliche Fotos,
     * keine bewegten GIFs und keine Zeichnungen (SVG).
     */
    fun alsFoto(art: String): Boolean = art in FOTOARTEN

    private val FOTOARTEN = setOf("image/jpeg", "image/png", "image/webp", "image/heic", "image/heif")

    /**
     * Ob Rohrpost eine Adresse aus „Teilen“ oder dem Dateidialog lesen darf: nur `content://` einer anderen App.
     * Nie `file://` und nie ein Anbieter der App selbst, sonst könnte eine fremde App Rohrpost dazu bringen,
     * die eigene Ablage zu verschicken.
     */
    fun erlaubt(schema: String?, anbieter: String?, eigenesPaket: String): Boolean {
        if (schema == null || !schema.equals("content", ignoreCase = true)) return false
        if (anbieter.isNullOrEmpty()) return false
        val a = anbieter.substringAfterLast('@').lowercase(Locale.ROOT)
        val p = eigenesPaket.lowercase(Locale.ROOT)
        return a != p && !a.startsWith("$p.")
    }

    /** Größe zum Lesen, deutsch: `512 Bytes`, `12 KB`, `2,4 MB`, `86 MB`. */
    fun groesse(bytes: Long): String {
        val zahl = DecimalFormat("#,##0.#", DecimalFormatSymbols(Locale.GERMAN))
        return when {
            bytes < 1000 -> "${bytes.coerceAtLeast(0)} Bytes"
            bytes < 999_500 -> "${(bytes + 500) / 1000} KB"
            bytes < 10L * 1000 * 1000 -> "${zahl.format(Math.round(bytes / 100_000.0) / 10.0)} MB"
            bytes < 1000L * 1000 * 1000 -> "${(bytes + 500_000) / 1_000_000} MB"
            else -> "${zahl.format(Math.round(bytes / 100_000_000.0) / 10.0)} GB"
        }
    }
}
