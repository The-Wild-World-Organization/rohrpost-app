package de.m3n5ch.rohrpost.server

import de.m3n5ch.rohrpost.kern.Anhangsstand
import de.m3n5ch.rohrpost.kern.Brieftraeger
import de.m3n5ch.rohrpost.kern.Einladungscode
import de.m3n5ch.rohrpost.kern.Fehlerart
import de.m3n5ch.rohrpost.kern.Geraet
import de.m3n5ch.rohrpost.kern.Nachrichtenart
import de.m3n5ch.rohrpost.kern.Netzfehler
import de.m3n5ch.rohrpost.kern.Netzfehlerart
import de.m3n5ch.rohrpost.kern.Probeart
import de.m3n5ch.rohrpost.kern.Protokollfehler
import de.m3n5ch.rohrpost.kern.Sicherungscode
import de.m3n5ch.rohrpost.kern.SpeicherAblage
import de.m3n5ch.rohrpost.kern.Vertrauen
import de.m3n5ch.rohrpost.kern.Zustand
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsBytes
import io.ktor.http.HttpHeaders
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.HttpStatusCode
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import java.net.ServerSocket
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Sicherung und neues Handy Ende zu Ende (seit M7): Briefträger aus dem Kern gegen den echten Server. Mia
 * sichert, ihr Handy geht verloren, Alex lädt ihr neues Handy mit einer Ersatzeinladung ein, und mit dem
 * Code aus dem Passwortmanager sind Chats und Identität wieder da. Alles synthetisch.
 */
class SicherungTest {
    private val server = Testserver()
    private val port = ServerSocket(0).use { it.localPort }
    private val engine: EmbeddedServer<*, *> =
        embeddedServer(CIO, port = port, host = "127.0.0.1") { rohrpost(server.dienst) }.start(wait = false)
    private val adresse = "http://127.0.0.1:$port"
    private val offen = mutableListOf<Brieftraeger>()
    private val alexAblage = SpeicherAblage()
    private val miaAblage = SpeicherAblage()

    @AfterTest
    fun aufraeumen() {
        offen.forEach { it.beenden() }
        engine.stop(0, 0)
        server.beenden()
    }

    private fun Brieftraeger.merken() = also { offen += it }

    private fun alexUndMia(): Pair<Brieftraeger, Brieftraeger> {
        val alex = Brieftraeger.einrichten(alexAblage, adresse, TESTCODE, "Alex")!!.merken()
        val mia = Brieftraeger.annehmen(miaAblage, Einladungscode.lesen(alex.einladen("Mia").zuText()), "Mia").merken()
        assertTrue(mia.zustellen())
        alex.abholen()
        return alex to mia
    }

    private fun warten(text: String, bedingung: () -> Boolean) {
        val ende = System.currentTimeMillis() + 10_000
        while (System.currentTimeMillis() < ende) {
            if (bedingung()) return
            Thread.sleep(20)
        }
        fail("Nicht eingetreten: $text")
    }

