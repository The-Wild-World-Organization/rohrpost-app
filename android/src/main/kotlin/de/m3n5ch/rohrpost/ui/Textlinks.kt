package de.m3n5ch.rohrpost.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration

// Seit dem Paket „Links antippbar“: Webadressen in Nachrichten sind unterstrichen und öffnen sich mit einem Tipp im
// Browser. Nur http und https, sonst nichts (kein mailto, tel, intent). Rohrpost selbst ruft nichts ab.
object Textlinks {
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
            // Mindestens ein Punkt oder Doppelpunkt im Rechnernamen, sonst ist es kein brauchbarer Link.
            val rechner = ohneSchema.substringBefore('/').substringBefore('?').substringBefore('#')
            if (rechner.length < 4 || !rechner.contains('.') && !rechner.contains(':')) return@mapNotNull null
            val adresse = if (s.startsWith("www.", ignoreCase = true)) "https://$s" else s
            Fund(m.range.first, m.range.first + s.length, adresse)
        }.toList()
    }

    fun markieren(text: String, oeffnen: (String) -> Unit): AnnotatedString {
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

    /** Öffnet im Browser. Gibt es keinen, passiert nichts (kein Absturz). */
    fun imBrowserOeffnen(kontext: Context, adresse: String) {
        val uri = Uri.parse(adresse)
        if (uri.scheme?.lowercase() !in setOf("http", "https")) return
        try {
            kontext.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
        }
    }
}
