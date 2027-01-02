package de.m3n5ch.rohrpost.server

import de.m3n5ch.rohrpost.kern.Anhangsstand
import de.m3n5ch.rohrpost.kern.Brieftraeger
import de.m3n5ch.rohrpost.kern.Einladungscode
import de.m3n5ch.rohrpost.kern.Fehlerart
import de.m3n5ch.rohrpost.kern.Netzfehler
import de.m3n5ch.rohrpost.kern.Netzfehlerart
import de.m3n5ch.rohrpost.kern.OrdnerAnhangsablage
import de.m3n5ch.rohrpost.kern.Protokollfehler
import de.m3n5ch.rohrpost.kern.Sicherungscode
import de.m3n5ch.rohrpost.kern.SpeicherAblage
import de.m3n5ch.rohrpost.kern.Vertrauen
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import java.io.ByteArrayOutputStream
import java.net.ServerSocket
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

/** Chats als Datei Ende zu Ende (Paket „Chats als Datei“): speichern, auf ein neues oder laufendes Handy holen. Alles synthetisch. */
class SicherungsdateiTest {
    private val server = Testserver()
    private val port = ServerSocket(0).use { it.localPort }
    private val engine: EmbeddedServer<*, *> =
        embeddedServer(CIO, port = port, host = "127.0.0.1") { rohrpost(server.dienst) }.start(wait = false)
    private val adresse = "http://127.0.0.1:$port"
    private val offen = mutableListOf<Brieftraeger>()
    private val foto = ByteArray(50_000) { (it * 7).toByte() }
    private val sprache = ByteArray(9_000) { (it * 3).toByte() }

    @AfterTest
    fun aufraeumen() {
        offen.forEach { it.beenden() }
        engine.stop(0, 0)
        server.beenden()
    }

    private fun Brieftraeger.merken() = also { offen += it }

    private fun warten(text: String, bedingung: () -> Boolean) {
        val ende = System.currentTimeMillis() + 10_000
        while (System.currentTimeMillis() < ende) {
            if (bedingung()) return
            Thread.sleep(20)
        }
        fail("Nicht eingetreten: $text")
    }

    private val alex = Brieftraeger.einrichten(SpeicherAblage(), adresse, TESTCODE, "Alex")!!.merken()
    private val j = alex.adresse.konto
    private val mia = Brieftraeger.annehmen(SpeicherAblage(), Einladungscode.lesen(alex.einladen("Mia").zuText()), "Mia").merken()
    private val v = mia.adresse.konto

    /** Text hin und her, ein Foto von Alex, eine Sprachnachricht von Mia, beides liegt auf Mias Handy. */
    private fun chat(): Pair<String, String> {
        assertTrue(mia.zustellen())
        alex.abholen()
        alex.schreiben(v, "Hallo Mia")
        val bild = alex.anhangSenden(v, foto.inputStream(), foto.size.toLong(), "image/jpeg")
        assertTrue(alex.zustellen())
        mia.abholen()
        val eigene = mia.anhangSenden(j, sprache.inputStream(), sprache.size.toLong(), "audio/aac", dauerMs = 2_000)
        assertTrue(mia.zustellen())
        warten("Foto bei Mia") { stand(mia, bild.kennung.toString()) == Anhangsstand.DA }
        return bild.kennung.toString() to eigene.kennung.toString()
    }

    private fun nachricht(b: Brieftraeger, kennung: String) = b.verlauf.nachrichten(j).first { it.kennung.toString() == kennung }

    private fun stand(b: Brieftraeger, kennung: String) = nachricht(b, kennung).anhang?.stand

    private fun datei(b: Brieftraeger): ByteArray {
        val aus = ByteArrayOutputStream()
        b.inDateiSichern(aus)
        return aus.toByteArray()
    }

    /** Der Server hat keine Anhänge mehr, weder die verschickten noch gesicherte. */
    private fun serverVergisstAnhaenge() {
        server.jetzt += 31L * 24 * 60 * 60 * 1000
        server.dienst.anhaenge.loeschen(server.dienst.speicher.aufraeumen(server.jetzt))
        assertFalse(server.ordner.resolve("sicherungen").resolve("$v.anhaenge").toFile().exists())
    }

