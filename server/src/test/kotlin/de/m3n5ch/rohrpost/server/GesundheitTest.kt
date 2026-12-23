package de.m3n5ch.rohrpost.server

import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class GesundheitTest {
    @Test
    fun healthLiefertSechsFelderUnd200() = mitServer { _ ->
        val antwort = client.get("/health")
        assertEquals(HttpStatusCode.OK, antwort.status)
        val text = antwort.bodyAsText()
        val felder = Regex("\"([a-z_]+)\":").findAll(text).map { it.groupValues[1] }.toList()
        assertEquals(
            listOf("status", "version", "schema", "warteschlange", "probe_vor_sekunden", "fehler_letzte_stunde"),
            felder,
        )
        assertTrue(text.startsWith("{\"status\":\"ok\""), text)
        assertTrue(text.contains("\"schema\":${Datenbank.SCHEMA},"), text)
        assertTrue(text.contains("\"probe_vor_sekunden\":0,"), text)
        assertTrue(text.length < 4096)
    }

    @Test
    fun warteschlangeZaehltNachDerProbe() = mitServer { server ->
        val alex = Handy.erstkonto(client)
        val mia = Handy.eingeladen(client, alex.einladen())
        alex.text(mia.adresse.konto, "eins")
        alex.text(mia.adresse.konto, "zwei")
        server.dienst.waechter.probe()
        assertEquals(2, server.dienst.waechter.stand().warteschlange)
        mia.abholen()
        server.dienst.waechter.probe()
        assertEquals(0, server.dienst.waechter.stand().warteschlange)
    }

    @Test
    fun alteProbeIstErstWarnungDannFehlerMit503() = mitServer { server ->
        server.jetzt += 150_000
        assertEquals(HttpStatusCode.OK, client.get("/health").status)
        assertTrue(client.get("/health").bodyAsText().startsWith("{\"status\":\"warnung\""))
        server.jetzt += 200_000
        val antwort = client.get("/health")
        assertEquals(HttpStatusCode.ServiceUnavailable, antwort.status)
        assertTrue(antwort.bodyAsText().startsWith("{\"status\":\"fehler\""))
        // Eine neue Probe macht es wieder gut
        server.dienst.waechter.probe()
        assertEquals(HttpStatusCode.OK, client.get("/health").status)
    }

    @Test
    fun fuenfFehlerInDerStundeSindEineWarnung() = mitServer { server ->
        repeat(Waechter.FEHLER_WARNUNG) { server.dienst.waechter.fehler() }
        val stand = server.dienst.waechter.stand()
        assertEquals(Gesundheit.Status.WARNUNG, stand.status)
        assertEquals(5, stand.fehlerLetzteStunde)
        server.jetzt += 61 * 60 * 1000
        server.dienst.waechter.probe()
        assertEquals(Gesundheit.Status.OK, server.dienst.waechter.stand().status)
    }

    @Test
    fun jsonIstGenauSo() {
        assertEquals(
            "{\"status\":\"warnung\",\"version\":\"1.2.3\",\"schema\":4,\"warteschlange\":5," +
                "\"probe_vor_sekunden\":6,\"fehler_letzte_stunde\":7}",
            Gesundheit(Gesundheit.Status.WARNUNG, "1.2.3", 4, 5, 6, 7).alsJson(),
        )
        assertEquals(
            "{\"status\":\"ok\",\"version\":\"1.2.3\",\"schema\":0,\"warteschlange\":0," +
                "\"probe_vor_sekunden\":null,\"fehler_letzte_stunde\":0}",
            Gesundheit(Gesundheit.Status.OK, "1.2.3", 0, 0, null, 0).alsJson(),
        )
    }

    @Test
    fun versionMitFremdenZeichenWirdAbgelehnt() {
        assertFailsWith<IllegalArgumentException> { Gesundheit(Gesundheit.Status.OK, "1.2.3\"", 0, 0, null, 0) }
    }

    @Test
    fun mitEigenemPortGibtEsHealthNurDort() {
        val server = Testserver()
        try {
            testApplication {
                application { rohrpost(server.dienst, mitHealth = false) }
                assertEquals(HttpStatusCode.NotFound, client.get("/health").status)
            }
            testApplication {
                application { gesundheit(server.dienst) }
                assertEquals(HttpStatusCode.OK, client.get("/health").status)
                assertEquals(HttpStatusCode.NotFound, client.get("/v1/schluessel/" + "0".repeat(32)).status)
                assertEquals(HttpStatusCode.NotFound, client.get("/").status)
            }
        } finally {
            server.beenden()
        }
    }

    @Test
    fun portFuerHealthKommtAusDerUmgebung() {
        val werte = mapOf("ROHRPOST_PORT" to "8123", "ROHRPOST_HEALTH_HOST" to "192.0.2.10", "ROHRPOST_HEALTH_PORT" to "8124")
        val einstellungen = Einstellungen { werte[it] }
        assertEquals(8123, einstellungen.port)
        assertEquals("192.0.2.10", einstellungen.healthHost)
        assertEquals(8124, einstellungen.healthPort)
        val ohne = Einstellungen { null }
        assertEquals("127.0.0.1", ohne.host)
        assertEquals(8080, ohne.port)
        assertEquals(null, ohne.healthPort)
    }

    @Test
    fun unbekannterWegIst404() = mitServer { _ ->
        assertEquals(HttpStatusCode.NotFound, client.get("/gibtsnicht").status)
    }
}
