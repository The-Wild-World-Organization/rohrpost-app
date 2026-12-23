package de.m3n5ch.rohrpost.kern

import kotlin.test.Test
import kotlin.test.assertTrue

// Läuft auf der JVM und als Host-Test des Android-Ziels (`:kern:allTests`). Belegt, dass libsignal samt
// nativer Bibliothek geladen wird und eine Sitzung mit Kyber-Prekey zustande kommt (Ziel von M1).
class SelbsttestTest {
    @Test
    fun austauschKlappt() {
        Selbsttest.pruefen()
        assertTrue(Selbsttest.laeuft())
    }

    @Test
    fun versionHatDieFormAusVersionUndCommits() {
        assertTrue(Regex("[0-9]+[.][0-9]+[.][0-9]+").matches(Rohrpost.VERSION), Rohrpost.VERSION)
    }
}
