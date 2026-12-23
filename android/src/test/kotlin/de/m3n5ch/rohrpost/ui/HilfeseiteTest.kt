package de.m3n5ch.rohrpost.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class HilfeseiteTest {
    @Test
    fun adresseKommtVomEigenenServer() {
        assertEquals("https://rohrpost.example/hilfe", Hilfeseite.adresse("https://rohrpost.example"))
        assertEquals("https://rohrpost.example:8443/hilfe", Hilfeseite.adresse("https://rohrpost.example:8443/"))
        assertEquals("http://127.0.0.1:8080/hilfe", Hilfeseite.adresse("http://127.0.0.1:8080"))
    }

    @Test
    fun andereFormenGibtEsNicht() {
        for (falsch in listOf("", "http://rohrpost.example", "https://rohrpost.example/pfad", "https://a@b.example", "javascript:alert(1)", "https://rohrpost.example?x")) {
            assertNull(Hilfeseite.adresse(falsch), falsch)
        }
    }
}
