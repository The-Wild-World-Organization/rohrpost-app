package de.m3n5ch.rohrpost.server

import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.readRawBytes
import io.ktor.http.HttpHeaders
import java.nio.file.Files
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DatenbankTest {
    @Test
    fun migrationIstWiederholbar() {
        val db = testdatenbank()
        assertEquals(Datenbank.SCHEMA, db.schema())
        assertEquals(Datenbank.SCHEMA, db.migrieren())
    }

    /**
     * Befund B8: Nach einem Andrang müssen noch alle Verbindungen des Vorrats da sein, also gleichzeitig benutzbar.
     * Der Vorrat des MariaDB-Treibers verlor dabei welche. Nur mit echter MariaDB, H2 läuft nicht über den Vorrat.
     */
    @Test
    fun andrangVerliertKeineVerbindung() {
        val adresse = System.getenv("ROHRPOST_TEST_DB")
        if (adresse.isNullOrBlank()) return
        val db = Einstellungen { if (it == "ROHRPOST_DB") adresse else null }.datenbank()
        val faeden = Executors.newFixedThreadPool(2 * DB_VERBINDUNGEN)
        try {
            val ende = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            List(2 * DB_VERBINDUNGEN) {
                faeden.submit { while (System.nanoTime() < ende) db.transaktion { v -> v.createStatement().use { it.execute("SELECT 1") } } }
            }.forEach { it.get(60, TimeUnit.SECONDS) }
            val alle = CyclicBarrier(DB_VERBINDUNGEN)
            List(DB_VERBINDUNGEN) { faeden.submit { db.transaktion { alle.await(10, TimeUnit.SECONDS) } } }
                .forEach { it.get(60, TimeUnit.SECONDS) }
        } finally {
            faeden.shutdownNow()
            db.close()
        }
    }

    @Test
    fun anweisungenWerdenAmZeilenendeGeteilt() {
        val text = "-- Kommentar; mit Semikolon\nCREATE TABLE a (x INT);\n\nCREATE TABLE b (\n  y INT\n);\n"
        assertEquals(listOf("CREATE TABLE a (x INT)", "CREATE TABLE b (\n  y INT\n)"), Datenbank.anweisungen(text))
    }

    @Test
    fun anhaengeHinUndZurueck() = mitServer { server ->
        val alex = Handy.erstkonto(client)
        val mia = Handy.eingeladen(client, alex.einladen())
        val chiffre = Zugang.zufall(200_000)
        val angelegt = client.post("/v1/anhaenge") {
            header(HttpHeaders.Authorization, alex.anmeldung)
            setBody(chiffre)
        }.als<AnhangAngelegt>()
        val geladen = client.get("/v1/anhaenge/${angelegt.kennung}") { header(HttpHeaders.Authorization, mia.anmeldung) }
        assertContentEquals(chiffre, geladen.readRawBytes())
        assertEquals(401, client.holen("/v1/anhaenge/${angelegt.kennung}", null).status.value)
        assertEquals(404, client.holen("/v1/anhaenge/00000000-0000-4000-8000-000000000000", mia.anmeldung).status.value)
        assertEquals(400, client.holen("/v1/anhaenge/..%2Fetwas", mia.anmeldung).status.value)

        // Nach 30 Tagen räumt der Server auf, Datei und Eintrag sind weg
        server.jetzt += Speicher.AUFBEWAHREN_MS + 1
        server.dienst.anhaenge.loeschen(server.dienst.speicher.aufraeumen(server.jetzt))
        assertFalse(Files.exists(server.dienst.anhaenge.datei(angelegt.kennung)))
        assertEquals(404, client.holen("/v1/anhaenge/${angelegt.kennung}", mia.anmeldung).status.value)
    }

    @Test
    fun anhangInTeilenHinUndZurueck() = mitServer { server ->
        val alex = Handy.erstkonto(client)
        val mia = Handy.eingeladen(client, alex.einladen())
        val a = Zugang.zufall(100_000)
        val b = Zugang.zufall(100_000)
        val c = Zugang.zufall(5_000)
        val kennung = client.post("/v1/anhaenge/teile") { header(HttpHeaders.Authorization, alex.anmeldung) }.als<AnhangAngelegt>().kennung
        suspend fun teil(nummer: Int, daten: ByteArray) = client.put("/v1/anhaenge/teile/$kennung/$nummer") {
            header(HttpHeaders.Authorization, alex.anmeldung)
            setBody(daten)
        }.status.value
        assertEquals(204, teil(1, b))
        assertEquals(204, teil(0, ByteArray(10)))
        // Ein erneut gesendeter Teil ersetzt den alten
        assertEquals(204, teil(0, a))
        assertEquals(204, teil(2, c))
        suspend fun fertig(anzahl: Int, anmeldung: String?) = client.post("/v1/anhaenge/teile/$kennung/fertig/$anzahl") {
            if (anmeldung != null) header(HttpHeaders.Authorization, anmeldung)
        }
        assertEquals(401, fertig(3, null).status.value)
        // Ein Teil fehlt: nichts wird angelegt, es lässt sich nachschicken
        assertEquals(400, fertig(4, alex.anmeldung).status.value)
        assertEquals(404, client.holen("/v1/anhaenge/$kennung", mia.anmeldung).status.value)
        assertEquals(kennung, fertig(3, alex.anmeldung).als<AnhangAngelegt>().kennung)
        // Wiederholtes „fertig“ (Antwort ging verloren) liefert dieselbe Kennung
        assertEquals(kennung, fertig(3, alex.anmeldung).als<AnhangAngelegt>().kennung)
        val geladen = client.get("/v1/anhaenge/$kennung") { header(HttpHeaders.Authorization, mia.anmeldung) }
        assertContentEquals(a + b + c, geladen.readRawBytes())
        assertFalse(server.dienst.anhaenge.teileOffen(kennung))
        // Unbekannte Kennung und ungültige Nummer
        assertEquals(404, client.put("/v1/anhaenge/teile/00000000-0000-4000-8000-000000000000/0") {
            header(HttpHeaders.Authorization, alex.anmeldung); setBody(a)
        }.status.value)
        assertEquals(400, client.put("/v1/anhaenge/teile/$kennung/99") {
            header(HttpHeaders.Authorization, alex.anmeldung); setBody(a)
        }.status.value)
    }

    @Test
    fun liegengebliebeneTeileWerdenAufgeraeumt() = mitServer { server ->
        val kennung = server.dienst.anhaenge.teileAnlegen("00000000-0000-4000-8000-000000000001", 3)!!
        server.dienst.anhaenge.teileAufraeumen(System.currentTimeMillis(), 24L * 60 * 60 * 1000)
        assertTrue(server.dienst.anhaenge.teileOffen(kennung))
        server.dienst.anhaenge.teileAufraeumen(System.currentTimeMillis() + 25L * 60 * 60 * 1000, 24L * 60 * 60 * 1000)
        assertFalse(server.dienst.anhaenge.teileOffen(kennung))
    }

    @Test
    fun angefangeneUploadsSindJeKontoBegrenzt() = mitServer { server ->
        val alex = Handy.erstkonto(client)
        val mia = Handy.eingeladen(client, alex.einladen())
        suspend fun neu(h: Handy) = client.post("/v1/anhaenge/teile") { header(HttpHeaders.Authorization, h.anmeldung) }.status.value
        repeat(ANHANG_OFFEN_MAX) { assertEquals(200, neu(alex)) }
        assertEquals(507, neu(alex))
        // Ein anderes Konto ist nicht betroffen
        assertEquals(200, neu(mia))
        // Der belegte Platz zählt auch angefangene Teile
        val kennung = client.post("/v1/anhaenge/teile") { header(HttpHeaders.Authorization, mia.anmeldung) }.als<AnhangAngelegt>().kennung
        val vorher = server.dienst.anhaenge.belegt()
        client.put("/v1/anhaenge/teile/$kennung/0") { header(HttpHeaders.Authorization, mia.anmeldung); setBody(ByteArray(5_000)) }
        assertEquals(vorher + 5_000, server.dienst.anhaenge.belegt())
    }

    @Test
    fun leererAnhangWirdAbgelehnt() = mitServer { _ ->
        val alex = Handy.erstkonto(client)
        val antwort = client.post("/v1/anhaenge") {
            header(HttpHeaders.Authorization, alex.anmeldung)
            setBody(ByteArray(0))
        }
        assertEquals(413, antwort.status.value)
    }

    @Test
    fun aufraeumenLoeschtAbgelaufenes() = mitServer { server ->
        val alex = Handy.erstkonto(client)
        val mia = Handy.eingeladen(client, alex.einladen())
        alex.text(mia.adresse.konto, "bleibt liegen")
        alex.einladen()
        client.json("POST", "/v1/kopplungen", KopplungAnlegen(Zugang.zufall()))
        // Gerät ohne Schlüssel (Einladung eingelöst, nie hochgeladen)
        val halb = client.json("POST", "/v1/konten", KontoAnlegen(einladung = alex.einladen(), zugang = Zugang.zufall())).als<KontoAngelegt>()

        server.dienst.speicher.aufraeumen(server.jetzt)
        assertEquals(1, server.dienst.speicher.warteschlange())
        assertEquals(1, server.dienst.speicher.eigeneGeraete(halb.konto).size)

        server.jetzt += Speicher.AUFBEWAHREN_MS + 1
        server.dienst.speicher.aufraeumen(server.jetzt)
        assertEquals(0, server.dienst.speicher.warteschlange())
        assertTrue(server.dienst.speicher.eigeneGeraete(halb.konto).isEmpty())
        server.db.transaktion { v ->
            for (tabelle in listOf("einladungen", "kopplungen")) {
                v.prepareStatement("SELECT COUNT(*) FROM $tabelle").use { a ->
                    a.executeQuery().use { it.next(); assertEquals(0, it.getInt(1), tabelle) }
                }
            }
        }
        // Mias Gerät mit Schlüsseln bleibt
        assertEquals(listOf(1), alex.geraete(mia.adresse.konto))
    }
}
