package de.m3n5ch.rohrpost.server

import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.call
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import io.ktor.server.request.receiveText
import io.ktor.server.response.respondText
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import kotlinx.coroutines.runBlocking
import java.net.ServerSocket
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * `GET /v1/turn` und der Abruf bei Cloudflare Realtime TURN (seit M9a). Schlüssel, Token und Zugangsdaten sind
 * erfunden, Cloudflare ist hier ein Testserver auf 127.0.0.1, der wie die Beschreibung von Cloudflare antwortet.
 */
class TurnTest {
    private val schluessel = "0123456789abcdef0123456789abcdef"
    private val token = "erfundenes-token-nur-fuer-tests-0123456789"

    // Wie die Antwort in der Beschreibung von Cloudflare (Realtime TURN, „Generate credentials“), Werte erfunden.
    private val antwortCloudflare = """
        {"iceServers":[
          {"urls":["stun:stun.cloudflare.com:3478","stun:stun.cloudflare.com:443"]},
          {"urls":["turn:turn.cloudflare.com:3478?transport=udp","turn:turn.cloudflare.com:3478?transport=tcp",
                   "turns:turn.cloudflare.com:5349?transport=tcp","turns:turn.cloudflare.com:443?transport=tcp",
                   "https://fremd.example/x"],
           "username":"benutzer-erfunden","credential":"kennwort-erfunden"}
        ]}
    """.trimIndent()

    @Test
    fun dateiMitSchluesselUndToken() {
        assertEquals("CloudflareTurn", CloudflareTurn.lesen("# TURN\nschluessel=$schluessel\ntoken=$token\n").toString())
        assertFailsWith<IllegalArgumentException> { CloudflareTurn.lesen("schluessel=$schluessel\n") }
        assertFailsWith<IllegalArgumentException> { CloudflareTurn.lesen("token=$token\n") }
        assertFailsWith<IllegalArgumentException> { CloudflareTurn.lesen("schluessel=../x/$schluessel\ntoken=$token\n") }
        assertFailsWith<IllegalArgumentException> { CloudflareTurn.lesen("schluessel=$schluessel\ntoken=$token\nanders=1\n") }
        // Die Meldung nennt nie den Inhalt der Datei.
        val fehler = assertFailsWith<IllegalArgumentException> { CloudflareTurn.lesen("schluessel=$schluessel\ntoken=kurz\n") }
        assertFalse(schluessel in fehler.message.orEmpty())
    }

    @Test
    fun nurAdressenFuerWebRtcGehenWeiter() {
        val server = CloudflareTurn.auswerten(antwortCloudflare)
        assertEquals(2, server.size)
        assertEquals(listOf("stun:stun.cloudflare.com:3478", "stun:stun.cloudflare.com:443"), server[0].urls)
        assertNull(server[0].benutzer)
        assertEquals(4, server[1].urls.size)
        assertTrue(server[1].urls.none { it.startsWith("https") })
        assertEquals("benutzer-erfunden", server[1].benutzer)
        assertEquals("kennwort-erfunden", server[1].kennwort)
        // TURN ohne Zugangsdaten nützt nichts, eine einzelne Adresse als Text geht wie bei WebRTC.
        assertEquals(emptyList(), CloudflareTurn.auswerten("""{"iceServers":[{"urls":["turn:t.example:3478"]}]}"""))
        assertEquals(listOf("stun:s.example:3478"), CloudflareTurn.auswerten("""{"iceServers":[{"urls":"stun:s.example:3478"}]}""").single().urls)
        assertFalse("kennwort" in server[1].toString())
    }

