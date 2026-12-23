package de.m3n5ch.rohrpost.kern

import com.sun.net.httpserver.HttpServer
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.Base64
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * Gerät koppeln über das Netz (Paket D2): Ein kleiner Server im Test spielt `/v1/kopplungen` aus docs/SERVER.md,
 * das Handy beantwortet, der PC holt ab und ist danach ein eigenes Gerät desselben Kontos. Nur synthetische Daten.
 */
class KopplungNetzTest {
    private val konto = "0b6f3c1e-7d2a-4f5b-8c9d-0123456789ab"
    private val kennung = ByteArray(32) { (it + 1).toByte() }
    private val b64 = Base64.getEncoder()
    private val b64url = Base64.getUrlEncoder().withoutPadding()

    private var zugang: ByteArray? = null
    private var antwort: ByteArray? = null
    private var antwortVon: String? = null
    private var prekeysHochgeladen = false
    private var entfernt = mutableListOf<String>()
    private var entfernenStatus = 204
    private var hinterlegenStatus = 404
    private var auftragStatus = 401
    private val prekeys = Testserver()
    private var buendelGeben = false
    private var geraeteliste = """{"geraete":[{"geraet":1,"bereit":true,"angelegt":100},{"geraet":2,"bereit":true,"angelegt":200},{"geraet":3,"bereit":false,"angelegt":300}]}"""

