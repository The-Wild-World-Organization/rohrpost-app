package de.m3n5ch.rohrpost.ui

import kotlin.test.Test
import kotlin.test.assertEquals

class ProjektFarbenTest {
    @Test
    fun dreissigProjekteHabenDreissigFarben() {
        val namen = (1..30).map { "Projekt $it" }
        assertEquals(30, projektFarben(namen).values.toSet().size)
    }

    @Test
    fun reihenfolgeEgal() {
        val a = projektFarben(listOf("Rohrpost", "Beispiel"))
        assertEquals(a, projektFarben(listOf("Beispiel", "Rohrpost")))
        assertEquals(2, a.values.toSet().size)
    }

    @Test
    fun ueberDreissigProjekteWiederholenFarbenOhneAbsturz() {
        val namen = (1..45).map { "Projekt $it" }
        assertEquals(45, projektFarben(namen).size)
    }
}
