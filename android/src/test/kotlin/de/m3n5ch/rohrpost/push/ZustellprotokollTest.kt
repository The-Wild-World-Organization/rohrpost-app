package de.m3n5ch.rohrpost.push

import com.google.firebase.messaging.RemoteMessage
import de.m3n5ch.rohrpost.kern.Fehlercode
import de.m3n5ch.rohrpost.kern.Protokollereignis
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

// Zustellprotokoll: Format, Kürzen und wie ein Push ankam. Nur Uhrzeiten und feste Ereignisse.
class ZustellprotokollTest {
    private val tag = 24 * 60 * 60 * 1000L
    private val jetzt = 100 * tag

    @Test
    fun formatHinUndZurueck() {
        val eintraege = listOf(
            Zustelleintrag(jetzt - 2, Zustellereignis.PUSH_HOCH),
            Zustelleintrag(jetzt - 1, Zustellereignis.PUSH_VERARBEITET),
            Zustelleintrag(jetzt, Zustellereignis.VERLAUF_NACHRICHTEN, 4711),
        )
        val bytes = Zustellprotokoll.kodieren(eintraege)
        assertEquals(1 + 3 * 17, bytes.size)
        // Von Hand: Fassung 2, dann Zeit als 8 Bytes Big Endian, das Ereignis und die Zahl als 8 Bytes Big Endian.
        assertEquals(2, bytes[0].toInt())
        assertEquals(2, bytes[9].toInt())
        assertEquals(25, bytes[43].toInt())
        assertEquals("0000000000001267", bytes.copyOfRange(44, 52).joinToString("") { "%02x".format(it) })
        val gelesen = Zustellprotokoll.lesen(bytes)
        assertEquals(eintraege.map { Triple(it.zeit, it.ereignis, it.zahl) }, gelesen.map { Triple(it.zeit, it.ereignis, it.zahl) })
    }

    // Was ältere Fassungen gespeichert haben (Fassung 1, ohne Zahl), bleibt lesbar.
    @Test
    fun fassungEinsBleibtLesbar() {
        val alt = byteArrayOf(1, 0, 0, 0, 0, 0, 0, 0, 5, 2, 0, 0, 0, 0, 0, 0, 0, 6, 16)
        val gelesen = Zustellprotokoll.lesen(alt)
        assertEquals(listOf(Triple(5L, Zustellereignis.PUSH_HOCH, 0L), Triple(6L, Zustellereignis.BENACHRICHTIGT, 0L)), gelesen.map { Triple(it.zeit, it.ereignis, it.zahl) })
    }

    // Jedes Ereignis des Kerns hat am Handy eines gleichen Namens.
    @Test
    fun kernereignisseHabenGegenstueck() {
        Protokollereignis.entries.forEach { assertEquals(it.name, Zustellereignis.von(it).name) }
        assertEquals(Zustellereignis.entries.size, Zustellereignis.entries.map { it.zahl }.toSet().size)
    }

    @Test
    fun alsTextOhneInhalt() {
        val utc = java.util.TimeZone.getTimeZone("UTC")
        val text = Zustellprotokoll.alsText(
            listOf(
                Zustelleintrag(1_000, Zustellereignis.VERLAUF_GESCHEITERT, Fehlercode.von(IllegalArgumentException())),
                Zustelleintrag(0, Zustellereignis.START),
                Zustelleintrag(2_000, Zustellereignis.VERLAUF_GESPRAECHE, 2),
            ),
            "Kopf",
            utc,
        )
        assertEquals(
            "Kopf\n1970-01-01 00:00:00  START\n1970-01-01 00:00:01  VERLAUF_GESCHEITERT  IllegalArgumentException\n1970-01-01 00:00:02  VERLAUF_GESPRAECHE  2\n",
            text,
        )
    }

    @Test
    fun kaputtesGiltAlsLeer() {
        assertTrue(Zustellprotokoll.lesen(null).isEmpty())
        assertTrue(Zustellprotokoll.lesen(byteArrayOf(2)).isEmpty())
        assertTrue(Zustellprotokoll.lesen(byteArrayOf(1, 0, 0)).isEmpty())
        // Unbekanntes Ereignis fällt weg, der Rest bleibt.
        val bytes = Zustellprotokoll.kodieren(listOf(Zustelleintrag(5, Zustellereignis.START), Zustelleintrag(6, Zustellereignis.START)))
        bytes[26] = 99
        assertEquals(listOf(5L), Zustellprotokoll.lesen(bytes).map { it.zeit })
    }

    @Test
    fun kuerztAufGrenzeUndVierzehnTage() {
        var liste = emptyList<Zustelleintrag>()
        repeat(Zustellprotokoll.HOECHSTENS + 10) { liste = Zustellprotokoll.anhaengen(liste, Zustelleintrag(jetzt + it, Zustellereignis.START), jetzt) }
        assertEquals(Zustellprotokoll.HOECHSTENS, liste.size)
        assertEquals(jetzt + 10, liste.first().zeit)
        val alt = listOf(Zustelleintrag(jetzt - 15 * tag, Zustellereignis.START))
        assertEquals(listOf(jetzt), Zustellprotokoll.anhaengen(alt, Zustelleintrag(jetzt, Zustellereignis.START), jetzt).map { it.zeit })
    }

    @Test
    fun vierzehnTageBleibenStehen() {
        val alt = listOf(Zustelleintrag(jetzt - 13 * tag, Zustellereignis.START))
        assertEquals(2, Zustellprotokoll.anhaengen(alt, Zustelleintrag(jetzt, Zustellereignis.START), jetzt).size)
    }

    @Test
    fun neueEreignisseUeberstehenDasFormat() {
        val neu = listOf(Zustellereignis.SENDEN_GESCHEITERT, Zustellereignis.ABSCHRIFT_FERTIG, Zustellereignis.ABSCHRIFT_GESCHEITERT)
        val gelesen = Zustellprotokoll.lesen(Zustellprotokoll.kodieren(neu.mapIndexed { i, e -> Zustelleintrag(i.toLong(), e) }))
        assertEquals(neu, gelesen.map { it.ereignis })
    }

    @Test
    fun abgestuftWennHochGeschicktUndNormalAngekommen() {
        assertEquals(Zustellereignis.PUSH_HOCH, PushDienst.ereignis(RemoteMessage.PRIORITY_HIGH, RemoteMessage.PRIORITY_HIGH))
        assertEquals(Zustellereignis.PUSH_ABGESTUFT, PushDienst.ereignis(RemoteMessage.PRIORITY_HIGH, RemoteMessage.PRIORITY_NORMAL))
        assertEquals(Zustellereignis.PUSH_NORMAL, PushDienst.ereignis(RemoteMessage.PRIORITY_NORMAL, RemoteMessage.PRIORITY_NORMAL))
    }
}
