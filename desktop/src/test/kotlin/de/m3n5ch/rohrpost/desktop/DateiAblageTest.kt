package de.m3n5ch.rohrpost.desktop

import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

// Die Ablage des PCs ist ein eigenes Format (AGENTS.md: nur mit Testvektoren). Der Vektor stammt nicht aus diesem
// Code, sondern aus einer unabhängigen Berechnung (Python `cryptography`, AES-256-GCM): Schlüssel 00 01 … 1f,
// Nonce 00 … 0b, Zusatzdaten "RPA1", Klartext = Anzahl 1, Schlüssel "a/b", Wert 01 02 03.
class DateiAblageTest {
    /** Hält den Hauptschlüssel unverändert: Der Test prüft das Dateiformat, nicht Windows. */
    private object Durchreicher : Schluesselschutz {
        override fun schuetzen(klar: ByteArray) = klar.copyOf()
        override fun oeffnen(geschuetzt: ByteArray) = geschuetzt.copyOf()
    }

    private val hauptschluessel = ByteArray(32) { it.toByte() }
    private val nonce = ByteArray(12) { it.toByte() }

    private fun ordner(): Path = Files.createTempDirectory("rohrpost-test")

    @Test
    fun dateiHatFestesFormat() {
        val dir = ordner()
        Files.write(dir.resolve(DateiAblage.SCHLUESSEL_DATEI), hauptschluessel)
        val ablage = DateiAblage(dir, Durchreicher) { nonce }
        ablage.schreiben("a/b", byteArrayOf(1, 2, 3))
        ablage.verdichten()
        assertEquals(VEKTOR, Files.readAllBytes(dir.resolve(DateiAblage.ABLAGE_DATEI)).hex())
    }

    @Test
    fun vektorLaesstSichLesen() {
        val dir = ordner()
        Files.write(dir.resolve(DateiAblage.SCHLUESSEL_DATEI), hauptschluessel)
        Files.write(dir.resolve(DateiAblage.ABLAGE_DATEI), VEKTOR.hexBytes())
        val ablage = DateiAblage(dir, Durchreicher)
        assertContentEquals(byteArrayOf(1, 2, 3), ablage.lesen("a/b"))
    }

    @Test
    fun behaeltWerteUeberNeustartUndSchluesselLiegtNichtImKlartext() {
        val dir = ordner()
        val schutz = object : Schluesselschutz {
            override fun schuetzen(klar: ByteArray) = ByteArray(klar.size) { (klar[it].toInt() xor 0x5A).toByte() }
            override fun oeffnen(geschuetzt: ByteArray) = schuetzen(geschuetzt)
        }
        val a = DateiAblage(dir, schutz)
        val geheim = "GEHEIMER-TEXT-GEHEIMER-TEXT".encodeToByteArray()
        a.uebernehmen(mapOf("x/1" to byteArrayOf(9), "x/2" to byteArrayOf(8), "y" to geheim))
        a.loeschen("x/2")
        val b = DateiAblage(dir, schutz)
        assertContentEquals(byteArrayOf(9), b.lesen("x/1"))
        assertNull(b.lesen("x/2"))
        assertEquals(listOf("x/1"), b.schluessel("x/"))
        // Der Klartext steht nicht in der Datei, und der abgelegte Schlüssel ist der geschützte, nicht der echte.
        // Weder im Verlauf noch in der Ganzdatei (nach dem Verdichten) steht etwas im Klartext, auch kein Schlüsselname.
        assertTrue(Files.readAllBytes(dir.resolve(DateiAblage.VERLAUF_DATEI)).let { v -> v.indices.none { i -> i + 3 <= v.size && v.copyOfRange(i, i + 3).contentEquals("x/1".encodeToByteArray()) } })
        b.verdichten()
        val datei = Files.readAllBytes(dir.resolve(DateiAblage.ABLAGE_DATEI))
        assertTrue(datei.indices.none { i -> i + geheim.size <= datei.size && datei.copyOfRange(i, i + geheim.size).contentEquals(geheim) })
        val geschuetzt = Files.readAllBytes(dir.resolve(DateiAblage.SCHLUESSEL_DATEI))
        assertEquals(32, geschuetzt.size)
        val echt = schutz.oeffnen(geschuetzt)
        assertTrue(!geschuetzt.contentEquals(echt))
    }

    @Test
    fun veraenderteDateiBrichtAb() {
        val dir = ordner()
        val a = DateiAblage(dir, Durchreicher)
        a.schreiben("k", byteArrayOf(1))
        a.verdichten()
        val datei = dir.resolve(DateiAblage.ABLAGE_DATEI)
        val bytes = Files.readAllBytes(datei)
        bytes[bytes.size - 1] = (bytes.last().toInt() xor 1).toByte()
        Files.write(datei, bytes)
        assertFailsWith<IllegalStateException> { DateiAblage(dir, Durchreicher) }
    }

    @Test
    fun ablageOhneSchluesselWirdNichtNeuAngelegt() {
        val dir = ordner()
        DateiAblage(dir, Durchreicher).schreiben("k", byteArrayOf(1)) // steht nur im Verlauf
        Files.delete(dir.resolve(DateiAblage.SCHLUESSEL_DATEI))
        assertFailsWith<IllegalStateException> { DateiAblage(dir, Durchreicher) }
    }

