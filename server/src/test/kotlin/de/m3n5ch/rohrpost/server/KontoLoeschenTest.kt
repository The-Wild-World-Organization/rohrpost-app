package de.m3n5ch.rohrpost.server

import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Paket „Store-reif“: Konto löschen (Pflicht bei Google Play) über `DELETE /v1/konto` und `server konto-loeschen`,
 * dazu die Seiten `/datenschutz` und `/konto-loeschen`. Alles synthetisch, Betreiber erfunden.
 */
class KontoLoeschenTest {
    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }

    @Test
    fun kontoLoeschenNimmtAllesBeimServerMit() = mitServer { server ->
        val alex = Handy.erstkonto(client)
        val mia = Handy.eingeladen(client, alex.einladen())
        val miaZwei = Handy.gekoppelt(client, mia)
        val konto = mia.adresse.konto
        // Sicherung, gesicherter Anhang und eine wartende Nachricht.
        assertEquals(204, client.put("/v1/sicherung") { header(HttpHeaders.Authorization, mia.anmeldung); setBody(byteArrayOf(1, 2, 3)) }.status.value)
        val anhang = byteArrayOf(9, 8, 7)
        val pruefsumme = hex(Speicher.sha256(anhang))
        assertEquals(204, client.put("/v1/sicherung/anhaenge/$pruefsumme") { header(HttpHeaders.Authorization, mia.anmeldung); setBody(anhang) }.status.value)
        alex.text(konto, "Hallo")
        assertTrue(server.dienst.anhaenge.sicherung(konto) != null)

        assertEquals(204, client.loeschen("/v1/konto", mia.anmeldung))

        // Beide Geräte sind abgemeldet, beim Server ist nichts mehr da.
        assertEquals(401, client.holen("/v1/nachrichten", mia.anmeldung).status.value)
        assertEquals(401, client.holen("/v1/nachrichten", miaZwei.anmeldung).status.value)
        assertFalse(server.dienst.speicher.kontoBekannt(konto))
        assertNull(server.dienst.anhaenge.sicherung(konto))
        assertNull(server.dienst.anhaenge.sicherungsanhang(konto, pruefsumme))
        assertFalse(Files.exists(server.ordner.resolve("sicherungen").resolve("$konto.anhaenge")))
        assertEquals(0, server.dienst.speicher.warteschlange())
        // Für die anderen gibt es das Konto nicht mehr, Alex bleibt, wie er ist.
        assertEquals(HttpStatusCode.NotFound, client.holen("/v1/konten/$konto/geraete", alex.anmeldung).status)
        assertEquals(200, client.holen("/v1/nachrichten", alex.anmeldung).status.value)
        // Noch einmal löschen geht nicht, die Anmeldung fehlt ja.
        assertEquals(401, client.loeschen("/v1/konto", mia.anmeldung))
    }

    @Test
    fun dasKontoDasEinlaedtBleibt() = mitServer { server ->
        val alex = Handy.erstkonto(client)
        val antwort = client.delete("/v1/konto") { header(HttpHeaders.Authorization, alex.anmeldung) }
        assertEquals(HttpStatusCode.Forbidden, antwort.status)
        assertEquals("{\"fehler\":\"eigentuemer\"}", antwort.bodyAsText())
        assertTrue(server.dienst.speicher.kontoBekannt(alex.adresse.konto))
        assertEquals(401, client.loeschen("/v1/konto", Zugang.kopfzeile(alex.adresse.konto, 1, Zugang.zufall())))
    }

    @Test
    fun offeneEinladungenFuerDasKontoVerfallen() = mitServer { server ->
        val alex = Handy.erstkonto(client)
        val mia = Handy.eingeladen(client, alex.einladen())
        val ersatz = alex.einladen(ersetzt = mia.adresse.konto)
        assertEquals(204, client.loeschen("/v1/konto", mia.anmeldung))
        // Die Ersatzeinladung holt das gelöschte Konto nicht zurück.
        assertEquals(403, client.json("POST", "/v1/konten", KontoAnlegen(einladung = ersatz, zugang = Zugang.zufall())).status.value)
        assertFalse(server.dienst.speicher.kontoBekannt(mia.adresse.konto))
    }

    @Test
    fun verwaisteSicherungenRaeumtDasAufraeumenWeg() = mitServer { server ->
        val alex = Handy.erstkonto(client)
        val mia = Handy.eingeladen(client, alex.einladen())
        for (handy in listOf(alex, mia)) {
            assertEquals(204, client.put("/v1/sicherung") { header(HttpHeaders.Authorization, handy.anmeldung); setBody(byteArrayOf(1)) }.status.value)
        }
        // Wie ein Hochladen, das vor dem Löschen begann und danach fertig wurde: Die Datei ist wieder da.
        assertEquals(0, kontoLoeschen(server.db, server.dienst.anhaenge, mia.adresse.konto))
        val alt = server.ordner.resolve("sicherungen").resolve(mia.adresse.konto)
        Files.write(alt, byteArrayOf(2))
        Files.createDirectories(server.ordner.resolve("sicherungen").resolve("${mia.adresse.konto}.anhaenge")).resolve("a".repeat(64)).let { Files.write(it, byteArrayOf(3)) }
        server.dienst.anhaenge.verwaiste(server.dienst.speicher::kontoBekannt)
        assertFalse(Files.exists(alt))
        assertFalse(Files.exists(server.ordner.resolve("sicherungen").resolve("${mia.adresse.konto}.anhaenge")))
        assertTrue(server.dienst.anhaenge.sicherung(alex.adresse.konto) != null)
    }

    @Test
    fun befehlLoeschtWieDieApp() = mitServer { server ->
        val alex = Handy.erstkonto(client)
        val mia = Handy.eingeladen(client, alex.einladen())
        val konten = server.dienst.speicher.konten()
        assertEquals(listOf(alex.adresse.konto, mia.adresse.konto).toSet(), konten.map { it.kennung }.toSet())
        assertTrue(kontozeile(konten.single { it.einladen }).endsWith("lädt ein"))
        assertEquals(2, kontoLoeschen(server.db, server.dienst.anhaenge, "kein-konto"))
        assertEquals(4, kontoLoeschen(server.db, server.dienst.anhaenge, alex.adresse.konto))
        assertEquals(0, kontoLoeschen(server.db, server.dienst.anhaenge, mia.adresse.konto))
        assertEquals(5, kontoLoeschen(server.db, server.dienst.anhaenge, mia.adresse.konto))
        assertEquals(401, client.holen("/v1/nachrichten", mia.anmeldung).status.value)
    }

    @Test
    fun seitenSindFestUndNennenDenBetreiberMaskiert() = testApplication {
        val betreiber = listOf("Erika Muster", "Beispielweg 1", "E-Mail: <erika@example.org>")
        application { routing { weblinks(emptyList(), betreiber) } }
        for (weg in listOf("/datenschutz", "/konto-loeschen", "/regeln")) {
            val antwort = client.get(weg)
            assertEquals(HttpStatusCode.OK, antwort.status)
            val csp = antwort.headers["Content-Security-Policy"]!!
            assertTrue(csp.startsWith("default-src 'none'"), csp)
            val text = antwort.bodyAsText()
            assertTrue("Erika Muster<br>\nBeispielweg 1<br>\nE-Mail: &lt;erika@example.org&gt;" in text, weg)
            assertFalse("<!-- BETREIBER -->" in text)
            // Kein Skript und nichts von fremden Servern.
            assertFalse("<script" in text)
            assertFalse(Regex("src=\"https?://").containsMatchIn(text), weg)
            // Nach draußen führen nur die beiden Links zum Quelltext (AGPL), und nur auf Tipp.
            val draussen = Regex("(<[a-z]+) [^>]*href=\"(https?://[^\"]+)").findAll(text).map { it.groupValues[1] to it.groupValues[2] }.toList()
            val quelltext = listOf(
                "<a" to "https://github.com/The-Wild-World-Organization/rohrpost-app",
                "<a" to "https://github.com/The-Wild-World-Organization/rohrpost-anrufe",
            )
            assertEquals(if (weg == "/datenschutz") quelltext else emptyList(), draussen, weg)
        }
        val datenschutz = client.get("/datenschutz").bodyAsText()
        for (muss in listOf("Ende-zu-Ende", "Cloudflare", "Firebase", "30 Tage", "Affero", "/konto-loeschen")) assertTrue(muss in datenschutz, muss)
        assertTrue("Konto löschen" in client.get("/konto-loeschen").bodyAsText())
        assertTrue("/datenschutz" in client.get("/hilfe").bodyAsText())
        val regeln = client.get("/regeln").bodyAsText()
        for (muss in listOf("Was nicht erlaubt ist", "Etwas melden", "Polizei")) assertTrue(muss in regeln, muss)
        for (weg in listOf("/hilfe", "/datenschutz", "/konto-loeschen")) assertTrue("href=\"/regeln\"" in client.get(weg).bodyAsText(), weg)
    }

    @Test
    fun ohneBetreiberSagtDieSeiteDass() = testApplication {
        application { routing { weblinks(emptyList()) } }
        assertTrue("Angaben zum Betreiber fehlen" in client.get("/datenschutz").bodyAsText())
    }

    @Test
    fun betreiberdateiHatEineFesteForm() {
        assertEquals(listOf("A", "B"), Rechtliches.betreiber("A\r\n\n  B  \n"))
        assertEquals(listOf("A"), Rechtliches.betreiber("\uFEFFA"))
        assertNull(Rechtliches.betreiber(""))
        assertNull(Rechtliches.betreiber((1..Rechtliches.ZEILEN + 1).joinToString("\n") { "Zeile $it" }))
        assertNull(Rechtliches.betreiber("x".repeat(Rechtliches.ZEICHEN + 1)))
        assertNull(Rechtliches.betreiber("Name\u0007"))
        assertNull(Rechtliches.betreiber("Name‮"))
    }
}

