package de.m3n5ch.rohrpost.ui

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import de.m3n5ch.rohrpost.kern.Inhalt
import org.junit.Assert.assertEquals
import org.junit.Test

/** Paket „Personen umbenennen“: Das Feld für den Namen nimmt genau so viel wie der Kern. */
class NamenTest {
    @Test
    fun grenzeWieImKern() {
        assertEquals(Inhalt.MAX_NAME, NAME_BYTES)
    }

    @Test
    fun kurzBleibtWieEsIst() {
        val wert = TextFieldValue("Lili", TextRange(2))
        assertEquals(wert, gekuerzt(wert, NAME_BYTES))
    }

    @Test
    fun zuLangWirdGekuerztOhneZeichenZuZerteilen() {
        assertEquals("x".repeat(64), gekuerzt(TextFieldValue("x".repeat(70)), NAME_BYTES).text)
        // „ä“ hat 2 Bytes: 63 + 2 passt nicht mehr, also bleibt es bei 63.
        assertEquals("x".repeat(63), gekuerzt(TextFieldValue("x".repeat(63) + "ä"), NAME_BYTES).text)
        // Ein Emoji außerhalb der BMP (4 Bytes, 2 UTF-16-Einheiten) wird nie halbiert.
        val emoji = "😀"
        val gekuerzt = gekuerzt(TextFieldValue("x".repeat(61) + emoji), NAME_BYTES)
        assertEquals("x".repeat(61), gekuerzt.text)
        assertEquals(TextRange(61), gekuerzt.selection)
    }
}
