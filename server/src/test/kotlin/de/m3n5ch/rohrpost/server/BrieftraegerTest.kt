package de.m3n5ch.rohrpost.server

import de.m3n5ch.rohrpost.kern.Ablage
import de.m3n5ch.rohrpost.kern.Anhangsablage
import de.m3n5ch.rohrpost.kern.Anhangsstand
import de.m3n5ch.rohrpost.kern.Brieftraeger
import de.m3n5ch.rohrpost.kern.Einladungscode
import de.m3n5ch.rohrpost.kern.Nachrichtenart
import de.m3n5ch.rohrpost.kern.Nachrichtenkennung
import de.m3n5ch.rohrpost.kern.Protokollereignis
import de.m3n5ch.rohrpost.kern.Richtung
import de.m3n5ch.rohrpost.kern.SpeicherAblage
import de.m3n5ch.rohrpost.kern.SpeicherAnhangsablage
import de.m3n5ch.rohrpost.kern.Verbindung
import de.m3n5ch.rohrpost.kern.Vertrauen
import de.m3n5ch.rohrpost.kern.Zustand
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Ende zu Ende wie in der App (seit M5): zwei Briefträger aus dem Kern gegen den echten Server über HTTP und
 * Websocket auf 127.0.0.1. Alles synthetisch.
 */
class BrieftraegerTest {
    private val server = Testserver()
    private val port = ServerSocket(0).use { it.localPort }
    private var engine: EmbeddedServer<*, *>? = null
    private val adresse = "http://127.0.0.1:$port"
    private val offen = mutableListOf<Brieftraeger>()

    private fun starten() {
        engine = embeddedServer(CIO, port = port, host = "127.0.0.1") { rohrpost(server.dienst) }.start(wait = false)
    }

    private fun anhalten() {
        engine?.stop(0, 0)
        engine = null
    }

    @AfterTest
    fun aufraeumen() {
        offen.forEach { it.beenden() }
        anhalten()
        server.beenden()
    }

    private fun Brieftraeger.merken() = also { offen += it }

