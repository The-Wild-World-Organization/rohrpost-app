package de.m3n5ch.rohrpost.desktop.sprache

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class TonTest {
    /** Grobe Frequenz über Nulldurchgänge, reicht, um 440 Hz zu erkennen. */
    private fun frequenz(t: Ton): Double {
        val mitte = t.proben.copyOfRange(t.proben.size / 4, t.proben.size * 3 / 4)
        var wechsel = 0
        for (i in 1 until mitte.size) if ((mitte[i - 1] < 0) != (mitte[i] < 0)) wechsel++
        return wechsel / 2.0 / (mitte.size.toDouble() / t.rate)
    }

    private fun sinus(rate: Int, ms: Int, hz: Double = 440.0) =
        ShortArray(rate * ms / 1000) { (sin(2 * PI * hz * it / rate) * 8000).toInt().toShort() }

    @Test
    fun aacVomHandy() {
        // Die Datei nutzt Rauschfüllung (PNS): Mit der fehlerhaften Klasse aus JAAD wäre sie nach zwei Rahmen still.
        assertTrue(Adts.korrigiert)
        // ADTS, AAC-LC, 44,1 kHz mono, 32 kbit/s wie am Handy (synthetisch, von ffmpeg).
        val t = Ton.aus(datei("ton-440hz.aac"))
        assertEquals(44_100, t.rate)
        assertTrue(abs(t.dauerMs - 1500) <= 60, "Dauer ${t.dauerMs}")
        assertTrue(abs(frequenz(t) - 440) < 5, "Frequenz ${frequenz(t)}")
    }

    @Test
    fun opusVonFremdemEncoder() {
        val t = Ton.aus(datei("ton-440hz.ogg"))
        assertEquals(48_000, t.rate)
        assertTrue(abs(t.dauerMs - 1500) <= 25, "Dauer ${t.dauerMs}")
        assertTrue(abs(frequenz(t) - 440) < 5, "Frequenz ${frequenz(t)}")
    }

    @Test
    fun opusHinUndZurueck() {
        for (rate in intArrayOf(48_000, 16_000)) {
            val s = Opus.Schreiber(rate)
            val ton = sinus(rate, 2345)
            // In ungeraden Stücken, wie das Mikrofon sie liefert.
            var i = 0
            while (i < ton.size) {
                val n = minOf(777, ton.size - i)
                s.schreiben(ton.copyOfRange(i, i + n))
                i += n
            }
            val datei = s.fertig()
            val t = Ton.aus(datei)
            assertEquals(48_000, t.rate)
            assertEquals(2345L, t.dauerMs, "Rate $rate")
            assertTrue(abs(frequenz(t) - 440) < 5, "Frequenz ${frequenz(t)} bei $rate")
            assertTrue(datei.size < 2345 * Opus.BITRATE / 8 / 1000 + 2000, "Größe ${datei.size}")
        }
    }

    @Test
    fun opusKopfNachRfc7845() {
        assertContentEquals(
            "OpusHead".toByteArray() + byteArrayOf(1, 1, 0x38, 0x01, 0x80.toByte(), 0xBB.toByte(), 0, 0, 0, 0, 0),
            Opus.kopf(312),
        )
        assertContentEquals("OpusTags".toByteArray() + byteArrayOf(8, 0, 0, 0) + "Rohrpost".toByteArray() + byteArrayOf(0, 0, 0, 0), Opus.KOMMENTAR)
    }

    @Test
    fun unbekanntesUndKaputtes() {
        assertFailsWith<IllegalArgumentException> { Ton.aus("RIFF....WAVE".toByteArray()) }
        val aac = datei("ton-440hz.aac")
        assertFailsWith<IllegalArgumentException> { Ton.aus(aac.copyOf(aac.size - 3)) }
    }

    @Test
    fun rateFuerAbschrift() {
        val t = Ton(sinus(44_100, 1000), 44_100).inRate(Ton.ABSCHRIFT_RATE)
        assertEquals(16_000, t.proben.size)
        assertTrue(abs(frequenz(t) - 440) < 5)
        val hoch = Ton(sinus(8_000, 1000), 8_000).inRate(48_000)
        assertEquals(48_000, hoch.proben.size)
        assertTrue(abs(frequenz(hoch) - 440) < 5)
    }
}
