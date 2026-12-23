package de.m3n5ch.rohrpost.kern

import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull

// Einladungscode und Vorstellung sind eigene Formate von Rohrpost (seit M5). Die Testvektoren sind von Hand aus
// der Beschreibung in Einladungscode.kt und Inhalt.kt gebaut und halten die Formate fest.
class EinladungscodeTest {
    private val alex = "0b6f3c1e-7d2a-4f5b-8c9d-0123456789ab"
    private val einladung = hex("000102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f")
    private val kennung = Nachrichtenkennung(hex("000102030405060708090a0b0c0d0e0f"))
    private val identitaet = ByteArray(33) { (0x05 + it).toByte() }
    private val beleg = ByteArray(32) { (0xa0 + it).toByte() }

    // Seit dem Paket „Schlüssel prüfen“: Version 4 mit Identitätsschlüssel und Beleg
    private val vektor = hex(
        "04" +
            "00000018" + "68747470733a2f2f706f73742e6578616d706c652e6f7267" + // https://post.example.org
            "000102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f" +
            "00000024" + "30623666336331652d376432612d346635622d386339642d303132333435363738396162" +
            "00000004" + "416c6578" + // Alex
            "05060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f202122232425" +
            "a0a1a2a3a4a5a6a7a8a9aaabacadaeafb0b1b2b3b4b5b6b7b8b9babbbcbdbebf",
    )

    private fun code(server: String = "https://post.example.org", ersatz: Boolean = false) =
        Einladungscode(server, einladung, alex, "Alex", identitaet, beleg, ersatz)

    @Test
    fun einladungscodeHatFestesFormat() {
        val code = code()
        val text = code.zuText()
        assertEquals("rohrpost:" + Base64.getUrlEncoder().withoutPadding().encodeToString(vektor), text)
        val gelesen = Einladungscode.lesen(text)
        assertEquals("https://post.example.org", gelesen.server)
        assertContentEquals(einladung, gelesen.einladung)
        assertEquals(alex, gelesen.konto)
        assertEquals("Alex", gelesen.name)
        assertContentEquals(identitaet, gelesen.identitaet)
        assertContentEquals(beleg, gelesen.beleg)
        assertFalse(gelesen.ersatz)
        assertEquals("Einladungscode", gelesen.toString())
    }

    @Test
    fun ersatzeinladungHatVersionFuenf() {
        // Seit M7b eigene Version, seit dem Paket „Schlüssel prüfen“ gleiche Felder wie Version 4, nur 05 vorn
        val code = code(ersatz = true)
        val erwartet = vektor.copyOf().also { it[0] = 5 }
        val text = code.zuText()
        assertEquals("rohrpost:" + Base64.getUrlEncoder().withoutPadding().encodeToString(erwartet), text)
        val gelesen = Einladungscode.lesen(text)
        assertTrue(gelesen.ersatz)
        assertContentEquals(einladung, gelesen.einladung)
        assertContentEquals(identitaet, gelesen.identitaet)
        assertContentEquals(beleg, gelesen.beleg)
        assertEquals("Alex", gelesen.name)
    }

    @Test
    fun einladungscodeLiestStreng() {
        val gut = Base64.getUrlEncoder().withoutPadding().encodeToString(vektor)
        erwarteFehler(Fehlerart.UNGUELTIG) { Einladungscode.lesen(gut) }
        erwarteFehler(Fehlerart.UNGUELTIG) { Einladungscode.lesen("rohrpost:$gut=") }
        erwarteFehler(Fehlerart.UNGUELTIG) { Einladungscode.lesen("rohrpost:" + Base64.getUrlEncoder().withoutPadding().encodeToString(vektor + 0)) }
        erwarteFehler(Fehlerart.UNGUELTIG) { Einladungscode.lesen("rohrpost:" + Base64.getUrlEncoder().withoutPadding().encodeToString(vektor.copyOf(40))) }
        erwarteFehler(Fehlerart.UNGUELTIG) { Einladungscode.lesen("rohrpost:" + Base64.getUrlEncoder().withoutPadding().encodeToString(vektor.copyOf(vektor.size - 1))) }
        // Version 3 ist der Kontaktcode, 1 und 2 die alten Einladungen ohne Schlüssel, 0 und 6 gibt es nicht
        for (version in listOf<Byte>(0, 1, 2, 3, 6)) {
            erwarteFehler(Fehlerart.UNGUELTIG) {
                Einladungscode.lesen("rohrpost:" + Base64.getUrlEncoder().withoutPadding().encodeToString(vektor.copyOf().also { it[0] = version }))
            }
        }
        // Nur HTTPS, außer am eigenen Rechner
        for (server in listOf("http://post.example.org", "https://post.example.org/pfad", "https://a@post.example.org", "ftp://post.example.org")) {
            assertFailsWith<IllegalArgumentException> { code(server) }
        }
        code("http://127.0.0.1:8080")
        // Schlüssel und Beleg mit genau der richtigen Länge
        assertFailsWith<IllegalArgumentException> { Einladungscode("https://post.example.org", einladung, alex, "", ByteArray(32), beleg) }
        assertFailsWith<IllegalArgumentException> { Einladungscode("https://post.example.org", einladung, alex, "", identitaet, ByteArray(31)) }
    }

