package de.m3n5ch.rohrpost.server

import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.client.statement.readRawBytes
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

// Infoseite /hilfe: Anleitung und „Was ist neu“ aus CHANGELOG.md.
class HilfeTest {
    @Test
    fun seiteIstFestStrengUndOhneSkript() = mitServer { _ ->
        val antwort = client.get("/hilfe")
        assertEquals(HttpStatusCode.OK, antwort.status)
        assertTrue(antwort.headers[HttpHeaders.ContentType]!!.startsWith("text/html"))
        assertTrue(antwort.headers["Content-Security-Policy"]!!.startsWith("default-src 'none'"))
        assertEquals("no-referrer", antwort.headers["Referrer-Policy"])
        val text = antwort.bodyAsText()
        // Die Startseite zeigt jedes Thema als Kachel, in der Reihenfolge aus seiten.txt.
        val kacheln = Regex("<a class=\"kachel f[0-2]\" href=\"/hilfe/([a-z0-9-]+)\">").findAll(text).map { it.groupValues[1] }.toList()
        assertEquals(Hilfe.themen.map { it.name }, kacheln)
        assertTrue("neu" in kacheln && "installieren" in kacheln)
        val seiten = mutableMapOf("" to text)
        for (name in kacheln) {
            val seite = client.get("/hilfe/$name")
            assertEquals(HttpStatusCode.OK, seite.status)
            assertTrue(seite.headers["Content-Security-Policy"]!!.startsWith("default-src 'none'"))
            seiten[name] = seite.bodyAsText()
        }
        for ((name, seite) in seiten) {
            assertFalse("<script" in seite, name)
            assertFalse(Regex("\\son[a-z]+=|style=|<!-- [A-Z]+ -->|<!-- titel").containsMatchIn(seite), name)
            assertTrue("<link rel=\"stylesheet\" href=\"/hilfe.css\">" in seite, name)
            // Jeder Verweis innerhalb der Anleitung führt auf eine Seite, die es gibt.
            for (ziel in Regex("href=\"/hilfe/([^\"#]*)").findAll(seite).map { it.groupValues[1] }) assertTrue(ziel in kacheln, "$name: $ziel")
        }
        assertTrue("Was ist neu" in seiten.getValue("neu"))
        assertTrue("class=\"fassung\"" in seiten.getValue("neu"))
        assertTrue("Alle Themen" in seiten.getValue("anrufen") && "Weiter: " in seiten.getValue("anrufen"))
        // Nach außen zeigen nur die beiden Wege zu Play und der Quelltext, alles andere bleibt auf dem eigenen Server.
        assertEquals(
            setOf("https://play.google.com/apps/internaltest/4701084905286537765", "https://play.google.com/store/apps/details?id=de.m3n5ch.rohrpost", "https://github.com/The-Wild-World-Organization/rohrpost-app"),
            seiten.values.flatMap { s -> Regex("https?://[^\"<\\s]+").findAll(s).map { it.value } }.toSet(),
        )
        assertEquals(HttpStatusCode.NotFound, client.get("/hilfe/x").status)
        assertEquals(HttpStatusCode.NotFound, client.get("/hilfe/rahmen").status)
        // Stil und Schrift kommen vom eigenen Server, die CSP lässt nur diese zu.
        assertTrue("<link rel=\"stylesheet\" href=\"/hilfe.css\">" in text)
        assertTrue("font-src 'self'" in antwort.headers["Content-Security-Policy"]!!)
        val stil = client.get("/hilfe.css")
        assertEquals(HttpStatusCode.OK, stil.status)
        assertTrue(stil.headers[HttpHeaders.ContentType]!!.startsWith("text/css"))
        val css = stil.bodyAsText()
        assertTrue("url(\"/nunito.ttf\")" in css)
        assertFalse(Regex("https?://|@import").containsMatchIn(css))
        val schrift = client.get("/nunito.ttf")
        assertEquals(HttpStatusCode.OK, schrift.status)
        assertEquals("font/ttf", schrift.headers[HttpHeaders.ContentType])
        assertEquals("nosniff", schrift.headers["X-Content-Type-Options"])
        assertEquals("public, max-age=86400", schrift.headers[HttpHeaders.CacheControl])
        assertTrue(schrift.readRawBytes().size > 100_000)
    }

