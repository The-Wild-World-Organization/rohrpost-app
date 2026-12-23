package de.m3n5ch.rohrpost.kern

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

// Das Inhaltsformat ist eigenes von Rohrpost. Der Testvektor unten ist von Hand aus der Beschreibung in
// Inhalt.kt gebaut und hält das Format fest: Ändert sich ein Byte, lesen alte Geräte neue Nachrichten nicht mehr.
class InhaltTest {
    private val kennung = Nachrichtenkennung(hex("000102030405060708090a0b0c0d0e0f"))
    private val mia = "5f0c7a3e-2b1d-4c8e-9a6f-0123456789ab"
    private val lina = "7a1b2c3d-4e5f-4a6b-8c7d-0123456789ab"

    @Test
    fun textHatFestesFormat() {
        val erwartet = hex("01 01 000102030405060708090a0b0c0d0e0f 0102030405060708 00 00000005 48616c6c6f")
        val inhalt = Inhalt.Text(kennung, 0x0102030405060708, "Hallo")
        assertContentEquals(erwartet, inhalt.zuBytes())
        val gelesen = assertIs<Inhalt.Text>(Inhalt.lesen(erwartet))
        assertEquals("Hallo", gelesen.text)
        assertEquals(kennung, gelesen.kennung)
        assertEquals(0x0102030405060708, gelesen.zeit)
        assertNull(gelesen.kopieFuer)
    }