    @Test
    fun neuesHandyZeigtAlteChatsUndSchreibtWeiter() {
        val (alex, mia) = alexUndMia()
        val j = alex.adresse.konto
        val v = mia.adresse.konto
        alex.schreiben(v, "Hallo Mia")
        val foto = ByteArray(50_000) { (it * 7).toByte() }
        val bild = alex.anhangSenden(v, foto.inputStream(), foto.size.toLong(), "image/jpeg")
        assertTrue(alex.zustellen())
        mia.abholen()
        mia.schreiben(j, "Hallo Alex")
        assertTrue(mia.zustellen())
        alex.abholen()

        assertNull(mia.letzteSicherung)
        mia.sichern()
        assertTrue(mia.letzteSicherung != null)
        val code = mia.sicherungscode()
        assertEquals(code, mia.sicherungscode())
        // Beim Server liegt nur Chiffretext
        val datei = server.ordner.resolve("sicherungen").resolve(v).toFile().readBytes()
        assertFalse(String(datei, Charsets.ISO_8859_1).contains("Hallo"))

        // Mias Handy ist weg. Alex lädt das neue ein, Mia tippt nichts, Alex den Code aus dem Passwortmanager.
        val ersatz = Einladungscode.lesen(alex.ersatzEinladen(v).zuText())
        val neu = Brieftraeger.wiederherstellen(SpeicherAblage(), ersatz, Sicherungscode.lesen(code.anzeige)!!).merken()
        assertEquals(v, neu.adresse.konto)
        assertEquals("Mia", neu.eigenerName)
        assertEquals("Alex", neu.verlauf.gespraech(j).name)
        assertEquals(listOf("Hallo Mia", null, "Hallo Alex"), neu.verlauf.nachrichten(j).map { it.text })
        assertEquals(code, neu.sicherungscode())
        warten("Foto wieder geladen") { neu.verlauf.nachricht(j, bild.kennung)?.anhang?.stand == Anhangsstand.DA }
        assertContentEquals(foto, neu.anhangBytes(j, bild.kennung))

        // Das alte Handy ist abgemeldet, beide schreiben weiter, ohne Schlüsselwechsel bei Alex
        assertFailsWith<Netzfehler> { mia.abholen() }
        neu.schreiben(j, "Neues Handy")
        assertTrue(neu.zustellen())
        alex.abholen()
        assertEquals("Neues Handy", alex.verlauf.nachrichten(v).last().text)
        val antwort = alex.schreiben(v, "Willkommen zurück")
        assertTrue(alex.zustellen())
        neu.abholen()
        val angekommen = neu.verlauf.nachricht(j, antwort.kennung)!!
        assertEquals(Nachrichtenart.TEXT, angekommen.art)
        assertEquals("Willkommen zurück", angekommen.text)
        assertEquals(emptyList(), Geraet.oeffnen(alexAblage).schluesselwechsel())
        // Seit dem Paket „Schlüssel prüfen“: Beide bleiben geprüft, das neue Handy hat Alex’ Schlüssel aus dem QR-Code.
        assertEquals(Vertrauen.GEPRUEFT, neu.vertrauen(j))
        assertEquals(Vertrauen.GEPRUEFT, alex.vertrauen(v))
    }

    @Test
    fun falscherCodeLaesstWeitermachen() {
        val (alex, mia) = alexUndMia()
        val v = mia.adresse.konto
        mia.schreiben(alex.adresse.konto, "Vor dem Verlust")
        assertTrue(mia.zustellen())
        mia.sichern()
        val ablage = SpeicherAblage()
        val ersatz = alex.ersatzEinladen(v)
        val fehler = assertFailsWith<Protokollfehler> { Brieftraeger.wiederherstellen(ablage, ersatz, Sicherungscode.neu()) }
        assertEquals(Fehlerart.UNGUELTIG, fehler.art)
        assertTrue(Brieftraeger.wiederherstellungOffen(ablage))
        assertNull(Brieftraeger.oeffnen(ablage))
        // Mit dem richtigen Code geht es weiter, die Einladung braucht es nicht noch einmal
        val neu = Brieftraeger.fortsetzen(ablage, mia.sicherungscode()).merken()
        assertFalse(Brieftraeger.wiederherstellungOffen(ablage))
        assertEquals("Vor dem Verlust", neu.verlauf.nachrichten(alex.adresse.konto).single().text)
        assertEquals(neu.adresse, Brieftraeger.oeffnen(ablage)!!.merken().adresse)
    }

    @Test
    fun ohneSicherungGehtEsMitNeuemSchluesselWeiter() {
        val (alex, mia) = alexUndMia()
        val v = mia.adresse.konto
        val ablage = SpeicherAblage()
        val fehler = assertFailsWith<Netzfehler> { Brieftraeger.wiederherstellen(ablage, alex.ersatzEinladen(v), Sicherungscode.neu()) }
        assertEquals(Netzfehlerart.UNBEKANNT, fehler.art)
        val neu = Brieftraeger.ohneSicherungWeiter(ablage, "Mia").merken()
        assertFalse(Brieftraeger.wiederherstellungOffen(ablage))
        assertEquals("Alex", neu.verlauf.gespraech(alex.adresse.konto).name)
        neu.schreiben(alex.adresse.konto, "Ganz neu")
        assertTrue(neu.zustellen())
        alex.abholen()
        assertEquals("Ganz neu", alex.verlauf.nachrichten(v).last().text)
        // Neuer Schlüssel: Alex sieht den Wechsel
        assertEquals(listOf(v), Geraet.oeffnen(alexAblage).schluesselwechsel())
        // Seit dem Paket „Schlüssel prüfen“: Den neuen Schlüssel belegt der Beleg aus dem QR-Code der Ersatzeinladung,
        // Alex kann ohne „Trotzdem weiterschreiben“ antworten.
        assertEquals(Vertrauen.GEPRUEFT, neu.vertrauen(alex.adresse.konto))
        assertEquals(Vertrauen.GEPRUEFT, alex.vertrauen(v))
        assertContentEquals(neu.eigeneIdentitaet, alex.identitaet(v))
        val antwort = alex.schreiben(v, "Hallo neues Handy")
        assertTrue(alex.zustellen())
        neu.abholen()
        assertEquals("Hallo neues Handy", neu.verlauf.nachricht(alex.adresse.konto, antwort.kennung)!!.text)
    }

