package de.m3n5ch.rohrpost.kern

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Paket „Stand am PC“ (22.12.2026): Wer am einen eigenen Gerät schreibt, sieht am anderen denselben Stand (angekommen,
 * gelesen, je Mitglied), und Ändern oder Löschen vom anderen Gerät aus erreicht die Gruppe. Synthetische Konten, kein Netz.
 */
class StandEigenerGeraeteTest {
    private val alex = "0b6f3c1e-7d2a-4f5b-8c9d-0123456789ab"
    private val mia = "5f0c7a3e-2b1d-4c8e-9a6f-0123456789ab"
    private val tom = "7a1b2c3d-4e5f-4a6b-8c7d-0123456789ab"
    private val server = Testserver()
    private val offen = mutableListOf<Brieftraeger>()

    @AfterTest
    fun aufraeumen() = offen.forEach { it.beenden() }

    private class Handy(val ablage: SpeicherAblage, val geraet: Geraet, val b: Brieftraeger)

    private val netz = mapOf("netz/server" to "http://127.0.0.1:1".encodeToByteArray(), "netz/zugang" to ByteArray(32))

    private fun oeffnen(ablage: SpeicherAblage, geraet: Geraet): Handy {
        server.registrieren(geraet.adresse, geraet.prekeysPflegen()!!)
        return Handy(ablage, geraet, Brieftraeger.oeffnen(ablage, uhr = { 1_000_000L })!!.also { offen += it })
    }

    private fun handy(konto: String): Handy = SpeicherAblage().let { oeffnen(it, Geraet.einrichten(it, Geraeteadresse(konto, 1), netz)) }

    private fun pc(h: Handy, nummer: Int = 2): Handy {
        val anfrage = Kopplungsanfrage.neu()
        val ablage = SpeicherAblage()
        return oeffnen(ablage, Geraet.gekoppelt(ablage, anfrage.annehmen(h.geraet.kopplungBeantworten(anfrage.qrInhalt())), nummer, netz + (Brieftraeger.PC_GERAET to byteArrayOf(1))))
    }

    private var naechste = 1L

    private fun schicken(von: Handy, an: Handy, inhalt: Inhalt) {
        val u = von.geraet.verschluesseln(listOf(an.geraet.adresse), inhalt, { server.buendel(it) }).single()
        an.b.verarbeiten(NetzNachricht(naechste++, von.geraet.adresse.konto, von.geraet.adresse.geraet, u.art.zahl, u.daten, 0))
    }

    private fun bestaetigung(art: Bestaetigungsart, kennung: Nachrichtenkennung, gruppe: String? = null) =
        Inhalt.Bestaetigung(Nachrichtenkennung.neu(), 2, art, listOf(kennung), gruppe = gruppe)

    /** Alex mit Handy und PC, Mia und Tom, alle in einer Gruppe. */
    private inner class Lage {
        val a = handy(alex)
        val pc = pc(a)
        val m = handy(mia)
        val t = handy(tom)
        val gruppe: String

        init {
            for (h in listOf(m, t)) for (z in listOf(a, pc)) schicken(h, z, Inhalt.Text(Nachrichtenkennung.neu(), 1, "Hallo"))
            gruppe = a.b.gruppeAnlegen("Ausflug", listOf(mia, tom))
            val stand = a.ablage.schluessel("ausgang/").map { s -> Leser(a.ablage.lesen(s)!!).run { byte(); text(36); byte(); Inhalt.lesen(folge(Int.MAX_VALUE)) } }
                .filterIsInstance<Inhalt.Gruppenstand>().last()
            schicken(a, pc, stand)
        }
    }