    @Test
    fun holtBeiCloudflareMitTokenUndKurzerGueltigkeit() {
        val port = ServerSocket(0).use { it.localPort }
        var pfad: String? = null
        var kopf: String? = null
        var koerper: String? = null
        var code = HttpStatusCode.Created
        val cloudflare = embeddedServer(CIO, port = port, host = "127.0.0.1") {
            routing {
                post("{...}") {
                    pfad = call.request.local.uri
                    kopf = call.request.headers[HttpHeaders.Authorization]
                    koerper = call.receiveText()
                    call.respondText(antwortCloudflare, ContentType.Application.Json, code)
                }
            }
        }.start(wait = false)
        try {
            val quelle = CloudflareTurn(schluessel, token, "http://127.0.0.1:$port") { 1_000_000L }
            val turn = assertNotNull(runBlocking { quelle.holen() })
            assertEquals("/v1/turn/keys/$schluessel/credentials/generate-ice-servers", pfad)
            assertEquals("Bearer $token", kopf)
            assertEquals("""{"ttl":28800}""", koerper)
            assertEquals(2, turn.server.size)
            assertEquals(1_000_000L + CloudflareTurn.TTL_S * 1000L - 60_000L, turn.gueltigBis)
            // Antwortet Cloudflare mit einem Fehler, gibt es nichts.
            code = HttpStatusCode.Unauthorized
            assertNull(runBlocking { quelle.holen() })
        } finally {
            cloudflare.stop(0, 0)
        }
        // Nicht erreichbar: nichts, ohne Ausnahme.
        assertNull(runBlocking { CloudflareTurn(schluessel, token, "http://127.0.0.1:$port").holen() })
    }

    private val festerZugang = Turn(listOf(Iceserver(listOf("turn:t.example:3478?transport=udp"), "b", "k")), 2_000_000_000_000L)

    @Test
    fun nurAngemeldetUndMitBremse() = mitServer(Testserver(turn = { festerZugang })) {
        val mia = Handy.erstkonto(client)
        assertEquals(HttpStatusCode.Unauthorized, client.holen("/v1/turn", null).status)
        val antwort = client.holen("/v1/turn", mia.anmeldung)
        assertEquals(HttpStatusCode.OK, antwort.status)
        val turn = antwort.als<Turn>()
        assertEquals("turn:t.example:3478?transport=udp", turn.server.single().urls.single())
        assertEquals("b", turn.server.single().benutzer)
        assertEquals(2_000_000_000_000L, turn.gueltigBis)
        // Höchstens 30 Abrufe je Gerät und Stunde.
        repeat(29) { assertEquals(HttpStatusCode.OK, client.holen("/v1/turn", mia.anmeldung).status) }
        val gebremst = client.holen("/v1/turn", mia.anmeldung)
        assertEquals(HttpStatusCode.TooManyRequests, gebremst.status)
        assertEquals("""{"fehler":"spaeter"}""", gebremst.bodyAsText())
        it.jetzt += 60L * 60 * 1000
        assertEquals(HttpStatusCode.OK, client.holen("/v1/turn", mia.anmeldung).status)
    }

    @Test
    fun ohneTurnDateiGibtEsKeinen() = mitServer {
        val mia = Handy.erstkonto(client)
        assertEquals(HttpStatusCode.NotFound, client.holen("/v1/turn", mia.anmeldung).status)
    }

    @Test
    fun scheitertCloudflareHeisstSpaeter() = mitServer(Testserver(turn = { null })) {
        val mia = Handy.erstkonto(client)
        val antwort = client.holen("/v1/turn", mia.anmeldung)
        assertEquals(HttpStatusCode.ServiceUnavailable, antwort.status)
        assertEquals("""{"fehler":"spaeter"}""", antwort.bodyAsText())
    }

    @Test
    fun bremseZaehltJeGeraet() {
        var jetzt = 0L
        val bremse = Turnbremse(anzahl = 2, fensterMs = 1000, uhr = { jetzt })
        val konto = "5f0c7a3e-2b1d-4c8e-9a6f-0123456789ab"
        assertTrue(bremse.erlaubt(konto, 1))
        assertTrue(bremse.erlaubt(konto, 1))
        assertFalse(bremse.erlaubt(konto, 1))
        assertTrue(bremse.erlaubt(konto, 2))
        jetzt = 1000
        assertTrue(bremse.erlaubt(konto, 1))
    }
}
