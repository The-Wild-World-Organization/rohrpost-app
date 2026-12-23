package de.m3n5ch.rohrpost.server

import de.m3n5ch.rohrpost.kern.Eingang
import de.m3n5ch.rohrpost.kern.Geraeteadresse
import de.m3n5ch.rohrpost.kern.Inhalt
import de.m3n5ch.rohrpost.kern.Umschlagart
import io.ktor.client.plugins.websocket.DefaultClientWebSocketSession
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.client.request.header
import io.ktor.http.HttpHeaders
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.encodeToString
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Zustellung über den Websocket und über Push (FCM, hier ein Testpush). */
class ZustellungTest {
    private suspend fun warteBis(bedingung: () -> Boolean) = withTimeout(5_000) {
        while (!bedingung()) delay(20)
    }

    private suspend fun DefaultClientWebSocketSession.rahmen(): Rahmen = withTimeout(5_000) {
        rahmenJson.decodeFromString<Rahmen>((incoming.receive() as Frame.Text).readText())
    }

    private suspend fun ApplicationTestBuilder.verbinden(handy: Handy, block: suspend DefaultClientWebSocketSession.() -> Unit) {
        val ws = createClient { install(WebSockets) }
        ws.webSocket("/v1/verbindung", request = { header(HttpHeaders.Authorization, handy.anmeldung) }) { block() }
    }

    private suspend fun Handy.pushSetzen(token: String) =
        assertEquals(204, http.json("PUT", "/v1/push", PushToken(token), anmeldung).status.value)

    @Test
    fun verbundenesGeraetBekommtNachrichtSofortUndOhnePush() = mitServer { server ->
        val alex = Handy.erstkonto(client)
        val mia = Handy.eingeladen(client, alex.einladen())
        mia.pushSetzen("token-von-mia-0000000000")
        alex.text(mia.adresse.konto, "vorher")
        warteBis { server.push.gesendet.size == 1 }

        verbinden(mia) {
            // Erst das, was schon wartet, dann „leer“
            val vorher = rahmen() as Rahmen.Neu
            assertEquals(Rahmen.Leer, rahmen())
            assertEquals("vorher", (mia.geraet.entschluesseln(Handy.eingang(vorher.nachricht)) as Inhalt.Text).text)
            send(Frame.Text(rahmenJson.encodeToString<Rahmen>(Rahmen.Quittung(vorher.nachricht.kennung))))

            alex.text(mia.adresse.konto, "jetzt")
            val neu = rahmen() as Rahmen.Neu
            assertEquals("jetzt", (mia.geraet.entschluesseln(Handy.eingang(neu.nachricht)) as Inhalt.Text).text)
            assertEquals(Rahmen.Leer, rahmen())
            send(Frame.Text(rahmenJson.encodeToString<Rahmen>(Rahmen.Quittung(neu.nachricht.kennung))))
            warteBis { server.dienst.speicher.warteschlange() == 0 }
        }
        // Nur die Nachricht von vorher ging per Push
        assertEquals(1, server.push.gesendet.size)
    }

    @Test
    fun ohneQuittungKommtTrotzdemEinPush() = mitServer(Testserver(quittungMs = 200)) { server ->
        val alex = Handy.erstkonto(client)
        val mia = Handy.eingeladen(client, alex.einladen())
        mia.pushSetzen("token-von-mia-0000000000")
        verbinden(mia) {
            assertEquals(Rahmen.Leer, rahmen())
            alex.text(mia.adresse.konto, "halb tote Verbindung")
            assertTrue(rahmen() is Rahmen.Neu)
            warteBis { server.push.gesendet.size == 1 }
        }
    }

    @Test
    fun falscherZugangSchliesstDenWebsocket() = mitServer { _ ->
        val alex = Handy.erstkonto(client)
        val fremd = Handy(client, alex.geraet, Zugang.zufall())
        verbinden(fremd) {
            val grund = withTimeout(5_000) { closeReason.await() }
            assertEquals(CloseReason.Codes.VIOLATED_POLICY.code, grund?.code)
        }
    }

