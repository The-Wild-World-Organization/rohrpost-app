package de.m3n5ch.rohrpost.server

import de.m3n5ch.rohrpost.kern.Brieftraeger
import de.m3n5ch.rohrpost.kern.Einladungscode
import de.m3n5ch.rohrpost.kern.Eingang
import de.m3n5ch.rohrpost.kern.Fehlerart
import de.m3n5ch.rohrpost.kern.Geraet
import de.m3n5ch.rohrpost.kern.Inhalt
import de.m3n5ch.rohrpost.kern.Nachrichtenart
import de.m3n5ch.rohrpost.kern.Nachrichtenkennung
import de.m3n5ch.rohrpost.kern.Protokollfehler
import de.m3n5ch.rohrpost.kern.SpeicherAblage
import de.m3n5ch.rohrpost.kern.Zertifikatsstelle
import de.m3n5ch.rohrpost.kern.Zustand
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import java.net.ServerSocket
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Beschädigte gespeicherte Sitzungen Ende zu Ende: Der Ausgang bleibt nicht hängen, nichts verschwindet still, und
 * beide Seiten finden von selbst wieder zusammen. Erfundene Namen und Texte.
 */
class BeschaedigteSitzungTest {
    private val server = Testserver(zertifikate = Zertifikatsstelle.erzeugen())
    private val port = ServerSocket(0).use { it.localPort }
    private val engine: EmbeddedServer<*, *> = embeddedServer(CIO, port = port, host = "127.0.0.1") { rohrpost(server.dienst) }.start(wait = false)
    private val offen = mutableListOf<Brieftraeger>()

    private val ablageA = SpeicherAblage()
    private val ablageM = SpeicherAblage()
    private val alex = Brieftraeger.einrichten(ablageA, "http://127.0.0.1:$port", TESTCODE, "Alex")!!.also { offen += it }
    private val mia = einladen("Mia", ablageM)
    private val tom = einladen("Tom", SpeicherAblage())
    private val a = alex.adresse.konto
    private val m = mia.adresse.konto
    private val t = tom.adresse.konto

    @AfterTest
    fun aufraeumen() {
        offen.forEach { it.beenden() }
        engine.stop(0, 0)
        server.beenden()
    }

    private fun einladen(name: String, ablage: SpeicherAblage): Brieftraeger {
        val neu = Brieftraeger.annehmen(ablage, Einladungscode.lesen(alex.einladen(name).zuText()), name).also { offen += it }
        assertTrue(neu.zustellen())
        alex.abholen()
        assertTrue(alex.zustellen())
        neu.abholen()
        return neu
    }

    private fun austauschen() = repeat(4) {
        for (h in offen) {
            h.abholen()
            assertTrue(h.zustellen())
        }
    }

    private fun beschaedigen(ablage: SpeicherAblage, praefix: String) {
        val alle = ablage.schluessel(praefix)
        assertTrue(alle.isNotEmpty())
        for (s in alle) ablage.schreiben(s, ByteArray(100) { 0x7F })
    }

    private fun texte(h: Brieftraeger, gespraech: String) = h.verlauf.nachrichten(gespraech).filter { it.art == Nachrichtenart.TEXT }.mapNotNull { it.text }

    private fun unlesbare(h: Brieftraeger, gespraech: String) = h.verlauf.nachrichten(gespraech).count { it.art == Nachrichtenart.UNLESBAR }

    @Test
    fun sendenHaeltDenAusgangNichtAuf() {
        austauschen()
        beschaedigen(ablageA, "sitzung/$m/")
        val an = alex.schreiben(m, "Hallo Mia")
        alex.schreiben(t, "Hallo Tom")
        austauschen()
        assertEquals(listOf("Hallo Mia"), texte(mia, a))
        assertEquals(listOf("Hallo Tom"), texte(tom, a))
        assertEquals(Zustand.ANGEKOMMEN, alex.verlauf.nachricht(m, an.kennung)!!.zustand)
    }

