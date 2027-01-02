package de.m3n5ch.rohrpost.server

import de.m3n5ch.rohrpost.kern.Vertrauen
import java.util.concurrent.TimeUnit
import java.util.concurrent.CountDownLatch
import de.m3n5ch.rohrpost.kern.Anhangsablage
import de.m3n5ch.rohrpost.kern.Anhangsstand
import de.m3n5ch.rohrpost.kern.Brieftraeger
import de.m3n5ch.rohrpost.kern.Einladungscode
import de.m3n5ch.rohrpost.kern.Linkvorschau
import de.m3n5ch.rohrpost.kern.Nachrichtenkennung
import de.m3n5ch.rohrpost.kern.SpeicherAblage
import de.m3n5ch.rohrpost.kern.SpeicherAnhangsablage
import de.m3n5ch.rohrpost.kern.Verfall
import de.m3n5ch.rohrpost.kern.Zustand
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.ServerSocket
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Paket „Nicht angekommen“: Was der Server nach 30 Tagen wegräumt, geht noch einmal hinaus. Alles synthetisch. */
class VerfallTest {
    private val server = Testserver()
    private val port = ServerSocket(0).use { it.localPort }
    private var engine: EmbeddedServer<*, *>? = null
    private val offen = mutableListOf<Brieftraeger>()
    private val tag = 24L * 60 * 60 * 1000

    @BeforeTest
    fun starten() {
        engine = embeddedServer(CIO, port = port, host = "127.0.0.1") { rohrpost(server.dienst) }.start(wait = false)
    }

    @AfterTest
    fun aufraeumen() {
        offen.forEach { it.beenden() }
        engine?.stop(0, 0)
        server.beenden()
    }

    private fun Brieftraeger.merken() = also { offen += it }

    private val ablageAlex = SpeicherAblage()
    private var beimHochladen: () -> Unit = {}
    private val anhaengeAlex = object : Anhangsablage {
        private val basis = SpeicherAnhangsablage()
        override fun schreiben(name: String, block: (OutputStream) -> Unit) = basis.schreiben(name, block)
        override fun lesen(name: String): InputStream? = basis.lesen(name).also { beimHochladen() }
        override fun laenge(name: String) = basis.laenge(name)
        override fun loeschen(name: String) = basis.loeschen(name)
        override fun namen() = basis.namen()
    }

    /** Gesetzt bleibt Alex’ Uhr stehen: Dann sendet auch der Hintergrund noch nichts neu. */
    private var uhrAlex: Long? = null

    private fun alex() = Brieftraeger.einrichten(
        ablageAlex, "http://127.0.0.1:$port", TESTCODE, "Alex", uhr = { uhrAlex ?: server.jetzt }, anhaenge = anhaengeAlex,
    )!!.merken()

    private fun einladen(alex: Brieftraeger, name: String): Brieftraeger {
        val neu = Brieftraeger.annehmen(SpeicherAblage(), Einladungscode.lesen(alex.einladen(name).zuText()), name, uhr = { server.jetzt }).merken()
        assertTrue(neu.zustellen())
        alex.abholen()
        return neu
    }

    /** 31 Tage vergehen, der Server räumt weg, was niemand abgeholt hat. */
    private fun monatVergeht() {
        server.jetzt += 31 * tag
        server.dienst.anhaenge.loeschen(server.dienst.speicher.aufraeumen(server.jetzt))
    }

    private fun austauschen(von: Brieftraeger, nach: Brieftraeger) {
        nach.abholen()
        assertTrue(nach.zustellen())
        von.abholen()
    }

    private fun Brieftraeger.verfallVon(konto: String, kennung: Nachrichtenkennung) = verfall(verlauf.nachricht(konto, kennung)!!)

    @Test
    fun verfalleneNachrichtGehtVonSelbstNochEinmalHinaus() {
        val alex = alex()
        val mia = einladen(alex, "Mia")
        val konto = mia.adresse.konto
        val n = alex.schreiben(konto, "Kommst du Samstag?")
        assertTrue(alex.zustellen())
        assertNull(alex.verfallVon(konto, n.kennung))

        uhrAlex = server.jetzt
        monatVergeht()
        mia.abholen()
        assertTrue(mia.verlauf.nachrichten(alex.adresse.konto).isEmpty())
        uhrAlex = null
        assertEquals(Verfall.WIRD_VERSUCHT, alex.verfallVon(konto, n.kennung))

        assertTrue(alex.zustellen())
        austauschen(alex, mia)
        assertEquals("Kommst du Samstag?", mia.verlauf.nachrichten(alex.adresse.konto).single().text)
        assertEquals(Zustand.ANGEKOMMEN, alex.verlauf.nachricht(konto, n.kennung)!!.zustand)
        assertNull(alex.verfallVon(konto, n.kennung))
    }

