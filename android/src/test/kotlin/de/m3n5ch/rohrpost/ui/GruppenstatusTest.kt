package de.m3n5ch.rohrpost.ui

import de.m3n5ch.rohrpost.kern.Zustand
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

// Wie die Haken je Mitglied unter der letzten eigenen Gruppennachricht in Worte kommen (seit M8c). Erfundene Namen.
class GruppenstatusTest {
    private fun h(vararg paare: Pair<String, Zustand>) = paare.map { (n, z) -> Mitgliedshaken(n, z) }

    @Test
    fun alleGelesen() {
        val g = Gruppenstatus.aus(h("Anna" to Zustand.GELESEN, "Bert" to Zustand.GELESEN))
        assertTrue(g.alleGelesen)
        assertFalse(g.alleAngekommen)
    }

    @Test
    fun alleAngekommenAberNochNiemandGelesen() {
        val g = Gruppenstatus.aus(h("Anna" to Zustand.ANGEKOMMEN, "Bert" to Zustand.ANGEKOMMEN))
        assertTrue(g.alleAngekommen)
        assertFalse(g.alleGelesen)
    }

    @Test
    fun gemischtNenntJedenEinmal() {
        val g = Gruppenstatus.aus(
            h("Anna" to Zustand.GELESEN, "Bert" to Zustand.ANGEKOMMEN, "Cora" to Zustand.GESENDET, "Dora" to Zustand.WARTET, "Emil" to Zustand.NICHT_GESENDET),
        )
        assertEquals(listOf("Anna"), g.gelesen)
        assertEquals(listOf("Bert"), g.angekommen)
        assertEquals(listOf("Cora", "Dora"), g.unterwegs)
        assertEquals(listOf("Emil"), g.nichtGesendet)
        assertFalse(g.alleGelesen)
        assertFalse(g.alleAngekommen)
        assertFalse(g.wartetNur)
    }

    @Test
    fun ohneInternetWartetAlles() {
        assertTrue(Gruppenstatus.aus(h("Anna" to Zustand.WARTET, "Bert" to Zustand.WARTET)).wartetNur)
        // Ist es bei einem schon draußen, wartet es nicht mehr nur auf Internet.
        assertFalse(Gruppenstatus.aus(h("Anna" to Zustand.WARTET, "Bert" to Zustand.GESENDET)).wartetNur)
    }

    @Test
    fun nichtGesendetVerhindertAlleGelesen() {
        val g = Gruppenstatus.aus(h("Anna" to Zustand.GELESEN, "Bert" to Zustand.NICHT_GESENDET))
        assertFalse(g.alleGelesen)
        assertEquals(listOf("Bert"), g.nichtGesendet)
    }

    @Test
    fun leererNameWirdFragezeichen() {
        assertEquals(listOf("?"), Gruppenstatus.aus(h("" to Zustand.GELESEN)).gelesen)
    }

    @Test
    fun kurzesWortFuerDieBlase() {
        assertEquals(Kurzstatus.ALLE_GELESEN, Gruppenstatus.aus(h("Anna" to Zustand.GELESEN, "Bert" to Zustand.GELESEN)).kurz)
        val teils = Gruppenstatus.aus(h("Anna" to Zustand.GELESEN, "Bert" to Zustand.ANGEKOMMEN, "Cora" to Zustand.GESENDET))
        assertEquals(Kurzstatus.TEILS_GELESEN, teils.kurz)
        assertEquals(3, teils.gesamt)
        assertEquals(Kurzstatus.ALLE_ANGEKOMMEN, Gruppenstatus.aus(h("Anna" to Zustand.ANGEKOMMEN, "Bert" to Zustand.ANGEKOMMEN)).kurz)
        assertEquals(Kurzstatus.TEILS_ANGEKOMMEN, Gruppenstatus.aus(h("Anna" to Zustand.ANGEKOMMEN, "Bert" to Zustand.WARTET)).kurz)
        assertEquals(Kurzstatus.UNTERWEGS, Gruppenstatus.aus(h("Anna" to Zustand.GESENDET, "Bert" to Zustand.NICHT_GESENDET)).kurz)
        assertEquals(Kurzstatus.NICHT_GESENDET, Gruppenstatus.aus(h("Anna" to Zustand.NICHT_GESENDET)).kurz)
    }

    @Test
    fun angehoertStehtUeberGelesen() {
        val alle = Gruppenstatus.aus(h("Anna" to Zustand.ANGEHOERT, "Bert" to Zustand.ANGEHOERT))
        assertEquals(Kurzstatus.ALLE_ANGEHOERT, alle.kurz)
        assertTrue(alle.alleAngehoert)
        assertFalse(alle.alleGelesen)
        val teils = Gruppenstatus.aus(h("Anna" to Zustand.ANGEHOERT, "Bert" to Zustand.GELESEN, "Cora" to Zustand.ANGEKOMMEN))
        assertEquals(Kurzstatus.TEILS_ANGEHOERT, teils.kurz)
        assertEquals(listOf("Anna"), teils.angehoert)
        assertEquals(listOf("Bert"), teils.gelesen)
        assertEquals(3, teils.gesamt)
        // Gemischt mit gelesen oder angekommen heißt es nie „alle gelesen“ oder „bei allen angekommen“.
        assertFalse(Gruppenstatus.aus(h("Anna" to Zustand.ANGEHOERT, "Bert" to Zustand.GELESEN)).alleGelesen)
        assertFalse(Gruppenstatus.aus(h("Anna" to Zustand.ANGEHOERT, "Bert" to Zustand.ANGEKOMMEN)).alleAngekommen)
    }
}
