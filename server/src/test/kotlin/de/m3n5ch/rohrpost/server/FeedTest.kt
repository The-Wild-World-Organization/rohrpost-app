package de.m3n5ch.rohrpost.server

import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Patchnotes-Feed: Melden mit Projekt-Token, Lesen angemeldet. Token und Texte nur synthetisch. */
class FeedTest {
    private val token = "feed-token-nur-fuer-tests-0123456789abcdef"
    private val anderes = "anderes-token-nur-fuer-tests-0123456789abc"
    private val tokens = mapOf(
        hex(Speicher.sha256(token.toByteArray())) to "Rohrpost",
        hex(Speicher.sha256(anderes.toByteArray())) to "Lernwelt",
    )

    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

    private fun meldung(projekt: String = "Rohrpost", version: String = "0.48", titel: String = "Neuigkeiten", neu: String = "\"Reiter\"") =
        """{"projekt":"$projekt","version":"$version","titel":"$titel","zeit":"2026-12-14T09:12:00Z","neu":[$neu],"besser":[],"behoben":["Linie"]}"""

    private suspend fun io.ktor.server.testing.ApplicationTestBuilder.melden(text: String, mit: String? = token) =
        client.post("/v1/feed") {
            contentType(ContentType.Application.Json)
            mit?.let { header(HttpHeaders.Authorization, "Bearer $it") }
            setBody(text)
        }

    @Test
    fun dateiformat() {
        val h = hex(Speicher.sha256(token.toByteArray()))
        assertEquals(mapOf(h to "Rohrpost"), Feed.aus(listOf("# Kommentar", "", "$h Rohrpost")))
        assertNull(Feed.aus(listOf("kaputt Rohrpost")))
        assertNull(Feed.aus(listOf("$h A", "$h B")))
        assertNull(Feed.aus(emptyList()))
    }

    @Test
    fun ohneFeedDateiIstDerFeedZu() = mitServer { server ->
        assertEquals(HttpStatusCode.NotFound, melden(meldung()).status)
    }

    @Test
    fun meldenMitTokenUndLesen() = mitServer(Testserver(feedtoken = tokens)) { server ->
        assertEquals(HttpStatusCode.NoContent, melden(meldung()).status)
        assertEquals(HttpStatusCode.NoContent, melden(meldung("Lernwelt", "2.3", "Tiere"), anderes).status)
        val konto = Handy.erstkonto(client)
        val antwort = client.get("/v1/feed") { header(HttpHeaders.Authorization, konto.anmeldung) }
        assertEquals(HttpStatusCode.OK, antwort.status)
        val feed = antwort.als<FeedAntwort>()
        assertEquals(listOf("Lernwelt", "Rohrpost"), feed.projekte)
        assertEquals(listOf("Lernwelt", "Rohrpost"), feed.eintraege.map { it.projekt })
        assertEquals("2026-12-14T09:12:00Z", feed.eintraege[1].zeit)
        assertEquals(listOf("Reiter"), feed.eintraege[1].neu)
        val nurRohrpost = client.get("/v1/feed?projekt=Rohrpost") { header(HttpHeaders.Authorization, konto.anmeldung) }.als<FeedAntwort>()
        assertEquals(listOf("Rohrpost"), nurRohrpost.eintraege.map { it.projekt })
        val seite = client.get("/v1/feed?vor=${feed.eintraege[0].nummer}&limit=1") { header(HttpHeaders.Authorization, konto.anmeldung) }.als<FeedAntwort>()
        assertEquals(listOf("Rohrpost"), seite.eintraege.map { it.projekt })
    }

    @Test
    fun langePunkteBleibenUngekuerzt() = mitServer(Testserver(feedtoken = tokens)) { server ->
        val lang = "Ein langer Satz. ".repeat(30).trim()
        val punkte = List(8) { "\"$it $lang\"" }.joinToString(",")
        val titel = "x".repeat(200)
        assertEquals(HttpStatusCode.NoContent, melden(meldung(titel = titel, neu = punkte)).status)
        assertEquals(titel, server.dienst.speicher.feed(null, 10, emptySet()).single().titel)
        assertEquals(List(8) { "$it $lang" }, server.dienst.speicher.feed(null, 10, emptySet()).single().neu)
    }

    @Test
    fun gleicheFassungErsetztStattZuDoppeln() = mitServer(Testserver(feedtoken = tokens)) { server ->
        melden(meldung())
        melden(meldung(titel = "Besser"))
        val liste = server.dienst.speicher.feed(null, 10, emptySet())
        assertEquals(1, liste.size)
        assertEquals("Besser", liste[0].titel)
    }

    @Test
    fun unveraenderteFassungBehaeltDatumUndPlatz() = mitServer(Testserver(feedtoken = tokens)) { server ->
        val sp = server.dienst.speicher
        fun n(v: String, zeit: Long, punkt: String = "x") = Neuigkeit(0, "Rohrpost", v, "T", zeit, listOf(punkt), emptyList(), emptyList())
        sp.feedMelden(n("0.1", 1000)); sp.feedMelden(n("0.2", 2000))
        sp.feedMelden(n("0.1", 3000))
        assertEquals(listOf("0.2" to 2000L, "0.1" to 1000L), sp.feed(null, 10, emptySet()).map { it.version to it.zeit })
        sp.feedMelden(n("0.1", 4000, "y"))
        assertEquals(listOf("0.1" to 4000L, "0.2" to 2000L), sp.feed(null, 10, emptySet()).map { it.version to it.zeit })
    }

