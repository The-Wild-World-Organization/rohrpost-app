package de.m3n5ch.rohrpost.kern

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Das Format des Feeds vom Server (docs/SERVER.md, „Neuigkeiten“), mit synthetischen Daten. */
class NeuigkeitenTest {
    private val beispiel = """
        {"eintraege":[
          {"nummer":7,"projekt":"Beispiel","version":"1.2","titel":"Kleine Fassung","zeit":"2026-12-14T09:12:00Z",
           "neu":["Erstes","Zweites"],"besser":[],"behoben":["Drittes"],"spaeter":"ignoriert"},
          {"nummer":6,"projekt":"Anderes","version":"2.3.1","zeit":"2026-12-13T08:00:00Z","neu":["Nur eins"]}
        ],"projekte":["Anderes","Beispiel"],"mehr":true}
    """.trimIndent()

    @Test
    fun liestDenFeedUndUebergehtUnbekanntes() {
        val feed = netzJson.decodeFromString(NetzFeed.serializer(), beispiel)
        assertEquals(2, feed.eintraege.size)
        val erster = feed.eintraege[0]
        assertEquals(7L, erster.nummer)
        assertEquals("Beispiel", erster.projekt)
        assertEquals("2026-12-14T09:12:00Z", erster.zeit)
        assertEquals(listOf("Erstes", "Zweites"), erster.neu)
        assertEquals(listOf("Drittes"), erster.behoben)
        assertTrue(erster.besser.isEmpty())
        // Fehlende Gruppen und fehlender Titel sind leer.
        assertEquals("", feed.eintraege[1].titel)
        assertTrue(feed.eintraege[1].behoben.isEmpty())
        assertEquals(listOf("Anderes", "Beispiel"), feed.projekte)
    }

    @Test
    fun leereAntwortIstLeer() {
        val feed = netzJson.decodeFromString(NetzFeed.serializer(), "{}")
        assertTrue(feed.eintraege.isEmpty() && feed.projekte.isEmpty())
    }

    @Test
    fun toStringVerratNichts() {
        assertEquals("Feedeintrag", Feedeintrag(1, "P", "1", "Titel", "z", listOf("geheim"), emptyList(), emptyList()).toString())
    }
}
