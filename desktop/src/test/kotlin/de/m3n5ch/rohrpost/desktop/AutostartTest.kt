package de.m3n5ch.rohrpost.desktop

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AutostartTest {
    @Test
    fun ohnePaketGibtEsKeinenAutostart() {
        val aufrufe = mutableListOf<List<String>>()
        val a = Autostart(null) { aufrufe += it; 0 }
        assertFalse(a.moeglich)
        assertFalse(a.istAn())
        assertFalse(a.setzen(true))
        assertTrue(aufrufe.isEmpty())
    }

    @Test
    fun einEintragMitHintergrundMarke() {
        var da = false
        val aufrufe = mutableListOf<List<String>>()
        val a = Autostart("C:\\Users\\x\\AppData\\Local\\Rohrpost\\Rohrpost.exe") {
            aufrufe += it
            when (it[0]) { "add" -> da = true; "delete" -> da = false }
            if (it[0] == "query" && !da) 1 else 0
        }
        assertFalse(a.istAn())
        assertTrue(a.setzen(true))
        assertEquals(listOf("add", Autostart.SCHLUESSEL, "/v", "Rohrpost", "/t", "REG_SZ", "/d", "\\\"C:\\Users\\x\\AppData\\Local\\Rohrpost\\Rohrpost.exe\\\" --hintergrund", "/f"), aufrufe.first { it[0] == "add" })
        assertFalse(a.setzen(false))
    }

    @Test
    fun scheitertRegWirdDerStandEhrlichGemeldet() {
        val a = Autostart("x.exe") { 1 }
        assertFalse(a.setzen(true))
    }
}