    /** Alex richtet das erste Konto ein und lädt Mia ein, Mias Handy scannt den QR-Code. */
    private fun alexUndMia(miaAblage: Ablage = SpeicherAblage(), alexAnhaenge: Anhangsablage = SpeicherAnhangsablage()): Pair<Brieftraeger, Brieftraeger> {
        val alex = Brieftraeger.einrichten(SpeicherAblage(), adresse, TESTCODE, "Alex", anhaenge = alexAnhaenge)!!.merken()
        val qr = alex.einladen("Mia (Schatz)").zuText()
        val mia = Brieftraeger.annehmen(miaAblage, Einladungscode.lesen(qr), "Mia").merken()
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
    fun einladungVorstellungSchreibenAngekommenGelesen() {
        starten()
        val (alex, mia) = alexUndMia()
        val miaKonto = mia.adresse.konto
        val alexKonto = alex.adresse.konto

        // Beide kennen sich mit Namen: Mia aus dem QR-Code, Alex aus seiner Einladung
        assertEquals("Alex", mia.verlauf.gespraech(alexKonto).name)
        assertEquals("Mia (Schatz)", alex.verlauf.gespraech(miaKonto).name)

        val n = alex.schreiben(miaKonto, "Hallo Mia")
        assertEquals(Zustand.WARTET, n.zustand)
        assertTrue(alex.zustellen())
        assertEquals(Zustand.GESENDET, alex.verlauf.nachricht(miaKonto, n.kennung)!!.zustand)

        mia.abholen()
        val angekommen = mia.verlauf.nachrichten(alexKonto).single()
        assertEquals("Hallo Mia", angekommen.text)
        assertEquals(Richtung.EIN, angekommen.richtung)
        assertEquals(Zustand.NEU, angekommen.zustand)
        assertEquals(1, mia.verlauf.gespraech(alexKonto).ungelesen)

        assertTrue(mia.zustellen())
        alex.abholen()
        assertEquals(Zustand.ANGEKOMMEN, alex.verlauf.nachricht(miaKonto, n.kennung)!!.zustand)

        mia.gelesen(alexKonto)
        assertEquals(0, mia.verlauf.gespraech(alexKonto).ungelesen)
        assertTrue(mia.zustellen())
        alex.abholen()
        assertEquals(Zustand.GELESEN, alex.verlauf.nachricht(miaKonto, n.kennung)!!.zustand)

        // Und zurück
        val antwort = mia.schreiben(alexKonto, "Hallo Alex 👋")
        assertTrue(mia.zustellen())
        alex.abholen()
        assertEquals("Hallo Alex 👋", alex.verlauf.nachricht(miaKonto, antwort.kennung)!!.text)
        assertEquals(listOf(alexKonto), mia.verlauf.gespraeche().map { it.konto })
    }

    // --- Schlüssel prüfen (Befund M1 aus M10a) ---------------------------------------------------------------

    @Test
    fun einladungPrueftBeideSchluessel() {
        starten()
        val (alex, mia) = alexUndMia()
        // Mia hat Alex’ Schlüssel aus dem QR-Code, Alex Mias aus der Vorstellung mit dem Beleg.
        assertEquals(Vertrauen.GEPRUEFT, mia.vertrauen(alex.adresse.konto))
        assertEquals(Vertrauen.GEPRUEFT, alex.vertrauen(mia.adresse.konto))
        assertContentEquals(alex.eigeneIdentitaet, mia.identitaet(alex.adresse.konto))
        // Eine Einladung prüft nur einmal: Dieselbe Vorstellung noch einmal ändert nichts, „Trotzdem“ auch nicht.
        alex.aenderungAnnehmen(mia.adresse.konto, alex.schluesselmarke(mia.adresse.konto)!!)
        assertEquals(Vertrauen.GEPRUEFT, alex.vertrauen(mia.adresse.konto))
    }

    @Test
    fun fremderSchluesselImQrCodeSperrtBisTrotzdemWeiterschreiben() {
        starten()
        val alex = Brieftraeger.einrichten(SpeicherAblage(), adresse, TESTCODE, "Alex")!!.merken()
        val j = alex.adresse.konto
        // Ein Schlüssel, der nicht Alex’ ist (wie ihn ein Angreifer im QR-Code oder der Server im Bündel hätte).
        val anderer = Brieftraeger.annehmen(SpeicherAblage(), Einladungscode.lesen(alex.einladen("Gast").zuText()), "Gast").merken()
        val echt = Einladungscode.lesen(alex.einladen("Mia").zuText())
        val falsch = Einladungscode(echt.server, echt.einladung, echt.konto, echt.name, anderer.eigeneIdentitaet, echt.beleg)
        val mia = Brieftraeger.annehmen(SpeicherAblage(), falsch, "Mia").merken()
        val v = mia.adresse.konto

        // Das Bündel vom Server passt nicht zum QR-Code: Die Vorstellung geht nicht hinaus, Senden ist gesperrt.
        assertTrue(mia.zustellen())
        assertEquals(Vertrauen.GEAENDERT, mia.vertrauen(j))
        val n = mia.schreiben(j, "Hallo Alex")
        assertTrue(mia.zustellen())
        assertEquals(Zustand.NICHT_GESENDET, mia.verlauf.nachricht(j, n.kennung)!!.zustand)
        alex.abholen()
        assertFalse(alex.verlauf.gibtEs(v))

        // „Trotzdem weiterschreiben“: Der neue Schlüssel gilt, ungeprüft, und die Nachricht geht noch einmal hinaus.
        // „Trotzdem“ zu einem Schlüssel, der nicht mehr gilt, und „Verstanden“ heben die Sperre nicht auf.
        mia.aenderungAnnehmen(j, "alt")
        mia.neuenSchluesselGesehen(j, mia.schluesselmarke(j)!!)
        assertEquals(Vertrauen.GEAENDERT, mia.vertrauen(j))
        mia.aenderungAnnehmen(j, mia.schluesselmarke(j)!!)
        assertTrue(mia.neueSchluessel().isEmpty(), "Angenommen heißt auch gesehen")
        assertEquals(Vertrauen.UNGEPRUEFT, mia.vertrauen(j))
        assertContentEquals(alex.eigeneIdentitaet, mia.identitaet(j))
        assertTrue(mia.zustellen())
        warten("gesendet") { mia.verlauf.nachricht(j, n.kennung)!!.zustand.let { it == Zustand.GESENDET || it == Zustand.ANGEKOMMEN } }
        alex.abholen()
        assertEquals("Hallo Alex", alex.verlauf.nachricht(v, n.kennung)!!.text)
        // Ohne Beleg bleibt Mia für Alex ungeprüft.
        assertEquals(Vertrauen.UNGEPRUEFT, alex.vertrauen(v))
    }

    /** Voller Speicher bei offener Verbindung: Es bleibt mehr liegen, als der Arbeitsspeicher hält. Danach kommt trotzdem alles an. */
    @Test
    fun vollerSpeicherVerliertAuchVieleNachrichtenNicht() {
        starten()
        val voll = AtomicBoolean()
        val versuche = AtomicInteger()
        val ablage = object : Ablage {
            private val basis = SpeicherAblage()
            override fun lesen(schluessel: String) = basis.lesen(schluessel)
            override fun schluessel(praefix: String) = basis.schluessel(praefix)
            override fun uebernehmen(aenderungen: Map<String, ByteArray?>) {
                if (voll.get()) {
                    versuche.incrementAndGet()
                    error("Speicher voll")
                }
                basis.uebernehmen(aenderungen)
            }
        }
        val (alex, mia) = alexUndMia(miaAblage = ablage)
        mia.verbinden()
        warten("Mia verbunden") { mia.verbindung == Verbindung.VERBUNDEN }
        voll.set(true)
        val zahl = 110
        repeat(zahl) { alex.schreiben(mia.adresse.konto, "Nummer $it") }
        assertTrue(alex.zustellen())
        // Erst wenn Mia alle einmal in der Hand hatte: Dann scheitert eine halbe Sekunde lang nichts Neues.
        do {
            val vorher = versuche.get()
            Thread.sleep(500)
        } while (vorher == 0 || versuche.get() != vorher)
        assertEquals(0, mia.verlauf.nachrichten(alex.adresse.konto).size)
        voll.set(false)
        val ende = System.currentTimeMillis() + 40_000
        while (mia.verlauf.nachrichten(alex.adresse.konto).size < zahl && System.currentTimeMillis() < ende) Thread.sleep(50)
        assertEquals(List(zahl) { "Nummer $it" }.toSet(), mia.verlauf.nachrichten(alex.adresse.konto).map { it.text }.toSet())
    }

    @Test
    fun websocketStelltSofortZu() {
        starten()
        val (alex, mia) = alexUndMia()
        mia.verbinden()
        alex.verbinden()
        warten("Mia verbunden") { mia.verbindung == Verbindung.VERBUNDEN }
        warten("Alex verbunden") { alex.verbindung == Verbindung.VERBUNDEN }

        val n = alex.schreiben(mia.adresse.konto, "Bist du da?")
        // Niemand ruft zustellen oder abholen auf: Anstoß im Hintergrund, Zustellung über den Websocket
        warten("bei Mia angekommen") { mia.verlauf.nachrichten(alex.adresse.konto).any { it.kennung == n.kennung } }
        warten("Alex sieht angekommen") { alex.verlauf.nachricht(mia.adresse.konto, n.kennung)!!.zustand == Zustand.ANGEKOMMEN }
        mia.gelesen(alex.adresse.konto)
        warten("Alex sieht gelesen") { alex.verlauf.nachricht(mia.adresse.konto, n.kennung)!!.zustand == Zustand.GELESEN }

        // Alles ist quittiert: Abholen bringt nichts Neues
        mia.abholen()
        assertEquals(1, mia.verlauf.nachrichten(alex.adresse.konto).size)

        mia.trennen()
        assertEquals(Verbindung.AUS, mia.verbindung)
    }

    @Test
    fun ohneServerWartetDieNachrichtUndGehtSpaeterRaus() {
        starten()
        val (alex, mia) = alexUndMia()
        anhalten()
        val n = alex.schreiben(mia.adresse.konto, "Im Funkloch geschrieben")
        assertFalse(alex.zustellen())
        assertEquals(Zustand.WARTET, alex.verlauf.nachricht(mia.adresse.konto, n.kennung)!!.zustand)

        // Verbindung gewünscht, Server weg: Streifen „Kein Internet“
        alex.verbinden()
        warten("kein Netz") { alex.verbindung == Verbindung.KEIN_NETZ }

        starten()
        assertTrue(alex.zustellen())
        assertEquals(Zustand.GESENDET, alex.verlauf.nachricht(mia.adresse.konto, n.kennung)!!.zustand)
        mia.abholen()
        assertEquals("Im Funkloch geschrieben", mia.verlauf.nachrichten(alex.adresse.konto).single().text)
        // Der Websocket kommt von selbst wieder
        warten("wieder verbunden") { alex.verbindung == Verbindung.VERBUNDEN }
    }

    @Test
    fun pushMitInhaltWirdEntschluesseltUndDoppeltesErkannt() {
        starten()
        val (alex, mia) = alexUndMia()
        mia.pushToken("token-mia-synthetisch")
        val n = alex.schreiben(mia.adresse.konto, "Per Push")
        assertTrue(alex.zustellen())
        warten("Dringender Push an Mia") { server.push.dringendAn("token-mia-synthetisch") != null }
        val daten = server.push.dringendAn("token-mia-synthetisch")!!
        assertNotNull(daten["d"])

        mia.push(daten)
        assertEquals("Per Push", mia.verlauf.nachricht(alex.adresse.konto, n.kennung)!!.text)
        // Derselbe Push noch einmal, dann das Postfach: nichts doppelt
        mia.push(daten)
        mia.abholen()
        assertEquals(1, mia.verlauf.nachrichten(alex.adresse.konto).size)

        // Nur ein Weckruf: Mia holt ab
        mia.push(mapOf("k" to "999999"))
        assertEquals(1, mia.verlauf.nachrichten(alex.adresse.konto).count { it.art == Nachrichtenart.TEXT })
    }

    @Test
    fun nurTextWecktMitHoherPrioritaet() {
        starten()
        val (alex, mia) = alexUndMia()
        alex.pushToken("token-alex-synthetisch")
        mia.pushToken("token-mia-synthetisch")
        alex.schreiben(mia.adresse.konto, "Dringend")
        assertTrue(alex.zustellen())
        // Text weckt mit hoher Priorität
        warten("Dringender Push an Mia") { server.push.dringendAn("token-mia-synthetisch") != null }

        // Mias „angekommen“ an Alex: keine Benachrichtigung, also normale Priorität
        mia.abholen()
        assertTrue(mia.zustellen())
        warten("Bestätigung an Alex") { server.push.gesendet.any { it.first == "token-alex-synthetisch" } }
        val anAlex = server.push.gesendet.indexOfLast { it.first == "token-alex-synthetisch" }
        assertEquals(false, server.push.dringend[anAlex])
    }

    @Test
    fun handyNachNeustartMachtWeiter() {
        starten()
        val ablage = SpeicherAblage()
        val (alex, mia) = alexUndMia(ablage)
        mia.beenden()
        offen.remove(mia)
        val wieder = assertNotNull(Brieftraeger.oeffnen(ablage)).merken()
        assertEquals(mia.adresse, wieder.adresse)
        assertEquals("Mia", wieder.eigenerName)
        val n = alex.schreiben(wieder.adresse.konto, "Nach dem Neustart")
        assertTrue(alex.zustellen())
        wieder.abholen()
        assertEquals("Nach dem Neustart", wieder.verlauf.nachricht(alex.adresse.konto, n.kennung)!!.text)
        // Eine leere Ablage ist kein Handy
        assertEquals(null, Brieftraeger.oeffnen(SpeicherAblage()))
    }

    @Test
    fun weitereEingeladeneSchreibenMia() {
        starten()
        val (alex, mia) = alexUndMia()
        val vorher = mia.verlauf.gespraeche().size
        repeat(3) {
            val anderer = Brieftraeger.annehmen(SpeicherAblage(), Einladungscode.lesen(alex.einladen("Gast $it").zuText()), "Gast").merken()
            assertTrue(anderer.zustellen())
            anderer.schreiben(mia.adresse.konto, "Hallo von Gast $it")
            assertTrue(anderer.zustellen())
        }
        mia.abholen()
        assertEquals(vorher + 3, mia.verlauf.gespraeche().size)
        mia.prekeysHochladen()
    }

    // --- Anhänge (seit M6) ----------------------------------------------------------------------------------

    private fun Brieftraeger.stand(konto: String, n: Nachrichtenkennung) = verlauf.nachricht(konto, n)?.anhang?.stand

    @Test
    fun fotoHinUndZurueckSamtKopieUndBeschriftung() {
        starten()
        val (alex, mia) = alexUndMia()
        val foto = ByteArray(180_000) { (it * 17 + 5).toByte() }
        val n = alex.anhangSenden(mia.adresse.konto, foto.inputStream(), foto.size.toLong(), "image/jpeg", text = "Sonnenuntergang")
        assertTrue(alex.zustellen())
        assertEquals(Zustand.GESENDET, alex.verlauf.nachricht(mia.adresse.konto, n.kennung)!!.zustand)
        // Auf dem Server liegt nur Chiffretext, länger als das Foto (Polsterung), ohne das Foto darin
        val datei = server.ordner.toFile().listFiles()!!.single { it.isFile }
        assertTrue(datei.length() > foto.size)
        assertFalse(datei.readBytes().asList().windowed(64, 4096).any { it == foto.asList().subList(0, 64) })

        mia.abholen()
        warten("Foto bei Mia geladen") { mia.stand(alex.adresse.konto, n.kennung) == Anhangsstand.DA }
        val angekommen = mia.verlauf.nachricht(alex.adresse.konto, n.kennung)!!
        assertEquals(Nachrichtenart.ANHANG, angekommen.art)
        assertEquals("Sonnenuntergang", angekommen.text)
        assertEquals("image/jpeg", angekommen.anhang!!.art)
        assertContentEquals(foto, mia.anhangBytes(alex.adresse.konto, n.kennung))
        // „angekommen“ kommt wie bei Text
        assertTrue(mia.zustellen())
        alex.abholen()
        assertEquals(Zustand.ANGEKOMMEN, alex.verlauf.nachricht(mia.adresse.konto, n.kennung)!!.zustand)

        // Sprachnachricht zurück
        val ton = ByteArray(9_000) { it.toByte() }
        val s = mia.anhangSenden(alex.adresse.konto, ton.inputStream(), ton.size.toLong(), "audio/mp4", dauerMs = 4_200)
        assertTrue(mia.zustellen())
        alex.abholen()
        warten("Ton bei Alex geladen") { alex.stand(mia.adresse.konto, s.kennung) == Anhangsstand.DA }
        assertEquals(4_200, alex.verlauf.nachricht(mia.adresse.konto, s.kennung)!!.anhang!!.dauerMs)
        assertContentEquals(ton, alex.anhangBytes(mia.adresse.konto, s.kennung))
    }

    @Test
    fun beiMirGeloeschtesAusDemAusgangGehtNichtMehrHinaus() {
        starten()
        val (alex, mia) = alexUndMia()
        val konto = mia.adresse.konto
        anhalten()
        val text = alex.schreiben(konto, "Doch nicht")
        alex.bearbeiten(konto, text.kennung, "Doch lieber nicht")
        val datei = ByteArray(70_000) { 3 }
        val anhang = alex.anhangSenden(konto, datei.inputStream(), datei.size.toLong(), "application/pdf", name = "Rechnung.pdf")
        val bleibt = alex.schreiben(konto, "Das schon")
        assertFalse(alex.zustellen())
        alex.loeschen(konto, text.kennung, fuerAlle = false)
        alex.loeschen(konto, anhang.kennung, fuerAlle = false)

        starten()
        assertTrue(alex.zustellen())
        mia.abholen()
        assertEquals(listOf(bleibt.kennung), mia.verlauf.nachrichten(alex.adresse.konto).map { it.kennung })
        assertEquals(listOf(text.kennung, anhang.kennung, bleibt.kennung), alex.verlauf.nachrichten(konto).map { it.kennung })
        assertEquals(listOf(true, true, false), alex.verlauf.nachrichten(konto).map { it.geloescht != null })
    }

    @Test
    fun beiMirGeloeschteBearbeiteteAbstimmungGehtAuchInDerVorfassungNichtHinaus() {
        starten()
        val (alex, mia) = alexUndMia()
        val konto = mia.adresse.konto
        anhalten()
        val alt = alex.abstimmungSenden(konto, "Pizza?", listOf("Ja", "Nein"), false)
        val neu = alex.abstimmungBearbeiten(konto, alt.kennung, "Nudeln?", listOf("Ja", "Nein"), false)
        assertFalse(alex.zustellen())
        alex.loeschen(konto, neu.kennung, fuerAlle = false)

        starten()
        assertTrue(alex.zustellen())
        mia.abholen()
        assertEquals(emptyList(), mia.verlauf.nachrichten(alex.adresse.konto).map { it.kennung })
    }

    @Test
    fun beimHochladenBeiMirGeloeschterAnhangBrichtAbUndHaeltNichtsAuf() {
        starten()
        val teil = 50L * 1024 * 1024
        var loeschen: () -> Unit = {}
        val ablage = Stolperablage(SpeicherAnhangsablage(), abbrechenBei = 60L * 1024 * 1024, mal = 0, beiErreichen = { loeschen() })
        val (alex, mia) = alexUndMia(alexAnhaenge = ablage)
        val ereignisse = java.util.Collections.synchronizedList(mutableListOf<Protokollereignis>())
        alex.protokollant = de.m3n5ch.rohrpost.kern.Protokollant { e, _ -> ereignisse += e }
        val konto = mia.adresse.konto
        anhalten()
        val groesse = 110L * 1024 * 1024
        val anhang = alex.anhangSenden(konto, ByteArray(groesse.toInt()).inputStream(), groesse, "video/mp4")
        val danach = alex.schreiben(konto, "Das schon")
        loeschen = { loeschen = {}; alex.loeschen(konto, anhang.kennung, fuerAlle = false) }

        starten()
        val bis = System.currentTimeMillis() + 120_000
        while (alex.verlauf.nachricht(konto, danach.kennung)?.zustand == Zustand.WARTET && System.currentTimeMillis() < bis) {
            alex.zustellen()
            Thread.sleep(50)
        }
        assertEquals(Zustand.GESENDET, alex.verlauf.nachricht(konto, danach.kennung)?.zustand)
        assertEquals(null, alex.sendefortschritt(konto, anhang.kennung))
        assertFalse(Protokollereignis.HOCHLADEN_FERTIG in ereignisse, "der letzte Teil geht nicht mehr hinauf")
        mia.abholen()
        assertEquals(listOf(danach.kennung), mia.verlauf.nachrichten(alex.adresse.konto).map { it.kennung })
    }

    @Test
    fun anhangImFunklochWartetUndGehtSpaeterRaus() {
        starten()
        val (alex, mia) = alexUndMia()
        anhalten()
        val datei = ByteArray(70_000) { 3 }
        val n = alex.anhangSenden(mia.adresse.konto, datei.inputStream(), datei.size.toLong(), "application/pdf", name = "Rechnung.pdf")
        assertFalse(alex.zustellen())
        assertEquals(Zustand.WARTET, alex.verlauf.nachricht(mia.adresse.konto, n.kennung)!!.zustand)
        starten()
        // Ein Text danach überholt den Anhang nicht
        val t = alex.schreiben(mia.adresse.konto, "Hast du die Rechnung?")
        assertTrue(alex.zustellen())
        assertEquals(Zustand.GESENDET, alex.verlauf.nachricht(mia.adresse.konto, t.kennung)!!.zustand)
        mia.abholen()
        assertEquals(listOf(n.kennung, t.kennung), mia.verlauf.nachrichten(alex.adresse.konto).map { it.kennung })
        warten("Datei geladen") { mia.stand(alex.adresse.konto, n.kennung) == Anhangsstand.DA }
        assertEquals("Rechnung.pdf", mia.verlauf.nachricht(alex.adresse.konto, n.kennung)!!.anhang!!.name)
    }

    @Test
    fun grosserAnhangKommtErstAufWunsch() {
        starten()
        val (alex, mia) = alexUndMia()
        val gross = ByteArray((Brieftraeger.AUTOMATISCH_MAX + 1).toInt()) { (it % 13).toByte() }
        val n = alex.anhangSenden(mia.adresse.konto, gross.inputStream(), gross.size.toLong(), "video/mp4")
        assertTrue(alex.zustellen())
        mia.abholen()
        assertEquals(Anhangsstand.ANTIPPEN, mia.stand(alex.adresse.konto, n.kennung))
        mia.anhangLaden(alex.adresse.konto, n.kennung)
        warten("großer Anhang geladen") { mia.stand(alex.adresse.konto, n.kennung) == Anhangsstand.DA }
        val zurueck = java.io.ByteArrayOutputStream()
        mia.anhangOeffnen(alex.adresse.konto, n.kennung, zurueck)
        assertContentEquals(gross, zurueck.toByteArray())
    }

    @Test
    fun sehrGrosserAnhangGehtInTeilen() {
        starten()
        val (alex, mia) = alexUndMia()
        // Über Postamt.EINZEL_MAX (64 MiB), also mehrere Teile à 50 MiB; Muster statt Zufall, ohne alles im Speicher zu halten
        val groesse = 110L * 1024 * 1024
        fun strom() = object : java.io.InputStream() {
            var pos = 0L
            override fun read(): Int = if (pos >= groesse) -1 else ((pos++ * 7) % 251).toInt()
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (pos >= groesse) return -1
                val n = minOf(len.toLong(), groesse - pos).toInt()
                for (i in 0 until n) b[off + i] = (((pos + i) * 7) % 251).toByte()
                pos += n
                return n
            }
        }
        val n = alex.anhangSenden(mia.adresse.konto, strom(), groesse, "video/mp4")
        assertTrue(alex.zustellen())
        mia.abholen()
        assertEquals(Anhangsstand.ANTIPPEN, mia.stand(alex.adresse.konto, n.kennung))
        mia.anhangLaden(alex.adresse.konto, n.kennung)
        val ende = System.currentTimeMillis() + 240_000
        while (mia.stand(alex.adresse.konto, n.kennung) != Anhangsstand.DA && System.currentTimeMillis() < ende) Thread.sleep(50)
        assertEquals(Anhangsstand.DA, mia.stand(alex.adresse.konto, n.kennung))
        val soll = java.security.MessageDigest.getInstance("SHA-256")
        strom().use { ein -> val p = ByteArray(65536); while (true) { val k = ein.read(p); if (k < 0) break; soll.update(p, 0, k) } }
        val ist = java.security.MessageDigest.getInstance("SHA-256")
        var laenge = 0L
        mia.anhangOeffnen(alex.adresse.konto, n.kennung, object : java.io.OutputStream() {
            override fun write(b: Int) { ist.update(b.toByte()); laenge++ }
            override fun write(b: ByteArray, off: Int, len: Int) { ist.update(b, off, len); laenge += len }
        })
        assertEquals(groesse, laenge)
        assertContentEquals(soll.digest(), ist.digest())
    }

