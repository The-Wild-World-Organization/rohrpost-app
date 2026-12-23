package de.m3n5ch.rohrpost.ui

import de.m3n5ch.rohrpost.kern.Zustand
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

// Paket „Suche in Chats“: was passt, wo der Ausschnitt anfängt und welche Blasen im Chat gefunden werden. Erfundene Texte.
class SucheTest {
    private fun blase(k: String, text: String?, art: Blasenart = Blasenart.TEXT, name: String? = null) =
        Blase(k, false, art, text, 0L, Zustand.GELESEN, name = name)

    @Test
    fun findetOhneRuecksichtAufGrossUndKleinschreibung() {
        assertEquals(15..20, Suche.finden("Wir buchen den Urlaub", "urlaub"))
        assertTrue(Suche.passt("ÄRGER im Büro", "ärger"))
        assertTrue(Suche.passt("Straße", "straße"))
    }

    @Test
    fun leereSucheUndLeererTextFindenNichts() {
        assertNull(Suche.finden("abc", ""))
        assertNull(Suche.finden("abc", "   "))
        assertNull(Suche.finden(null, "a"))
        assertTrue(Suche.treffer(listOf(blase("1", "abc")), " ").isEmpty())
    }

    @Test
    fun mindestlaenge() {
        assertTrue(Suche.gueltig("a"))
        assertTrue(!Suche.gueltig("a ", Suche.MIN_ALLE))
        assertTrue(Suche.gueltig("ab", Suche.MIN_ALLE))
    }

    @Test
    fun ausschnittKuerztMitPunkten() {
        val lang = "x".repeat(80) + " Urlaub " + "y".repeat(80)
        val a = Suche.ausschnitt(lang, "urlaub")!!
        assertEquals("Urlaub", a.treffer)
        assertTrue(a.vor.startsWith("…"))
        assertTrue(a.nach.endsWith("…"))
        assertTrue(a.vor.length < 45 && a.nach.length < 45)
    }

    @Test
    fun ausschnittKurzerTextBleibtGanzUndZeilenumbruchWirdLeerzeichen() {
        val a = Suche.ausschnitt("Hallo\nUrlaub\n\nbald", "urlaub")!!
        assertEquals("Hallo Urlaub  bald", a.vor + a.treffer + a.nach)
    }

    @Test
    fun alleStellenOhneUeberlappung() {
        assertEquals(listOf(0..1, 2..3), Suche.alle("aaaa", "aa"))
        assertEquals(emptyList(), Suche.alle("abc", "x"))
    }

    @Test
    fun trefferImChatInReihenfolgeMitBeschriftungUndDateiname() {
        val blasen = listOf(
            blase("1", "Urlaub im Januar"),
            blase("2", "nichts"),
            blase("3", "Bild vom URLAUB", Blasenart.FOTO),
            blase("4", null, Blasenart.ANHANG, name = "urlaub.pdf"),
            blase("5", "Urlaub", Blasenart.HINWEIS),
            blase("6", "Urlaub", Blasenart.UNLESBAR),
        )
        assertEquals(listOf("1", "3", "4"), Suche.treffer(blasen, "urlaub"))
    }

    @Test
    fun toStringZeigtNieDenText() {
        assertEquals("Suchtreffer", Suchtreffer("k", "n", false, "s", "geheim", 0L, false).toString())
        assertEquals("Ausschnitt", Suche.ausschnitt("geheim", "gehe")!!.toString())
    }
}
