package de.m3n5ch.rohrpost.kern

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

// Einladung und Kontaktcode als antippbarer Link: nur eine zweite Schreibweise von `rohrpost:…`, der Code steht
// hinter `#`, damit ihn kein Server sieht.
class WeblinkTest {
    private val alex = "0b6f3c1e-7d2a-4f5b-8c9d-0123456789ab"
    private val einladung = ByteArray(32) { it.toByte() }
    private val identitaet = ByteArray(33) { (0x05 + it).toByte() }
    private val beleg = ByteArray(32) { (0xa0 + it).toByte() }
    private val profil = ByteArray(32) { (0x40 + it).toByte() }

    private fun einladung(server: String = "https://post.example.org", ersatz: Boolean = false) =
        Einladungscode(server, einladung, alex, "Alex", identitaet, beleg, ersatz)

    private fun kontakt(server: String = "https://post.example.org") = Kontaktcode(server, alex, "Lina", identitaet, profil)

    @Test
    fun einladungAlsLinkTraegtDenCodeNurHinterDerRaute() {
        val code = einladung()
        val link = Weblink.einladung(code)
        assertEquals("https://post.example.org/einladung#" + code.zuText().removePrefix("rohrpost:"), link)
        assertTrue(Weblink.MUSTER.matches(link))
        val gelesen = Weblink.einladungLesen(link)
        assertEquals(code.server, gelesen.server)
        assertContentEquals(einladung, gelesen.einladung)
        assertContentEquals(beleg, gelesen.beleg)
        assertEquals("Alex", gelesen.name)
        assertFalse(gelesen.ersatz)
    }

    @Test
    fun kontaktAlsLink() {
        val code = kontakt("https://post.example.org:8443")
        val link = Weblink.kontakt(code)
        assertEquals("https://post.example.org:8443/kontakt#" + code.zuText().removePrefix("rohrpost:"), link)
        val gelesen = Weblink.kontaktLesen(link)
        assertEquals("Lina", gelesen.name)
        assertContentEquals(profil, gelesen.profil)
    }

    @Test
    fun ersatzeinladungNieAlsLink() {
        assertFailsWith<IllegalArgumentException> { Weblink.einladung(einladung(ersatz = true)) }
        // Auch von Hand gebaut nimmt das Lesen sie nicht an.
        val rest = einladung(ersatz = true).zuText().removePrefix("rohrpost:")
        assertFailsWith<Protokollfehler> { Weblink.einladungLesen("https://post.example.org/einladung#$rest") }
    }

    @Test
    fun rechnerMussZumServerImCodePassen() {
        val rest = einladung().zuText().removePrefix("rohrpost:")
        assertFailsWith<Protokollfehler> { Weblink.einladungLesen("https://boese.example.org/einladung#$rest") }
        assertFailsWith<Protokollfehler> { Weblink.einladungLesen("http://post.example.org/einladung#$rest") }
        val krest = kontakt().zuText().removePrefix("rohrpost:")
        assertFailsWith<Protokollfehler> { Weblink.kontaktLesen("https://post.example.org:444/kontakt#$krest") }
    }

    @Test
    fun wegUndArtMuessenPassen() {
        val rest = einladung().zuText().removePrefix("rohrpost:")
        val krest = kontakt().zuText().removePrefix("rohrpost:")
        // Einladung unter /kontakt und umgekehrt
        assertFailsWith<Protokollfehler> { Weblink.einladungLesen("https://post.example.org/kontakt#$rest") }
        assertFailsWith<Protokollfehler> { Weblink.kontaktLesen("https://post.example.org/einladung#$krest") }
        // Kontaktcode als Einladung gelesen
        assertFailsWith<Protokollfehler> { Weblink.einladungLesen("https://post.example.org/einladung#$krest") }
        for (falsch in listOf(
            "https://post.example.org/einladung?x=1#$rest",
            "https://post.example.org/einladung/#$rest",
            "https://nutzer@post.example.org/einladung#$rest",
            "https://post.example.org/einladung#$rest=",
            "https://post.example.org/einladung#",
            "rohrpost:$rest",
            " https://post.example.org/einladung#$rest",
        )) {
            assertFailsWith<Protokollfehler>(falsch) { Weblink.einladungLesen(falsch) }
        }
    }

    @Test
    fun linkImSatzFinden() {
        val link = Weblink.einladung(einladung())
        val satz = "Hier ist deine Einladung für Rohrpost. Tipp auf den Link:\n$link\nBis gleich!"
        assertEquals(link, Weblink.MUSTER.find(satz)?.value)
    }
}
