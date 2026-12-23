package de.m3n5ch.rohrpost.sprache

import android.media.MediaCodec
import android.media.MediaDataSource
import android.media.MediaExtractor
import android.media.MediaFormat
import java.nio.ByteOrder

/**
 * Macht aus einer Sprachnachricht (AAC in ADTS-Rahmen, [Sprache]) Tondaten für die Erkennung: 16 kHz, mono, 16 Bit,
 * höchstens [Abschrifttext.MAX_MS]. Alles im Arbeitsspeicher, nie eine Datei; die Tondaten werden nach Gebrauch
 * überschrieben (AGENTS.md, Regel 5).
 */
internal object Tonwandler {
    class Ergebnis(val pcm: ShortArray, val abgeschnitten: Boolean) {
        override fun toString() = "Ergebnis(${pcm.size} Werte)"
    }

    fun dekodieren(aac: ByteArray): Ergebnis {
        val platz = (Abschrifttext.MAX_MS * Abschrifttext.RATE / 1000).toInt()
        val aus = ShortArray(platz)
        var n = 0
        var abgeschnitten = false
        val quelle = Speicherquelle(aac)
        val extraktor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extraktor.setDataSource(quelle)
            val spur = (0 until extraktor.trackCount).firstOrNull {
                extraktor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: error("keine Tonspur")
            extraktor.selectTrack(spur)
            val format = extraktor.getTrackFormat(spur)
            val c = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            codec = c
            c.configure(format, null, null, 0)
            c.start()
            var kanaele = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var umtaster = Abschrifttext.Umtaster(format.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(Abschrifttext.RATE))
            val info = MediaCodec.BufferInfo()
            var eingangZu = false
            var fertig = false
            val frist = System.nanoTime() + FRIST_NS
            while (!fertig) {
                check(System.nanoTime() < frist) { "Decoder kommt nicht zum Ende" }
                if (!eingangZu) {
                    val i = c.dequeueInputBuffer(WARTEN_US)
                    if (i >= 0) {
                        val groesse = extraktor.readSampleData(c.getInputBuffer(i)!!, 0)
                        if (groesse < 0) {
                            c.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            eingangZu = true
                        } else {
                            c.queueInputBuffer(i, 0, groesse, extraktor.sampleTime, 0)
                            extraktor.advance()
                        }
                    }
                }
                val o = c.dequeueOutputBuffer(info, WARTEN_US)
                when {
                    o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val neu = c.outputFormat
                        kanaele = neu.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        umtaster = Abschrifttext.Umtaster(neu.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(Abschrifttext.RATE))
                    }
                    o >= 0 -> {
                        val puffer = c.getOutputBuffer(o)!!
                        puffer.position(info.offset)
                        puffer.limit(info.offset + info.size)
                        val werte = puffer.order(ByteOrder.nativeOrder()).asShortBuffer()
                        val k = kanaele.coerceAtLeast(1)
                        while (werte.remaining() >= k) {
                            var summe = 0f
                            repeat(k) { summe += werte.get() / 32768f }
                            if (n >= platz) {
                                abgeschnitten = true
                                break
                            }
                            val w = umtaster.schritt(summe / k)
                            if (!w.isNaN() && n < platz) aus[n++] = (w * 32767f).toInt().coerceIn(-32768, 32767).toShort()
                        }
                        // Klartext im Puffer des Decoders nicht liegen lassen.
                        try {
                            puffer.clear()
                            while (puffer.hasRemaining()) puffer.put(0)
                        } catch (_: Exception) {
                            // nur lesbarer Puffer, gehört dem Decoder
                        }
                        c.releaseOutputBuffer(o, false)
                        if (abgeschnitten || info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) fertig = true
                    }
                }
            }
        } catch (e: Exception) {
            aus.fill(0)
            throw e
        } finally {
            leise { codec?.stop() }
            leise { codec?.release() }
            leise { extraktor.release() }
            leise { quelle.close() }
        }
        return Ergebnis(aus.copyOf(n).also { aus.fill(0) }, abgeschnitten)
    }

    /** Die Sprachnachricht aus dem Arbeitsspeicher, nie als Datei (wie in [Sprechstelle]). */
    private class Speicherquelle(private val daten: ByteArray) : MediaDataSource() {
        @Volatile private var zu = false

        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
            if (zu || position >= daten.size) return -1
            val n = minOf(size.toLong(), daten.size - position).toInt()
            daten.copyInto(buffer, offset, position.toInt(), position.toInt() + n)
            return n
        }

        override fun getSize(): Long = daten.size.toLong()

        override fun close() {
            zu = true
        }
    }

    private const val WARTEN_US = 10_000L

    /** So lange darf das Dekodieren höchstens dauern, danach gilt es als gescheitert. */
    private const val FRIST_NS = 60_000_000_000L
}

/** Aufräumen, das scheitern darf, ohne den eigentlichen Fehler zu verdecken. */
internal inline fun leise(schritt: () -> Unit) {
    try {
        schritt()
    } catch (_: Exception) {
    }
}