    @Test
    fun dateiEnthaeltAllesNurVerschluesselt() {
        chat()
        assertTrue(mia.dateigroesse() > foto.size + sprache.size)
        val aus = ByteArrayOutputStream()
        var zuletzt = 0L to 0L
        val bericht = mia.inDateiSichern(aus) { bisher, gesamt ->
            assertTrue(bisher >= zuletzt.first && bisher <= gesamt)
            zuletzt = bisher to gesamt
        }
        assertEquals(listOf(3, 2, 0), listOf(bericht.nachrichten, bericht.anhaenge, bericht.anhaengeFehlen))
        assertEquals(zuletzt.second, zuletzt.first)
        assertTrue(Brieftraeger.istSicherungsdatei(aus.toByteArray().inputStream()))
        assertFalse(String(aus.toByteArray(), Charsets.ISO_8859_1).contains("Hallo"))
        // An den Server ging dabei nichts.
        assertFalse(server.ordner.resolve("sicherungen").resolve(v).toFile().exists())
        assertNull(mia.letzteSicherung)
        assertNull(mia.letzteDatei)
        mia.dateiVermerken()
        assertTrue(mia.letzteDatei != null)
    }

    @Test
    fun neuesHandyNurMitDerDatei() {
        val (bild, eigene) = chat()
        val datei = datei(mia)
        val code = mia.sicherungscode()
        serverVergisstAnhaenge()

        val ablage = SpeicherAblage()
        // Ohne Datei geht es nicht weiter, der Server hat keine Sicherung.
        val fehler = assertFailsWith<Netzfehler> { Brieftraeger.wiederherstellen(ablage, alex.ersatzEinladen(v), code) }
        assertEquals(Netzfehlerart.UNBEKANNT, fehler.art)
        // Falscher Code: nichts geschieht.
        assertEquals(
            Fehlerart.UNGUELTIG,
            assertFailsWith<Protokollfehler> { Brieftraeger.fortsetzen(ablage, Sicherungscode.neu(), datei = { datei.inputStream() }) }.art,
        )
        assertTrue(Brieftraeger.wiederherstellungOffen(ablage))

        val neu = Brieftraeger.fortsetzen(ablage, code, datei = { datei.inputStream() }).merken()
        assertEquals("Mia", neu.eigenerName)
        val bericht = neu.ausDateiEinspielen({ datei.inputStream() })
        assertEquals(listOf(0, 0), listOf(bericht.nachrichten, bericht.anhaengeFehlen))
        assertFalse(bericht.abgeschnitten)
        assertEquals(Anhangsstand.DA, stand(neu, bild))
        assertContentEquals(foto, neu.anhangBytes(j, nachricht(neu, bild).kennung))
        assertContentEquals(sprache, neu.anhangBytes(j, nachricht(neu, eigene).kennung))
        // Das Laden vom Server lief daneben und scheiterte, das ändert nichts mehr.
        assertEquals(Anhangsstand.DA, stand(neu, bild))
        assertEquals(Anhangsstand.DA, stand(neu, eigene))
        neu.schreiben(j, "Neues Handy")
        assertTrue(neu.zustellen())
        alex.abholen()
        // Das neue Handy schickt auch die Sprachnachricht noch einmal, die niemand bestätigt hat. Sie hat Nachrang, je nach
        // Tempo kommt sie vor oder nach dem Text an.
        val beiAlex = alex.verlauf.nachrichten(v)
        assertEquals(1, beiAlex.count { it.text == "Neues Handy" })
        assertEquals(1, beiAlex.count { it.kennung.toString() == eigene })
        assertEquals(Vertrauen.GEPRUEFT, alex.vertrauen(v))
    }