    @Test
    fun falschesOderFehlendesTokenUndFremdesProjekt() = mitServer(Testserver(feedtoken = tokens)) { server ->
        assertEquals(HttpStatusCode.Unauthorized, melden(meldung(), null).status)
        assertEquals(HttpStatusCode.Unauthorized, melden(meldung(), "zu-kurz").status)
        assertEquals(HttpStatusCode.Unauthorized, melden(meldung(), "x".repeat(40)).status)
        assertEquals(HttpStatusCode.Forbidden, melden(meldung("Lernwelt")).status)
        assertTrue(server.dienst.speicher.feed(null, 10, emptySet()).isEmpty())
    }

    @Test
    fun ungueltigeMeldungenAbgelehnt() = mitServer(Testserver(feedtoken = tokens)) { server ->
        assertEquals(HttpStatusCode.BadRequest, melden(meldung(version = "bad version")).status)
        assertEquals(HttpStatusCode.BadRequest, melden(meldung(titel = "")).status)
        assertEquals(HttpStatusCode.BadRequest, melden(meldung(titel = "x".repeat(201))).status)
        assertEquals(HttpStatusCode.BadRequest, melden(meldung(neu = List(21) { "\"$it\"" }.joinToString(","))).status)
        assertEquals(HttpStatusCode.BadRequest, melden(meldung(neu = "\"${"x".repeat(601)}\"")).status)
        assertEquals(HttpStatusCode.BadRequest, melden(meldung().replace("2026-12-14T09:12:00Z", "gestern")).status)
        assertEquals(HttpStatusCode.BadRequest, melden("""{"projekt":"Rohrpost","version":"1","titel":"T","zeit":"2026-12-14T09:12:00Z"}""").status)
    }

    @Test
    fun lesenBrauchtAnmeldung() = mitServer(Testserver(feedtoken = tokens)) { server ->
        assertEquals(HttpStatusCode.Unauthorized, client.get("/v1/feed").status)
    }

    @Test
    fun sortiertNachZeitNichtNachEingang() = mitServer(Testserver(feedtoken = tokens)) { server ->
        val sp = server.dienst.speicher
        fun n(v: String, zeit: Long) = Neuigkeit(0, "Rohrpost", v, "T", zeit, listOf("x"), emptyList(), emptyList())
        sp.feedMelden(n("0.54", 3000)); sp.feedMelden(n("0.30", 1000)); sp.feedMelden(n("0.40", 2000)); sp.feedMelden(n("0.41", 2000))
        val alle = sp.feed(null, 10, emptySet())
        assertEquals(listOf("0.54", "0.41", "0.40", "0.30"), alle.map { it.version })
        // Blättern: nach dem Eintrag 0.41 kommen 0.40 und 0.30, nichts doppelt, nichts fehlt.
        assertEquals(listOf("0.40", "0.30"), sp.feed(alle[1].nummer, 10, emptySet()).map { it.version })
        assertEquals(listOf("0.40"), sp.feed(alle[1].nummer, 1, emptySet()).map { it.version })
    }

    @Test
    fun kappenBehaeltDieNeuestenNachZeit() = mitServer(Testserver(feedtoken = tokens)) { server ->
        val sp = server.dienst.speicher
        repeat(Feed.BEHALTEN) { i -> sp.feedMelden(Neuigkeit(0, "Rohrpost", "1.$i", "T", 10_000L + i, listOf("x"), emptyList(), emptyList())) }
        sp.feedMelden(Neuigkeit(0, "Rohrpost", "0.1", "T", 1L, listOf("x"), emptyList(), emptyList())) // nachgetragen, uralt
        val alle = sp.feed(null, Feed.SEITE_MAX, emptySet())
        assertEquals("1.${Feed.BEHALTEN - 1}", alle.first().version)
        assertEquals(false, sp.feed(null, Feed.SEITE_MAX, setOf("Rohrpost")).any { it.version == "0.1" })
        val anzahl = server.db.transaktion { v -> v.createStatement().use { s -> s.executeQuery("SELECT COUNT(*) FROM neuigkeiten").use { it.next(); it.getInt(1) } } }
        assertEquals(Feed.BEHALTEN, anzahl)
    }

    @Test
    fun aelteresWirdGekappt() = mitServer(Testserver(feedtoken = tokens)) { server ->
        repeat(Feed.BEHALTEN + 3) { i -> server.dienst.speicher.feedMelden(Neuigkeit(0, "Rohrpost", "1.$i", "T", 1L, listOf("x"), emptyList(), emptyList())) }
        val alle = server.dienst.speicher.feed(null, Feed.SEITE_MAX, emptySet())
        assertEquals("1.${Feed.BEHALTEN + 2}", alle.first().version)
        assertEquals(Feed.SEITE_MAX, alle.size)
        val anzahl = server.db.transaktion { v -> v.createStatement().use { s -> s.executeQuery("SELECT COUNT(*) FROM neuigkeiten").use { it.next(); it.getInt(1) } } }
        assertEquals(Feed.BEHALTEN, anzahl)
    }
}