    @Test
    fun beiAlexLiegengebliebenesGehtNachDemBelegHinaus() {
        // Seit dem Paket „Schlüssel prüfen“: Alex schreibt, bevor die Vorstellung des neuen Handys da ist. Am neuen
        // Schlüssel scheitert das zuerst, mit dem Beleg gilt er und die Nachricht geht von selbst noch einmal hinaus.
        val (alex, mia) = alexUndMia()
        val v = mia.adresse.konto
        val ablage = SpeicherAblage()
        Brieftraeger.ersatzAnnehmen(ablage, Einladungscode.lesen(alex.ersatzEinladen(v).zuText()))
        val neu = Brieftraeger.ohneSicherungWeiter(ablage, "Mia").merken()
        val frueh = alex.schreiben(v, "Bist du schon da?")
        assertTrue(alex.zustellen())
        assertEquals(Zustand.NICHT_GESENDET, alex.verlauf.nachricht(v, frueh.kennung)!!.zustand)
        assertEquals(Vertrauen.GEAENDERT, alex.vertrauen(v))
        assertTrue(neu.zustellen())
        alex.abholen()
        assertEquals(Vertrauen.GEPRUEFT, alex.vertrauen(v))
        assertTrue(alex.zustellen())
        neu.abholen()
        assertEquals("Bist du schon da?", neu.verlauf.nachricht(alex.adresse.konto, frueh.kennung)!!.text)
    }

    @Test
    fun ohneCodeGleichOhneSicherungWeiter() {
        // M7b: Hat niemand den Code, löst das neue Handy nur die Ersatzeinladung ein und macht neu weiter.
        val (alex, mia) = alexUndMia()
        val v = mia.adresse.konto
        val ersatz = Einladungscode.lesen(alex.ersatzEinladen(v).zuText())
        assertTrue(ersatz.ersatz)
        // Mit einer Ersatzeinladung richtet niemand aus Versehen ein frisches Handy ein
        assertFailsWith<IllegalArgumentException> { Brieftraeger.annehmen(SpeicherAblage(), ersatz, "Mia") }
        val ablage = SpeicherAblage()
        Brieftraeger.ersatzAnnehmen(ablage, ersatz)
        assertTrue(Brieftraeger.wiederherstellungOffen(ablage))
        assertEquals("Alex", Brieftraeger.wiederherstellungVon(ablage))
        assertFailsWith<Netzfehler> { mia.abholen() }
        val neu = Brieftraeger.ohneSicherungWeiter(ablage, "Mia").merken()
        assertNull(Brieftraeger.wiederherstellungVon(ablage))
        neu.schreiben(alex.adresse.konto, "Ohne Code")
        assertTrue(neu.zustellen())
        alex.abholen()
        assertEquals("Ohne Code", alex.verlauf.nachrichten(v).last().text)
    }

    // --- M7d: Alex’ eigenes Handy ersetzen -----------------------------------------------------------------