    @Test
    fun veraenderterOderAbgelaufenerAnhangWirdErkannt() {
        starten()
        val (alex, mia) = alexUndMia()
        val a = alex.anhangSenden(mia.adresse.konto, ByteArray(2_000) { 1 }.inputStream(), 2_000, "image/jpeg")
        assertTrue(alex.zustellen())
        // Jemand verändert den Anhang auf dem Server: Prüfsumme stimmt nicht mehr
        val datei = server.ordner.toFile().listFiles()!!.single { it.isFile }
        datei.writeBytes(datei.readBytes().also { it[100] = (it[100] + 1).toByte() })
        mia.abholen()
        warten("als kaputt erkannt") { mia.stand(alex.adresse.konto, a.kennung) == Anhangsstand.KAPUTT }

        val b = alex.anhangSenden(mia.adresse.konto, ByteArray(2_000) { 2 }.inputStream(), 2_000, "image/jpeg")
        assertTrue(alex.zustellen())
        // Der Server hat ihn nach 30 Tagen weggeräumt
        server.db.transaktion { c -> c.createStatement().use { it.executeUpdate("DELETE FROM anhaenge") } }
        mia.abholen()
        warten("als abgelaufen erkannt") { mia.stand(alex.adresse.konto, b.kennung) == Anhangsstand.ABGELAUFEN }
        // Beide bleiben im Verlauf, nichts hängt
        assertEquals(2, mia.verlauf.nachrichten(alex.adresse.konto).count { it.art == Nachrichtenart.ANHANG })
    }

