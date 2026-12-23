package de.m3n5ch.rohrpost.desktop

import java.nio.file.Files
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EinzelstartTest {
    private val ordner = Files.createTempDirectory("einzelstart").resolve("Rohrpost")

    @Test
    fun dasZweiteProgrammDarfNichtUndBittetUmDasFenster() {
        val erstes = Einzelstart(ordner)
        assertTrue(erstes.belegen())
        assertFalse(erstes.bitteAbholen())

        val zweites = Einzelstart(ordner)
        assertFalse(zweites.belegen())
        zweites.zeigenBitten()

        assertTrue(erstes.bitteAbholen())
        assertFalse(erstes.bitteAbholen(), "jede Bitte gilt einmal")
        erstes.close()
    }

    @Test
    fun nachDemEndeIstWiederFreiUndEineAlteBitteGiltNicht() {
        val erstes = Einzelstart(ordner)
        assertTrue(erstes.belegen())
        erstes.close()
        erstes.zeigenBitten()

        val naechstes = Einzelstart(ordner)
        assertTrue(naechstes.belegen())
        assertFalse(naechstes.bitteAbholen())
        naechstes.close()
    }

    @Test
    fun dasZweiteEndetSobaldDasLaufendeDieBitteAbholt() {
        val erstes = Einzelstart(ordner)
        assertTrue(erstes.belegen())
        val abholer = thread { while (!erstes.bitteAbholen()) Thread.sleep(10) }

        assertFalse(Einzelstart(ordner).bittenOderUebernehmen(hoechstensMs = 10_000, schrittMs = 10))
        abholer.join()
        erstes.close()
    }

    @Test
    fun dasZweiteUebernimmtWennDasLaufendeGeradeEndet() {
        val erstes = Einzelstart(ordner)
        assertTrue(erstes.belegen())
        val ende = thread { Thread.sleep(200); erstes.close() } // holt keine Bitte mehr ab

        val zweites = Einzelstart(ordner)
        assertTrue(zweites.bittenOderUebernehmen(hoechstensMs = 10_000, schrittMs = 10))
        ende.join()
        assertFalse(zweites.bitteAbholen())
        assertFalse(Einzelstart(ordner).belegen())
        zweites.close()
    }

    @Test
    fun dasZweiteWartetNichtEwigAufEinHaengendes() {
        val erstes = Einzelstart(ordner)
        assertTrue(erstes.belegen())
        assertFalse(Einzelstart(ordner).bittenOderUebernehmen(hoechstensMs = 100, schrittMs = 10))
        erstes.close()
    }

    @Test
    fun ohnePruefbareSperreStartetRohrpostTrotzdem() {
        val datei = Files.createTempFile("kein", "ordner")
        assertTrue(Einzelstart(datei).belegen())
    }
}
