package de.m3n5ch.rohrpost.desktop

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import de.m3n5ch.rohrpost.kern.Nachricht
import de.m3n5ch.rohrpost.kern.Nachrichtenart

/**
 * Suche in Chats am PC (wie am Handy, Variante A vom 17.12.2026): rein lokal, nur im Arbeitsspeicher, nichts wird
 * gemerkt oder gesendet. Gesucht wird in Texten (auch Beschriftungen, Dateinamen und Fragen einer Abstimmung) ohne
 * Rücksicht auf Groß- und Kleinschreibung. Reine Logik, ohne Oberfläche testbar.
 */
internal object Suche {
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

    /** [text] mit [hintergrund] hinter jedem Treffer; Links und andere Auszeichnungen bleiben. */
    fun hervorheben(text: AnnotatedString, suche: String, hintergrund: Color, schrift: Color): AnnotatedString {
        if (!gueltig(suche)) return text
        val stellen = alle(text.text, suche)
        if (stellen.isEmpty()) return text
        return buildAnnotatedString {
            append(text)
            for (r in stellen) addStyle(SpanStyle(background = hintergrund, color = schrift), r.first, r.last + 1)
        }
    }

    /** Die Texte, in denen eine Nachricht gesucht wird (Gelöschtes zählt nicht). */
    fun texte(n: Nachricht): List<String> {
        if (n.geloescht != null) return emptyList()
        return when (n.art) {
            Nachrichtenart.TEXT, Nachrichtenart.ABSTIMMUNG -> listOfNotNull(n.text)
            Nachrichtenart.ANHANG -> listOfNotNull(n.text, n.anhang?.name)
            else -> emptyList()
        }
    }

    /** Der erste Text der Nachricht mit Treffer, sonst `null`. */
    fun treffertext(n: Nachricht, suche: String): String? = texte(n).firstOrNull { passt(it, suche) }

    /** Die Nachrichten mit Treffer, in der Reihenfolge von [nachrichten] (älteste zuerst). */
    fun treffer(nachrichten: List<Nachricht>, suche: String): List<Nachricht> =
        if (!gueltig(suche)) emptyList() else nachrichten.filter { treffertext(it, suche) != null }

    /** Der gewählte Treffer nach dem Neuladen: derselbe, solange es ihn gibt, sonst der neueste. */
    fun wahlBehalten(treffer: List<String>, gewaehlt: String?): String? = if (gewaehlt in treffer) gewaehlt else treffer.lastOrNull()
}

/** Ein Treffer über alle Chats. `toString()` zeigt nie den Text (AGENTS.md, Regel 4). */
internal class Suchtreffer(
    val konto: String,
    val name: String,
    val gruppe: Boolean,
    val kennung: String,
    val text: String,
    val zeit: Long,
    val eigen: Boolean,
) {
    override fun toString(): String = "Suchtreffer"
}

/** Das Wort, das der Chat gerade sucht (leer ohne Suche): Die Blasen markieren es in ihrem Text. */
internal val LocalSuchwort = androidx.compose.runtime.compositionLocalOf { "" }