    @Test
    fun alexNeuesHandyMitErsatzcodeUndNotfallcode() {
        val (alex, mia) = alexUndMia()
        val j = alex.adresse.konto
        val v = mia.adresse.konto
        alexAblage.schreiben("app/darf-einladen", byteArrayOf(1))
        alex.schreiben(v, "Vor dem neuen Handy")
        assertTrue(alex.zustellen())
        mia.abholen()
        alex.sichern(setOf("app/darf-einladen"))
        val code = alex.sicherungscode()

        // Alex’ Handy ist weg. Auf dem Server liegt ein frischer Ersatzcode, Alex tippt ihn wie beim ersten Mal.
        val ablage = SpeicherAblage()
        assertNull(Brieftraeger.einrichten(ablage, adresse, ERSATZTESTCODE, "Alex"))
        assertTrue(Brieftraeger.wiederherstellungOffen(ablage))
        assertTrue(Brieftraeger.wiederherstellungEigentuemer(ablage))
        // Niemand sonst hat den Code: Die App fragt ohne Namen nach dem Notfallcode.
        assertEquals("", Brieftraeger.wiederherstellungVon(ablage))
        assertNull(Brieftraeger.oeffnen(ablage))
        assertFailsWith<Netzfehler> { alex.abholen() }

        val neu = Brieftraeger.fortsetzen(ablage, Sicherungscode.lesen(code.anzeige)!!, setOf("app/darf-einladen")).merken()
        assertFalse(Brieftraeger.wiederherstellungOffen(ablage))
        assertEquals(j, neu.adresse.konto)
        assertEquals("Alex", neu.eigenerName)
        assertContentEquals(byteArrayOf(1), ablage.lesen("app/darf-einladen"))
        assertEquals("Vor dem neuen Handy", neu.verlauf.nachrichten(v).single().text)

        // Mia merkt nichts: kein Schlüsselwechsel, beide schreiben weiter, und Alex lädt weiter ein.
        mia.schreiben(j, "Hallo neues Handy")
        assertTrue(mia.zustellen())
        neu.abholen()
        assertEquals("Hallo neues Handy", neu.verlauf.nachrichten(v).last().text)
        neu.schreiben(v, "Alles wieder da")
        assertTrue(neu.zustellen())
        mia.abholen()
        assertEquals("Alles wieder da", mia.verlauf.nachrichten(j).last().text)
        assertEquals(emptyList(), Geraet.oeffnen(miaAblage).schluesselwechsel())
        neu.einladen("Lina")

        // Der Code ist verbraucht.
        assertFailsWith<Netzfehler> { Brieftraeger.einrichten(SpeicherAblage(), adresse, ERSATZTESTCODE, "Alex") }
    }

    @Test
    fun alexNeuesHandyOhneNotfallcode() {
        val (_, mia) = alexUndMia()
        val ablage = SpeicherAblage()
        assertNull(Brieftraeger.einrichten(ablage, adresse, ERSATZTESTCODE, "Alex"))
        // Keine Sicherung beim Server: Es bleibt offen, weiter geht es mit neuem Schlüssel.
        val fehler = assertFailsWith<Netzfehler> { Brieftraeger.fortsetzen(ablage, Sicherungscode.neu()) }
        assertEquals(Netzfehlerart.UNBEKANNT, fehler.art)
        assertTrue(Brieftraeger.wiederherstellungOffen(ablage))
        val neu = Brieftraeger.ohneSicherungWeiter(ablage, "Alex").merken()
        assertEquals(mia.verlauf.gespraeche().single().konto, neu.adresse.konto)
        // Ohne Einladenden gibt es kein leeres Gespräch, einladen geht weiter.
        assertEquals(emptyList(), neu.verlauf.gespraeche())
        neu.einladen("Lina")
    }

    @Test
    fun nurAngemeldet() = mitServer { _ ->
        assertEquals(HttpStatusCode.Unauthorized, client.get("/v1/sicherung").status)
        assertEquals(HttpStatusCode.Unauthorized, client.put("/v1/sicherung") { setBody(ByteArray(10)) }.status)
        assertEquals(HttpStatusCode.Unauthorized, client.get("/v1/sicherung/anhaenge").status)
        assertEquals(HttpStatusCode.Unauthorized, client.get("/v1/sicherung/anhaenge/" + "0".repeat(64)).status)
    }

    // --- M7c: Anhänge in der Sicherung, Probe ----------------------------------------------------------------

    @Test
    fun anhaengeKommenAusDerSicherungWennDerServerSieNichtMehrHat() {
        val (alex, mia) = alexUndMia()
        val j = alex.adresse.konto
        val v = mia.adresse.konto
        val foto = ByteArray(40_000) { (it * 13).toByte() }
        val bild = alex.anhangSenden(v, foto.inputStream(), foto.size.toLong(), "image/jpeg")
        assertTrue(alex.zustellen())
        mia.abholen()
        warten("Foto bei Mia") { mia.verlauf.nachricht(j, bild.kennung)?.anhang?.stand == Anhangsstand.DA }
        val sprache = ByteArray(9_000) { (it * 3).toByte() }
        val eigene = mia.anhangSenden(j, sprache.inputStream(), sprache.size.toLong(), "audio/aac", dauerMs = 2_000)
        assertTrue(mia.zustellen())

        val bericht = mia.sichern()
        assertEquals(2, bericht.anhaengeGesichert)
        assertEquals(0, bericht.anhaengeFehlen)
        // Noch einmal: nichts Neues hochzuladen, nichts fehlt
        assertEquals(2, mia.sichern().anhaengeGesichert)
        val gesichert = server.ordner.resolve("sicherungen").resolve("$v.anhaenge").toFile().listFiles()!!
        assertEquals(2, gesichert.size)

        // Nach 30 Tagen hat der Server die Anhänge nicht mehr, nur noch die gesicherten.
        server.jetzt += 31L * 24 * 60 * 60 * 1000
        server.dienst.anhaenge.loeschen(server.dienst.speicher.aufraeumen(server.jetzt))

        val neu = Brieftraeger.wiederherstellen(SpeicherAblage(), alex.ersatzEinladen(v), mia.sicherungscode()).merken()
        warten("Foto aus der Sicherung") { neu.verlauf.nachricht(j, bild.kennung)?.anhang?.stand == Anhangsstand.DA }
        assertContentEquals(foto, neu.anhangBytes(j, bild.kennung))
        warten("Eigene Sprachnachricht aus der Sicherung") { neu.verlauf.nachricht(j, eigene.kennung)?.anhang?.stand == Anhangsstand.DA }
        assertContentEquals(sprache, neu.anhangBytes(j, eigene.kennung))
        // Das neue Handy sichert weiter in dieselbe Ablage, ohne doppelt hochzuladen
        assertEquals(2, neu.sichern().anhaengeGesichert)
    }

