package de.m3n5ch.rohrpost.anruf

import de.m3n5ch.rohrpost.kern.Anrufart
import de.m3n5ch.rohrpost.kern.Anrufausgang
import de.m3n5ch.rohrpost.kern.Anrufsignal
import de.m3n5ch.rohrpost.kern.Iceserver
import org.signal.ringrtc.CallManager.CallEndReason
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Wie ein Anruf im Verlauf steht und wie die Identitätsschlüssel an RingRTC gehen (seit M9b). */
class AnrufregelnTest {
    @Test
    fun verbundenZaehltNurDieDauer() {
        for (grund in CallEndReason.entries) {
            assertEquals(Anrufausgang.GESPROCHEN, Anrufregeln.ausgang(eingehend = true, verbunden = true, angenommen = true, grund = grund))
            assertEquals(Anrufausgang.GESPROCHEN, Anrufregeln.ausgang(eingehend = false, verbunden = true, angenommen = false, grund = grund))
        }
    }

    @Test
    fun eingehendOhneVerbindung() {
        // Der andere legt auf, bevor hier jemand annimmt: verpasst.
        assertEquals(Anrufausgang.VERPASST, Anrufregeln.ausgang(true, false, false, CallEndReason.REMOTE_HANGUP))
        assertEquals(Anrufausgang.VERPASST, Anrufregeln.ausgang(true, false, false, CallEndReason.TIMEOUT))
        // Hier abgelehnt oder auf einem anderen eigenen Handy abgelehnt.
        assertEquals(Anrufausgang.ABGELEHNT, Anrufregeln.ausgang(true, false, false, CallEndReason.LOCAL_HANGUP))
        assertEquals(Anrufausgang.ABGELEHNT, Anrufregeln.ausgang(true, false, false, CallEndReason.REMOTE_HANGUP_DECLINED))
        // Auf einem anderen eigenen Handy angenommen: dort steht der Anruf, hier nichts.
        assertNull(Anrufregeln.ausgang(true, false, false, CallEndReason.REMOTE_HANGUP_ACCEPTED))
        // Hier angenommen, aber keine Verbindung.
        assertEquals(Anrufausgang.GESCHEITERT, Anrufregeln.ausgang(true, false, true, CallEndReason.ICE_FAILED_WHILE_CONNECTING))
    }

    @Test
    fun ausgehendOhneVerbindung() {
        assertEquals(Anrufausgang.BESETZT, Anrufregeln.ausgang(false, false, false, CallEndReason.REMOTE_BUSY))
        assertEquals(Anrufausgang.NICHT_ANGENOMMEN, Anrufregeln.ausgang(false, false, false, CallEndReason.REMOTE_HANGUP_DECLINED))
        assertEquals(Anrufausgang.NICHT_ANGENOMMEN, Anrufregeln.ausgang(false, false, false, CallEndReason.TIMEOUT))
        assertEquals(Anrufausgang.NICHT_ANGENOMMEN, Anrufregeln.ausgang(false, false, false, CallEndReason.LOCAL_HANGUP))
        assertEquals(Anrufausgang.GESCHEITERT, Anrufregeln.ausgang(false, false, false, CallEndReason.CONNECTION_FAILURE))
        assertEquals(Anrufausgang.GESCHEITERT, Anrufregeln.ausgang(false, false, false, CallEndReason.SIGNALING_FAILURE))
    }

    @Test
    fun identitaetOhneTypbyte() {
        val schluessel = ByteArray(33) { (it + 1).toByte() }.also { it[0] = 0x05 }
        assertContentEquals(schluessel.copyOfRange(1, 33), Anrufregeln.ohneTyp(schluessel))
        val anders = ByteArray(32) { 9 }
        assertContentEquals(anders, Anrufregeln.ohneTyp(anders))
    }

    @Test
    fun dauerInWorten() {
        assertEquals("0:00", Anrufregeln.dauer(0))
        assertEquals("0:07", Anrufregeln.dauer(7_900))
        assertEquals("3:07", Anrufregeln.dauer(187_000))
        assertEquals("1:02:03", Anrufregeln.dauer(3_723_000))
    }

    @Test
    fun bildNurImGespraech() {
        // Seit M9c: Video zeigt der Bildschirm nur, wenn eine Seite ein Bild schickt, nie beim Klingeln und am Ende.
        val laeuft = Anrufstand("k", "Mia", eingehend = false, phase = Anrufphase.LAEUFT, kameras = 2)
        assertFalse(laeuft.mitBild)
        assertTrue(laeuft.copy(kamera = true).mitBild)
        assertTrue(laeuft.copy(fremdesBild = true).mitBild)
        assertTrue(laeuft.copy(phase = Anrufphase.KLINGELT_DORT, kamera = true).mitBild)
        assertFalse(laeuft.copy(phase = Anrufphase.KLINGELT_HIER, eingehend = true, video = true, fremdesBild = true).mitBild)
        assertFalse(laeuft.copy(phase = Anrufphase.VORBEI, kamera = true, fremdesBild = true).mitBild)
    }

    @Test
    fun standZeigtKeinenNamen() {
        val s = Anrufstand("konto", "Mia", eingehend = true, phase = Anrufphase.KLINGELT_HIER, video = true)
        assertFalse("Mia" in s.toString())
        assertFalse("konto" in s.toString())
    }

    @Test
    fun nurVermittlungMitZugang() {
        // Seit M10c (hideIp): STUN hilft nicht, TURN nur mit Benutzer und Kennwort.
        val server = listOf(
            Iceserver(listOf("stun:stun.example:3478", "turn:turn.example:3478?transport=udp", "turns:turn.example:5349"), "b", "k"),
            Iceserver(listOf("stun:nur.stun.example"), "b", "k"),
            Iceserver(listOf("turn:ohne.zugang.example"), null, null),
            Iceserver(listOf("turn:leer.example"), "b", ""),
        )
        val ergebnis = Anrufregeln.vermittlung(server)
        assertEquals(1, ergebnis.size)
        assertEquals(listOf("turn:turn.example:3478?transport=udp", "turns:turn.example:5349"), ergebnis[0].adressen)
        assertEquals("b", ergebnis[0].benutzer)
        assertEquals("k", ergebnis[0].kennwort)
        assertTrue(Anrufregeln.vermittlung(listOf(Iceserver(listOf("stun:x.example"), null, null))).isEmpty())
        assertTrue(Anrufregeln.vermittlung(emptyList()).isEmpty())
    }

    @Test
    fun angebotUndAntwortBrauchenGenauEinDatenstueck() {
        assertNull(Anrufregeln.einziges(emptyList()))
        assertNull(Anrufregeln.einziges(listOf(byteArrayOf(1), byteArrayOf(2))))
        assertContentEquals(byteArrayOf(7), Anrufregeln.einziges(listOf(byteArrayOf(7))))
    }

    @Test
    fun signalMitFalscherAnzahlEntstehtGarNicht() {
        // Der Kern lehnt es schon beim Lesen ab, bevor `Telefon.signal` es je sieht.
        for (art in listOf(Anrufart.ANGEBOT, Anrufart.ANTWORT)) {
            assertFailsWith<IllegalArgumentException> { Anrufsignal(1, art, emptyList()) }
            assertFailsWith<IllegalArgumentException> { Anrufsignal(1, art, listOf(byteArrayOf(1), byteArrayOf(2))) }
        }
    }
}
