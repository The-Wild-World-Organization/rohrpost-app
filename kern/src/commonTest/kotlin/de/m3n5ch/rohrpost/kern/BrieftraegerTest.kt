package de.m3n5ch.rohrpost.kern

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Empfangen im Briefträger ohne Server: Nachrichten kommen direkt herein, wie sie der Server liefern würde.
 * Ende-zu-Ende über das Netz prüft `BrieftraegerTest` im Server.
 */
class BrieftraegerTest {
    private val alex = "0b6f3c1e-7d2a-4f5b-8c9d-0123456789ab"
    private val mia = "5f0c7a3e-2b1d-4c8e-9a6f-0123456789ab"
    private val lina = "7a1b2c3d-4e5f-4a6b-8c7d-0123456789ab"
    private val server = Testserver()
    private val offen = mutableListOf<Brieftraeger>()

    @AfterTest
    fun aufraeumen() = offen.forEach { it.beenden() }

    private fun handy(konto: String): Pair<Geraet, Brieftraeger> {
        val ablage = SpeicherAblage()
        // Server, der nie antwortet (Port 1): Senden bleibt im Ausgang, darum geht es hier nicht.
        val geraet = Geraet.einrichten(ablage, Geraeteadresse(konto, 1), mapOf("netz/server" to "http://127.0.0.1:1".encodeToByteArray(), "netz/zugang" to ByteArray(32)))
        server.registrieren(geraet.adresse, geraet.prekeysPflegen()!!)
        val b = Brieftraeger.oeffnen(ablage)!!
        offen += b
        return geraet to b
    }

    private var naechste = 1L

    private fun nachricht(von: Geraet, an: Geraeteadresse, inhalt: Inhalt): NetzNachricht {
        val u = von.verschluesseln(listOf(an), inhalt, { server.buendel(it) }).single()
        return NetzNachricht(naechste++, von.adresse.konto, von.adresse.geraet, u.art.zahl, u.daten, 0)
    }

    @Test
    fun unlesbaresErscheintEinmalUndHaeltNichtsAuf() {
        val (_, miaB) = handy(mia)
        val kaputt = NetzNachricht(41, alex, 1, Umschlagart.FOLGENACHRICHT.zahl, ByteArray(80) { 7 }, 0)
        miaB.verarbeiten(kaputt)
        miaB.verarbeiten(kaputt)
        val n = miaB.verlauf.nachrichten(alex).single()
        assertEquals(Nachrichtenart.UNLESBAR, n.art)
        assertNull(n.text)
        assertEquals("Nachricht(EIN, UNLESBAR, NEU)", n.toString())
    }

    @Test
    fun anrufVermerkeStehenImVerlaufUndGehenNieHinaus() {
        val (alexG, _) = handy(alex)
        val miaAblage = SpeicherAblage()
        val miaG = Geraet.einrichten(miaAblage, Geraeteadresse(mia, 1), mapOf("netz/server" to "http://127.0.0.1:1".encodeToByteArray(), "netz/zugang" to ByteArray(32)))
        server.registrieren(miaG.adresse, miaG.prekeysPflegen()!!)
        val miaB = Brieftraeger.oeffnen(miaAblage)!!.also { offen += it }
        fun ausgang() = miaAblage.schluessel("ausgang/").size
        // Ohne Gespräch gibt es keinen Vermerk (Anrufe nur mit Kontakten).
        assertFailsWith<IllegalArgumentException> { miaB.anrufVermerken(alex, eingehend = true, ausgang = Anrufausgang.VERPASST) }
        miaB.verarbeiten(nachricht(alexG, miaG.adresse, Inhalt.Text(Nachrichtenkennung.neu(), 5, "Hallo")))
        miaB.gelesen(alex)
        val ausgangVorher = ausgang()
        val verpasst = miaB.anrufVermerken(alex, eingehend = true, ausgang = Anrufausgang.VERPASST, zeit = 100)
        val gesprochen = miaB.anrufVermerken(alex, eingehend = false, ausgang = Anrufausgang.GESPROCHEN, dauerMs = 83_000, zeit = 200)
        assertFailsWith<IllegalArgumentException> { miaB.anrufVermerken(alex, eingehend = false, ausgang = Anrufausgang.BESETZT, dauerMs = 5) }
        val liste = miaB.verlauf.nachrichten(alex)
        assertEquals(3, liste.size)
        val ein = miaB.verlauf.nachricht(alex, verpasst.kennung)!!
        assertEquals(Nachrichtenart.ANRUF, ein.art)
        assertEquals(Richtung.EIN, ein.richtung)
        assertEquals(Zustand.NEU, ein.zustand)
        assertEquals(Anrufausgang.VERPASST, ein.anruf!!.ausgang)
        assertEquals(100, ein.zeit)
        val aus = miaB.verlauf.nachricht(alex, gesprochen.kennung)!!
        assertEquals(Anrufausgang.GESPROCHEN, aus.anruf!!.ausgang)
        assertEquals(83_000, aus.anruf.dauerMs)
        assertEquals("Anrufvermerk(GESPROCHEN)", aus.anruf.toString())
        // Der verpasste Anruf zählt als ungelesen, „gelesen“ bestätigt ihn aber nicht beim anderen.
        assertEquals(1, miaB.verlauf.gespraech(alex).ungelesen)
        miaB.gelesen(alex)
        assertEquals(0, miaB.verlauf.gespraech(alex).ungelesen)
        assertEquals(Zustand.GELESEN, miaB.verlauf.nachricht(alex, verpasst.kennung)!!.zustand)
        assertEquals(ausgangVorher, ausgang())
    }

    @Test
    fun bestaetigungGiltNurImEigenenGespraech() {
        val (alexG, _) = handy(alex)
        val (linaG, _) = handy(lina)
        val (miaG, miaB) = handy(mia)
        // Mia schreibt Lina. Alex kennt die Kennung (etwa weil Lina sie ihm zeigt) und behauptet „gelesen“.
        val an = miaB.schreiben(lina, "Nur für Lina")
        miaB.verarbeiten(nachricht(alexG, miaG.adresse, Inhalt.Bestaetigung(Nachrichtenkennung.neu(), 1, Bestaetigungsart.GELESEN, listOf(an.kennung))))
        assertEquals(Zustand.WARTET, miaB.verlauf.nachricht(lina, an.kennung)!!.zustand)
        // Lina selbst darf, und gelesen bleibt gelesen, auch wenn „angekommen“ später kommt
        miaB.verarbeiten(nachricht(linaG, miaG.adresse, Inhalt.Bestaetigung(Nachrichtenkennung.neu(), 2, Bestaetigungsart.GELESEN, listOf(an.kennung))))
        miaB.verarbeiten(nachricht(linaG, miaG.adresse, Inhalt.Bestaetigung(Nachrichtenkennung.neu(), 3, Bestaetigungsart.ANGEKOMMEN, listOf(an.kennung))))
        assertEquals(Zustand.GELESEN, miaB.verlauf.nachricht(lina, an.kennung)!!.zustand)
    }

