package de.m3n5ch.rohrpost.desktop.anruf

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Zeilen so, wie `ringrtc-jvm` sie liefert (docs/SCHNITTSTELLE.md): synthetische Werte. */
class AnrufereignisTest {
    @Test
    fun angebotMitHexUndVorzeichenloserKennung() {
        val e = assertIs<Anrufereignis.Angebot>(Anrufereignis.lesen("OFFER\tpeer-1\t-1\t18446744073709551615\t1\t00ff10"))
        assertEquals("peer-1", e.peer)
        assertEquals(-1, e.geraet)
        assertEquals(-1L, e.anruf) // 2^64-1 mit denselben Bits
        assertTrue(e.video)
        assertContentEquals(byteArrayOf(0, -1, 16), e.daten)
    }

    @Test
    fun iceMitMehrerenKandidaten() {
        val e = assertIs<Anrufereignis.Ice>(Anrufereignis.lesen("ICE\tp\t3\t7\t0a,0b0c"))
        assertEquals(2, e.kandidaten.size)
        assertContentEquals(byteArrayOf(11, 12), e.kandidaten[1])
    }

    @Test
    fun kameraZeilen() {
        val e = assertIs<Anrufereignis.Kamera>(Anrufereignis.lesen("CAMERA\tSTARTED\t1280\t720\t30\tNV12"))
        assertEquals("STARTED", e.art)
        assertEquals(listOf("1280", "720", "30", "NV12"), e.werte)
        val f = assertIs<Anrufereignis.Kamera>(Anrufereignis.lesen("CAMERA\tNONE"))
        assertTrue(f.werte.isEmpty())
        assertTrue(Telefon.kameraZuEnde(f))
        assertTrue(Telefon.kameraZuEnde(Anrufereignis.Kamera("ERROR", listOf("stream", "OpenStream"))))
        assertTrue(!Telefon.kameraZuEnde(Anrufereignis.Kamera("ERROR", listOf("frame", "ReadFrame"))))
    }

    @Test
    fun auflegenUndBesetzt() {
        val a = assertIs<Anrufereignis.Auflegen>(Anrufereignis.lesen("HANGUP\tp\t-1\t5\t2\t-1"))
        assertEquals(2, a.art)
        assertEquals(-1, a.vonGeraet)
        assertIs<Anrufereignis.Besetzt>(Anrufereignis.lesen("BUSY\tp\t4\t5"))
    }

    @Test
    fun zustaende() {
        assertTrue(assertIs<Anrufereignis.Eingehend>(Anrufereignis.lesen("STATE\tp\t9\tincoming\t1")).video)
        assertIs<Anrufereignis.Ausgehend>(Anrufereignis.lesen("STATE\tp\t9\toutgoing"))
        assertEquals("connected", assertIs<Anrufereignis.Verlauf>(Anrufereignis.lesen("STATE\tp\t9\tconnected")).zustand)
        val ende = assertIs<Anrufereignis.Ende>(Anrufereignis.lesen("STATE\tp\t9\tended\tLocalHangup"))
        assertEquals("LocalHangup", ende.grund)
        assertTrue(assertIs<Anrufereignis.Ende>(Anrufereignis.lesen("STATE\tp\t9\trejected\tBusy")).abgelehnt)
        val g = assertIs<Anrufereignis.Gegenstelle>(Anrufereignis.lesen("REMOTE_VIDEO\tp\t1"))
        assertEquals("VIDEO", g.art)
        assertTrue(g.an)
    }

    @Test
    fun kaputtesWirdUebergangen() {
        assertNull(Anrufereignis.lesen(""))
        assertNull(Anrufereignis.lesen("OFFER\tp"))
        assertNull(Anrufereignis.lesen("OFFER\tp\t1\t2\t0\tzz"))
        assertNull(Anrufereignis.lesen("OFFER\tp\t1\t2\t0\tabc"))
        assertNull(Anrufereignis.lesen("STATE\tp\tnichtzahl\tconnected"))
        assertNull(Anrufereignis.lesen("UNBEKANNT\tx"))
    }

    @Test
    fun toStringZeigtKeineDaten() {
        val e = Anrufereignis.lesen("OFFER\tgeheim-peer\t1\t2\t0\tdeadbeef")
        assertEquals("Anrufereignis(Angebot)", e.toString())
    }
}

class AnrufzeileTest {
    @Test
    fun zeilenFuerJedePhase() {
        for (p in Anrufphase.entries) {
            val s = Anrufstand("k", false, false, p, if (p == Anrufphase.VORBEI) "Besetzt" else null)
            assertTrue(anrufzeile(s).isNotBlank())
        }
        assertEquals("Besetzt", anrufzeile(Anrufstand("k", false, false, Anrufphase.VORBEI, "Besetzt")))
    }

    @Test
    fun tonZeilen() {
        val g = assertIs<Anrufereignis.Tongeraete>(Anrufereignis.lesen("AUDIO_DEVICES\tinput\t3"))
        assertTrue(g.mikrofon)
        assertEquals(3, g.anzahl)
        val w = assertIs<Anrufereignis.TonGewaehlt>(Anrufereignis.lesen("AUDIO_SET\t4294967295\t1"))
        assertEquals(-1, w.anfrage)
        assertTrue(w.geklappt)
        val st = assertIs<Anrufereignis.TonStart>(Anrufereignis.lesen("AUDIO_START\toutput\t0"))
        assertTrue(!st.mikrofon && !st.geklappt)
        assertNull(Anrufereignis.lesen("AUDIO_SET\tx\t1"))
    }
}
