package de.m3n5ch.rohrpost.ui

import de.m3n5ch.rohrpost.kern.Verbindung
import kotlin.test.Test
import kotlin.test.assertEquals

// Übergabe Nr. 99: „kein Internet“ nur, wenn Android kein Netz mit Internet meldet, sonst liegt es am Server.
class NetzlageTest {
    @Test
    fun serverWegMitHandynetz() {
        assertEquals(Netzlage.SERVER_WEG, netzlage(Verbindung.KEIN_NETZ, handynetz = true))
    }

    @Test
    fun keinInternetOhneHandynetz() {
        assertEquals(Netzlage.KEIN_INTERNET, netzlage(Verbindung.KEIN_NETZ, handynetz = false))
    }

    @Test
    fun sonstKeinStreifenAusserAbgemeldet() {
        for (netz in listOf(true, false)) {
            assertEquals(Netzlage.ABGEMELDET, netzlage(Verbindung.ABGEMELDET, netz))
            for (v in Verbindung.entries.filter { it != Verbindung.KEIN_NETZ && it != Verbindung.ABGEMELDET }) {
                assertEquals(Netzlage.OK, netzlage(v, netz), v.name)
            }
        }
    }
}