    @Test
    fun angehoertGibtEsNurFuerSprachnachrichten() {
        val (alexG, _) = handy(alex)
        val (linaG, _) = handy(lina)
        val (miaG, miaB) = handy(mia)
        val sprache = miaB.anhangSenden(lina, ByteArray(10).inputStream(), 10, "audio/aac", dauerMs = 3000)
        val text = miaB.schreiben(lina, "Hallo")
        val datei = miaB.anhangSenden(lina, ByteArray(10).inputStream(), 10, "audio/mpeg", name = "Lied.mp3")
        fun zustand(k: Nachrichtenkennung) = miaB.verlauf.nachricht(lina, k)!!.zustand
        fun bestaetigen(von: Geraet, art: Bestaetigungsart, vararg k: Nachrichtenkennung) =
            miaB.verarbeiten(nachricht(von, miaG.adresse, Inhalt.Bestaetigung(Nachrichtenkennung.neu(), 1, art, k.toList())))
        assertEquals(true, miaB.verlauf.nachricht(lina, sprache.kennung)!!.sprache)
        // Alex kann für Linas Gespräch nichts behaupten.
        bestaetigen(alexG, Bestaetigungsart.ANGEHOERT, sprache.kennung)
        assertEquals(Zustand.WARTET, zustand(sprache.kennung))
        // Lina hört: steht über „gelesen“, ein späteres „gelesen“ setzt nichts zurück. Text und Dateien hört man nicht.
        bestaetigen(linaG, Bestaetigungsart.ANGEHOERT, sprache.kennung, text.kennung, datei.kennung)
        bestaetigen(linaG, Bestaetigungsart.GELESEN, sprache.kennung, text.kennung, datei.kennung)
        assertEquals(Zustand.ANGEHOERT, zustand(sprache.kennung))
        assertEquals(Zustand.GELESEN, zustand(text.kennung))
        assertEquals(Zustand.GELESEN, zustand(datei.kennung))
    }

    @Test
    fun angehoertMeldetDieEmpfaengerinEinmal() {
        val (alexG, _) = handy(alex)
        val miaAblage = SpeicherAblage()
        val miaG = Geraet.einrichten(miaAblage, Geraeteadresse(mia, 1), mapOf("netz/server" to "http://127.0.0.1:1".encodeToByteArray(), "netz/zugang" to ByteArray(32)))
        server.registrieren(miaG.adresse, miaG.prekeysPflegen()!!)
        val miaB = Brieftraeger.oeffnen(miaAblage)!!.also { offen += it }
        fun ausgang() = miaAblage.schluessel("ausgang/").size
        val verweis = Anhangsverweis("abc_123", ByteArray(64) { it.toByte() }, ByteArray(32) { 7 }, 1234, "audio/aac", null, 4200)
        val sprache = Inhalt.Anhang(Nachrichtenkennung.neu(), 5, verweis)
        val text = Inhalt.Text(Nachrichtenkennung.neu(), 6, "Hallo")
        miaB.verarbeiten(nachricht(alexG, miaG.adresse, sprache))
        miaB.verarbeiten(nachricht(alexG, miaG.adresse, text))
        miaB.gelesen(alex)
        assertEquals(Zustand.GELESEN, miaB.verlauf.nachricht(alex, sprache.kennung)!!.zustand)
        val vorher = ausgang()
        assertEquals(false, miaB.angehoert(alex, text.kennung))
        assertEquals(vorher, ausgang())
        assertEquals(true, miaB.angehoert(alex, sprache.kennung))
        assertEquals(Zustand.ANGEHOERT, miaB.verlauf.nachricht(alex, sprache.kennung)!!.zustand)
        assertEquals(vorher + 1, ausgang())
        // Noch einmal anhören meldet nichts mehr.
        assertEquals(false, miaB.angehoert(alex, sprache.kennung))
        assertEquals(vorher + 1, ausgang())
        // Alex kann seine eigene Sprachnachricht hier nicht als angehört ausgeben.
        val zweite = Inhalt.Anhang(Nachrichtenkennung.neu(), 7, verweis)
        miaB.verarbeiten(nachricht(alexG, miaG.adresse, zweite))
        miaB.verarbeiten(nachricht(alexG, miaG.adresse, Inhalt.Bestaetigung(Nachrichtenkennung.neu(), 8, Bestaetigungsart.ANGEHOERT, listOf(zweite.kennung))))
        assertEquals(Zustand.NEU, miaB.verlauf.nachricht(alex, zweite.kennung)!!.zustand)
    }

    @Test
    fun bearbeitenNurEigenerTextUndNur24Stunden() {
        val (alexG, _) = handy(alex)
        val (linaG, _) = handy(lina)
        val (miaG, miaB) = handy(mia)
        val original = Inhalt.Text(Nachrichtenkennung.neu(), 5_000, "Hallo Mia")
        miaB.verarbeiten(nachricht(alexG, miaG.adresse, original))
        fun text() = miaB.verlauf.nachricht(alex, original.kennung)!!

        // Alex bearbeitet: neuer Text, „bearbeitet“ mit seiner Zeit, kein zweiter Eintrag, ungelesen bleibt sie einmal.
        miaB.verarbeiten(nachricht(alexG, miaG.adresse, Inhalt.Bearbeitung(Nachrichtenkennung.neu(), 9_000, original.kennung, "Hallo Mia!")))
        assertEquals("Hallo Mia!", text().text)
        assertEquals(9_000, text().bearbeitet)
        assertEquals(1, miaB.verlauf.nachrichten(alex).size)
        assertEquals(1, miaB.verlauf.gespraech(alex).ungelesen)
        // Eine ältere Bearbeitung, die später ankommt, ändert nichts.
        miaB.verarbeiten(nachricht(alexG, miaG.adresse, Inhalt.Bearbeitung(Nachrichtenkennung.neu(), 7_000, original.kennung, "Halo")))
        assertEquals("Hallo Mia!", text().text)
        // Später als 24 Stunden nach der Nachricht und vor ihr gilt nichts.
        miaB.verarbeiten(nachricht(alexG, miaG.adresse, Inhalt.Bearbeitung(Nachrichtenkennung.neu(), 5_000 + Brieftraeger.BEARBEITEN_MS + 1, original.kennung, "Zu spät")))
        miaB.verarbeiten(nachricht(alexG, miaG.adresse, Inhalt.Bearbeitung(Nachrichtenkennung.neu(), 4_999, original.kennung, "Zu früh")))
        assertEquals("Hallo Mia!", text().text)
        // Lina kann Alex’ Nachricht nicht ändern (sie steht nicht in ihrem Gespräch), auch nicht als Kopie.
        miaB.verarbeiten(nachricht(linaG, miaG.adresse, Inhalt.Bearbeitung(Nachrichtenkennung.neu(), 9_500, original.kennung, "Untergeschoben")))
        assertEquals("Hallo Mia!", text().text)
        assertEquals(emptyList(), miaB.verlauf.nachrichten(lina))
        // Eine Bearbeitung ohne Nachricht legt nichts an.
        miaB.verarbeiten(nachricht(alexG, miaG.adresse, Inhalt.Bearbeitung(Nachrichtenkennung.neu(), 9_600, Nachrichtenkennung.neu(), "Ins Leere")))
        assertEquals(1, miaB.verlauf.nachrichten(alex).size)

        // Fremde Nachrichten bearbeitet Mia nicht, eigene schon: sofort im Verlauf und als Auftrag im Ausgang.
        assertEquals(false, miaB.kannBearbeiten(text()))
        assertFailsWith<IllegalArgumentException> { miaB.bearbeiten(alex, original.kennung, "Nein") }
        val eigene = miaB.schreiben(alex, "Bis gleich")
        assertEquals(true, miaB.kannBearbeiten(eigene))
        val bearbeitet = miaB.bearbeiten(alex, eigene.kennung, "Bis morgen")
        assertEquals("Bis morgen", bearbeitet.text)
        assertEquals(eigene.kennung, bearbeitet.kennung)
        assertEquals(Zustand.WARTET, bearbeitet.zustand)
        assertEquals("Bis morgen", miaB.verlauf.nachricht(alex, eigene.kennung)!!.text)
        assertFailsWith<IllegalArgumentException> { miaB.bearbeiten(alex, eigene.kennung, "  ") }
        assertEquals("Nachricht(AUS, TEXT, WARTET)", bearbeitet.toString())
    }

