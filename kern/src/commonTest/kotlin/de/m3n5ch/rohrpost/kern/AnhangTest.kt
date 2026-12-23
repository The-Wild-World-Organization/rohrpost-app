package de.m3n5ch.rohrpost.kern

import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

// Testvektoren: NIST SP 800-38A, F.2.5 (CBC-AES256.Encrypt), RFC 4231, Testfall 2 (HMAC-SHA256),
// FIPS 180-2, Anhang B.1 (SHA-256 von "abc"). Die Größenstufen sind nach der Formel von Signal
// (PaddingInputStream.getPaddedSize) nachgerechnet.
class AnhangTest {
    private val nistSchluessel = hex("603deb1015ca71be2b73aef0857d77811f352c073b6108d72d9810a30914dff4")
    private val nistIv = hex("000102030405060708090a0b0c0d0e0f")
    private val nistKlartext = hex(
        "6bc1bee22e409f96e93d7e117393172a ae2d8a571e03ac9c9eb76fac45af8e51 " +
            "30c81c46a35ce411e5fbc1191a0a52ef f69f2445df4f9b17ad2b417be66c3710",
    )
    private val nistChiffre = hex(
        "f58c4c04d6e5f1ba779eabfb5f7bfbd6 9cfc4e967edb808d679f777bc6702c7d " +
            "39f23369a9d9bacfa530e26304231461 b2eb05e2c39be9fcda6c19078c6a9d1b",
    )

