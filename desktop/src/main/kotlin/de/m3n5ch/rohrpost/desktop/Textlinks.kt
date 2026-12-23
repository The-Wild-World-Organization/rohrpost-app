package de.m3n5ch.rohrpost.desktop

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import java.awt.Desktop
import java.net.URI

/**
 * Webadressen in Nachrichten sind unterstrichen und öffnen sich mit einem Klick im Browser (wie am Handy, Paket
 * „Links antippbar“). Nur http und https, sonst nichts. Rohrpost selbst ruft nichts ab.
 */
internal object Textlinks {
    private const val MAX_TEXT = 20_000
    private val ADRESSE = Regex("""(?i)(?:\bhttps?://|(?<![\w@.\-/])www\.)[^\s<>"]+""")
    private const val ENDZEICHEN = ".,;:!?'»«\"“”‘’…"

    data class Fund(val von: Int, val bis: Int, val adresse: String)

    /** Webadressen im Text, ohne Satzzeichen am Ende; „www.“ bekommt https:// davor. */
    fun finden(text: String): List<Fund> {
        if (text.length > MAX_TEXT) return emptyList()
        return ADRESSE.findAll(text).mapNotNull { m ->
            var s = m.value
            while (s.isNotEmpty()) {
                val letzte = s.last()
                val ueberzaehligeKlammer = (letzte == ')' && s.count { it == ')' } > s.count { it == '(' }) ||
                    (letzte == ']' && s.count { it == ']' } > s.count { it == '[' })
                if (letzte in ENDZEICHEN || ueberzaehligeKlammer) s = s.dropLast(1) else break
            }
            val ohneSchema = if (s.startsWith("www.", ignoreCase = true)) s else s.substringAfter("://")
            val rechner = ohneSchema.substringBefore('/').substringBefore('?').substringBefore('#')
            if (rechner.length < 4 || !rechner.contains('.') && !rechner.contains(':')) return@mapNotNull null
            val adresse = if (s.startsWith("www.", ignoreCase = true)) "https://$s" else s
            Fund(m.range.first, m.range.first + s.length, adresse)
        }.toList()
    }

    fun markieren(text: String, oeffnen: (String) -> Unit = ::imBrowserOeffnen): AnnotatedString {
        val funde = finden(text)
        if (funde.isEmpty()) return AnnotatedString(text)
        val stil = TextLinkStyles(SpanStyle(textDecoration = TextDecoration.Underline))
        return buildAnnotatedString {
            var pos = 0
            for (f in funde) {
                append(text.substring(pos, f.von))
                pushLink(LinkAnnotation.Url(f.adresse, stil) { oeffnen(f.adresse) })
                append(text.substring(f.von, f.bis))
                pop()
                pos = f.bis
            }
            append(text.substring(pos))
        }
    }

    private val VORSPANN = Regex("""^[A-Za-z][A-Za-z0-9+.\-]*://[^/?#]*""")
    private const val ERLAUBTE_ZEICHEN = "-._~:/?@!$&'()*+,;="

    /**
     * Kodiert in Pfad, Abfrage und Anker alles, was `java.net.URI` ablehnt oder eine HTTP-Anfrage nicht tragen darf
     * (Umlaute, `|`, ein einzelnes `%`), als UTF-8 mit Prozentzeichen, wie Browser es tun. Schema und Rechner bleiben,
     * schon Kodiertes auch.
     */
    fun kodieren(adresse: String): String {
        val ab = VORSPANN.find(adresse)?.value?.length ?: 0
        val aus = StringBuilder(adresse.substring(0, ab))
        var anker = false
        var i = ab
        while (i < adresse.length) {
            val c = adresse[i]
            val hex = c == '%' && i + 2 < adresse.length && adresse[i + 1].istHex() && adresse[i + 2].istHex()
            val zeichen = Character.charCount(adresse.codePointAt(i))
            if (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in ERLAUBTE_ZEICHEN || hex || (c == '#' && !anker)) {
                if (c == '#') anker = true
                aus.append(c)
            } else {
                for (b in adresse.substring(i, i + zeichen).encodeToByteArray()) aus.append('%').append((b.toInt() and 0xFF).toString(16).uppercase().padStart(2, '0'))
            }
            i += zeichen
        }
        return aus.toString()
    }

    private fun Char.istHex() = this in '0'..'9' || this in 'a'..'f' || this in 'A'..'F'

    /** Ob [adresse] ein http- oder https-Link ist. */
    fun erlaubt(adresse: String): Boolean =
        runCatching { URI(kodieren(adresse)).scheme?.lowercase() in setOf("http", "https") }.getOrDefault(false)

    /** Öffnet im Standardbrowser. Gibt es keinen, passiert nichts (kein Absturz). */
    fun imBrowserOeffnen(adresse: String) {
        if (!erlaubt(adresse)) return
        Thread {
            try {
                if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) Desktop.getDesktop().browse(URI(kodieren(adresse)))
            } catch (_: Exception) {
                // kein Browser: bewusst still
            }
        }.apply { isDaemon = true }.start()
    }
}
