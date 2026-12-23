package de.m3n5ch.rohrpost.desktop.link

import java.net.InetAddress
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

// Link-Vorschau: was aus dem Kopf einer Seite übernommen wird und wohin das Handy überhaupt fragen darf. Nur erfundene Adressen, kein Netz.
class LinkvorschauTest {
    private fun lesen(html: String) = Seitenkopfleser.lesen(html, "https://beispiel.example/artikel/1")

    @Test
    fun nimmtOpenGraphVorTitelTag() {
        val k = lesen("""<html><head><title>Alt</title><meta property="og:title" content="Neu &amp; schön">
            <meta property='og:description' content="Eine&#32;Zeile &#x1F600;"><meta property="og:image" content="/bild.jpg"></head>""")
        assertEquals("Neu & schön", k.titel)
        assertEquals("Eine Zeile \uD83D\uDE00", k.beschreibung)
        assertEquals("https://beispiel.example/bild.jpg", k.bild)
    }

    @Test
    fun faelltAufTitelUndBeschreibungZurueck() {
        val k = lesen("<title>\n Nur Titel \n</title><meta name=\"description\" content=\"Kurz\">")
        assertEquals("Nur Titel", k.titel)
        assertEquals("Kurz", k.beschreibung)
        assertNull(k.bild)
    }

    @Test
    fun bildNurMitHttps() {
        assertNull(lesen("""<meta property="og:image" content="http://beispiel.example/a.jpg">""").bild)
        assertNull(lesen("""<meta property="og:image" content="data:image/png;base64,AAAA">""").bild)
        assertEquals("https://cdn.example/a.jpg", lesen("""<meta property="og:image" content="https://cdn.example/a.jpg">""").bild)
    }

    @Test
    fun kuerztUndEntferntSteuerzeichen() {
        val k = lesen("""<meta property="og:title" content="${"ä".repeat(400)}"><meta property="og:description" content="a&#10;b">""")
        assertTrue(k.titel.encodeToByteArray().size <= 256 && k.titel.endsWith("…"))
        assertEquals("a b", k.beschreibung)
    }

    @Test
    fun nurOeffentlicheHttpsZiele() {
        assertTrue(Linkziel.adresseErlaubt("https://beispiel.example/a?b=c"))
        for (schlecht in listOf(
            "http://beispiel.example/", "https://localhost/", "https://drucker/", "https://nas.local/", "https://a.example:8443/",
            "https://nutzer:geheim@a.example/", "ftp://a.example/", "https://192.168.0.1:444/", "https://192.168.0.1/", "https://93.184.216.34/", "https://[::1]/", "nichts",
        )) assertFalse(Linkziel.adresseErlaubt(schlecht), schlecht)
    }

    @Test
    fun keineLokalenAdressen() {
        for (lokal in listOf("127.0.0.1", "10.1.2.3", "172.16.0.9", "192.168.178.1", "169.254.1.1", "100.64.0.1", "0.0.0.0", "224.0.0.1", "::1", "fe80::1", "fd12:3456::1", "::ffff:192.168.1.1")) {
            assertFalse(Linkziel.oeffentlich(InetAddress.getByName(lokal)), lokal)
        }
        for (aussen in listOf("93.184.216.34", "8.8.8.8", "2606:2800:220:1:248:1893:25c8:1946")) {
            assertTrue(Linkziel.oeffentlich(InetAddress.getByName(aussen)), aussen)
        }
    }
}