    // Vektor des Änderungsverlaufs, unabhängig berechnet (Python `cryptography`, AES-256-GCM): gleicher Schlüssel und
    // Nonce, Zusatzdaten "RPJ1" und Nummer 0, Klartext = zwei Änderungen: "a/b" = 01 02 03, "c" gelöscht.
    @Test
    fun verlaufHatFestesFormat() {
        val dir = ordner()
        Files.write(dir.resolve(DateiAblage.SCHLUESSEL_DATEI), hauptschluessel)
        val ablage = DateiAblage(dir, Durchreicher) { nonce }
        ablage.uebernehmen(linkedMapOf("a/b" to byteArrayOf(1, 2, 3), "c" to null))
        assertEquals(VERLAUF_VEKTOR, Files.readAllBytes(dir.resolve(DateiAblage.VERLAUF_DATEI)).hex())
        // Und er lässt sich lesen.
        Files.write(dir.resolve(DateiAblage.VERLAUF_DATEI), VERLAUF_VEKTOR.hexBytes())
        assertContentEquals(byteArrayOf(1, 2, 3), DateiAblage(dir, Durchreicher).lesen("a/b"))
    }

    @Test
    fun aenderungenUeberlebenNeustartOhneGanzdateiUndVerdichten() {
        val dir = ordner()
        val a = DateiAblage(dir, Durchreicher)
        a.schreiben("x", byteArrayOf(1))
        a.uebernehmen(mapOf("y" to byteArrayOf(2), "x" to null))
        // Die Ganzdatei entsteht erst beim Verdichten, vorher steht alles im Verlauf.
        assertTrue(!Files.exists(dir.resolve(DateiAblage.ABLAGE_DATEI)))
        val b = DateiAblage(dir, Durchreicher)
        assertNull(b.lesen("x"))
        assertContentEquals(byteArrayOf(2), b.lesen("y"))
        b.verdichten()
        assertTrue(!Files.exists(dir.resolve(DateiAblage.VERLAUF_DATEI)))
        b.schreiben("z", byteArrayOf(3))
        val c = DateiAblage(dir, Durchreicher)
        assertEquals(listOf("y", "z"), c.schluessel(""))
    }

    @Test
    fun halberLetzterEintragZaehltNichtVollstaendigerFalscherBrichtAb() {
        val dir = ordner()
        val a = DateiAblage(dir, Durchreicher)
        a.schreiben("x", byteArrayOf(1))
        a.schreiben("y", byteArrayOf(2))
        val datei = dir.resolve(DateiAblage.VERLAUF_DATEI)
        val ganz = Files.readAllBytes(datei)
        Files.write(datei, ganz.copyOf(ganz.size - 5))
        val b = DateiAblage(dir, Durchreicher)
        assertContentEquals(byteArrayOf(1), b.lesen("x"))
        assertNull(b.lesen("y"))
        // Abgeschnitten, das nächste Schreiben hängt sauber an.
        b.schreiben("w", byteArrayOf(4))
        assertContentEquals(byteArrayOf(4), DateiAblage(dir, Durchreicher).lesen("w"))
        val bytes = Files.readAllBytes(datei)
        bytes[bytes.size - 1] = (bytes.last().toInt() xor 1).toByte()
        Files.write(datei, bytes)
        assertFailsWith<IllegalStateException> { DateiAblage(dir, Durchreicher) }
    }

    @Test
    fun nullenAmEndeZaehlenAlsAbgebrochenesSchreiben() {
        val dir = ordner()
        val a = DateiAblage(dir, Durchreicher)
        a.schreiben("x", byteArrayOf(1))
        val datei = dir.resolve(DateiAblage.VERLAUF_DATEI)
        Files.write(datei, Files.readAllBytes(datei) + ByteArray(7))
        val b = DateiAblage(dir, Durchreicher)
        assertContentEquals(byteArrayOf(1), b.lesen("x"))
        b.schreiben("y", byteArrayOf(2))
        assertContentEquals(byteArrayOf(2), DateiAblage(dir, Durchreicher).lesen("y"))
    }

    @Test
    fun vertauschteEintraegeBrechenAb() {
        val dir = ordner()
        val a = DateiAblage(dir, Durchreicher)
        a.schreiben("x", byteArrayOf(1))
        val erster = Files.readAllBytes(dir.resolve(DateiAblage.VERLAUF_DATEI))
        a.schreiben("y", byteArrayOf(2))
        val beide = Files.readAllBytes(dir.resolve(DateiAblage.VERLAUF_DATEI))
        val zweiter = beide.copyOfRange(erster.size, beide.size)
        Files.write(dir.resolve(DateiAblage.VERLAUF_DATEI), zweiter + erster)
        assertFailsWith<IllegalStateException> { DateiAblage(dir, Durchreicher) }
    }

    private fun ByteArray.hex() = joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }
    private fun String.hexBytes() = ByteArray(length / 2) { substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    private companion object {
        const val VERLAUF_VEKTOR = "00000033000102030405060708090a0b4702d619c5e6a334ef41978bb2e87a6e83d7e4cb0f84a022f47600e7d79689af485c8e2b0faac6"
        const val VEKTOR = "52504131000102030405060708090a0b4702d61ac5e6a334ef41978bb2e87a6e14382c8a76a457877ae1161858ad78fc"
    }
}
