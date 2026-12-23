package de.m3n5ch.rohrpost.desktop

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SucheTest {
    @Test
    fun findetOhneRuecksichtAufGrossUndKlein() {
        assertEquals(6..10, Suche.finden("Heute Abend Pizza", "abend"))
        assertNull(Suche.finden("Heute", "  "))
        assertNull(Suche.finden(null, "x"))
        assertTrue(Suche.passt("Äpfel", "äPF"))
    }

    @Test
    fun alleStellenOhneUeberlappung() {
        assertEquals(listOf(0..1, 2..3), Suche.alle("aaaa", "aa"))
    }

    @Test
    fun gueltigRespektiertMindestlaenge() {
        assertTrue(Suche.gueltig("a"))
        assertFalse(Suche.gueltig(" a ", Suche.MIN_ALLE))
        assertTrue(Suche.gueltig("ab", Suche.MIN_ALLE))
    }

    @Test
    fun ausschnittKuerztAnBeidenSeitenUndGlaettetUmbrueche() {
        val lang = "x".repeat(60) + " Treffer\nmitte " + "y".repeat(60)
        val a = assertNotNull(Suche.ausschnitt(lang, "treffer"))
        assertEquals("Treffer", a.treffer)
        assertTrue(a.vor.startsWith("…"))
        assertTrue(a.nach.endsWith("…"))
        assertFalse(a.nach.contains('\n'))
        val kurz = assertNotNull(Suche.ausschnitt("ein Treffer", "treffer"))
        assertEquals("ein ", kurz.vor)
        assertEquals("", kurz.nach)
    }

    @Test
    fun wahlBleibtAmTrefferUndFaelltSonstAufDenNeuesten() {
        assertEquals("b", Suche.wahlBehalten(listOf("a", "b", "c", "neu"), "b"))
        assertEquals("c", Suche.wahlBehalten(listOf("a", "c"), "b"))
        assertEquals("c", Suche.wahlBehalten(listOf("a", "c"), null))
        assertEquals(null, Suche.wahlBehalten(emptyList(), "b"))
    }

    @Test
    fun toStringZeigtNieDenText() {
        assertEquals("Suchtreffer", Suchtreffer("k", "Name", false, "id", "geheim", 0, false).toString())
        assertEquals("Ausschnitt", Suche.Ausschnitt("a", "geheim", "b").toString())
    }
}

class TextlinksTest {
    @Test
    fun kodiertWasInKeineAdresseGehoert() {
        assertEquals("https://de.wikipedia.org/wiki/K%C3%B6ln", Textlinks.kodieren("https://de.wikipedia.org/wiki/Köln"))
        assertEquals("https://x.de/a%E2%80%93b?f=A%7CB#c%23d", Textlinks.kodieren("https://x.de/a–b?f=A|B#c#d"))
        assertEquals("https://x.de/100%25/%5B1%5D/%F0%9F%98%80", Textlinks.kodieren("https://x.de/100%/[1]/😀"))
        for (gut in listOf("https://x.de/K%C3%B6ln?a=b&c=(d)#e", "https://[::1]:8080/a", "https://x.de", "/pfad?u=https://y.de/")) assertEquals(gut, Textlinks.kodieren(gut))
        for (krumm in listOf("https://x.de/css?family=A|B", "https://x.de/100%", "https://x.de/{a}[0]")) assertTrue(Textlinks.erlaubt(krumm), krumm)
        assertEquals("x.de", linkrechner("https://x.de/a|b"))
    }

    @Test
    fun findetAdressenOhneSatzzeichenAmEnde() {
        val t = "Schau https://example.org/a?b=1, oder www.beispiel.de. (https://x.de/y)"
        assertEquals(listOf("https://example.org/a?b=1", "https://www.beispiel.de", "https://x.de/y"), Textlinks.finden(t).map { it.adresse })
    }

    @Test
    fun keineLinksOhneRechnernamen() {
        assertTrue(Textlinks.finden("http://localhost und mailto:a@b.de und tel:123").isEmpty())
    }

    @Test
    fun nurHttpUndHttpsWerdenGeoeffnet() {
        assertTrue(Textlinks.erlaubt("https://example.org"))
        assertTrue(Textlinks.erlaubt("http://example.org"))
        assertFalse(Textlinks.erlaubt("file:///C:/Windows/system32/calc.exe"))
        assertFalse(Textlinks.erlaubt("javascript:alert(1)"))
        assertFalse(Textlinks.erlaubt("kein link"))
    }

    @Test
    fun linkrechnerOhneWww() {
        assertEquals("example.org", linkrechner("https://www.example.org/x"))
        assertEquals("", linkrechner("kaputt"))
    }

    @Test
    fun sechsReaktionenWieAmHandy() {
        assertEquals(listOf("❤️", "👍", "😂", "😮", "😢", "🙏"), EMOJIS)
    }
}