    @Test
    fun nachDreiVersuchenIstDerMenschDran() {
        val alex = alex()
        val mia = einladen(alex, "Mia")
        val konto = mia.adresse.konto
        val n = alex.schreiben(konto, "Hallo?")
        assertTrue(alex.zustellen())
        repeat(Brieftraeger.VERFALL_VERSUCHE) {
            monatVergeht()
            assertTrue(alex.zustellen())
            assertEquals(Verfall.WIRD_VERSUCHT, alex.verfallVon(konto, n.kennung))
            assertFalse(alex.erneutSenden(konto, n.kennung))
        }
        monatVergeht()
        assertTrue(alex.zustellen())
        assertEquals(Verfall.NICHT_ANGEKOMMEN, alex.verfallVon(konto, n.kennung))

        assertTrue(alex.erneutSenden(konto, n.kennung))
        assertEquals(Verfall.WIRD_VERSUCHT, alex.verfallVon(konto, n.kennung))
        assertTrue(alex.zustellen())
        austauschen(alex, mia)
        assertEquals("Hallo?", mia.verlauf.nachrichten(alex.adresse.konto).single().text)
        assertEquals(Zustand.ANGEKOMMEN, alex.verlauf.nachricht(konto, n.kennung)!!.zustand)
    }

    /** Verloren ging nur die Bestätigung: Die Nachricht steht danach nicht doppelt da, der Haken kommt nach. */
    @Test
    fun verloreneBestaetigungGibtKeinDoppel() {
        val alex = alex()
        val mia = einladen(alex, "Mia")
        val konto = mia.adresse.konto
        val n = alex.schreiben(konto, "Einmal reicht")
        assertTrue(alex.zustellen())
        mia.abholen()
        assertTrue(mia.zustellen())
        monatVergeht()
        assertTrue(alex.zustellen())
        austauschen(alex, mia)
        assertEquals(1, mia.verlauf.nachrichten(alex.adresse.konto).size)
        assertEquals(Zustand.ANGEKOMMEN, alex.verlauf.nachricht(konto, n.kennung)!!.zustand)
    }

    @Test
    fun anhangWirdNeuHochgeladen() {
        val alex = alex()
        val mia = einladen(alex, "Mia")
        val foto = ByteArray(5_000) { (it % 251).toByte() }
        alex.anhangSenden(mia.adresse.konto, foto.inputStream(), foto.size.toLong(), "image/jpeg")
        assertTrue(alex.zustellen())
        monatVergeht()
        assertTrue(alex.zustellen())
        austauschen(alex, mia)
        val da = mia.verlauf.nachrichten(alex.adresse.konto).single()
        val ende = System.currentTimeMillis() + 10_000
        while (mia.verlauf.nachricht(alex.adresse.konto, da.kennung)!!.anhang!!.stand != Anhangsstand.DA) {
            assertTrue(System.currentTimeMillis() < ende, "Anhang nicht geladen")
            Thread.sleep(20)
        }
        val zurueck = ByteArrayOutputStream()
        mia.anhangOeffnen(alex.adresse.konto, da.kennung, zurueck)
        assertContentEquals(foto, zurueck.toByteArray())
    }

    @Test
    fun inDerGruppeZaehltJedesMitglied() {
        val alex = alex()
        val mia = einladen(alex, "Mia")
        val lina = einladen(alex, "Lina")
        val g = alex.gruppeAnlegen("Familie", listOf(mia.adresse.konto, lina.adresse.konto))
        assertTrue(alex.zustellen())
        for (h in listOf(mia, lina)) austauschen(alex, h)
        val n = alex.schreiben(g, "Essen um sieben")
        assertTrue(alex.zustellen())
        austauschen(alex, mia)

        monatVergeht()
        assertEquals(Verfall.WIRD_VERSUCHT, alex.verfallVon(g, n.kennung))
        assertTrue(alex.zustellen())
        austauschen(alex, lina)
        austauschen(alex, mia)
        assertEquals(1, mia.verlauf.nachrichten(g).count { it.kennung == n.kennung })
        assertEquals(1, lina.verlauf.nachrichten(g).count { it.kennung == n.kennung })
        assertNull(alex.verfallVon(g, n.kennung))
        assertEquals(Zustand.ANGEKOMMEN, alex.verlauf.nachricht(g, n.kennung)!!.zustand)
    }

