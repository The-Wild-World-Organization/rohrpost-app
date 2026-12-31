package de.m3n5ch.rohrpost

import de.m3n5ch.rohrpost.kern.Nachrichtenkennung
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class BlasenzieleTest {
    @Test
    fun jederBlasenschluesselFuehrtZurNachricht() {
        val ziele = Blasenziele()
        val text = Nachrichtenkennung(ByteArray(16) { 1 })
        val foto = Nachrichtenkennung(ByteArray(16) { 2 })
        val textschluessel = ziele.merken("konto-a", text)
        val fotoschluessel = ziele.merken("konto-b", foto)

        assertEquals("konto-a" to text, ziele[textschluessel])
        assertEquals("konto-b" to foto, ziele[fotoschluessel])
        assertNull(ziele["unbekannt"])
    }
}
