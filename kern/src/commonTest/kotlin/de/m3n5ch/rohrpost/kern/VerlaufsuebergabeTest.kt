package de.m3n5ch.rohrpost.kern

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** Verlauf vom Handy auf den PC (Paket „Chats auf dem PC“, Typ 70). Nur synthetische Daten. */
class VerlaufsuebergabeTest {
    private val konto = "0b6f3c1e-7d2a-4f5b-8c9d-0123456789ab"
    private val mia = "5c1d2e3f-4a5b-4c6d-8e7f-00112233aabb"

    private fun kennung(n: Int) = Nachrichtenkennung(ByteArray(16) { n.toByte() })

    private fun nachricht(v: Verlauf, nr: Int, richtung: Richtung, text: String, eingang: Long, zustand: Zustand) {
        v.gespraechAnlegen(mia, "Mia")
        v.anlegen(mia, kennung(nr), richtung, Nachrichtenart.TEXT, text, eingang, eingang, zustand)
    }

    private fun texte(v: Verlauf) = v.nachrichten(mia).map { it.text }

    // Eigenes Format: Version 1, Konto, Zeit, Anzahl, je Schlüssel und Wert, aufsteigend.
    @Test
    fun klartextHatFestesFormat() {
        val ablage = SpeicherAblage()
        ablage.schreiben(Brieftraeger.PROFIL_EIGEN, ByteArray(32) { 1 })
        ablage.schreiben("gespraech/$mia", Schreiber().text("Mia").fertig())
        ablage.schreiben("eigen/identitaet", byteArrayOf(9)) // privat, geht nie mit
        val klar = Verlaufsuebergabe.klartext(ablage, konto, 1_000L)
        val erwartet = Schreiber().byte(1).text(konto).lang(1_000L).zahl(2)
            .text("eigen/profil").folge(ByteArray(32) { 1 })
            .text("gespraech/$mia").folge(Schreiber().text("Mia").fertig()).fertig()
        assertContentEquals(erwartet, klar)
        // Eingefroren: Dieses Format nie ändern, nur ein neues (Version 2) daneben.
        assertEquals("010000002430623666336331652d376432612d346635622d386339642d30313233343536373839616200000000000003e8000000020000000c656967656e2f70726f66696c0000002001010101010101010101010101010101010101010101010101010101010101010000002e6765737072616563682f35633164326533662d346135622d346336642d386537662d30303131323233336161626200000007000000034d6961", klar.alsHex())
        val werte = Verlaufsuebergabe.lesen(klar, konto)
        assertEquals(setOf("eigen/profil", "gespraech/$mia"), werte.keys)
        assertNull(werte["eigen/identitaet"])
    }

    @Test
    fun fremdesKontoUndFremdeSchluesselWerdenAbgelehnt() {
        val ablage = SpeicherAblage()
        ablage.schreiben(Brieftraeger.PROFIL_EIGEN, ByteArray(32) { 1 })
        val klar = Verlaufsuebergabe.klartext(ablage, konto, 1)
        erwarteFehler(Fehlerart.UNGUELTIG) { Verlaufsuebergabe.lesen(klar, mia) }
        val schlecht = Schreiber().byte(1).text(konto).lang(1).zahl(1).text("eigen/identitaet").folge(byteArrayOf(1)).fertig()
        erwarteFehler(Fehlerart.UNGUELTIG) { Verlaufsuebergabe.lesen(schlecht, konto) }
        erwarteFehler(Fehlerart.UNGUELTIG) { Verlaufsuebergabe.lesen(klar + byteArrayOf(0), konto) }
    }