    @Test
    fun reaktionenJeMenschNurDieNeueste() {
        val (alexG, _) = handy(alex)
        val (linaG, _) = handy(lina)
        val (miaG, miaB) = handy(mia)
        val original = Inhalt.Text(Nachrichtenkennung.neu(), 5_000, "Hallo Mia")
        miaB.verarbeiten(nachricht(alexG, miaG.adresse, original))
        fun reaktionen() = miaB.verlauf.nachricht(alex, original.kennung)!!.reaktionen.map { it.von to it.emoji }
        val ungelesen = miaB.verlauf.gespraech(alex).ungelesen

        // Alex markiert seine eigene Nachricht mit einem Herz, dann mit Daumen hoch: nur die neueste zählt.
        miaB.verarbeiten(nachricht(alexG, miaG.adresse, Inhalt.Reaktion(Nachrichtenkennung.neu(), 6_000, original.kennung, "❤️")))
        assertEquals(listOf(alex to "❤️"), reaktionen())
        miaB.verarbeiten(nachricht(alexG, miaG.adresse, Inhalt.Reaktion(Nachrichtenkennung.neu(), 8_000, original.kennung, "👍")))
        assertEquals(listOf(alex to "👍"), reaktionen())
        // Eine ältere, die später ankommt, ändert nichts. Kein neuer Eintrag, nichts Ungelesenes.
        miaB.verarbeiten(nachricht(alexG, miaG.adresse, Inhalt.Reaktion(Nachrichtenkennung.neu(), 7_000, original.kennung, "😢")))
        assertEquals(listOf(alex to "👍"), reaktionen())
        assertEquals(1, miaB.verlauf.nachrichten(alex).size)
        assertEquals(ungelesen, miaB.verlauf.gespraech(alex).ungelesen)
        // Lina kann an Alex’ Nachricht nichts markieren, sie steht nicht in ihrem Gespräch.
        miaB.verarbeiten(nachricht(linaG, miaG.adresse, Inhalt.Reaktion(Nachrichtenkennung.neu(), 9_000, original.kennung, "😂")))
        assertEquals(listOf(alex to "👍"), reaktionen())
        // Kommt die Reaktion vor ihrer Nachricht an (Pushs kommen nicht der Reihe nach), erscheint sie mit ihr.
        val spaeter = Inhalt.Text(Nachrichtenkennung.neu(), 9_000, "Kommt später")
        miaB.verarbeiten(nachricht(alexG, miaG.adresse, Inhalt.Reaktion(Nachrichtenkennung.neu(), 9_100, spaeter.kennung, "😮")))
        assertEquals(1, miaB.verlauf.nachrichten(alex).size)
        miaB.verarbeiten(nachricht(alexG, miaG.adresse, spaeter))
        assertEquals(listOf(alex to "😮"), miaB.verlauf.nachricht(alex, spaeter.kennung)!!.reaktionen.map { it.von to it.emoji })
        // Ohne Gespräch merkt sich das Handy nichts.
        miaB.verarbeiten(nachricht(linaG, miaG.adresse, Inhalt.Reaktion(Nachrichtenkennung.neu(), 9_200, Nachrichtenkennung.neu(), "😮")))
        assertEquals(emptyList(), miaB.verlauf.nachrichten(lina))

        // Mia reagiert selbst: sofort im Verlauf und als Auftrag im Ausgang, dieselbe noch einmal ändert nichts.
        assertEquals(true, miaB.kannReagieren(miaB.verlauf.nachricht(alex, original.kennung)!!))
        val markiert = miaB.reagieren(alex, original.kennung, "😂")
        assertEquals(setOf(alex to "👍", mia to "😂"), markiert.reaktionen.map { it.von to it.emoji }.toSet())
        assertEquals(markiert.reaktionen.map { it.emoji }, miaB.reagieren(alex, original.kennung, "😂").reaktionen.map { it.emoji })
        // Wegnehmen: leer. Alex’ nimmt er auch weg, eine verspätete alte taucht nicht wieder auf.
        miaB.reagieren(alex, original.kennung, "")
        miaB.verarbeiten(nachricht(alexG, miaG.adresse, Inhalt.Reaktion(Nachrichtenkennung.neu(), 10_000, original.kennung, "")))
        miaB.verarbeiten(nachricht(alexG, miaG.adresse, Inhalt.Reaktion(Nachrichtenkennung.neu(), 8_500, original.kennung, "👍")))
        assertEquals(emptyList(), reaktionen())
        assertFailsWith<IllegalArgumentException> { miaB.reagieren(alex, original.kennung, "mit leer") }
        assertFailsWith<IllegalArgumentException> { miaB.reagieren(alex, Nachrichtenkennung.neu(), "👍") }
        // Anrufvermerke und Unlesbares lassen sich nicht markieren.
        val anruf = miaB.anrufVermerken(alex, eingehend = true, ausgang = Anrufausgang.VERPASST, zeit = 100)
        assertEquals(false, miaB.kannReagieren(anruf))
        assertEquals("Reaktion", markiert.reaktionen.first().toString())
    }

    @Test
    fun loeschenBeiMirUndFuerAlle() {
        val (alexG, _) = handy(alex)
        val (miaG, miaB) = handy(mia)
        val eins = Inhalt.Text(Nachrichtenkennung.neu(), 5_000, "Geheim eins")
        val zwei = Inhalt.Text(Nachrichtenkennung.neu(), 6_000, "Geheim zwei")
        miaB.verarbeiten(nachricht(alexG, miaG.adresse, eins))
        miaB.verarbeiten(nachricht(alexG, miaG.adresse, zwei))
        assertEquals(2, miaB.verlauf.gespraech(alex).ungelesen)

        // Bei mir: nur noch Platzhalter, nicht mehr ungelesen, und dieselbe Nachricht kommt nicht wieder.
        val weg = miaB.loeschen(alex, eins.kennung, fuerAlle = false)
        assertEquals(Loeschart.BEI_MIR, weg.geloescht)
        assertEquals(null, weg.text)
        assertEquals(listOf(Loeschart.BEI_MIR, null), miaB.verlauf.nachrichten(alex).map { it.geloescht })
        assertEquals(1, miaB.verlauf.gespraech(alex).ungelesen)
        miaB.verarbeiten(nachricht(alexG, miaG.adresse, eins))
        assertEquals(2, miaB.verlauf.nachrichten(alex).size)
        assertFailsWith<IllegalArgumentException> { miaB.loeschen(alex, eins.kennung, fuerAlle = false) }
        // Fremde Nachrichten lassen sich nicht für alle löschen.
        assertEquals(false, miaB.kannFuerAlleLoeschen(miaB.verlauf.nachricht(alex, zwei.kennung)!!))
        assertFailsWith<IllegalArgumentException> { miaB.loeschen(alex, zwei.kennung, fuerAlle = true) }

        val antwort = miaB.schreiben(alex, "Meine Antwort", zwei.kennung)
        assertEquals("Geheim zwei", miaB.verlauf.nachricht(alex, antwort.kennung)!!.zitat!!.vorschau)
        // Alex zieht die zweite zurück: Platzhalter ohne Text, nicht ungelesen, nicht mehr markierbar.
        miaB.verarbeiten(nachricht(alexG, miaG.adresse, Inhalt.Loeschung(Nachrichtenkennung.neu(), 7_000, zwei.kennung)))
        val platzhalter = miaB.verlauf.nachricht(alex, zwei.kennung)!!
        assertEquals(Loeschart.FUER_ALLE, platzhalter.geloescht)
        assertEquals(null, platzhalter.text)
        assertEquals(listOf(eins.kennung, zwei.kennung, antwort.kennung), miaB.verlauf.nachrichten(alex).map { it.kennung })
        // Das Zitat in der Antwort zeigt nichts mehr vom Text.
        assertEquals("", miaB.verlauf.nachricht(alex, antwort.kennung)!!.zitat!!.vorschau)
        assertEquals(0, miaB.verlauf.gespraech(alex).ungelesen)
        assertEquals(false, miaB.kannReagieren(platzhalter))
        assertFailsWith<IllegalArgumentException> { miaB.reagieren(alex, zwei.kennung, "👍") }
        // Eine spätere Bearbeitung bringt den Text nicht zurück.
        miaB.verarbeiten(nachricht(alexG, miaG.adresse, Inhalt.Bearbeitung(Nachrichtenkennung.neu(), 8_000, zwei.kennung, "Doch wieder da")))
        assertEquals(null, miaB.verlauf.nachricht(alex, zwei.kennung)!!.text)
    }

