package de.m3n5ch.rohrpost.kern

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Paket „Gruppeneinladung“ (Wahl des Eigentümers vom 17.12.2026, Variante B): Ein Verwalter lädt einen Kontakt ein,
 * der tritt erst mit Ja bei. Synthetische Konten, kein Netz (Senden bleibt im Ausgang, der Test reicht die Inhalte
 * selbst weiter).
 */
class GruppeneinladungTest {
    private val alex = "0b6f3c1e-7d2a-4f5b-8c9d-0123456789ab"
    private val mia = "5f0c7a3e-2b1d-4c8e-9a6f-0123456789ab"
    private val anna = "7a1b2c3d-4e5f-4a6b-8c7d-0123456789ab"
    private val tom = "9c8b7a6d-5e4f-4321-8abc-0123456789ab"
    private val server = Testserver()
    private val offen = mutableListOf<Brieftraeger>()
    private var jetzt = 1_000_000L

    @AfterTest
    fun aufraeumen() = offen.forEach { it.beenden() }

    private class Handy(val ablage: SpeicherAblage, val geraet: Geraet, val b: Brieftraeger)

    private fun handy(konto: String): Handy {
        val ablage = SpeicherAblage()
        val geraet = Geraet.einrichten(ablage, Geraeteadresse(konto, 1), mapOf("netz/server" to "http://127.0.0.1:1".encodeToByteArray(), "netz/zugang" to ByteArray(32)))
        server.registrieren(geraet.adresse, geraet.prekeysPflegen()!!)
        val b = Brieftraeger.oeffnen(ablage, uhr = { jetzt })!!
        offen += b
        return Handy(ablage, geraet, b)
    }

    /** Der gekoppelte PC von [h] (Gerät 2). */
    private fun pc(h: Handy): Handy {
        val anfrage = Kopplungsanfrage.neu()
        val ablage = SpeicherAblage()
        val dazu = mapOf("netz/server" to "http://127.0.0.1:1".encodeToByteArray(), "netz/zugang" to ByteArray(32), Brieftraeger.PC_GERAET to byteArrayOf(1))
        val geraet = Geraet.gekoppelt(ablage, anfrage.annehmen(h.geraet.kopplungBeantworten(anfrage.qrInhalt())), 2, dazu)
        server.registrieren(geraet.adresse, geraet.prekeysPflegen()!!)
        return Handy(ablage, geraet, Brieftraeger.oeffnen(ablage, uhr = { jetzt })!!.also { offen += it })
    }

    private var naechste = 1L

    private fun schicken(von: Handy, an: Handy, inhalt: Inhalt) {
        val u = von.geraet.verschluesseln(listOf(an.geraet.adresse), inhalt, { server.buendel(it) }).single()
        an.b.verarbeiten(NetzNachricht(naechste++, von.geraet.adresse.konto, von.geraet.adresse.geraet, u.art.zahl, u.daten, 0))
    }

    private fun ausgang(h: Handy, konto: String): List<Inhalt> =
        h.ablage.schluessel("ausgang/").mapNotNull { s ->
            val l = Leser(h.ablage.lesen(s)!!)
            if (l.byte() != 1 || l.text(36) != konto) return@mapNotNull null
            l.byte()
            Inhalt.lesen(l.folge(Int.MAX_VALUE))
        }

    private inline fun <reified T : Inhalt> letzter(h: Handy, konto: String): T = ausgang(h, konto).filterIsInstance<T>().last()

    private fun hinweise(h: Handy, gruppe: String): List<String> =
        h.b.verlauf.nachrichten(gruppe).filter { it.art == Nachrichtenart.HINWEIS }.mapNotNull { it.text }

    /** Alex kennt Mia, Anna und Tom, ist mit Anna in der Gruppe „Familie“. */
    private fun bekannt(): List<Handy> {
        val j = handy(alex)
        val v = handy(mia)
        val a = handy(anna)
        for (x in listOf(v, a)) {
            schicken(x, j, Inhalt.Text(Nachrichtenkennung.neu(), 1, "Hallo"))
            schicken(j, x, Inhalt.Text(Nachrichtenkennung.neu(), 1, "Hallo"))
        }
        return listOf(j, v, a)
    }

