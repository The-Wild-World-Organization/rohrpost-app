package de.m3n5ch.rohrpost.play

import java.net.http.HttpRequest
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.security.KeyPairGenerator
import java.time.Instant
import java.util.Base64
import java.util.concurrent.Flow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Der Store-Eintrag aus dem Repo, nur mit synthetischen Schlüsseln und ohne Netz. */
class PlayEintragTest {
    private val paar = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()

    private fun konto(): PlayHochladen.Dienstkonto {
        val pem = Base64.getEncoder().encodeToString(paar.private.encoded)
        return PlayHochladen.dienstkontoLesen(
            """{"type":"service_account","private_key":"$pem","client_email":"eintrag@beispiel-1.iam.gserviceaccount.com"}""",
        )
    }

    /** PNG-Kopf mit Breite und Höhe, der Rest ist egal, denn Play prüft das Bild selbst. */
    private fun png(breite: Int, hoehe: Int): ByteArray {
        val b = ByteBuffer.allocate(33)
        b.put(byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 0x0d, 0x0a, 0x1a, 0x0a))
        b.putInt(13).put("IHDR".toByteArray()).putInt(breite).putInt(hoehe)
        return b.array()
    }

    private fun ordner(
        titel: String = "Rohrpost",
        icon: ByteArray? = png(512, 512),
        screenshots: Int = 2,
    ): Path {
        val wurzel = Files.createTempDirectory("eintrag")
        val de = Files.createDirectories(wurzel.resolve("de-DE"))
        Files.writeString(de.resolve("titel.txt"), "$titel\n")
        Files.writeString(de.resolve("kurz.txt"), "Kurz und \"gut\".")
        Files.writeString(de.resolve("beschreibung.txt"), "Zeile 1\r\nZeile 2\t€\n")
        if (icon != null) Files.write(Files.createDirectories(de.resolve("bilder/icon")).resolve("icon.png"), icon)
        val bilder = Files.createDirectories(de.resolve("bilder/phoneScreenshots"))
        for (i in 1..screenshots) Files.write(bilder.resolve("$i.png"), png(1080, 2160))
        return wurzel
    }

    @Test
    fun ordnerLesen() {
        val sprachen = PlayEintrag.lesen(ordner())
        assertEquals(1, sprachen.size)
        val s = sprachen[0]
        assertEquals("de-DE", s.kennung())
        assertEquals("Rohrpost", s.titel())
        assertEquals("Zeile 1\nZeile 2\t€", s.beschreibung())
        assertEquals(listOf("icon", "phoneScreenshots"), s.bilder().keys.toList())
        assertEquals(listOf("1.png", "2.png"), s.bilder().getValue("phoneScreenshots").map { it.fileName.toString() })
        assertEquals(
            """{"language":"de-DE","title":"Rohrpost","shortDescription":"Kurz und \"gut\".","fullDescription":"Zeile 1\nZeile 2\t€"}""",
            PlayEintrag.eintragKoerper(s),
        )
        assertEquals("\"a\\u0001b\\\\\"", PlayEintrag.json("a\u0001b\\"))
    }

    @Test
    fun eintragImRepoPasst() {
        val sprachen = PlayEintrag.lesen(Paths.get("..", "play", "rohrpost"))
        val de = sprachen.single { it.kennung() == "de-DE" }
        assertEquals("Rohrpost", de.titel())
        assertEquals(setOf("icon", "featureGraphic", "phoneScreenshots"), de.bilder().keys)
        assertTrue(de.bilder().getValue("phoneScreenshots").size in 2..8)
    }

    @Test
    fun falscheInhalteAbgelehnt() {
        assertFailsWith<PlayHochladen.Fehler> { PlayEintrag.lesen(ordner(titel = "x".repeat(31))) }
        assertFailsWith<PlayHochladen.Fehler> { PlayEintrag.lesen(ordner(icon = png(512, 500))) }
        assertFailsWith<PlayHochladen.Fehler> { PlayEintrag.lesen(ordner(icon = "kein Bild, nur Text".toByteArray())) }
        assertFailsWith<PlayHochladen.Fehler> { PlayEintrag.lesen(ordner(screenshots = 9)) }
        assertFailsWith<PlayHochladen.Fehler> { PlayEintrag.lesen(ordner(screenshots = 1)) }
        val tippfehler = ordner()
        Files.writeString(tippfehler.resolve("de-DE/kurztext.txt"), "x")
        assertFailsWith<PlayHochladen.Fehler> { PlayEintrag.lesen(tippfehler) }
        val fremdeArt = ordner()
        Files.createDirectories(fremdeArt.resolve("de-DE/bilder/wallpaper"))
        assertFailsWith<PlayHochladen.Fehler> { PlayEintrag.lesen(fremdeArt) }
        val ohneKurz = ordner()
        Files.delete(ohneKurz.resolve("de-DE/kurz.txt"))
        assertFailsWith<PlayHochladen.Fehler> { PlayEintrag.lesen(ohneKurz) }
        val kaputt = ordner()
        Files.write(kaputt.resolve("de-DE/kurz.txt"), byteArrayOf(0xc3.toByte(), 0x28))
        assertFailsWith<PlayHochladen.Fehler> { PlayEintrag.lesen(kaputt) }
        val falscheSprache = ordner()
        Files.move(falscheSprache.resolve("de-DE"), falscheSprache.resolve("deutsch"))
        assertFailsWith<PlayHochladen.Fehler> { PlayEintrag.lesen(falscheSprache) }
    }

    /** Liest den Körper einer Anfrage, damit der Test sieht, was hinausginge. */
    private fun koerper(a: HttpRequest): String {
        val p = a.bodyPublisher().orElse(null) ?: return ""
        val teile = mutableListOf<ByteBuffer>()
        p.subscribe(object : Flow.Subscriber<ByteBuffer> {
            override fun onSubscribe(s: Flow.Subscription) = s.request(Long.MAX_VALUE)
            override fun onNext(item: ByteBuffer) {
                teile += item
            }
            override fun onError(throwable: Throwable) = Unit
            override fun onComplete() = Unit
        })
        return teile.joinToString("") { Charsets.UTF_8.decode(it).toString() }
    }

    @Test
    fun ablauf() {
        val anfragen = mutableListOf<String>()
        var texte = ""
        val netz = PlayHochladen.Netz { a ->
            anfragen += "${a.method()} ${a.uri()}"
            if (a.uri().path.endsWith("/listings/de-DE") && a.method() == "PATCH") texte = koerper(a)
            when {
                a.uri().host == "oauth2.googleapis.com" -> PlayHochladen.Antwort(200, """{"access_token":"zugang-1"}""")
                a.uri().path.endsWith("/edits") -> PlayHochladen.Antwort(200, """{"id":"e-1"}""")
                else -> PlayHochladen.Antwort(200, "{}")
            }
        }
        val bilder = PlayEintrag.hochladen(netz, konto(), "de.m3n5ch.rohrpost", PlayEintrag.lesen(ordner()), Instant.now())
        assertEquals(3, bilder)
        val e = "https://androidpublisher.googleapis.com/androidpublisher/v3/applications/de.m3n5ch.rohrpost/edits"
        val u = "https://androidpublisher.googleapis.com/upload/androidpublisher/v3/applications/de.m3n5ch.rohrpost/edits"
        assertEquals(
            listOf(
                "POST https://oauth2.googleapis.com/token",
                "POST $e",
                "PATCH $e/e-1/listings/de-DE",
                "DELETE $e/e-1/listings/de-DE/icon",
                "POST $u/e-1/listings/de-DE/icon?uploadType=media",
                "DELETE $e/e-1/listings/de-DE/phoneScreenshots",
                "POST $u/e-1/listings/de-DE/phoneScreenshots?uploadType=media",
                "POST $u/e-1/listings/de-DE/phoneScreenshots?uploadType=media",
                "POST $e/e-1:commit",
            ),
            anfragen,
        )
        assertTrue(texte.contains(""""title":"Rohrpost""""))
    }

    @Test
    fun fehlerVerwirftDieBearbeitung() {
        val anfragen = mutableListOf<String>()
        val netz = PlayHochladen.Netz { a ->
            anfragen += "${a.method()} ${a.uri()}"
            when {
                a.uri().host == "oauth2.googleapis.com" -> PlayHochladen.Antwort(200, """{"access_token":"zugang-1"}""")
                a.uri().path.endsWith("/edits") -> PlayHochladen.Antwort(200, """{"id":"e-1"}""")
                a.uri().path.endsWith("/icon") && a.method() == "POST" -> PlayHochladen.Antwort(403, "{}")
                else -> PlayHochladen.Antwort(200, "{}")
            }
        }
        val fehler = assertFailsWith<PlayHochladen.Fehler> {
            PlayEintrag.hochladen(netz, konto(), "de.m3n5ch.rohrpost", PlayEintrag.lesen(ordner()), Instant.now())
        }
        assertEquals("de-DE/icon: Bild hochladen: HTTP 403.", fehler.message)
        assertEquals(
            "DELETE https://androidpublisher.googleapis.com/androidpublisher/v3/applications/de.m3n5ch.rohrpost/edits/e-1",
            anfragen.last(),
        )
        assertFalse(anfragen.any { it.contains(":commit") })
    }
}