    /** Wer sie schon hat, bekommt eine Gruppennachricht nicht noch einmal, nur wer sie nicht hat. */
    @Test
    fun inDerGruppeGehtSieNurAnWenSieFehlt() {
        val alex = alex()
        val mia = einladen(alex, "Mia")
        val lina = einladen(alex, "Lina")
        val g = alex.gruppeAnlegen("Familie", listOf(mia.adresse.konto, lina.adresse.konto))
        assertTrue(alex.zustellen())
        for (h in listOf(mia, lina)) austauschen(alex, h)
        alex.schreiben(g, "Essen um sieben")
        assertTrue(alex.zustellen())
        austauschen(alex, mia)
        monatVergeht()
        assertTrue(alex.zustellen())
        assertEquals(0, wartende(mia))
        assertEquals(1, wartende(lina))
    }

    private fun wartende(b: Brieftraeger): Int = server.db.transaktion { v ->
        v.prepareStatement("SELECT COUNT(*) FROM nachrichten WHERE konto = ?").use { a ->
            a.setString(1, b.adresse.konto)
            a.executeQuery().use { it.next(); it.getInt(1) }
        }
    }

    /** Neues Handy mit neuem Schlüssel: Das Neusenden scheitert zuerst, steht als „nicht gesendet“ da und geht mit dem Beleg hinaus. */
    @Test
    fun geaenderterSchluesselHaeltSieNichtFest() {
        val alex = alex()
        val mia = einladen(alex, "Mia")
        val konto = mia.adresse.konto
        val n = alex.anhangSenden(konto, ByteArray(2_000).inputStream(), 2_000, "image/jpeg", text = "Bist du da?")
        assertTrue(alex.zustellen())
        // Der Wechsel liegt zwischen Hochladen und Senden, egal welcher Faden neu sendet.
        var neu: Brieftraeger? = null
        beimHochladen = {
            beimHochladen = {}
            val ablage = SpeicherAblage()
            Brieftraeger.ersatzAnnehmen(ablage, Einladungscode.lesen(alex.ersatzEinladen(konto).zuText()))
            neu = Brieftraeger.ohneSicherungWeiter(ablage, "Mia", uhr = { server.jetzt }).merken()
        }
        monatVergeht()
        assertTrue(alex.zustellen())
        assertEquals(Zustand.NICHT_GESENDET, alex.verlauf.nachricht(konto, n.kennung)!!.zustand)
        assertNull(alex.verfallVon(konto, n.kennung))
        assertTrue(neu!!.zustellen())
        alex.abholen()
        assertTrue(alex.zustellen())
        neu.abholen()
        assertEquals("Bist du da?", assertNotNull(neu.verlauf.nachricht(alex.adresse.konto, n.kennung)).text)
    }

    /** Mit dem alten Handy fällt sein Postfach weg. Wer noch auf „angekommen“ wartet, schickt von selbst noch einmal, sonst niemand. */
    @Test
    fun neuesHandyBekommtWasImFachDesAltenLag() {
        val alex = alex()
        val mia = einladen(alex, "Mia")
        val konto = mia.adresse.konto
        alex.abholen()
        val angekommen = alex.schreiben(konto, "Schon da")
        assertTrue(alex.zustellen())
        austauschen(alex, mia)
        assertEquals(Zustand.ANGEKOMMEN, alex.verlauf.nachricht(konto, angekommen.kennung)!!.zustand)
        val text = alex.schreiben(konto, "Liegt noch im Fach")
        val bild = alex.anhangSenden(konto, ByteArray(2_000).inputStream(), 2_000, "image/jpeg")
        assertTrue(alex.zustellen())

        server.jetzt += tag
        val vorher = server.dienst.speicher.wechsel()
        val ablage = SpeicherAblage()
        Brieftraeger.ersatzAnnehmen(ablage, Einladungscode.lesen(alex.ersatzEinladen(konto).zuText()))
        val neu = Brieftraeger.ohneSicherungWeiter(ablage, "Mia", uhr = { server.jetzt }).merken()
        assertTrue(neu.zustellen())
        assertNotEquals(vorher, server.dienst.speicher.wechsel())
        assertTrue(neu.verlauf.nachrichten(alex.adresse.konto).isEmpty())

        alex.abholen()
        assertTrue(alex.zustellen())
        austauschen(alex, neu)
        assertEquals(setOf(text.kennung, bild.kennung), neu.verlauf.nachrichten(alex.adresse.konto).map { it.kennung }.toSet())
        assertEquals(Zustand.ANGEKOMMEN, alex.verlauf.nachricht(konto, text.kennung)!!.zustand)
        // Danach ist Ruhe: derselbe Wert löst nichts mehr aus.
        alex.abholen()
        assertTrue(alex.zustellen())
        assertEquals(0, wartende(neu))
    }