    private fun asciiHex(text: String) = text.encodeToByteArray().joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }

    @Test
    fun linkvorschauHatFestesFormat() {
        // Typ 69 (Paket „Link-Vorschau“, stiller Zusatz): nach dem Kopf die Kennung der Textnachricht, dann Adresse,
        // Titel, Zeile (je Länge und UTF-8) und das Bild als Bytefolge (Länge 0 heißt ohne). Der Text selbst bleibt im alten Format.
        val nachricht = Nachrichtenkennung(hex("202122232425262728292a2b2c2d2e2f"))
        val url = "https://a.example/x"
        val erwartet = hex("01 45 000102030405060708090a0b0c0d0e0f 0102030405060708 00 202122232425262728292a2b2c2d2e2f 00000013" + asciiHex(url) + " 00000001 54 00000000 00000002 ffd8")
        val inhalt = Inhalt.Vorschau(kennung, 0x0102030405060708, nachricht, Linkvorschau(url, "T", "", hex("ffd8")))
        assertContentEquals(erwartet, inhalt.zuBytes())
        val gelesen = assertIs<Inhalt.Vorschau>(Inhalt.lesen(erwartet))
        assertEquals(nachricht, gelesen.nachricht)
        assertEquals(inhalt.vorschau, gelesen.vorschau)
        assertEquals("Linkvorschau", gelesen.vorschau.toString())
        // Ohne Bild, mit Gruppe (Version 2) und als Kopie.
        val ohne = Inhalt.Vorschau(kennung, 5, nachricht, Linkvorschau(url, "Titel", "Zeile", null), gruppe = "11111111-2222-4333-8444-555555555555")
        assertEquals(ohne.vorschau, assertIs<Inhalt.Vorschau>(Inhalt.lesen(ohne.zuBytes())).vorschau)
        assertEquals("Titel", assertIs<Inhalt.Vorschau>(Inhalt.lesen(Inhalt.Vorschau(kennung, 5, nachricht, ohne.vorschau, mia).zuBytes())).vorschau.titel)
        // Streng: keine http-Adresse, kein Steuerzeichen, zu großes Bild, ganz leer.
        assertFailsWith<IllegalArgumentException> { Linkvorschau("http://a.example/", "T", "", null) }
        assertFailsWith<IllegalArgumentException> { Linkvorschau(url, "T\nx", "", null) }
        assertFailsWith<IllegalArgumentException> { Linkvorschau(url, "T", "", ByteArray(Linkvorschau.MAX_BILD + 1)) }
        assertFailsWith<IllegalArgumentException> { Linkvorschau(url, " ", "", null) }
        assertFailsWith<IllegalArgumentException> { Linkvorschau(url, "Rechnung\u202Etxt", "", null) }
        assertEquals("ab", Linkvorschau.zeile("a\u202Eb", 20))
        // Ein ungültiges Format aus dem Netz ist ein Protokollfehler, nie ein anderer Fehler.
        assertFailsWith<Protokollfehler> { Inhalt.lesen(hex("01 45 000102030405060708090a0b0c0d0e0f 0102030405060708 00 202122232425262728292a2b2c2d2e2f 00000004") + "http".encodeToByteArray() + hex("00000001 54 00000000 00000000")) }
        assertEquals(Linkvorschau.zeile("a\nb  c", 20), "a b c")
    }

    @Test
    fun antwortHatFestesFormat() {
        // Typ 64 (Paket „Antworten“): nach dem Kopf die Kennung der antwortenden Nachricht, dann das Zitat: Kennung des
        // Originals, Konto dessen, der es schrieb, Art (1 Text) und Vorschau. Die Nachricht selbst bleibt Text oder
        // Anhang im alten Format, so lesen ältere App-Fassungen sie weiter.
        val nachricht = Nachrichtenkennung(hex("202122232425262728292a2b2c2d2e2f"))
        val ziel = Nachrichtenkennung(hex("101112131415161718191a1b1c1d1e1f"))
        val zitatHex = " 101112131415161718191a1b1c1d1e1f 00000024" + asciiHex(mia) + " 01 00000003 616263"
        val erwartet = hex("01 40 000102030405060708090a0b0c0d0e0f 0102030405060708 00 202122232425262728292a2b2c2d2e2f$zitatHex")
        val inhalt = Inhalt.Antwort(kennung, 0x0102030405060708, nachricht, Zitat(ziel, mia, Zitatart.TEXT, "abc"))
        assertContentEquals(erwartet, inhalt.zuBytes())
        val gelesen = assertIs<Inhalt.Antwort>(Inhalt.lesen(erwartet))
        assertEquals(nachricht, gelesen.nachricht)
        val zitat = gelesen.zitat
        assertEquals(ziel, zitat.ziel)
        assertEquals(mia, zitat.von)
        assertEquals(Zitatart.TEXT, zitat.art)
        assertEquals("abc", zitat.vorschau)
        assertEquals("Zitat(TEXT)", zitat.toString())
        assertNull(gelesen.gruppe)

        // In einer Gruppe Version 2 wie immer, die Gruppe vor dem Rest. Art 5 ist eine Videonotiz.
        val gruppe = "11111111-2222-4333-8444-555555555555"
        val mitGruppe = hex(
            "02 40 000102030405060708090a0b0c0d0e0f 0102030405060708 00 00000024" + asciiHex(gruppe) +
                " 202122232425262728292a2b2c2d2e2f 101112131415161718191a1b1c1d1e1f 00000024" + asciiHex(mia) + " 05 00000000",
        )
        assertContentEquals(mitGruppe, Inhalt.Antwort(kennung, 0x0102030405060708, nachricht, Zitat(ziel, mia, Zitatart.VIDEO, ""), gruppe = gruppe).zuBytes())
        val gelesenG = assertIs<Inhalt.Antwort>(Inhalt.lesen(mitGruppe))
        assertEquals(gruppe, gelesenG.gruppe)
        assertEquals(Zitatart.VIDEO, gelesenG.zitat.art)
        // Kopie an eigene Geräte.
        assertEquals(mia, assertIs<Inhalt.Antwort>(Inhalt.lesen(Inhalt.Antwort(kennung, 5, nachricht, zitat, mia).zuBytes())).kopieFuer)

        // Nachsichtig (Steuerung): eine unbekannte Art aus einer neueren Fassung zeigt sich als Text, Steuerzeichen als Leerzeichen.
        val kopf = "01 40 000102030405060708090a0b0c0d0e0f 0102030405060708 00 202122232425262728292a2b2c2d2e2f"
        assertEquals(Zitatart.TEXT, assertIs<Inhalt.Antwort>(Inhalt.lesen(hex(kopf + zitatHex.replace(" 01 00000003", " 06 00000003")))).zitat.art)
        assertEquals("a c", assertIs<Inhalt.Antwort>(Inhalt.lesen(hex(kopf + zitatHex.replace("00000003 616263", "00000003 610a63")))).zitat.vorschau)
        assertFailsWith<IllegalArgumentException> { Zitat(ziel, "kein-konto", Zitatart.TEXT, "") }
        assertFailsWith<IllegalArgumentException> { Zitat(ziel, mia, Zitatart.TEXT, "x".repeat(Zitat.MAX_VORSCHAU + 1)) }
    }

    @Test
    fun vorschauIstEineKurzeZeile() {
        assertEquals("", Zitat.vorschau(null))
        assertEquals("Erste Zeile zweite Zeile", Zitat.vorschau("  Erste Zeile\n\n zweite\tZeile "))
        val lang = Zitat.vorschau("ä".repeat(300))
        assertTrue(lang.encodeToByteArray().size <= Zitat.MAX_VORSCHAU)
        assertTrue(lang.endsWith("…"))
        // Gekürzt wird nie mitten in einem Emoji aus zwei Zeichen.
        val emojis = Zitat.vorschau("\uD83D\uDE00".repeat(100))
        assertTrue(emojis.encodeToByteArray().size <= Zitat.MAX_VORSCHAU)
        assertTrue(emojis.dropLast(1).chunked(2).all { it == "\uD83D\uDE00" })
    }

    @Test
    fun abstimmungHatFestesFormat() {
        // Typ 13 (Paket „Abstimmungen“): Frage, mehrere (0/1), Zahl der Antworten, Antworten.
        val erwartet = hex("01 0d 000102030405060708090a0b0c0d0e0f 0102030405060708 00 00000005 57616e6e3f 00 00000002 00000002 5361 00000002 536f")
        assertContentEquals(erwartet, Inhalt.Abstimmung(kennung, 0x0102030405060708, "Wann?", listOf("Sa", "So"), mehrere = false).zuBytes())
        val gelesen = assertIs<Inhalt.Abstimmung>(Inhalt.lesen(erwartet))
        assertEquals("Wann?", gelesen.frage)
        assertEquals(listOf("Sa", "So"), gelesen.antworten)
        assertFalse(gelesen.mehrere)
        assertEquals("Inhalt.Abstimmung($kennung)", gelesen.toString())
        // Eine Antwort ist zu wenig, elf zu viel, leere Fragen und Antworten gelten nicht, auch nicht von außen.
        assertFailsWith<IllegalArgumentException> { Inhalt.Abstimmung(kennung, 1, "Wann?", listOf("Sa"), false) }
        assertFailsWith<IllegalArgumentException> { Inhalt.Abstimmung(kennung, 1, "Wann?", List(11) { "$it" }, false) }
        assertFailsWith<IllegalArgumentException> { Inhalt.Abstimmung(kennung, 1, " ", listOf("Sa", "So"), false) }
        assertFailsWith<IllegalArgumentException> { Inhalt.Abstimmung(kennung, 1, "Wann?", listOf("Sa", ""), false) }
        assertFailsWith<IllegalArgumentException> { Inhalt.Abstimmung(kennung, 1, "Wann?", listOf("Sa", "x".repeat(Inhalt.MAX_ANTWORT + 1)), false) }
        assertFailsWith<Protokollfehler> { Inhalt.lesen(hex("01 0d 000102030405060708090a0b0c0d0e0f 0102030405060708 00 00000005 57616e6e3f 02 00000002 00000002 5361 00000002 536f")) }
        assertFailsWith<Protokollfehler> { Inhalt.lesen(hex("01 0d 000102030405060708090a0b0c0d0e0f 0102030405060708 00 00000005 57616e6e3f 00 00000001 00000002 5361")) }
        assertFailsWith<Protokollfehler> { Inhalt.lesen(hex("01 0d 000102030405060708090a0b0c0d0e0f 0102030405060708 00 00000005 57616e6e3f 00 00000002 00000002 5361 00000000")) }
        assertTrue(assertIs<Inhalt.Abstimmung>(Inhalt.lesen(Inhalt.Abstimmung(kennung, 1, "Wer?", listOf("A", "B", "C"), true).zuBytes())).mehrere)
    }

    @Test
    fun stimmeUndEndeHabenFestesFormat() {
        // Typ 14: Kennung der Abstimmung, Zahl der gewählten Antworten, je ein Byte (leer = zurückgenommen).
        val ziel = Nachrichtenkennung(hex("101112131415161718191a1b1c1d1e1f"))
        val erwartet = hex("01 0e 000102030405060708090a0b0c0d0e0f 0102030405060708 00 101112131415161718191a1b1c1d1e1f 00000002 00 02")
        assertContentEquals(erwartet, Inhalt.Stimme(kennung, 0x0102030405060708, ziel, listOf(0, 2)).zuBytes())
        val gelesen = assertIs<Inhalt.Stimme>(Inhalt.lesen(erwartet))
        assertEquals(ziel, gelesen.ziel)
        assertEquals(listOf(0, 2), gelesen.auswahl)
        val weg = hex("01 0e 000102030405060708090a0b0c0d0e0f 0102030405060708 00 101112131415161718191a1b1c1d1e1f 00000000")
        assertEquals(emptyList(), assertIs<Inhalt.Stimme>(Inhalt.lesen(weg)).auswahl)
        // Nur aufsteigend, jede Nummer einmal, kleiner als 10.
        for (falsch in listOf(listOf(2, 0), listOf(1, 1), listOf(10), listOf(-1))) {
            assertFalse(Inhalt.auswahlGueltig(falsch), falsch.toString())
            assertFailsWith<IllegalArgumentException> { Inhalt.Stimme(kennung, 1, ziel, falsch) }
        }
        assertFailsWith<Protokollfehler> { Inhalt.lesen(hex("01 0e 000102030405060708090a0b0c0d0e0f 0102030405060708 00 101112131415161718191a1b1c1d1e1f 00000002 02 00")) }
        assertFailsWith<Protokollfehler> { Inhalt.lesen(hex("01 0e 000102030405060708090a0b0c0d0e0f 0102030405060708 00 101112131415161718191a1b1c1d1e1f 0000000b " + "00".repeat(11))) }
        // Typ 15: nur die Kennung der Abstimmung.
        val ende = hex("01 0f 000102030405060708090a0b0c0d0e0f 0102030405060708 00 101112131415161718191a1b1c1d1e1f")
        assertContentEquals(ende, Inhalt.AbstimmungBeenden(kennung, 0x0102030405060708, ziel).zuBytes())
        assertEquals(ziel, assertIs<Inhalt.AbstimmungBeenden>(Inhalt.lesen(ende)).ziel)
        // Angehängtes übergeht die App seit dem Paket „Verträglichkeit“ (neue Felder kommen ans Ende).
        assertIs<Inhalt.AbstimmungBeenden>(Inhalt.lesen(ende + byteArrayOf(0)))
    }

    @Test
    fun loeschungHatFestesFormat() {
        // Typ 68 (Paket „Nachrichten löschen“, Steuerung): nach dem Kopf nur die Kennung der zurückgezogenen Nachricht.
        val ziel = Nachrichtenkennung(hex("101112131415161718191a1b1c1d1e1f"))
        val erwartet = hex("01 44 000102030405060708090a0b0c0d0e0f 0102030405060708 00 101112131415161718191a1b1c1d1e1f")
        assertContentEquals(erwartet, Inhalt.Loeschung(kennung, 0x0102030405060708, ziel).zuBytes())
        val gelesen = assertIs<Inhalt.Loeschung>(Inhalt.lesen(erwartet))
        assertEquals(ziel, gelesen.ziel)
        assertEquals("Inhalt.Loeschung($kennung)", gelesen.toString())
    }

    @Test
    fun reaktionHatFestesFormat() {
        // Typ 11 (Paket „Reaktionen“): nach dem Kopf die Kennung der markierten Nachricht, dann das Emoji (leer = weg).
        val ziel = Nachrichtenkennung(hex("101112131415161718191a1b1c1d1e1f"))
        val erwartet = hex("01 0b 000102030405060708090a0b0c0d0e0f 0102030405060708 00 101112131415161718191a1b1c1d1e1f 00000004 f09f918d")
        assertContentEquals(erwartet, Inhalt.Reaktion(kennung, 0x0102030405060708, ziel, "\uD83D\uDC4D").zuBytes())
        val gelesen = assertIs<Inhalt.Reaktion>(Inhalt.lesen(erwartet))
        assertEquals(ziel, gelesen.ziel)
        assertEquals("\uD83D\uDC4D", gelesen.emoji)
        assertEquals("Inhalt.Reaktion($kennung)", gelesen.toString())
        val weg = hex("01 0b 000102030405060708090a0b0c0d0e0f 0102030405060708 00 101112131415161718191a1b1c1d1e1f 00000000")
        assertEquals("", assertIs<Inhalt.Reaktion>(Inhalt.lesen(weg)).emoji)
        assertContentEquals(weg, Inhalt.Reaktion(kennung, 0x0102030405060708, ziel, "").zuBytes())
        // Leer- und Steuerzeichen und zu lange Emojis gelten nicht, auch nicht von außen.
        assertFailsWith<IllegalArgumentException> { Inhalt.Reaktion(kennung, 1, ziel, "a b") }
        // Keine Wörter, keine Umkehr der Schreibrichtung, keine gestapelten Zeichen.
        for (falsch in listOf("LOL", "\u202E\uD83D\uDE02", "\uD83D\uDE02\u0301\u0301", "\u200B")) {
            assertFalse(Inhalt.emojiGueltig(falsch), falsch)
        }
        // Hautfarbe, Variante, Tastenkappe und die Flagge von England (Tags) gelten.
        for (richtig in listOf("\uD83D\uDC4D\uD83C\uDFFD", "\u2764\uFE0F", "1\uFE0F\u20E3", "\uD83C\uDFF4\uDB40\uDC67\uDB40\uDC62\uDB40\uDC65\uDB40\uDC6E\uDB40\uDC67\uDB40\uDC7F")) {
            assertTrue(Inhalt.emojiGueltig(richtig), richtig)
        }
        assertFailsWith<IllegalArgumentException> { Inhalt.Reaktion(kennung, 1, ziel, "x".repeat(Inhalt.MAX_EMOJI + 1)) }
        assertFailsWith<Protokollfehler> { Inhalt.lesen(hex("01 0b 000102030405060708090a0b0c0d0e0f 0102030405060708 00 101112131415161718191a1b1c1d1e1f 00000001 0a")) }
        assertFailsWith<Protokollfehler> { Inhalt.lesen(hex("01 0b 000102030405060708090a0b0c0d0e0f 0102030405060708 00 101112131415161718191a1b1c1d1e1f 00000021 " + "41".repeat(33))) }
        // Ein Emoji aus mehreren Zeichen (Familie mit Verbindern) passt.
        val familie = "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67"
        assertEquals(familie, assertIs<Inhalt.Reaktion>(Inhalt.lesen(Inhalt.Reaktion(kennung, 1, ziel, familie).zuBytes())).emoji)
    }

    @Test
    fun bearbeitungHatFestesFormat() {
        // Typ 10 (Paket „Nachrichten bearbeiten“): nach dem Kopf die Kennung der bearbeiteten Nachricht, dann der neue Text.
        val ziel = Nachrichtenkennung(hex("101112131415161718191a1b1c1d1e1f"))
        val erwartet = hex("01 0a 000102030405060708090a0b0c0d0e0f 0102030405060708 00 101112131415161718191a1b1c1d1e1f 00000005 48616c6c6f")
        assertContentEquals(erwartet, Inhalt.Bearbeitung(kennung, 0x0102030405060708, ziel, "Hallo").zuBytes())
        val gelesen = assertIs<Inhalt.Bearbeitung>(Inhalt.lesen(erwartet))
        assertEquals(ziel, gelesen.ziel)
        assertEquals("Hallo", gelesen.text)
        assertNull(gelesen.kopieFuer)
        assertEquals("Inhalt.Bearbeitung($kennung)", gelesen.toString())
        // Leerer Text gilt nicht, auch nicht von außen.
        assertFailsWith<IllegalArgumentException> { Inhalt.Bearbeitung(kennung, 1, ziel, " ") }
        assertFailsWith<Protokollfehler> { Inhalt.lesen(hex("01 0a 000102030405060708090a0b0c0d0e0f 0102030405060708 00 101112131415161718191a1b1c1d1e1f 00000000")) }
        // Zu kurz (Kennung abgeschnitten).
        assertFailsWith<Protokollfehler> { Inhalt.lesen(hex("01 0a 000102030405060708090a0b0c0d0e0f 0102030405060708 00 1011")) }
    }

    @Test
    fun anhangUeber100MiBGehtAlsTyp19UndAeltereZeigenBitteAktualisieren() {
        fun verweis(groesse: Long) = Anhangsverweis("abc_123", ByteArray(64), ByteArray(32), groesse, "video/mp4", "Film.mp4")
        val klein = Inhalt.Anhang(kennung, 5, verweis(Anhangsverschluesselung.MAX_GROESSE_ALT)).zuBytes()
        val gross = Inhalt.Anhang(kennung, 5, verweis(Anhangsverschluesselung.MAX_GROESSE_ALT + 1)).zuBytes()
        assertEquals(2, klein[1].toInt())
        assertEquals(19, gross[1].toInt())
        // Gleiche Bytes hinter dem Typ, nur die Größe unterscheidet sich
        assertEquals(klein.size, gross.size)
        val zurueck = assertIs<Inhalt.Anhang>(Inhalt.lesen(gross))
        assertEquals(Anhangsverschluesselung.MAX_GROESSE_ALT + 1, zurueck.verweis.groesse)
    }

    @Test
    fun alleArtenKommenUnveraendertZurueck() {
        val verweis = Anhangsverweis("abc_123", ByteArray(64) { it.toByte() }, ByteArray(32) { 7 }, 1234, "audio/ogg", "Sprachnachricht.ogg", 4200)
        val anhang = assertIs<Inhalt.Anhang>(Inhalt.lesen(Inhalt.Anhang(kennung, 5, verweis, "Hör mal", mia).zuBytes()))
        assertEquals("abc_123", anhang.verweis.ablage)
        assertContentEquals(verweis.schluessel, anhang.verweis.schluessel)
        assertContentEquals(verweis.pruefsumme, anhang.verweis.pruefsumme)
        assertEquals(1234, anhang.verweis.groesse)
        assertEquals("audio/ogg", anhang.verweis.art)
        assertEquals("Sprachnachricht.ogg", anhang.verweis.name)
        assertEquals(4200, anhang.verweis.dauerMs)
        assertEquals("Hör mal", anhang.text)
        assertEquals(mia, anhang.kopieFuer)

        val andere = Nachrichtenkennung.neu()
        val bestaetigung = assertIs<Inhalt.Bestaetigung>(
            Inhalt.lesen(Inhalt.Bestaetigung(kennung, 6, Bestaetigungsart.GELESEN, listOf(kennung, andere)).zuBytes()),
        )
        assertEquals(Bestaetigungsart.GELESEN, bestaetigung.art)
        assertEquals(listOf(kennung, andere), bestaetigung.nachrichten)
        // Seit dem Paket „Angehört“: Art 3 für abgespielte Sprachnachrichten.
        val angehoert = assertIs<Inhalt.Bestaetigung>(Inhalt.lesen(Inhalt.Bestaetigung(kennung, 7, Bestaetigungsart.ANGEHOERT, listOf(andere)).zuBytes()))
        assertEquals(Bestaetigungsart.ANGEHOERT, angehoert.art)
        assertEquals(3, Bestaetigungsart.ANGEHOERT.zahl)
    }

    @Test
    fun gruppentextHatFestesFormat() {
        // Version 2 (seit M8b): nach dem Gespräch der Kopie die Gruppe. Ohne Gruppe bleibt es Version 1.
        val gruppe = "11111111-2222-4333-8444-555555555555"
        val erwartet = hex(
            "02 01 000102030405060708090a0b0c0d0e0f 0102030405060708 00 00000024" +
                gruppe.encodeToByteArray().joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') } +
                " 00000005 48616c6c6f",
        )
        val inhalt = Inhalt.Text(kennung, 0x0102030405060708, "Hallo", gruppe = gruppe)
        assertContentEquals(erwartet, inhalt.zuBytes())
        val gelesen = assertIs<Inhalt.Text>(Inhalt.lesen(erwartet))
        assertEquals(gruppe, gelesen.gruppe)
        assertNull(gelesen.kopieFuer)
        // Die Kopie an eigene Geräte nennt die Gruppe als Gespräch, eine andere nicht.
        assertEquals(gruppe, assertIs<Inhalt.Text>(Inhalt.lesen(Inhalt.Text(kennung, 1, "x", gruppe, gruppe).zuBytes())).kopieFuer)
        assertFailsWith<IllegalArgumentException> { Inhalt.Text(kennung, 1, "x", mia, gruppe) }
    }

    @Test
    fun gruppenartenKommenUnveraendertZurueck() {
        val gruppe = "11111111-2222-4333-8444-555555555555"
        val alex = "0b6f3c1e-7d2a-4f5b-8c9d-0123456789ab"
        val mitglieder = listOf(
            Gruppenmitglied(alex, "Alex", ByteArray(33) { 5 }, ByteArray(32) { 6 }),
            Gruppenmitglied(mia, "Mia", null, null),
        )
        val stand = assertIs<Inhalt.Gruppenstand>(Inhalt.lesen(Inhalt.Gruppenstand(kennung, 7, gruppe, 3, "Familie", alex, mitglieder).zuBytes()))
        assertEquals(gruppe, stand.gruppe)
        assertEquals(3, stand.fassung)
        assertEquals("Familie", stand.name)
        assertEquals(alex, stand.ersteller)
        assertEquals(listOf(alex, mia), stand.mitglieder.map { it.konto })
        assertEquals(listOf("Alex", "Mia"), stand.mitglieder.map { it.name })
        assertContentEquals(ByteArray(33) { 5 }, stand.mitglieder[0].identitaet)
        assertContentEquals(ByteArray(32) { 6 }, stand.mitglieder[0].profil)
        assertNull(stand.mitglieder[1].identitaet)
        assertNull(stand.mitglieder[1].profil)
        assertFalse("Alex" in stand.mitglieder[0].toString())

        val sk = assertIs<Inhalt.Senderschluessel>(Inhalt.lesen(Inhalt.Senderschluessel(kennung, 8, gruppe, byteArrayOf(1, 2, 3)).zuBytes()))
        assertContentEquals(byteArrayOf(1, 2, 3), sk.verteilung)
        assertEquals(gruppe, assertIs<Inhalt.Austritt>(Inhalt.lesen(Inhalt.Austritt(kennung, 9, gruppe).zuBytes())).gruppe)
        assertIs<Inhalt.SchluesselAnfordern>(Inhalt.lesen(Inhalt.SchluesselAnfordern(kennung, 10).zuBytes()))
        val bestaetigung = assertIs<Inhalt.Bestaetigung>(
            Inhalt.lesen(Inhalt.Bestaetigung(kennung, 11, Bestaetigungsart.ANGEKOMMEN, listOf(kennung), gruppe = gruppe).zuBytes()),
        )
        assertEquals(gruppe, bestaetigung.gruppe)

        // Stand ohne Ersteller, mit nur einem Mitglied oder doppeltem Mitglied gibt es nicht.
        assertFailsWith<IllegalArgumentException> { Inhalt.Gruppenstand(kennung, 1, gruppe, 1, "X", alex, listOf(mitglieder[1], mitglieder[1])) }
        assertFailsWith<IllegalArgumentException> { Inhalt.Gruppenstand(kennung, 1, gruppe, 1, "X", alex, mitglieder.take(1)) }
        assertFailsWith<IllegalArgumentException> { Inhalt.Gruppenstand(kennung, 1, gruppe, 0, "X", alex, mitglieder) }
        // Verwalter (Paket „Gruppen verwalten“): kein Verwalter außerhalb der Mitglieder, keiner doppelt, nie leer.
        assertFailsWith<IllegalArgumentException> { Inhalt.Gruppenstand(kennung, 1, gruppe, 1, "X", alex, mitglieder, listOf(lina)) }
        assertFailsWith<IllegalArgumentException> { Inhalt.Gruppenstand(kennung, 1, gruppe, 1, "X", alex, mitglieder, listOf(mia, mia)) }
        assertFailsWith<IllegalArgumentException> { Inhalt.Gruppenstand(kennung, 1, gruppe, 1, "X", alex, mitglieder, emptyList()) }
        // Gruppenarten ohne Gruppe (Version 1) und Vorstellungen mit Gruppe lehnt das Lesen ab.
        val ohneGruppe = Schreiber().byte(1).byte(7).roh(kennung.bytes).lang(1).byte(0).fertig()
        erwarteFehler(Fehlerart.UNGUELTIG) { Inhalt.lesen(ohneGruppe) }
        val anfordernMitGruppe = Schreiber().byte(2).byte(8).roh(kennung.bytes).lang(1).byte(0).text(gruppe).fertig()
        erwarteFehler(Fehlerart.UNGUELTIG) { Inhalt.lesen(anfordernMitGruppe) }
    }

    @Test
    fun anrufsignalHatFestesFormat() {
        // Seit M9a, Typ 9: Anruf (8 Bytes), Art, Video, Art des Auflegens, Gerät, Zielgerät (0 = alle), Anzahl, Daten.
        val erwartet = hex(
            "01 09 000102030405060708090a0b0c0d0e0f 0102030405060708 00" +
                " 1122334455667788 01 01 00 00 00 00000001 00000003 aabbcc",
        )
        val inhalt = Inhalt.Anruf(kennung, 0x0102030405060708, Anrufsignal(0x1122334455667788, Anrufart.ANGEBOT, listOf(hex("aabbcc")), video = true))
        assertContentEquals(erwartet, inhalt.zuBytes())
        val gelesen = assertIs<Inhalt.Anruf>(Inhalt.lesen(erwartet)).signal
        assertEquals(0x1122334455667788, gelesen.anruf)
        assertEquals(Anrufart.ANGEBOT, gelesen.art)
        assertTrue(gelesen.video)
        assertNull(gelesen.ziel)
        assertContentEquals(hex("aabbcc"), gelesen.daten.single())
        assertEquals("Anrufsignal(ANGEBOT)", gelesen.toString())

        val auflegen = assertIs<Inhalt.Anruf>(
            Inhalt.lesen(Inhalt.Anruf(kennung, 2, Anrufsignal(-5, Anrufart.AUFLEGEN, auflegen = 2, geraet = 3, ziel = 4)).zuBytes()),
        ).signal
        assertEquals(-5, auflegen.anruf)
        assertEquals(2, auflegen.auflegen)
        assertEquals(3, auflegen.geraet)
        assertEquals(4, auflegen.ziel)
        assertEquals(emptyList(), auflegen.daten)
        val ice = assertIs<Inhalt.Anruf>(Inhalt.lesen(Inhalt.Anruf(kennung, 3, Anrufsignal(7, Anrufart.ICE, listOf(byteArrayOf(1), byteArrayOf(2, 3)))).zuBytes())).signal
        assertEquals(listOf(listOf<Byte>(1), listOf<Byte>(2, 3)), ice.daten.map { it.toList() })
        assertIs<Inhalt.Anruf>(Inhalt.lesen(Inhalt.Anruf(kennung, 4, Anrufsignal(7, Anrufart.BESETZT)).zuBytes()))
        assertIs<Inhalt.Anruf>(Inhalt.lesen(Inhalt.Anruf(kennung, 5, Anrufsignal(7, Anrufart.ANTWORT, listOf(byteArrayOf(9)))).zuBytes()))
    }

    @Test
    fun falscheAnrufsignaleWerdenAbgelehnt() {
        // Angebot und Antwort genau ein Stück, ICE mindestens eins, Auflegen und Besetzt keins, Video nur beim Angebot.
        assertFailsWith<IllegalArgumentException> { Anrufsignal(1, Anrufart.ANGEBOT) }
        assertFailsWith<IllegalArgumentException> { Anrufsignal(1, Anrufart.ANTWORT, listOf(byteArrayOf(1), byteArrayOf(2))) }
        assertFailsWith<IllegalArgumentException> { Anrufsignal(1, Anrufart.ICE) }
        assertFailsWith<IllegalArgumentException> { Anrufsignal(1, Anrufart.ICE, List(Anrufsignal.MAX_ICE + 1) { byteArrayOf(1) }) }
        assertFailsWith<IllegalArgumentException> { Anrufsignal(1, Anrufart.BESETZT, listOf(byteArrayOf(1))) }
        assertFailsWith<IllegalArgumentException> { Anrufsignal(1, Anrufart.ANTWORT, listOf(byteArrayOf(1)), video = true) }
        assertFailsWith<IllegalArgumentException> { Anrufsignal(1, Anrufart.ANGEBOT, listOf(ByteArray(0))) }
        assertFailsWith<IllegalArgumentException> { Anrufsignal(1, Anrufart.ANGEBOT, listOf(ByteArray(Anrufsignal.MAX_DATEN + 1))) }
        assertFailsWith<IllegalArgumentException> { Anrufsignal(1, Anrufart.BESETZT, auflegen = 1) }
        assertFailsWith<IllegalArgumentException> { Anrufsignal(1, Anrufart.AUFLEGEN, geraet = 128) }
        assertFailsWith<IllegalArgumentException> { Anrufsignal(1, Anrufart.BESETZT, ziel = 0) }

        val gut = Inhalt.Anruf(kennung, 1, Anrufsignal(7, Anrufart.BESETZT)).zuBytes()
        // unbekannte Art, Video als 2. Was hinten übrig ist, übergeht die App seit dem Paket „Verträglichkeit“.
        erwarteFehler(Fehlerart.UNGUELTIG) { Inhalt.lesen(gut.copyOf().also { it[35] = 6 }) }
        erwarteFehler(Fehlerart.UNGUELTIG) { Inhalt.lesen(gut.copyOf().also { it[36] = 2 }) }
        assertIs<Inhalt.Anruf>(Inhalt.lesen(gut + 0))
        // Besetzt mit Daten, als Kopie an eigene Geräte und in einer Gruppe gibt es nicht.
        erwarteFehler(Fehlerart.UNGUELTIG) { Inhalt.lesen(gut.copyOf(gut.size - 4) + hex("00000001 00000001 01")) }
        val kopie = Schreiber().byte(1).byte(9).roh(kennung.bytes).lang(1).byte(1).text(mia).roh(gut.copyOfRange(27, gut.size)).fertig()
        erwarteFehler(Fehlerart.UNGUELTIG) { Inhalt.lesen(kopie) }
        val gruppe = Schreiber().byte(2).byte(9).roh(kennung.bytes).lang(1).byte(0).text(mia).roh(gut.copyOfRange(27, gut.size)).fertig()
        erwarteFehler(Fehlerart.UNGUELTIG) { Inhalt.lesen(gruppe) }
    }

    @Test
    fun kaputteDatenWerdenAbgelehnt() {
        val gut = Inhalt.Text(kennung, 1, "Hallo").zuBytes()
        erwarteFehler(Fehlerart.UNGUELTIG) { Inhalt.lesen(gut.copyOf(gut.size - 1)) }
        // Neuere Version und unbekannter Typ sind seit dem Paket „Verträglichkeit“ nicht kaputt (VertraeglichkeitTest).
        assertIs<Inhalt.Unbekannt>(Inhalt.lesen(gut.copyOf().also { it[0] = 3 }))
        erwarteFehler(Fehlerart.UNGUELTIG) { Inhalt.lesen(gut.copyOf().also { it[0] = 0 }) }
        erwarteFehler(Fehlerart.UNGUELTIG) { Inhalt.lesen(gut.copyOf().also { it[0] = 0x80.toByte() }) }
        assertIs<Inhalt.Unbekannt>(Inhalt.lesen(gut.copyOf().also { it[1] = 99 }))
        // ungültiges UTF-8 wird nicht ersetzt, sondern abgelehnt
        erwarteFehler(Fehlerart.UNGUELTIG) { Inhalt.lesen(gut.copyOf().also { it[it.size - 1] = 0xFF.toByte() }) }
        // Gespräch, das keine Kontokennung ist
        val falscheKopie = Schreiber().byte(1).byte(1).roh(kennung.bytes).lang(1).byte(1).text("x".repeat(36)).text("a").fertig()
        erwarteFehler(Fehlerart.UNGUELTIG) { Inhalt.lesen(falscheKopie) }
        // Länge größer als der Rest
        erwarteFehler(Fehlerart.UNGUELTIG) { Inhalt.lesen(gut.copyOf().also { it[27] = 0x7F }) }
        erwarteFehler(Fehlerart.UNGUELTIG) { Inhalt.lesen(ByteArray(0)) }
    }

    @Test
    fun polsterungWieBeiSignal() {
        assertEquals(160, Polsterung.anfuegen(ByteArray(0)).size)
        assertEquals(160, Polsterung.anfuegen(ByteArray(159)).size)
        assertEquals(320, Polsterung.anfuegen(ByteArray(160)).size)
        val daten = byteArrayOf(1, 0, 2, 0)
        val gepolstert = Polsterung.anfuegen(daten)
        assertEquals(0x80.toByte(), gepolstert[4])
        assertContentEquals(daten, Polsterung.entfernen(gepolstert))
        erwarteFehler(Fehlerart.UNGUELTIG) { Polsterung.entfernen(ByteArray(160)) }
        erwarteFehler(Fehlerart.UNGUELTIG) { Polsterung.entfernen(gepolstert.copyOf().also { it[4] = 1 }) }
    }

    /** Paket „Personen am PC“: Das Handy sagt dem PC, wie das Konto heißt (Typ 71). */
    @Test
    fun kontonameHatFestesFormat() {
        val profil = "202122232425262728292a2b2c2d2e2f303132333435363738393a3b3c3d3e3f"
        val erwartet = hex("0147000102030405060708090a0b0c0d0e0f000000000000006400000000034d6961$profil")
        val fest = Nachrichtenkennung(hex("000102030405060708090a0b0c0d0e0f"))
        assertContentEquals(erwartet, Inhalt.Kontoname(fest, 100, "Mia", hex(profil)).zuBytes())
        val gelesen = assertIs<Inhalt.Kontoname>(Inhalt.lesen(erwartet))
        assertEquals("Mia", gelesen.name)
        assertContentEquals(hex(profil), gelesen.profil)
        assertEquals(100, gelesen.zeit)
        assertFalse("Mia" in gelesen.toString())
        // Leer, ohne ganzen Profilschlüssel oder als Kopie für ein Gespräch gibt es ihn nicht.
        erwarteFehler(Fehlerart.UNGUELTIG) { Inhalt.lesen(hex("0147000102030405060708090a0b0c0d0e0f00000000000000640000000000$profil")) }
        erwarteFehler(Fehlerart.UNGUELTIG) { Inhalt.lesen(erwartet.copyOf(erwartet.size - 1)) }
        erwarteFehler(Fehlerart.UNGUELTIG) { Inhalt.lesen(hex("0147000102030405060708090a0b0c0d0e0f0000000000000064" + "01" + "00000004" + "61626364" + "00000003" + "4d6961" + profil)) }
        // Die Bitte darum (Typ 72) hat nur den Kopf.
        val bitte = hex("0148000102030405060708090a0b0c0d0e0f000000000000006400")
        assertContentEquals(bitte, Inhalt.KontonameAnfordern(fest, 100).zuBytes())
        assertIs<Inhalt.KontonameAnfordern>(Inhalt.lesen(bitte))
    }

    @Test
    fun geraeteloeschungHatFestesFormat() {
        val fest = Nachrichtenkennung(hex("000102030405060708090a0b0c0d0e0f"))
        // Typ 75, nur der Kopf.
        val auftrag = hex("014b000102030405060708090a0b0c0d0e0f000000000000006400")
        assertContentEquals(auftrag, Inhalt.Geraeteloeschung(fest, 100).zuBytes())
        assertEquals(fest, assertIs<Inhalt.Geraeteloeschung>(Inhalt.lesen(auftrag)).kennung)
        // Für ein Gespräch gibt es ihn nicht, und dahinter darf nur stehen, was spätere Fassungen anhängen.
        val kopie = Schreiber().text("0b6f3c1e-7d2a-4f5b-8c9d-0123456789ab").fertig()
        erwarteFehler(Fehlerart.UNGUELTIG) { Inhalt.lesen(auftrag.copyOf(auftrag.size - 1) + byteArrayOf(1) + kopie) }
    }

    @Test
    fun kontaktweitergabeHatFestesFormat() {
        val an = "0b6f3c1e-7d2a-4f5b-8c9d-0123456789ab"
        val wen = "5f0c7a3e-2b1d-4c8e-9a6f-0123456789ab"
        val fest = Nachrichtenkennung(hex("000102030405060708090a0b0c0d0e0f"))
        val kopf = "0149000102030405060708090a0b0c0d0e0f0000000000000064"
        val rumpf = "00000024" + asciiHex(an) + "00000024" + asciiHex(wen) + "000000034d6961"
        val erwartet = hex(kopf + "00" + rumpf)
        assertContentEquals(erwartet, Inhalt.Kontaktweitergabe(fest, 100, an, wen, "Mia").zuBytes())
        val gelesen = assertIs<Inhalt.Kontaktweitergabe>(Inhalt.lesen(erwartet))
        assertEquals(listOf(an, wen, "Mia"), listOf(gelesen.an, gelesen.wen, gelesen.name))
        assertFalse("Mia" in gelesen.toString())
        // Kein Konto, abgeschnitten oder als Kopie für ein Gespräch: ungültig.
        erwarteFehler(Fehlerart.UNGUELTIG) { Inhalt.lesen(hex(kopf + "00" + rumpf.replaceFirst(asciiHex(an), asciiHex("x".repeat(36))))) }
        erwarteFehler(Fehlerart.UNGUELTIG) { Inhalt.lesen(erwartet.copyOf(erwartet.size - 1)) }
        erwarteFehler(Fehlerart.UNGUELTIG) { Inhalt.lesen(hex(kopf + "01" + "00000024" + asciiHex(an) + rumpf)) }
    }

    @Test
    fun zustellstandHatFestesFormat() {
        val gruppe = "7a1b2c3d-4e5f-4a6b-8c7d-0123456789ab"
        val a = "0b6f3c1e-7d2a-4f5b-8c9d-0123456789ab"
        val b = "5f0c7a3e-2b1d-4c8e-9a6f-0123456789ab"
        val fest = Nachrichtenkennung(hex("000102030405060708090a0b0c0d0e0f"))
        val ziel = "0f0e0d0c0b0a09080706050403020100"
        val gut = Inhalt.Zustellstand(fest, 100, Nachrichtenkennung(hex(ziel)), mapOf(b to false, a to true), gruppe).zuBytes()
        val ende = hex(ziel + "00000002" + "00000024" + asciiHex(a) + "01" + "00000024" + asciiHex(b) + "00")
        assertEquals(74, gut[1].toInt())
        assertContentEquals(ende, gut.copyOfRange(gut.size - ende.size, gut.size))
        val gelesen = assertIs<Inhalt.Zustellstand>(Inhalt.lesen(gut))
        assertEquals(mapOf(a to true, b to false), gelesen.mitglieder)
        assertEquals(gruppe, gelesen.gruppe)
        // Abgeschnitten, falscher Wert, kein Mitglied: ungültig.
        erwarteFehler(Fehlerart.UNGUELTIG) { Inhalt.lesen(gut.copyOf(gut.size - 1)) }
        erwarteFehler(Fehlerart.UNGUELTIG) { Inhalt.lesen(gut.copyOf().also { it[it.size - 1] = 2 }) }
        erwarteFehler(Fehlerart.UNGUELTIG) { Inhalt.lesen(gut.copyOf(gut.size - ende.size) + hex(ziel + "00000000")) }
    }

    @Test
    fun toStringZeigtKeinenInhalt() {
        assertFalse("geheim" in Inhalt.Text(kennung, 1, "geheim").toString())
        val verweis = Anhangsverweis("a", ByteArray(64) { 0x5A }, ByteArray(32), 1, "image/jpeg")
        assertFalse("5a5a" in verweis.toString().lowercase())
        assertFalse("ZZZZ" in verweis.toString())
    }

    @Test
    fun gruppenstandMitVerwalternIstTyp12() {
        val gruppe = "11111111-2222-4333-8444-555555555555"
        val alex = "0b6f3c1e-7d2a-4f5b-8c9d-0123456789ab"
        val mitglieder = listOf(Gruppenmitglied(alex, "J", null, null), Gruppenmitglied(mia, "V", null, null))
        // Nur der Ersteller verwaltet: Typ 5 wie bisher, Bytes ohne Liste, ältere App-Fassungen lesen ihn.
        val alt = Inhalt.Gruppenstand(kennung, 7, gruppe, 3, "F", alex, mitglieder)
        val kopf = { typ: Int ->
            Schreiber().byte(2).byte(typ).roh(kennung.bytes).lang(7).byte(0).text(gruppe).lang(3).text("F").text(alex).zahl(2)
                .text(alex).text("J").byte(0).byte(0).text(mia).text("V").byte(0).byte(0)
        }
        assertContentEquals(kopf(5).fertig(), alt.zuBytes())
        assertEquals(listOf(alex), assertIs<Inhalt.Gruppenstand>(Inhalt.lesen(alt.zuBytes())).verwalter)

        // Weitere Verwalter: Typ 12, dahinter Anzahl und Konten der Verwalter.
        val neu = Inhalt.Gruppenstand(kennung, 7, gruppe, 3, "F", alex, mitglieder, listOf(alex, mia))
        val erwartet = kopf(12).zahl(2).text(alex).text(mia).fertig()
        assertContentEquals(erwartet, neu.zuBytes())
        assertEquals(listOf(alex, mia), assertIs<Inhalt.Gruppenstand>(Inhalt.lesen(erwartet)).verwalter)

        // Ersteller ausgetreten, Mia verwaltet: geht nur als Typ 12.
        val ohne = listOf(Gruppenmitglied(mia, "V", null, null), Gruppenmitglied(lina, "L", null, null))
        val weiter = Inhalt.Gruppenstand(kennung, 7, gruppe, 4, "F", alex, ohne, listOf(mia))
        assertEquals(listOf(mia), assertIs<Inhalt.Gruppenstand>(Inhalt.lesen(weiter.zuBytes())).verwalter)

        // Typ 12 mit nur dem Ersteller, leerer Liste, Fremden oder Rest gilt nicht (der Stand bleibt streng).
        erwarteFehler(Fehlerart.UNGUELTIG) { Inhalt.lesen(kopf(12).zahl(1).text(alex).fertig()) }
        erwarteFehler(Fehlerart.UNGUELTIG) { Inhalt.lesen(kopf(12).zahl(0).fertig()) }
        erwarteFehler(Fehlerart.UNGUELTIG) { Inhalt.lesen(kopf(12).zahl(1).text(lina).fertig()) }
        erwarteFehler(Fehlerart.UNGUELTIG) { Inhalt.lesen(kopf(12).zahl(1).text(mia).byte(0).fertig()) }
    }
}
