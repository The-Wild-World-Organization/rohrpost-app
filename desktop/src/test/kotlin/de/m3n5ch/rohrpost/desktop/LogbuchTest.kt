package de.m3n5ch.rohrpost.desktop

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

// Logdatei des PCs (Paket „Logging“): eine Zeile je Ereignis, nie der Text einer Ausnahme, wird bei der Grenze umbenannt.
class LogbuchTest {
    private val ordner = Files.createTempDirectory("logbuch")

    @Test
    fun zeilenMitZeitNameUndWert() {
        val datei = ordner.resolve("rohrpost.log")
        val log = Logbuch(datei)
        log.schreiben("START")
        log.schreiben("UEBERNOMMEN_NACHRICHTEN", 12)
        val zeilen = Files.readAllLines(datei)
        assertEquals(2, zeilen.size)
        assertTrue(Regex("""\d{4}-\d\d-\d\d \d\d:\d\d:\d\d\.\d{3}  START""").matches(zeilen[0]), zeilen[0])
        assertTrue(zeilen[1].endsWith("  UEBERNOMMEN_NACHRICHTEN  12"), zeilen[1])
    }

    @Test
    fun ausnahmeOhneIhrenText() {
        val datei = ordner.resolve("rohrpost.log")
        Logbuch(datei).fehler("ABSTURZ", IllegalStateException("Hallo Mia, geheimer Text"))
        val zeile = Files.readAllLines(datei).single()
        assertFalse("geheim" in zeile || "Mia" in zeile, zeile)
        assertTrue("ABSTURZ  IllegalStateException bei LogbuchTest.kt:" in zeile, zeile)
    }

    @Test
    fun wirdBeiDerGrenzeUmbenannt() {
        val datei = ordner.resolve("rohrpost.log")
        val log = Logbuch(datei, grenze = 100)
        repeat(10) { log.schreiben("EREIGNIS", it) }
        assertTrue(Files.exists(ordner.resolve("rohrpost.log.1")))
        assertTrue(Files.size(datei) <= 100 + 60)
    }
}
