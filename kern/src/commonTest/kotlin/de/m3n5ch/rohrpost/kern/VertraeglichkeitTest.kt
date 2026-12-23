package de.m3n5ch.rohrpost.kern

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Paket „Verträglichkeit“ (Wunsch des Eigentümers vom 12.12.2026): Wer eine neuere App hat, erreicht trotzdem jeden mit
 * einer älteren. Regel in AGENTS.md, Abschnitt „Verträglichkeit“.
 *
 * Neu → alt: Text, Foto, Sprach- und Videonachricht und Bestätigung gehen byte-genau so hinaus wie seit 0.13. Die
 * Vektoren unten sind eingefroren: Ändert sich ein Byte, kann eine ältere App sie nicht mehr lesen. Nie anpassen,
 * sondern das Neue so bauen, dass sie gleich bleiben.
 *
 * Alt ← neu: Was eine spätere Fassung schickt (neuer Typ, neue Version, Felder hinten dran), lässt diese App nicht
 * fallen, sondern zeigt es als „Bitte Rohrpost aktualisieren“ oder übergeht es still.
 */
class VertraeglichkeitTest {
    private val kennung = Nachrichtenkennung(hex("000102030405060708090a0b0c0d0e0f"))
    private val zeit = 0x0102030405060708
    private val gruppe = "11111111-2222-4333-8444-555555555555"

    private val kopf = "01 %s 000102030405060708090a0b0c0d0e0f 0102030405060708 00"
    private val verweisBytes = "00000007 6162635f313233" +
        " 000102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f202122232425262728292a2b2c2d2e2f303132333435363738393a3b3c3d3e3f" +
        " 0707070707070707070707070707070707070707070707070707070707070707 00000000000004d2"

    @Test
    fun textGehtWieSeit013() {
        assertContentEquals(hex(kopf.format("01") + " 00000005 48616c6c6f"), Inhalt.Text(kennung, zeit, "Hallo").zuBytes())
    }

    @Test
    fun videonotizGehtWieEinAnhangSeit013() {
        // Videonotiz: MP4 ohne Dateinamen mit Dauer, ohne Text. Ältere Apps zeigen sie als Video zum Antippen.
        val verweis = Anhangsverweis("abc_123", ByteArray(64) { it.toByte() }, ByteArray(32) { 7 }, 1234, "video/mp4", null, 9500)
        val erwartet = hex(kopf.format("02") + " " + verweisBytes + " 00000009 766964656f2f6d7034 00 000000000000251c 00")
        assertContentEquals(erwartet, Inhalt.Anhang(kennung, zeit, verweis, null).zuBytes())
        val gelesen = assertIs<Inhalt.Anhang>(Inhalt.lesen(erwartet))
        assertEquals("video/mp4", gelesen.verweis.art)
        assertNull(gelesen.verweis.name)
        assertEquals(9500, gelesen.verweis.dauerMs)
    }

    @Test
    fun sprachnachrichtGehtWieSeit013() {
        val verweis = Anhangsverweis("abc_123", ByteArray(64) { it.toByte() }, ByteArray(32) { 7 }, 1234, "audio/ogg", "Sprachnachricht.ogg", 4200)
        val erwartet = hex(
            kopf.format("02") + " " + verweisBytes + " 00000009 617564696f2f6f6767 01 00000013 5370726163686e61636872696368742e6f6767" +
                " 0000000000001068 01 00000008 48c3b672206d616c",
        )
        assertContentEquals(erwartet, Inhalt.Anhang(kennung, zeit, verweis, "Hör mal").zuBytes())
    }

    @Test
    fun bestaetigungGehtWieSeit013() {
        // Die Haken beim Absender: ältere Apps schicken sie, neuere müssen sie lesen, und umgekehrt.
        val erwartet = hex("0103000102030405060708090a0b0c0d0e0f0102030405060708000100000001000102030405060708090a0b0c0d0e0f")
        assertContentEquals(erwartet, Inhalt.Bestaetigung(kennung, zeit, Bestaetigungsart.ANGEKOMMEN, listOf(kennung)).zuBytes())
        assertIs<Inhalt.Bestaetigung>(Inhalt.lesen(erwartet))
    }

