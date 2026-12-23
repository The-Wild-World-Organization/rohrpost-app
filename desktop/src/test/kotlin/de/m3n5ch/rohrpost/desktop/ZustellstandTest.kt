package de.m3n5ch.rohrpost.desktop

import de.m3n5ch.rohrpost.gestaltung.Symbolform
import de.m3n5ch.rohrpost.kern.Nachrichtenart
import de.m3n5ch.rohrpost.kern.Zustand
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Paket „Stand am PC“: Worte und Zeichen wie am Handy (dort `GruppenstatusTest`), mit erfundenen Namen. */
class ZustellstandTest {
    private fun h(vararg paare: Pair<String, Zustand>) = paare.map { (n, z) -> Mitgliedsstand(n, z) }

    @Test
    fun zuZweit() {
        assertEquals("abgeschickt" to Symbolform.HAKEN, standwort(Zustand.GESENDET, false)!!.let { it.text to it.form })
        assertEquals("angekommen" to Symbolform.ZWEI_HAKEN, standwort(Zustand.ANGEKOMMEN, false)!!.let { it.text to it.form })
        assertEquals("gelesen" to Symbolform.GELESEN, standwort(Zustand.GELESEN, false)!!.let { it.text to it.form })
        assertNull(standwort(Zustand.GELESEN, false)!!.mikrofon)
        assertEquals(Standton.LEISE, standwort(Zustand.GELESEN, true)!!.mikrofon)
        assertEquals("gelesen und angehört", standwort(Zustand.ANGEHOERT, true)!!.beschreibung)
        assertNull(standwort(Zustand.NEU, false))
    }

    @Test
    fun inDerGruppe() {
        fun wort(vararg p: Pair<String, Zustand>) = Gruppenstand(h(*p)).wort().text
        assertEquals("unterwegs", wort("Mia" to Zustand.GESENDET, "Alex" to Zustand.WARTET))
        assertEquals("1 von 3 angekommen", wort("Mia" to Zustand.ANGEKOMMEN, "Alex" to Zustand.GESENDET, "Tom" to Zustand.GESENDET))
        assertEquals("bei allen angekommen", wort("Mia" to Zustand.ANGEKOMMEN, "Alex" to Zustand.ANGEKOMMEN))
        assertEquals("2 von 3 gelesen", wort("Mia" to Zustand.GELESEN, "Alex" to Zustand.GELESEN, "Tom" to Zustand.ANGEKOMMEN))
        assertEquals("alle gelesen", wort("Mia" to Zustand.GELESEN, "Alex" to Zustand.GELESEN))
        assertEquals("1 von 2 angehört", wort("Mia" to Zustand.ANGEHOERT, "Alex" to Zustand.GELESEN))
        assertEquals("nicht gesendet", wort("Mia" to Zustand.NICHT_GESENDET))
    }

    @Test
    fun namenImFenster() {
        val g = Gruppenstand(h("Tom" to Zustand.GESENDET, "Mia" to Zustand.GELESEN, "Alex" to Zustand.GELESEN, "Clara" to Zustand.NICHT_GESENDET))
        assertEquals(
            listOf("Gelesen von Alex und Mia", "Unterwegs zu Tom", "Nicht gesendet an Clara. Bitte dem Betreiber Bescheid sagen."),
            g.zeilen(offline = true).map { it.text },
        )
        assertEquals(listOf("Alle haben es gelesen"), Gruppenstand(h("Mia" to Zustand.GELESEN)).zeilen(false).map { it.text })
        assertEquals(listOf(WARTET_AUF_NETZ), Gruppenstand(h("Mia" to Zustand.WARTET)).zeilen(true).map { it.text })
    }

    @Test
    fun warnungNurWennEsNichtWeitergeht() {
        assertNull(standwarnung(Zustand.WARTET, emptyList(), offline = false))
        assertEquals(WARTET_AUF_NETZ, standwarnung(Zustand.WARTET, emptyList(), offline = true))
        assertTrue(standwarnung(Zustand.NICHT_GESENDET, emptyList(), false)!!.startsWith("Nicht gesendet."))
        assertNull(standwarnung(Zustand.ANGEKOMMEN, h("Mia" to Zustand.ANGEKOMMEN, "Alex" to Zustand.GESENDET), offline = true))
        assertTrue("Mia" in standwarnung(Zustand.ANGEKOMMEN, h("Mia" to Zustand.NICHT_GESENDET, "Alex" to Zustand.ANGEKOMMEN), false)!!)
    }

    @Test
    fun nurEigeneNachrichtenTragenEinenStand() {
        fun traegt(art: Nachrichtenart, eigen: Boolean = true, geloescht: Boolean = false, ja: Boolean = false) = traegtStand(eigen, art, geloescht, ja)
        assertTrue(traegt(Nachrichtenart.TEXT))
        assertFalse(traegt(Nachrichtenart.TEXT, eigen = false))
        assertFalse(traegt(Nachrichtenart.TEXT, geloescht = true))
        assertFalse(traegt(Nachrichtenart.ANRUF))
        assertFalse(traegt(Nachrichtenart.EINLADUNG, ja = true))
        assertFalse(traegt(Nachrichtenart.KONTAKTKARTE))
        assertTrue(traegt(Nachrichtenart.KONTAKTKARTE, ja = true))
    }
}