    @Test
    fun gruppennachrichtVomAnderenGeraetZeigtDieHaken() {
        with(Lage()) {
            val n = a.b.schreiben(gruppe, "Morgen um neun?")
            schicken(a, pc, Inhalt.Text(n.kennung, n.zeit, n.text!!, gruppe, gruppe))
            assertEquals(mapOf(mia to Zustand.GESENDET, tom to Zustand.GESENDET), pc.b.verlauf.haken(gruppe, n.kennung))
            schicken(m, pc, bestaetigung(Bestaetigungsart.GELESEN, n.kennung, gruppe))
            assertEquals(mapOf(mia to Zustand.GELESEN, tom to Zustand.GESENDET), pc.b.verlauf.haken(gruppe, n.kennung))
            schicken(t, pc, bestaetigung(Bestaetigungsart.ANGEKOMMEN, n.kennung, gruppe))
            assertEquals(Zustand.ANGEKOMMEN, pc.b.verlauf.nachricht(gruppe, n.kennung)!!.zustand)
            // Kommt die Kopie noch einmal, bleibt der Stand.
            schicken(a, pc, Inhalt.Text(n.kennung, n.zeit, n.text, gruppe, gruppe))
            assertEquals(mapOf(mia to Zustand.GELESEN, tom to Zustand.ANGEKOMMEN), pc.b.verlauf.haken(gruppe, n.kennung))
        }
    }

    @Test
    fun bestaetigungVorDerKopieZaehlt() {
        with(Lage()) {
            val inGruppe = Nachrichtenkennung.neu()
            schicken(m, pc, bestaetigung(Bestaetigungsart.GELESEN, inGruppe, gruppe))
            schicken(m, pc, bestaetigung(Bestaetigungsart.ANGEKOMMEN, inGruppe, gruppe))
            schicken(a, pc, Inhalt.Text(inGruppe, 2, "Hallo zusammen", gruppe, gruppe))
            assertEquals(mapOf(mia to Zustand.GELESEN, tom to Zustand.GESENDET), pc.b.verlauf.haken(gruppe, inGruppe))

            val zuZweit = Nachrichtenkennung.neu()
            schicken(m, pc, bestaetigung(Bestaetigungsart.ANGEKOMMEN, zuZweit))
            schicken(a, pc, Inhalt.Text(zuZweit, 2, "Hallo Mia", mia))
            assertEquals(Zustand.ANGEKOMMEN, pc.b.verlauf.nachricht(mia, zuZweit)!!.zustand)
            assertTrue(pc.ablage.schluessel("hakfrueh/").isEmpty())
        }
    }

    @Test
    fun abgeschalteteLesebestaetigungGiltAuchVorDerKopie() {
        with(Lage()) {
            pc.b.lesebestaetigungenSchalten(false)
            for (g in listOf(null, gruppe)) {
                val kennung = Nachrichtenkennung.neu()
                schicken(m, pc, bestaetigung(Bestaetigungsart.ANGEKOMMEN, kennung, g))
                schicken(m, pc, bestaetigung(Bestaetigungsart.GELESEN, kennung, g))
                schicken(a, pc, Inhalt.Text(kennung, 2, "Hallo", g ?: mia, g))
                assertEquals(Zustand.ANGEKOMMEN, if (g == null) pc.b.verlauf.nachricht(mia, kennung)!!.zustand else pc.b.verlauf.haken(g, kennung)[mia])
            }
        }
    }

