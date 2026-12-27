package de.m3n5ch.rohrpost.kern

import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

// Link, Anfrage, Prüfwert und Zahl beim Zurückholen eines Kontos sind eigene Formate von Rohrpost. Die Testvektoren sind
// nach der Beschreibung in Rueckholen.kt außerhalb des Kerns gerechnet und halten die Formate fest.
class RueckholenTest {
    private val geheimnis = ByteArray(32) { it.toByte() }
    private val schluessel = ByteArray(33) { (0x05 + it).toByte() }
    private val geheimnisHex = "000102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f"
    private val schluesselHex = "05060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f202122232425"

    @Test
    fun anfrageHatFestesFormat() {
        val bytes = hex("01$geheimnisHex$schluesselHex")
        assertContentEquals(bytes, Rueckholen.anfrageBytes(geheimnis, schluessel))
        val gelesen = Rueckholen.anfrageLesen(bytes)
        assertContentEquals(geheimnis, gelesen.geheimnis)
        assertContentEquals(schluessel, gelesen.antwortschluessel)
        erwarteFehler(Fehlerart.UNGUELTIG) { Rueckholen.anfrageLesen(bytes + byteArrayOf(0)) }
        erwarteFehler(Fehlerart.UNGUELTIG) { Rueckholen.anfrageLesen(bytes.copyOf(bytes.size - 1)) }
        erwarteFehler(Fehlerart.UNGUELTIG) { Rueckholen.anfrageLesen(bytes.copyOf().also { it[0] = 2 }) }
    }

    @Test
    fun pruefwertUndZahlHabenFestesFormat() {
        // SHA-256 über "Rohrpost Rueckholen Link 1" ‖ 00 ‖ geheimnis
        assertContentEquals(hex("8faf6cfa5d8a0874673b6ff91fb14c3e1e90c10ce1c2b737f2e902719e9b21df"), Rueckholen.linkPruefwert(geheimnis))
        // SHA-256 über "Rohrpost Rueckholen Zahl 1" ‖ 00 ‖ geheimnis ‖ schlüssel beginnt mit 37c7967a1d073b81
        assertEquals("646785", Rueckholen.zahl(geheimnis, schluessel))
        // Immer sechs Stellen, auch wenn sie mit 0 anfängt
        assertTrue((0..200).all { i -> Rueckholen.zahl(geheimnis, schluessel.copyOf().also { it[1] = i.toByte() }).length == 6 })
    }

    @Test
    fun codeHatFestesFormatUndLiestStreng() {
        val oeffentlich = Mitmachen.oeffentlich(Mitmachen.schluesselpaar())
        val code = Rueckholcode("https://post.example.org", geheimnis, oeffentlich, "Alex")
        val bytes = hex("06" + "00000018") + "https://post.example.org".encodeToByteArray() + geheimnis + oeffentlich + hex("00000004") + "Alex".encodeToByteArray()
        val text = "rohrpost:" + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        assertEquals(text, code.zuText())
        val gelesen = Rueckholcode.lesen(text)
        assertEquals("https://post.example.org", gelesen.server)
        assertEquals("Alex", gelesen.name)
        assertContentEquals(geheimnis, gelesen.geheimnis)
        assertContentEquals(oeffentlich, gelesen.schluessel)
        assertEquals("Rueckholcode", code.toString())
        fun alsText(b: ByteArray) = "rohrpost:" + Base64.getUrlEncoder().withoutPadding().encodeToString(b)
        erwarteFehler(Fehlerart.UNGUELTIG) { Rueckholcode.lesen(alsText(bytes + byteArrayOf(0))) }
        erwarteFehler(Fehlerart.UNGUELTIG) { Rueckholcode.lesen(alsText(bytes.copyOf(bytes.size - 1))) }
        erwarteFehler(Fehlerart.UNGUELTIG) { Rueckholcode.lesen(alsText(bytes.copyOf().also { it[0] = 5 })) }
        // Eine Einladung ist kein Code zum Zurückholen und umgekehrt
        erwarteFehler(Fehlerart.UNGUELTIG) { Einladungscode.lesen(text) }
    }

    @Test
    fun linkGehtUnterDemWegDerEinladung() {
        val code = Rueckholcode("https://post.example.org", geheimnis, Mitmachen.oeffentlich(Mitmachen.schluesselpaar()), "Alex")
        val link = Weblink.rueckholung(code)
        assertTrue(link.startsWith("https://post.example.org/einladung#"))
        assertEquals(code.zuText(), Weblink.rueckholungLesen(link).zuText())
        assertFailsWith<Protokollfehler> { Weblink.rueckholungLesen(link.replace("post.example.org", "boese.example.org")) }
        assertFailsWith<Protokollfehler> { Weblink.einladungLesen(link) }
    }

    @Test
    fun gemerkterLinkHatFestesFormat() {
        val konto = "00000000-0000-4000-8000-000000000001"
        val bytes = Rueckholablage.bytes(Rueckholablage.Eintrag(konto, geheimnis, 0x0102030405060708, Rueckholablage.Stand.GEOEFFNET))
        assertContentEquals(hex("01" + "00000024") + konto.encodeToByteArray() + hex(geheimnisHex + "0102030405060708" + "01"), bytes)
        val e = Rueckholablage.lesen(bytes)
        assertEquals(konto, e.konto)
        assertContentEquals(geheimnis, e.geheimnis)
        assertEquals(0x0102030405060708, e.gueltigBis)
        assertEquals(Rueckholablage.Stand.GEOEFFNET, e.stand)
        fun mitStand(b: Int) = bytes.copyOf().also { it[it.size - 1] = b.toByte() }
        assertEquals(Rueckholablage.Stand.VERSCHICKT, Rueckholablage.lesen(mitStand(0)).stand)
        assertEquals(Rueckholablage.Stand.FREIGEGEBEN, Rueckholablage.lesen(mitStand(2)).stand)
        erwarteFehler(Fehlerart.UNGUELTIG) { Rueckholablage.lesen(mitStand(3)) }
        erwarteFehler(Fehlerart.UNGUELTIG) { Rueckholablage.lesen(bytes + byteArrayOf(0)) }
    }

    @Test
    fun aufraeumenVergisstNurAltes() {
        val links = Rueckholablage(SpeicherAblage())
        links.merken(1, Rueckholablage.Eintrag("a", geheimnis, 1_000, Rueckholablage.Stand.VERSCHICKT))
        links.aufraeumen(1_000 + Rueckholablage.ANFRAGE_MS)
        assertFalse(links.alle().isEmpty())
        links.aufraeumen(1_001 + Rueckholablage.ANFRAGE_MS)
        assertTrue(links.alle().isEmpty())
    }
}
