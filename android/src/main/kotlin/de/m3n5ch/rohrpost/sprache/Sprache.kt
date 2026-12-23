package de.m3n5ch.rohrpost.sprache

/**
 * Sprachnachrichten (seit M6c): AAC-LC, mono, in ADTS-Rahmen ([Adts]). Das Format kann jedes Android ohne
 * Bibliothek aufnehmen (`MediaCodec`) und abspielen (`MediaPlayer`), und es braucht keinen Container, der
 * zurückspulen muss. So bleibt die Aufnahme vom Mikrofon bis in die verschlüsselte Ablage im Arbeitsspeicher
 * (AGENTS.md, Regel 5).
 */
object Sprache {
    /** MIME-Typ jeder gesendeten Sprachnachricht. */
    const val ART = "audio/aac"

    /** Abtastrate. 44,1 kHz muss jedes Android-Mikrofon können (Dokumentation von `AudioRecord`). */
    const val RATE = 44_100

    /** Bitrate des AAC-Encoders, reicht für Sprache gut (etwa 240 KB je Minute). */
    const val BITRATE = 32_000

    /** Kürzer gilt als versehentlicher Tipp und wird nicht geschickt. */
    const val MIN_MS = 1_000L

    /** Länger nimmt Rohrpost nicht auf. Danach geht die Nachricht von selbst hinaus (etwa 3,6 MB). */
    const val MAX_MS = 15 * 60_000L

    /** Ob ein Anhang als Sprachnachricht gezeigt wird: Ton ohne Dateinamen (Dateien kommen mit M6d und tragen einen). */
    fun istSprache(art: String, name: String?): Boolean = name == null && art.startsWith("audio/")

    /** Länge zum Lesen, etwa `0:07`, `1:30` oder `12:05`. Negatives zählt als 0, angefangene Sekunden zählen nicht. */
    fun dauer(ms: Long): String {
        val s = ms.coerceAtLeast(0) / 1000
        return "${s / 60}:${(s % 60).toString().padStart(2, '0')}"
    }

    /**
     * Länge zum Vorlesen, etwa „12 Sekunden“, „1 Minute“ oder „2 Minuten 5 Sekunden“. Für Benachrichtigungen, die
     * Android Auto vorliest: Aus „0:12“ macht die Sprachausgabe eine Uhrzeit (Autotest des Eigentümers, 13.12.2026).
     * Gezählt wird wie bei [dauer].
     */
    fun dauerGesprochen(ms: Long): String {
        val s = ms.coerceAtLeast(0) / 1000
        val min = s / 60
        val sek = s % 60
        val minuten = if (min == 1L) "1 Minute" else "$min Minuten"
        val sekunden = if (sek == 1L) "1 Sekunde" else "$sek Sekunden"
        return when {
            min == 0L -> sekunden
            sek == 0L -> minuten
            else -> "$minuten $sekunden"
        }
    }
}