    /** Wen die Nachricht nie erreichte und wer beim Schreiben noch nicht dabei war, steht am anderen Gerät nicht als „unterwegs“. */
    @Test
    fun nichtErreichteStehenAuchAmAnderenGeraet() {
        for (zuerstDerStand in listOf(true, false)) with(Lage()) {
            val n = Nachrichtenkennung.neu()
            val stand = Inhalt.Zustellstand(Nachrichtenkennung.neu(), 2, n, mapOf(mia to true, tom to false), gruppe, gruppe)
            if (zuerstDerStand) schicken(a, pc, stand)
            schicken(a, pc, Inhalt.Text(n, 2, "Hallo", gruppe, gruppe))
            schicken(m, pc, bestaetigung(Bestaetigungsart.GELESEN, n, gruppe))
            if (!zuerstDerStand) schicken(a, pc, stand)
            assertEquals(mapOf(mia to Zustand.GELESEN, tom to Zustand.NICHT_GESENDET), pc.b.verlauf.haken(gruppe, n))
            assertEquals(Zustand.GELESEN, pc.b.verlauf.nachricht(gruppe, n)!!.zustand)
            assertTrue(pc.ablage.schluessel("hakstand/").isEmpty())

            val nurMia = Nachrichtenkennung.neu()
            schicken(a, pc, Inhalt.Text(nurMia, 3, "Hallo", gruppe, gruppe))
            schicken(a, pc, Inhalt.Zustellstand(Nachrichtenkennung.neu(), 3, nurMia, mapOf(mia to true), gruppe, gruppe))
            assertEquals(setOf(mia), pc.b.verlauf.haken(gruppe, nurMia).keys)

            val anKeinen = Nachrichtenkennung.neu()
            schicken(a, pc, Inhalt.Text(anKeinen, 4, "Hallo", gruppe, gruppe))
            // Nur eigene Geräte dürfen das sagen.
            schicken(m, pc, Inhalt.Zustellstand(Nachrichtenkennung.neu(), 4, anKeinen, mapOf(mia to false, tom to false), gruppe))
            assertEquals(Zustand.GESENDET, pc.b.verlauf.nachricht(gruppe, anKeinen)!!.zustand)
            schicken(a, pc, Inhalt.Zustellstand(Nachrichtenkennung.neu(), 4, anKeinen, mapOf(mia to false, tom to false), gruppe, gruppe))
            assertEquals(Zustand.NICHT_GESENDET, pc.b.verlauf.nachricht(gruppe, anKeinen)!!.zustand)
        }
    }

    /** Die Kopie und eine Bestätigung kommen vor dem Stand der neuen Gruppe: Beides wartet, die Gruppe entsteht trotzdem. */
    @Test
    fun kopieVorDemGruppenstandWartet() {
        with(Lage()) {
            val neu = a.b.gruppeAnlegen("Kino", listOf(mia, tom))
            val stand = a.ablage.schluessel("ausgang/").map { s -> Leser(a.ablage.lesen(s)!!).run { byte(); text(36); byte(); Inhalt.lesen(folge(Int.MAX_VALUE)) } }
                .filterIsInstance<Inhalt.Gruppenstand>().last { it.gruppe == neu }
            val n = a.b.schreiben(neu, "Heute?")
            schicken(a, pc, Inhalt.Text(n.kennung, n.zeit, n.text!!, neu, neu))
            schicken(m, pc, bestaetigung(Bestaetigungsart.GELESEN, n.kennung, neu))
            schicken(a, pc, stand)
            assertEquals("Kino", pc.b.verlauf.gruppe(neu)?.name)
            assertEquals("Heute?", pc.b.verlauf.nachricht(neu, n.kennung)?.text)
            assertEquals(mapOf(mia to Zustand.GELESEN, tom to Zustand.GESENDET), pc.b.verlauf.haken(neu, n.kennung))
            assertTrue(pc.ablage.schluessel("gwarten/").isEmpty())
        }
    }

    /** Fremde Kennungen füllen die Ablage nicht: Es bleiben höchstens 100 je Gespräch, die neuesten. */
    @Test
    fun vorgemerktesIstBegrenzt() {
        with(Lage()) {
            repeat(3) { schicken(m, pc, Inhalt.Bestaetigung(Nachrichtenkennung.neu(), 2, Bestaetigungsart.GELESEN, List(80) { Nachrichtenkennung.neu() })) }
            assertEquals(100, pc.ablage.schluessel("hakfrueh/$mia/").size)
        }
    }

    /** Einen Verlauf nimmt der PC nur vom eigenen Handy an, nicht von einem weiteren PC desselben Kontos. */
    @Test
    fun verlaufNurVomHandy() {
        val a = handy(alex)
        val pc = pc(a)
        val zweiter = pc(a, nummer = 3)
        val uebergabe = Inhalt.Verlaufsuebergabe(Nachrichtenkennung.neu(), 1, Anhangsverweis("abc", ByteArray(64), ByteArray(32), 5, "application/octet-stream"))
        schicken(zweiter, pc, uebergabe)
        assertEquals(false, pc.b.uebergabeOffen())
        schicken(a, pc, uebergabe)
        assertEquals(true, pc.b.uebergabeOffen())
    }
}