    private val http: HttpServer = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
        createContext("/") { x ->
            val pfad = x.requestURI.path
            val koerper = x.requestBody.readBytes().decodeToString()
            fun senden(status: Int, text: String = "") {
                val bytes = text.encodeToByteArray()
                x.responseHeaders.add("Content-Type", "application/json")
                x.sendResponseHeaders(status, if (bytes.isEmpty() && status == 204) -1 else bytes.size.toLong())
                if (bytes.isNotEmpty()) x.responseBody.write(bytes)
                x.close()
            }
            fun feld(name: String) = Regex("\"$name\"\\s*:\\s*\"([^\"]*)\"").find(koerper)!!.groupValues[1]
            val kennungPfad = "/v1/kopplungen/" + b64url.encodeToString(kennung)
            when {
                x.requestMethod == "POST" && pfad == "/v1/kopplungen" -> {
                    zugang = Base64.getDecoder().decode(feld("zugang"))
                    senden(200, """{"kennung":"${b64.encodeToString(kennung)}","gueltigBis":600000}""")
                }
                x.requestMethod == "PUT" && pfad == kennungPfad -> {
                    antwortVon = x.requestHeaders.getFirst("Authorization")
                    antwort = Base64.getDecoder().decode(feld("antwort"))
                    senden(200, """{"geraet":2}""")
                }
                x.requestMethod == "GET" && pfad == kennungPfad ->
                    antwort?.let { senden(200, """{"konto":"$konto","geraet":2,"antwort":"${b64.encodeToString(it)}"}""") } ?: senden(204)
                x.requestMethod == "PUT" && pfad == "/v1/prekeys" -> {
                    prekeysHochgeladen = true
                    val von = Base64.getDecoder().decode(x.requestHeaders.getFirst("Authorization").removePrefix("Basic ")).decodeToString()
                    if (von.startsWith("$konto.2:")) prekeys.registrieren(Geraeteadresse(konto, 2), Prekeypaket.lesen(Base64.getDecoder().decode(feld("paket"))))
                    senden(204)
                }
                x.requestMethod == "GET" && pfad == "/v1/geraete" -> senden(200, geraeteliste)
                buendelGeben && x.requestMethod == "GET" && pfad == "/v1/prekeys/$konto/2" ->
                    senden(200, """{"buendel":"${b64.encodeToString(prekeys.buendel(Geraeteadresse(konto, 2))!!.zuBytes())}"}""")
                x.requestMethod == "POST" && pfad.endsWith("/abmelden") -> senden(hinterlegenStatus)
                x.requestMethod == "GET" && pfad == "/v1/abmeldung" -> senden(auftragStatus)
                x.requestMethod == "DELETE" && pfad.startsWith("/v1/geraete/") -> {
                    if (entfernenStatus == 204) entfernt += pfad.removePrefix("/v1/geraete/")
                    senden(entfernenStatus)
                }
                else -> senden(404, """{"fehler":"unbekannt"}""")
            }
        }
        start()
    }
    private val adresse = "http://127.0.0.1:${http.address.port}"
    private val offen = mutableListOf<Brieftraeger>()

    @AfterTest
    fun aufraeumen() {
        offen.forEach { it.beenden() }
        http.stop(0)
    }

    private var handyAblage = SpeicherAblage()

    private fun handy(): Brieftraeger {
        val ablage = SpeicherAblage().also { handyAblage = it }
        Geraet.einrichten(
            ablage,
            Geraeteadresse(konto, 1),
            mapOf("netz/server" to adresse.encodeToByteArray(), "netz/zugang" to ByteArray(32) { 9 }),
        )
        return Brieftraeger.oeffnen(ablage)!!.also { offen += it }
    }

    private fun gekoppelterPc(): Brieftraeger {
        val handy = handy()
        val sitzung = Brieftraeger.koppeln(SpeicherAblage(), adresse, "Mein PC")
        handy.geraetKoppeln(sitzung.text)
        return assertNotNull(sitzung.warten()).also { offen += it }
    }

    @Test
    fun pcMeldetNurSichSelbstAb() {
        gekoppelterPc().geraetAbmelden()
        assertEquals(listOf("2"), entfernt.toList())
    }

    @Test
    fun abmeldenGelingtAuchWennDerServerDenPcNichtMehrKennt() {
        val pc = gekoppelterPc()
        entfernenStatus = 401
        pc.geraetAbmelden()
    }

    @Test
    fun abmeldenOhneServerWirft() {
        val pc = gekoppelterPc()
        entfernenStatus = 503
        assertEquals(Netzfehlerart.KEIN_NETZ, assertFailsWith<Netzfehler> { pc.geraetAbmelden() }.art)
    }

    @Test
    fun dasHandyMeldetSichSoNichtAb() {
        assertEquals(Netzfehlerart.ABGELEHNT, assertFailsWith<Netzfehler> { handy().geraetAbmelden() }.art)
        assertEquals(emptyList(), entfernt.toList())
    }

    @Test
    fun handyNenntSeinePcsDenNeuestenZuerst() {
        assertEquals(listOf(GekoppelterPc(3, 300, fertig = false), GekoppelterPc(2, 200)), handy().gekoppeltePcs())
    }

    @Test
    fun aeltererServerNenntKeinDatum() {
        geraeteliste = """{"geraete":[{"geraet":1,"bereit":true},{"geraet":2,"bereit":true}]}"""
        assertEquals(listOf(GekoppelterPc(2, null)), handy().gekoppeltePcs())
    }

    @Test
    fun handyMeldetEinenPcAbUndVergisstIhn() {
        val handy = handy()
        handyAblage.schreiben("netz/eigene", ByteArray(12))
        handy.pcAbmelden(2)
        assertEquals(listOf("2"), entfernt.toList())
        assertNull(handyAblage.lesen("netz/eigene"))
        // Den PC gibt es beim Server schon nicht mehr: Ziel erreicht.
        entfernenStatus = 404
        handy.pcAbmelden(2)
    }

    @Test
    fun pcAbmeldenOhneServerWirftUndNurDasHandyDarfEs() {
        val pc = gekoppelterPc()
        val handy = offen.first()
        entfernenStatus = 503
        assertEquals(Netzfehlerart.KEIN_NETZ, assertFailsWith<Netzfehler> { handy.pcAbmelden(2) }.art)
        entfernenStatus = 204
        assertEquals(Netzfehlerart.ABGELEHNT, assertFailsWith<Netzfehler> { pc.pcAbmelden(1) }.art)
        assertEquals(Netzfehlerart.ABGELEHNT, assertFailsWith<Netzfehler> { pc.pcAbmelden(3) }.art)
        assertEquals(Netzfehlerart.ABGELEHNT, assertFailsWith<Netzfehler> { handy.pcAbmelden(1) }.art)
        assertEquals(emptyList(), entfernt.toList())
    }

    @Test
    fun voruebergehenderFehlerBeimHinterlegenMeldetNichtOhneAuftragAb() {
        gekoppelterPc()
        val handy = offen.first()
        buendelGeben = true
        for ((status, art) in listOf(500 to Netzfehlerart.SERVER, 502 to Netzfehlerart.KEIN_NETZ, 429 to Netzfehlerart.SPAETER, 401 to Netzfehlerart.ANMELDEN)) {
            hinterlegenStatus = status
            assertEquals(art, assertFailsWith<Netzfehler> { handy.pcAbmelden(2) }.art)
        }
        assertEquals(emptyList(), entfernt.toList())
        // Danach klappt es noch, mit Auftrag und ohne das einfache Abmelden.
        hinterlegenStatus = 204
        assertEquals(PcAbmeldung.LOESCHT_SICH, handy.pcAbmelden(2))
        assertEquals(emptyList(), entfernt.toList())
    }

    @Test
    fun aeltererServerMeldetOhneAuftragAb() {
        gekoppelterPc()
        buendelGeben = true
        assertEquals(PcAbmeldung.CHATS_BLEIBEN, offen.first().pcAbmelden(2))
        assertEquals(listOf("2"), entfernt.toList())
    }

    @Test
    fun nurEinKlaresNeinDesServersBeendetDasFragen() {
        val pc = gekoppelterPc()
        for (status in listOf(403, 404, 429, 500, 503)) {
            auftragStatus = status
            assertEquals(Loeschauftrag.SPAETER, pc.loeschauftragHolen(), "$status")
        }
        auftragStatus = 401
        assertEquals(Loeschauftrag.NEIN, pc.loeschauftragHolen())
    }

    @Test
    fun pcWirdZweitgeraetDesKontos() {
        val handy = handy()
        val pcAblage = SpeicherAblage()
        val sitzung = Brieftraeger.koppeln(pcAblage, adresse, "Mein PC")
        // Noch nicht gescannt: der Server antwortet 204.
        assertNull(sitzung.warten())
        val protokoll = java.util.concurrent.CopyOnWriteArrayList<Pair<Protokollereignis, Long>>()
        handy.protokollant = Protokollant { e, z -> protokoll += e to z }
        assertEquals(2, handy.geraetKoppeln(sitzung.text))
        // Seit dem Paket „Logging“: Das Koppeln steht im Protokoll, mit Gerätenummer, ohne Kennungen.
        assertEquals(Protokollereignis.KOPPLUNG_BEANTWORTET to 2L, protokoll.first())
        val pc = assertNotNull(sitzung.warten()).also { offen += it }
        assertEquals(Geraeteadresse(konto, 2), pc.adresse)
        assertEquals("Mein PC", pc.eigenerName)
        assertEquals(adresse, pc.server)
        // Der PC hat denselben Identitätsschlüssel wie das Handy und seinen eigenen Zugang.
        assertContentEquals(handy.eigeneIdentitaet, pc.eigeneIdentitaet)
        assertEquals(32, zugang!!.size)
        assertEquals(true, prekeysHochgeladen)
    }

    // Befund beim ersten Test am PC: Das Handy hatte „keine weiteren Geräte“ eine Stunde lang gemerkt und schickte dem PC keine Kopien.
    @Test
    fun handyVergisstGemerkteEigeneGeraete() {
        val handy = handy()
        handyAblage.schreiben("netz/eigene", ByteArray(12))
        val sitzung = Brieftraeger.koppeln(SpeicherAblage(), adresse, "Mein PC")
        handy.geraetKoppeln(sitzung.text)
        assertNull(handyAblage.lesen("netz/eigene"))
    }

    @Test
    fun fremderCodeWirdAbgelehnt() {
        val handy = handy()
        val protokoll = java.util.concurrent.CopyOnWriteArrayList<Pair<Protokollereignis, Long>>()
        handy.protokollant = Protokollant { e, z -> protokoll += e to z }
        erwarteFehler(Fehlerart.UNGUELTIG) { handy.geraetKoppeln("rohrpost-pc:AAAA") }
        assertEquals(Protokollereignis.KOPPLUNG_GESCHEITERT, protokoll.single().first)
        assertEquals("Protokoll: UNGUELTIG", Fehlercode.text(protokoll.single().second))
        erwarteFehler(Fehlerart.UNGUELTIG) { handy.geraetKoppeln(Kopplungscode.zuText(byteArrayOf(2) + ByteArray(100))) }
        assertNull(antwort)
    }

    // Eigenes Format: Version 1, Kennung (32), danach der QR-Inhalt der Kopplungsanfrage.
    @Test
    fun kopplungscodeHatFestesFormat() {
        val qr = ByteArray(81) { (0x40 + it).toByte() }
        val code = Kopplungscode.bauen(kennung, qr)
        assertContentEquals(hex("01") + kennung + qr, code)
        val (k, q) = Kopplungscode.lesen(code)
        assertContentEquals(kennung, k)
        assertContentEquals(qr, q)
        erwarteFehler(Fehlerart.UNGUELTIG) { Kopplungscode.lesen(code.copyOf(33)) }
        // Als Text: Präfix und Base64url, sonst nichts.
        assertEquals("rohrpost-pc:AQECAwQ", Kopplungscode.zuText(byteArrayOf(1, 1, 2, 3, 4)))
        assertContentEquals(code, Kopplungscode.ausText(Kopplungscode.zuText(code)))
        erwarteFehler(Fehlerart.UNGUELTIG) { handy().geraetKoppeln("rohrpost:AQECAwQ") }
        erwarteFehler(Fehlerart.UNGUELTIG) { Kopplungscode.ausText("rohrpost-pc:***") }
        erwarteFehler(Fehlerart.UNGUELTIG) { Kopplungscode.lesen(byteArrayOf(2) + code.copyOfRange(1, code.size)) }
    }
}