    @Test
    fun loeschenFuerAlleGiltNurVomAbsenderUndAuchVorDerNachricht() {
        val (alexG, _) = handy(alex)
        val (linaG, _) = handy(lina)
        val (miaG, miaB) = handy(mia)
        val von = Inhalt.Text(Nachrichtenkennung.neu(), 5_000, "Von Alex")
        miaB.verarbeiten(nachricht(alexG, miaG.adresse, von))
        // Lina kann Alex’ Nachricht nicht zurückziehen, sie steht nicht in ihrem Gespräch.
        miaB.verarbeiten(nachricht(linaG, miaG.adresse, Inhalt.Loeschung(Nachrichtenkennung.neu(), 6_000, von.kennung)))
        assertEquals(null, miaB.verlauf.nachricht(alex, von.kennung)!!.geloescht)
        // Auch Alex kann keine Nachricht zurückziehen, die Mia ihm schrieb.
        val eigene = miaB.schreiben(alex, "Von Mia")
        miaB.verarbeiten(nachricht(alexG, miaG.adresse, Inhalt.Loeschung(Nachrichtenkennung.neu(), 6_500, eigene.kennung)))
        assertEquals(null, miaB.verlauf.nachricht(alex, eigene.kennung)!!.geloescht)
        // Kommt das Zurückziehen vor der Nachricht, erscheint sie gleich als Platzhalter, ohne Benachrichtigung.
        val spaeter = Inhalt.Text(Nachrichtenkennung.neu(), 7_000, "Kommt später")
        miaB.verarbeiten(nachricht(alexG, miaG.adresse, Inhalt.Loeschung(Nachrichtenkennung.neu(), 7_100, spaeter.kennung)))
        miaB.verarbeiten(nachricht(alexG, miaG.adresse, spaeter))
        val n = miaB.verlauf.nachricht(alex, spaeter.kennung)!!
        assertEquals(Loeschart.FUER_ALLE, n.geloescht)
        assertEquals(null, n.text)
        assertEquals(Zustand.GELESEN, n.zustand)
    }

    @Test
    fun linkvorschauKommtAlsZusatzAnUndZaehltNurFuerDenText() {
        val (alexG, _) = handy(alex)
        val (miaG, miaB) = handy(mia)
        val vorschau = Linkvorschau("https://beispiel.example/a", "Titel", "Zeile", null)
        miaB.verarbeiten(nachricht(alexG, miaG.adresse, Inhalt.Text(Nachrichtenkennung.neu(), 5_000, "Hallo")))
        // Der Zusatz kann vor dem Text ankommen (Pushs kommen nicht der Reihe nach) und gilt dann trotzdem.
        val ein = Inhalt.Text(Nachrichtenkennung.neu(), 6_000, "Schau https://beispiel.example/a")
        miaB.verarbeiten(nachricht(alexG, miaG.adresse, Inhalt.Vorschau(Nachrichtenkennung.neu(), 6_000, ein.kennung, vorschau)))
        miaB.verarbeiten(nachricht(alexG, miaG.adresse, ein))
        assertEquals(vorschau, miaB.verlauf.nachricht(alex, ein.kennung)!!.linkvorschau)
        // Eine zweite Vorschau ändert nichts, und ein Zusatz zu einer fremden Nachricht (Mia selbst) gilt nicht.
        miaB.verarbeiten(nachricht(alexG, miaG.adresse, Inhalt.Vorschau(Nachrichtenkennung.neu(), 6_100, ein.kennung, Linkvorschau("https://beispiel.example/b", "Anders", "", null))))
        assertEquals("Titel", miaB.verlauf.nachricht(alex, ein.kennung)!!.linkvorschau!!.titel)
        // Eine Vorschau, deren Adresse nicht im Text steht, zeigt sich nicht (kein Unterschieben fremder Ziele).
        val harmlos = Inhalt.Text(Nachrichtenkennung.neu(), 6_200, "Nur Text ohne Link")
        miaB.verarbeiten(nachricht(alexG, miaG.adresse, harmlos))
        miaB.verarbeiten(nachricht(alexG, miaG.adresse, Inhalt.Vorschau(Nachrichtenkennung.neu(), 6_200, harmlos.kennung, vorschau)))
        assertNull(miaB.verlauf.nachricht(alex, harmlos.kennung)!!.linkvorschau)
        // Eigene Nachricht: Die Vorschau steht sofort im Verlauf, nur einmal, und nur bei eigenem Text.
        val eigene = miaB.schreiben(alex, "Hier https://beispiel.example/a")
        assertEquals(true, miaB.vorschauAnhaengen(alex, eigene.kennung, vorschau))
        assertEquals(vorschau, miaB.verlauf.nachricht(alex, eigene.kennung)!!.linkvorschau)
        assertEquals(false, miaB.vorschauAnhaengen(alex, eigene.kennung, vorschau))
        assertEquals(false, miaB.vorschauAnhaengen(alex, ein.kennung, vorschau))
        assertEquals(false, miaB.vorschauAnhaengen(alex, Nachrichtenkennung.neu(), vorschau))
    }

    @Test
    fun antwortenTragenDasZitat() {
        val (alexG, _) = handy(alex)
        val (linaG, _) = handy(lina)
        val (miaG, miaB) = handy(mia)
        val original = Inhalt.Text(Nachrichtenkennung.neu(), 5_000, "Kommst du heute\nzum Essen?")
        miaB.verarbeiten(nachricht(alexG, miaG.adresse, original))

        // Mia antwortet mit Text: Das Zitat nennt Alex’ Nachricht, ihn und eine Zeile davon.
        val antwort = miaB.schreiben(alex, "Ja klar", antwortAuf = original.kennung)
        val zitat = miaB.verlauf.nachricht(alex, antwort.kennung)!!.zitat!!
        assertEquals(original.kennung, zitat.ziel)
        assertEquals(alex, zitat.von)
        assertEquals(Zitatart.TEXT, zitat.art)
        assertEquals("Kommst du heute zum Essen?", zitat.vorschau)
        // Und mit einer Sprachnachricht auf ihre eigene Antwort: Das Zitat nennt sie selbst.
        val sprache = miaB.anhangSenden(alex, ByteArray(10).inputStream(), 10, "audio/aac", dauerMs = 3000, antwortAuf = antwort.kennung)
        val zitatSprache = miaB.verlauf.nachricht(alex, sprache.kennung)!!.zitat!!
        assertEquals(mia, zitatSprache.von)
        assertEquals("Ja klar", zitatSprache.vorschau)
        // Auf eine Sprachnachricht antworten: Art Sprache, ohne Vorschau.
        assertEquals(Zitatart.SPRACHE, miaB.schreiben(alex, "Gehört", antwortAuf = sprache.kennung).zitat!!.art)
        // Nur auf Nachrichten, die es in diesem Gespräch gibt, nicht auf Anrufvermerke.
        assertFailsWith<IllegalArgumentException> { miaB.schreiben(alex, "x", antwortAuf = Nachrichtenkennung.neu()) }
        val anruf = miaB.anrufVermerken(alex, eingehend = true, ausgang = Anrufausgang.VERPASST, zeit = 100)
        assertEquals(false, miaB.kannAntworten(anruf))
        assertFailsWith<IllegalArgumentException> { miaB.schreiben(alex, "x", antwortAuf = anruf.kennung) }

        // Alex’ Antwort: der Text im alten Format, das Zitat als Zusatz. Kommt der Zusatz zuerst (Pushs kommen nicht
        // der Reihe nach), zeigt der Text es trotzdem, auch wenn das Original hier fehlt.
        val fremd = Nachrichtenkennung.neu()
        val ein = Inhalt.Text(Nachrichtenkennung.neu(), 6_000, "Super")
        miaB.verarbeiten(nachricht(alexG, miaG.adresse, Inhalt.Antwort(Nachrichtenkennung.neu(), 6_000, ein.kennung, Zitat(fremd, mia, Zitatart.FOTO, "Am See"))))
        miaB.verarbeiten(nachricht(alexG, miaG.adresse, ein))
        val angekommen = miaB.verlauf.nachricht(alex, ein.kennung)!!.zitat!!
        assertEquals(fremd, angekommen.ziel)
        assertEquals(Zitatart.FOTO, angekommen.art)
        assertEquals("Am See", angekommen.vorschau)
        // Ein zweiter Zusatz ändert nichts.
        miaB.verarbeiten(nachricht(alexG, miaG.adresse, Inhalt.Antwort(Nachrichtenkennung.neu(), 6_100, ein.kennung, Zitat(fremd, mia, Zitatart.TEXT, "anders"))))
        assertEquals("Am See", miaB.verlauf.nachricht(alex, ein.kennung)!!.zitat!!.vorschau)
        // Zu zweit zitiert man nur sich selbst oder den anderen: Ein Zitat von Lina gilt hier nicht, die Nachricht schon.
        val seltsam = Inhalt.Text(Nachrichtenkennung.neu(), 7_000, "Hm")
        miaB.verarbeiten(nachricht(alexG, miaG.adresse, seltsam))
        miaB.verarbeiten(nachricht(alexG, miaG.adresse, Inhalt.Antwort(Nachrichtenkennung.neu(), 7_000, seltsam.kennung, Zitat(fremd, lina, Zitatart.TEXT, "?"))))
        assertNull(miaB.verlauf.nachricht(alex, seltsam.kennung)!!.zitat)
        assertEquals("Hm", miaB.verlauf.nachricht(alex, seltsam.kennung)!!.text)
        // Alex kann Mias eigener Nachricht kein Zitat unterschieben.
        val eigene = miaB.schreiben(alex, "Meins")
        miaB.verarbeiten(nachricht(alexG, miaG.adresse, Inhalt.Antwort(Nachrichtenkennung.neu(), 7_500, eigene.kennung, Zitat(fremd, alex, Zitatart.TEXT, "untergeschoben"))))
        assertNull(miaB.verlauf.nachricht(alex, eigene.kennung)!!.zitat)
        // Lina kennt Mia nicht, ihr Zusatz landet nie in Alex’ Gespräch.
        miaB.verarbeiten(nachricht(linaG, miaG.adresse, Inhalt.Antwort(Nachrichtenkennung.neu(), 8_000, ein.kennung, Zitat(original.kennung, alex, Zitatart.TEXT, "x"))))
        assertEquals("Am See", miaB.verlauf.nachricht(alex, ein.kennung)!!.zitat!!.vorschau)
    }