    @Test
    fun formatBleibt() {
        val k = Nachrichtenkennung(ByteArray(Nachrichtenkennung.LAENGE) { it.toByte() })
        val g = "00000000-0000-4000-8000-000000000001"
        val e = Inhalt.Gruppeneinladung(k, 5, g, "Familie", listOf("Anna"))
        val bytes = e.zuBytes()
        assertEquals(1, bytes[0].toInt())
        assertEquals(18, bytes[1].toInt())
        val zurueck = assertIs<Inhalt.Gruppeneinladung>(Inhalt.lesen(bytes))
        assertEquals(listOf("Anna"), zurueck.mitglieder)
        assertEquals(g, zurueck.ziel)
        assertContentEquals(bytes, zurueck.zuBytes())
        val a = Inhalt.Einladungsantwort(k, 5, k, true).zuBytes()
        assertEquals(67, a[1].toInt())
        assertTrue(assertIs<Inhalt.Einladungsantwort>(Inhalt.lesen(a)).ja)
    }

    @Test
    fun jaTraegtEin() {
        val (j, v, _) = bekannt()
        val gruppe = j.b.gruppeAnlegen("Familie", listOf(anna))
        val karte = j.b.gruppeEinladen(gruppe, mia)
        assertEquals(Nachrichtenart.EINLADUNG, karte.art)
        assertEquals(Kontaktstufe.OFFEN, karte.kontakt!!.stufe)
        // Noch nicht drin.
        assertFalse(mia in j.b.verlauf.gruppe(gruppe)!!.mitglieder)
        val einladung = letzter<Inhalt.Gruppeneinladung>(j, mia)
        assertEquals(gruppe, einladung.ziel)

        schicken(j, v, einladung)
        val beiMia = v.b.verlauf.nachricht(alex, einladung.kennung)!!
        assertEquals(Nachrichtenart.EINLADUNG, beiMia.art)
        assertTrue(v.b.kannEinladungAntworten(beiMia))
        v.b.einladungAntworten(alex, einladung.kennung, ja = true)
        assertFailsWith<IllegalArgumentException> { v.b.einladungAntworten(alex, einladung.kennung, ja = false) }
        val antwort = letzter<Inhalt.Einladungsantwort>(v, alex)

        schicken(v, j, antwort)
        assertTrue(mia in j.b.verlauf.gruppe(gruppe)!!.mitglieder)
        assertEquals(Kontaktstufe.JA, j.b.verlauf.nachricht(mia, einladung.kennung)!!.kontakt!!.stufe)
        assertTrue(hinweise(j, gruppe).any { it.endsWith("ist der Einladung gefolgt.") }, hinweise(j, gruppe).toString())
        assertTrue(hinweise(j, gruppe).none { it.contains("hinzugefügt") })
        // Dieselbe Antwort noch einmal ändert nichts.
        val fassung = j.b.verlauf.gruppe(gruppe)!!.fassung
        schicken(v, j, antwort)
        assertEquals(fassung, j.b.verlauf.gruppe(gruppe)!!.fassung)
    }

    @Test
    fun neinUndFremdeAntwortenTragenNichtEin() {
        val (j, v, _) = bekannt()
        val t = handy(tom)
        schicken(t, j, Inhalt.Text(Nachrichtenkennung.neu(), 1, "Hallo"))
        val gruppe = j.b.gruppeAnlegen("Familie", listOf(anna))
        val karte = j.b.gruppeEinladen(gruppe, mia)
        // Tom antwortet an Mias Stelle: zählt nicht.
        schicken(t, j, Inhalt.Einladungsantwort(Nachrichtenkennung.neu(), 2, karte.kennung, true))
        assertEquals(Kontaktstufe.OFFEN, j.b.verlauf.nachricht(mia, karte.kennung)!!.kontakt!!.stufe)
        schicken(v, j, Inhalt.Einladungsantwort(Nachrichtenkennung.neu(), 3, karte.kennung, false))
        assertEquals(Kontaktstufe.NEIN, j.b.verlauf.nachricht(mia, karte.kennung)!!.kontakt!!.stufe)
        assertTrue(hinweise(j, gruppe).any { it.endsWith("hat die Einladung abgelehnt.") })
        // Ein spätes Ja ändert daran nichts.
        schicken(v, j, Inhalt.Einladungsantwort(Nachrichtenkennung.neu(), 4, karte.kennung, true))
        assertFalse(mia in j.b.verlauf.gruppe(gruppe)!!.mitglieder)
    }

