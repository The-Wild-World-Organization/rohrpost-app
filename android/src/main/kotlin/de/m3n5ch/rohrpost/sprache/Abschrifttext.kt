package de.m3n5ch.rohrpost.sprache

/**
 * Reines Kotlin rund um die Pixel-Abschrift von Sprachnachrichten: Tondaten fürs Erkennen vorbereiten und den Text
 * säubern. Ohne Android, damit es sich auf der JVM testen lässt. Kein Text kommt in ein Protokoll oder in
 * `toString()` (AGENTS.md, Regel 4).
 */
object Abschrifttext {
    /** Die Erkennung bekommt 16 kHz, mono, 16 Bit. */
    const val RATE = 16_000

    /** Mehr schreibt Rohrpost nicht ab (3 Minuten, rund 6 MB im Arbeitsspeicher). Längeres bekommt „…“ ans Ende. */
    const val MAX_MS = 3 * 60_000L

    /** Höchstens so viele Zeichen kommen in die Benachrichtigung. */
    const val MAX_ZEICHEN = 2_000

    const val WEITER = "…"

    /** Fügt die Teile der Erkennung zu einem Text: Leerraum zusammengezogen, Steuerzeichen weg. `null`, wenn nichts bleibt. */
    fun zusammen(teile: List<String>, abgeschnitten: Boolean = false): String? {
        val sauber = teile.map(::leerraum).filter { it.isNotEmpty() }
        if (sauber.isEmpty()) return null
        var text = sauber.joinToString(" ")
        var gekuerzt = abgeschnitten
        if (text.length > MAX_ZEICHEN) {
            var ende = MAX_ZEICHEN
            // Kein halbes Zeichen außerhalb der BMP (etwa ein Emoji) am Ende.
            if (Character.isHighSurrogate(text[ende - 1])) ende--
            text = text.substring(0, ende).trimEnd()
            gekuerzt = true
        }
        return if (gekuerzt) text.trimEnd('.', ' ') + WEITER else text
    }

    /**
     * Wo das Stück ab [anfang] mit höchstens [laenge] Werten endet: Ist der Rest kürzer, am Ende der Daten, sonst an
     * der leisesten Stelle (100-ms-Fenster) in den letzten 3 Sekunden, damit kein Wort zerrissen wird.
     */
    fun schnittstelle(pcm: ShortArray, anfang: Int, laenge: Int): Int {
        val ziel = anfang + laenge
        if (ziel >= pcm.size) return pcm.size
        val fenster = RATE / 10
        val von = maxOf(anfang + 1, ziel - 3 * RATE)
        var beste = ziel
        var kleinste = Double.MAX_VALUE
        var i = von
        while (i + fenster <= ziel) {
            var summe = 0.0
            for (k in i until i + fenster) summe += pcm[k].toDouble() * pcm[k]
            if (summe < kleinste) {
                kleinste = summe
                beste = i + fenster / 2
            }
            i += fenster / 2
        }
        return beste
    }

    private fun leerraum(s: String): String =
        s.filter { !Character.isISOControl(it) || it == ' ' || it == '\n' || it == '\t' }
            .split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")

    /**
     * Rechnet Tondaten von [von] Hz auf [nach] Hz um, Stück für Stück, wie der Decoder sie liefert: Jeder Wert am
     * Ausgang ist der Mittelwert der Eingangswerte, die auf ihn fallen (zugleich ein einfacher Tiefpass). Nur nach unten.
     */
    class Umtaster(private val von: Int, private val nach: Int = RATE) {
        init {
            require(von >= nach && nach > 0) { "nur nach unten" }
        }

        private var summe = 0.0
        private var anzahl = 0
        private var phase = 0L

        /** Ein Eingangswert. Gibt den fertigen Ausgangswert zurück oder `NaN`, wenn noch keiner fertig ist. */
        fun schritt(x: Float): Float {
            summe += x
            anzahl++
            phase += nach
            if (phase < von) return Float.NaN
            phase -= von
            val wert = (summe / anzahl).toFloat()
            summe = 0.0
            anzahl = 0
            return wert
        }
    }
}
