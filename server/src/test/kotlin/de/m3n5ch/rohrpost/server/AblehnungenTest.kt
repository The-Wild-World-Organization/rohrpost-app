package de.m3n5ch.rohrpost.server

import de.m3n5ch.rohrpost.kern.Geraet as Kerngeraet
import de.m3n5ch.rohrpost.kern.Geraeteadresse
import de.m3n5ch.rohrpost.kern.SpeicherAblage
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.client.statement.readRawBytes
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.ApplicationTestBuilder
import kotlinx.serialization.encodeToString
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Alles, was der Server ablehnen muss. Fehlermeldungen sind feste Wörter ohne Eingabewerte. */
class AblehnungenTest {
    @Test
    fun ohneOderMitFalschemZugangGibtEs401() = mitServer { _ ->
        val alex = Handy.erstkonto(client)
        assertEquals(401, client.holen("/v1/nachrichten", null).status.value)
        val falsch = Zugang.kopfzeile(alex.adresse.konto, 1, Zugang.zufall())
        assertEquals(401, client.holen("/v1/nachrichten", falsch).status.value)
        val anderesGeraet = Zugang.kopfzeile(alex.adresse.konto, 2, alex.zugang)
        assertEquals(401, client.holen("/v1/nachrichten", anderesGeraet).status.value)
        assertEquals(401, client.holen("/v1/nachrichten", "Basic kaputt").status.value)
        assertEquals("{\"fehler\":\"anmelden\"}", client.holen("/v1/nachrichten", falsch).bodyAsText())
    }

    @Test
    fun einrichtungscodeGiltNurFuerDasErsteKonto() = mitServer { _ ->
        val falsch = client.json("POST", "/v1/konten", KontoAnlegen(einrichtungscode = "falsch-falsch-falsch-falsch", zugang = Zugang.zufall()))
        assertEquals(403, falsch.status.value)
        Handy.erstkonto(client)
        val zweites = client.json("POST", "/v1/konten", KontoAnlegen(einrichtungscode = TESTCODE, zugang = Zugang.zufall()))
        assertEquals(403, zweites.status.value)
    }

    @Test
    fun ersatzcodeRichtetDasKontoDesEigentuemersGenauEinmalNeuEin() = mitServer { _ ->
        // Ohne Konto gibt es nichts zu ersetzen, und der Code ist danach nicht verbraucht.
        assertEquals(403, client.json("POST", "/v1/konten", KontoAnlegen(einrichtungscode = ERSATZTESTCODE, zugang = Zugang.zufall())).status.value)
        val alex = Handy.erstkonto(client)
        val mia = Handy.eingeladen(client, alex.einladen())
        val sicherung = byteArrayOf(1, 2, 3)
        assertEquals(204, client.put("/v1/sicherung") { header(HttpHeaders.Authorization, alex.anmeldung); setBody(sicherung) }.status.value)

        val zugang = Zugang.zufall()
        val antwort = client.json("POST", "/v1/konten", KontoAnlegen(einrichtungscode = ERSATZTESTCODE, zugang = zugang))
        assertEquals(200, antwort.status.value)
        val angelegt = antwort.als<KontoAngelegt>()
        assertEquals(alex.adresse.konto, angelegt.konto)
        assertEquals(1, angelegt.geraet)
        assertTrue(angelegt.ersetzt)
        // Das alte Handy ist abgemeldet, das neue holt die Sicherung, Mia bleibt, wie sie ist.
        assertEquals(401, client.holen("/v1/nachrichten", alex.anmeldung).status.value)
        val neu = Zugang.kopfzeile(alex.adresse.konto, 1, zugang)
        assertContentEquals(sicherung, client.holen("/v1/sicherung", neu).readRawBytes())
        assertEquals(200, client.holen("/v1/nachrichten", mia.anmeldung).status.value)

        // Jeder Code geht genau einmal, auch der Einrichtungscode nicht noch einmal.
        assertEquals(403, client.json("POST", "/v1/konten", KontoAnlegen(einrichtungscode = ERSATZTESTCODE, zugang = Zugang.zufall())).status.value)
        assertEquals(403, client.json("POST", "/v1/konten", KontoAnlegen(einrichtungscode = TESTCODE, zugang = Zugang.zufall())).status.value)
    }

