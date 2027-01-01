package de.m3n5ch.rohrpost.kern

import org.signal.libsignal.protocol.IdentityKey
import org.signal.libsignal.protocol.IdentityKeyPair
import org.signal.libsignal.protocol.SignalProtocolAddress
import org.signal.libsignal.protocol.state.IdentityKeyStore
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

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

    // Gelöscht: ein Byte hinten am Wert unter `vkennung/` (1 bei mir, 2 für alle), keine neuen Schlüssel.
    @Test
    fun geloeschtesKommtAlsGeloeschtAn() {
        val handy = SpeicherAblage()
        val hv = Verlauf(handy)
        nachricht(hv, 1, Richtung.AUS, "bei mir weg", 100, Zustand.GESENDET)
        nachricht(hv, 2, Richtung.EIN, "für alle weg", 200, Zustand.GELESEN)
        nachricht(hv, 3, Richtung.EIN, "bleibt", 300, Zustand.GELESEN)
        hv.geloeschtSetzen(mia, kennung(1), Loeschart.BEI_MIR)
        hv.geloeschtSetzen(mia, kennung(2), Loeschart.FUER_ALLE)
        // Ein liegen gebliebener Zusatz an Gelöschtem kommt auf dem PC nicht an.
        handy.schreiben("zitat/$mia/${kennung(1)}", byteArrayOf(1))

        val werte = Verlaufsuebergabe.lesen(Verlaufsuebergabe.klartext(handy, konto, 5), konto)
        assertTrue(werte.keys.none { it.startsWith("geloescht/") }, "ältere PCs lehnen neue Bereiche ab")
        assertEquals("000000000000000101", werte.getValue("vkennung/$mia/${kennung(1)}").alsHex())
        assertEquals("000000000000000202", werte.getValue("vkennung/$mia/${kennung(2)}").alsHex())
        assertEquals(8, werte.getValue("vkennung/$mia/${kennung(3)}").size)

        val pc = SpeicherAblage()
        val pv = Verlauf(pc)
        assertEquals(3, pv.uebernehmen(werte) { "00".repeat(16) })
        assertNull(pc.lesen("zitat/$mia/${kennung(1)}"))
        assertEquals(listOf(Loeschart.BEI_MIR, Loeschart.FUER_ALLE, null), pv.nachrichten(mia).map { it.geloescht })
        assertEquals(listOf(null, null, "bleibt"), texte(pv))
    }

    // Zurückgezogen, während der Verlauf noch unterwegs ist: Der neue PC kennt das Gespräch noch nicht.
    @Test
    fun zurueckziehenVorDemVerlaufGiltAufDemNeuenPc() {
        val handy = SpeicherAblage()
        nachricht(Verlauf(handy), 2, Richtung.EIN, "nimm ich zurück", 200, Zustand.GELESEN)
        val werte = Verlaufsuebergabe.lesen(Verlaufsuebergabe.klartext(handy, konto, 5), konto)

        val pc = SpeicherAblage().apply { schreiben(Brieftraeger.PC_GERAET, byteArrayOf(1)) }
        val pv = Verlauf(pc)
        pv.loeschenVormerken(mia, kennung(2), Richtung.EIN, null)
        pv.uebernehmen(werte) { "00".repeat(16) }
        assertEquals(listOf(Loeschart.FUER_ALLE), pv.nachrichten(mia).map { it.geloescht })
        assertEquals(listOf<String?>(null), texte(pv))

        // Ohne PC-Marke merkt sich niemand etwas zu einem unbekannten Gespräch.
        val fremd = SpeicherAblage()
        Verlauf(fremd).loeschenVormerken(mia, kennung(2), Richtung.EIN, null)
        assertTrue(fremd.schluessel(Verlauf.GELOESCHT_VOR).isEmpty())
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

    // --- Schlüssel der Kontakte: Was Handy und PC verschieden kennen, geht nicht still verloren --------------

    private fun schluessel(): IdentityKey = IdentityKeyPair.generate().publicKey

    private fun ablageMit(schluessel: IdentityKey, vertrauen: Vertrauen): SpeicherAblage = SpeicherAblage().also {
        Schluesselspeicher(it).apply {
            einrichten(IdentityKeyPair.generate(), 1, Geraeteadresse(konto, 2))
            assertTrue(vorgeben(mia, schluessel.serialize()))
            vertrauenSetzen(mia, vertrauen)
        }
    }

    private fun uebergeben(handy: Ablage, pc: Ablage, ausDatei: Boolean = false) {
        val werte = Verlaufsuebergabe.lesen(Verlaufsuebergabe.klartext(handy, konto, 5), konto)
        Verlauf(pc).uebernehmen(werte, ausDatei = ausDatei) { "00".repeat(16) }
    }

    private fun darfSenden(pc: Ablage): Boolean = Schluesselspeicher(pc).let {
        it.isTrustedIdentity(SignalProtocolAddress(mia, 1), it.identitaet(mia)!!, IdentityKeyStore.Direction.SENDING)
    }

    @Test
    fun andererSchluesselAmHandyBringtBeiUngeprueftenEinenHinweis() {
        val amPc = schluessel()
        val pc = ablageMit(amPc, Vertrauen.UNGEPRUEFT)
        uebergeben(ablageMit(schluessel(), Vertrauen.UNGEPRUEFT), pc)
        val geraet = Geraet.oeffnen(pc)
        assertEquals(amPc, Schluesselspeicher(pc).identitaet(mia), "Der Schlüssel am PC bleibt")
        assertEquals(Vertrauen.UNGEPRUEFT, geraet.vertrauen(mia))
        assertTrue(darfSenden(pc))
        assertEquals(mapOf(mia to geraet.schluesselmarke(mia)), geraet.neueSchluessel())
        geraet.schluesselwechselGesehen(mia, geraet.neueSchluessel().getValue(mia))
        assertTrue(geraet.neueSchluessel().isEmpty())
    }

    @Test
    fun andererSchluesselSperrtSobaldEinerGeprueftWar() {
        for ((amHandy, amPc) in listOf(
            Vertrauen.GEPRUEFT to Vertrauen.UNGEPRUEFT,
            Vertrauen.GEAENDERT to Vertrauen.UNGEPRUEFT,
            Vertrauen.UNGEPRUEFT to Vertrauen.GEPRUEFT,
            Vertrauen.GEPRUEFT to Vertrauen.GEPRUEFT,
            Vertrauen.GEAENDERT to Vertrauen.GEPRUEFT,
            Vertrauen.UNGEPRUEFT to Vertrauen.GEAENDERT,
        )) {
            val fall = "Handy $amHandy, PC $amPc"
            val bekannt = schluessel()
            val neuer = schluessel()
            val pc = ablageMit(bekannt, amPc)
            uebergeben(ablageMit(neuer, amHandy), pc)
            val speicher = Schluesselspeicher(pc)
            assertEquals(Vertrauen.GEAENDERT, speicher.vertrauen(mia), fall)
            assertEquals(bekannt, speicher.identitaet(mia), fall)
            assertTrue(!darfSenden(pc), fall)
            assertTrue(Geraet.oeffnen(pc).neueSchluessel().isEmpty(), "$fall: nur ein Hinweis, der mit der Sperre")

            // „Trotzdem weiterschreiben“ gilt dem Schlüssel, den der PC hat, und mit ihm geht es weiter.
            Geraet.oeffnen(pc).aenderungAnnehmen(mia)
            speicher.wechselGesehen(mia)
            assertTrue(darfSenden(pc), fall)
            // Ist in Wahrheit der vom Handy der aktuelle, kommt er mit der nächsten Sitzung wie jeder Wechsel: gemeldet.
            speicher.saveIdentity(SignalProtocolAddress(mia, 1), neuer)
            assertEquals(mapOf(mia to speicher.marke(mia)), Geraet.oeffnen(pc).neueSchluessel(), fall)
        }
    }

    @Test
    fun gleicherSchluesselNimmtDieStrengereAngabeVomHandy() {
        for ((amHandy, amPc, danach) in listOf(
            // Die Nachricht kam am PC vor dem Verlauf an: Sonst sperrte dort ein späterer Wechsel nie.
            Triple(Vertrauen.GEPRUEFT, Vertrauen.UNGEPRUEFT, Vertrauen.GEPRUEFT),
            Triple(Vertrauen.GEPRUEFT, Vertrauen.GEAENDERT, Vertrauen.GEAENDERT),
            Triple(Vertrauen.GEAENDERT, Vertrauen.UNGEPRUEFT, Vertrauen.GEAENDERT),
            Triple(Vertrauen.GEAENDERT, Vertrauen.GEPRUEFT, Vertrauen.GEPRUEFT),
            Triple(Vertrauen.UNGEPRUEFT, Vertrauen.GEPRUEFT, Vertrauen.GEPRUEFT),
            Triple(Vertrauen.UNGEPRUEFT, Vertrauen.GEAENDERT, Vertrauen.GEAENDERT),
            Triple(Vertrauen.UNGEPRUEFT, Vertrauen.UNGEPRUEFT, Vertrauen.UNGEPRUEFT),
        )) {
            val gleich = schluessel()
            val pc = ablageMit(gleich, amPc)
            uebergeben(ablageMit(gleich, amHandy), pc)
            assertEquals(danach, Schluesselspeicher(pc).vertrauen(mia), "Handy $amHandy, PC $amPc")
            assertEquals(gleich, Schluesselspeicher(pc).identitaet(mia))
            assertTrue(Geraet.oeffnen(pc).neueSchluessel().isEmpty())
        }
    }

    @Test
    fun alteDateiUndUnlesbarerSchluesselAendernNichts() {
        val pc = ablageMit(schluessel(), Vertrauen.UNGEPRUEFT)
        val vorher = pc.lesen(Schluesselspeicher.IDENTITAET + mia)
        uebergeben(ablageMit(schluessel(), Vertrauen.GEPRUEFT), pc, ausDatei = true)
        val kaputt = SpeicherAblage().also { it.schreiben(Schluesselspeicher.IDENTITAET + mia, byteArrayOf(1, 2, 3)) }
        uebergeben(kaputt, pc)
        assertContentEquals(vorher, pc.lesen(Schluesselspeicher.IDENTITAET + mia))
        assertTrue(Geraet.oeffnen(pc).schluesselwechsel().isEmpty())
    }
}