    @Test
    fun abstimmungenJeMenschNurDieNeuesteStimme() {
        val (alexG, _) = handy(alex)
        val (linaG, _) = handy(lina)
        val (miaG, miaB) = handy(mia)
        fun von(g: Geraet, inhalt: Inhalt) = miaB.verarbeiten(nachricht(g, miaG.adresse, inhalt))
        // Eine Stimme vor ihrer Abstimmung (Pushs kommen nicht der Reihe nach) erscheint mit ihr.
        val frage = Inhalt.Abstimmung(Nachrichtenkennung.neu(), 5_000, "Wann grillen wir?", listOf("Samstag", "Sonntag", "Nächste Woche"), mehrere = false)
        von(alexG, Inhalt.Text(Nachrichtenkennung.neu(), 4_000, "Hallo"))
        von(alexG, Inhalt.Stimme(Nachrichtenkennung.neu(), 5_500, frage.kennung, listOf(1)))
        von(alexG, frage)
        fun stand() = miaB.verlauf.nachricht(alex, frage.kennung)!!
        val n = stand()
        assertEquals(Nachrichtenart.ABSTIMMUNG, n.art)
        assertEquals("Wann grillen wir?", n.text)
        assertEquals(Zustand.NEU, n.zustand)
        assertEquals(listOf("Samstag", "Sonntag", "Nächste Woche"), n.abstimmung!!.antworten)
        assertEquals(listOf(alex), n.abstimmung.waehler(1))
        assertEquals(2, miaB.verlauf.gespraech(alex).ungelesen)
        // Neuere Stimme gilt, ältere nicht. Zwei Antworten bei „eine Antwort“ oder eine, die es nicht gibt, gelten nicht.
        von(alexG, Inhalt.Stimme(Nachrichtenkennung.neu(), 7_000, frage.kennung, listOf(0)))
        von(alexG, Inhalt.Stimme(Nachrichtenkennung.neu(), 6_000, frage.kennung, listOf(2)))
        von(alexG, Inhalt.Stimme(Nachrichtenkennung.neu(), 8_000, frage.kennung, listOf(0, 1)))
        von(alexG, Inhalt.Stimme(Nachrichtenkennung.neu(), 8_100, frage.kennung, listOf(5)))
        assertEquals(listOf(0), stand().abstimmung!!.auswahlVon(alex))
        // Lina stimmt in Alex’ Gespräch nicht mit.
        von(linaG, Inhalt.Stimme(Nachrichtenkennung.neu(), 9_000, frage.kennung, listOf(1)))
        assertEquals(listOf(alex), stand().abstimmung!!.stimmen.map { it.von })

        // Mia stimmt ab, ändert und nimmt zurück: sofort im Verlauf und als Auftrag im Ausgang.
        assertEquals(true, miaB.kannAbstimmen(stand()))
        assertEquals(false, miaB.kannBeenden(stand()))
        assertEquals(listOf(1), miaB.abstimmen(alex, frage.kennung, listOf(1)).abstimmung!!.auswahlVon(mia))
        assertFailsWith<IllegalArgumentException> { miaB.abstimmen(alex, frage.kennung, listOf(0, 1)) }
        assertFailsWith<IllegalArgumentException> { miaB.abstimmen(alex, frage.kennung, listOf(3)) }
        assertEquals(setOf(alex, mia), miaB.abstimmen(alex, frage.kennung, listOf(0)).abstimmung!!.waehler(0).toSet())
        assertEquals(emptyList(), miaB.abstimmen(alex, frage.kennung, emptyList()).abstimmung!!.auswahlVon(mia))
        miaB.abstimmen(alex, frage.kennung, listOf(2))
        assertFailsWith<IllegalArgumentException> { miaB.abstimmungBeenden(alex, frage.kennung) }

        // Lina kann Alex’ Abstimmung nicht beenden, Alex schon. Danach zählt keine neue Stimme. Mias Stimmen
        // gingen mit ihrer echten Uhr hinaus, das Ende kommt eine Minute danach (sonst zählten sie nach dem Ende nicht).
        val ende = System.currentTimeMillis() + 60_000
        von(linaG, Inhalt.AbstimmungBeenden(Nachrichtenkennung.neu(), ende - 500, frage.kennung))
        assertNull(stand().abstimmung!!.beendet)
        von(alexG, Inhalt.AbstimmungBeenden(Nachrichtenkennung.neu(), ende, frage.kennung))
        assertEquals(ende, stand().abstimmung!!.beendet)
        von(alexG, Inhalt.Stimme(Nachrichtenkennung.neu(), ende + 1_000, frage.kennung, listOf(1)))
        assertEquals(listOf(0), stand().abstimmung!!.auswahlVon(alex))
        assertEquals(false, miaB.kannAbstimmen(stand()))
        assertFailsWith<IllegalArgumentException> { miaB.abstimmen(alex, frage.kennung, listOf(1)) }
        assertEquals(listOf(2), stand().abstimmung!!.auswahlVon(mia))

        // Mehrere Antworten: alle zählen. Eigene Abstimmung: Mia darf sie beenden.
        val mehr = Inhalt.Abstimmung(Nachrichtenkennung.neu(), 12_000, "Wer bringt was?", listOf("Kohle", "Salat", "Brot"), mehrere = true)
        von(alexG, mehr)
        von(alexG, Inhalt.Stimme(Nachrichtenkennung.neu(), 12_500, mehr.kennung, listOf(0, 2)))
        assertEquals(listOf(0, 2), miaB.verlauf.nachricht(alex, mehr.kennung)!!.abstimmung!!.auswahlVon(alex))
        val eigene = miaB.abstimmungSenden(alex, " Kino? ", listOf("Ja", " ", "Nein"), mehrere = false)
        assertEquals("Kino?", eigene.text)
        assertEquals(listOf("Ja", "Nein"), eigene.abstimmung!!.antworten)
        assertEquals(Zustand.WARTET, eigene.zustand)
        assertFailsWith<IllegalArgumentException> { miaB.abstimmungSenden(alex, "Kino?", listOf("Ja"), mehrere = false) }
        assertEquals(true, miaB.kannBeenden(eigene))
        assertEquals(true, miaB.abstimmungBeenden(alex, eigene.kennung).abstimmung!!.beendet != null)
        // Abstimmungen lassen sich mit einem Emoji markieren.
        assertEquals(true, miaB.kannReagieren(stand()))
        assertEquals("Abstimmungsstand(3 Antworten, 2 Stimmen)", stand().abstimmung.toString())
    }

