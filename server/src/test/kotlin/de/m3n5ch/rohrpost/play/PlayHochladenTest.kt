package de.m3n5ch.rohrpost.play

import java.net.http.HttpRequest
import java.nio.file.Files
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.interfaces.RSAPublicKey
import java.time.Instant
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Das Werkzeug für den Play-Testkanal, nur mit synthetischen Schlüsseln und ohne Netz. */
class PlayHochladenTest {
    private val paar = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
    private val mail = "hochladen@beispiel-123.iam.gserviceaccount.com"

    private fun json(mail: String = this.mail, tokenAdresse: String = PlayHochladen.TOKEN_ADRESSE): String {
        val pem = "-----BEGIN PRIVATE KEY-----\n" +
            Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(paar.private.encoded) +
            "\n-----END PRIVATE KEY-----\n"
        val escaped = pem.replace("\n", "\\n")
        return """{"type":"service_account","project_id":"beispiel-123","private_key":"$escaped",""" +
            """"client_email":"$mail","token_uri":"$tokenAdresse"}"""
    }

    @Test
    fun dienstkontoUndJwt() {
        val konto = PlayHochladen.dienstkontoLesen(json())
        assertEquals(mail, konto.mail())
        assertEquals("Dienstkonto", konto.toString())
        val jwt = PlayHochladen.jwt(konto, Instant.ofEpochSecond(1_800_000_000))
        val teile = jwt.split(".")
        assertEquals(3, teile.size)
        val d = Base64.getUrlDecoder()
        assertEquals("""{"alg":"RS256","typ":"JWT"}""", String(d.decode(teile[0])))
        val inhalt = String(d.decode(teile[1]))
        assertTrue(inhalt.contains(""""iss":"$mail""""))
        assertTrue(inhalt.contains(""""aud":"https://oauth2.googleapis.com/token""""))
        assertTrue(inhalt.contains(""""scope":"https://www.googleapis.com/auth/androidpublisher""""))
        assertTrue(inhalt.contains(""""iat":1800000000,"exp":1800003600"""))
        val pruefen = Signature.getInstance("SHA256withRSA")
        pruefen.initVerify(paar.public as RSAPublicKey)
        pruefen.update("${teile[0]}.${teile[1]}".toByteArray())
        assertTrue(pruefen.verify(d.decode(teile[2])))
    }

    @Test
    fun fremdeSchluesselAbgelehnt() {
        assertFailsWith<PlayHochladen.Fehler> { PlayHochladen.dienstkontoLesen(json(tokenAdresse = "https://boese.example/token")) }
        assertFailsWith<PlayHochladen.Fehler> { PlayHochladen.dienstkontoLesen(json(mail = "jemand@example.com")) }
        assertFailsWith<PlayHochladen.Fehler> { PlayHochladen.dienstkontoLesen(json().replace("service_account", "authorized_user")) }
    }

    @Test
    fun jsonFelder() {
        assertEquals("a\"b\\c\nd€", PlayHochladen.textfeld("""{"x": "a\"b\\c\nd€"}""", "x"))
        assertNull(PlayHochladen.textfeld("""{"y":"1"}""", "x"))
        assertEquals(412L, PlayHochladen.zahlfeld("""{"versionCode": 412, "sha256":"ab"}""", "versionCode"))
        assertEquals(412L, PlayHochladen.zahlfeld("""{"versionCode":"412"}""", "versionCode"))
        assertEquals(
            """{"track":"internal","releases":[{"versionCodes":["412"],"status":"completed"}]}""",
            PlayHochladen.spurKoerper("internal", 412, "completed"),
        )
    }

    /** Merkt sich Methode und Adresse jeder Anfrage und antwortet nach Plan. */
    private class Aufzeichnung(val antwort: (HttpRequest) -> PlayHochladen.Antwort) : PlayHochladen.Netz {
        val anfragen = mutableListOf<String>()
        override fun senden(anfrage: HttpRequest): PlayHochladen.Antwort {
            anfragen += "${anfrage.method()} ${anfrage.uri()}"
            if (anfrage.uri().host == "androidpublisher.googleapis.com") {
                assertEquals("Bearer zugang-1", anfrage.headers().firstValue("Authorization").orElse(""))
            }
            return antwort(anfrage)
        }
    }

    private fun bundle() = Files.createTempFile("rohrpost", ".aab").also { Files.write(it, byteArrayOf(1, 2, 3)) }.also { it.toFile().deleteOnExit() }

    @Test
    fun ablauf() {
        val netz = Aufzeichnung { a ->
            when {
                a.uri().host == "oauth2.googleapis.com" -> PlayHochladen.Antwort(200, """{"access_token":"zugang-1","expires_in":3599}""")
                a.uri().path.endsWith("/edits") -> PlayHochladen.Antwort(200, """{"id":"b-7","expiryTimeSeconds":"1"}""")
                a.uri().path.endsWith("/bundles") -> PlayHochladen.Antwort(200, """{"versionCode":412,"sha256":"x"}""")
                else -> PlayHochladen.Antwort(200, "{}")
            }
        }
        val konto = PlayHochladen.dienstkontoLesen(json())
        val code = PlayHochladen.hochladen(netz, konto, "de.m3n5ch.rohrpost", bundle(), "internal", "completed", Instant.now())
        assertEquals(412, code)
        val a = "https://androidpublisher.googleapis.com/androidpublisher/v3/applications/de.m3n5ch.rohrpost/edits"
        assertEquals(
            listOf(
                "POST https://oauth2.googleapis.com/token",
                "POST $a",
                "POST https://androidpublisher.googleapis.com/upload/androidpublisher/v3/applications/de.m3n5ch.rohrpost/edits/b-7/bundles?uploadType=media",
                "PUT $a/b-7/tracks/internal",
                "POST $a/b-7:commit",
            ),
            netz.anfragen,
        )
    }

    @Test
    fun fehlerVerwirftDieBearbeitung() {
        val netz = Aufzeichnung { a ->
            when {
                a.uri().host == "oauth2.googleapis.com" -> PlayHochladen.Antwort(200, """{"access_token":"zugang-1"}""")
                a.uri().path.endsWith("/edits") -> PlayHochladen.Antwort(200, """{"id":"b-7"}""")
                a.uri().path.endsWith("/bundles") -> PlayHochladen.Antwort(403, """{"error":{"message":"geheim?"}}""")
                else -> PlayHochladen.Antwort(204, "")
            }
        }
        val konto = PlayHochladen.dienstkontoLesen(json())
        val fehler = assertFailsWith<PlayHochladen.Fehler> {
            PlayHochladen.hochladen(netz, konto, "de.m3n5ch.rohrpost", bundle(), "internal", "completed", Instant.now())
        }
        assertEquals("Bundle hochladen: HTTP 403.", fehler.message)
        assertEquals("DELETE https://androidpublisher.googleapis.com/androidpublisher/v3/applications/de.m3n5ch.rohrpost/edits/b-7", netz.anfragen.last())
        assertFalse(netz.anfragen.any { it.contains(":commit") })
    }

    @Test
    fun eingabenGeprueft() {
        val konto = PlayHochladen.dienstkontoLesen(json())
        val netz = Aufzeichnung { error("kein Netz erwartet") }
        assertFailsWith<PlayHochladen.Fehler> { PlayHochladen.hochladen(netz, konto, "de/../x", bundle(), "internal", "completed", Instant.now()) }
        assertFailsWith<PlayHochladen.Fehler> { PlayHochladen.hochladen(netz, konto, "de.m3n5ch.rohrpost", bundle(), "production", "completed", Instant.now()) }
        assertFailsWith<PlayHochladen.Fehler> { PlayHochladen.hochladen(netz, konto, "de.m3n5ch.rohrpost", bundle(), "internal", "inProgress", Instant.now()) }
        assertTrue(netz.anfragen.isEmpty())
    }
}