    @Test
    fun einrichtungscodeTaugtNichtAlsErsatzcode() = mitServer(Testserver(ersatzcode = TESTCODE)) { _ ->
        Handy.erstkonto(client)
        // Derselbe Code in beiden Dateien: Er ist mit dem ersten Konto verbraucht.
        assertEquals(403, client.json("POST", "/v1/konten", KontoAnlegen(einrichtungscode = TESTCODE, zugang = Zugang.zufall())).status.value)
    }

    @Test
    fun ohneErsatzcodeKeinErsetzen() = mitServer(Testserver(ersatzcode = null)) { _ ->
        Handy.erstkonto(client)
        assertEquals(403, client.json("POST", "/v1/konten", KontoAnlegen(einrichtungscode = ERSATZTESTCODE, zugang = Zugang.zufall())).status.value)
    }

    @Test
    fun ohneEinrichtungscodeKeinErstkonto() = mitServer(Testserver(code = null)) { _ ->
        val antwort = client.json("POST", "/v1/konten", KontoAnlegen(einrichtungscode = TESTCODE, zugang = Zugang.zufall()))
        assertEquals(403, antwort.status.value)
    }

    @Test
    fun einladungGiltGenauEinmalUndNichtAbgelaufen() = mitServer { server ->
        val alex = Handy.erstkonto(client)
        val einladung = alex.einladen()
        Handy.eingeladen(client, einladung)
        assertEquals(403, client.json("POST", "/v1/konten", KontoAnlegen(einladung = einladung, zugang = Zugang.zufall())).status.value)

        val alt = alex.einladen()
        server.jetzt += EINLADUNG_MS + 1
        assertEquals(403, client.json("POST", "/v1/konten", KontoAnlegen(einladung = alt, zugang = Zugang.zufall())).status.value)
        assertEquals(403, client.json("POST", "/v1/konten", KontoAnlegen(einladung = Zugang.zufall(), zugang = Zugang.zufall())).status.value)
    }

    @Test
    fun nurAlexDarfEinladen() = mitServer { _ ->
        val alex = Handy.erstkonto(client)
        val mia = Handy.eingeladen(client, alex.einladen())
        assertEquals(403, client.json("POST", "/v1/einladungen", EinladungAnlegen(), mia.anmeldung).status.value)
        // Sich selbst oder ein unbekanntes Konto ersetzen geht nicht
        assertEquals(403, client.json("POST", "/v1/einladungen", EinladungAnlegen(alex.adresse.konto), alex.anmeldung).status.value)
        assertEquals(403, client.json("POST", "/v1/einladungen", EinladungAnlegen(UUID.randomUUID().toString()), alex.anmeldung).status.value)
    }

    @Test
    fun kaputteAnfragenSind400() = mitServer { _ ->
        val alex = Handy.erstkonto(client)
        val unbekanntesFeld = client.put("/v1/push") {
            header(HttpHeaders.Authorization, alex.anmeldung)
            setBody("{\"token\":\"aaaaaaaaaaaaaaaaaaaaaaaaa\",\"mehr\":1}")
        }
        assertEquals(400, unbekanntesFeld.status.value)
        assertEquals(400, client.json("PUT", "/v1/push", PushToken("zu kurz"), alex.anmeldung).status.value)
        assertEquals(400, client.json("POST", "/v1/konten", KontoAnlegen(einrichtungscode = TESTCODE, zugang = ByteArray(5))).status.value)
        assertEquals(400, client.holen("/v1/prekeys/keine-uuid/1", alex.anmeldung).status.value)
        assertEquals(400, client.holen("/v1/prekeys/${alex.adresse.konto}/128", alex.anmeldung).status.value)
    }

    @Test
    fun prekeysMitFalscherSignaturOderFremderIdentitaet() = mitServer { _ ->
        val alex = Handy.erstkonto(client)
        val mia = Handy.eingeladen(client, alex.einladen())

        // Fremdes Paket: andere Identität als die des Kontos
        val fremd = Kerngeraet.einrichten(SpeicherAblage(), Geraeteadresse(alex.adresse.konto, 1)).prekeysPflegen()!!
        assertEquals(409, client.json("PUT", "/v1/prekeys", Prekeys(fremd.zuBytes()), alex.anmeldung).status.value)

        // Ein Byte in einer Signatur verändert
        val bytes = fremd.zuBytes()
        bytes[bytes.size / 2] = (bytes[bytes.size / 2].toInt() xor 1).toByte()
        assertEquals(400, client.json("PUT", "/v1/prekeys", Prekeys(bytes), mia.anmeldung).status.value)
        assertEquals(400, client.json("PUT", "/v1/prekeys", Prekeys(byteArrayOf(1, 2, 3)), mia.anmeldung).status.value)
    }

