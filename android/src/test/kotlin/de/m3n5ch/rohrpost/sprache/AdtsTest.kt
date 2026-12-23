package de.m3n5ch.rohrpost.sprache

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

/**
 * Testvektoren von Hand aus ISO/IEC 13818-7, Tabelle 6.2 (adts_fixed_header, adts_variable_header): Sync 0xFFF,
 * ID 0 (MPEG-4), Layer 00, protection_absent 1, Profil 01 (LC), Index der Abtastrate, Kanäle, Rahmenlänge mit
 * Kopf (13 Bit), Pufferfüllstand 0x7FF, ein Rahmen.
 */
class AdtsTest {
    @Test
    fun kopfFuer44100MonoMit100Bytes() {
        // Länge 107 = 0b0000001101011: Byte 3 = 01 00 00 00, Byte 4 = 0b00001101, Byte 5 = 011 11111.
        val erwartet = byteArrayOf(0xFF.toByte(), 0xF1.toByte(), 0x50, 0x40, 0x0D, 0x7F, 0xFC.toByte())
        assertContentEquals(erwartet, Adts.kopf(100, 44_100, 1))
    }

    @Test
    fun kopfMitLangemRahmenUndZweiKanaelen() {
        // 48 kHz (Index 3), Stereo, Länge 0x1FFF: Byte 2 = 01 0011 0 0, Byte 3 = 10 0000 11, Byte 4 = 0xFF, Byte 5 = 111 11111.
        val erwartet = byteArrayOf(0xFF.toByte(), 0xF1.toByte(), 0x4C, 0x83.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFC.toByte())
        assertContentEquals(erwartet, Adts.kopf(Adts.MAX_RAHMEN - Adts.KOPF, 48_000, 2))
    }

    @Test
    fun ungueltigeEingabenWerdenAbgelehnt() {
        assertFailsWith<IllegalArgumentException> { Adts.kopf(0, 44_100, 1) }
        assertFailsWith<IllegalArgumentException> { Adts.kopf(Adts.MAX_RAHMEN, 44_100, 1) }
        assertFailsWith<IllegalArgumentException> { Adts.kopf(10, 44_000, 1) }
        assertFailsWith<IllegalArgumentException> { Adts.kopf(10, 44_100, 0) }
    }

    @Test
    fun rahmenWerdenGezaehltUndGeprueft() {
        val strom = rahmen(5) + rahmen(300) + rahmen(1)
        assertEquals(3, Adts.rahmen(strom, 44_100, 1))
        assertEquals(0, Adts.rahmen(ByteArray(0), 44_100, 1))
        // Abgeschnitten, andere Rate, andere Kanäle, falscher Sync
        assertNull(Adts.rahmen(strom.copyOf(strom.size - 1), 44_100, 1))
        assertNull(Adts.rahmen(strom, 48_000, 1))
        assertNull(Adts.rahmen(strom, 44_100, 2))
        assertNull(Adts.rahmen(strom.copyOf().also { it[1] = 0xF9.toByte() }, 44_100, 1))
    }

    @Test
    fun dauerAusRahmen() {
        // 1024 Proben je Rahmen: 431 Rahmen bei 44,1 kHz sind 10.007,8 ms, abgerundet 10.007.
        assertEquals(10_007, Adts.dauerMs(431, 44_100))
        assertEquals(0, Adts.dauerMs(0, 44_100))
    }

    private fun rahmen(nutzlast: Int) = Adts.kopf(nutzlast, 44_100, 1) + ByteArray(nutzlast) { 0x21 }
}