    /** Neues Handy ohne Backup, also mit neuem Schlüssel. */
    private fun neuesHandy(alex: Brieftraeger, konto: String): Brieftraeger {
        val ablage = SpeicherAblage()
        Brieftraeger.ersatzAnnehmen(ablage, Einladungscode.lesen(alex.ersatzEinladen(konto).zuText()))
        return Brieftraeger.ohneSicherungWeiter(ablage, "Mia", uhr = { server.jetzt }).merken()
    }

    /** Der neue Schlüssel ist noch nicht bestätigt: Nachgesendetes scheitert erst und geht mit dem Beleg hinaus, auch zehn Tage Altes und in Gruppen. */
    @Test
    fun nachgesendetesWartetAufDenNeuenSchluessel() {
        val alex = alex()
        val mia = einladen(alex, "Mia")
        val lina = einladen(alex, "Lina")
        val konto = mia.adresse.konto
        val g = alex.gruppeAnlegen("Familie", listOf(konto, lina.adresse.konto))
        assertTrue(alex.zustellen())
        for (h in listOf(mia, lina)) austauschen(alex, h)
        val text = alex.schreiben(konto, "Zu zweit")
        val inGruppe = alex.schreiben(g, "In der Gruppe")
        assertTrue(alex.zustellen())
        austauschen(alex, lina)

        server.jetzt += 10 * tag
        val neu = neuesHandy(alex, konto)
        assertTrue(neu.zustellen())
        // Die Vorstellung mit dem Beleg ist noch unterwegs, der neue Schlüssel steht schon beim Server.
        postfachLeeren(alex)
        alex.abholen()
        assertTrue(alex.zustellen())
        assertEquals(Vertrauen.GEAENDERT, alex.vertrauen(konto))
        assertEquals(Zustand.NICHT_GESENDET, alex.verlauf.nachricht(konto, text.kennung)!!.zustand)
        assertEquals(Zustand.GESENDET, alex.verlauf.haken(g, inGruppe.kennung)[konto])

        alex.aenderungAnnehmen(konto, alex.schluesselmarke(konto)!!)
        assertTrue(alex.zustellen())
        austauschen(alex, neu)
        assertNotNull(neu.verlauf.nachricht(alex.adresse.konto, text.kennung))
        assertEquals(Zustand.ANGEKOMMEN, alex.verlauf.nachricht(konto, text.kennung)!!.zustand)
        // Die Gruppe selbst kennt das neue Handy noch nicht, angekommen ist die Nachricht beim Server aber.
        assertTrue(alex.verlauf.haken(g, inGruppe.kennung)[konto] != Zustand.NICHT_GESENDET)
    }