    @Test
    fun abstimmungBearbeitenErsetztDieAlte() {
        val (alexG, _) = handy(alex)
        val (linaG, _) = handy(lina)
        val (miaG, miaB) = handy(mia)
        fun von(g: Geraet, inhalt: Inhalt) = miaB.verarbeiten(nachricht(g, miaG.adresse, inhalt))
        val alt = Inhalt.Abstimmung(Nachrichtenkennung.neu(), 5_000, "Wann grillen wir?", listOf("Samstag", "Sonntag"), mehrere = false)
        val neu = Inhalt.Abstimmung(Nachrichtenkennung.neu(), 9_000, "Wann grillen wir?", listOf("Samstag", "Sonntag", "Freitag"), mehrere = false)
        von(alexG, alt)
        von(alexG, Inhalt.Stimme(Nachrichtenkennung.neu(), 6_000, alt.kennung, listOf(0)))
        // Lina kann Alex’ Abstimmung nicht ersetzen.
        von(linaG, Inhalt.AbstimmungErsetzt(Nachrichtenkennung.neu(), 8_000, neu.kennung, alt.kennung))
        // Das Ersetzen darf vor der neuen kommen, gilt aber erst mit ihr (und nur, weil beide von Alex sind).
        von(alexG, Inhalt.AbstimmungErsetzt(Nachrichtenkennung.neu(), 9_000, neu.kennung, alt.kennung))
        assertNotNull(miaB.verlauf.nachricht(alex, alt.kennung))
        von(alexG, neu)
        assertNull(miaB.verlauf.nachricht(alex, alt.kennung), "die alte verschwindet")
        val n = miaB.verlauf.nachricht(alex, neu.kennung)!!
        assertEquals(9_000L, n.bearbeitet)
        assertEquals(emptyList(), n.abstimmung!!.stimmen, "alle stimmen neu ab")
        assertEquals(listOf(neu.kennung), miaB.verlauf.nachrichten(alex).filter { it.art == Nachrichtenart.ABSTIMMUNG }.map { it.kennung })
        // Kommt die alte noch einmal (erneut gesendet), bleibt sie weg.
        von(alexG, alt)
        assertNull(miaB.verlauf.nachricht(alex, alt.kennung))

        // Eine fremde Abstimmung bearbeitet Mia nicht, ihre eigene schon: Die neue ist da, die alte weg.
        assertEquals(false, miaB.kannAbstimmungBearbeiten(n))
        assertFailsWith<IllegalArgumentException> { miaB.abstimmungBearbeiten(alex, neu.kennung, "Kino?", listOf("Ja", "Nein"), mehrere = false) }
        val eigene = miaB.abstimmungSenden(alex, "Kino?", listOf("Ja", "Nein"), mehrere = false)
        von(alexG, Inhalt.Stimme(Nachrichtenkennung.neu(), System.currentTimeMillis(), eigene.kennung, listOf(1)))
        assertEquals(true, miaB.kannAbstimmungBearbeiten(miaB.verlauf.nachricht(alex, eigene.kennung)!!))
        val bearbeitet = miaB.abstimmungBearbeiten(alex, eigene.kennung, " Kino heute? ", listOf("Ja", "Nein", " ", "Morgen"), mehrere = true)
        assertNull(miaB.verlauf.nachricht(alex, eigene.kennung))
        assertEquals("Kino heute?", bearbeitet.text)
        assertEquals(listOf("Ja", "Nein", "Morgen"), bearbeitet.abstimmung!!.antworten)
        assertEquals(true, bearbeitet.abstimmung.mehrere)
        assertEquals(emptyList(), bearbeitet.abstimmung.stimmen)
        assertNotNull(bearbeitet.bearbeitet)
        assertEquals(Zustand.WARTET, bearbeitet.zustand)
    }

    @Test
    fun stimmeVomEigenenZweitgeraet() {
        val (alexG, _) = handy(alex)
        val (miaG, miaB) = handy(mia)
        val anfrage = Kopplungsanfrage.neu()
        val tablet = Geraet.gekoppelt(SpeicherAblage(), anfrage.annehmen(miaG.kopplungBeantworten(anfrage.qrInhalt())), 2)
        server.registrieren(tablet.adresse, tablet.prekeysPflegen()!!)
        val frage = Inhalt.Abstimmung(Nachrichtenkennung.neu(), 5_000, "Kino?", listOf("Ja", "Nein"), mehrere = false)
        miaB.verarbeiten(nachricht(alexG, miaG.adresse, frage))
        miaB.verarbeiten(nachricht(tablet, miaG.adresse, Inhalt.Stimme(Nachrichtenkennung.neu(), 6_000, frage.kennung, listOf(1), kopieFuer = alex)))
        assertEquals(listOf(1), miaB.verlauf.nachricht(alex, frage.kennung)!!.abstimmung!!.auswahlVon(mia))
        // Eine eigene Abstimmung vom Tablet erscheint als ausgehend, beenden darf nur ein eigenes Gerät.
        val eigene = Inhalt.Abstimmung(Nachrichtenkennung.neu(), 7_000, "Pizza?", listOf("Ja", "Nein"), mehrere = true, kopieFuer = alex)
        miaB.verarbeiten(nachricht(tablet, miaG.adresse, eigene))
        miaB.verarbeiten(nachricht(alexG, miaG.adresse, Inhalt.AbstimmungBeenden(Nachrichtenkennung.neu(), 7_500, eigene.kennung)))
        assertNull(miaB.verlauf.nachricht(alex, eigene.kennung)!!.abstimmung!!.beendet)
        miaB.verarbeiten(nachricht(tablet, miaG.adresse, Inhalt.AbstimmungBeenden(Nachrichtenkennung.neu(), 8_000, eigene.kennung, kopieFuer = alex)))
        val n = miaB.verlauf.nachricht(alex, eigene.kennung)!!
        assertEquals(Richtung.AUS, n.richtung)
        assertEquals(8_000, n.abstimmung!!.beendet)
    }

    @Test
    fun reaktionVomEigenenZweitgeraet() {
        val (alexG, _) = handy(alex)
        val (miaG, miaB) = handy(mia)
        val anfrage = Kopplungsanfrage.neu()
        val tablet = Geraet.gekoppelt(SpeicherAblage(), anfrage.annehmen(miaG.kopplungBeantworten(anfrage.qrInhalt())), 2)
        server.registrieren(tablet.adresse, tablet.prekeysPflegen()!!)
        val original = Inhalt.Text(Nachrichtenkennung.neu(), 5_000, "Hallo Mia")
        miaB.verarbeiten(nachricht(alexG, miaG.adresse, original))
        miaB.verarbeiten(nachricht(tablet, miaG.adresse, Inhalt.Reaktion(Nachrichtenkennung.neu(), 6_000, original.kennung, "🙏", kopieFuer = alex)))
        val n = miaB.verlauf.nachricht(alex, original.kennung)!!
        assertEquals(listOf(mia to "🙏"), n.reaktionen.map { it.von to it.emoji })
    }

