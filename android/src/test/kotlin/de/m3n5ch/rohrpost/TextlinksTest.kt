package de.m3n5ch.rohrpost

import de.m3n5ch.rohrpost.ui.Textlinks
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

// Welche Webadressen die App in Nachrichten antippbar macht. Nur erfundene Adressen.
class TextlinksTest {
    private fun adressen(t: String) = Textlinks.finden(t).map { it.adresse }

    @Test
    fun findetHttpsMitPfad() {
        assertEquals(listOf("https://beispiel.example/a/b?x=1#k"), adressen("Schau: https://beispiel.example/a/b?x=1#k bitte"))
    }

    @Test
    fun satzzeichenAmEndeGehoerenNichtDazu() {
        assertEquals(listOf("https://beispiel.example"), adressen("Siehe https://beispiel.example."))
        assertEquals(listOf("https://beispiel.example/x"), adressen("(https://beispiel.example/x)"))
        assertEquals(listOf("https://de.example/Wiki_(Test)"), adressen("https://de.example/Wiki_(Test)!"))
    }

    @Test
    fun wwwBekommtHttps() {
        val f = Textlinks.finden("Geh auf www.beispiel.example heute")
        assertEquals("https://www.beispiel.example", f.single().adresse)
        assertEquals("www.beispiel.example", "Geh auf www.beispiel.example heute".substring(f.single().von, f.single().bis))
    }

    @Test
    fun andereSchemataWerdenIgnoriert() {
        assertTrue(adressen("javascript:alert(1) intent://x mailto:a@b.example tel:123 ftp://x.example").isEmpty())
    }

    @Test
    fun mehrereUndGrossschreibung() {
        assertEquals(listOf("HTTPS://A.example", "http://b.example/c"), adressen("HTTPS://A.example und http://b.example/c"))
    }

    @Test
    fun ohneRechnernamenKeinLink() {
        assertTrue(adressen("https:// oder http://x oder www.").isEmpty())
    }

    @Test
    fun sehrLangeTexteBleibenOhneLinks() {
        assertTrue(adressen("x ".repeat(11_000) + "https://beispiel.example").isEmpty())
    }

    @Test
    fun wwwMitSchemaImPfadUndWwwMitteImWort() {
        assertEquals(listOf("https://www.beispiel.example/weiter?u=http://x"), adressen("www.beispiel.example/weiter?u=http://x"))
        assertTrue(adressen("max@www.beispiel.example und a-www.beispiel.example").isEmpty())
    }
}