    /** Mias neuer Schlüssel ist gesperrt, in der Gruppe [g] hat nur Lina die Nachricht [inGruppe]. */
    private inner class GesperrteGruppe(senden: (Brieftraeger, String) -> Nachrichtenkennung = { b, g -> b.schreiben(g, "In der Gruppe").kennung }) {
        val alex = alex()
        private val mia = einladen(alex, "Mia")
        val lina = einladen(alex, "Lina")
        val konto = mia.adresse.konto
        val g = alex.gruppeAnlegen("Familie", listOf(konto, lina.adresse.konto))
        val neu: Brieftraeger
        val inGruppe: Nachrichtenkennung

        init {
            assertTrue(alex.zustellen())
            for (h in listOf(mia, lina)) austauschen(alex, h)
            server.jetzt += tag
            neu = neuesHandy(alex, konto)
            assertTrue(neu.zustellen())
            postfachLeeren(alex)
            alex.schreiben(konto, "Bist du das?")
            assertTrue(alex.zustellen())
            assertEquals(Vertrauen.GEAENDERT, alex.vertrauen(konto))
            inGruppe = senden(alex, g)
            assertTrue(alex.zustellen())
            austauschen(alex, lina)
            assertEquals(mapOf(konto to Zustand.NICHT_GESENDET, lina.adresse.konto to Zustand.ANGEKOMMEN), haken())
        }

        fun haken() = alex.verlauf.haken(g, inGruppe)
        fun gesamt() = alex.verlauf.nachricht(g, inGruppe)!!.zustand
        fun annehmen() = alex.aenderungAnnehmen(konto, alex.schluesselmarke(konto)!!)

        /** Nimmt den Schlüssel an, ohne dass etwas hinausgeht. */
        fun annehmenOhneNetz() {
            engine!!.stop(0, 0)
            annehmen()
        }

        /** Stellen im Ausgang, an denen [text] steht. */
        fun imAusgang(text: String): List<Int> {
            val gesucht = text.encodeToByteArray().toString(Charsets.ISO_8859_1)
            return ablageAlex.schluessel("ausgang/").withIndex()
                .filter { (_, s) -> gesucht in ablageAlex.lesen(s)!!.toString(Charsets.ISO_8859_1) }.map { it.index }
        }
    }

    /** Neu in die Gruppe geschrieben, während der Schlüssel eines Mitglieds gesperrt ist: Nach dem Annehmen bekommt es das auch. */
    @Test
    fun gruppennachrichtAnGesperrtesMitgliedGehtNachDemAnnehmenHinaus(): Unit = with(GesperrteGruppe()) {
        val beiLina = wartende(lina)
        annehmen()
        assertTrue(alex.zustellen())
        assertEquals(Zustand.GESENDET, haken()[konto])
        // Wer sie schon hat, bekommt sie nicht noch einmal.
        assertEquals(Zustand.ANGEKOMMEN, haken()[lina.adresse.konto])
        assertEquals(beiLina, wartende(lina))
    }

    /** Die nachgereichte Nachricht zählt wie jede andere: Sie ist erst „angekommen“, wenn alle sie haben, und geht nach einem Monat noch einmal hinaus. */
    @Test
    fun nachgereichtesInDerGruppeZaehltWiederAlsUnterwegs(): Unit = with(GesperrteGruppe()) {
        assertEquals(Zustand.ANGEKOMMEN, gesamt())
        annehmen()
        assertTrue(alex.zustellen())
        assertEquals(Zustand.GESENDET, gesamt())
        // Das neue Handy holt alles ab, kennt die Gruppe aber noch nicht und bestätigt nur die Nachricht zu zweit.
        austauschen(alex, neu)
        monatVergeht()
        assertEquals(0, wartende(neu))
        assertTrue(alex.zustellen())
        assertTrue(wartende(neu) > 0)
    }

    /** Gleich nach dem Annehmen bearbeitet: Die Bearbeitung darf die Nachricht nicht überholen. */
    @Test
    fun bearbeitungUeberholtNachgereichtesNicht(): Unit = with(GesperrteGruppe()) {
        annehmenOhneNetz()
        alex.bearbeiten(g, inGruppe, "Neuer Text")
        assertEquals(1, imAusgang("In der Gruppe").size)
        assertEquals(1, imAusgang("Neuer Text").size)
        assertTrue(imAusgang("In der Gruppe").single() < imAusgang("Neuer Text").single())
    }

    /** „Bei mir löschen“ hält auch Nachgereichtes auf. Eine Bearbeitung für die, die sie schon haben, geht weiter hinaus. */
    @Test
    fun geloeschtesWirdNichtNachgereicht(): Unit = with(GesperrteGruppe()) {
        annehmenOhneNetz()
        alex.bearbeiten(g, inGruppe, "Neuer Text")
        alex.loeschen(g, inGruppe, fuerAlle = false)
        assertEquals(emptyList(), imAusgang("In der Gruppe"))
        assertEquals(1, imAusgang("Neuer Text").size)
    }

    /** Ein Anhang wird dafür neu hochgeladen und geht danach auch nur an das Mitglied, dem er fehlt. */
    @Test
    fun anhangAnGesperrtesMitgliedGehtNurAnDieses(): Unit =
        with(GesperrteGruppe { b, g -> b.anhangSenden(g, ByteArray(2_000).inputStream(), 2_000, "image/jpeg").kennung }) {
            val beiLina = wartende(lina)
            annehmen()
            assertTrue(alex.zustellen())
            assertEquals(mapOf(konto to Zustand.GESENDET, lina.adresse.konto to Zustand.ANGEKOMMEN), haken())
            assertEquals(beiLina, wartende(lina))
        }