    @Test
    fun bearbeitungVomEigenenZweitgeraet() {
        val (miaG, miaB) = handy(mia)
        val anfrage = Kopplungsanfrage.neu()
        val tablet = Geraet.gekoppelt(SpeicherAblage(), anfrage.annehmen(miaG.kopplungBeantworten(anfrage.qrInhalt())), 2)
        server.registrieren(tablet.adresse, tablet.prekeysPflegen()!!)
        val kopie = Inhalt.Text(Nachrichtenkennung.neu(), 5_000, "Vom Tablet", kopieFuer = alex)
        miaB.verarbeiten(nachricht(tablet, miaG.adresse, kopie))
        miaB.verarbeiten(nachricht(tablet, miaG.adresse, Inhalt.Bearbeitung(Nachrichtenkennung.neu(), 6_000, kopie.kennung, "Vom Tablet, bearbeitet", kopieFuer = alex)))
        val n = miaB.verlauf.nachricht(alex, kopie.kennung)!!
        assertEquals("Vom Tablet, bearbeitet", n.text)
        assertEquals(6_000, n.bearbeitet)
        assertEquals(Richtung.AUS, n.richtung)
    }

    @Test
    fun nachrichtEinerNeuerenFassungBittetUmAktualisieren() {
        // Paket „Verträglichkeit“: Ein Typ, den diese Fassung nicht kennt (16 bis 63, 16 und 17 sind seit dem Paket
        // „Kontakt teilen“ belegt, darum hier 20 und 100), erscheint als Nachricht mit
        // der Bitte zu aktualisieren, zählt als ungelesen (Benachrichtigung) und bekommt Haken. Steuerung (ab 64)
        // bleibt still. Danach kommt ein normaler Text wie immer an.
        val (alexG, _) = handy(alex)
        val (miaG, miaB) = handy(mia)
        val neu = Nachrichtenkennung.neu()
        val sichtbar = Schreiber().byte(1).byte(20).roh(neu.bytes).lang(5).byte(0).text("Zukunft").fertig()
        miaB.verarbeiten(nachricht(alexG, miaG.adresse, Inhalt.lesen(sichtbar)))
        val steuerung = Schreiber().byte(1).byte(100).roh(Nachrichtenkennung.neu().bytes).lang(6).byte(0).byte(1).fertig()
        miaB.verarbeiten(nachricht(alexG, miaG.adresse, Inhalt.lesen(steuerung)))
        miaB.verarbeiten(nachricht(alexG, miaG.adresse, Inhalt.Text(Nachrichtenkennung.neu(), 7, "Hallo")))
        val alle = miaB.verlauf.nachrichten(alex)
        assertEquals(listOf(Nachrichtenart.NEUER, Nachrichtenart.TEXT), alle.map { it.art })
        assertEquals(neu, alle.first().kennung)
        assertNull(alle.first().text)
        assertEquals(2, miaB.verlauf.gespraech(alex).ungelesen)
    }

    @Test
    fun gleicheNachrichtZweimalGesendetErscheintEinmal() {
        val (alexG, _) = handy(alex)
        val (miaG, miaB) = handy(mia)
        val inhalt = Inhalt.Text(Nachrichtenkennung.neu(), 5, "Zweimal geschickt")
        miaB.verarbeiten(nachricht(alexG, miaG.adresse, inhalt))
        miaB.verarbeiten(nachricht(alexG, miaG.adresse, inhalt))
        assertEquals(1, miaB.verlauf.nachrichten(alex).size)
        assertEquals(1, miaB.verlauf.gespraech(alex).ungelesen)
        miaB.gelesen(alex)
        assertEquals(0, miaB.verlauf.gespraech(alex).ungelesen)
    }

    @Test
    fun kopienVomEigenenZweitgeraet() {
        val (alexG, _) = handy(alex)
        val (miaG, miaB) = handy(mia)
        val anfrage = Kopplungsanfrage.neu()
        val tablet = Geraet.gekoppelt(SpeicherAblage(), anfrage.annehmen(miaG.kopplungBeantworten(anfrage.qrInhalt())), 2)
        server.registrieren(tablet.adresse, tablet.prekeysPflegen()!!)

        // Auf dem Tablet an Alex geschrieben: auf dem Handy als gesendet im Gespräch mit Alex
        val kopie = Inhalt.Text(Nachrichtenkennung.neu(), 5, "Vom Tablet", kopieFuer = alex)
        miaB.verarbeiten(nachricht(tablet, miaG.adresse, kopie))
        val n = miaB.verlauf.nachrichten(alex).single()
        assertEquals(Richtung.AUS, n.richtung)
        assertEquals(Zustand.GESENDET, n.zustand)

        // Auf dem Tablet gelesen: auf dem Handy auch
        val ein = Inhalt.Text(Nachrichtenkennung.neu(), 6, "Von Alex")
        miaB.verarbeiten(nachricht(alexG, miaG.adresse, ein))
        assertEquals(1, miaB.verlauf.gespraech(alex).ungelesen)
        miaB.verarbeiten(nachricht(tablet, miaG.adresse, Inhalt.Bestaetigung(Nachrichtenkennung.neu(), 7, Bestaetigungsart.GELESEN, listOf(ein.kennung), alex)))
        assertEquals(0, miaB.verlauf.gespraech(alex).ungelesen)

        // Kopien gehen nur an eigene Geräte (beim Empfang prüft das GeraetepaareTest)
        assertFailsWith<IllegalArgumentException> {
            nachricht(alexG, miaG.adresse, Inhalt.Text(Nachrichtenkennung.neu(), 8, "Untergeschoben", kopieFuer = lina))
        }
        assertEquals(emptyList(), miaB.verlauf.nachrichten(lina))
    }

    @Test
    fun anhangImVerlaufUndGrosseErstAufWunsch() {
        val (alexG, _) = handy(alex)
        val (miaG, miaB) = handy(mia)
        val klein = Anhangsverweis("0b6f3c1e-7d2a-4f5b-8c9d-00000000000a", ByteArray(64) { 1 }, ByteArray(32), 300_000, "image/jpeg")
        val gross = Anhangsverweis("0b6f3c1e-7d2a-4f5b-8c9d-00000000000b", ByteArray(64) { 2 }, ByteArray(32), Brieftraeger.AUTOMATISCH_MAX + 1, "video/mp4", "Urlaub.mp4")
        val foto = Inhalt.Anhang(Nachrichtenkennung.neu(), 5, klein, "Schau mal")
        miaB.verarbeiten(nachricht(alexG, miaG.adresse, foto))
        miaB.verarbeiten(nachricht(alexG, miaG.adresse, Inhalt.Anhang(Nachrichtenkennung.neu(), 6, gross)))
        // doppelt angekommen legt keinen zweiten Eintrag an
        miaB.verarbeiten(nachricht(alexG, miaG.adresse, foto))
        val (a, b) = miaB.verlauf.nachrichten(alex)
        assertEquals(Nachrichtenart.ANHANG, a.art)
        assertEquals("Schau mal", a.text)
        assertEquals("image/jpeg", a.anhang!!.art)
        assertEquals(300_000, a.anhang.groesse)
        // Ohne Server bleibt der kleine beim Warten, der große wartet auf einen Tipp
        assertEquals(Anhangsstand.WARTET, a.anhang.stand)
        assertEquals(Anhangsstand.ANTIPPEN, b.anhang!!.stand)
        assertEquals("Urlaub.mp4", b.anhang.name)
        assertEquals(2, miaB.verlauf.gespraech(alex).ungelesen)
        // Öffnen geht erst, wenn er da ist
        erwarteFehler(Fehlerart.NICHT_DA) { miaB.anhangBytes(alex, a.kennung) }
        miaB.anhangLaden(alex, b.kennung)
        assertEquals(Anhangsstand.WARTET, miaB.verlauf.nachricht(alex, b.kennung)!!.anhang!!.stand)
    }

