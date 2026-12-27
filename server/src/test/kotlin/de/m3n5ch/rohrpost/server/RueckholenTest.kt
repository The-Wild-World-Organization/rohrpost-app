package de.m3n5ch.rohrpost.server

import de.m3n5ch.rohrpost.kern.Brieftraeger
import de.m3n5ch.rohrpost.kern.Einladungscode
import de.m3n5ch.rohrpost.kern.Netzfehler
import de.m3n5ch.rohrpost.kern.Netzfehlerart
import de.m3n5ch.rohrpost.kern.Rueckholcode
import de.m3n5ch.rohrpost.kern.RueckholungWartet
import de.m3n5ch.rohrpost.kern.Rueckholstand
import de.m3n5ch.rohrpost.kern.SpeicherAblage
import de.m3n5ch.rohrpost.kern.Vertrauen
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import java.io.IOException
import java.net.ServerSocket
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail
import okhttp3.OkHttpClient

/**
 * Konto zurückholen per Link: Mia hat ein neues Handy, Alex schickt ihr einen Link, beide vergleichen die Zahl, Alex gibt
 * frei. Briefträger aus dem Kern gegen den echten Server. Alles synthetisch.
 */
class RueckholenTest {
    private val server = Testserver()
    private val port = ServerSocket(0).use { it.localPort }
    private val engine: EmbeddedServer<*, *> =
        embeddedServer(CIO, port = port, host = "127.0.0.1") { rohrpost(server.dienst) }.start(wait = false)
    private val adresse = "http://127.0.0.1:$port"
    private val offen = mutableListOf<Brieftraeger>()

    @AfterTest
    fun aufraeumen() {
        offen.forEach { it.beenden() }
        engine.stop(0, 0)
        server.beenden()
    }

    private fun Brieftraeger.merken() = also { offen += it }

