package de.m3n5ch.rohrpost.server

import java.nio.file.Files
import java.nio.file.Path

/**
 * Datenschutzerklärung (`/datenschutz`) und Konto löschen (`/konto-loeschen`) für Google Play (Paket „Store-reif“):
 * feste Seiten im Design der Infoseite (`web/datenschutz.html`, `web/konto-loeschen.html`, `hilfe.css`), ohne Skript,
 * ohne Anmeldung. Wer den Server betreibt, steht nicht im Repo (Regel 7), sondern in der Datei aus
 * `ROHRPOST_BETREIBER_DATEI` (liegt nur auf dem Server): höchstens [ZEILEN] Zeilen mit höchstens [ZEICHEN] Zeichen, ohne
 * Steuerzeichen, etwa Name, Anschrift und E-Mail. Jede Zeile wird für HTML maskiert. Ohne Datei sagen die Seiten,
 * dass die Angaben fehlen.
 */
internal object Rechtliches {
    private const val PLATZHALTER = "<!-- BETREIBER -->"
    const val ZEILEN = 8
    const val ZEICHEN = 120

    private fun datei(name: String): String =
        checkNotNull(Rechtliches::class.java.getResourceAsStream("/web/$name")) { "Datei fehlt" }.use { String(it.readBytes(), Charsets.UTF_8) }

    /** Liest die Zeilen des Betreibers aus [text], `null`, wenn die Form nicht passt. */
    fun betreiber(text: String): List<String>? {
        // Ein BOM am Anfang (manche Editoren unter Windows) zählt nicht als Formatzeichen der ersten Zeile.
        val zeilen = text.removePrefix("\uFEFF").replace("\r\n", "\n").lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (zeilen.isEmpty() || zeilen.size > ZEILEN) return null
        if (zeilen.any { z -> z.length > ZEICHEN || z.any { Character.isISOControl(it) || Character.getType(it) == Character.FORMAT.toInt() } }) return null
        return zeilen
    }

    /** Liest [pfad] wie [betreiber], `null` ohne Datei oder bei falscher Form. */
    fun betreiberAus(pfad: Path): List<String>? = runCatching { betreiber(Files.readString(pfad)) }.getOrNull()

    fun datenschutz(betreiber: List<String>?): String = einsetzen(datei("datenschutz.html"), betreiber)

    fun kontoLoeschen(betreiber: List<String>?): String = einsetzen(datei("konto-loeschen.html"), betreiber)

    /** Regeln für Inhalte und wie man etwas meldet (Microsoft Store, Richtlinie 11.12). */
    fun regeln(betreiber: List<String>?): String = einsetzen(datei("regeln.html"), betreiber)

    private fun einsetzen(vorlage: String, betreiber: List<String>?): String {
        check(vorlage.split(PLATZHALTER).size == 2) { "Platzhalter fehlt" }
        val block = if (betreiber == null) {
            "<p class=\"betreiber leise\">Die Angaben zum Betreiber fehlen hier noch. Frag die Person, die dich eingeladen hat.</p>"
        } else {
            "<address class=\"betreiber\">" + betreiber.joinToString("<br>\n") { maskiert(it) } + "</address>"
        }
        return vorlage.replace(PLATZHALTER, block)
    }

    internal fun maskiert(text: String): String = buildString {
        for (c in text) {
            when (c) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&#39;")
                else -> append(c)
            }
        }
    }
}