    @Test
    fun mischtNachEingangUndLaesstVorhandenesStehen() {
        val handy = SpeicherAblage()
        val hv = Verlauf(handy)
        nachricht(hv, 1, Richtung.EIN, "alt", 100, Zustand.GELESEN)
        nachricht(hv, 2, Richtung.AUS, "doppelt", 200, Zustand.GESENDET)
        nachricht(hv, 3, Richtung.AUS, "wartet", 300, Zustand.WARTET)
        hv.reagieren(mia, kennung(1), mia, "👍", 120)
        val pc = SpeicherAblage()
        val pv = Verlauf(pc)
        nachricht(pv, 4, Richtung.EIN, "neu am pc", 150, Zustand.NEU)
        nachricht(pv, 2, Richtung.AUS, "doppelt", 999, Zustand.GESENDET)

        val werte = Verlaufsuebergabe.lesen(Verlaufsuebergabe.klartext(handy, konto, 5), konto)
        val zahlen = Uebernahmezahlen()
        assertEquals(1, pv.uebernehmen(werte, zahlen) { "00".repeat(16) })
        // Für das Protokoll (Paket „Logging“): eine neu, eine schon da, eine wartet noch auf dem Handy.
        assertEquals(listOf(1, 1, 1, 0, 1), listOf(zahlen.neu, zahlen.schonDa, zahlen.wartend, zahlen.unlesbar, zahlen.gespraeche))
        assertEquals(listOf("alt", "neu am pc", "doppelt"), texte(pv))
        // Das Doppelte ist nicht verdoppelt und die Nummern sind lückenlos neu vergeben.
        assertEquals(3, pc.schluessel("verlauf/$mia/").size)
        assertEquals("👍", assertNotNull(pv.nachricht(mia, kennung(1))).reaktionen.single().emoji)
        assertNull(pv.nachricht(mia, kennung(3)))
        assertEquals("Mia", pv.gespraeche().single().name)
        // Ein zweites Mal ändert nichts.
        assertEquals(0, pv.uebernehmen(werte) { "00".repeat(16) })
        assertEquals(listOf("alt", "neu am pc", "doppelt"), texte(pv))
    }

    @Test
    fun wasVorDerNachrichtAnkamGiltNachDemUebernehmen() {
        val alt = SpeicherAblage()
        val av = Verlauf(alt)
        nachricht(av, 1, Richtung.EIN, "zurückgezogen", 100, Zustand.GELESEN)
        nachricht(av, 2, Richtung.EIN, "markiert", 200, Zustand.GELESEN)
        nachricht(av, 3, Richtung.EIN, "fremd zurückgezogen", 300, Zustand.GELESEN)
        av.reagieren(mia, kennung(2), mia, "👍", 210)
        av.reagieren(mia, kennung(2), konto, "❤️", 220)
        val hier = SpeicherAblage()
        val hv = Verlauf(hier)
        nachricht(hv, 4, Richtung.EIN, "neu hier", 400, Zustand.NEU)
        hv.loeschenVormerken(mia, kennung(1), Richtung.EIN, null)
        // Nur wer sie schrieb, zieht sie zurück.
        hv.loeschenVormerken(mia, kennung(3), Richtung.AUS, null)
        hv.reagieren(mia, kennung(2), mia, "😂", 500)

        val werte = Verlaufsuebergabe.lesen(Verlaufsuebergabe.klartext(alt, konto, 5), konto)
        assertEquals(3, hv.uebernehmen(werte) { "00".repeat(16) })
        val weg = assertNotNull(hv.nachricht(mia, kennung(1)))
        assertEquals(Loeschart.FUER_ALLE, weg.geloescht)
        assertNull(weg.text)
        assertEquals("fremd zurückgezogen", assertNotNull(hv.nachricht(mia, kennung(3))).text)
        assertEquals(mapOf(mia to "😂", konto to "❤️"), assertNotNull(hv.nachricht(mia, kennung(2))).reaktionen.associate { it.von to it.emoji })
        assertEquals(emptyList(), hier.schluessel(Verlauf.GELOESCHT_VOR))
    }

    @Test
    fun fehlercodeTraegtKeinenText() {
        assertEquals("Netz: KEIN_NETZ", Fehlercode.text(Fehlercode.von(Netzfehler(Netzfehlerart.KEIN_NETZ))))
        assertEquals("Protokoll: UNGUELTIG", Fehlercode.text(Fehlercode.von(Protokollfehler(Fehlerart.UNGUELTIG))))
        assertEquals("IllegalArgumentException", Fehlercode.text(Fehlercode.von(IllegalArgumentException("geheimer Text"))))
        assertEquals("andere Ausnahme", Fehlercode.text(Fehlercode.von(object : Exception("geheimer Text") {})))
        // Feste Nummern: Android speichert sie im Zustellprotokoll.
        assertEquals(1000L, Fehlercode.von(Netzfehler(Netzfehlerart.entries.first())))
        assertEquals(2000L + Fehlerart.SITZUNG_BESCHAEDIGT.ordinal, 2008L)
        assertEquals(3001L, Fehlercode.von(IllegalArgumentException()))
    }
}