    private fun postfachLeeren(b: Brieftraeger) = server.db.transaktion { v ->
        v.prepareStatement("DELETE FROM nachrichten WHERE konto = ?").use { a ->
            a.setString(1, b.adresse.konto)
            a.executeUpdate()
        }
    }

    /** „Trotzdem weiterschreiben“ lässt keinen zweiten Hinweis zurück, der nächste Wechsel bringt einen, und „Verstanden“ meldet sich. */
    @Test
    fun nachDemAnnehmenBringtErstDerNaechsteWechselEinenHinweis() {
        val alex = alex()
        val mia = einladen(alex, "Mia")
        val konto = mia.adresse.konto
        fun wechseln() {
            server.jetzt += tag
            assertTrue(neuesHandy(alex, konto).zustellen())
            // Ohne die Vorstellung mit dem Beleg: Der neue Schlüssel kommt nur über das Bündel vom Server.
            postfachLeeren(alex)
            alex.abholen()
            alex.schreiben(konto, "Hallo")
            assertTrue(alex.zustellen())
        }
        wechseln()
        assertEquals(Vertrauen.GEAENDERT, alex.vertrauen(konto))
        assertTrue(alex.neueSchluessel().isEmpty())
        val alt = alex.schluesselmarke(konto)!!
        alex.aenderungAnnehmen(konto, alt)
        assertTrue(alex.zustellen())
        assertEquals(Vertrauen.UNGEPRUEFT, alex.vertrauen(konto))
        assertTrue(alex.neueSchluessel().isEmpty())

        wechseln()
        assertEquals(Vertrauen.UNGEPRUEFT, alex.vertrauen(konto))
        val neu = alex.neueSchluessel().getValue(konto)
        alex.neuenSchluesselGesehen(konto, alt)
        assertEquals(mapOf(konto to neu), alex.neueSchluessel(), "„Verstanden“ galt dem vorigen Schlüssel")
        val gemeldet = java.util.concurrent.atomic.AtomicInteger()
        alex.beobachten { gemeldet.incrementAndGet() }
        alex.neuenSchluesselGesehen(konto, neu)
        assertTrue(gemeldet.get() > 0)
        assertTrue(alex.neueSchluessel().isEmpty())
        assertEquals(Vertrauen.UNGEPRUEFT, alex.vertrauen(konto))
    }

    /** Die App kennt `wechsel` noch nicht, beim Server steht aber schon ein Wert: Dann ging schon ein Postfach verloren. */
    @Test
    fun wechselVorDerNeuenFassungZaehlt() {
        val alex = alex()
        val mia = einladen(alex, "Mia")
        val konto = mia.adresse.konto
        val n = alex.schreiben(konto, "Liegt noch im Fach")
        assertTrue(alex.zustellen())
        server.jetzt += tag
        val neu = neuesHandy(alex, konto)
        assertTrue(neu.zustellen())
        ablageAlex.loeschen("netz/wechsel")

        alex.abholen()
        assertTrue(alex.zustellen())
        neu.abholen()
        assertNotNull(neu.verlauf.nachricht(alex.adresse.konto, n.kennung))
    }

    /** Bricht das Nachsenden ab, bevor es den neuen Wert merkt, liegt danach nichts doppelt im Ausgang. */
    @Test
    fun nachsendenReihtNichtsDoppeltEin() {
        val alex = alex()
        val mia = einladen(alex, "Mia")
        val konto = mia.adresse.konto
        alex.anhangSenden(konto, ByteArray(2_000).inputStream(), 2_000, "image/jpeg")
        assertTrue(alex.zustellen())
        alex.schreiben(konto, "Zweite")
        assertTrue(alex.zustellen())
        server.jetzt += tag
        assertTrue(neuesHandy(alex, konto).zustellen())

        // Das Hochladen hält den Ausgang fest, solange gezählt wird.
        val weiter = CountDownLatch(1)
        beimHochladen = { weiter.await(20, TimeUnit.SECONDS) }
        try {
            alex.abholen()
            val einmal = ablageAlex.schluessel("ausgang/n").size
            assertEquals(2, einmal)
            ablageAlex.schreiben("netz/wechsel", "vorher".encodeToByteArray())
            alex.abholen()
            assertEquals(einmal, ablageAlex.schluessel("ausgang/n").size)
        } finally {
            weiter.countDown()
        }
    }

