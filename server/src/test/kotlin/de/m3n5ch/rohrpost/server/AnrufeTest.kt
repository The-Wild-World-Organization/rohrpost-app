package de.m3n5ch.rohrpost.server

import de.m3n5ch.rohrpost.kern.Anrufart
import de.m3n5ch.rohrpost.kern.Anrufsignal
import de.m3n5ch.rohrpost.kern.Brieftraeger
import de.m3n5ch.rohrpost.kern.Einladungscode
import de.m3n5ch.rohrpost.kern.Geraeteadresse
import de.m3n5ch.rohrpost.kern.SpeicherAblage
import de.m3n5ch.rohrpost.kern.Zertifikatsstelle
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Anrufsignale (M9a) Ende zu Ende: Briefträger aus dem Kern gegen den echten Server. Die Daten von RingRTC sind hier
 * erfundene Bytes, der Kern reicht sie nur durch. Erfundene Namen.
 */
class AnrufeTest {
    private val turnzugang = Turn(listOf(Iceserver(listOf("stun:s.example:3478")), Iceserver(listOf("turns:t.example:443?transport=tcp"), "b", "k")), 4_000_000_000_000L)

    // Die Uhr des Servers ist die echte, denn das Alter eines Signals zählt ab dem Eingang beim Server.
    private val server = Testserver(zertifikate = Zertifikatsstelle.erzeugen(), jetzt = System.currentTimeMillis(), turn = { turnzugang })
    private val port = ServerSocket(0).use { it.localPort }
    private val engine: EmbeddedServer<*, *> = embeddedServer(CIO, port = port, host = "127.0.0.1") { rohrpost(server.dienst) }.start(wait = false)
    private val adresse = "http://127.0.0.1:$port"
    private val offen = mutableListOf<Brieftraeger>()

    @AfterTest
    fun aufraeumen() {
        offen.forEach { it.beenden() }
        engine.stop(0, 0)
        server.beenden()
    }

    private fun alex() = Brieftraeger.einrichten(SpeicherAblage(), adresse, TESTCODE, "Alex")!!.also { offen += it }

    private fun einladen(alex: Brieftraeger, name: String): Brieftraeger {
        val neu = Brieftraeger.annehmen(SpeicherAblage(), Einladungscode.lesen(alex.einladen(name).zuText()), name).also { offen += it }
        assertTrue(neu.zustellen())
        alex.abholen()
        assertTrue(alex.zustellen())
        neu.abholen()
        return neu
    }

    private class Empfangen(val von: Geraeteadresse, val signal: Anrufsignal, val alterMs: Long, val identitaet: ByteArray)

    private fun empfaenger(b: Brieftraeger): MutableList<Empfangen> {
        val liste = CopyOnWriteArrayList<Empfangen>()
        b.anrufempfang = { von, signal, alter, identitaet -> liste += Empfangen(von, signal, alter, identitaet) }
        return liste
    }

    /** Schickt ein Signal und wartet, bis der Server es angenommen hat (oder nicht). */
    private fun schicken(b: Brieftraeger, konto: String, signal: Anrufsignal): Boolean {
        val ergebnis = LinkedBlockingQueue<Boolean>()
        b.anrufSignal(konto, signal) { ergebnis += it }
        return assertNotNull(ergebnis.poll(30, TimeUnit.SECONDS))
    }

    /** Priorität des letzten Pushs an [token], der Server pusht im Hintergrund. */
    private fun pushFuer(token: String): Boolean? {
        repeat(100) {
            val i = server.push.gesendet.indexOfLast { it.first == token }
            if (i >= 0) return server.push.dringend[i]
            Thread.sleep(50)
        }
        return null
    }

    private fun versiegelteAn(konto: String): List<String?> = server.db.transaktion { v ->
        v.prepareStatement("SELECT absender FROM nachrichten WHERE konto = ?").use { s ->
            s.setString(1, konto)
            s.executeQuery().use { r -> buildList { while (r.next()) add(r.getString(1)) } }
        }
    }