    @Test
    fun empfangenZeigtDieVerloreneUndHeiltOhneZutun() {
        austauschen()
        beschaedigen(ablageM, "sitzung/$a/")
        alex.schreiben(m, "Geht verloren")
        austauschen()
        assertEquals(1, unlesbare(mia, a))
        // Mia hat nichts getan, trotzdem kommt die nächste an.
        alex.schreiben(m, "Kommt an")
        austauschen()
        assertEquals(listOf("Kommt an"), texte(mia, a))
        assertEquals(1, unlesbare(mia, a))
    }

    @Test
    fun gruppeMitBeschaedigterSitzungUndBeschaedigtemEigenenSenderKey() {
        val g = alex.gruppeAnlegen("Familie", listOf(m, t))
        austauschen()
        alex.schreiben(g, "Eins")
        austauschen()
        beschaedigen(ablageA, "sitzung/$m/")
        alex.schreiben(g, "Zwei")
        austauschen()
        beschaedigen(ablageA, "senderkey/$a/")
        alex.schreiben(g, "Drei")
        austauschen()
        for (h in listOf(mia, tom)) {
            assertEquals(listOf("Eins", "Zwei", "Drei"), texte(h, g))
            assertEquals(0, unlesbare(h, a))
        }
    }

    @Test
    fun beschaedigterFremderSenderKeyWirdNeuAngefordertUndDieVerloreneGezeigt() {
        val g = alex.gruppeAnlegen("Familie", listOf(m, t))
        austauschen()
        alex.schreiben(g, "Eins")
        austauschen()
        beschaedigen(ablageM, "senderkey/$a/")
        alex.schreiben(g, "Zwei")
        austauschen()
        alex.schreiben(g, "Drei")
        austauschen()
        assertEquals(listOf("Eins", "Drei"), texte(mia, g))
        assertEquals(1, unlesbare(mia, a))
        assertEquals(listOf("Eins", "Zwei", "Drei"), texte(tom, g))
    }

    /** Zwischen Handy und eigenem PC gibt es kein Gespräch, in dem „unlesbar“ stehen könnte. Aber es heilt genauso. */
    @Test
    fun eigenerPcFindetVonSelbstZurueck() {
        austauschen()
        val ablagePc = SpeicherAblage()
        val sitzung = Brieftraeger.koppeln(ablagePc, "http://127.0.0.1:$port", "RECHNER-7")
        alex.geraetKoppeln(sitzung.text)
        val pc = assertNotNull(sitzung.warten()).also { offen += it }
        alex.schreiben(m, "Eins")
        austauschen()
        assertTrue("Eins" in texte(pc, m))
        // Mehrmals, weil libsignal zwischen zwei unbestätigten Sitzungen nach dem Zufall der Schlüssel wählt.
        for (runde in 1..4) {
            beschaedigen(ablagePc, "sitzung/$a/")
            alex.schreiben(m, "Zwei $runde")
            austauschen()
            alex.schreiben(m, "Drei $runde")
            austauschen()
            assertTrue("Drei $runde" in texte(pc, m), "Runde $runde")
        }
        beschaedigen(ablageA, "sitzung/$a/")
        alex.schreiben(m, "Vier")
        austauschen()
        assertTrue("Vier" in texte(pc, m))
        assertEquals(listOf("Eins") + (1..4).flatMap { listOf("Zwei $it", "Drei $it") } + "Vier", texte(mia, a))
    }

    /** Der PC erscheint beim Server erst mit seinen Prekeys. Was davor und gleich danach geschrieben wird, bekommt er trotzdem. */
    @Test
    fun beimKoppelnGehtDemPcNichtsVerloren() {
        austauschen()
        val sitzung = Brieftraeger.koppeln(SpeicherAblage(), "http://127.0.0.1:$port", "RECHNER-7")
        alex.schreiben(m, "Vor dem Koppeln")
        alex.geraetKoppeln(sitzung.text)
        // Zwei Anläufe ohne sichtbaren PC, dazwischen eine Nachricht: Weder die leere Geräteliste noch ein früher Stand des Verlaufs darf bleiben.
        alex.anstossen()
        Thread.sleep(300)
        alex.schreiben(m, "Während des Koppelns")
        assertTrue(alex.zustellen())
        val pc = assertNotNull(sitzung.warten()).also { offen += it }
        alex.schreiben(m, "Danach")
        val erwartet = listOf("Vor dem Koppeln", "Während des Koppelns", "Danach")
        val ende = System.currentTimeMillis() + 20_000
        while (texte(pc, m).size < erwartet.size && System.currentTimeMillis() < ende) {
            alex.anstossen()
            austauschen()
            pc.anstossen()
            Thread.sleep(50)
        }
        assertEquals(erwartet, texte(pc, m))
    }

