package de.m3n5ch.rohrpost.play

import java.security.KeyPairGenerator
import java.time.Instant
import java.util.Base64
import java.util.HexFormat
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Der Fingerabdruck der App-Signatur, nur mit synthetischen Schlüsseln und ohne Netz. */
class PlayFingerabdruckTest {
    private val paar = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
    private val bytes = ByteArray(32) { (it * 7 + 1).toByte() }
    private val erwartet = HexFormat.ofDelimiter(":").withUpperCase().formatHex(bytes)

    private fun konto(): PlayHochladen.Dienstkonto {
        val pem = Base64.getEncoder().encodeToString(paar.private.encoded)
        return PlayHochladen.dienstkontoLesen(
            """{"type":"service_account","private_key":"$pem","client_email":"abdruck@beispiel-1.iam.gserviceaccount.com"}""",
        )
    }

    @Test
    fun schreibweisen() {
        assertEquals(erwartet, PlayFingerabdruck.normal(HexFormat.of().formatHex(bytes)))
        assertEquals(erwartet, PlayFingerabdruck.normal(erwartet.lowercase()))
        assertEquals(erwartet, PlayFingerabdruck.normal(Base64.getEncoder().encodeToString(bytes)))
        assertEquals(erwartet, PlayFingerabdruck.normal(Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)))
        assertFailsWith<PlayHochladen.Fehler> { PlayFingerabdruck.normal("abc") }
        assertFailsWith<PlayHochladen.Fehler> { PlayFingerabdruck.normal(Base64.getEncoder().encodeToString(ByteArray(20))) }
    }

    @Test
    fun ablaufOhneVersionCode() {
        val anfragen = mutableListOf<String>()
        val hex = HexFormat.of().formatHex(bytes)
        val netz = PlayHochladen.Netz { a ->
            anfragen += "${a.method()} ${a.uri()}"
            when {
                a.uri().host == "oauth2.googleapis.com" -> PlayHochladen.Antwort(200, """{"access_token":"zugang-1"}""")
                a.uri().path.endsWith("/edits") -> PlayHochladen.Antwort(200, """{"id":"e-2"}""")
                a.uri().path.endsWith("/tracks") -> PlayHochladen.Antwort(
                    200,
                    """{"kind":"x","tracks":[{"track":"internal","releases":[{"versionCodes":["84","91"]}]},""" +
                        """{"track":"alpha","releases":[{"versionCodes":["12"]}]}]}""",
                )
                a.uri().path.contains("/generatedApks/") -> PlayHochladen.Antwort(
                    200,
                    """{"generatedApks":[{"certificateSha256Hash":"$hex","generatedSplitApks":[]},""" +
                        """{"certificateSha256Hash":"$erwartet"}]}""",
                )
                else -> PlayHochladen.Antwort(204, "")
            }
        }
        val e = PlayFingerabdruck.fingerabdruecke(netz, konto(), "de.m3n5ch.rohrpost", null, Instant.now())
        assertEquals(91, e.versionCode())
        assertEquals(listOf(erwartet), e.fingerabdruecke())
        val a = "https://androidpublisher.googleapis.com/androidpublisher/v3/applications/de.m3n5ch.rohrpost"
        assertEquals(
            listOf(
                "POST https://oauth2.googleapis.com/token",
                "POST $a/edits",
                "GET $a/edits/e-2/tracks",
                "DELETE $a/edits/e-2",
                "GET $a/generatedApks/91",
            ),
            anfragen,
        )
    }

    @Test
    fun mitVersionCodeOhneBearbeitung() {
        val anfragen = mutableListOf<String>()
        val netz = PlayHochladen.Netz { a ->
            anfragen += "${a.method()} ${a.uri().path}"
            when {
                a.uri().host == "oauth2.googleapis.com" -> PlayHochladen.Antwort(200, """{"access_token":"zugang-1"}""")
                else -> PlayHochladen.Antwort(200, """{"generatedApks":[]}""")
            }
        }
        val fehler = assertFailsWith<PlayHochladen.Fehler> {
            PlayFingerabdruck.fingerabdruecke(netz, konto(), "de.m3n5ch.rohrpost", 84L, Instant.now())
        }
        assertEquals("Play nennt für diesen versionCode keine App-Signatur.", fehler.message)
        assertEquals(listOf("POST /token", "GET /androidpublisher/v3/applications/de.m3n5ch.rohrpost/generatedApks/84"), anfragen)
    }
}