    @Test
    fun pushTraegtKurzeNachrichtenGanz() = mitServer { server ->
        val alex = Handy.erstkonto(client)
        val mia = Handy.eingeladen(client, alex.einladen())
        mia.pushSetzen("token-von-mia-0000000000")
        val kennung = alex.text(mia.adresse.konto, "Hallo aus dem Push").single()
        warteBis { server.push.gesendet.size == 1 }
        val (token, daten) = server.push.gesendet.single()
        assertEquals("token-von-mia-0000000000", token)
        assertEquals(setOf("k", "a", "g", "t", "d", "z"), daten.keys)
        assertEquals(kennung.toString(), daten["k"])
        assertEquals(alex.adresse.konto, daten["a"])
        // Die App entschlüsselt direkt aus dem Push und quittiert dann
        val eingang = Eingang(Geraeteadresse(daten["a"]!!, daten["g"]!!.toInt()), Umschlagart.von(daten["t"]!!.toInt()), Base64.getDecoder().decode(daten["d"]))
        assertEquals("Hallo aus dem Push", (mia.geraet.entschluesseln(eingang) as Inhalt.Text).text)
        assertEquals(204, client.loeschen("/v1/nachrichten/$kennung", mia.anmeldung))
        assertEquals(0, server.dienst.speicher.warteschlange())
    }

    @Test
    fun langeNachrichtenUndOhneTokenNurWeckrufOderNichts() = mitServer { server ->
        val alex = Handy.erstkonto(client)
        val mia = Handy.eingeladen(client, alex.einladen())
        alex.text(mia.adresse.konto, "ohne Token kein Push")
        delay(200)
        assertEquals(0, server.push.gesendet.size)

        mia.pushSetzen("token-von-mia-0000000000")
        alex.text(mia.adresse.konto, "x".repeat(4000))
        warteBis { server.push.gesendet.size == 1 }
        assertEquals(setOf("k"), server.push.gesendet.single().second.keys)
        assertEquals(listOf("ohne Token kein Push", "x".repeat(4000)), mia.texte())
    }

    @Test
    fun nurWeckrufWennSoEingestellt() = mitServer(Testserver(inhalt = Pushinhalt.NUR_WECKRUF)) { server ->
        val alex = Handy.erstkonto(client)
        val mia = Handy.eingeladen(client, alex.einladen())
        mia.pushSetzen("token-von-mia-0000000000")
        alex.text(mia.adresse.konto, "kurz")
        warteBis { server.push.gesendet.size == 1 }
        assertEquals(setOf("k"), server.push.gesendet.single().second.keys)
    }

    @Test
    fun ungueltigesTokenWirdVergessen() = mitServer(Testserver(push = Testpush(Pushergebnis.TOKEN_UNGUELTIG))) { server ->
        val alex = Handy.erstkonto(client)
        val mia = Handy.eingeladen(client, alex.einladen())
        mia.pushSetzen("token-von-mia-0000000000")
        alex.text(mia.adresse.konto, "eins")
        warteBis { server.dienst.speicher.push(mia.adresse.konto, 1) == null }
        alex.text(mia.adresse.konto, "zwei")
        delay(200)
        assertEquals(1, server.push.gesendet.size)
        assertEquals(listOf("eins", "zwei"), mia.texte())
    }

    @Test
    fun pushdatenPassenInFcm() {
        val n = Postfachnachricht(7, "00000000-0000-4000-8000-000000000001", 2, 1, ByteArray(Zustellung.PUSH_HOECHSTENS * 3 / 4), 9)
        val daten = Zustellung.pushdaten(n, Pushinhalt.MIT_INHALT)
        assertEquals(6, daten.size)
        // FCM nimmt höchstens 4096 Bytes Daten (Schlüssel und Werte)
        assertTrue(daten.entries.sumOf { it.key.length + it.value.length } < 4096)
        val gross = Postfachnachricht(7, n.absender, 2, 1, ByteArray(Zustellung.PUSH_HOECHSTENS), 9)
        assertEquals(mapOf("k" to "7"), Zustellung.pushdaten(gross, Pushinhalt.MIT_INHALT))
    }
}
