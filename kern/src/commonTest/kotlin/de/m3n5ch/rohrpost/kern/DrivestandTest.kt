package de.m3n5ch.rohrpost.kern

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

/** Ablageformat [Drivestand]. Die Testvektoren sind von Hand aus der Beschreibung gebaut. */
class DrivestandTest {
    private fun hex(text: String) = text.replace(" ", "").chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    private val leer = hex("01 00 0000000000000000 0000000000000000 0000000000000000 00000000 0000000000000000 00 00 00000000")
    private val voll = Drivestand(
        an = true,
        eingeschaltet = 1,
        bestaetigt = 2,
        grossZeit = 3,
        grossSummen = setOf("bb", "aa"),
        gemeldet = 4,
        zustimmungFehlt = true,
        offen = DriveUpload(gross = true, name = "n", sitzung = "s", laenge = 5, md5 = "m", begonnen = 6, summen = setOf("cc")),
        grossId = "g",
    )
    private val vollBytes = hex(
        "01 01 0000000000000001 0000000000000002 0000000000000003 00000002 00000002 6161 00000002 6262" +
            "0000000000000004 01 01 01 00000001 6e 00000001 73 0000000000000005 00000001 6d 0000000000000006" +
            "00000001 00000002 6363 00000001 67",
    )

    @Test
    fun testvektoren() {
        assertContentEquals(leer, Drivestand().fertig())
        assertContentEquals(vollBytes, voll.fertig())
        assertEquals(Drivestand(), Drivestand.lesen(leer))
        assertEquals(voll, Drivestand.lesen(vollBytes))
    }

    @Test
    fun standOhneKennungDerGrossenDateiBleibtLesbar() {
        assertEquals(voll.copy(grossId = ""), Drivestand.lesen(vollBytes.copyOf(vollBytes.size - 5)))
        assertEquals(Drivestand(), Drivestand.lesen(leer.copyOf(leer.size - 4)))
    }

    @Test
    fun unbekanntesUndKaputtesGiltAlsNichtEingerichtet() {
        assertEquals(Drivestand(), Drivestand.lesen(byteArrayOf()))
        assertEquals(Drivestand(), Drivestand.lesen(vollBytes.copyOf(vollBytes.size - 1)))
        assertEquals(Drivestand(), Drivestand.lesen(vollBytes.copyOf().also { it[0] = 2 }))
    }
}
