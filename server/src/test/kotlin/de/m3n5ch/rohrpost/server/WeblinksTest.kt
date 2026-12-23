package de.m3n5ch.rohrpost.server

import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

// Paket „Einladung als Link“: feste Seite für https://<server>/einladung#… und /kontakt#…, dazu assetlinks.json
// für den App Link. Erfundener Fingerabdruck.
class WeblinksTest {
    private val fingerabdruck = (0 until 32).joinToString(":") { "%02X".format(it * 7 % 256) }

    @Test
    fun seiteFuerEinladungUndKontaktIstFestUndStreng() = mitServer { _ ->
        for (weg in listOf("/einladung", "/kontakt")) {
            val antwort = client.get(weg)
            assertEquals(HttpStatusCode.OK, antwort.status)
            assertTrue(antwort.headers[HttpHeaders.ContentType]!!.startsWith("text/html"))
            val csp = antwort.headers["Content-Security-Policy"]!!
            assertTrue(csp.startsWith("default-src 'none'; script-src 'self'"), csp)
            assertFalse("unsafe" in csp)
            assertEquals("no-referrer", antwort.headers["Referrer-Policy"])
            val text = antwort.bodyAsText()
            assertTrue("In Rohrpost öffnen" in text)
            assertTrue("<script src=\"/link.js\"></script>" in text)
            // Keine Inhalte von fremden Servern, nur der Weg zu Play als Link.
            assertEquals(listOf("https://play.google.com/store/apps/details?id=de.m3n5ch.rohrpost"), Regex("https://[^\"]+").findAll(text).map { it.value }.toList())
        }
        val skript = client.get("/link.js")
        assertEquals(HttpStatusCode.OK, skript.status)
        assertTrue(skript.headers[HttpHeaders.ContentType]!!.startsWith("text/javascript"))
        val js = skript.bodyAsText()
        assertTrue("package=de.m3n5ch.rohrpost" in js)
        // Das Skript schickt nichts irgendwohin.
        for (verboten in listOf("fetch", "XMLHttpRequest", "sendBeacon", "innerHTML", "eval")) assertFalse(verboten in js, verboten)
        assertEquals(HttpStatusCode.OK, client.get("/link.css").status)
        // Die Wurzel leitet auf die Infoseite weiter, andere Wege bleiben 404.
        val wurzel = createClient { followRedirects = false }.get("/")
        assertEquals(HttpStatusCode.Found, wurzel.status)
        assertEquals("/hilfe", wurzel.headers[HttpHeaders.Location])
        assertEquals("public, max-age=0", wurzel.headers[HttpHeaders.CacheControl])
        assertEquals(HttpStatusCode.OK, client.get("/").status)
        assertEquals(HttpStatusCode.NotFound, client.get("/einladung/x").status)
    }

    @Test
    fun ohneFingerabdruckKeinAssetlinks() = mitServer { _ ->
        assertEquals(HttpStatusCode.NotFound, client.get("/.well-known/assetlinks.json").status)
    }

    @Test
    fun assetlinksNenntPaketUndFingerabdruck() = testApplication {
        application { routing { weblinks(listOf(fingerabdruck)) } }
        val antwort = client.get("/.well-known/assetlinks.json")
        assertEquals(HttpStatusCode.OK, antwort.status)
        assertTrue(antwort.headers[HttpHeaders.ContentType]!!.startsWith("application/json"))
        assertEquals(
            "[{\"relation\":[\"delegate_permission/common.handle_all_urls\"],\"target\":{\"namespace\":\"android_app\"," +
                "\"package_name\":\"de.m3n5ch.rohrpost\",\"sha256_cert_fingerprints\":[\"$fingerabdruck\"]}}]",
            antwort.bodyAsText(),
        )
    }

    @Test
    fun falscherFingerabdruckStartetNicht() {
        assertFailsWith<IllegalArgumentException> { Weblinks.assetlinks(listOf(fingerabdruck.lowercase())) }
        assertFailsWith<IllegalArgumentException> { Weblinks.assetlinks(listOf("AB:CD")) }
        assertFailsWith<IllegalArgumentException> { Weblinks.assetlinks(listOf("$fingerabdruck\"")) }
    }

    @Test
    fun festeFingerabdrueckeSindGueltig() {
        Weblinks.assetlinks(Weblinks.FINGERABDRUECKE)
    }
}
