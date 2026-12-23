package de.m3n5ch.rohrpost.kern

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Abstimmungen im Verlauf (Paket „Abstimmungen“): Stimmen und Ende in jeder Reihenfolge, synthetische Konten. */
class AbstimmungTest {
    private val gruppe = "00000000-0000-4000-8000-000000000001"
    private val fragt = "00000000-0000-4000-8000-00000000000a"
    private val lili = "00000000-0000-4000-8000-00000000000b"
    private val jo = "00000000-0000-4000-8000-00000000000c"
    private val kennung = Nachrichtenkennung(ByteArray(Nachrichtenkennung.LAENGE) { it.toByte() })

    private fun verlauf() = Verlauf(SpeicherAblage()).also { it.gespraechAnlegen(gruppe) }

    private fun abstimmungKommt(v: Verlauf, mehrere: Boolean = false) {
        v.anlegen(gruppe, kennung, Richtung.EIN, Nachrichtenart.ABSTIMMUNG, "Wann?", 10, 10, Zustand.NEU, von = fragt)
        v.abstimmungSetzen(gruppe, kennung, listOf("Sa", "So", "Mo"), mehrere)
        v.vorgemerktesEnde(gruppe, kennung, Richtung.EIN, fragt)
    }

    private fun stand(v: Verlauf) = v.nachricht(gruppe, kennung)!!.abstimmung!!

    @Test
    fun antippenWieInDerBlase() {
        assertEquals(listOf(1), Abstimmungsstand.antippen(emptyList(), 1, mehrere = false))
        assertEquals(listOf(2), Abstimmungsstand.antippen(listOf(1), 2, mehrere = false))
        assertEquals(emptyList(), Abstimmungsstand.antippen(listOf(1), 1, mehrere = false))
        assertEquals(listOf(0, 2), Abstimmungsstand.antippen(listOf(2), 0, mehrere = true))
        assertEquals(listOf(2), Abstimmungsstand.antippen(listOf(0, 2), 0, mehrere = true))
        assertEquals(emptyList(), Abstimmungsstand.antippen(listOf(3), 3, mehrere = true))
    }

    @Test
    fun alleHandysZeigenNachDemEndeDasselbe() {
        // Lili stimmt um 100 für Sa und um 105 für So, das Ende kommt um 101: zählen darf nur Sa, egal in welcher Reihenfolge.
        val reihenfolgen = listOf(
            listOf("sa", "ende", "so"), listOf("sa", "so", "ende"), listOf("so", "sa", "ende"),
            listOf("ende", "so", "sa"), listOf("so", "ende", "sa"), listOf("ende", "sa", "so"),
        )
        for (r in reihenfolgen) {
            val v = verlauf()
            abstimmungKommt(v)
            for (schritt in r) when (schritt) {
                "sa" -> v.abstimmen(gruppe, kennung, lili, listOf(0), 100)
                "so" -> v.abstimmen(gruppe, kennung, lili, listOf(1), 105)
                else -> v.abstimmungBeenden(gruppe, kennung, 101)
            }
            assertEquals(listOf(0), stand(v).auswahlVon(lili), r.toString())
            assertEquals(101L, stand(v).beendet)
        }
    }

    @Test
    fun endeVorDerAbstimmungGiltNurVomFragenden() {
        val v = verlauf()
        v.endeVormerken(gruppe, kennung, 50, Richtung.EIN, jo)
        v.abstimmen(gruppe, kennung, lili, listOf(2), 40)
        abstimmungKommt(v)
        assertNull(stand(v).beendet, "Jo hat sie nicht gestellt")

        val w = verlauf()
        w.endeVormerken(gruppe, kennung, 50, Richtung.EIN, jo)
        w.endeVormerken(gruppe, kennung, 60, Richtung.EIN, fragt)
        w.abstimmen(gruppe, kennung, lili, listOf(2), 40)
        w.abstimmen(gruppe, kennung, jo, listOf(1), 70)
        abstimmungKommt(w)
        assertEquals(60L, stand(w).beendet)
        assertEquals(listOf(2), stand(w).auswahlVon(lili))
        assertEquals(emptyList(), stand(w).auswahlVon(jo), "nach dem Ende")
        assertFalse(w.abstimmen(gruppe, kennung, jo, listOf(0), 80))
    }

