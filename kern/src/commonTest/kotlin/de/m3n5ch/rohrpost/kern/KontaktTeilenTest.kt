package de.m3n5ch.rohrpost.kern

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Paket „Kontakt teilen“ (Wahl des Eigentümers vom 13.12.2026, Variante A): Alex fragt Mia, ob er sie an Anna
 * weitergeben darf. Erst nach ihrem Ja geht ihr eigener Kontaktcode als Karte an Anna, die sie mit einem Tipp hinzufügt.
 * Synthetische Konten, kein Netz (Senden bleibt im Ausgang, der Test reicht die Inhalte selbst weiter).
 */
class KontaktTeilenTest {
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
        // Server, der nie antwortet (Port 1): Senden bleibt im Ausgang.
        val geraet = Geraet.einrichten(ablage, Geraeteadresse(konto, 1), mapOf("netz/server" to "http://127.0.0.1:1".encodeToByteArray(), "netz/zugang" to ByteArray(32)))
        server.registrieren(geraet.adresse, geraet.prekeysPflegen()!!)
        val b = Brieftraeger.oeffnen(ablage, uhr = { jetzt })!!
        offen += b
        return Handy(ablage, geraet, b)
    }

    private var naechste = 1L

    /** Schickt [inhalt] von [von] an [an], wie der Server ihn liefern würde. */
    private fun schicken(von: Handy, an: Handy, inhalt: Inhalt) {
        val u = von.geraet.verschluesseln(listOf(an.geraet.adresse), inhalt, { server.buendel(it) }).single()
        an.b.verarbeiten(NetzNachricht(naechste++, von.geraet.adresse.konto, von.geraet.adresse.geraet, u.art.zahl, u.daten, 0))
    }

    /** Was im Ausgang an [konto] liegt (Format eines Auftrags: 1, Konto, Kopie, Inhalt). */
    private fun ausgang(h: Handy, konto: String): List<Inhalt> =
        h.ablage.schluessel("ausgang/").mapNotNull { s ->
            val l = Leser(h.ablage.lesen(s)!!)
            if (l.byte() != 1 || l.text(36) != konto) return@mapNotNull null
            l.byte()
            Inhalt.lesen(l.folge(Int.MAX_VALUE))
        }

    private inline fun <reified T : Inhalt> letzter(h: Handy, konto: String): T = ausgang(h, konto).filterIsInstance<T>().last()

    /** Alex kennt Mia und Anna (und Tom), Mia kennt Alex. */
    private fun bekannt(): List<Handy> {
        val j = handy(alex)
        val v = handy(mia)
        val a = handy(anna)
        schicken(v, j, Inhalt.Text(Nachrichtenkennung.neu(), 1, "Hallo"))
        schicken(a, j, Inhalt.Text(Nachrichtenkennung.neu(), 1, "Hallo"))
        schicken(j, v, Inhalt.Text(Nachrichtenkennung.neu(), 1, "Hallo"))
        schicken(j, a, Inhalt.Text(Nachrichtenkennung.neu(), 1, "Hallo"))
        return listOf(j, v, a)
    }

    @Test
    fun miaSagtJaUndAnnaFuegtSieHinzu() {
        val (j, v, a) = bekannt()
        assertEquals(setOf(mia, anna), j.b.teilbareKontakte().toSet())

        val karte = j.b.kontaktTeilen(anna, mia)
        assertEquals(Nachrichtenart.KONTAKTKARTE, karte.art)
        assertEquals(Kontaktstufe.OFFEN, karte.kontakt!!.stufe)
        assertEquals(mia, karte.kontakt.wen)
        // Anna bekommt noch nichts, nur Mia die Frage.
        assertTrue(ausgang(j, anna).none { it is Inhalt.Kontaktkarte })
        val frage = letzter<Inhalt.Kontaktfrage>(j, mia)
        assertEquals(karte.kennung, frage.kennung)

        schicken(j, v, frage)
        val beiMia = v.b.verlauf.nachricht(alex, frage.kennung)!!
        assertEquals(Nachrichtenart.KONTAKTFRAGE, beiMia.art)
        assertEquals(Richtung.EIN, beiMia.richtung)
        assertTrue(v.b.kannKontaktAntworten(beiMia))

        val beantwortet = v.b.kontaktAntworten(alex, frage.kennung, ja = true)
        assertEquals(Kontaktstufe.JA, beantwortet.kontakt!!.stufe)
        assertFalse(v.b.kannKontaktAntworten(beantwortet))
        assertFailsWith<IllegalArgumentException> { v.b.kontaktAntworten(alex, frage.kennung, ja = false) }
        val freigabe = letzter<Inhalt.Kontaktfreigabe>(v, alex)
        assertEquals(mia, freigabe.code!!.konto)

        schicken(v, j, freigabe)
        val nachher = j.b.verlauf.nachricht(anna, karte.kennung)!!
        assertEquals(Kontaktstufe.JA, nachher.kontakt!!.stufe)
        val zuAnna = letzter<Inhalt.Kontaktkarte>(j, anna)
        assertEquals(karte.kennung, zuAnna.kennung)
        assertEquals(mia, zuAnna.code.konto)
        // Dieselbe Antwort noch einmal schickt keine zweite Karte.
        schicken(v, j, freigabe)
        assertEquals(1, ausgang(j, anna).count { it is Inhalt.Kontaktkarte })

        schicken(j, a, zuAnna)
        val beiAnna = a.b.verlauf.nachricht(alex, karte.kennung)!!
        assertEquals(Nachrichtenart.KONTAKTKARTE, beiAnna.art)
        assertEquals(Richtung.EIN, beiAnna.richtung)
        assertFalse(a.b.verlauf.gibtEs(mia))
        assertEquals(mia, a.b.kontaktkarteHinzufuegen(alex, karte.kennung))
        assertTrue(a.b.verlauf.gibtEs(mia))
        assertTrue(ausgang(a, mia).any { it is Inhalt.Vorstellung })
    }

    @Test
    fun neinUndFremdeAntwortenGebenNichtsWeiter() {
        val (j, v, _) = bekannt()
        val t = handy(tom)
        schicken(t, j, Inhalt.Text(Nachrichtenkennung.neu(), 1, "Hallo"))
        val karte = j.b.kontaktTeilen(anna, mia)
        // Tom antwortet an Mias Stelle, auch mit seinem eigenen Code: zählt nicht.
        val tomsCode = t.b.kontaktcode()
        schicken(t, j, Inhalt.Kontaktfreigabe(Nachrichtenkennung.neu(), 2, karte.kennung, tomsCode))
        assertEquals(Kontaktstufe.OFFEN, j.b.verlauf.nachricht(anna, karte.kennung)!!.kontakt!!.stufe)
        // Mia schickt Toms Code statt ihres eigenen: zählt auch nicht.
        schicken(v, j, Inhalt.Kontaktfreigabe(Nachrichtenkennung.neu(), 2, karte.kennung, tomsCode))
        assertEquals(Kontaktstufe.OFFEN, j.b.verlauf.nachricht(anna, karte.kennung)!!.kontakt!!.stufe)
        // Mia sagt Nein.
        schicken(v, j, Inhalt.Kontaktfreigabe(Nachrichtenkennung.neu(), 3, karte.kennung, null))
        assertEquals(Kontaktstufe.NEIN, j.b.verlauf.nachricht(anna, karte.kennung)!!.kontakt!!.stufe)
        assertTrue(ausgang(j, anna).none { it is Inhalt.Kontaktkarte })
        // Ein spätes Ja ändert daran nichts.
        schicken(v, j, Inhalt.Kontaktfreigabe(Nachrichtenkennung.neu(), 4, karte.kennung, v.b.kontaktcode()))
        assertEquals(Kontaktstufe.NEIN, j.b.verlauf.nachricht(anna, karte.kennung)!!.kontakt!!.stufe)
        assertTrue(ausgang(j, anna).none { it is Inhalt.Kontaktkarte })
    }

    @Test
    fun fragenVerfallenNachEinerWoche() {
        val (j, v, _) = bekannt()
        val karte = j.b.kontaktTeilen(anna, mia)
        schicken(j, v, letzter<Inhalt.Kontaktfrage>(j, mia))
        jetzt += Brieftraeger.KONTAKTFRAGE_MS + 1
        val beiMia = v.b.verlauf.nachricht(alex, karte.kennung)!!
        assertTrue(beiMia.kontakt!!.abgelaufen(jetzt))
        assertFalse(v.b.kannKontaktAntworten(beiMia))
        assertTrue(j.b.verlauf.nachricht(anna, karte.kennung)!!.kontakt!!.abgelaufen(jetzt))
        // Ein Ja, das (über einen Tag Kulanz hinaus) zu spät kommt, gibt nichts mehr weiter.
        jetzt += 2L * 24 * 60 * 60 * 1000
        schicken(v, j, Inhalt.Kontaktfreigabe(Nachrichtenkennung.neu(), jetzt, karte.kennung, v.b.kontaktcode()))
        assertTrue(ausgang(j, anna).none { it is Inhalt.Kontaktkarte })
    }

    @Test
    fun nurKontakteZuZweit() {
        val (j, _, _) = bekannt()
        assertFailsWith<IllegalArgumentException> { j.b.kontaktTeilen(anna, anna) }
        assertFailsWith<IllegalArgumentException> { j.b.kontaktTeilen(anna, alex) }
        assertFailsWith<IllegalArgumentException> { j.b.kontaktTeilen(anna, tom) }
        val gruppe = j.b.gruppeAnlegen("Familie", listOf(mia, anna))
        assertFailsWith<IllegalArgumentException> { j.b.kontaktTeilen(gruppe, mia) }
        assertFalse(gruppe in j.b.teilbareKontakte())
    }

    @Test
    fun antwortVomEigenenZweitgeraet() {
        val (j, v, _) = bekannt()
        val karte = j.b.kontaktTeilen(anna, mia)
        val frage = letzter<Inhalt.Kontaktfrage>(j, mia)
        schicken(j, v, frage)
        // Mias zweites Handy (Gerät 2) hat schon geantwortet: die Kopie kommt mit dem Gespräch.
        // Gekoppelt wie ein echtes Zweitgerät, mit demselben Identitätsschlüssel.
        val anfrage = Kopplungsanfrage.neu()
        val zweit = Geraet.gekoppelt(SpeicherAblage(), anfrage.annehmen(v.geraet.kopplungBeantworten(anfrage.qrInhalt())), 2)
        server.registrieren(zweit.adresse, zweit.prekeysPflegen()!!)
        val kopie = Inhalt.Kontaktfreigabe(Nachrichtenkennung.neu(), 2, karte.kennung, null, kopieFuer = alex)
        val u = zweit.verschluesseln(listOf(v.geraet.adresse), kopie, { server.buendel(it) }).single()
        v.b.verarbeiten(NetzNachricht(naechste++, mia, 2, u.art.zahl, u.daten, 0))
        assertEquals(Kontaktstufe.NEIN, v.b.verlauf.nachricht(alex, karte.kennung)!!.kontakt!!.stufe)
    }

    /** Ein weiteres Gerät von [h] mit der Nummer [nummer], wie nach dem Koppeln, [marke] fehlt bei den ersten PCs. */
    private fun pc(h: Handy, nummer: Int, marke: Boolean = true): Handy {
        val anfrage = Kopplungsanfrage.neu()
        val ablage = SpeicherAblage()
        val dazu = mapOf(
            "netz/server" to "http://127.0.0.1:1".encodeToByteArray(), "netz/zugang" to ByteArray(32),
            "eigen/name" to Schreiber().text("RECHNER-$nummer").fertig(), Brieftraeger.PROFIL_EIGEN to ByteArray(32) { 9 },
            Brieftraeger.PC_GERAET to if (marke) byteArrayOf(1) else null,
        )
        val geraet = Geraet.gekoppelt(ablage, anfrage.annehmen(h.geraet.kopplungBeantworten(anfrage.qrInhalt())), nummer, dazu)
        server.registrieren(geraet.adresse, geraet.prekeysPflegen()!!)
        return Handy(ablage, geraet, Brieftraeger.oeffnen(ablage, uhr = { jetzt })!!.also { offen += it })
    }

    /** Paket „Personen am PC“: Name und Profilschlüssel nimmt nur ein PC an, und nur vom eigenen Handy. */
    @Test
    fun kontonameNurAmPcUndNurVomEigenenHandy() {
        val (j, v, _) = bekannt()
        val profil = ByteArray(32) { 7 }
        fun name(text: String) = Inhalt.Kontoname(Nachrichtenkennung.neu(), 1, text, profil)
        for (pc in listOf(pc(j, 2), pc(j, 3, marke = false))) {
            schicken(v, pc, Inhalt.Text(Nachrichtenkennung.neu(), 1, "Hallo"))
            // Nicht von anderen und nicht von einem zweiten PC. Bis dahin geht nichts mit dem Rechnernamen hinaus.
            schicken(v, pc, name("Falsch"))
            schicken(pc(j, pc.geraet.adresse.geraet + 10), pc, name("RECHNER"))
            assertNull(pc.b.kontoname)
            assertFalse(pc.b.kontaktcodeBereit())
            val frage = Inhalt.Kontaktfrage(Nachrichtenkennung.neu(), jetzt, "Tom")
            schicken(v, pc, frage)
            assertFailsWith<IllegalStateException> { pc.b.kontaktAntworten(mia, frage.kennung, true) }
            assertEquals(Kontaktstufe.OFFEN, pc.b.verlauf.nachricht(mia, frage.kennung)!!.kontakt!!.stufe)
            val toms = Kontaktcode(pc.b.server, tom, "Tom", handy(tom).geraet.eigeneIdentitaet(), ByteArray(32))
            assertFailsWith<IllegalStateException> { pc.b.kontaktHinzufuegen(toms) }
            assertFalse(pc.b.verlauf.gibtEs(tom))
            // Eine Vorstellung beantwortet dann nur das Handy, und eine Gruppe nennt den eigenen Namen nicht.
            schicken(v, pc, Inhalt.Vorstellung(Nachrichtenkennung.neu(), 1, "Mia", null, ByteArray(32)))
            assertTrue(ausgang(pc, mia).none { it is Inhalt.Vorstellung })
            pc.b.gruppeAnlegen("Familie", listOf(mia))
            val ich = letzter<Inhalt.Gruppenstand>(pc, mia).mitglieder.single { it.konto == alex }
            assertEquals("", ich.name)
            assertNull(ich.profil)
            // Vom eigenen Handy schon, dann trägt der Code Namen und Schlüssel.
            schicken(j, pc, name("Alex"))
            assertEquals("Alex", pc.b.kontoname)
            assertEquals("Alex", pc.b.kontaktcode().name)
            assertContentEquals(profil, pc.b.kontaktcode().profil)
            pc.b.kontaktAntworten(mia, frage.kennung, true)
            assertEquals("Alex", letzter<Inhalt.Kontaktfreigabe>(pc, mia).code!!.name)
            pc.b.kontaktHinzufuegen(toms)
            assertEquals("Alex", letzter<Inhalt.Vorstellung>(pc, tom).name)
        }
        // Ein Handy übergeht ihn. Bittet ein PC darum, gilt die Meldung des Tages als offen, bei anderen nicht.
        schicken(pc(j, 4), j, name("Falsch"))
        assertNull(j.ablage.lesen(Brieftraeger.KONTONAME))
        j.ablage.schreiben(Brieftraeger.KONTONAME_GEMELDET, Schreiber().lang(jetzt).fertig())
        schicken(v, j, Inhalt.KontonameAnfordern(Nachrichtenkennung.neu(), 1))
        assertFalse(j.ablage.lesen(Brieftraeger.KONTONAME_GEMELDET) == null)
        schicken(pc(j, 5), j, Inhalt.KontonameAnfordern(Nachrichtenkennung.neu(), 1))
        assertNull(j.ablage.lesen(Brieftraeger.KONTONAME_GEMELDET))
    }

    /** Der PC fragt und ist danach aus: Das Handy nimmt die Antwort an und schickt die Karte. Sind beide an, zeigt sie sich nur einmal. */
    @Test
    fun jedesEigeneGeraetNimmtDieAntwortAn() {
        for (ja in listOf(true, false)) {
            val (j, v, a) = bekannt()
            val pc = pc(j, 2)
            for (h in listOf(v, a)) schicken(h, pc, Inhalt.Text(Nachrichtenkennung.neu(), 1, "Hallo"))
            val karte = pc.b.kontaktTeilen(anna, mia)
            // Die eigenen Geräte erfahren es erst, wenn die Frage hinausging (geprüft im Server-Test).
            assertTrue(ausgang(pc, alex).none { it is Inhalt.Kontaktweitergabe })
            val w = Inhalt.Kontaktweitergabe(karte.kennung, karte.zeit, anna, mia, "Mia")
            schicken(pc, j, w)
            schicken(pc, j, w)
            val amHandy = j.b.verlauf.nachricht(anna, karte.kennung)!!
            assertEquals(Richtung.AUS, amHandy.richtung)
            assertEquals(Nachrichtenart.KONTAKTKARTE, amHandy.art)
            assertEquals(Kontaktstufe.OFFEN, amHandy.kontakt!!.stufe)
            assertEquals(karte.kontakt!!.bis, amHandy.kontakt.bis)
            assertEquals(1, j.b.verlauf.nachrichten(anna).count { it.art == Nachrichtenart.KONTAKTKARTE })

            val antwort = Inhalt.Kontaktfreigabe(Nachrichtenkennung.neu(), 2, karte.kennung, if (ja) v.b.kontaktcode() else null)
            schicken(v, j, antwort)
            assertEquals(if (ja) Kontaktstufe.JA else Kontaktstufe.NEIN, j.b.verlauf.nachricht(anna, karte.kennung)!!.kontakt!!.stufe)
            assertEquals(if (ja) 1 else 0, ausgang(j, anna).count { it is Inhalt.Kontaktkarte })
            // Der PC ist wieder da und bekommt dieselbe Antwort.
            schicken(v, pc, antwort)
            assertEquals(if (ja) Kontaktstufe.JA else Kontaktstufe.NEIN, pc.b.verlauf.nachricht(anna, karte.kennung)!!.kontakt!!.stufe)
            if (!ja) continue
            schicken(j, a, letzter<Inhalt.Kontaktkarte>(j, anna))
            schicken(pc, a, letzter<Inhalt.Kontaktkarte>(pc, anna))
            assertEquals(1, a.b.verlauf.nachrichten(alex).count { it.art == Nachrichtenart.KONTAKTKARTE })
        }
    }

    @Test
    fun antwortVorDerWeitergabeZaehlt() {
        val (j, v, _) = bekannt()
        val pc = pc(j, 2)
        val kennung = Nachrichtenkennung.neu()
        schicken(v, j, Inhalt.Kontaktfreigabe(Nachrichtenkennung.neu(), 2, kennung, v.b.kontaktcode()))
        assertNull(j.b.verlauf.nachricht(anna, kennung))
        schicken(pc, j, Inhalt.Kontaktweitergabe(kennung, jetzt, anna, mia, "Mia"))
        assertEquals(Kontaktstufe.JA, j.b.verlauf.nachricht(anna, kennung)!!.kontakt!!.stufe)
        assertEquals(1, ausgang(j, anna).count { it is Inhalt.Kontaktkarte })
        assertTrue(j.ablage.schluessel("freifrueh/").isEmpty())
        // Eine zweite Antwort zur erledigten Frage bleibt nicht liegen.
        schicken(v, j, Inhalt.Kontaktfreigabe(Nachrichtenkennung.neu(), 3, kennung, null))
        assertTrue(j.ablage.schluessel("freifrueh/").isEmpty())
    }

    /** Die Karte vom anderen eigenen Gerät erledigt die offene hier, und nur eigene Geräte dürfen eine Weitergabe ansagen. */
    @Test
    fun karteVomAnderenGeraetErledigtDieFrage() {
        val (j, v, _) = bekannt()
        val pc = pc(j, 2)
        val kennung = Nachrichtenkennung.neu()
        schicken(v, j, Inhalt.Kontaktweitergabe(kennung, jetzt, anna, mia, "Mia"))
        assertNull(j.b.verlauf.nachricht(anna, kennung))
        schicken(pc, j, Inhalt.Kontaktweitergabe(kennung, jetzt, anna, mia, "Mia"))
        schicken(pc, j, Inhalt.Kontaktkarte(kennung, 2, v.b.kontaktcode(), anna))
        val n = j.b.verlauf.nachricht(anna, kennung)!!
        assertEquals(Kontaktstufe.JA, n.kontakt!!.stufe)
        assertEquals(Zustand.GESENDET, n.zustand)
        schicken(v, j, Inhalt.Kontaktfreigabe(Nachrichtenkennung.neu(), 2, kennung, v.b.kontaktcode()))
        assertTrue(ausgang(j, anna).none { it is Inhalt.Kontaktkarte })
    }

    @Test
    fun antwortVomZweitgeraetVorDerFrage() {
        val (j, v, _) = bekannt()
        val karte = j.b.kontaktTeilen(anna, mia)
        val frage = letzter<Inhalt.Kontaktfrage>(j, mia)
        // Gekoppelt wie ein echtes Zweitgerät, mit demselben Identitätsschlüssel.
        val anfrage = Kopplungsanfrage.neu()
        val zweit = Geraet.gekoppelt(SpeicherAblage(), anfrage.annehmen(v.geraet.kopplungBeantworten(anfrage.qrInhalt())), 2)
        server.registrieren(zweit.adresse, zweit.prekeysPflegen()!!)
        val kopie = Inhalt.Kontaktfreigabe(Nachrichtenkennung.neu(), 2, karte.kennung, null, kopieFuer = alex)
        val u = zweit.verschluesseln(listOf(v.geraet.adresse), kopie, { server.buendel(it) }).single()
        v.b.verarbeiten(NetzNachricht(naechste++, mia, 2, u.art.zahl, u.daten, 0))
        // Die Frage kommt danach: Sie zeigt gleich das Nein vom anderen Gerät, ohne Knöpfe.
        schicken(j, v, frage)
        val n = v.b.verlauf.nachricht(alex, karte.kennung)!!
        assertEquals(Kontaktstufe.NEIN, n.kontakt!!.stufe)
        assertFalse(v.b.kannKontaktAntworten(n))
    }

    // --- Format (eigenes, mit Testvektoren, AGENTS.md) ----------------------------------------------------------

    private val kennung = Nachrichtenkennung(hex("000102030405060708090a0b0c0d0e0f"))
    private val code = Kontaktcode("https://rohrpost.example", mia, "Mia", ByteArray(33) { 5 }, ByteArray(32) { 9 })

    private companion object {
        const val KARTE_CODE = "000000c5726f6872706f73743a417741414142686f64485277637a6f764c334a7661484a7762334e304c6d563459573177624755414141416b4e575977597a64684d3255744d6d49785a433030597a686c4c546c684e6d59744d4445794d7a51314e6a63344f5746694141414141303170595155464251554642515546425155464251554642515546425155464251554642515546425155464251554642516b4a43516b4a43516b4a43516b4a43516b4a43516b4a43516b4a43516b4a43516b4a43516b4a43516b4a"
    }

    @Test
    fun frageAlsTestvektor() {
        val erwartet = hex("01 10 000102030405060708090a0b0c0d0e0f 0000000000000064 00 00000004 416e6e61")
        assertContentEquals(erwartet, Inhalt.Kontaktfrage(kennung, 100, "Anna").zuBytes())
        val f = assertIs<Inhalt.Kontaktfrage>(Inhalt.lesen(erwartet))
        assertEquals("Anna", f.an)
        assertEquals(100, f.zeit)
    }

    @Test
    fun karteUndFreigabeAlsTestvektor() {
        // Der Kontaktcode als Text (Format „rohrpost:“ wie beim QR-Code), eingefroren.
        val textHex = KARTE_CODE
        val karte = hex("01 11 000102030405060708090a0b0c0d0e0f 0000000000000064 00 $textHex")
        assertContentEquals(karte, Inhalt.Kontaktkarte(kennung, 100, code).zuBytes())
        assertEquals(mia, assertIs<Inhalt.Kontaktkarte>(Inhalt.lesen(karte)).code.konto)

        val ja = hex("01 41 000102030405060708090a0b0c0d0e0f 0000000000000064 00 0f0e0d0c0b0a09080706050403020100 01 $textHex")
        val ziel = Nachrichtenkennung(hex("0f0e0d0c0b0a09080706050403020100"))
        assertContentEquals(ja, Inhalt.Kontaktfreigabe(kennung, 100, ziel, code).zuBytes())
        val gelesen = assertIs<Inhalt.Kontaktfreigabe>(Inhalt.lesen(ja))
        assertEquals(ziel, gelesen.ziel)
        assertTrue(gelesen.ja)
        assertContentEquals(code.identitaet, gelesen.code!!.identitaet)

        val nein = hex("01 41 000102030405060708090a0b0c0d0e0f 0000000000000064 00 0f0e0d0c0b0a09080706050403020100 00")
        assertContentEquals(nein, Inhalt.Kontaktfreigabe(kennung, 100, ziel, null).zuBytes())
        assertNull(assertIs<Inhalt.Kontaktfreigabe>(Inhalt.lesen(nein)).code)
    }

    @Test
    fun kaputteKartenUndGruppenWerdenAbgelehnt() {
        // Kein gültiger Code, falsche Kennzeichnung bei Ja/Nein, in einer Gruppe: ungültig.
        erwarteFehler(Fehlerart.UNGUELTIG) { Inhalt.lesen(hex("01 11 000102030405060708090a0b0c0d0e0f 0000000000000064 00 00000003 616263")) }
        erwarteFehler(Fehlerart.UNGUELTIG) { Inhalt.lesen(hex("01 41 000102030405060708090a0b0c0d0e0f 0000000000000064 00 0f0e0d0c0b0a09080706050403020100 02")) }
        val inGruppe = hex("02 10 000102030405060708090a0b0c0d0e0f 0000000000000064 00") +
            Schreiber().text("11111111-2222-4333-8444-555555555555").text("Anna").fertig()
        erwarteFehler(Fehlerart.UNGUELTIG) { Inhalt.lesen(inGruppe) }
    }
}