    @Test
    fun neuererStandVomServerGehtVorDieDateiFuelltAuf() {
        val (bild, _) = chat()
        val datei = datei(mia)
        val code = mia.sicherungscode()
        alex.schreiben(v, "Nach der Datei")
        assertTrue(alex.zustellen())
        mia.abholen()
        mia.sichern()
        val neu = Brieftraeger.wiederherstellen(SpeicherAblage(), alex.ersatzEinladen(v), code).merken()
        assertEquals(0, neu.ausDateiEinspielen({ datei.inputStream() }).nachrichten)
        assertEquals("Nach der Datei", neu.verlauf.nachrichten(j).last().text)
        assertEquals(Anhangsstand.DA, stand(neu, bild))
        // Auch gleich beim Zurückholen gilt der Server.
        val nochmal = SpeicherAblage()
        assertFailsWith<Protokollfehler> { Brieftraeger.wiederherstellen(nochmal, alex.ersatzEinladen(v), Sicherungscode.neu()) }
        val zweites = Brieftraeger.fortsetzen(nochmal, code, datei = { datei.inputStream() }).merken()
        assertEquals("Nach der Datei", zweites.verlauf.nachrichten(j).last().text)
    }

    @Test
    fun laufendesHandyMitNeuemCodeHoltAlteChatsDazu() {
        val (bild, eigene) = chat()
        val datei = datei(mia)
        val alterCode = mia.sicherungscode()
        serverVergisstAnhaenge()
        // Ohne Code weitergemacht: neue Identität, leere Chats. Später findet sich die Datei doch noch.
        val ablage = SpeicherAblage()
        Brieftraeger.ersatzAnnehmen(ablage, alex.ersatzEinladen(v))
        val neu = Brieftraeger.ohneSicherungWeiter(ablage, "Mia neu").merken()
        val dazwischen = neu.schreiben(j, "Schon neu geschrieben")
        assertNotEquals(alterCode, neu.sicherungscode())

        val vorher = neu.verlauf.nachrichten(j).map { it.text }
        assertEquals(Fehlerart.UNGUELTIG, assertFailsWith<Protokollfehler> { neu.ausDateiEinspielen({ datei.inputStream() }) }.art)
        assertEquals(vorher, neu.verlauf.nachrichten(j).map { it.text })

        val code = neu.sicherungscode()
        val bericht = neu.ausDateiEinspielen({ datei.inputStream() }, alterCode)
        assertEquals(listOf(3, 2, 0), listOf(bericht.nachrichten, bericht.anhaenge, bericht.anhaengeFehlen))
        assertEquals(listOf("Hallo Mia", null, null, "Schon neu geschrieben"), neu.verlauf.nachrichten(j).map { it.text })
        assertContentEquals(foto, neu.anhangBytes(j, nachricht(neu, bild).kennung))
        assertContentEquals(sprache, neu.anhangBytes(j, nachricht(neu, eigene).kennung))
        // Name, Code und die neue Nachricht dieses Handys bleiben.
        assertEquals("Mia neu", neu.eigenerName)
        assertEquals(code, neu.sicherungscode())
        assertEquals(dazwischen.kennung, neu.verlauf.nachrichten(j).last().kennung)
        // Noch einmal: nichts doppelt.
        val zweites = neu.ausDateiEinspielen({ datei.inputStream() }, alterCode)
        assertEquals(listOf(0, 0, 0), listOf(zweites.nachrichten, zweites.anhaenge, zweites.anhaengeFehlen))
        assertEquals(4, neu.verlauf.nachrichten(j).size)
    }

    @Test
    fun geloeschtesBleibtGeloescht() {
        chat()
        val datei = datei(mia)
        val hallo = mia.verlauf.nachrichten(j).first { it.text == "Hallo Mia" }
        mia.loeschen(j, hallo.kennung, fuerAlle = false)
        val davor = mia.verlauf.nachrichten(j).map { it.text to it.geloescht }
        assertEquals(0, mia.ausDateiEinspielen({ datei.inputStream() }).nachrichten)
        assertEquals(davor, mia.verlauf.nachrichten(j).map { it.text to it.geloescht })
    }