    @Test
    fun verspaeteteAeltereStimmeZaehltNicht() {
        val v = verlauf()
        abstimmungKommt(v, mehrere = true)
        assertTrue(v.abstimmen(gruppe, kennung, lili, listOf(0, 2), 200))
        assertTrue(v.abstimmen(gruppe, kennung, lili, listOf(1), 150))
        assertFalse(v.abstimmen(gruppe, kennung, lili, listOf(1), 150), "doppelt")
        assertEquals(listOf(0, 2), stand(v).auswahlVon(lili))
        assertEquals(200L, v.stimmzeit(gruppe, kennung, lili))
        // Zurückgenommen zählt als neueste und zeigt nichts.
        assertTrue(v.abstimmen(gruppe, kennung, lili, emptyList(), 300))
        assertEquals(emptyList(), stand(v).auswahlVon(lili))
        assertEquals(emptyList(), stand(v).waehler(0))
        // Je Mensch höchstens acht gemerkt, die älteste fällt weg.
        for (t in 301L..310L) v.abstimmen(gruppe, kennung, lili, listOf((t % 3).toInt()), t)
        assertEquals(listOf((310L % 3).toInt()), stand(v).auswahlVon(lili))
        assertFalse(v.abstimmen(gruppe, kennung, lili, listOf(0), 1))
    }

    @Test
    fun ersetzenTestvektor() {
        // Typ 66 (Steuerung): Kennung der neuen, dann der alten Abstimmung. Ältere Fassungen übergehen ihn still.
        val neu = Nachrichtenkennung(ByteArray(Nachrichtenkennung.LAENGE) { (0x10 + it).toByte() })
        val bytes = Inhalt.AbstimmungErsetzt(kennung, 0x0102030405060708, neu, kennung).zuBytes()
        val erwartet = "0142000102030405060708090a0b0c0d0e0f010203040506070800" +
            "101112131415161718191a1b1c1d1e1f" + "000102030405060708090a0b0c0d0e0f"
        assertEquals(erwartet, Verlauf.hex(bytes))
        val gelesen = Inhalt.lesen(bytes) as Inhalt.AbstimmungErsetzt
        assertEquals(neu, gelesen.neu)
        assertEquals(kennung, gelesen.alt)
    }

    @Test
    fun ersetzenInJederReihenfolge() {
        val neu = Nachrichtenkennung(ByteArray(Nachrichtenkennung.LAENGE) { (0x10 + it).toByte() })
        val reihenfolgen = listOf(
            listOf("alt", "neu", "ersetzt"), listOf("alt", "ersetzt", "neu"), listOf("ersetzt", "alt", "neu"),
            listOf("ersetzt", "neu", "alt"), listOf("neu", "ersetzt", "alt"), listOf("neu", "alt", "ersetzt"),
        )
        for (r in reihenfolgen) {
            val v = verlauf()
            var altGezeigt = true
            for (schritt in r) when (schritt) {
                "alt" -> {
                    abstimmungKommt(v)
                    v.abstimmen(gruppe, kennung, lili, listOf(0), 20)
                    altGezeigt = v.ersetzenNachAnlegen(gruppe, kennung)
                }
                "neu" -> {
                    v.anlegen(gruppe, neu, Richtung.EIN, Nachrichtenart.ABSTIMMUNG, "Wann genau?", 30, 30, Zustand.NEU, von = fragt)
                    v.abstimmungSetzen(gruppe, neu, listOf("Sa", "So"), false)
                    assertTrue(v.ersetzenNachAnlegen(gruppe, neu))
                }
                else -> v.ersetzenMerken(gruppe, kennung, neu, Richtung.EIN, fragt, 30)
            }
            assertNull(v.nachricht(gruppe, kennung), r.toString())
            assertEquals(r.last() != "alt", altGezeigt, r.toString())
            assertEquals(30L, v.nachricht(gruppe, neu)!!.bearbeitet, r.toString())
            assertEquals(emptyList(), v.nachricht(gruppe, neu)!!.abstimmung!!.stimmen)
        }
    }