    /** Ein großer Anhang geht mit dem alten Verweis, aber nur, solange die Datei beim Server noch eine Weile liegt. */
    @Test
    fun grosserAnhangGehtNurMitGenugRestzeitNoch() {
        val alex = alex()
        val mia = einladen(alex, "Mia")
        val konto = mia.adresse.konto
        val gross = Brieftraeger.AUTOMATISCH_MAX + 1
        val alt = alex.anhangSenden(konto, ByteArray(gross.toInt()).inputStream(), gross, "video/mp4")
        assertTrue(alex.zustellen())
        server.jetzt += 20 * tag
        val frisch = alex.anhangSenden(konto, ByteArray(gross.toInt()).inputStream(), gross, "video/mp4")
        assertTrue(alex.zustellen())
        server.jetzt += 8 * tag

        val neu = neuesHandy(alex, konto)
        assertTrue(neu.zustellen())
        alex.abholen()
        assertTrue(alex.zustellen())
        neu.abholen()
        assertNull(neu.verlauf.nachricht(alex.adresse.konto, alt.kennung))
        assertNotNull(neu.verlauf.nachricht(alex.adresse.konto, frisch.kennung))
        assertEquals(Zustand.GESENDET, alex.verlauf.nachricht(konto, alt.kennung)!!.zustand)
    }

    @Test
    fun fehltDieDateiStehtEsDa() {
        val alex = alex()
        val mia = einladen(alex, "Mia")
        val konto = mia.adresse.konto
        val n = alex.anhangSenden(konto, ByteArray(2_000).inputStream(), 2_000, "image/jpeg")
        assertTrue(alex.zustellen())
        anhaengeAlex.namen().forEach { anhaengeAlex.loeschen(it) }
        monatVergeht()
        assertTrue(alex.zustellen())
        assertEquals(Zustand.NICHT_GESENDET, alex.verlauf.nachricht(konto, n.kennung)!!.zustand)
        assertNull(alex.verfallVon(konto, n.kennung))
    }

    /** Beim ersten Start dieser Fassung bleibt Altes liegen, statt Mia mit Vorjährigem zu überschütten. */
    @Test
    fun uraltesBleibtLiegen() {
        // Die Fassung davor sendet nichts neu: Ihre Uhr bleibt beim Zeitsprung stehen.
        uhrAlex = server.jetzt
        val davor = alex()
        val mia = einladen(davor, "Mia")
        val konto = mia.adresse.konto
        val alt = davor.schreiben(konto, "Vom letzten Jahr")
        assertTrue(davor.zustellen())
        server.jetzt += 29 * tag
        uhrAlex = server.jetzt
        val neuer = davor.schreiben(konto, "Von neulich")
        assertTrue(davor.zustellen())
        server.jetzt += 32 * tag
        server.dienst.anhaenge.loeschen(server.dienst.speicher.aufraeumen(server.jetzt))
        // Nach dem Update weiß die App nichts von früheren Prüfungen.
        val ablage = SpeicherAblage()
        ablage.uebernehmen(ablageAlex.schluessel("").filterNot { it.startsWith("verfall/") || it.startsWith("erneut/") }.associateWith { ablageAlex.lesen(it) })
        davor.beenden()
        val danach = Brieftraeger.oeffnen(ablage, uhr = { server.jetzt })!!.merken()
        assertTrue(danach.zustellen())
        assertNull(danach.verfallVon(konto, alt.kennung))
        assertEquals(Verfall.WIRD_VERSUCHT, danach.verfallVon(konto, neuer.kennung))
        mia.abholen()
        assertEquals("Von neulich", mia.verlauf.nachrichten(davor.adresse.konto).single().text)
    }

    @Test
    fun zusaetzeGehenMit() {
        val alex = alex()
        val mia = einladen(alex, "Mia")
        val konto = mia.adresse.konto
        val link = alex.schreiben(konto, "Schau https://example.org/a")
        assertTrue(alex.vorschauAnhaengen(konto, link.kennung, Linkvorschau("https://example.org/a", "Titel", "", null)))
        val abstimmung = alex.abstimmungSenden(konto, "Pizza?", listOf("Ja", "Nein"), false)
        alex.abstimmungBeenden(konto, abstimmung.kennung)
        assertTrue(alex.zustellen())
        monatVergeht()
        assertTrue(alex.zustellen())
        mia.abholen()
        val von = alex.adresse.konto
        assertEquals("Titel", mia.verlauf.nachricht(von, link.kennung)!!.linkvorschau?.titel)
        assertNotNull(mia.verlauf.nachricht(von, abstimmung.kennung)!!.abstimmung!!.beendet)
    }

