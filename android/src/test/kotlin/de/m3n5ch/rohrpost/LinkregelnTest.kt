package de.m3n5ch.rohrpost

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LinkregelnTest {
    private val rechner = "links.example.org"

    @Test
    fun eigeneLinksGelten() {
        assertTrue(Linkregeln.eigener("rohrpost", null, rechner))
        assertTrue(Linkregeln.eigener("https", "links.example.org", rechner))
        assertTrue(Linkregeln.eigener("https", "Links.Example.org", rechner))
    }

    @Test
    fun fremdesGiltNicht() {
        assertFalse(Linkregeln.eigener("https", "boese.example.net", rechner))
        assertFalse(Linkregeln.eigener("https", "links.example.org.boese.net", rechner))
        assertFalse(Linkregeln.eigener("https", null, rechner))
        assertFalse(Linkregeln.eigener("http", "links.example.org", rechner))
        assertFalse(Linkregeln.eigener("content", "links.example.org", rechner))
        assertFalse(Linkregeln.eigener(null, null, rechner))
    }
}
