package de.m3n5ch.rohrpost.video

/**
 * Videonotizen (Paket „Videonotizen“, Wunsch des Eigentümers vom 12.12.2026): kurze runde Videos mit der Kamera
 * vorn, aufgenommen wie eine Sprachnachricht. Ein Anhang [ART] ohne Dateinamen mit `dauerMs`, quadratisch
 * ([KANTE] Pixel), H.264 und AAC in MP4. Die Datei entsteht nur im Arbeitsspeicher (`memfd`, ab Android 11,
 * AGENTS.md, Regel 5), deshalb gibt es den Knopf erst ab Android 11.
 */
object Video {
    /** MIME-Typ jeder gesendeten Videonotiz. */
    const val ART = "video/mp4"

    /** Länger nimmt Rohrpost nicht auf. Danach wird die Aufnahme von selbst zur Vorschau. */
    const val MAX_MS = 20_000L

    /** Seitenlänge des quadratischen Bilds. Reicht für ein Gesicht in der runden Blase. */
    const val KANTE = 480

    /** Bitrate des Bilds, etwa 3 MB für 20 Sekunden samt Ton. */
    const val BITRATE = 1_100_000

    /** Bilder je Sekunde, die der Encoder erwartet. Kommen weniger, zählen die echten Zeiten. */
    const val BILDER = 30

    /** Bitrate des Tons, etwas mehr als bei Sprachnachrichten. */
    const val TON_BITRATE = 64_000

    /** Ob ein Anhang als Videonotiz gezeigt wird: Video ohne Dateinamen (verschickte Videodateien tragen einen). */
    fun istVideonotiz(art: String, name: String?): Boolean = name == null && art.startsWith("video/")
}

/**
 * Welches Pixel des Kamerabilds an welche Stelle des Videos kommt (reines Kotlin, getestet in `AusschnittTest`).
 * Das Video zeigt die Mitte des Bilds als Quadrat mit Seite [kante], gedreht um [drehung] Grad im Uhrzeigersinn
 * (so steht es aufrecht, wie `ImageInfo.rotationDegrees` sagt) und mit [spiegeln] waagrecht gespiegelt, wie die
 * Vorschau der Kamera vorn es zeigt. [breite] und [hoehe] sind die Maße des Kamerabilds in einer Ebene,
 * [zeile] und [schritt] die Abstände in ihrem Puffer.
 */
class Ausschnitt(
    val kante: Int,
    breite: Int,
    hoehe: Int,
    drehung: Int,
    spiegeln: Boolean,
    zeile: Int,
    schritt: Int,
) {
    /** Für jedes Pixel des Videos (Zeile für Zeile) die Stelle im Puffer des Kamerabilds. */
    val stellen = IntArray(kante * kante)

    init {
        require(kante in 1..minOf(breite, hoehe))
        require(drehung % 90 == 0)
        val links = (breite - kante) / 2
        val oben = (hoehe - kante) / 2
        val d = ((drehung % 360) + 360) % 360
        val letzte = kante - 1
        var i = 0
        for (y in 0 until kante) {
            for (x0 in 0 until kante) {
                val x = if (spiegeln) letzte - x0 else x0
                // Rückwärts: Das Video steht um d gedreht, also liegt (x, y) im Kamerabild bei (u, v).
                val u: Int
                val v: Int
                when (d) {
                    0 -> { u = x; v = y }
                    90 -> { u = y; v = letzte - x }
                    180 -> { u = letzte - x; v = letzte - y }
                    else -> { u = letzte - y; v = x }
                }
                stellen[i++] = (oben + v) * zeile + (links + u) * schritt
            }
        }
    }

    /**
     * Schreibt den Ausschnitt aus den ersten [laenge] Bytes von [quelle] (eine Ebene des Kamerabilds) nach [ziel]
     * (kante × kante, dicht). Was dahinter läge, wird schwarz, auch wenn [quelle] länger ist (wiederverwendeter Puffer).
     */
    fun kopieren(quelle: ByteArray, laenge: Int, ziel: ByteArray) {
        val s = stellen
        val n = minOf(laenge, quelle.size)
        for (i in s.indices) {
            val p = s[i]
            ziel[i] = if (p < n) quelle[p] else 0
        }
    }
}