    /**
     * Jede Art von Inhalt hat eine feste Typnummer. Kommt eine neue dazu, baut dieser Test erst wieder, wenn sie hier
     * steht: Dann bitte die Regel „Verträglichkeit“ in AGENTS.md lesen (16 bis 63 sichtbar, 64 bis 255 Steuerung).
     */
    private fun typnummer(inhalt: Inhalt): Int = when (inhalt) {
        is Inhalt.Text -> 1
        is Inhalt.Anhang -> 2
        is Inhalt.Bestaetigung -> 3
        is Inhalt.Vorstellung -> 4
        is Inhalt.Gruppenstand -> if (inhalt.nurErsteller) 5 else 12
        is Inhalt.Senderschluessel -> 6
        is Inhalt.Austritt -> 7
        is Inhalt.SchluesselAnfordern -> 8
        is Inhalt.Anruf -> 9
        is Inhalt.Bearbeitung -> 10
        is Inhalt.Reaktion -> 11
        is Inhalt.Abstimmung -> 13
        is Inhalt.Stimme -> 14
        is Inhalt.AbstimmungBeenden -> 15
        is Inhalt.Kontaktfrage -> 16
        is Inhalt.Kontaktkarte -> 17
        is Inhalt.Gruppeneinladung -> 18
        is Inhalt.Antwort -> 64
        is Inhalt.Kontaktfreigabe -> 65
        is Inhalt.AbstimmungErsetzt -> 66
        is Inhalt.Einladungsantwort -> 67
        is Inhalt.Loeschung -> 68
        is Inhalt.Vorschau -> 69
        is Inhalt.Verlaufsuebergabe -> 70
        is Inhalt.Kontoname -> 71
        is Inhalt.KontonameAnfordern -> 72
        is Inhalt.Kontaktweitergabe -> 73
        is Inhalt.Zustellstand -> 74
        is Inhalt.Geraeteloeschung -> 75
        is Inhalt.Unbekannt -> -1
    }

    @Test
    fun typnummernBleiben() {
        val beispiele = listOf(
            Inhalt.Text(kennung, 1, "x"),
            Inhalt.Bestaetigung(kennung, 1, Bestaetigungsart.GELESEN, listOf(kennung)),
            Inhalt.SchluesselAnfordern(kennung, 1),
            Inhalt.Bearbeitung(kennung, 1, kennung, "y"),
            Inhalt.Reaktion(kennung, 1, kennung, "👍"),
            Inhalt.Abstimmung(kennung, 1, "Wann?", listOf("Sa", "So"), mehrere = false),
            Inhalt.Stimme(kennung, 1, kennung, listOf(0)),
            Inhalt.AbstimmungBeenden(kennung, 1, kennung),
            Inhalt.Austritt(kennung, 1, gruppe),
            Inhalt.Antwort(kennung, 1, kennung, Zitat(kennung, gruppe, Zitatart.TEXT, "x")),
            Inhalt.Kontaktfrage(kennung, 1, "Anna"),
            Inhalt.Kontaktfreigabe(kennung, 1, kennung, null),
            Inhalt.Gruppeneinladung(kennung, 1, gruppe, "Familie", listOf("Alex")),
            Inhalt.Einladungsantwort(kennung, 1, kennung, true),
            Inhalt.Loeschung(kennung, 1, kennung),
            Inhalt.Vorschau(kennung, 1, kennung, Linkvorschau("https://a.example/", "T", "", null)),
            Inhalt.AbstimmungErsetzt(kennung, 1, kennung, Nachrichtenkennung(ByteArray(Nachrichtenkennung.LAENGE))),
            Inhalt.Verlaufsuebergabe(kennung, 1, Anhangsverweis("abc", ByteArray(64), ByteArray(32), 5, "application/octet-stream")),
            Inhalt.Kontoname(kennung, 1, "Alex", ByteArray(32)),
            Inhalt.KontonameAnfordern(kennung, 1),
            Inhalt.Kontaktweitergabe(kennung, 1, gruppe, gruppe, "Mia"),
            Inhalt.Zustellstand(kennung, 1, kennung, mapOf(gruppe to true), gruppe),
            Inhalt.Geraeteloeschung(kennung, 1),
        )
        for (b in beispiele) assertEquals(typnummer(b), b.zuBytes()[1].toInt(), b.toString())
    }

