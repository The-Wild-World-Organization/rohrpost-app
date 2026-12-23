package de.m3n5ch.rohrpost

import de.m3n5ch.rohrpost.kern.Kontaktcode
import de.m3n5ch.rohrpost.kern.Weblink
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

// Wie die App einen Kontaktlink in geteiltem oder kopiertem Text findet (seit M8c). Erfundene Schlüssel.
class KontaktlinkTest {
    private val code = Kontaktcode(
        "https://rohrpost.example",
        "00000000-0000-4000-8000-000000000002",
        "Anna",
        ByteArray(33) { if (it == 0) 5 else it.toByte() },
        ByteArray(32) { it.toByte() },
    ).zuText()

    @Test
    fun findetLinkImSatz() {
        val text = "So findest du mich in Rohrpost. Tipp auf den Link:\n$code\nBis bald"
        assertEquals(code, kontaktlinkFinden(text))
        assertEquals("Anna", Kontaktcode.lesen(kontaktlinkFinden(text)!!).name)
    }

    @Test
    fun findetLinkAllein() {
        assertEquals(code, kontaktlinkFinden("  $code  "))
    }

    @Test
    fun ohneLinkNichts() {
        assertNull(kontaktlinkFinden("Hallo, wie geht es dir?"))
        assertNull(kontaktlinkFinden("rohrpost: "))
    }

    @Test
    fun sehrLangeTexteWerdenNurVorneDurchsucht() {
        assertNull(kontaktlinkFinden("x".repeat(5000) + code))
    }

    @Test
    fun findetAntippbarenLink() {
        // Seit dem Paket „Einladung als Link“: https://<server>/kontakt#… statt rohrpost:…
        val link = Weblink.kontakt(Kontaktcode.lesen(code))
        assertEquals("https://rohrpost.example/kontakt#" + code.removePrefix("rohrpost:"), link)
        val text = "So findest du mich in Rohrpost. Tipp auf diesen Link:\n$link"
        assertEquals(link, kontaktlinkFinden(text))
        assertEquals("Anna", Weblink.kontaktLesen(kontaktlinkFinden(text)!!).name)
    }

    @Test
    fun andereWebadressenZaehlenNicht() {
        assertNull(kontaktlinkFinden("Schau mal https://rohrpost.example/hallo#abc"))
        assertEquals(listOf(code), linksFinden("https://example.org/x $code").toList())
    }
}