    /** Zweimal binnen einer Stunde beschädigt: Die Bremse für andere Fehler gilt hier nicht, sonst bliebe Mia so lange taub. */
    @Test
    fun jedeBeschaedigungHeiltAuchKurzHintereinander() {
        austauschen()
        for (runde in 1..2) {
            beschaedigen(ablageM, "sitzung/$a/")
            alex.schreiben(m, "Verloren $runde")
            austauschen()
            assertEquals(runde, unlesbare(mia, a))
            alex.schreiben(m, "Kommt an $runde")
            austauschen()
            assertEquals("Kommt an $runde", texte(mia, a).last())
        }
        assertEquals(2, unlesbare(mia, a))
    }

    /** Der Schaden zeigt sich nur beim Entschlüsseln: libsignal verschlüsselt mit der Sitzung weiter, ohne zu klagen. */
    @Test
    fun schadenNurAnDerEmpfangsseiteHeiltAuch() {
        austauschen()
        val name = ablageM.schluessel("sitzung/$a/").single()
        val gut = ablageM.lesen(name)!!
        val zeit = System.currentTimeMillis()
        fun text() = Inhalt.Text(Nachrichtenkennung.neu(), zeit, "Probe")
        val probe = Geraet.oeffnen(kopie(ablageA)).verschluesseln(listOf(mia.adresse), text(), { null }).single()
        val kaputt = gut.indices.map { i -> gut.copyOf().also { it[i] = (it[i].toInt() xor 0x55).toByte() } }.first { bytes ->
            fun geraet() = Geraet.oeffnen(kopie(ablageM).also { it.schreiben(name, bytes) })
            val empfang = runCatching { geraet().entschluesseln(Eingang(alex.adresse, probe.art, probe.daten)) }.exceptionOrNull()
            (empfang as? Protokollfehler)?.art == Fehlerart.UNGUELTIG &&
                runCatching { geraet().verschluesseln(listOf(alex.adresse), text(), { null }) }.isSuccess
        }
        ablageM.schreiben(name, kaputt)
        alex.schreiben(m, "Eins")
        austauschen()
        assertEquals(1, unlesbare(mia, a))
        alex.schreiben(m, "Zwei")
        austauschen()
        assertEquals(listOf("Zwei"), texte(mia, a))
        mia.schreiben(a, "Drei")
        austauschen()
        assertEquals("Drei", texte(alex, m).last())
        assertEquals(1, unlesbare(mia, a))
        assertEquals(0, unlesbare(alex, m))
    }

    /** Dieselben Bytes zweimal (der Absender hat die Anfrage wiederholt), beide vor ihrem Sender Key: kein „unlesbar“. */
    @Test
    fun doppelteWartendeGruppennachrichtErscheintNichtAlsUnlesbar() {
        val g = alex.gruppeAnlegen("Familie", listOf(m, t))
        austauschen()
        mia.schreiben(t, "Hallo Tom")
        austauschen()
        tom.pushToken("token-tom-synthetisch")
        mia.schreiben(g, "Doppelt unterwegs")
        assertTrue(mia.zustellen())
        fun pushs() = server.push.gesendet.filter { it.first == "token-tom-synthetisch" }.map { it.second }
        val ende = System.currentTimeMillis() + 10_000
        while (pushs().size < 2 && System.currentTimeMillis() < ende) Thread.sleep(20)
        val (schluessel, nachricht) = pushs()
        tom.push(nachricht)
        tom.push(nachricht + ("k" to "999999"))
        tom.push(schluessel)
        assertEquals(listOf("Doppelt unterwegs"), texte(tom, g))
        assertEquals(0, unlesbare(tom, m))
    }

    private fun kopie(von: SpeicherAblage) = SpeicherAblage().also { k -> von.schluessel("").forEach { k.schreiben(it, von.lesen(it)!!) } }
}