    @Test
    fun angebotAntwortUndAuflegen() {
        val alex = alex()
        val mia = einladen(alex, "Mia")
        val beiAlex = empfaenger(alex)
        val beiMia = empfaenger(mia)
        val nachrichtenVorher = alex.verlauf.nachrichten(mia.adresse.konto).size
        alex.pushToken("push-token-alex-erfunden-0123")
        mia.pushToken("push-token-mia-erfunden-0123456")

        // Mia ruft an: das Angebot geht versiegelt hinaus, der Server sieht keinen Absender.
        val angebot = Anrufsignal(42, Anrufart.ANGEBOT, listOf(byteArrayOf(1, 2, 3)), video = true)
        assertTrue(schicken(mia, alex.adresse.konto, angebot))
        assertEquals(listOf<String?>(null), versiegelteAn(alex.adresse.konto))
        // Nur das Angebot weckt mit hoher Priorität.
        assertEquals(true, pushFuer("push-token-alex-erfunden-0123"))
        alex.abholen()
        val e = beiAlex.single()
        assertEquals(mia.adresse, e.von)
        assertEquals(Anrufart.ANGEBOT, e.signal.art)
        assertEquals(42, e.signal.anruf)
        assertTrue(e.signal.video)
        assertContentEquals(byteArrayOf(1, 2, 3), e.signal.daten.single())
        assertTrue(e.alterMs in 0 until Brieftraeger.ANRUF_MS)
        assertContentEquals(mia.eigeneIdentitaet, e.identitaet)

        // Alex nimmt an, ICE hin und her, Mia legt auf. Nichts davon steht im Verlauf, Bestätigungen gibt es keine.
        assertTrue(schicken(alex, mia.adresse.konto, Anrufsignal(42, Anrufart.ANTWORT, listOf(byteArrayOf(4)), ziel = mia.adresse.geraet)))
        assertTrue(schicken(alex, mia.adresse.konto, Anrufsignal(42, Anrufart.ICE, listOf(byteArrayOf(5), byteArrayOf(6)))))
        assertEquals(false, pushFuer("push-token-mia-erfunden-0123456"))
        mia.abholen()
        assertEquals(listOf(Anrufart.ANTWORT, Anrufart.ICE), beiMia.map { it.signal.art })
        assertContentEquals(alex.eigeneIdentitaet, beiMia.first().identitaet)
        assertTrue(schicken(mia, alex.adresse.konto, Anrufsignal(42, Anrufart.AUFLEGEN, auflegen = 1, geraet = alex.adresse.geraet)))
        alex.abholen()
        assertEquals(Anrufart.AUFLEGEN, beiAlex.last().signal.art)
        assertEquals(1, beiAlex.last().signal.geraet)
        assertEquals(nachrichtenVorher, alex.verlauf.nachrichten(mia.adresse.konto).size)
        assertTrue(alex.zustellen())
        assertTrue(mia.zustellen())
        assertEquals(emptyList(), versiegelteAn(mia.adresse.konto))
        assertEquals(emptyList(), versiegelteAn(alex.adresse.konto))
    }

    @Test
    fun alteFremdeUndSignaleFuerAndereGeraeteKlingelnNicht() {
        val alex = alex()
        val mia = einladen(alex, "Mia")
        val lina = einladen(alex, "Lina")
        val beiAlex = empfaenger(alex)

        // Ein Signal für ein anderes Gerät von Alex überhört dieses Handy.
        assertTrue(schicken(mia, alex.adresse.konto, Anrufsignal(1, Anrufart.BESETZT, ziel = 9)))
        // Älter als eine Minute beim Server: verfallen.
        server.jetzt = System.currentTimeMillis() - Brieftraeger.ANRUF_MS - 1000
        assertTrue(schicken(mia, alex.adresse.konto, Anrufsignal(2, Anrufart.BESETZT)))
        server.jetzt = System.currentTimeMillis()
        alex.abholen()
        assertEquals(emptyList(), beiAlex)

        // Nur Kontakte kann man anrufen: Mia und Lina kennen sich nicht, Gruppen gehen auch nicht.
        assertFailsWith<IllegalArgumentException> { mia.anrufSignal(lina.adresse.konto, Anrufsignal(3, Anrufart.BESETZT)) }
        val gruppe = alex.gruppeAnlegen("Familie", listOf(mia.adresse.konto, lina.adresse.konto))
        assertFailsWith<IllegalArgumentException> { alex.anrufSignal(gruppe, Anrufsignal(4, Anrufart.BESETZT)) }
        assertFailsWith<IllegalArgumentException> { alex.anrufSignal(alex.adresse.konto, Anrufsignal(5, Anrufart.BESETZT)) }
    }

    @Test
    fun turnVomEigenenServer() {
        val alex = alex()
        val turn = assertNotNull(alex.turn())
        assertEquals(2, turn.server.size)
        assertEquals(listOf("turns:t.example:443?transport=tcp"), turn.server[1].adressen)
        assertEquals("b", turn.server[1].benutzer)
        assertEquals("k", turn.server[1].kennwort)
        assertNull(turn.server[0].benutzer)
        assertEquals(4_000_000_000_000L, turn.gueltigBis)
        // Gemerkt: ein zweiter Abruf fragt den Server nicht noch einmal.
        assertTrue(alex.turn() === turn)
    }
}
