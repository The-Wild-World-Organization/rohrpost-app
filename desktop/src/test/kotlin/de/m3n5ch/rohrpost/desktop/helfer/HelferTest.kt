package de.m3n5ch.rohrpost.desktop.helfer

import de.m3n5ch.rohrpost.desktop.Abmeldung
import de.m3n5ch.rohrpost.desktop.logbuch
import java.io.IOException
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class HelferTest {
    private val ordner = Files.createTempDirectory("rohrpost-helfer")

    @BeforeTest
    fun logRuht() {
        logbuch.ruht = true
    }

    @AfterTest
    fun aufraeumen() {
        logbuch.ruht = false
        ordner.toFile().deleteRecursively()
    }

    @Test
    fun geloeschtHeisstEsNurWennAllesWegIst() {
        assertContains(fernLoeschen(Abmeldung(ordner), {}) {}, "sind gelöscht")
        val fest = Abmeldung(ordner) { throw IOException() }
        val text = fernLoeschen(fest, {}) {}
        assertFalse("gelöscht" in text)
        assertContains(text, "neu starten")
        assertTrue(fest.offen, "Der nächste Start löscht zu Ende")
    }

    @Test
    fun ohneMarkeVersuchtErEsWeiter() {
        // An der Stelle des Ordners liegt eine Datei, die Marke lässt sich nicht anlegen.
        val stelle = ordner.resolve("ablage")
        Files.createFile(stelle)
        var pausen = 0
        val ablauf = mutableListOf<String>()
        fernLoeschen(Abmeldung(stelle), { if (++pausen == 2) Files.delete(stelle) }) { ablauf += "geleert nach $pausen" }
        assertEquals(listOf("geleert nach 2"), ablauf)
    }

    @Test
    fun auchEinFehlerDerLaufzeitErreichtDieOberflaeche() {
        val zeilen = mutableListOf<String>()
        gesichert(Kernprotokoll { zeilen += it }) { throw UnsatisfiedLinkError("geheim") }
        val stand = Json.parseToJsonElement(zeilen.single()).jsonObject
        assertEquals("fehler", stand.getValue("stand").jsonPrimitive.content)
        assertFalse("geheim" in zeilen.single())
    }
}