    @Test
    fun probeErkenntGuteUndKaputteSicherung() {
        val (alex, mia) = alexUndMia()
        val j = alex.adresse.konto
        val v = mia.adresse.konto
        assertEquals(Probeart.KEINE_SICHERUNG, mia.probe().art)
        alex.schreiben(v, "Eins")
        val foto = ByteArray(20_000) { (it * 5).toByte() }
        val bild = alex.anhangSenden(v, foto.inputStream(), foto.size.toLong(), "image/jpeg")
        assertTrue(alex.zustellen())
        mia.abholen()
        warten("Foto bei Mia") { mia.verlauf.nachricht(j, bild.kennung)?.anhang?.stand == Anhangsstand.DA }
        val bericht = mia.sichern()

        val gut = mia.probe()
        assertTrue(gut.ok)
        assertEquals(bericht.zeit, gut.sicherungVon)
        assertEquals(2, gut.nachrichten)
        assertEquals(1, gut.anhaengeGesichert)
        assertEquals(0, gut.anhaengeFehlen)
        assertEquals(Probeart.OK, mia.letzteProbe!!.art)

        // Ein veränderter gesicherter Anhang fällt in der Stichprobe auf
        val datei = server.ordner.resolve("sicherungen").resolve("$v.anhaenge").toFile().listFiles()!!.single()
        val bytes = datei.readBytes()
        bytes[bytes.size / 2] = (bytes[bytes.size / 2].toInt() xor 1).toByte()
        datei.writeBytes(bytes)
        assertEquals(Probeart.ANHANG_KAPUTT, mia.probe().art)
        // Der kaputte ist beim Server gelöscht und fehlt jetzt
        assertFalse(datei.exists())
        val fehlt = mia.probe()
        assertTrue(fehlt.ok)
        assertEquals(1, fehlt.anhaengeFehlen)
        // Die nächste Sicherung lädt ihn wieder hoch
        assertEquals(1, mia.sichern().anhaengeGesichert)
        assertEquals(0, mia.probe().anhaengeFehlen)

        // Die Sicherung eines anderen Codes lässt sich nicht lesen
        val sicherung = server.ordner.resolve("sicherungen").resolve(v).toFile()
        val roh = sicherung.readBytes()
        roh[roh.size - 1] = (roh[roh.size - 1].toInt() xor 1).toByte()
        sicherung.writeBytes(roh)
        assertEquals(Probeart.UNLESBAR, mia.probe().art)
        assertEquals(Probeart.UNLESBAR, mia.letzteProbe!!.art)
    }

