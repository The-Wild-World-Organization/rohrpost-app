package de.m3n5ch.rohrpost.datei

import de.m3n5ch.rohrpost.kern.Nachrichtenkennung
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

class TeilregisterTest {
    private fun stueck() = Teilstueck("konto", Nachrichtenkennung(ByteArray(16)), "bild.jpg", "image/jpeg", 3)

    @Test
    fun jedeMarkeGibtGenauIhrStueck() {
        val register = Teilregister()
        val a = stueck()
        val marke = register.eintragen(a)
        assertNotEquals(marke, register.eintragen(stueck()))
        assertSame(a, register.holen(marke))
        assertNull(register.holen("unbekannt"))
        assertNull(register.holen(null))
    }

    @Test
    fun alteEintraegeFallenWeg() {
        val register = Teilregister()
        val erste = register.eintragen(stueck())
        val zweite = register.eintragen(stueck())
        repeat(Teilregister.MAX - 1) { register.eintragen(stueck()) }
        assertNull(register.holen(erste))
        assertEquals("bild.jpg", register.holen(zweite)?.name)
    }
}