    @Test
    fun neuigkeitenBeginnenMitDerVersionDesBaus() {
        val seite = Hilfe.seiten.values.single { "class=\"fassung\"" in it }
        val neueste = Baustand.VERSION.substringBeforeLast('.')
        assertTrue("<section class=\"fassung\" id=\"v${neueste.replace('.', '-')}\">" in seite)
        // Die erste Fassung auf der Seite ist die gebaute.
        val erste = Regex("id=\"v([0-9]+)-([0-9]+)\"").find(seite)!!.destructured.let { (a, b) -> "$a.$b" }
        assertEquals(neueste, erste)
    }

    @Test
    fun themenseiteHatFesteForm() {
        val svg = "<svg class=\"zeichen\" viewBox=\"0 0 24 24\" aria-hidden=\"true\" focusable=\"false\"><path d=\"M1 1\"/></svg>"
        val thema = Hilfe.thema("anrufen", "<!-- titel: Anrufen und Video -->\n$svg\n<p>Text</p>\n")
        assertEquals("Anrufen und Video", thema.titel)
        assertEquals("<p>Text</p>", thema.inhalt)
        assertFailsWith<IllegalArgumentException> { Hilfe.thema("x", "<p>ohne Kopf</p>") }
        assertFailsWith<IllegalArgumentException> { Hilfe.thema("x", "<!-- titel: <b>fett</b> -->\n$svg\n<p>Text</p>") }
        assertFailsWith<IllegalArgumentException> { Hilfe.thema("x", "<!-- titel: Ohne Symbol -->\n<p>Text</p>\n<p>mehr</p>") }
        val boese = svg.replace("</svg>", "</svg><img src=x onerror=y></svg>")
        assertFailsWith<IllegalArgumentException> { Hilfe.thema("x", "<!-- titel: Böse -->\n$boese\n<p>Text</p>") }
        assertFailsWith<IllegalArgumentException> { Hilfe.thema("x", "<!-- titel: Leer -->\n$svg\n\n") }
    }

    @Test
    fun liestDieFesteForm() {
        val text = """
            # Titel
            Für Entwickler, bleibt weg.

            ## 1.10 · 9. Dezember 2026

            Ein Satz
            über zwei Zeilen.

            ### Neu

            - Erster Punkt
              geht weiter.
            - <b>Zweiter</b> & "dritter"

            ## 1.9 · 8. Dezember 2026

            - Nur ein Punkt
        """.trimIndent()
        val f = Hilfe.fassungen(text)
        assertEquals(listOf("1.10", "1.9"), f.map { it.version })
        assertEquals("9. Dezember 2026", f[0].datum)
        assertFalse("Entwickler" in f[0].html)
        assertTrue("<p>Ein Satz über zwei Zeilen.</p>" in f[0].html)
        assertTrue("<h3>Neu</h3>\n<ul>\n<li>Erster Punkt geht weiter.</li>\n<li>&lt;b&gt;Zweiter&lt;/b&gt; &amp; &quot;dritter&quot;</li>\n</ul>" in f[0].html, f[0].html)
        assertTrue("<ul>\n<li>Nur ein Punkt</li>\n</ul>" in f[1].html)
    }

    @Test
    fun falscheFormBrichtAb() {
        assertFailsWith<IllegalArgumentException> { Hilfe.fassungen("# Nur ein Titel") }
        assertFailsWith<IllegalArgumentException> { Hilfe.fassungen("## 1.0 ohne Datum") }
        assertFailsWith<IllegalArgumentException> { Hilfe.fassungen("## 1.0 · heute\n#### zu tief") }
        // Verschachtelt oder eingerückt nach einer Leerzeile geht nicht.
        assertFailsWith<IllegalArgumentException> { Hilfe.fassungen("## 1.0 · heute\n- Punkt\n  - darunter") }
        assertFailsWith<IllegalArgumentException> { Hilfe.fassungen("## 1.0 · heute\n- Punkt\n\n  weiter") }
        // Aufsteigend oder doppelt geht nicht.
        assertFailsWith<IllegalArgumentException> { Hilfe.fassungen("## 0.1 · a\n\n## 0.2 · b") }
        assertFailsWith<IllegalArgumentException> { Hilfe.fassungen("## 0.2 · a\n\n## 0.2 · b") }
    }
}