    /**
     * Seit dem Paket „Sende-Fortschritt“: Bricht ein großer Anhang mitten in einem Teil ab (hier liest die Ablage dreimal
     * nur bis 60 MiB), geht der nächste Versuch beim zweiten Teil weiter statt bei 0, und der Fortschritt steht dort.
     */
    @Test
    fun abgebrochenerGrosserAnhangGehtDortWeiter() {
        starten()
        val teil = 50L * 1024 * 1024
        val ablage = Stolperablage(SpeicherAnhangsablage(), abbrechenBei = 60L * 1024 * 1024, mal = 3)
        val (alex, mia) = alexUndMia(alexAnhaenge = ablage)
        val ereignisse = java.util.Collections.synchronizedList(mutableListOf<Protokollereignis>())
        alex.protokollant = de.m3n5ch.rohrpost.kern.Protokollant { e, _ -> ereignisse += e }
        val groesse = 110L * 1024 * 1024
        val daten = ByteArray(groesse.toInt()) { (it % 251).toByte() }
        val gesehen = java.util.Collections.synchronizedList(mutableListOf<de.m3n5ch.rohrpost.kern.Sendefortschritt>())
        var kennung: Nachrichtenkennung? = null
        alex.fortschrittBeobachten { kennung?.let { k -> alex.sendefortschritt(mia.adresse.konto, k)?.let { gesehen += it } } }
        val n = alex.anhangSenden(mia.adresse.konto, daten.inputStream(), groesse, "video/mp4")
        kennung = n.kennung
        // Kein Knopf: Der Briefträger versucht es im Hintergrund von selbst wieder.
        val bis = System.currentTimeMillis() + 120_000
        while (alex.verlauf.nachricht(mia.adresse.konto, n.kennung)?.zustand == Zustand.WARTET && System.currentTimeMillis() < bis) Thread.sleep(50)
        assertEquals(Zustand.GESENDET, alex.verlauf.nachricht(mia.adresse.konto, n.kennung)?.zustand)
        assertEquals(listOf(0L, teil, teil, teil), ablage.anfaenge.toList(), "der vierte Versuch beginnt beim zweiten Teil")
        assertTrue(gesehen.any { !it.laeuft && it.gesendet == teil }, "nach dem Abbruch steht der Balken beim ersten Teil")
        assertTrue(gesehen.any { it.laeuft }, "während des Hochladens läuft der Balken")
        assertEquals(null, alex.sendefortschritt(mia.adresse.konto, n.kennung))
        assertEquals(
            listOf(Protokollereignis.HOCHLADEN_BEGONNEN, Protokollereignis.HOCHLADEN_ABGEBROCHEN, Protokollereignis.HOCHLADEN_FORTGESETZT, Protokollereignis.HOCHLADEN_FERTIG),
            ereignisse.filter { it.name.startsWith("HOCHLADEN") },
        )
        mia.abholen()
        mia.anhangLaden(alex.adresse.konto, n.kennung)
        val ende = System.currentTimeMillis() + 240_000
        while (mia.stand(alex.adresse.konto, n.kennung) != Anhangsstand.DA && System.currentTimeMillis() < ende) Thread.sleep(50)
        val zurueck = java.io.ByteArrayOutputStream()
        mia.anhangOeffnen(alex.adresse.konto, n.kennung, zurueck)
        assertContentEquals(daten, zurueck.toByteArray())
    }