    @Test
    fun abgeschnitteneUndBeschaedigteDateiBringtDieNachrichten() {
        val (bild, eigene) = chat()
        val datei = datei(mia)
        val code = mia.sicherungscode()
        serverVergisstAnhaenge()
        val ordner = Files.createTempDirectory("rohrpost-datei").toFile()
        try {
            val anhaenge = OrdnerAnhangsablage(ordner)
            val ablage = SpeicherAblage()
            Brieftraeger.ersatzAnnehmen(ablage, alex.ersatzEinladen(v))
            val neu = Brieftraeger.ohneSicherungWeiter(ablage, "Mia", anhaenge = anhaenge).merken()

            val halb = neu.ausDateiEinspielen({ datei.copyOf(datei.size - 5).inputStream() }, code)
            assertTrue(halb.abgeschnitten)
            assertEquals(3, halb.nachrichten)
            // Welcher Anhang zuerst kommt, ist offen: Je einer oder beide fehlen, aber keiner ist halb da.
            assertEquals(2, halb.anhaenge + halb.anhaengeFehlen)
            assertEquals(halb.anhaenge, ordner.list()!!.size)

            // Ein verändertes Byte im letzten Anhang: Der eine fehlt, sonst nichts.
            val kaputt = datei.copyOf().also { it[it.size - 40] = (it[it.size - 40].toInt() xor 1).toByte() }
            val bericht = neu.ausDateiEinspielen({ kaputt.inputStream() }, code)
            assertFalse(bericht.abgeschnitten)
            assertEquals(1, bericht.anhaengeFehlen)
            assertEquals(1, ordner.list()!!.size)

            // Mit der heilen Datei kommt der Rest.
            assertEquals(0, neu.ausDateiEinspielen({ datei.inputStream() }, code).anhaengeFehlen)
            assertContentEquals(foto, neu.anhangBytes(j, nachricht(neu, bild).kennung))
            assertContentEquals(sprache, neu.anhangBytes(j, nachricht(neu, eigene).kennung))
        } finally {
            ordner.deleteRecursively()
        }
    }

    @Test
    fun andereSicherungBeimServerGehtNichtStillVerloren() {
        chat()
        val datei = datei(mia)
        val alterCode = mia.sicherungscode()
        // Ohne Code weitergemacht: Der Server sichert jetzt mit einem neuen Code.
        val ablage = SpeicherAblage()
        Brieftraeger.ersatzAnnehmen(ablage, alex.ersatzEinladen(v))
        val zweites = Brieftraeger.ohneSicherungWeiter(ablage, "Mia").merken()
        zweites.schreiben(j, "Neuer als die Datei")
        zweites.sichern()

        // Drittes Handy mit der alten Datei und dem alten Code: Erst fragen, nichts geschieht.
        val drittes = SpeicherAblage()
        Brieftraeger.ersatzAnnehmen(drittes, alex.ersatzEinladen(v))
        val fehler = assertFailsWith<Protokollfehler> { Brieftraeger.fortsetzen(drittes, alterCode, datei = { datei.inputStream() }) }
        assertEquals(Fehlerart.ANDERE_SICHERUNG, fehler.art)
        assertTrue(Brieftraeger.wiederherstellungOffen(drittes))
        // Mit Zustimmung geht es nur mit der Datei weiter.
        val neu = Brieftraeger.fortsetzen(drittes, alterCode, datei = { datei.inputStream() }, nurDatei = true).merken()
        assertTrue(neu.verlauf.nachrichten(j).any { it.text == "Hallo Mia" })
        assertFalse(neu.verlauf.nachrichten(j).any { it.text == "Neuer als die Datei" })
    }

    @Test
    fun wartendeGruppennachrichtenErscheinenMitDerDatei() {
        assertTrue(mia.zustellen())
        alex.abholen()
        val g = alex.gruppeAnlegen("Familie", listOf(v))
        assertTrue(alex.zustellen())
        mia.abholen()
        val datei = datei(mia)
        val code = mia.sicherungscode()
        val ablage = SpeicherAblage()
        Brieftraeger.ersatzAnnehmen(ablage, alex.ersatzEinladen(v))
        val neu = Brieftraeger.ohneSicherungWeiter(ablage, "Mia").merken()
        assertTrue(neu.zustellen())
        alex.abholen()
        val n = alex.schreiben(g, "Schon auf dem neuen Handy")
        assertTrue(alex.zustellen())
        neu.abholen()
        assertNull(neu.verlauf.gruppe(g))
        assertEquals(1, ablage.schluessel("gwarten/$g/").size)
        neu.ausDateiEinspielen({ datei.inputStream() }, code)
        assertEquals("Familie", neu.verlauf.gruppe(g)!!.name)
        assertEquals("Schon auf dem neuen Handy", neu.verlauf.nachricht(g, n.kennung)?.text)
    }

