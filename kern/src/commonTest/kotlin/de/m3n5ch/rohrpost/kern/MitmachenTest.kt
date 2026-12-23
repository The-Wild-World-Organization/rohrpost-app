package de.m3n5ch.rohrpost.kern

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

// Anfrage und Antwort beim Mitmachen sind eigene Formate von Rohrpost (Paket „Mitmachen“). Die Testvektoren sind
// von Hand aus der Beschreibung in Mitmachen.kt gebaut und halten die Formate fest. Versiegelt wird mit HPKE aus
// libsignal, das zufällig ist: Dafür prüft der Test Hin und Zurück und dass falsche Schlüssel und Zwecke scheitern.
class MitmachenTest {
    private val schluessel = ByteArray(33) { (0x05 + it).toByte() }

    private val anfrage = hex(
        "01" +
            "05060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f202122232425" +
            "00000004" + "4c697361" + // Lisa
            "00000010" + "6c697361406578616d706c652e6f7267", // lisa@example.org
    )

    private val antwort = hex("01" + "0000000d" + "726f6872706f73743a41414141") // rohrpost:AAAA

    @Test
    fun anfrageHatFestesFormat() {
        assertContentEquals(anfrage, Mitmachen.anfrageBytes(schluessel, "Lisa", "lisa@example.org"))
        val gelesen = Mitmachen.anfrageLesen(anfrage)
        assertContentEquals(schluessel, gelesen.antwortschluessel)
        assertEquals("Lisa", gelesen.name)
        assertEquals("lisa@example.org", gelesen.email)
    }

    // Seit 0.47 mit Mitmach-Wort hinten an, ohne Wort bleiben die Bytes wie oben.
    private val anfrageMitWort = anfrage + hex("00000005" + "426c617521") // Blau!

    @Test
    fun anfrageMitWortHatFestesFormat() {
        assertContentEquals(anfrage, Mitmachen.anfrageBytes(schluessel, "Lisa", "lisa@example.org", ""))
        assertContentEquals(anfrageMitWort, Mitmachen.anfrageBytes(schluessel, "Lisa", "lisa@example.org", "Blau!"))
        assertEquals("Blau!", Mitmachen.anfrageLesen(anfrageMitWort).wort)
        assertEquals("", Mitmachen.anfrageLesen(anfrage).wort)
        erwarteFehler(Fehlerart.UNGUELTIG) { Mitmachen.anfrageLesen(anfrageMitWort + byteArrayOf(0)) }
        assertFailsWith<IllegalArgumentException> { Mitmachen.anfrageBytes(schluessel, "Lisa", "", "x".repeat(Mitmachen.MAX_WORT + 1)) }
    }

    @Test
    fun wortVergleichIgnoriertGrossKleinUndLeerraum() {
        assertEquals("gelbe rohrpost", Mitmachen.wortNormal("  Gelbe \t ROHRPOST "))
        assertEquals("", Mitmachen.wortNormal("   "))
    }

    @Test
    fun pruefwertDesWortsHatFestesFormat() {
        // SHA-256 über "Rohrpost Mitmach-Wort 1" ‖ 00 ‖ "gelbe rohrpost"
        val erwartet = hex("da6ff657e10cd8f4fab4cca66e8bd8f65da02af59cf8d99b3a15c583eb157cf6")
        assertContentEquals(erwartet, Mitmachen.wortPruefwert("gelbe rohrpost"))
        assertContentEquals(erwartet, Mitmachen.wortPruefwert("  Gelbe   ROHRPOST "))
        // Ein „ü“ aus u und Pünktchen zählt wie das fertige Zeichen.
        assertContentEquals(Mitmachen.wortPruefwert("Gr\u00fcn"), Mitmachen.wortPruefwert("Gru\u0308n"))
    }

    @Test
    fun antwortHatFestesFormat() {
        assertContentEquals(antwort, Mitmachen.antwortBytes("rohrpost:AAAA"))
        assertEquals("rohrpost:AAAA", Mitmachen.antwortLesen(antwort))
    }

    @Test
    fun falscheVersionUndAngehaengteBytesBrechenAb() {
        erwarteFehler(Fehlerart.UNGUELTIG) { Mitmachen.anfrageLesen(anfrage.copyOf().also { it[0] = 2 }) }
        erwarteFehler(Fehlerart.UNGUELTIG) { Mitmachen.anfrageLesen(anfrage + byteArrayOf(0)) }
        erwarteFehler(Fehlerart.UNGUELTIG) { Mitmachen.antwortLesen(antwort + byteArrayOf(0)) }
        erwarteFehler(Fehlerart.UNGUELTIG) { Mitmachen.antwortLesen(antwort.copyOf(antwort.size - 1)) }
    }

    @Test
    fun zuLangerNameWirdNichtGeschrieben() {
        assertFailsWith<IllegalArgumentException> { Mitmachen.anfrageBytes(schluessel, "x".repeat(Inhalt.MAX_NAME + 1), "") }
        assertFailsWith<IllegalArgumentException> { Mitmachen.anfrageBytes(ByteArray(32), "Lisa", "") }
    }

    @Test
    fun versiegeltNurFuerDenRichtigenSchluesselUndZweck() {
        val alex = Mitmachen.schluesselpaar()
        val fremd = Mitmachen.schluesselpaar()
        assertEquals(33 + 32, alex.size)
        val chiffre = Mitmachen.versiegeln(Mitmachen.oeffentlich(alex), anfrage, Mitmachen.INFO_ANFRAGE)
        assertContentEquals(anfrage, Mitmachen.oeffnen(alex, chiffre, Mitmachen.INFO_ANFRAGE))
        erwarteFehler(Fehlerart.UNGUELTIG) { Mitmachen.oeffnen(fremd, chiffre, Mitmachen.INFO_ANFRAGE) }
        erwarteFehler(Fehlerart.UNGUELTIG) { Mitmachen.oeffnen(alex, chiffre, Mitmachen.INFO_ANTWORT) }
        val verfaelscht = chiffre.copyOf().also { it[it.size - 1] = (it[it.size - 1].toInt() xor 1).toByte() }
        erwarteFehler(Fehlerart.UNGUELTIG) { Mitmachen.oeffnen(alex, verfaelscht, Mitmachen.INFO_ANFRAGE) }
    }
}
