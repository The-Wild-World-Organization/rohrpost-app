package de.m3n5ch.rohrpost.ui

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.compositionLocalOf

/**
 * Seit dem Paket „Suche in Chats“ (Variante A, Wahl des Eigentümers vom 17.12.2026): Suche in den Nachrichten, die auf
 * diesem Handy liegen, nur im Arbeitsspeicher, nichts wird gemerkt oder gesendet. Gesucht wird in Texten (auch
 * Beschriftungen und Fragen einer Abstimmung) ohne Rücksicht auf Groß- und Kleinschreibung.
 */
object Suche {
    /** Ab so vielen Zeichen sucht die Liste über alle Chats (bei einem Buchstaben käme fast alles). */
    const val MIN_ALLE = 2

    /** Mehr Treffer über alle Chats zeigt die Liste nicht, die neuesten zuerst. */
    const val MAX_TREFFER = 100

    private const val BREITE = 36

    fun gueltig(suche: String, min: Int = 1) = suche.trim().length >= min

    /** Wo [suche] in [text] zum ersten Mal ab [ab] steht, sonst `null`. */
    fun finden(text: String?, suche: String, ab: Int = 0): IntRange? {
        val s = suche.trim()
        if (text == null || s.isEmpty()) return null
        val i = text.indexOf(s, ab, ignoreCase = true)
        return if (i < 0) null else i until i + s.length
    }

    fun passt(text: String?, suche: String) = finden(text, suche) != null

    /** Ein Stück Text um den ersten Treffer, Zeilenumbrüche als Leerzeichen, mit „…“ an den abgeschnittenen Seiten. */
    class Ausschnitt(val vor: String, val treffer: String, val nach: String) {
        override fun toString(): String = "Ausschnitt"
    }

    fun ausschnitt(text: String, suche: String): Ausschnitt? {
        // Zeichen für Zeichen, damit die Stellen dieselben bleiben wie im Original (Umbrüche werden Leerzeichen).
        val glatt = text.map { if (it.isWhitespace()) ' ' else it }.joinToString("")
        val r = finden(text, suche) ?: return null
        val von = maxOf(0, r.first - BREITE)
        val bis = minOf(glatt.length, r.last + 1 + BREITE)
        return Ausschnitt(
            (if (von > 0) "…" else "") + glatt.substring(von, r.first).let { if (von > 0) it.trimStart() else it },
            glatt.substring(r.first, r.last + 1),
            glatt.substring(r.last + 1, bis).let { if (bis < glatt.length) it.trimEnd() + "…" else it },
        )
    }

    /** Alle Stellen, an denen [suche] in [text] steht, ohne Überlappung. */
    fun alle(text: String, suche: String): List<IntRange> {
        val aus = ArrayList<IntRange>()
        var ab = 0
        while (true) {
            val r = finden(text, suche, ab) ?: break
            aus += r
            ab = r.last + 1
        }
        return aus
    }

    /** [text] mit [farbe] als Hintergrund hinter jedem Treffer; Links und andere Auszeichnungen bleiben. */
    fun hervorheben(text: AnnotatedString, suche: String, hintergrund: Color, schrift: Color): AnnotatedString {
        if (!gueltig(suche)) return text
        val stellen = alle(text.text, suche)
        if (stellen.isEmpty()) return text
        return buildAnnotatedString {
            append(text)
            for (r in stellen) addStyle(SpanStyle(background = hintergrund, color = schrift), r.first, r.last + 1)
        }
    }

    /** Die Texte, in denen eine Blase gesucht wird. */
    fun texte(b: Blase): List<String> = when (b.art) {
        Blasenart.TEXT, Blasenart.FOTO, Blasenart.SPRACHE, Blasenart.VIDEO, Blasenart.ABSTIMMUNG -> listOfNotNull(b.text)
        Blasenart.ANHANG -> listOfNotNull(b.text, b.name)
        else -> emptyList()
    }

    /** Die Schlüssel der Blasen mit Treffer, älteste zuerst (so wie [blasen] geordnet sind). */
    fun treffer(blasen: List<Blase>, suche: String): List<String> =
        if (!gueltig(suche)) emptyList() else blasen.filter { b -> texte(b).any { passt(it, suche) } }.map { it.schluessel }
}

/** Ein Treffer über alle Chats. `toString()` zeigt nie den Text (AGENTS.md, Regel 4). */
class Suchtreffer(
    val konto: String,
    val name: String,
    val gruppe: Boolean,
    val schluessel: String,
    val text: String,
    val zeit: Long,
    val eigen: Boolean,
) {
    override fun toString(): String = "Suchtreffer"
}

/** Das Wort, das der Chat gerade sucht (leer ohne Suche): Die Blasen markieren es in ihrem Text. */
val LocalSuchwort = compositionLocalOf { "" }