    @Test
    fun geraetOhneSchluesselIstUnsichtbar() = mitServer { _ ->
        val alex = Handy.erstkonto(client)
        val zugang = Zugang.zufall()
        val konto = client.json("POST", "/v1/konten", KontoAnlegen(einladung = alex.einladen(), zugang = zugang)).als<KontoAngelegt>()
        val geraet = Kerngeraet.einrichten(SpeicherAblage(), Geraeteadresse(konto.konto, 1))
        val voll = geraet.prekeysPflegen()!!
        val anmeldung = Zugang.kopfzeile(konto.konto, 1, zugang)
        // Solange das Gerät keine Schlüssel hat, kann niemand ein Bündel holen
        assertEquals(404, client.holen("/v1/prekeys/${konto.konto}/1", alex.anmeldung).status.value)
        assertEquals(emptyList(), alex.geraete(konto.konto))
        assertEquals(204, client.json("PUT", "/v1/prekeys", Prekeys(voll.zuBytes()), anmeldung).status.value)
        assertEquals(listOf(1), alex.geraete(konto.konto))
        // Zweimal dasselbe hochladen schadet nicht (wiederholte Anfrage)
        assertEquals(204, client.json("PUT", "/v1/prekeys", Prekeys(voll.zuBytes()), anmeldung).status.value)
        assertEquals(100, client.holen("/v1/prekeys", anmeldung).als<Vorrat>().einmal)
    }

    @Test
    fun sendenAnUnbekannteKontenUndMitFalschenUmschlaegen() = mitServer { _ ->
        val alex = Handy.erstkonto(client)
        val mia = Handy.eingeladen(client, alex.einladen())
        val unbekannt = UUID.randomUUID().toString()
        val umschlag = Umschlag(1, 1, 1, byteArrayOf(1))
        assertEquals(404, client.json("PUT", "/v1/nachrichten/$unbekannt", Senden(listOf(umschlag)), alex.anmeldung).status.value)
        assertEquals(400, client.json("PUT", "/v1/nachrichten/${mia.adresse.konto}", Senden(emptyList()), alex.anmeldung).status.value)
        assertEquals(400, client.json("PUT", "/v1/nachrichten/${mia.adresse.konto}", Senden(listOf(Umschlag(1, 1, 3, byteArrayOf(1)))), alex.anmeldung).status.value)
        val zuGross = Umschlag(1, 1, 1, ByteArray(NACHRICHT_MAX + 1))
        assertEquals(400, client.json("PUT", "/v1/nachrichten/${mia.adresse.konto}", Senden(listOf(zuGross)), alex.anmeldung).status.value)
        // Falsche Registrierung: veraltet
        val antwort = client.json("PUT", "/v1/nachrichten/${mia.adresse.konto}", Senden(listOf(umschlag)), alex.anmeldung)
        assertEquals(HttpStatusCode.Gone, antwort.status)
        assertEquals(listOf(1), antwort.als<Veraltet>().veraltet)
        // Doppeltes Gerät: Abweichung
        val doppelt = client.json("PUT", "/v1/nachrichten/${mia.adresse.konto}", Senden(listOf(umschlag, umschlag)), alex.anmeldung)
        assertEquals(HttpStatusCode.Conflict, doppelt.status)
        // Nichts davon liegt im Postfach
        assertEquals(emptyList(), mia.abholen())
    }

    @Test
    fun anSichSelbstOhneWeitereGeraeteIstNiemand() = mitServer { _ ->
        val alex = Handy.erstkonto(client)
        val antwort = client.json("PUT", "/v1/nachrichten/${alex.adresse.konto}", Senden(listOf(Umschlag(1, 1, 1, byteArrayOf(1)))), alex.anmeldung)
        assertEquals(HttpStatusCode.Conflict, antwort.status)
        assertEquals(listOf(1), antwort.als<Geraeteabweichung>().ueberzaehlig)
    }

    @Test
    fun quittungNurFuerDasEigenePostfach() = mitServer { server ->
        val alex = Handy.erstkonto(client)
        val mia = Handy.eingeladen(client, alex.einladen())
        val kennung = alex.text(mia.adresse.konto, "nur für Mia").single()
        assertEquals(204, client.loeschen("/v1/nachrichten/$kennung", alex.anmeldung))
        assertEquals(1, server.dienst.speicher.warteschlange())
        assertEquals(listOf("nur für Mia"), mia.texte())
    }

