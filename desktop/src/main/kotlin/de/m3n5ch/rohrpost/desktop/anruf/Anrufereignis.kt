package de.m3n5ch.rohrpost.desktop.anruf

/**
 * Ein Ereignis aus dem RingRTC-Kern (`pollEvent` in `ringrtc-jvm`, Zeilenformat in dessen docs/SCHNITTSTELLE.md).
 * Felder durch Tab, Bytes hexadezimal, Kennung des Anrufs als vorzeichenlose 64 Bit (hier als `Long` mit denselben Bits).
 * `toString()` zeigt keine Daten (AGENTS.md, Regel 4).
 */
internal sealed class Anrufereignis {
    /** Signale, die über die Zustellung zum Gegenüber gehen. [geraet] −1 heißt: an alle Geräte. */
    class Angebot(val peer: String, val geraet: Int, val anruf: Long, val video: Boolean, val daten: ByteArray) : Anrufereignis()
    class Antwort(val peer: String, val geraet: Int, val anruf: Long, val daten: ByteArray) : Anrufereignis()
    class Ice(val peer: String, val geraet: Int, val anruf: Long, val kandidaten: List<ByteArray>) : Anrufereignis()
    class Auflegen(val peer: String, val geraet: Int, val anruf: Long, val art: Int, val vonGeraet: Int) : Anrufereignis()
    class Besetzt(val peer: String, val geraet: Int, val anruf: Long) : Anrufereignis()

    /** Verlauf des Anrufs. */
    class Eingehend(val peer: String, val anruf: Long, val video: Boolean) : Anrufereignis()
    class Ausgehend(val peer: String, val anruf: Long) : Anrufereignis()
    class Verlauf(val peer: String, val anruf: Long, val zustand: String) : Anrufereignis()
    class Ende(val peer: String, val anruf: Long, val grund: String, val abgelehnt: Boolean) : Anrufereignis()

    /** Die Gegenstelle schaltet Ton, Bild oder Bildschirm um. */
    class Gegenstelle(val art: String, val peer: String, val an: Boolean) : Anrufereignis()

    /**
     * Stand der Kamera am PC (`CAMERA art werte…`): [art] etwa STARTED, FIRST_FRAME, FRAMES, STOPPED, NONE, ERROR,
     * [werte] nur Zahlen, Pixelformat, Stufe und Fehlerart (nie Name der Kamera oder Fehlertext, siehe ringrtc-jvm).
     */
    class Kamera(val art: String, val werte: List<String>) : Anrufereignis()

    /** Der eigene Stand (Ton oder Bild an/aus) ging an die Gegenstelle ([gesendet]) oder es gab noch keine Verbindung. */
    class Senderstand(val art: String, val an: Boolean, val gesendet: Boolean) : Anrufereignis()

    /** Tongeräte wurden an- oder abgesteckt ([mikrofon] oder Lautsprecher), das Telefon wählt neu. */
    class Tongeraete(val mikrofon: Boolean, val anzahl: Int) : Anrufereignis()

    /** Ergebnis einer Gerätewahl (Kennung der Anfrage, nie das Gerät). */
    class TonGewaehlt(val anfrage: Int, val geklappt: Boolean) : Anrufereignis()

    /** Der Ton startete auf dem gewählten Gerät ([geklappt]) oder nicht. */
    class TonStart(val mikrofon: Boolean, val geklappt: Boolean) : Anrufereignis()

    override fun toString(): String = "Anrufereignis(${this::class.simpleName})"

    companion object {
        private const val MAX_ZEILE = 1 shl 20

        /** `null` bei einer Zeile, die nicht passt (wird übergangen, nie ein Absturz). */
        fun lesen(zeile: String): Anrufereignis? {
            if (zeile.length > MAX_ZEILE) return null
            val f = zeile.split('\t')
            return try {
                when (f[0]) {
                    "OFFER" -> Angebot(f[1], f[2].toInt(), kennung(f[3]), f[4] == "1", hex(f[5]) ?: return null)
                    "ANSWER" -> Antwort(f[1], f[2].toInt(), kennung(f[3]), hex(f[4]) ?: return null)
                    "ICE" -> {
                        val liste = f[4].split(',').filter { it.isNotEmpty() }.map { hex(it) ?: return null }
                        Ice(f[1], f[2].toInt(), kennung(f[3]), liste)
                    }
                    "HANGUP" -> Auflegen(f[1], f[2].toInt(), kennung(f[3]), f[4].toInt(), f[5].toInt())
                    "BUSY" -> Besetzt(f[1], f[2].toInt(), kennung(f[3]))
                    "STATE" -> {
                        val anruf = kennung(f[2])
                        when (f[3]) {
                            "incoming" -> Eingehend(f[1], anruf, f[4] == "1")
                            "outgoing" -> Ausgehend(f[1], anruf)
                            "ended" -> Ende(f[1], anruf, f.getOrElse(4) { "" }, abgelehnt = false)
                            "rejected" -> Ende(f[1], anruf, f.getOrElse(4) { "" }, abgelehnt = true)
                            else -> Verlauf(f[1], anruf, f[3])
                        }
                    }
                    "REMOTE_AUDIO", "REMOTE_VIDEO", "REMOTE_SCREEN" -> Gegenstelle(f[0].removePrefix("REMOTE_"), f[1], f[2] == "1")
                    "CAMERA" -> Kamera(f[1], f.drop(2))
                    "SENDER_STATUS" -> Senderstand(f[1], f[2] == "1", f[3] == "sent")
                    "AUDIO_DEVICES" -> Tongeraete(f[1] == "input", f[2].toInt())
                    "AUDIO_SET" -> TonGewaehlt(f[1].toLong().toInt(), f[2] == "1")
                    "AUDIO_START" -> TonStart(f[1] == "input", f[2] == "1")
                    else -> null
                }
            } catch (_: IndexOutOfBoundsException) {
                null
            } catch (_: NumberFormatException) {
                null
            }
        }

        private fun kennung(text: String): Long = java.lang.Long.parseUnsignedLong(text)

        internal fun hex(text: String): ByteArray? {
            if (text.length % 2 != 0) return null
            val aus = ByteArray(text.length / 2)
            for (i in aus.indices) {
                val hoch = Character.digit(text[2 * i], 16)
                val tief = Character.digit(text[2 * i + 1], 16)
                if (hoch < 0 || tief < 0) return null
                aus[i] = (hoch * 16 + tief).toByte()
            }
            return aus
        }
    }
}
