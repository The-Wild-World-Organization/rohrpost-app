package de.m3n5ch.rohrpost.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class DiktattextTest {
    @Test
    fun saetzeMitLeerzeichen() {
        assertEquals("ich komme gleich bring Brot mit", Diktattext.verbinden(listOf("ich komme gleich ", " bring Brot"), "mit"))
        assertEquals("", Diktattext.verbinden(emptyList(), " "))
        assertEquals("hallo", Diktattext.verbinden(listOf("", "hallo"), ""))
    }

    @Test
    fun anVorhandenenText() {
        assertEquals("Ich komme", Diktattext.imFeld("", "ich komme"))
        assertEquals("Hallo, ich komme", Diktattext.imFeld("Hallo,", "ich komme"))
        assertEquals("Hallo, ich komme", Diktattext.imFeld("Hallo, ", "ich komme"))
        assertEquals("Hallo", Diktattext.imFeld("Hallo", " "))
    }
}