    @Test
    fun zuGrosserKoerperIst413() = mitServer { _ ->
        val alex = Handy.erstkonto(client)
        val gross = client.put("/v1/push") {
            header(HttpHeaders.Authorization, alex.anmeldung)
            setBody("x".repeat(64 * 1024 + 1))
        }
        assertEquals(413, gross.status.value)
    }

    @Test
    fun kopplungUnbekanntAbgelaufenUndBegrenzt() = mitServer { server ->
        val alex = Handy.erstkonto(client)
        val fremd = base64url(Zugang.zufall())
        assertEquals(404, client.holen("/v1/kopplungen/$fremd", null).status.value)
        assertEquals(404, client.json("PUT", "/v1/kopplungen/$fremd", KopplungAntwort(byteArrayOf(1)), alex.anmeldung).status.value)

        val offen = client.json("POST", "/v1/kopplungen", KopplungAnlegen(Zugang.zufall())).als<KopplungAngelegt>()
        assertEquals(204, client.holen("/v1/kopplungen/${base64url(offen.kennung)}", null).status.value)
        server.jetzt += KOPPLUNG_MS + 1
        assertEquals(404, client.holen("/v1/kopplungen/${base64url(offen.kennung)}", null).status.value)
        assertEquals(404, client.json("PUT", "/v1/kopplungen/${base64url(offen.kennung)}", KopplungAntwort(byteArrayOf(1)), alex.anmeldung).status.value)

        // Offen für alle zusammen: Jede Anfrage kommt von einer anderen Adresse, damit nur diese Grenze greift.
        repeat(Speicher.KOPPLUNGEN_MAX) { assertEquals(200, koppelnVon("198.51.100.$it")) }
        assertEquals(429, koppelnVon("203.0.113.1"))
    }

    @Test
    fun kopplungenJeNetzadresseBegrenzt() = mitServer { server ->
        repeat(Kopplungsbremse.ANZAHL) { assertEquals(200, koppelnVon("198.51.100.7")) }
        assertEquals(429, koppelnVon("198.51.100.7"))
        // Andere koppeln weiter.
        assertEquals(200, koppelnVon("198.51.100.8"))
        server.jetzt += KOPPLUNG_MS + 1
        assertEquals(200, koppelnVon("198.51.100.7"))
    }

    /** `POST /v1/rueckholungen/einloesen` braucht keine Anmeldung, deshalb dieselbe Grenze wie beim Koppeln. */
    @Test
    fun rueckholenJeNetzadresseBegrenzt() = mitServer { server ->
        repeat(Kopplungsbremse.ANZAHL) { assertEquals(404, einloesenVon("198.51.100.7")) }
        assertEquals(429, einloesenVon("198.51.100.7"))
        assertEquals(404, einloesenVon("198.51.100.8"))
        // Koppeln zählt für sich
        assertEquals(200, koppelnVon("198.51.100.7"))
        server.jetzt += KOPPLUNG_MS + 1
        assertEquals(404, einloesenVon("198.51.100.7"))
    }

    private suspend fun ApplicationTestBuilder.einloesenVon(adresse: String): Int = client.post("/v1/rueckholungen/einloesen") {
        contentType(ContentType.Application.Json)
        header("CF-Connecting-IP", adresse)
        setBody(json.encodeToString(RueckholungEinloesen(Zugang.zufall(), Zugang.zufall(), byteArrayOf(1))))
    }.status.value

    private suspend fun ApplicationTestBuilder.koppelnVon(adresse: String): Int = client.post("/v1/kopplungen") {
        contentType(ContentType.Application.Json)
        header("CF-Connecting-IP", adresse)
        setBody(json.encodeToString(KopplungAnlegen(Zugang.zufall())))
    }.status.value

    @Test
    fun hoechstensSechsGeraeteJeKonto() = mitServer { _ ->
        val alex = Handy.erstkonto(client)
        repeat(Speicher.GERAETE_MAX - 1) { Handy.gekoppelt(client, alex) }
        val offen = client.json("POST", "/v1/kopplungen", KopplungAnlegen(Zugang.zufall())).als<KopplungAngelegt>()
        assertEquals(404, client.json("PUT", "/v1/kopplungen/${base64url(offen.kennung)}", KopplungAntwort(byteArrayOf(1)), alex.anmeldung).status.value)
    }
}