    /** Liest die ersten [mal] Male nur bis [abbrechenBei] (wie ein Netz, das wegbricht) und merkt, ab wo jedes Lesen begann. */
    private class Stolperablage(
        private val innen: Anhangsablage,
        private val abbrechenBei: Long,
        private var mal: Int,
        private val beiErreichen: () -> Unit = {},
    ) : Anhangsablage by innen {
        val anfaenge = java.util.Collections.synchronizedList(mutableListOf<Long>())

        override fun lesen(name: String): java.io.InputStream? {
            val ein = innen.lesen(name) ?: return null
            // Nur die verschlüsselte Datei des großen Anhangs, nicht das Prüfen nach dem Schreiben.
            if (innen.laenge(name)!! < abbrechenBei) return ein
            val stolpern = mal-- > 0
            var pos = 0L
            var erstes = true
            fun merken() {
                if (erstes) { anfaenge += pos; erstes = false }
            }
            return object : java.io.InputStream() {
                override fun read(): Int = ByteArray(1).let { if (read(it, 0, 1) < 0) -1 else it[0].toInt() and 0xFF }
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    merken()
                    if (stolpern && pos >= abbrechenBei) throw java.io.IOException("Netz weg")
                    val k = ein.read(b, off, if (stolpern) minOf(len.toLong(), abbrechenBei - pos).toInt() else len)
                    if (k > 0) pos += k
                    if (pos >= abbrechenBei) beiErreichen()
                    return k
                }
                override fun skip(n: Long): Long = ein.skip(n).also { pos += it }
                override fun close() = ein.close()
            }
        }
    }
}
