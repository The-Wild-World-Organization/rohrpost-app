package de.m3n5ch.rohrpost.kern

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

// Der Verlauf im Reiter „Anfragen“ ist ein eigenes Format in der Ablage (Paket „Anfragen-Übersicht“). Der Testvektor
// ist von Hand aus der Beschreibung in Anfrageverlauf.kt gebaut und hält das Format fest. Nur synthetische Daten.
class AnfrageverlaufTest {
    private val beleg = ByteArray(32) { 0xAA.toByte() }

    private val eintrag = hex(
        "01" +
            "0102030405060708" +
            "00000004" + "4c697361" + // Lisa
            "00000010" + "6c697361406578616d706c652e6f7267" + // lisa@example.org
            "01" + // freigegeben
            "1112131415161718" +
            "00000020" + "aa".repeat(32),
    )

    private val tag = 24L * 60 * 60 * 1000

    private fun anfrage(nummer: Long, name: String, eingang: Long) =
        Mitmachanfrage(nummer, name, "$name@example.org".lowercase(), eingang, ByteArray(Mitmachen.SCHLUESSEL))

    @Test
    fun eintragHatFestesFormat() {
        val bytes = Anfrageverlauf.eintragBytes(0x0102030405060708, "Lisa", "lisa@example.org", Anfragestand.FREIGEGEBEN, 0x1112131415161718, beleg)
        assertContentEquals(eintrag, bytes)
        val gelesen = Anfrageverlauf.eintragLesen(7, eintrag)
        assertEquals("Lisa", gelesen.name)
        assertEquals("lisa@example.org", gelesen.email)
        assertEquals(Anfragestand.FREIGEGEBEN, gelesen.stand)
        assertEquals(0x0102030405060708, gelesen.eingang)
        assertEquals(0x1112131415161718, gelesen.seit)
    }

    @Test
    fun falscheFassungUnbekannterStandUndAngehaengteBytesBrechenAb() {
        assertFailsWith<Protokollfehler> { Anfrageverlauf.eintragLesen(1, eintrag.copyOf().also { it[0] = 2 }) }
        val stand = 1 + 8 + 4 + 4 + 4 + 16
        assertFailsWith<Protokollfehler> { Anfrageverlauf.eintragLesen(1, eintrag.copyOf().also { it[stand] = 2 }) }
        assertFailsWith<Protokollfehler> { Anfrageverlauf.eintragLesen(1, eintrag + byteArrayOf(0)) }
    }

    @Test
    fun neueKommenAlsOffenHinzu() {
        val ablage = SpeicherAblage()
        val verlauf = Anfrageverlauf(ablage)
        verlauf.abgleichen(listOf(anfrage(1, "Lisa", 1000), anfrage(2, "Tom", 2000)), 3000)
        val liste = verlauf.liste(3000)
        assertEquals(listOf(2L, 1L), liste.map { it.nummer })
        assertTrue(liste.all { it.stand == Anfragestand.OFFEN })
        // Ein zweiter Abgleich ändert nichts.
        verlauf.abgleichen(listOf(anfrage(1, "Lisa", 1000), anfrage(2, "Tom", 2000)), 4000)
        assertEquals(listOf(Anfragestand.OFFEN, Anfragestand.OFFEN), verlauf.liste(4000).map { it.stand })
    }

    @Test
    fun freigegebenWirdDabeiOderNichtEingerichtet() {
        val ablage = SpeicherAblage()
        val verlauf = Anfrageverlauf(ablage)
        val lisa = anfrage(1, "Lisa", 1000)
        val tom = anfrage(2, "Tom", 1000)
        verlauf.abgleichen(listOf(lisa, tom), 1000)
        verlauf.freigegeben(lisa, beleg, 2000)
        verlauf.freigegeben(tom, ByteArray(32) { 1 }, 2000)
        verlauf.abgleichen(emptyList(), 3000)
        assertEquals(Anfragestand.FREIGEGEBEN, verlauf.liste(3000).first { it.nummer == 1L }.stand)
        verlauf.angekommen(beleg, 5000)
        verlauf.angekommen(ByteArray(32) { 9 }, 5000) // fremder Beleg: nichts
        val spaeter = verlauf.liste(2000 + 3 * tag)
        assertEquals(Anfragestand.DABEI, spaeter.first { it.nummer == 1L }.stand)
        assertEquals(5000, spaeter.first { it.nummer == 1L }.seit)
        assertEquals(Anfragestand.NICHT_EINGERICHTET, spaeter.first { it.nummer == 2L }.stand)
    }

    @Test
    fun verschwundeneSindAbgelaufenOderVerschwunden() {
        val ablage = SpeicherAblage()
        val verlauf = Anfrageverlauf(ablage)
        verlauf.abgleichen(listOf(anfrage(1, "Max", 0), anfrage(2, "Anna", 6 * tag), anfrage(3, "Test User", 6 * tag)), 6 * tag)
        verlauf.abgelehnt(anfrage(3, "Test User", 6 * tag), 6 * tag + 5)
        verlauf.abgleichen(emptyList(), 8 * tag)
        val liste = verlauf.liste(8 * tag).associateBy { it.nummer }
        assertEquals(Anfragestand.ABGELAUFEN, liste.getValue(1).stand)
        assertEquals(7 * tag, liste.getValue(1).seit)
        assertEquals(Anfragestand.VERSCHWUNDEN, liste.getValue(2).stand)
        assertEquals(Anfragestand.ABGELEHNT, liste.getValue(3).stand)
    }

    @Test
    fun verloreneAntwortWirdTrotzdemDabei() {
        val ablage = SpeicherAblage()
        val verlauf = Anfrageverlauf(ablage)
        val lisa = anfrage(1, "Lisa", 1000)
        verlauf.abgleichen(listOf(lisa), 1000)
        verlauf.belegMerken(lisa, beleg)
        // Die Freigabe galt als gescheitert, beim Server ist die Anfrage aber beantwortet und damit weg.
        verlauf.abgleichen(emptyList(), 2000)
        assertEquals(Anfragestand.VERSCHWUNDEN, verlauf.liste(2000).single().stand)
        verlauf.angekommen(beleg, 3000)
        assertEquals(Anfragestand.DABEI, verlauf.liste(3000).single().stand)
    }

    @Test
    fun behaeltNurDieNeuesten() {
        val ablage = SpeicherAblage()
        val verlauf = Anfrageverlauf(ablage)
        val viele = (1L..(Anfrageverlauf.MAX + 5L)).map { anfrage(it, "P$it", it) }
        verlauf.abgleichen(viele, 10)
        val liste = verlauf.liste(10)
        assertEquals(Anfrageverlauf.MAX, liste.size)
        assertEquals(Anfrageverlauf.MAX + 5L, liste.first().nummer)
        assertEquals(6L, liste.last().nummer)
    }
}