    @Test
    fun ersetzenGiltNurVomFragenden() {
        val neu = Nachrichtenkennung(ByteArray(Nachrichtenkennung.LAENGE) { (0x10 + it).toByte() })
        val v = verlauf()
        abstimmungKommt(v)
        // Jo stellt eine eigene und behauptet, sie ersetze die von „fragt“.
        v.anlegen(gruppe, neu, Richtung.EIN, Nachrichtenart.ABSTIMMUNG, "Falsch?", 30, 30, Zustand.NEU, von = jo)
        v.abstimmungSetzen(gruppe, neu, listOf("Ja", "Nein"), false)
        v.ersetzenMerken(gruppe, kennung, neu, Richtung.EIN, jo, 30)
        assertTrue(v.ersetzenNachAnlegen(gruppe, neu))
        assertEquals("Wann?", v.nachricht(gruppe, kennung)!!.text)
        assertNull(v.nachricht(gruppe, neu)!!.bearbeitet)
        // Das echte Ersetzen von „fragt“ gilt trotzdem, Jos vorausgeschicktes verdrängt es nicht.
        val echt = Nachrichtenkennung(ByteArray(Nachrichtenkennung.LAENGE) { (0x20 + it).toByte() })
        v.ersetzenMerken(gruppe, kennung, echt, Richtung.EIN, fragt, 40)
        v.anlegen(gruppe, echt, Richtung.EIN, Nachrichtenart.ABSTIMMUNG, "Wann genau?", 40, 40, Zustand.NEU, von = fragt)
        v.abstimmungSetzen(gruppe, echt, listOf("Sa", "So"), false)
        assertTrue(v.ersetzenNachAnlegen(gruppe, echt))
        assertNull(v.nachricht(gruppe, kennung))
        assertEquals(40L, v.nachricht(gruppe, echt)!!.bearbeitet)
        assertEquals("Falsch?", v.nachricht(gruppe, neu)!!.text)
    }

    @Test
    fun ersetzenAblageTestvektorUndNichtsBleibtLiegen() {
        val neu = Nachrichtenkennung(ByteArray(Nachrichtenkennung.LAENGE) { (0x10 + it).toByte() })
        val ablage = SpeicherAblage()
        val v = Verlauf(ablage).also { it.gespraechAnlegen(gruppe) }
        v.ersetzenMerken(gruppe, kennung, neu, Richtung.EIN, fragt, 0x0102030405060708)
        // `ersetzt/<konto>/<alt>/<richtung>/<konto>`: Kennung der neuen, Zeit. `ersetztneu/…`: Kennung der alten.
        assertEquals(
            "101112131415161718191a1b1c1d1e1f0102030405060708",
            Verlauf.hex(ablage.lesen("${Verlauf.ERSETZT}$gruppe/$kennung/1/$fragt")!!),
        )
        assertEquals("000102030405060708090a0b0c0d0e0f", Verlauf.hex(ablage.lesen("${Verlauf.ERSETZT_NEU}$gruppe/$neu/1/$fragt")!!))
        abstimmungKommt(v)
        v.abstimmen(gruppe, kennung, lili, listOf(0), 20)
        v.anlegen(gruppe, neu, Richtung.EIN, Nachrichtenart.ABSTIMMUNG, "Wann genau?", 30, 30, Zustand.NEU, von = fragt)
        v.abstimmungSetzen(gruppe, neu, listOf("Sa", "So"), false)
        assertTrue(v.ersetzenNachAnlegen(gruppe, neu))
        // Ende und Stimmen für die ersetzte (von älteren Apps) legen nichts mehr ab, das Ersetzen selbst ist erledigt.
        v.endeVormerken(gruppe, kennung, 40, Richtung.EIN, fragt)
        assertFalse(v.abstimmen(gruppe, kennung, jo, listOf(1), 41))
        for (bereich in listOf(Verlauf.ABSTIMMUNG, Verlauf.STIMME, Verlauf.ERSETZT)) {
            assertEquals(emptyList(), ablage.schluessel("$bereich$gruppe/$kennung"), bereich)
        }
        assertEquals(emptyList(), ablage.schluessel("${Verlauf.ERSETZT_NEU}$gruppe/"))
    }

    @Test
    fun erfundenesErsetzenHatEineGrenze() {
        val v = verlauf()
        val ablage = SpeicherAblage()
        val w = Verlauf(ablage).also { it.gespraechAnlegen(gruppe) }
        repeat(100) { i ->
            val a = Nachrichtenkennung(ByteArray(Nachrichtenkennung.LAENGE) { (i + it).toByte() })
            val b = Nachrichtenkennung(ByteArray(Nachrichtenkennung.LAENGE) { (i + it + 1).toByte() }.also { it[0] = 0x7f })
            w.ersetzenMerken(gruppe, a, b, Richtung.EIN, jo, 10)
        }
        assertEquals(32, ablage.schluessel(Verlauf.ERSETZT).size)
        assertNull(v.ersetzteVon(gruppe, kennung))
    }
}