    /** Tägliche Sicherung nach Drive: Die kleine Datei lässt weg, was schon in der großen liegt. */
    @Test
    fun kleineUndGrosseDateiZusammenErgebenAlles() {
        val (bild, eigene) = chat()
        val grosse = ByteArrayOutputStream()
        val erste = mia.inDateiSichern(grosse)
        assertEquals(2, erste.summen.size)
        val spaeter = ByteArray(7_000) { (it * 5).toByte() }
        val dazu = mia.anhangSenden(j, spaeter.inputStream(), spaeter.size.toLong(), "image/jpeg").kennung.toString()
        assertTrue(mia.zustellen())
        val hallo = mia.verlauf.nachrichten(j).first { it.text == "Hallo Mia" }
        mia.loeschen(j, hallo.kennung, fuerAlle = false)
        assertTrue(mia.dateigroesse(ohne = erste.summen) in spaeter.size.toLong() until mia.dateigroesse() - foto.size)
        val kleine = ByteArrayOutputStream()
        val zweite = mia.inDateiSichern(kleine, ohne = erste.summen)
        assertEquals(1, zweite.anhaenge)
        assertTrue(kleine.size() < grosse.size())

        val code = mia.sicherungscode()
        serverVergisstAnhaenge()
        val ablage = SpeicherAblage()
        Brieftraeger.ersatzAnnehmen(ablage, alex.ersatzEinladen(v))
        val neu = Brieftraeger.ohneSicherungWeiter(ablage, "Mia").merken()
        // Neueste zuerst, dann die große: Gelöschtes bleibt gelöscht, die älteren Anhänge kommen dazu.
        neu.ausDateiEinspielen({ kleine.toByteArray().inputStream() }, code)
        val bericht = neu.ausDateiEinspielen({ grosse.toByteArray().inputStream() }, code)
        assertEquals(0, bericht.anhaengeFehlen)
        assertFalse(neu.verlauf.nachrichten(j).any { it.text == "Hallo Mia" })
        assertContentEquals(foto, neu.anhangBytes(j, nachricht(neu, bild).kennung))
        assertContentEquals(sprache, neu.anhangBytes(j, nachricht(neu, eigene).kennung))
        assertContentEquals(spaeter, neu.anhangBytes(j, nachricht(neu, dazu).kennung))
    }

    @Test
    fun ersetztesHandyErfaehrtDassEsNichtMehrAngemeldetIst() {
        assertTrue(mia.nochAngemeldet())
        Brieftraeger.ersatzAnnehmen(SpeicherAblage(), alex.ersatzEinladen(v))
        assertFalse(mia.nochAngemeldet())
        assertTrue(alex.nochAngemeldet())
        // Ohne Server weiß es niemand, dann gilt es als angemeldet.
        engine.stop(0, 0)
        assertTrue(alex.nochAngemeldet())
    }

    @Test
    fun nichtGeladenerAnhangWirdGenannt() {
        assertTrue(mia.zustellen())
        alex.abholen()
        val gross = Brieftraeger.AUTOMATISCH_MAX.toInt() + 1
        val video = alex.anhangSenden(v, ByteArray(gross).inputStream(), gross.toLong(), "video/mp4")
        assertTrue(alex.zustellen())
        mia.abholen()
        assertEquals(Anhangsstand.ANTIPPEN, stand(mia, video.kennung.toString()))
        val bericht = mia.inDateiSichern(ByteArrayOutputStream())
        assertEquals(listOf(0, 0, 1), listOf(bericht.anhaenge, bericht.anhaengeFehlen, bericht.nichtGeladen))
    }
}