    @Test
    fun verfahrenDerPlattformStimmenMitTestvektoren() {
        val aes = Cipher.getInstance("AES/CBC/NoPadding")
        aes.init(Cipher.ENCRYPT_MODE, SecretKeySpec(nistSchluessel, "AES"), IvParameterSpec(nistIv))
        assertContentEquals(nistChiffre, aes.doFinal(nistKlartext))

        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec("Jefe".encodeToByteArray(), "HmacSHA256"))
        assertEquals(
            "5bdcc146bf60754e6a042426089575c75a003f089d2739839dec58b964ec3843",
            mac.doFinal("what do ya want for nothing?".encodeToByteArray()).alsHex(),
        )
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            MessageDigest.getInstance("SHA-256").digest("abc".encodeToByteArray()).alsHex(),
        )
    }

    @Test
    fun formatSetztDieVerfahrenRichtigZusammen() {
        val macSchluessel = ByteArray(32) { (0xA0 + it).toByte() }
        val ergebnis = Anhangsverschluesselung.verschluesseln(nistKlartext, nistSchluessel + macSchluessel, nistIv)
        val daten = ergebnis.daten
        // IV vorn, dann AES-256-CBC: Die ersten vier Blöcke sind die aus NIST SP 800-38A, weil CBC vorn nichts
        // vom Rest weiß und der Klartext dahinter nur mit Nullen gepolstert ist.
        assertContentEquals(nistIv, daten.copyOfRange(0, 16))
        assertContentEquals(nistChiffre, daten.copyOfRange(16, 80))
        // 64 Bytes Klartext werden auf 541 gepolstert, mit PKCS#7 sind das 544 Bytes Chiffretext.
        assertEquals(16 + 544 + 32, daten.size)
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(macSchluessel, "HmacSHA256"))
        assertContentEquals(mac.doFinal(daten.copyOfRange(0, daten.size - 32)), daten.copyOfRange(daten.size - 32, daten.size))
        assertContentEquals(MessageDigest.getInstance("SHA-256").digest(daten), ergebnis.pruefsumme)
        assertEquals(64, ergebnis.groesse)
    }

    @Test
    fun groessenstufenWieBeiSignal() {
        val erwartet = mapOf(0L to 541L, 1L to 541L, 541L to 541L, 542L to 568L, 1000L to 1020L, 10000L to 10110L, 1048576L to 1093831L)
        for ((groesse, stufe) in erwartet) assertEquals(stufe, Anhangsverschluesselung.gepolsterteGroesse(groesse), "Größe $groesse")
    }

    @Test
    fun hinUndZurueck() {
        for (groesse in listOf(0, 1, 15, 16, 541, 542, 5000, 70_000)) {
            val klartext = ByteArray(groesse) { (it * 31).toByte() }
            val anhang = Anhangsverschluesselung.verschluesseln(klartext)
            val verweis = anhang.verweis("ablage1", "application/octet-stream")
            assertContentEquals(klartext, Anhangsverschluesselung.entschluesseln(anhang.daten, verweis))
        }
    }

    @Test
    fun jedeVeraenderungBrichtAb() {
        val anhang = Anhangsverschluesselung.verschluesseln("Foto".encodeToByteArray())
        val verweis = anhang.verweis("a", "image/jpeg")
        // verändertes Byte: Prüfsumme stimmt nicht
        for (stelle in listOf(0, 20, anhang.daten.size - 1)) {
            erwarteFehler(Fehlerart.UNGUELTIG) {
                Anhangsverschluesselung.entschluesseln(anhang.daten.copyOf().also { it[stelle] = (it[stelle] + 1).toByte() }, verweis)
            }
        }
        // verändert samt passender Prüfsumme: Die MAC stimmt nicht
        val veraendert = anhang.daten.copyOf().also { it[20] = (it[20] + 1).toByte() }
        val mitPruefsumme = Anhangsverweis("a", anhang.schluessel, MessageDigest.getInstance("SHA-256").digest(veraendert), anhang.groesse, "image/jpeg")
        erwarteFehler(Fehlerart.UNGUELTIG) { Anhangsverschluesselung.entschluesseln(veraendert, mitPruefsumme) }
        // falscher Schlüssel
        val falsch = Anhangsverweis("a", ByteArray(64), anhang.pruefsumme, anhang.groesse, "image/jpeg")
        erwarteFehler(Fehlerart.UNGUELTIG) { Anhangsverschluesselung.entschluesseln(anhang.daten, falsch) }
        // falsche Größe
        val groesse = Anhangsverweis("a", anhang.schluessel, anhang.pruefsumme, 2000, "image/jpeg")
        erwarteFehler(Fehlerart.UNGUELTIG) { Anhangsverschluesselung.entschluesseln(anhang.daten, groesse) }
        // zu kurz
        erwarteFehler(Fehlerart.UNGUELTIG) { Anhangsverschluesselung.entschluesseln(ByteArray(40), verweis) }
    }

    @Test
    fun datenstroemeHinUndZurueckUeberPuffergrenzen() {
        for (groesse in listOf(0L, 65_535L, 65_536L, 65_537L, 300_001L)) {
            val klartext = ByteArray(groesse.toInt()) { (it * 7 + 3).toByte() }
            val aus = java.io.ByteArrayOutputStream()
            val ergebnis = Anhangsverschluesselung.verschluesseln(klartext.inputStream(), groesse, aus)
            val daten = aus.toByteArray()
            assertEquals(daten.size.toLong(), ergebnis.laenge)
            assertEquals(Anhangsverschluesselung.verschluesselteLaenge(groesse), ergebnis.laenge)
            assertContentEquals(MessageDigest.getInstance("SHA-256").digest(daten), ergebnis.pruefsumme)
            val verweis = Anhangsverweis("a", ergebnis.schluessel, ergebnis.pruefsumme, groesse, "application/pdf")
            // Datenstrom und Bytes kommen zum selben Ergebnis
            assertContentEquals(klartext, Anhangsverschluesselung.entschluesseln(daten, verweis))
            val zurueck = java.io.ByteArrayOutputStream()
            Anhangsverschluesselung.entschluesseln({ daten.inputStream() }, daten.size.toLong(), verweis, zurueck)
            assertContentEquals(klartext, zurueck.toByteArray())
        }
    }

    @Test
    fun datenstromMitFalscherLaengeBrichtAb() {
        assertFailsWith<IllegalArgumentException> {
            Anhangsverschluesselung.verschluesseln(ByteArray(10).inputStream(), 11, java.io.OutputStream.nullOutputStream())
        }
        assertFailsWith<IllegalArgumentException> {
            Anhangsverschluesselung.verschluesseln(ByteArray(10).inputStream(), 9, java.io.OutputStream.nullOutputStream())
        }
        assertFailsWith<IllegalArgumentException> {
            Anhangsverschluesselung.verschluesseln(ByteArray(0).inputStream(), Anhangsverschluesselung.MAX_GROESSE + 1, java.io.OutputStream.nullOutputStream())
        }
    }

    @Test
    fun jedeVeraenderungImGrossenAnhangBrichtAb() {
        val klartext = ByteArray(200_000) { (it % 251).toByte() }
        val anhang = Anhangsverschluesselung.verschluesseln(klartext)
        val verweis = anhang.verweis("a", "image/jpeg")
        for (stelle in listOf(0, 15, 16, 65_536, 131_072, anhang.daten.size - 33, anhang.daten.size - 1)) {
            val veraendert = anhang.daten.copyOf().also { it[stelle] = (it[stelle].toInt() xor 1).toByte() }
            erwarteFehler(Fehlerart.UNGUELTIG) {
                Anhangsverschluesselung.pruefen({ veraendert.inputStream() }, veraendert.size.toLong(), verweis)
            }
            // auch mit passender Prüfsumme: Die MAC stimmt nicht
            val mitSumme = Anhangsverweis("a", anhang.schluessel, MessageDigest.getInstance("SHA-256").digest(veraendert), anhang.groesse, "image/jpeg")
            erwarteFehler(Fehlerart.UNGUELTIG) {
                Anhangsverschluesselung.pruefen({ veraendert.inputStream() }, veraendert.size.toLong(), mitSumme)
            }
        }
        // Eine Quelle, die beim zweiten Lesen anderes liefert, fällt beim Entschlüsseln auf (MAC im zweiten Durchgang).
        var mal = 0
        val wechselnd = { if (mal++ == 0) anhang.daten.inputStream() else anhang.daten.copyOf().also { it[100] = (it[100] + 1).toByte() }.inputStream() }
        erwarteFehler(Fehlerart.UNGUELTIG) {
            Anhangsverschluesselung.entschluesseln(wechselnd, anhang.daten.size.toLong(), verweis, java.io.OutputStream.nullOutputStream())
        }
        // abgeschnitten oder verlängert
        erwarteFehler(Fehlerart.UNGUELTIG) { Anhangsverschluesselung.pruefen({ anhang.daten.inputStream() }, anhang.daten.size.toLong() + 16, verweis) }
        erwarteFehler(Fehlerart.UNGUELTIG) { Anhangsverschluesselung.pruefen({ (anhang.daten + ByteArray(16)).inputStream() }, anhang.daten.size.toLong(), verweis) }
    }

    @Test
    fun polsterungMussAusNullenBestehen() {
        // Von Hand gebaut wie das Format, nur mit einer Eins in der Polsterung: MAC und Prüfsumme stimmen, trotzdem Abbruch.
        val schluessel = ByteArray(64) { it.toByte() }
        val iv = ByteArray(16) { (100 + it).toByte() }
        val gepolstert = ByteArray(541).also { it[0] = 42; it[540] = 1 }
        val aes = Cipher.getInstance("AES/CBC/PKCS5Padding")
        aes.init(Cipher.ENCRYPT_MODE, SecretKeySpec(schluessel, 0, 32, "AES"), IvParameterSpec(iv))
        val chiffre = aes.doFinal(gepolstert)
        val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(schluessel, 32, 32, "HmacSHA256")) }
        mac.update(iv)
        val daten = iv + chiffre + mac.doFinal(chiffre)
        val verweis = Anhangsverweis("a", schluessel, MessageDigest.getInstance("SHA-256").digest(daten), 1, "text/plain")
        erwarteFehler(Fehlerart.UNGUELTIG) { Anhangsverschluesselung.entschluesseln(daten, verweis) }
        // dieselbe Größe mit Nullen geht
        gepolstert[540] = 0
        val chiffre2 = Cipher.getInstance("AES/CBC/PKCS5Padding").apply {
            init(Cipher.ENCRYPT_MODE, SecretKeySpec(schluessel, 0, 32, "AES"), IvParameterSpec(iv))
        }.doFinal(gepolstert)
        val mac2 = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(schluessel, 32, 32, "HmacSHA256")) }
        mac2.update(iv)
        val daten2 = iv + chiffre2 + mac2.doFinal(chiffre2)
        val verweis2 = Anhangsverweis("a", schluessel, MessageDigest.getInstance("SHA-256").digest(daten2), 1, "text/plain")
        assertContentEquals(byteArrayOf(42), Anhangsverschluesselung.entschluesseln(daten2, verweis2))
    }
}