    @Test
    fun unbekannterSichtbarerTypWirdZurBitteUmAktualisieren() {
        // Typ 16 bis 63: zeigt sich beim Absender als Nachricht. Kennung, Zeit und Gruppe bleiben lesbar. (16 bis 19
        // sind belegt, hier stehen noch freie.)
        for (typ in listOf(20, 40, 63)) {
            val bytes = hex("02 %02x 000102030405060708090a0b0c0d0e0f 0102030405060708 00".format(typ)) + Schreiber().text(gruppe).text("was Neues").fertig()
            val u = assertIs<Inhalt.Unbekannt>(Inhalt.lesen(bytes))
            assertTrue(u.sichtbar)
            assertEquals(kennung, u.kennung)
            assertEquals(zeit, u.zeit)
            assertEquals(gruppe, u.gruppe)
            assertContentEquals(bytes, u.zuBytes())
        }
    }

    @Test
    fun unbekannteSteuerungBleibtStill() {
        // Typ 0 und 64 bis 255: Steuerung oder Zusatz (wie 64, das Zitat einer Antwort), ältere übergehen sie.
        // (65 und 66 sind belegt, Kontakt teilen und Abstimmungen bearbeiten.)
        for (typ in listOf(0, 100, 200, 255)) {
            val u = assertIs<Inhalt.Unbekannt>(Inhalt.lesen(hex(kopf.format("%02x".format(typ)) + " 0102")))
            assertFalse(u.sichtbar)
        }
    }

    @Test
    fun neuereVersionWirdZurBitteUmAktualisieren() {
        val u = assertIs<Inhalt.Unbekannt>(Inhalt.lesen(hex("03 01 02 03")))
        assertTrue(u.sichtbar)
        assertEquals(0, u.zeit)
        assertNull(u.gruppe)
        // Dasselbe zweimal geschickt hat dieselbe Kennung (erscheint einmal), anderes eine andere.
        assertEquals(u.kennung, Inhalt.lesen(hex("03 01 02 03")).kennung)
        assertTrue(u.kennung != Inhalt.lesen(hex("03 01 02 04")).kennung)
    }

    @Test
    fun neueFelderHintenDranStoerenNicht() {
        val mehr = Inhalt.Text(kennung, zeit, "Hallo").zuBytes() + hex("07 00000003 616263")
        assertEquals("Hallo", assertIs<Inhalt.Text>(Inhalt.lesen(mehr)).text)
        val gruppenmehr = Inhalt.Text(kennung, zeit, "Hallo", gruppe = gruppe).zuBytes() + byteArrayOf(1)
        assertEquals(gruppe, assertIs<Inhalt.Text>(Inhalt.lesen(gruppenmehr)).gruppe)
        // Stand, Vorstellung und Schlüssel bleiben streng: Die App legt sie ab und gibt sie weiter.
        erwarteFehler(Fehlerart.UNGUELTIG) { Inhalt.lesen(Inhalt.Austritt(kennung, zeit, gruppe).zuBytes() + byteArrayOf(1)) }
        erwarteFehler(Fehlerart.UNGUELTIG) { Inhalt.lesen(Inhalt.SchluesselAnfordern(kennung, zeit).zuBytes() + byteArrayOf(1)) }
    }

    @Test
    fun kaputtBleibtKaputt() {
        // Verträglich heißt nicht nachsichtig: Abgeschnittenes und falsche Kopfdaten lehnt die App weiter ab.
        val gut = Inhalt.Text(kennung, zeit, "Hallo").zuBytes()
        erwarteFehler(Fehlerart.UNGUELTIG) { Inhalt.lesen(gut.copyOf(gut.size - 1)) }
        erwarteFehler(Fehlerart.UNGUELTIG) { Inhalt.lesen(gut.copyOf(10)) }
        erwarteFehler(Fehlerart.UNGUELTIG) { Inhalt.lesen(hex("01 10 000102030405060708090a0b0c0d0e0f 0102030405060708 02")) }
        erwarteFehler(Fehlerart.UNGUELTIG) { Inhalt.lesen(ByteArray(0)) }
    }
}
