package de.m3n5ch.rohrpost

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

// Die Linie „Neue Nachrichten“ im offenen Gespräch (Paket „Trennlinien im Chat“). Nur erfundene Schlüssel.
class NeueLinieTest {
    @Test
    fun beimOeffnenUeberDerErstenUngelesenen() {
        val l = NeueLinie()
        l.gespraechGewechselt()
        l.lesen { "n7" }
        assertEquals("n7", l.ab)
    }

    @Test
    fun bleibtWaehrendDerChatOffenIst() {
        val l = NeueLinie()
        l.gespraechGewechselt()
        l.lesen { "n7" }
        // Neues kommt an, während der Chat offen ist: Die Linie wandert nicht mit.
        l.lesen { "n9" }
        assertEquals("n7", l.ab)
    }

    @Test
    fun verschwindetBeimZurueckkommenOhneUngelesenes() {
        // Befund vom 09.12.2026: Mit nur einem Gespräch ist nie ein anderes offen, die Linie stand stundenlang über
        // einer längst gelesenen und angehörten Sprachnachricht.
        val l = NeueLinie()
        l.gespraechGewechselt()
        l.lesen { "n7" }
        l.appWarWeg()
        l.lesen { null }
        assertNull(l.ab)
    }

    @Test
    fun ruecktBeimZurueckkommenZurNaechstenUngelesenen() {
        val l = NeueLinie()
        l.gespraechGewechselt()
        l.lesen { "n7" }
        l.appWarWeg()
        l.lesen { "n12" }
        assertEquals("n12", l.ab)
    }

    @Test
    fun anderesGespraechNimmtSieWeg() {
        val l = NeueLinie()
        l.gespraechGewechselt()
        l.lesen { "n7" }
        l.gespraechGewechselt()
        assertNull(l.ab)
        l.lesen { null }
        assertNull(l.ab)
    }
}
