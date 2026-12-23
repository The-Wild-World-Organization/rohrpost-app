package de.m3n5ch.rohrpost.desktop

import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toComposeImageBitmap

import de.m3n5ch.rohrpost.kern.Gespraech
import de.m3n5ch.rohrpost.kern.Nachricht
import de.m3n5ch.rohrpost.kern.Nachrichtenart
import de.m3n5ch.rohrpost.kern.Richtung

/** Eine Windows-Meldung: Name des Gesprächs und eine Zeile Text. */
internal class Meldung(val titel: String, val text: String) {
    /** Inhalte gehören nicht in Logs (Regel 4). */
    override fun toString(): String = "Meldung"
}

/** Was der [Meldeplan] von einem Gespräch wissen muss. `toString()` nennt keine Inhalte. */
internal class Stand(
    val konto: String,
    val titel: String,
    val ungelesen: Int,
    /** Wann die letzte Nachricht beim PC ankam, `null` ohne Nachricht. */
    val letzteEingang: Long?,
    /** Die letzte Nachricht kam von anderen (nicht vom Nutzer selbst). */
    val letzteEingehend: Boolean,
    val text: String,
) {
    override fun toString(): String = "Stand"
}

internal fun Gespraech.alsStand(): Stand = Stand(
    konto, gespraechsname(konto, name, gruppe != null), ungelesen, letzte?.eingang, letzte?.richtung == Richtung.EIN, letzte?.let(::meldetext).orEmpty(),
)

/**
 * Entscheidet, wann der PC eine Windows-Meldung zeigt (ohne Oberfläche testbar). Gemerkt wird nur, wie viel in jedem
 * Gespräch ungelesen war. Wächst die Zahl, ist etwas Neues da. Der erste Stand nach dem Start und das Übernehmen des
 * Verlaufs vom Handy melden nichts, ebenso Gespräche, die stumm sind oder gerade offen vor den Augen liegen.
 */
internal class Meldeplan {
    private var gemerkt: Map<String, Pair<Int, Long>>? = null

    /**
     * Die Meldungen zum neuen Stand. [offen] ist das Gespräch, das im Vordergrund gelesen wird (oder `null`), [uebergabe]
     * ob gerade der Verlauf vom Handy kommt.
     */
    fun pruefen(gespraeche: List<Stand>, stumm: Stummschaltung, jetzt: Long, offen: String?, uebergabe: Boolean): List<Meldung> {
        // Gemerkt: Zahl der Ungelesenen und Ankunft der letzten Nachricht. Liest das Handy eine, während eine neue kommt, bleibt die Zahl gleich, die Ankunft wächst.
        val neu = gespraeche.associate { it.konto to (it.ungelesen to (it.letzteEingang ?: 0L)) }
        val vorher = gemerkt
        gemerkt = neu
        if (vorher == null || uebergabe) return emptyList()
        return gespraeche.mapNotNull { g ->
            val eingang = g.letzteEingang ?: return@mapNotNull null
            val davor = vorher[g.konto]
            val mehr = g.ungelesen > 0 && (g.ungelesen > (davor?.first ?: 0) || (g.letzteEingehend && eingang > (davor?.second ?: 0L)))
            // Ein Gespräch, das erst jetzt entsteht, zählt auch (vorher[...] fehlt). Alte Nachrichten (Absturz, lange Pause) nicht.
            val frisch = jetzt - eingang < FRISCH_MS
            if (mehr && frisch && g.letzteEingehend && g.konto != offen && !stumm.stumm(g.konto, jetzt)) {
                Meldung(g.titel, g.text)
            } else null
        }
    }

    companion object {
        /** Älter als das meldet sich nicht mehr, auch wenn der Zähler gewachsen ist. */
        const val FRISCH_MS = 2 * 60_000L
    }
}

/** Eine Zeile Text für die Meldung, wie Android sie zeigt: Text, sonst die Art des Anhangs. */
internal fun meldetext(n: Nachricht): String {
    val zeile = when (n.art) {
        Nachrichtenart.ANHANG -> n.text?.ifBlank { null } ?: n.anhang?.name?.ifBlank { null } ?: "Anhang"
        Nachrichtenart.UNLESBAR -> "Nachricht (nicht lesbar)"
        else -> nachrichtentext(n).orEmpty().lineSequence().firstOrNull().orEmpty()
    }
    return zeile.take(140).ifBlank { "Neue Nachricht" }
}

/** Das Symbol im Infobereich: Rohrblau, runder Kreis (Farbe aus dem Regelwerk). Gezeichnet statt als Datei, so braucht es keine Ressource. */
internal fun meldeSymbol(): androidx.compose.ui.graphics.painter.Painter {
    val bild = java.awt.image.BufferedImage(64, 64, java.awt.image.BufferedImage.TYPE_INT_ARGB)
    val g = bild.createGraphics()
    g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON)
    g.color = java.awt.Color(helleFarben.blau.toArgb(), true)
    g.fillOval(2, 2, 60, 60)
    g.dispose()
    return androidx.compose.ui.graphics.painter.BitmapPainter(bild.toComposeImageBitmap())
}
