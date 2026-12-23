package de.m3n5ch.rohrpost.ablage

import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

// Testvektoren: AES-256-GCM aus „The Galois/Counter Mode of Operation“ (McGrew, Viega, 2005), Testfall 16,
// wie es NIST für GCM übernommen hat. Der Vektor für das eigene Format ist von Hand aus der Beschreibung in
// DateiAblage.kt gebaut (Kopf, Länge, Nonce, Inhalt) und mit einer unabhängigen AES-GCM-Umsetzung
// (Python, Paket cryptography) verschlüsselt.
class DateiAblageTest {
    private val ordner: File = Files.createTempDirectory("ablage").toFile()

    @AfterTest
    fun aufraeumen() {
        ordner.deleteRecursively()
    }

    /** Im Test verpackt niemand, der Keystore ist Sache des Handys. */
    private object OffeneHuelle : Schluesselhuelle {
        override fun verpacken(roh: ByteArray) = roh.copyOf()

        override fun auspacken(verpackt: ByteArray) = verpackt.copyOf()
    }

    /** Liefert erst die festen Folgen, danach Zufall wie gewohnt. */
    private fun folge(vararg feste: ByteArray): (Int) -> ByteArray {
        val rest = ArrayDeque(feste.toList())
        return { n -> rest.removeFirstOrNull()?.also { check(it.size == n) } ?: ByteArray(n).also { java.security.SecureRandom().nextBytes(it) } }
    }

    private fun oeffnen(zufall: (Int) -> ByteArray = folge()) = DateiAblage.oeffnen(ordner, OffeneHuelle, zufall)

    private val datei get() = File(ordner, "ablage.rpa")

