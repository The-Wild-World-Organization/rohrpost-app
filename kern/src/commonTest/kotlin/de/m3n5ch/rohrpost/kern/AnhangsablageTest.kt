package de.m3n5ch.rohrpost.kern

import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AnhangsablageTest {
    private val ordner: File = Files.createTempDirectory("rohrpost-anhangsablage").toFile()
    private val name = "0123456789abcdef0123456789abcdef"

    @AfterTest
    fun weg() {
        ordner.deleteRecursively()
    }

    @Test
    fun ordnerSchreibtGanzOderGarNicht() {
        val ablage = OrdnerAnhangsablage(ordner)
        ablage.schreiben(name) { it.write(byteArrayOf(1, 2, 3)) }
        assertContentEquals(byteArrayOf(1, 2, 3), ablage.lesen(name)!!.use { it.readBytes() })
        assertEquals(3L, ablage.laenge(name))
        // Scheitert das Schreiben, bleibt der alte Stand und keine halbe Datei
        assertFailsWith<IllegalStateException> { ablage.schreiben(name) { it.write(ByteArray(10)); error("Abbruch") } }
        assertEquals(3L, ablage.laenge(name))
        assertEquals(listOf(name), ablage.namen())
        assertEquals(listOf(name), ordner.list()!!.toList())
        // Reste eines Absturzes räumt aufraeumen weg, namen() zeigt sie nie
        File(ordner, ".$name.teil").writeBytes(ByteArray(5))
        assertEquals(listOf(name), ablage.namen())
        ablage.aufraeumen()
        assertEquals(listOf(name), ordner.list()!!.toList())
        ablage.loeschen(name)
        assertNull(ablage.lesen(name))
        assertNull(ablage.laenge(name))
        assertTrue(ablage.namen().isEmpty())
    }

    @Test
    fun nurEigeneNamen() {
        for (ablage in listOf(OrdnerAnhangsablage(ordner), SpeicherAnhangsablage())) {
            for (falsch in listOf("../x", "", "0123456789ABCDEF0123456789ABCDEF", ".$name", "$name/")) {
                assertFailsWith<IllegalArgumentException>(falsch) { ablage.schreiben(falsch) { } }
            }
        }
        assertFailsWith<IllegalArgumentException> { OrdnerAnhangsablage(ordner).lesen("../geheim") }
        assertFalse(File(ordner.parentFile, "x").exists())
    }

    @Test
    fun eintragZeigtKeinenSchluessel() {
        val schluessel = ByteArray(64) { 0x5A }
        val e = Anhangseintrag(name, null, schluessel, ByteArray(32) { 1 }, 1234, "image/jpeg", null, 0, Anhangsstand.DA)
        assertEquals("Anhangseintrag(image/jpeg, 1234 Bytes, DA)", e.toString())
        val zurueck = Anhangseintrag.lesen(e.mit(ablage = "0b6f3c1e-7d2a-4f5b-8c9d-0123456789ab", stand = Anhangsstand.WARTET).zuBytes())
        assertEquals("0b6f3c1e-7d2a-4f5b-8c9d-0123456789ab", zurueck.ablage)
        assertEquals(Anhangsstand.WARTET, zurueck.stand)
        assertContentEquals(schluessel, zurueck.verweis().schluessel)
        assertEquals("Anhangsinfo(image/jpeg, 1234 Bytes, WARTET)", zurueck.info().toString())
        erwarteFehler(Fehlerart.UNGUELTIG) { Anhangseintrag.lesen(e.zuBytes() + byteArrayOf(0)) }
    }
}
