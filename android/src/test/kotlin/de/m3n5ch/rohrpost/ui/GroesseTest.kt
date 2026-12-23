package de.m3n5ch.rohrpost.ui

import kotlin.test.Test
import kotlin.test.assertEquals

// Wie die gewählte Größe in der Ablage steht und wieder herauskommt (seit 07.12.2026).
class GroesseTest {
    @Test
    fun hinUndZurueck() {
        for (g in Groesse.entries) assertEquals(g, Groesse.aus(g.alsBytes()))
    }

    @Test
    fun fehlendUndUnbekanntGeltenAlsStandard() {
        assertEquals(Groesse.MITTEL, Groesse.STANDARD)
        assertEquals(Groesse.STANDARD, Groesse.aus(null))
        assertEquals(Groesse.STANDARD, Groesse.aus(byteArrayOf()))
        assertEquals(Groesse.STANDARD, Groesse.aus(byteArrayOf(55)))
        assertEquals(Groesse.STANDARD, Groesse.aus(byteArrayOf(90, 0)))
    }

    @Test
    fun stufenSteigen() {
        assertEquals(listOf(80, 90, 100, 115), Groesse.entries.map { it.prozent })
    }
}
