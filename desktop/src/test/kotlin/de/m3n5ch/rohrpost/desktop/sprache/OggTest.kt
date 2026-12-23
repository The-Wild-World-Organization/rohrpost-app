package de.m3n5ch.rohrpost.desktop.sprache

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class OggTest {
    @Test
    fun pruefsummeNachRfc3533() {
        // CRC-32 mit Polynom 0x04C11DB7, Startwert 0, ohne Spiegeln und ohne Abschluss-XOR: „123456789“.
        assertEquals(0x89A1897F.toInt(), Ogg.crc("123456789".toByteArray()))
    }

    @Test
    fun seiteMitTestvektor() {
        // Unabhängig in Python gerechnet: zwei Pakete (3 und 300 Bytes), Granule 4800, Serie „RPST“, Folge 2, EOS.
        val seite = Ogg.seite(listOf("abc".toByteArray(), ByteArray(300)), 4800, 0x52505354, 2, Ogg.EOS)
        assertEquals(333, seite.size)
        assertContentEquals(hex("4f6767530004c0120000000000005453505202000000945194440303ff2d6162"), seite.copyOf(32))
        val pakete = Ogg.pakete(seite)
        assertEquals(2, pakete.size)
        assertContentEquals("abc".toByteArray(), pakete[0].daten)
        assertEquals(300, pakete[1].daten.size)
        assertEquals(4800L, pakete[1].granule)
    }

    @Test
    fun falschePruefsummeBrichtAb() {
        val seite = Ogg.seite(listOf("abc".toByteArray()), 0, 1, 0, Ogg.BOS)
        seite[seite.size - 1] = 'x'.code.toByte()
        assertFailsWith<IllegalArgumentException> { Ogg.pakete(seite) }
        assertFailsWith<IllegalArgumentException> { Ogg.pakete(seite.copyOf(seite.size - 1)) }
    }

    @Test
    fun liestFremdeDatei() {
        // Von ffmpeg/libopus geschrieben (synthetischer Ton): Prüfsummen und Köpfe passen.
        val pakete = Ogg.pakete(datei("ton-440hz.ogg"))
        assertEquals("OpusHead", String(pakete[0].daten, 0, 8))
        assertEquals("OpusTags", String(pakete[1].daten, 0, 8))
    }

    private fun hex(s: String) = ByteArray(s.length / 2) { s.substring(2 * it, 2 * it + 2).toInt(16).toByte() }
}

internal fun datei(name: String): ByteArray = OggTest::class.java.getResourceAsStream("/sprache/$name")!!.use { it.readBytes() }
