package de.m3n5ch.rohrpost.desktop

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MeldungenTest {
    private val jetzt = 1_800_000_000_000L

    private fun stand(konto: String, ungelesen: Int, eingang: Long = jetzt, eingehend: Boolean = true, text: String = "Hallo") =
        Stand(konto, konto.replaceFirstChar { it.uppercase() }, ungelesen, eingang, eingehend, text)

    @Test
    fun ersterStandMeldetNichts() {
        val plan = Meldeplan()
        assertTrue(plan.pruefen(listOf(stand("mia", 3)), Stummschaltung.KEINE, jetzt, null, false).isEmpty())
    }

    @Test
    fun neueNachrichtMeldetNameUndText() {
        val plan = Meldeplan()
        plan.pruefen(listOf(stand("mia", 0)), Stummschaltung.KEINE, jetzt, null, false)
        val m = plan.pruefen(listOf(stand("mia", 1, text = "Essen um sieben?")), Stummschaltung.KEINE, jetzt, null, false)
        assertEquals(1, m.size)
        assertEquals("Mia", m[0].titel)
        assertEquals("Essen um sieben?", m[0].text)
        // Derselbe Stand noch einmal meldet nichts mehr.
        assertTrue(plan.pruefen(listOf(stand("mia", 1)), Stummschaltung.KEINE, jetzt, null, false).isEmpty())
    }

    @Test
    fun neuesGespraechMeldetSich() {
        val plan = Meldeplan()
        plan.pruefen(emptyList(), Stummschaltung.KEINE, jetzt, null, false)
        assertEquals(1, plan.pruefen(listOf(stand("neu", 1)), Stummschaltung.KEINE, jetzt, null, false).size)
    }

    @Test
    fun stummesOffenesUndEigenesMeldetNichts() {
        val plan = Meldeplan()
        plan.pruefen(listOf(stand("a", 0), stand("b", 0), stand("c", 0)), Stummschaltung.KEINE, jetzt, null, false)
        val stumm = Stummschaltung.KEINE.setzen("a", Stummdauer.ACHT_STUNDEN, jetzt)
        val m = plan.pruefen(listOf(stand("a", 1), stand("b", 1), stand("c", 1, eingehend = false)), stumm, jetzt, "b", false)
        assertTrue(m.isEmpty())
    }

    @Test
    fun abgelaufeneStummschaltungMeldetWieder() {
        val plan = Meldeplan()
        plan.pruefen(listOf(stand("a", 0)), Stummschaltung.KEINE, jetzt, null, false)
        val stumm = Stummschaltung.KEINE.setzen("a", Stummdauer.ACHT_STUNDEN, jetzt)
        val spaeter = jetzt + 9 * 60 * 60_000L
        assertEquals(1, plan.pruefen(listOf(stand("a", 1, eingang = spaeter)), stumm, spaeter, null, false).size)
    }

    @Test
    fun verlaufsuebergabeUndAlteNachrichtenMeldenNichts() {
        val plan = Meldeplan()
        plan.pruefen(listOf(stand("a", 0)), Stummschaltung.KEINE, jetzt, null, false)
        assertTrue(plan.pruefen(listOf(stand("a", 5)), Stummschaltung.KEINE, jetzt, null, true).isEmpty())
        assertTrue(plan.pruefen(listOf(stand("a", 6, eingang = jetzt - Meldeplan.FRISCH_MS - 1)), Stummschaltung.KEINE, jetzt, null, false).isEmpty())
    }

    @Test
    fun stummschaltungSpeichertUndLiestWieAmHandy() {
        val s = Stummschaltung.KEINE.setzen("a", Stummdauer.IMMER, jetzt).setzen("b", Stummdauer.EINE_WOCHE, jetzt)
        val gelesen = Stummschaltung.lesen(s.speichern())
        assertEquals(Stummschaltung.IMMER, gelesen.bis("a", jetzt))
        assertEquals(jetzt + 7 * 24 * 60 * 60_000L, gelesen.bis("b", jetzt))
        assertNull(gelesen.bis("b", jetzt + 8 * 24 * 60 * 60_000L))
        assertFalse(gelesen.aufheben("a").aufheben("b").bereinigt(jetzt).stumm("a", jetzt))
        assertTrue(gelesen.aufheben("a").aufheben("b").leer())
        // Kaputte Zeilen werden übergangen.
        assertTrue(Stummschaltung.lesen("müll\nx y z\n a 1x".encodeToByteArray()).leer())
        assertEquals("Stummschaltung(2)", s.toString())
    }

    @Test
    fun gelesenUndNeuInEinemSchrittMeldetTrotzGleicherZahl() {
        val plan = Meldeplan()
        plan.pruefen(listOf(stand("a", 1, eingang = jetzt - 1000)), Stummschaltung.KEINE, jetzt, null, false)
        assertEquals(1, plan.pruefen(listOf(stand("a", 1, eingang = jetzt)), Stummschaltung.KEINE, jetzt, null, false).size)
    }

    @Test
    fun formatIstDasVomHandy() {
        // Feste Bytes im Format der Android-App (`app/stumm`): je Zeile Konto, Leerzeichen, Ende in ms (Long.MAX_VALUE = immer).
        val s = Stummschaltung.lesen("a 9223372036854775807\nb 1800000500000".encodeToByteArray())
        assertEquals(Stummschaltung.IMMER, s.bis("a", jetzt))
        assertEquals(1_800_000_500_000L, s.bis("b", jetzt))
        assertEquals("a 9223372036854775807\nb 1800000500000", s.speichern().decodeToString())
    }

    @Test
    fun stummTextNenntEnde() {
        assertEquals("Immer stumm", stummText(Stummschaltung.IMMER))
        // 2026-12-18 19:25 UTC ist 20:25 in Berlin.
        assertEquals("Stumm bis 18.12. 20:25", stummText(1_797_621_900_000L))
    }
}