    @Test
    fun eigenerAnhangLiegtSofortVerschluesseltDa() {
        val (_, miaB) = handy(mia)
        val foto = ByteArray(5000) { (it * 13).toByte() }
        val n = miaB.anhangSenden(alex, foto.inputStream(), foto.size.toLong(), "image/jpeg", text = "Für dich")
        assertEquals(Zustand.WARTET, n.zustand)
        assertEquals(Anhangsstand.DA, n.anhang!!.stand)
        assertEquals("Für dich", n.text)
        assertContentEquals(foto, miaB.anhangBytes(alex, n.kennung))
        assertFailsWith<IllegalArgumentException> { miaB.anhangSenden(alex, ByteArray(0).inputStream(), Brieftraeger.SENDEN_MAX + 1, "image/jpeg") }
        assertFailsWith<IllegalArgumentException> { miaB.anhangSenden(alex, ByteArray(3).inputStream(), 3, "") }
        assertEquals(1, miaB.verlauf.nachrichten(alex).size)
    }

    @Test
    fun weiterleitenSchicktGewoehnlichenTextUndAnhangNeuVerschluesselt() {
        val (_, miaB) = handy(mia)
        val foto = ByteArray(200_000) { (it * 7).toByte() }
        val bild = miaB.anhangSenden(alex, foto.inputStream(), foto.size.toLong(), "image/jpeg", text = "Für dich")
        val text = miaB.schreiben(alex, "Treffpunkt Samstag")
        assertTrue(miaB.kannWeiterleiten(bild) && miaB.kannWeiterleiten(text))

        val t2 = miaB.weiterleiten(alex, text.kennung, lina)
        assertEquals(Nachrichtenart.TEXT, t2.art)
        assertEquals("Treffpunkt Samstag", t2.text)
        assertTrue(t2.kennung != text.kennung)

        val b2 = miaB.weiterleiten(alex, bild.kennung, lina)
        assertEquals(Nachrichtenart.ANHANG, b2.art)
        assertEquals("Für dich", b2.text)
        assertEquals("image/jpeg", b2.anhang!!.art)
        assertContentEquals(foto, miaB.anhangBytes(lina, b2.kennung))
        // Das Original bleibt unberührt, der Zielchat hat zwei Nachrichten
        assertContentEquals(foto, miaB.anhangBytes(alex, bild.kennung))
        assertEquals(2, miaB.verlauf.nachrichten(lina).size)
        assertFailsWith<IllegalArgumentException> { miaB.weiterleiten(alex, Nachrichtenkennung.neu(), lina) }
        // An das eigene Konto weiterleiten legt eine Notiz an.
        assertEquals("Treffpunkt Samstag", miaB.weiterleiten(alex, text.kennung, mia).text)
    }

    @Test
    fun verwaisteAnhaengeVerschwindenBeimOeffnen() {
        val ablage = SpeicherAblage()
        val anhaenge = SpeicherAnhangsablage()
        Geraet.einrichten(ablage, Geraeteadresse(mia, 1), mapOf("netz/server" to "http://127.0.0.1:1".encodeToByteArray(), "netz/zugang" to ByteArray(32)))
        val b = Brieftraeger.oeffnen(ablage, anhaenge = anhaenge)!!.also { offen += it }
        val n = b.anhangSenden(alex, ByteArray(10).inputStream(), 10, "audio/mp4", dauerMs = 3000)
        assertEquals(3000, n.anhang!!.dauerMs)
        anhaenge.schreiben("ffffffffffffffffffffffffffffffff") { it.write(1) }
        assertEquals(2, anhaenge.namen().size)
        b.beenden()
        Brieftraeger.oeffnen(ablage, anhaenge = anhaenge)!!.also { offen += it }
        assertEquals(1, anhaenge.namen().size)
        assertEquals(10, Brieftraeger.oeffnen(ablage, anhaenge = anhaenge)!!.also { offen += it }.anhangBytes(alex, n.kennung).size)
    }

    /** Kopierbyte des Auftrags im Ausgang: 0 nur an den anderen, 1 mit Kopie, 2 nur Kopie an die eigenen Geräte. */
    private fun kopiebytes(ablage: SpeicherAblage) = ablage.schluessel("ausgang/").map {
        val l = Leser(ablage.lesen(it)!!)
        l.byte(); l.text(36); l.byte()
    }

    @Test
    fun lesebestaetigungAusMeldetNichtsAnDenAnderenUndZeigtNichts() {
        val (alexG, _) = handy(alex)
        val miaAblage = SpeicherAblage()
        val miaG = Geraet.einrichten(miaAblage, Geraeteadresse(mia, 1), mapOf("netz/server" to "http://127.0.0.1:1".encodeToByteArray(), "netz/zugang" to ByteArray(32)))
        server.registrieren(miaG.adresse, miaG.prekeysPflegen()!!)
        val miaB = Brieftraeger.oeffnen(miaAblage)!!.also { offen += it }
        // An (Voreinstellung): „gelesen“ geht an Alex und als Kopie an die eigenen Geräte.
        assertEquals(true, miaB.lesebestaetigungen())
        miaB.verarbeiten(nachricht(alexG, miaG.adresse, Inhalt.Text(Nachrichtenkennung.neu(), 5, "Eins")))
        var schon = kopiebytes(miaAblage).size // „angekommen“ liegt schon im Ausgang
        miaB.gelesen(alex)
        assertEquals(listOf(1), kopiebytes(miaAblage).drop(schon))
        // Aus: nur die Kopie an die eigenen Geräte, nichts an Alex.
        miaB.lesebestaetigungenSchalten(false)
        assertEquals(false, miaB.lesebestaetigungen())
        miaB.verarbeiten(nachricht(alexG, miaG.adresse, Inhalt.Text(Nachrichtenkennung.neu(), 6, "Zwei")))
        schon = kopiebytes(miaAblage).size
        miaB.gelesen(alex)
        assertEquals(listOf(2), kopiebytes(miaAblage).drop(schon))
        // Aus: „gelesen“ und „angehört“ von Alex zeigt Mia nicht, „angekommen“ schon.
        val aus = miaB.schreiben(alex, "Hallo")
        miaB.verarbeiten(nachricht(alexG, miaG.adresse, Inhalt.Bestaetigung(Nachrichtenkennung.neu(), 7, Bestaetigungsart.GELESEN, listOf(aus.kennung))))
        assertEquals(Zustand.WARTET, miaB.verlauf.nachricht(alex, aus.kennung)!!.zustand)
        miaB.verarbeiten(nachricht(alexG, miaG.adresse, Inhalt.Bestaetigung(Nachrichtenkennung.neu(), 8, Bestaetigungsart.ANGEKOMMEN, listOf(aus.kennung))))
        assertEquals(Zustand.ANGEKOMMEN, miaB.verlauf.nachricht(alex, aus.kennung)!!.zustand)
        miaB.verarbeiten(nachricht(alexG, miaG.adresse, Inhalt.Bestaetigung(Nachrichtenkennung.neu(), 9, Bestaetigungsart.GELESEN, listOf(aus.kennung))))
        assertEquals(Zustand.ANGEKOMMEN, miaB.verlauf.nachricht(alex, aus.kennung)!!.zustand)
        // Wieder an: „gelesen“ zählt wieder.
        miaB.lesebestaetigungenSchalten(true)
        miaB.verarbeiten(nachricht(alexG, miaG.adresse, Inhalt.Bestaetigung(Nachrichtenkennung.neu(), 10, Bestaetigungsart.GELESEN, listOf(aus.kennung))))
        assertEquals(Zustand.GELESEN, miaB.verlauf.nachricht(alex, aus.kennung)!!.zustand)
    }
}
