package de.m3n5ch.rohrpost.datei

import de.m3n5ch.rohrpost.sicherung.Dateisicherung
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Der [Teilanbieter] gibt nur Dateien unter dem Namen heraus, den Rohrpost selbst vergibt. */
class SicherungsnameTest {
    @Test
    fun nurEigeneNamen() {
        val name = Dateisicherung.dateiname(1_798_400_000_000)
        assertTrue(Dateisicherung.istName(name), name)
        for (fremd in listOf(null, "", "../ablage", "../$name", "$name/..", "$name\n", "Rohrpost-Chats-2026-12-27.rohrpost.bin", "Rohrpost-Chats-..-..-...rohrpost")) {
            assertFalse(Dateisicherung.istName(fremd))
        }
        val marke = java.util.UUID.randomUUID().toString()
        assertTrue(Dateisicherung.istMarke(marke), marke)
        for (fremd in listOf(null, "", "..", "../$marke", "$marke/..", "$marke\n")) assertFalse(Dateisicherung.istMarke(fremd))
    }
}