    @Test
    fun serverPrueftGesicherteAnhaenge() = mitServer { _ ->
        val handy = Handy.erstkonto(client)
        val inhalt = ByteArray(1000) { it.toByte() }
        val richtig = Speicher.sha256(inhalt).joinToString("") { "%02x".format(it) }
        fun HttpRequestBuilder.an() = header(HttpHeaders.Authorization, handy.anmeldung)
        assertEquals(HttpStatusCode.BadRequest, client.put("/v1/sicherung/anhaenge/" + "a".repeat(64)) { an(); setBody(inhalt) }.status)
        assertEquals(HttpStatusCode.BadRequest, client.put("/v1/sicherung/anhaenge/../x") { an(); setBody(inhalt) }.status.let { if (it == HttpStatusCode.NotFound) HttpStatusCode.BadRequest else it })
        assertEquals(HttpStatusCode.NoContent, client.put("/v1/sicherung/anhaenge/$richtig") { an(); setBody(inhalt) }.status)
        assertEquals(HttpStatusCode.NoContent, client.put("/v1/sicherung/anhaenge/$richtig") { an(); setBody(inhalt) }.status)
        val liste = client.get("/v1/sicherung/anhaenge") { an() }.als<Sicherungsanhaenge>()
        assertEquals(listOf(richtig), liste.anhaenge)
        assertEquals(1000L, liste.belegt)
        assertContentEquals(inhalt, client.get("/v1/sicherung/anhaenge/$richtig") { an() }.bodyAsBytes())
        assertEquals(HttpStatusCode.NoContent, client.delete("/v1/sicherung/anhaenge/$richtig") { an() }.status)
        assertEquals(HttpStatusCode.NotFound, client.get("/v1/sicherung/anhaenge/$richtig") { an() }.status)
        assertEquals(emptyList(), client.get("/v1/sicherung/anhaenge") { an() }.als<Sicherungsanhaenge>().anhaenge)
    }

    // --- M7c: Server aus einer Sicherung zurückgespielt ---------------------------------------------------------

    @Test
    fun nachDemZurueckspielenLadenDieHandysPrekeysNeuUndNichtsGehtVerloren() {
        var uhr = System.currentTimeMillis()
        val alex = Brieftraeger.einrichten(alexAblage, adresse, TESTCODE, "Alex", uhr = { uhr })!!.merken()
        val mia = Brieftraeger.annehmen(SpeicherAblage(), Einladungscode.lesen(alex.einladen("Mia").zuText()), "Mia", uhr = { uhr }).merken()
        assertTrue(mia.zustellen())
        alex.abholen()
        val j = alex.adresse.konto
        val v = mia.adresse.konto
        alex.schreiben(v, "Vorher")
        assertTrue(alex.zustellen())
        mia.abholen()
        val vorher = server.dienst.speicher.vorrat(v, mia.adresse.geraet)
        assertTrue(vorher.first > 0)

        val zurueck = System.currentTimeMillis()
        server.db.wiederhergestellt(zurueck)
        assertEquals(0 to 0, server.dienst.speicher.vorrat(v, mia.adresse.geraet))
        assertTrue(server.dienst.speicher.stand().length == 32)

        // Innerhalb der Stunde fragt das Handy nicht nach, danach lädt es alle Prekeys neu hoch.
        mia.prekeysHochladen()
        assertEquals(0 to 0, server.dienst.speicher.vorrat(v, mia.adresse.geraet))
        uhr += 61L * 60 * 1000
        mia.prekeysHochladen()
        alex.prekeysHochladen()
        val nachher = server.dienst.speicher.vorrat(v, mia.adresse.geraet)
        assertTrue(nachher.first >= vorher.first && nachher.second >= vorher.second, "$vorher $nachher")
        // Einmal reicht: der neue Stand ist gemerkt
        uhr += 61L * 60 * 1000
        mia.prekeysHochladen()
        assertEquals(nachher, server.dienst.speicher.vorrat(v, mia.adresse.geraet))

        // Neue Nachrichten bekommen Kennungen weit über allen alten und kommen an, auch über eine neue Sitzung
        val antwort = mia.schreiben(j, "Nachher")
        assertTrue(mia.zustellen())
        val hoechste = server.db.transaktion { c ->
            c.prepareStatement("SELECT MAX(kennung) FROM nachrichten").use { a -> a.executeQuery().use { it.next(); it.getLong(1) } }
        }
        assertTrue(hoechste >= zurueck * Datenbank.KENNUNG_JE_MS, "$hoechste")
        alex.abholen()
        assertEquals("Nachher", alex.verlauf.nachricht(v, antwort.kennung)?.text)
        // Ein neues Konto baut Sitzungen mit den neu hochgeladenen Prekeys auf
        val lili = Brieftraeger.annehmen(SpeicherAblage(), Einladungscode.lesen(alex.einladen("Lili").zuText()), "Lili").merken()
        assertTrue(lili.zustellen())
        alex.abholen()
        assertEquals("Lili", alex.verlauf.gespraech(lili.adresse.konto).name)
        alex.schreiben(lili.adresse.konto, "Hallo Lili")
        assertTrue(alex.zustellen())
        lili.abholen()
        assertEquals("Hallo Lili", lili.verlauf.nachrichten(j).lastOrNull()?.text)
    }
}