    private fun alexUndMia(): Pair<Brieftraeger, Brieftraeger> {
        val alex = Brieftraeger.einrichten(SpeicherAblage(), adresse, TESTCODE, "Alex")!!.merken()
        val mia = Brieftraeger.annehmen(SpeicherAblage(), Einladungscode.lesen(alex.einladen("Mia").zuText()), "Mia").merken()
        assertTrue(mia.zustellen())
        alex.abholen()
        assertTrue(alex.zustellen())
        mia.abholen()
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

    /** Öffnet [code] auf einem neuen Handy, liefert seine Ablage und die Zahl. */
    private fun oeffnen(code: Rueckholcode): Pair<SpeicherAblage, String> {
        val ablage = SpeicherAblage()
        Brieftraeger.rueckholen(ablage, Rueckholcode.lesen(code.zuText()))
        assertTrue(Brieftraeger.rueckholenOffen(ablage))
        return ablage to assertIs<Rueckholstand.Wartet>(Brieftraeger.rueckholenAbholen(ablage)).zahl
    }

    @Test
    fun freigabeHoltDasKontoMitSchluesselUndChatsZurueck() {
        val (alex, mia) = alexUndMia()
        alex.pushToken("push-token-alex-erfunden-0123")
        val v = mia.adresse.konto
        val a = alex.adresse.konto
        mia.schreiben(a, "Vor dem Verlust")
        assertTrue(mia.zustellen())
        alex.abholen()
        mia.sichern()

        val link = alex.rueckhollinkAnlegen(v)
        assertEquals(link.nummer, alex.rueckhollink(v)?.nummer)
        assertTrue(alex.rueckholanfragen().isEmpty())
        val (ablage, zahl) = oeffnen(link.code)
        assertEquals("Alex", Brieftraeger.rueckholenVon(ablage))
        warten("Push an Alex") { server.push.gesendet.any { it.first == "push-token-alex-erfunden-0123" && it.second == mapOf("m" to "1") } }

        val anfrage = alex.rueckholanfragen().single()
        assertEquals(v, anfrage.konto)
        assertEquals(zahl, anfrage.zahl)
        assertNull(alex.rueckhollink(v), "Ein geöffneter Link lässt sich nicht noch einmal schicken")

        // Ohne Freigabe bleibt das alte Handy angemeldet
        assertIs<Rueckholstand.Wartet>(Brieftraeger.rueckholenAbholen(ablage))
        mia.abholen()

        alex.rueckholungFreigeben(anfrage)
        assertTrue(alex.rueckholanfragen().isEmpty())
        mia.abholen()
        assertIs<Rueckholstand.Freigegeben>(Brieftraeger.rueckholenAbholen(ablage))
        assertFalse(Brieftraeger.rueckholenOffen(ablage))
        assertTrue(Brieftraeger.wiederherstellungOffen(ablage))
        assertEquals("Alex", Brieftraeger.wiederherstellungVon(ablage))
        assertFalse(Brieftraeger.wiederherstellungEigentuemer(ablage))
        assertFailsWith<Netzfehler> { mia.abholen() }

        val neu = Brieftraeger.fortsetzen(ablage, mia.sicherungscode()).merken()
        assertEquals(v, neu.adresse.konto)
        assertTrue(neu.verlauf.nachrichten(a).any { it.text == "Vor dem Verlust" })
        // Derselbe Schlüssel wie vorher, also bleibt auf beiden Seiten geprüft, was es vorher war
        assertEquals(Vertrauen.GEPRUEFT, neu.vertrauen(a))
        neu.schreiben(a, "Neues Handy")
        assertTrue(neu.zustellen())
        alex.abholen()
        assertEquals("Neues Handy", alex.verlauf.nachrichten(v).last().text)
        assertEquals(Vertrauen.GEPRUEFT, alex.vertrauen(v))
    }

    @Test
    fun ohneNotfallcodeGiltDasNeueHandyNichtAlsGeprueft() {
        val (alex, mia) = alexUndMia()
        val v = mia.adresse.konto
        val a = alex.adresse.konto
        assertEquals(Vertrauen.GEPRUEFT, alex.vertrauen(v))
        val (ablage, _) = oeffnen(alex.rueckhollinkAnlegen(v).code)
        alex.rueckholungFreigeben(alex.rueckholanfragen().single())
        assertIs<Rueckholstand.Freigegeben>(Brieftraeger.rueckholenAbholen(ablage))
        val neu = Brieftraeger.ohneSicherungWeiter(ablage, "Mia").merken()
        assertEquals(Vertrauen.UNGEPRUEFT, neu.vertrauen(a))
        assertTrue(neu.zustellen())
        alex.abholen()
        assertEquals(Vertrauen.GEAENDERT, alex.vertrauen(v))
    }

    @Test
    fun linkGiltNurEinmal() {
        val (alex, mia) = alexUndMia()
        val code = alex.rueckhollinkAnlegen(mia.adresse.konto).code
        val (_, fremd) = oeffnen(code)
        val zweites = SpeicherAblage()
        Brieftraeger.rueckholen(zweites, code)
        assertIs<Rueckholstand.LinkUngueltig>(Brieftraeger.rueckholenAbholen(zweites))
        assertTrue(zweites.schluessel("").isEmpty())
        val anfrage = alex.rueckholanfragen().single()
        assertEquals(fremd, anfrage.zahl)
        alex.rueckholungAblehnen(anfrage.nummer)
        mia.abholen()
    }

    @Test
    fun verloreneAntwortVerbrauchtDenLinkNicht() {
        val (alex, mia) = alexUndMia()
        val (ablage, zahl) = oeffnen(alex.rueckhollinkAnlegen(mia.adresse.konto).code)
        // Als wäre die Antwort des Servers nie angekommen: Das Handy meldet sich mit derselben Kennung noch einmal
        ablage.loeschen("rueckholen/gemeldet")
        assertEquals(zahl, assertIs<Rueckholstand.Wartet>(Brieftraeger.rueckholenAbholen(ablage)).zahl)
        assertEquals(zahl, alex.rueckholanfragen().single().zahl)
    }

    @Test
    fun zurueckgezogenerAbgelaufenerUndErsetzterLinkGehtNicht() {
        val (alex, mia) = alexUndMia()
        val v = mia.adresse.konto
        fun ungueltig(code: Rueckholcode) {
            val ablage = SpeicherAblage()
            Brieftraeger.rueckholen(ablage, code)
            assertIs<Rueckholstand.LinkUngueltig>(Brieftraeger.rueckholenAbholen(ablage))
        }
        val erster = alex.rueckhollinkAnlegen(v)
        val zweiter = alex.rueckhollinkAnlegen(v)
        ungueltig(erster.code)
        alex.rueckholungAblehnen(zweiter.nummer)
        assertNull(alex.rueckhollink(v))
        ungueltig(zweiter.code)
        val dritter = alex.rueckhollinkAnlegen(v)
        assertEquals(server.jetzt + RUECKHOLLINK_MS, dritter.gueltigBis)
        server.jetzt += RUECKHOLLINK_MS + 1
        ungueltig(dritter.code)
        server.dienst.speicher.aufraeumen(server.jetzt)
        mia.abholen()
    }

    @Test
    fun ablehnenLaesstDasAlteHandyInRuhe() {
        val (alex, mia) = alexUndMia()
        val (ablage, _) = oeffnen(alex.rueckhollinkAnlegen(mia.adresse.konto).code)
        alex.rueckholungAblehnen(alex.rueckholanfragen().single().nummer)
        assertIs<Rueckholstand.Abgelehnt>(Brieftraeger.rueckholenAbholen(ablage))
        assertTrue(ablage.schluessel("").isEmpty())
        mia.abholen()
    }

    @Test
    fun geoeffneteAnfrageWartetEinenTag() {
        val (alex, mia) = alexUndMia()
        val (ablage, _) = oeffnen(alex.rueckhollinkAnlegen(mia.adresse.konto).code)
        server.jetzt += RUECKHOLLINK_MS * 2
        assertNotNull(alex.rueckholanfragen().singleOrNull())
        server.jetzt += RUECKHOLANFRAGE_MS
        assertTrue(alex.rueckholanfragen().isEmpty())
        assertIs<Rueckholstand.Abgelehnt>(Brieftraeger.rueckholenAbholen(ablage))
    }

    @Test
    fun ohneDasGeheimnisAusDemLinkGibtEsNichtsFreizugeben() {
        val (alex, mia) = alexUndMia()
        val speicher = server.dienst.speicher
        val nummer = alex.rueckhollinkAnlegen(mia.adresse.konto).nummer
        // Ein Server, der sich selbst eine Anfrage ausdenkt, hier unter der Nummer des echten Links
        server.db.transaktion { v ->
            v.prepareStatement("UPDATE rueckholungen SET kennung = ?, daten = ?, eingang = ? WHERE nummer = ?").use {
                it.setBytes(1, ByteArray(32) { 7 })
                it.setBytes(2, ByteArray(120) { 9 })
                it.setLong(3, server.jetzt)
                it.setLong(4, nummer)
                it.executeUpdate()
            }
        }
        assertEquals(1, speicher.rueckholungen(server.jetzt).size)
        assertTrue(alex.rueckholanfragen().isEmpty())
    }

    @Test
    fun nurDerEigentuemerVerschicktUndGibtFrei() {
        val (alex, mia) = alexUndMia()
        val fehler = assertFailsWith<Netzfehler> { mia.rueckhollinkAnlegen(alex.adresse.konto) }
        assertEquals(Netzfehlerart.ABGELEHNT, fehler.art)
        val nummer = alex.rueckhollinkAnlegen(mia.adresse.konto).nummer
        assertEquals(Netzfehlerart.ABGELEHNT, assertFailsWith<Netzfehler> { mia.rueckholungAblehnen(nummer) }.art)
        assertFailsWith<IllegalArgumentException> { alex.rueckhollinkAnlegen(alex.adresse.konto) }
    }

    @Test
    fun hoechstensZwanzigOffeneLinks() {
        val speicher = server.dienst.speicher
        fun anlegen(i: Int) = speicher.rueckholungAnlegen(ByteArray(32) { i.toByte() }, server.jetzt, server.jetzt + 1000)
        val nummern = (1..Speicher.RUECKHOLUNGEN_MAX).map { assertNotNull(anlegen(it)) }
        assertNotEquals(nummern[0], nummern[1])
        assertNull(anlegen(99))
        assertEquals(Speicher.Freigabe.OK, speicher.rueckholungLoeschen(nummern[0]))
        assertNotNull(anlegen(99))
    }

    /** Die Antwort auf die Freigabe ging verloren, der Eigentümer sieht einen Fehler und lehnt dann doch ab. */
    @Test
    fun ablehnenNimmtEineFreigabeZurueckDieNochNiemandEingeloestHat() {
        val (alex, mia) = alexUndMia()
        val (ablage, _) = oeffnen(alex.rueckhollinkAnlegen(mia.adresse.konto).code)
        val anfrage = alex.rueckholanfragen().single()
        alex.rueckholungFreigeben(anfrage)
        assertEquals(1, einladungen())
        alex.rueckholungAblehnen(anfrage.nummer)
        assertEquals(0, einladungen(), "Die Ersatzeinladung ist mit zurückgenommen")
        assertIs<Rueckholstand.Abgelehnt>(Brieftraeger.rueckholenAbholen(ablage))
        mia.abholen()
    }

    @Test
    fun ablehnenNachDemEinloesenSagtDassEsZuSpaetIst() {
        val (alex, mia) = alexUndMia()
        val (ablage, _) = oeffnen(alex.rueckhollinkAnlegen(mia.adresse.konto).code)
        val anfrage = alex.rueckholanfragen().single()
        alex.rueckholungFreigeben(anfrage)
        assertIs<Rueckholstand.Freigegeben>(Brieftraeger.rueckholenAbholen(ablage))
        assertEquals(Netzfehlerart.ZU_SPAET, assertFailsWith<Netzfehler> { alex.rueckholungAblehnen(anfrage.nummer) }.art)
        // Ein neuer Link geht trotzdem, der alte ist ja erledigt
        assertNotNull(alex.rueckhollinkAnlegen(mia.adresse.konto))
    }

    @Test
    fun freigebenDarfWiederholtWerden() {
        val (alex, mia) = alexUndMia()
        val (ablage, _) = oeffnen(alex.rueckhollinkAnlegen(mia.adresse.konto).code)
        val anfrage = alex.rueckholanfragen().single()
        alex.rueckholungFreigeben(anfrage)
        alex.rueckholungFreigeben(anfrage)
        assertIs<Rueckholstand.Freigegeben>(Brieftraeger.rueckholenAbholen(ablage))
        assertEquals(0, einladungen(), "Auch die Einladung aus dem zweiten Versuch gilt nicht mehr")
    }

    /** Ein freigegebenes Handy war aus, inzwischen kam ein anderes an die Reihe: Das erste nimmt das Konto nicht mehr weg. */
    @Test
    fun neuerLinkNimmtEineAlteFreigabeZurueck() {
        val (alex, mia) = alexUndMia()
        val v = mia.adresse.konto
        val (erstes, _) = oeffnen(alex.rueckhollinkAnlegen(v).code)
        alex.rueckholungFreigeben(alex.rueckholanfragen().single())
        val (zweites, _) = oeffnen(alex.rueckhollinkAnlegen(v).code)
        assertIs<Rueckholstand.Abgelehnt>(Brieftraeger.rueckholenAbholen(erstes))
        alex.rueckholungFreigeben(alex.rueckholanfragen().single())
        assertIs<Rueckholstand.Freigegeben>(Brieftraeger.rueckholenAbholen(zweites))
    }

    @Test
    fun eingeloestVerfallenAlleAnderenErsatzeinladungenDesKontos() {
        val (alex, mia) = alexUndMia()
        val v = mia.adresse.konto
        val alterCode = alex.ersatzEinladen(v)
        val fuerNeue = alex.einladen("Bob")
        val (ferne, _) = oeffnen(alex.rueckhollinkAnlegen(v).code)
        alex.rueckholungFreigeben(alex.rueckholanfragen().single())
        val vorOrt = SpeicherAblage()
        Brieftraeger.ersatzAnnehmen(vorOrt, alex.ersatzEinladen(v))
        // Weder die ferne Freigabe noch ein früher gezeigter QR-Code holen das Konto wieder weg
        assertIs<Rueckholstand.Abgelehnt>(Brieftraeger.rueckholenAbholen(ferne))
        assertEquals(Netzfehlerart.ABGELEHNT, assertFailsWith<Netzfehler> { Brieftraeger.ersatzAnnehmen(SpeicherAblage(), alterCode) }.art)
        Brieftraeger.ohneSicherungWeiter(vorOrt, "Mia").merken().abholen()
        // Einladungen für andere bleiben
        Brieftraeger.annehmen(SpeicherAblage(), Einladungscode.lesen(fuerNeue.zuText()), "Bob").merken()
    }

    @Test
    fun verloreneAntwortBeimEinloesenVerliertDasKontoNicht() {
        val (alex, mia) = alexUndMia()
        val (ablage, _) = oeffnen(alex.rueckhollinkAnlegen(mia.adresse.konto).code)
        alex.rueckholungFreigeben(alex.rueckholanfragen().single())
        // Der Server richtet das Konto neu ein, seine Antwort kommt nie an
        val abgerissen = OkHttpClient.Builder().addInterceptor { kette ->
            val antwort = kette.proceed(kette.request())
            if (kette.request().url.encodedPath == "/v1/konten") {
                antwort.close()
                throw IOException("Abgerissen")
            }
            antwort
        }.build()
        assertEquals(Netzfehlerart.KEIN_NETZ, assertFailsWith<Netzfehler> { Brieftraeger.rueckholenAbholen(ablage, client = abgerissen) }.art)
        assertFailsWith<Netzfehler> { mia.abholen() }
        // Abbrechen würde das Konto jetzt auf keinem Handy lassen
        assertFalse(Brieftraeger.rueckholenAbbrechen(ablage))
        assertIs<Rueckholstand.Freigegeben>(Brieftraeger.rueckholenAbholen(ablage))
        val neu = Brieftraeger.ohneSicherungWeiter(ablage, "Mia").merken()
        assertEquals(mia.adresse.konto, neu.adresse.konto)
        assertEquals(1, neu.adresse.geraet)
        neu.abholen()
    }

    /** Nur wer die Einladung und den Zugang des neuen Handys hat, darf das Einlösen wiederholen. */
    @Test
    fun einloesenWiederholenGehtNurMitDemselbenZugang() {
        val (alex, mia) = alexUndMia()
        val speicher = server.dienst.speicher
        val code = ByteArray(32) { 1 }
        val zugang = ByteArray(32) { 2 }
        val bis = server.jetzt + 1000
        assertTrue(speicher.einladungAnlegen(alex.adresse.konto, mia.adresse.konto, code, bis))
        val nummer = assertNotNull(speicher.rueckholungAnlegen(ByteArray(32) { 3 }, server.jetzt, bis))
        assertNotNull(speicher.rueckholungEinloesen(ByteArray(32) { 3 }, ByteArray(32) { 4 }, byteArrayOf(1), server.jetzt, bis))
        assertEquals(Speicher.Freigabe.OK, speicher.rueckholungBeantworten(nummer, byteArrayOf(1), code, alex.adresse.konto, server.jetzt))
        val ergebnis = mia.adresse.konto to alex.adresse.konto
        assertEquals(ergebnis, speicher.einladungEinloesen(code, zugang, server.jetzt))
        assertEquals(ergebnis, speicher.einladungEinloesen(code, zugang, server.jetzt))
        assertNull(speicher.einladungEinloesen(code, ByteArray(32) { 5 }, server.jetzt))
        assertNull(speicher.einladungEinloesen(ByteArray(32) { 6 }, zugang, server.jetzt))
    }

    /** Ablehnen und Einlösen im selben Moment: Nie meldet „abgelehnt“, wer das Konto gerade verliert, und nie gehen beide leer aus. */
    @Test
    fun ablehnenUndEinloesenZugleichWidersprechenSichNicht() {
        val (alex, mia) = alexUndMia()
        val speicher = server.dienst.speicher
        repeat(30) { i ->
            fun wert(art: Int) = ByteArray(32) { n -> if (n == 0) i.toByte() else art.toByte() }
            val bis = server.jetzt + 1000
            assertTrue(speicher.einladungAnlegen(alex.adresse.konto, mia.adresse.konto, wert(1), bis))
            val nummer = assertNotNull(speicher.rueckholungAnlegen(wert(2), server.jetzt, bis))
            assertNotNull(speicher.rueckholungEinloesen(wert(2), wert(3), byteArrayOf(1), server.jetzt, bis))
            assertEquals(Speicher.Freigabe.OK, speicher.rueckholungBeantworten(nummer, byteArrayOf(1), wert(1), alex.adresse.konto, server.jetzt))
            var eingeloest: Pair<String, String>? = null
            val start = CountDownLatch(1)
            val neu = thread {
                start.await()
                eingeloest = speicher.einladungEinloesen(wert(1), wert(4), server.jetzt)
            }
            start.countDown()
            val abgelehnt = speicher.rueckholungLoeschen(nummer)
            neu.join()
            assertEquals(if (eingeloest == null) Speicher.Freigabe.OK else Speicher.Freigabe.ZU_SPAET, abgelehnt)
        }
    }

    @Test
    fun neuerLinkWeistEinWartendesHandyNichtStillAb() {
        val (alex, mia) = alexUndMia()
        val v = mia.adresse.konto
        val (ablage, zahl) = oeffnen(alex.rueckhollinkAnlegen(v).code)
        // Auch wenn dieses Handy von der Anfrage noch gar nichts wusste
        assertFailsWith<RueckholungWartet> { alex.rueckhollinkAnlegen(v) }
        assertEquals(zahl, alex.rueckholanfragen().single().zahl)
        assertIs<Rueckholstand.Wartet>(Brieftraeger.rueckholenAbholen(ablage))
    }

    private fun einladungen(): Int = server.db.transaktion { v ->
        v.prepareStatement("SELECT COUNT(*) FROM einladungen").use { a -> a.executeQuery().use { it.next(); it.getInt(1) } }
    }

    /** In einer zurückgespielten Sicherung des Servers kann ein Link stehen, der inzwischen eingelöst ist. */
    @Test
    fun zurueckgespielterServerKenntKeineLinksMehr() {
        val speicher = server.dienst.speicher
        fun anlegen(i: Int) = speicher.rueckholungAnlegen(ByteArray(32) { i.toByte() }, server.jetzt, server.jetzt + 1000)
        repeat(Speicher.RUECKHOLUNGEN_MAX) { assertNotNull(anlegen(it)) }
        assertNull(anlegen(99))
        server.db.wiederhergestellt(server.jetzt)
        assertNotNull(anlegen(0))
    }
}