    /**
     * Paket „Gruppen am PC“: Die Einladung geht als Kopie an die eigenen Geräte. Ist der PC aus, der eingeladen hat,
     * trägt das Handy den Eingeladenen ein. Sind beide an, entsteht derselbe Stand, und nichts steht doppelt.
     */
    @Test
    fun jedesEigeneGeraetTraegtEin() {
        val (j, v, _) = bekannt()
        val pc = pc(j)
        schicken(v, pc, Inhalt.Text(Nachrichtenkennung.neu(), 1, "Hallo"))
        val gruppe = j.b.gruppeAnlegen("Familie", listOf(anna))
        schicken(j, pc, letzter<Inhalt.Gruppenstand>(j, anna))

        val karte = pc.b.gruppeEinladen(gruppe, mia)
        val auftrag = pc.ablage.schluessel("ausgang/").map { Leser(pc.ablage.lesen(it)!!) }.last { l -> l.byte(); l.text(36) == mia }
        assertEquals(1, auftrag.byte(), "keine Kopie an die eigenen Geräte")
        val e = letzter<Inhalt.Gruppeneinladung>(pc, mia)
        schicken(pc, j, Inhalt.Gruppeneinladung(e.kennung, e.zeit, e.ziel, e.name, e.mitglieder, mia))
        val amHandy = j.b.verlauf.nachricht(mia, karte.kennung)!!
        assertEquals(Richtung.AUS, amHandy.richtung)
        assertEquals(Kontaktstufe.OFFEN, amHandy.kontakt!!.stufe)
        // Auch vom Handy aus geht keine zweite Einladung hinaus.
        assertEquals(karte.kennung, j.b.gruppeEinladen(gruppe, mia).kennung)

        val ja = Inhalt.Einladungsantwort(Nachrichtenkennung.neu(), 2, karte.kennung, true)
        schicken(v, j, ja)
        assertTrue(mia in j.b.verlauf.gruppe(gruppe)!!.mitglieder)
        schicken(v, pc, ja)
        val fassung = j.b.verlauf.gruppe(gruppe)!!.fassung
        assertEquals(fassung, pc.b.verlauf.gruppe(gruppe)!!.fassung)
        // Der Stand des anderen Geräts kommt noch an und ändert nichts mehr.
        val vorher = hinweise(pc, gruppe)
        schicken(j, pc, letzter<Inhalt.Gruppenstand>(j, mia))
        assertEquals(vorher, hinweise(pc, gruppe))
        for (h in listOf(j, pc)) {
            assertEquals(Kontaktstufe.JA, h.b.verlauf.nachricht(mia, karte.kennung)!!.kontakt!!.stufe)
            assertEquals(1, hinweise(h, gruppe).count { it.endsWith("ist der Einladung gefolgt.") })
        }
    }

    /** Die Antwort kann vor der Kopie der Einladung ankommen (der PC verlor dazwischen das Netz): Sie zählt trotzdem. */
    @Test
    fun antwortVorDerKopieZaehlt() {
        for (ja in listOf(true, false)) {
            val (j, v, _) = bekannt()
            val gruppe = j.b.gruppeAnlegen("Familie", listOf(anna))
            val pc = pc(j)
            val kennung = Nachrichtenkennung.neu()
            schicken(v, j, Inhalt.Einladungsantwort(Nachrichtenkennung.neu(), 2, kennung, ja))
            assertFalse(mia in j.b.verlauf.gruppe(gruppe)!!.mitglieder)
            schicken(pc, j, Inhalt.Gruppeneinladung(kennung, jetzt, gruppe, "Familie", listOf("Anna"), mia))
            assertEquals(if (ja) Kontaktstufe.JA else Kontaktstufe.NEIN, j.b.verlauf.nachricht(mia, kennung)!!.kontakt!!.stufe)
            assertEquals(ja, mia in j.b.verlauf.gruppe(gruppe)!!.mitglieder)
        }
    }