    @Test
    fun aesGcmDerPlattformStimmtMitTestvektor() {
        val aes = Cipher.getInstance("AES/GCM/NoPadding")
        aes.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(hex("feffe9928665731c6d6a8f9467308308feffe9928665731c6d6a8f9467308308"), "AES"),
            GCMParameterSpec(128, hex("cafebabefacedbaddecaf888")),
        )
        aes.updateAAD(hex("feedfacedeadbeeffeedfacedeadbeefabaddad2"))
        val ergebnis = aes.doFinal(
            hex(
                "d9313225f88406e5a55909c5aff5269a86a7a9531534f7da2e4c303d8a318a72" +
                    "1c3c0c95956809532fcf0e2449a6b525b16aedf5aa0de657ba637b39",
            ),
        )
        assertEquals(
            "522dc1f099567d07f47f37a32a84427d643a8cdcbfe5c0c97598a2bd2555d1aa" +
                "8cb08e48590dbb3da7b08b1056828838c5f61e6393ba7a0abcc9f662" +
                "76fc6ece0f4e1768cddf8853bb2d551b",
            ergebnis.joinToString("") { "%02x".format(it) },
        )
    }

    @Test
    fun formatStimmtMitTestvektor() {
        val schluessel = ByteArray(32) { it.toByte() }
        val generation = ByteArray(16) { (0xA0 + it).toByte() }
        val nonce = ByteArray(12) { (0xB0 + it).toByte() }
        val ablage = oeffnen(folge(schluessel.copyOf(), generation, nonce))
        ablage.uebernehmen(linkedMapOf("a" to byteArrayOf(1, 2), "b" to null))
        val erwartet = hex(
            "52504131 a0a1a2a3a4a5a6a7a8a9aaabacadaeaf" +
                "0000002e b0b1b2b3b4b5b6b7b8b9babb" +
                "99555aa9ecccda5e47f897a0cc5f88c3e63c5507f5fa22c895249679324b2bd6c11f",
        )
        assertContentEquals(erwartet, datei.readBytes())
        assertContentEquals(schluessel, File(ordner, "ablage.schluessel").readBytes())
    }

    @Test
    fun liestWiederWasGeschriebenWurde() {
        val a = oeffnen()
        a.uebernehmen(mapOf("verlauf/x/1" to byteArrayOf(1), "verlauf/x/2" to byteArrayOf(2), "anderes" to byteArrayOf(3)))
        a.loeschen("verlauf/x/1")
        a.schreiben("verlauf/x/3", "drei".encodeToByteArray())
        val b = oeffnen()
        assertEquals(listOf("verlauf/x/2", "verlauf/x/3"), b.schluessel("verlauf/"))
        assertNull(b.lesen("verlauf/x/1"))
        assertContentEquals("drei".encodeToByteArray(), b.lesen("verlauf/x/3"))
        assertEquals(listOf("anderes", "verlauf/x/2", "verlauf/x/3"), b.schluessel(""))
    }

    @Test
    fun abgeschnittenerLetzterSatzGiltNieUndWirdEntfernt() {
        val a = oeffnen()
        a.schreiben("eins", byteArrayOf(1))
        val vorher = datei.length()
        a.schreiben("zwei", byteArrayOf(2))
        RandomAccessFile(datei, "rw").use { it.setLength(datei.length() - 5) }
        val b = oeffnen()
        assertContentEquals(byteArrayOf(1), b.lesen("eins"))
        assertNull(b.lesen("zwei"))
        assertEquals(vorher, datei.length())
        // Danach wird wieder sauber angehängt.
        b.schreiben("drei", byteArrayOf(3))
        assertContentEquals(byteArrayOf(3), oeffnen().lesen("drei"))
    }

    @Test
    fun falscheMacBrichtImmerAb() {
        val a = oeffnen()
        a.schreiben("eins", byteArrayOf(1))
        val bytes = datei.readBytes()
        bytes[bytes.size - 1] = (bytes[bytes.size - 1].toInt() xor 1).toByte()
        datei.writeBytes(bytes)
        val fehler = assertFailsWith<AblageFehler> { oeffnen() }
        assertEquals(AblageFehler.Art.BESCHAEDIGT, fehler.art)
    }

    @Test
    fun vertauschteSaetzeWerdenErkannt() {
        val a = oeffnen()
        a.schreiben("eins", byteArrayOf(1))
        a.schreiben("zwei", byteArrayOf(2))
        val bytes = datei.readBytes()
        val satz = (bytes.size - 20) / 2
        val vertauscht = bytes.copyOfRange(0, 20) + bytes.copyOfRange(20 + satz, bytes.size) + bytes.copyOfRange(20, 20 + satz)
        datei.writeBytes(vertauscht)
        assertFailsWith<AblageFehler> { oeffnen() }
    }

    @Test
    fun ohneSchluesselBleibtSieUnlesbar() {
        oeffnen().schreiben("eins", byteArrayOf(1))
        File(ordner, "ablage.schluessel").delete()
        val fehler = assertFailsWith<AblageFehler> { oeffnen() }
        assertEquals(AblageFehler.Art.SCHLUESSEL_FEHLT, fehler.art)
    }

    @Test
    fun verdichtetGrosseDateienOhneVerlust() {
        val a = oeffnen()
        val gross = ByteArray(200_000)
        repeat(20) { a.schreiben("wert", gross + byteArrayOf(it.toByte())) }
        a.schreiben("bleibt", byteArrayOf(7))
        assertTrue(datei.length() < 1_300_000, "nicht verdichtet: ${datei.length()}")
        val b = oeffnen()
        assertContentEquals(gross + byteArrayOf(19), b.lesen("wert"))
        assertContentEquals(byteArrayOf(7), b.lesen("bleibt"))
        assertTrue(!File(ordner, "ablage.rpa.neu").exists())
    }

    @Test
    fun klartextStehtNieInDerDatei() {
        val a = oeffnen()
        a.schreiben("verlauf/geheim", "Bin in zehn Minuten da".encodeToByteArray())
        val inhalt = datei.readBytes().decodeToString()
        assertTrue("geheim" !in inhalt && "Minuten" !in inhalt)
    }

    private fun hex(text: String): ByteArray {
        val rein = text.replace(" ", "")
        return ByteArray(rein.length / 2) { rein.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }

    @Test
    fun ersterStartLegtDenOrdnerAn() {
        // Auf dem Handy gibt es noBackupFilesDir/ablage beim ersten Start noch nicht (Befund aus M10c).
        val neu = File(ordner, "noch/nicht/da")
        val a = DateiAblage.oeffnen(neu, OffeneHuelle, folge())
        a.uebernehmen(mapOf("k" to byteArrayOf(1, 2, 3)))
        val b = DateiAblage.oeffnen(neu, OffeneHuelle, folge())
        assertContentEquals(byteArrayOf(1, 2, 3), b.lesen("k"))
    }

    @Test
    fun ordnerNichtAnlegbar() {
        val imWeg = File(ordner, "datei").apply { writeBytes(byteArrayOf(1)) }
        val fehler = assertFailsWith<AblageFehler> { DateiAblage.oeffnen(imWeg, OffeneHuelle, folge()) }
        assertEquals(AblageFehler.Art.SCHREIBEN, fehler.art)
    }
}
