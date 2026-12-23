package de.m3n5ch.rohrpost.desktop.anruf

import de.m3n5ch.rohrpost.kern.SpeicherAblage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class GeraeteTest {
    @Test
    fun tonlisteLesen() {
        val l = Tonliste.lesen("DEFAULT\tid-k\tid-s\nid-k\tHeadset\nid-s\tLautsprecher\n\tkaputt\nid-k\tdoppelt\nid-x\t ")
        assertEquals(listOf("id-k", "id-s", "id-x"), l.geraete.map { it.kennung })
        assertEquals("Headset", l.geraete[0].name)
        assertEquals("Gerät 3", l.geraete[2].name)
        assertEquals("id-k", l.kommunikation)
        assertEquals("id-s", l.konsole)
        val ohne = Tonliste.lesen("DEFAULT\t\t")
        assertNull(ohne.kommunikation)
        assertEquals(0, Tonliste.lesen(null).geraete.size)
        assertEquals("Tonliste(3)", l.toString())
    }

    @Test
    fun tonWaehlenReihenfolge() {
        val l = Tonliste(listOf(Tongeraet("a", "A"), Tongeraet("b", "B"), Tongeraet("c", "C")), "b", "c")
        assertEquals("a" to Tonquelle.WUNSCH, tonWaehlen(l, "a"))
        assertEquals("b" to Tonquelle.KOMMUNIKATION, tonWaehlen(l, "weg"))
        assertEquals("c" to Tonquelle.STANDARD, tonWaehlen(l, null, setOf("b")))
        assertEquals("a" to Tonquelle.ERSTES, tonWaehlen(l, null, setOf("b", "c")))
        // Scheitern alle, ruht die Wahl (kein Kreisen), bis sich die Geräte ändern.
        assertNull(tonWaehlen(l, null, setOf("a", "b", "c")))
        assertNull(tonWaehlen(Tonliste.LEER, "a"))
    }

    @Test
    fun kamerasLesen() {
        val k = Kamerainfo.lesen("0\tEingebaut\n2\t\nx\tkaputt\n-1\tnein")
        assertEquals(listOf(0, 2), k.map { it.nummer })
        assertEquals("Kamera 3", k[1].name)
        assertEquals(2, kameraWaehlen(k, "Kamera 3"))
    }

    @Test
    fun wahlInDerAblage() {
        val ablage = SpeicherAblage()
        val w = AblageWahl(ablage)
        assertNull(w.lesen(Geraeteart.MIKROFON))
        w.setzen(Geraeteart.MIKROFON, "id-1")
        assertEquals("id-1", AblageWahl(ablage).lesen(Geraeteart.MIKROFON))
        w.setzen(Geraeteart.MIKROFON, null)
        assertNull(w.lesen(Geraeteart.MIKROFON))
        assertEquals(emptyList(), ablage.schluessel(AblageWahl.PRAEFIX))
    }
}
