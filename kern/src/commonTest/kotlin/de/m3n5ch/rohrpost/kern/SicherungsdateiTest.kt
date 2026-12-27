package de.m3n5ch.rohrpost.kern

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Format der Sicherungsdatei (Paket „Chats als Datei“). Der Testvektor ist von Hand aus der Beschreibung gebaut. */
class SicherungsdateiTest {
    private fun hex(text: String) = text.replace(" ", "").chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    /** Gibt höchstens [stueck] Bytes auf einmal her, wie eine Leitung zu einem Anbieter. */
    private class Tropfen(daten: ByteArray, private val stueck: Int) : InputStream() {
        private val ein = ByteArrayInputStream(daten)
        override fun read(): Int = ein.read()
        override fun read(b: ByteArray, off: Int, len: Int): Int = ein.read(b, off, minOf(len, stueck))
    }

    // SHA-256("abc") aus FIPS 180-2, SHA-256 von 56 Zeichen „abcdbcdecdef…“ ebenda.
    private val abc = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
    private val lang = "abcdbcdecdefdefgefghfghighijhijkijkljklmklmnlmnomnopnopq"
    private val langSumme = "248d6a61d20638b8e5c026930c3e6039a33ce45964ff2167f6ecedd419db06c1"
    private val vektor = hex(
        "52504431 0000000000000003 010203" +
            "01 $abc 0000000000000003 616263" +
            "01 $langSumme 0000000000000038" + lang.encodeToByteArray().joinToString("") { it.toString(16) } +
            "00",
    )

    private fun lesen(datei: ByteArray, stueck: Int = Int.MAX_VALUE, nehmen: (String, Long, InputStream) -> Unit = { _, _, _ -> }): ByteArray {
        val ein = Tropfen(datei, stueck)
        return Sicherungsdatei.sicherung(ein).also { Sicherungsdatei.anhaenge(ein, nehmen) }
    }

    @Test
    fun testvektor() {
        val aus = ByteArrayOutputStream()
        Sicherungsdatei.kopf(aus, byteArrayOf(1, 2, 3))
        var gelesen = 0
        assertTrue(Sicherungsdatei.anhang(aus, hex(abc), 3, "abc".byteInputStream()) { gelesen += it })
        assertTrue(Sicherungsdatei.anhang(aus, hex(langSumme), 56, lang.byteInputStream()) { gelesen += it })
        Sicherungsdatei.ende(aus)
        assertEquals(59, gelesen)
        assertContentEquals(vektor, aus.toByteArray())
        for (stueck in listOf(1, 7, Int.MAX_VALUE)) {
            val gefunden = mutableListOf<Pair<String, String>>()
            assertContentEquals(byteArrayOf(1, 2, 3), lesen(vektor, stueck) { summe, laenge, ein ->
                gefunden += summe to ein.readBytes().decodeToString().also { assertEquals(laenge, it.length.toLong()) }
            })
            assertEquals(listOf(abc to "abc", langSumme to lang), gefunden)
        }
    }

    @Test
    fun nichtGelesenesWirdUebersprungen() {
        val summen = mutableListOf<String>()
        lesen(vektor, 5) { summe, _, ein ->
            summen += summe
            ein.read()
        }
        assertEquals(listOf(abc, langSumme), summen)
    }

    @Test
    fun abgeschnittenOderVeraendertBrichtAb() {
        for (ende in vektor.indices) {
            val teil = vektor.copyOf(ende)
            if (ende < 15) {
                assertEquals(Fehlerart.UNGUELTIG, assertFailsWith<Protokollfehler>("bei $ende") { lesen(teil) }.art)
            } else {
                // Nie gilt ein halber Anhang als ganzer.
                assertFailsWith<EOFException>("bei $ende") { lesen(teil) { _, laenge, ein -> assertEquals(laenge, ein.readBytes().size.toLong()) } }
            }
        }
        fun ungueltig(datei: ByteArray) = assertEquals(Fehlerart.UNGUELTIG, assertFailsWith<Protokollfehler> { lesen(datei) }.art)
        ungueltig(vektor + 0)
        ungueltig(vektor.copyOf().also { it[3] = '2'.code.toByte() })
        // Kennzeichen, Länge der Sicherung (negativ, null, zu groß) und Länge eines Anhangs
        ungueltig(vektor.copyOf().also { it[15] = 2 })
        ungueltig(vektor.copyOf().also { it[4] = -1 })
        ungueltig(vektor.copyOf().also { it[11] = 0 })
        ungueltig(vektor.copyOf().also { it[5] = 1 })
        ungueltig(vektor.copyOf().also { it[48] = -1 })
        ungueltig(vektor.copyOf().also { it[50] = 1 })
    }

    @Test
    fun schreibenMerktFalschesUndZuKurzes() {
        val aus = ByteArrayOutputStream()
        assertFalse(Sicherungsdatei.anhang(aus, hex(abc), 3, "abd".byteInputStream()) {})
        assertFailsWith<EOFException> { Sicherungsdatei.anhang(aus, hex(abc), 4, "abc".byteInputStream()) {} }
        assertFailsWith<IllegalArgumentException> { Sicherungsdatei.anhang(aus, ByteArray(31), 3, "abc".byteInputStream()) {} }
    }

    @Test
    fun erkenntSicherungsdateien() {
        assertTrue(Brieftraeger.istSicherungsdatei(vektor.inputStream()))
        assertFalse(Brieftraeger.istSicherungsdatei("RPS1 und mehr".byteInputStream()))
        assertFalse(Brieftraeger.istSicherungsdatei("RP".byteInputStream()))
        assertContentEquals(MessageDigest.getInstance("SHA-256").digest("abc".encodeToByteArray()), hex(abc))
    }
}