    @Test
    fun vorstellungHatFestesFormat() {
        val erwartet = hex(
            "01 04 000102030405060708090a0b0c0d0e0f 0102030405060708 00 00000003 4d6961 01" +
                "000102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f 00 00",
        )
        val inhalt = Inhalt.Vorstellung(kennung, 0x0102030405060708, "Mia", einladung)
        assertContentEquals(erwartet, inhalt.zuBytes())
        val gelesen = assertIs<Inhalt.Vorstellung>(Inhalt.lesen(erwartet))
        assertEquals("Mia", gelesen.name)
        assertContentEquals(einladung, gelesen.einladung)
        assertNull(gelesen.kopieFuer)

        val ohne = Inhalt.lesen(hex("01 04 000102030405060708090a0b0c0d0e0f 0000000000000001 00 00000000 00 00 00"))
        assertNull(assertIs<Inhalt.Vorstellung>(ohne).einladung)
        assertNull(assertIs<Inhalt.Vorstellung>(ohne).profil)
        assertFalse(assertIs<Inhalt.Vorstellung>(ohne).antwort)

        // Seit M8a: Profilschlüssel und Antwort (zurück vorgestellt)
        val profil = ByteArray(32) { (0x40 + it).toByte() }
        val mitProfil = hex(
            "01 04 000102030405060708090a0b0c0d0e0f 0000000000000002 00 00000003 4d6961 00 01" +
                "404142434445464748494a4b4c4d4e4f505152535455565758595a5b5c5d5e5f 01",
        )
        assertContentEquals(mitProfil, Inhalt.Vorstellung(kennung, 2, "Mia", null, profil, antwort = true).zuBytes())
        val gelesenMitProfil = assertIs<Inhalt.Vorstellung>(Inhalt.lesen(mitProfil))
        assertContentEquals(profil, gelesenMitProfil.profil)
        assertTrue(gelesenMitProfil.antwort)
        // Vor M8a geschrieben (ohne die beiden Felder), zu kurzer Profilschlüssel, falsche Kennzeichen: ungültig
        erwarteFehler(Fehlerart.UNGUELTIG) { Inhalt.lesen(hex("01 04 000102030405060708090a0b0c0d0e0f 0000000000000001 00 00000000 00")) }
        erwarteFehler(Fehlerart.UNGUELTIG) { Inhalt.lesen(hex("01 04 000102030405060708090a0b0c0d0e0f 0000000000000001 00 00000000 00 01 4041 00")) }
        erwarteFehler(Fehlerart.UNGUELTIG) { Inhalt.lesen(hex("01 04 000102030405060708090a0b0c0d0e0f 0000000000000001 00 00000000 00 02 00")) }
        erwarteFehler(Fehlerart.UNGUELTIG) { Inhalt.lesen(hex("01 04 000102030405060708090a0b0c0d0e0f 0000000000000001 00 00000000 00 00 02")) }
        // Eine Vorstellung geht nie an eigene Geräte
        erwarteFehler(Fehlerart.UNGUELTIG) {
            Inhalt.lesen(hex("01 04 000102030405060708090a0b0c0d0e0f 0000000000000001 01 00000024" + alex.encodeToByteArray().alsHex() + "00000000 00 00 00"))
        }
        erwarteFehler(Fehlerart.UNGUELTIG) { Inhalt.lesen(hex("01 04 000102030405060708090a0b0c0d0e0f 0000000000000001 00 00000000 02 00 00")) }
    }

    @Test
    fun kontaktcodeHatFestesFormat() {
        val identitaet = ByteArray(33) { (0x05 + it).toByte() }
        val profil = ByteArray(32) { (0x80 + it).toByte() }
        val server = "https://rohrpost.example"
        val erwartetBytes = hex(
            "03 00000018" + server.encodeToByteArray().alsHex() +
                "00000024" + alex.encodeToByteArray().alsHex() +
                "00000004 4c696e61" +
                "05060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f202122232425" +
                "808182838485868788898a8b8c8d8e8f909192939495969798999a9b9c9d9e9f",
        )
        val erwartet = "rohrpost:" + Base64.getUrlEncoder().withoutPadding().encodeToString(erwartetBytes)
        val code = Kontaktcode(server, alex, "Lina", identitaet, profil)
        assertEquals(erwartet, code.zuText())
        assertEquals("Kontaktcode", code.toString())
        val gelesen = Kontaktcode.lesen(erwartet)
        assertEquals(server, gelesen.server)
        assertEquals(alex, gelesen.konto)
        assertEquals("Lina", gelesen.name)
        assertContentEquals(identitaet, gelesen.identitaet)
        assertContentEquals(profil, gelesen.profil)

        // Kontaktcode und Einladung lassen sich unterscheiden, keiner liest den anderen.
        val einladung = Einladungscode(server, this.einladung, alex, "Alex", identitaet, beleg).zuText()
        assertTrue(Kontaktcode.istKontaktcode(erwartet))
        assertFalse(Kontaktcode.istKontaktcode(einladung))
        erwarteFehler(Fehlerart.UNGUELTIG) { Kontaktcode.lesen(einladung) }
        erwarteFehler(Fehlerart.UNGUELTIG) { Einladungscode.lesen(erwartet) }
        // Abgeschnitten, angehängt, falsche Zeichen
        val b64 = Base64.getUrlEncoder().withoutPadding()
        erwarteFehler(Fehlerart.UNGUELTIG) { Kontaktcode.lesen("rohrpost:" + b64.encodeToString(erwartetBytes.copyOf(erwartetBytes.size - 1))) }
        erwarteFehler(Fehlerart.UNGUELTIG) { Kontaktcode.lesen("rohrpost:" + b64.encodeToString(erwartetBytes + 0)) }
        erwarteFehler(Fehlerart.UNGUELTIG) { Kontaktcode.lesen("$erwartet=") }
        assertFailsWith<IllegalArgumentException> { Kontaktcode(server, "kein-konto", "", identitaet, profil) }
        assertFailsWith<IllegalArgumentException> { Kontaktcode(server, alex, "", ByteArray(32), profil) }
        assertFailsWith<IllegalArgumentException> { Kontaktcode("ftp://x", alex, "", identitaet, profil) }
    }
}
