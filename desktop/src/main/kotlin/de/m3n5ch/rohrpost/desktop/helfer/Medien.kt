package de.m3n5ch.rohrpost.desktop.helfer

import de.m3n5ch.rohrpost.desktop.VIDEO_MAX
import de.m3n5ch.rohrpost.kern.Anhangsstand
import de.m3n5ch.rohrpost.kern.Briefdienst
import de.m3n5ch.rohrpost.kern.Nachricht
import de.m3n5ch.rohrpost.kern.Nachrichtenkennung
import java.util.Base64
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Sprachnachrichten und Videos für die Wiedergabe im Fenster. Entschlüsselt wird nur in den Arbeitsspeicher
 * (AGENTS.md, Regel 5): Der Hauptprozess holt sich die Datei in Stücken, auf die Platte kommt nichts. Gemerkt
 * werden die zuletzt gebrauchten Dateien: immer [GEMERKT], weitere bis zusammen [GEMERKT_BYTES]. Beim Verdrängen und bei [vergessen] werden sie überschrieben.
 * Nur von einem Faden benutzen.
 */
internal class Medien {
    private val gemerkt = LinkedHashMap<String, ByteArray>(4, 0.75f, true)

    fun stueck(d: Briefdienst, konto: String, kennung: Nachrichtenkennung, ab: Long, laenge: Int): JsonElement {
        val n = checkNotNull(d.verlauf.nachricht(konto, kennung))
        check(spielbar(n) != null && n.geloescht == null)
        val bytes = gemerkt["$konto/$kennung"] ?: d.anhangBytes(konto, kennung).also { merken("$konto/$kennung", it) }
        val von = ab.coerceIn(0, bytes.size.toLong()).toInt()
        val bis = minOf(bytes.size, von + laenge.coerceIn(0, STUECK_MAX))
        return buildJsonObject {
            put("art", checkNotNull(n.anhang).art)
            put("gesamt", bytes.size)
            put("daten", Base64.getEncoder().encodeToString(bytes.copyOfRange(von, bis)))
        }
    }

    fun vergessen() {
        for (b in gemerkt.values) b.fill(0)
        gemerkt.clear()
    }

    internal fun merken(schluessel: String, bytes: ByteArray) {
        gemerkt[schluessel] = bytes
        val alle = gemerkt.entries.iterator()
        var summe = gemerkt.values.sumOf { it.size.toLong() }
        while (gemerkt.size > GEMERKT && summe > GEMERKT_BYTES) {
            val alt = alle.next().value
            summe -= alt.size
            alt.fill(0)
            alle.remove()
        }
    }

    companion object {
        const val GEMERKT = 2

        /** Reicht für die vier Videos, die die Seite zugleich vorab lädt (je höchstens 30 MB). */
        const val GEMERKT_BYTES = 128L * 1024 * 1024
        const val STUECK_MAX = 1024 * 1024

        /** `sprache`, `video` oder `null`, wenn sich der Anhang nicht abspielen lässt. */
        fun spielbar(n: Nachricht): String? {
            val info = n.anhang?.takeIf { it.stand == Anhangsstand.DA && it.groesse <= VIDEO_MAX } ?: return null
            return when {
                n.sprache -> "sprache"
                info.art.startsWith("video/") -> "video"
                else -> null
            }
        }
    }
}