    /** Wer die Gruppe angelegt hat, ging und wiederkam, ist wieder Verwalter. Sonst scheiterte danach jede Änderung und jedes Ja. */
    @Test
    fun zurueckgekehrterErstellerSperrtNichts() {
        val (j, v, a) = bekannt()
        val t = handy(tom)
        schicken(t, j, Inhalt.Text(Nachrichtenkennung.neu(), 1, "Hallo"))
        val gruppe = a.b.gruppeAnlegen("Familie", listOf(alex))
        a.b.gruppeAendern(gruppe, verwalter = listOf(anna, alex))
        ausgang(a, alex).filterIsInstance<Inhalt.Gruppenstand>().forEach { schicken(a, j, it) }
        j.b.gruppeAendern(gruppe, mitglieder = listOf(anna, tom))
        schicken(a, j, Inhalt.Austritt(Nachrichtenkennung.neu(), 2, gruppe))
        assertFalse(anna in j.b.verlauf.gruppe(gruppe)!!.mitglieder)

        val zurueck = j.b.gruppeEinladen(gruppe, anna)
        schicken(a, j, Inhalt.Einladungsantwort(Nachrichtenkennung.neu(), 3, zurueck.kennung, true))
        assertTrue(anna in j.b.verlauf.gruppe(gruppe)!!.verwalter)
        val karte = j.b.gruppeEinladen(gruppe, mia)
        schicken(v, j, Inhalt.Einladungsantwort(Nachrichtenkennung.neu(), 4, karte.kennung, true))
        assertTrue(mia in j.b.verlauf.gruppe(gruppe)!!.mitglieder)
        j.b.gruppeAendern(gruppe, name = "Alle")
        // Abwählen darf den Ersteller weiterhin niemand.
        assertFailsWith<IllegalArgumentException> { j.b.gruppeAendern(gruppe, verwalter = listOf(alex)) }
    }

    /** Ein frisch gekoppelter PC kennt den eigenen Namen noch nicht: Im Stand der Gruppe bleibt der bisherige stehen. */
    @Test
    fun pcOhneNamenLoeschtDenEigenenNamenNicht() {
        val (j, v, _) = bekannt()
        val gruppe = j.b.gruppeAnlegen("Familie", listOf(anna))
        val s = letzter<Inhalt.Gruppenstand>(j, anna)
        val mitNamen = s.mitglieder.map { if (it.konto == alex) Gruppenmitglied(it.konto, "Alex", it.identitaet, it.profil) else it }
        val pc = pc(j)
        schicken(v, pc, Inhalt.Text(Nachrichtenkennung.neu(), 1, "Hallo"))
        schicken(j, pc, Inhalt.Gruppenstand(s.kennung, s.zeit, gruppe, s.fassung, s.name, s.ersteller, mitNamen, s.verwalter))
        assertFalse(pc.b.kontaktcodeBereit())
        pc.b.gruppeAendern(gruppe, name = "Alle")
        assertEquals("Alex", letzter<Inhalt.Gruppenstand>(pc, anna).mitglieder.single { it.konto == alex }.name)
    }

    @Test
    fun offeneEinladungWirdNichtDoppeltVerschickt() {
        val (j, _, _) = bekannt()
        val gruppe = j.b.gruppeAnlegen("Familie", listOf(anna))
        val erste = j.b.gruppeEinladen(gruppe, mia)
        val zweite = j.b.gruppeEinladen(gruppe, mia)
        assertEquals(erste.kennung, zweite.kennung)
        assertEquals(1, ausgang(j, mia).count { it is Inhalt.Gruppeneinladung })
    }

    @Test
    fun nurVerwalterLadenEin() {
        val (j, v, a) = bekannt()
        val gruppe = j.b.gruppeAnlegen("Familie", listOf(anna))
        assertFailsWith<IllegalArgumentException> { j.b.gruppeEinladen(gruppe, anna) }
        assertFailsWith<IllegalArgumentException> { j.b.gruppeEinladen(gruppe, alex) }
        assertFailsWith<IllegalArgumentException> { j.b.gruppeEinladen(gruppe, tom) }
        // Anna ist kein Verwalter.
        schicken(j, a, letzter<Inhalt.Gruppenstand>(j, anna))
        assertFailsWith<IllegalArgumentException> { a.b.gruppeEinladen(gruppe, mia) }
    }

    @Test
    fun inGruppenUngueltig() {
        val kopf = Schreiber().byte(2).byte(18).roh(ByteArray(Nachrichtenkennung.LAENGE)).lang(1).byte(1)
            .text("00000000-0000-4000-8000-000000000001").text("x").text("00000000-0000-4000-8000-000000000001").zahl(0).fertig()
        assertFailsWith<Protokollfehler> { Inhalt.lesen(kopf) }
    }
}