    /** Frisch Geschriebenes wartet nicht auf Verfallenes. */
    @Test
    fun frischesGehtZuerst() {
        val alex = alex()
        val mia = einladen(alex, "Mia")
        val konto = mia.adresse.konto
        for (text in listOf("Bild 1", "Bild 2")) alex.anhangSenden(konto, ByteArray(2_000).inputStream(), 2_000, "image/jpeg", text = text)
        assertTrue(alex.zustellen())
        // Während das erste verfallene Bild hochgeht, schreibt Alex etwas Neues.
        beimHochladen = {
            beimHochladen = {}
            alex.schreiben(konto, "Bin gleich da")
        }
        monatVergeht()
        assertTrue(alex.zustellen())
        mia.abholen()
        assertEquals("Bild 2", mia.verlauf.nachrichten(alex.adresse.konto).last().text)
    }

    @Test
    fun beschaedigterEintragHaeltAndereNichtAuf() {
        val alex = alex()
        val mia = einladen(alex, "Mia")
        val lina = einladen(alex, "Lina")
        val kaputt = alex.schreiben(lina.adresse.konto, "Kaputt")
        val n = alex.schreiben(mia.adresse.konto, "Heil")
        assertTrue(alex.zustellen())
        // Vor dem Zeitsprung, sonst ist der Hintergrund manchmal schneller.
        ablageAlex.schreiben("reaktion/${lina.adresse.konto}/${kaputt.kennung}", byteArrayOf(9))
        monatVergeht()
        assertTrue(alex.zustellen())
        austauschen(alex, mia)
        assertEquals(Zustand.ANGEKOMMEN, alex.verlauf.nachricht(mia.adresse.konto, n.kennung)!!.zustand)
    }

    /** Einen Monat ohne Netz im Ausgang: Die 30 Tage zählen ab dem Abschicken. */
    @Test
    fun spaetAbgeschicktGiltNichtAlsVerfallen() {
        val alex = alex()
        val mia = einladen(alex, "Mia")
        val konto = mia.adresse.konto
        // Der Zeitsprung liegt zwischen Schreiben und Abschicken, egal welcher Faden hochlädt.
        beimHochladen = {
            beimHochladen = {}
            server.jetzt += 31 * tag
        }
        val n = alex.anhangSenden(konto, ByteArray(2_000).inputStream(), 2_000, "image/jpeg")
        assertTrue(alex.zustellen())
        assertNull(alex.verfallVon(konto, n.kennung))
        monatVergeht()
        assertEquals(Verfall.WIRD_VERSUCHT, alex.verfallVon(konto, n.kennung))
    }

    /** War der PC über einen Monat aus, kann die Bestätigung für ihn verfallen sein: kein falscher Hinweis. */
    @Test
    fun pcNachLangerPauseBehauptetNichts() {
        val alex = alex()
        val mia = einladen(alex, "Mia")
        val konto = mia.adresse.konto
        val sitzung = Brieftraeger.koppeln(SpeicherAblage(), "http://127.0.0.1:$port", "PC", uhr = { server.jetzt })
        alex.geraetKoppeln(sitzung.text)
        val pc = assertNotNull(sitzung.warten()).merken()
        alex.schreiben(konto, "Damit der PC Mia kennt")
        assertTrue(alex.zustellen())
        austauschen(alex, mia)
        pc.abholen()
        val n = pc.schreiben(konto, "Vom PC")
        assertTrue(pc.zustellen())
        mia.abholen()
        assertTrue(mia.zustellen())
        monatVergeht()
        assertNull(pc.verfallVon(konto, n.kennung))
        pc.abholen()
        assertEquals(Zustand.GESENDET, pc.verlauf.nachricht(konto, n.kennung)!!.zustand)
        assertNull(pc.verfallVon(konto, n.kennung))
        // Was danach wirklich liegen bleibt, zeigt er wieder.
        val spaeter = pc.schreiben(konto, "Danach")
        assertTrue(pc.zustellen())
        server.jetzt += 20 * tag
        pc.abholen()
        server.jetzt += 11 * tag
        pc.abholen()
        assertNotNull(pc.verfallVon(konto, spaeter.kennung))
    }
}
