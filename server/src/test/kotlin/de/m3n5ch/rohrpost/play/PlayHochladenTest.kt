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
                a.uri().path.endsWith("/bundles") -> PlayHochladen.Antwort(403, """{"error":{"code":403,"message":"APK specifies a version code that has already been used.","status":"PERMISSION_DENIED"}}""")
                else -> PlayHochladen.Antwort(204, "")
            }
        }
        val konto = PlayHochladen.dienstkontoLesen(json())
        val fehler = assertFailsWith<PlayHochladen.Fehler> {
            PlayHochladen.hochladen(netz, konto, "de.m3n5ch.rohrpost", bundle(), "internal", "completed", Instant.now())
        }
        assertEquals("Bundle hochladen: HTTP 403. Google: APK specifies a version code that has already been used.", fehler.message)
        assertEquals("DELETE https://androidpublisher.googleapis.com/androidpublisher/v3/applications/de.m3n5ch.rohrpost/edits/b-7", netz.anfragen.last())
        assertFalse(netz.anfragen.any { it.contains(":commit") })
    }

    @Test
    fun begruendungOhneZugangsdaten() {
        val jwt = "eyJhbGciOiJSUzI1NiJ9.eyJpc3MiOiJ4In0.c2lnbmF0dXItc2lnbmF0dXItc2lnbmF0dXI"
        // Mail und lange Zeichenketten fallen weg, Zeilenumbrüche (sonst Workflow-Befehle im Log) werden Leerzeichen.
        assertEquals(
            " Google: Konto … darf nicht. ::error:: … Siehe https://support.google.com/googleplay/answer/1",
            PlayHochladen.begruendung(
                """{"error":{"message":"Konto test@projekt.iam.gserviceaccount.com darf nicht.\n::error:: $jwt\r\nSiehe https://support.google.com/googleplay/answer/1"}}""",
            ),
        )
        // Die Anmeldung antwortet in anderer Form.
        assertEquals(" Google: Invalid JWT Signature.", PlayHochladen.begruendung("""{"error":"invalid_grant","error_description":"Invalid JWT Signature."}"""))
        assertEquals(" Google: " + "a ".repeat(200).take(PlayHochladen.GRUND_LAENGE), PlayHochladen.begruendung("""{"message":"${"a ".repeat(400)}"}"""))
        assertEquals("", PlayHochladen.begruendung("<html>Forbidden</html>"))
        assertEquals("", PlayHochladen.begruendung(""))
    }

    @Test
    fun begruendungSchwaerztAuchSperrigeFaelle() {
        fun grund(text: String) = PlayHochladen.begruendung("""{"message":"$text"}""")
        // Base64 mit Schrägstrich (Zeile eines Schlüssels) und Mailadresse mit %40.
        assertEquals(" Google: Wert … ungültig", grund("Wert " + "aB3/dE6+".repeat(8) + " ungültig"))
        assertEquals(" Google: Konto … fehlt", grund("Konto test%40projekt.iam.gserviceaccount.com fehlt"))
        // Ab einem PEM-Kopf bleibt nichts stehen.
        assertEquals(" Google: Schlüssel …", grund("Schlüssel -----BEGIN PRIVATE KEY-----\\nabc/def\\n-----END PRIVATE KEY-----"))
        assertEquals(" Google: private_key_wert_von_dienstkonto_xx=…", grund("private_key_wert_von_dienstkonto_xx=-----BEGIN PRIVATE KEY-----\\nabc/def"))
        // Sehr lange Eingaben werden vor dem Schwärzen begrenzt, sonst läuft das Muster viele Sekunden.
        val start = System.nanoTime()
        grund("a/".repeat(50_000))
        assertTrue(System.nanoTime() - start < 5_000_000_000)
        // Erst schwärzen, dann kürzen: auch ein Token über der Längengrenze kommt nicht angeschnitten durch.
        assertEquals(" Google: " + "a ".repeat(140) + "…", grund("a ".repeat(140) + "ya29." + "a0Ab_cD-".repeat(10)))
        // Lange Adressen ohne Ziffern und Großbuchstaben sind keine Schlüssel.
        val adresse = "https://support.google.com/googleplay/android/developer/answer/about/releases"
        assertEquals(" Google: $adresse", grund(adresse))
        // Eine Mailadresse mit sehr vielen Punkten darf den Stapel nicht sprengen.
        assertEquals(" Google: …", grund("x@" + "a.".repeat(20_000)))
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
