package de.m3n5ch.rohrpost.push

import de.m3n5ch.rohrpost.ui.Blasenart
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

// Wann eine Benachrichtigung klingelt, verschwindet oder still gemerkt wird. Synthetische Gespräche.
class MelderTest {
    private val start = 1_000_000L
    private val mia = "00000000-0000-4000-8000-000000000002"
    private val lina = "00000000-0000-4000-8000-000000000003"

    private fun meldung(konto: String, vararg eingang: Long) =
        Meldung(konto, "Synthetisch", eingang.map { Meldung.Zeile("n$it", Blasenart.TEXT, "Hallo", it) })

    @Test
    fun neuesKlingelt() {
        val e = Melder.entscheiden(listOf(meldung(mia, start + 5)), emptyMap(), start, sichtbar = false)
        assertEquals(listOf(mia), e.zeigen.map { it.konto })
        assertTrue(e.weg.isEmpty())
    }

    @Test
    fun schonGezeigtesKlingeltNichtNochmal() {
        val e = Melder.entscheiden(listOf(meldung(mia, start + 5)), mapOf(mia to "n${start + 5}"), start, sichtbar = false)
        assertTrue(e.zeigen.isEmpty())
        // Eine weitere Nachricht im selben Gespräch klingelt wieder
        val weiter = Melder.entscheiden(listOf(meldung(mia, start + 5, start + 9)), mapOf(mia to "n${start + 5}"), start, sichtbar = false)
        assertEquals(listOf(mia), weiter.zeigen.map { it.konto })
    }

    @Test
    fun gelesenesVerschwindet() {
        val e = Melder.entscheiden(listOf(meldung(lina, start + 1)), mapOf(mia to "n1"), start, sichtbar = false)
        assertEquals(listOf(mia), e.weg)
    }

    @Test
    fun altesVorDemStartWirdNurGemerkt() {
        val e = Melder.entscheiden(listOf(meldung(mia, start - 10)), emptyMap(), start, sichtbar = false)
        assertTrue(e.zeigen.isEmpty())
        assertEquals(listOf(mia), e.stillGemerkt.map { it.konto })
    }

    @Test
    fun sichtbareAppKlingeltNicht() {
        val e = Melder.entscheiden(listOf(meldung(mia, start + 5)), emptyMap(), start, sichtbar = true)
        assertTrue(e.zeigen.isEmpty())
        assertEquals(listOf(mia), e.stillGemerkt.map { it.konto })
    }

    @Test
    fun toStringZeigtKeinenText() {
        val m = meldung(mia, start)
        assertTrue("Hallo" !in m.toString() && "Hallo" !in m.zeilen.single().toString())
    }

    @Test
    fun nachgereichterTextErneuertStill() {
        val ohne = Meldung(mia, "Synthetisch", listOf(Meldung.Zeile("n${start + 5}", Blasenart.SPRACHE, null, start + 5, 12_000)))
        val mit = Meldung(mia, "Synthetisch", listOf(Meldung.Zeile("n${start + 5}", Blasenart.SPRACHE, null, start + 5, 12_000, abschrift = "Bin gleich da")))
        val gezeigt = mapOf(mia to "n${start + 5}")
        val e = Melder.entscheiden(listOf(mit), gezeigt, start, sichtbar = false, texte = mapOf(mia to 0))
        assertTrue(e.zeigen.isEmpty())
        assertEquals(listOf(mia), e.nachgereicht.map { it.konto })
        // Schon mit Text gezeigt, oder noch ohne Text: nichts zu tun.
        assertTrue(Melder.entscheiden(listOf(mit), gezeigt, start, sichtbar = false, texte = mapOf(mia to 1)).nachgereicht.isEmpty())
        assertTrue(Melder.entscheiden(listOf(ohne), gezeigt, start, sichtbar = false, texte = mapOf(mia to 0)).nachgereicht.isEmpty())
    }
}
