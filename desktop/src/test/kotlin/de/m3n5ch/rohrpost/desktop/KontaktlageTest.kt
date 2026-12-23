package de.m3n5ch.rohrpost.desktop

import de.m3n5ch.rohrpost.kern.Einladungscode
import de.m3n5ch.rohrpost.kern.Kontaktcode
import de.m3n5ch.rohrpost.kern.Kontaktstufe
import de.m3n5ch.rohrpost.kern.Kontaktvermerk
import de.m3n5ch.rohrpost.kern.Weblink
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

// Paket „Personen am PC“: Stand von Kontaktfrage und Kontaktkarte, Suchen und Prüfen eines Kontaktcodes. Erfundene Daten.
class KontaktlageTest {
    private val server = "https://post.example.org"
    private val ich = "00000000-0000-4000-8000-000000000001"
    private val anna = "00000000-0000-4000-8000-000000000002"
    private val schluessel = ByteArray(33) { if (it == 0) 5 else it.toByte() }
    private val code = Kontaktcode(server, anna, "Anna", schluessel, ByteArray(32) { it.toByte() })
    private val einladung = Einladungscode(server, ByteArray(32) { it.toByte() }, anna, "Anna", schluessel, ByteArray(32))

    private fun lage(
        frage: Boolean, eigene: Boolean, stufe: Kontaktstufe, ungesendet: Boolean = false, jetzt: Long = 50, code: Kontaktcode? = null,
        antwortbar: Boolean = false, schonDa: Boolean = false, server: String = this.server,
    ) = kontaktlage(frage, eigene, ungesendet, Kontaktvermerk(stufe, 100, null, code), jetzt, { kontaktPruefen(it, ich, server) }, { antwortbar }, { schonDa && it == anna })

    @Test
    fun frage() {
        assertEquals(Kontaktlage.FRAGE_OFFEN, lage(true, false, Kontaktstufe.OFFEN, antwortbar = true))
        assertEquals(Kontaktlage.FRAGE_VORBEI, lage(true, false, Kontaktstufe.OFFEN))
        assertEquals(Kontaktlage.FRAGE_JA, lage(true, false, Kontaktstufe.JA))
        assertEquals(Kontaktlage.FRAGE_NEIN, lage(true, false, Kontaktstufe.NEIN))
    }

    @Test
    fun eigeneKarte() {
        assertEquals(Kontaktlage.GEFRAGT, lage(false, true, Kontaktstufe.OFFEN))
        assertEquals(Kontaktlage.KEINE_ANTWORT, lage(false, true, Kontaktstufe.OFFEN, jetzt = 101))
        assertEquals(Kontaktlage.NICHT_GEFRAGT, lage(false, true, Kontaktstufe.OFFEN, ungesendet = true, jetzt = 101))
        assertEquals(Kontaktlage.GETEILT, lage(false, true, Kontaktstufe.JA, code = code))
        assertEquals(Kontaktlage.ABGELEHNT, lage(false, true, Kontaktstufe.NEIN))
    }

    @Test
    fun fremdeKarte() {
        assertEquals(Kontaktlage.HINZUFUEGEN, lage(false, false, Kontaktstufe.JA, code = code))
        assertEquals(Kontaktlage.SCHON_DA, lage(false, false, Kontaktstufe.JA, code = code, schonDa = true))
        assertEquals(Kontaktlage.NICHT_MOEGLICH, lage(false, false, Kontaktstufe.JA))
        assertEquals(Kontaktlage.NICHT_MOEGLICH, lage(false, false, Kontaktstufe.JA, code = code, server = "https://andere.example.org"))
    }

    @Test
    fun pruefen() {
        assertNull(kontaktPruefen(code, ich, server))
        assertEquals(Kontaktfehler.EIGENES, kontaktPruefen(code, anna, server))
        assertEquals(Kontaktfehler.ANDERER_SERVER, kontaktPruefen(code, ich, "https://andere.example.org"))
    }

    @Test
    fun findetLinkUndCodeAuchImSatz() {
        val link = Weblink.kontakt(code)
        for (text in listOf(link, code.zuText(), "  $link\n", "Hier bin ich: $link. Bis bald!", "Mein Code (${code.zuText()})")) {
            assertEquals(anna, kontaktFinden(text)?.konto, "nicht gefunden")
        }
    }

    @Test
    fun uebergehtEinladungenUndBeschaedigtes() {
        assertNull(kontaktFinden(""))
        assertNull(kontaktFinden("Hallo https://post.example.org/hilfe"))
        assertNull(kontaktFinden(einladung.zuText()))
        assertNull(kontaktFinden(Weblink.einladung(einladung)))
        assertNull(kontaktFinden(code.zuText().dropLast(6)))
        assertNull(kontaktFinden("x".repeat(5000) + " " + code.zuText()))
        // Nach einer Einladung darf noch ein Kontakt kommen.
        assertEquals(anna, kontaktFinden(Weblink.einladung(einladung) + " " + Weblink.kontakt(code))?.konto)
    }

    @Test
    fun saetzeOhneNamenBleibenLesbar() {
        for (lage in Kontaktlage.entries) assertTrue(kontaktsatz(lage, "", "Bernd").let { it.isNotBlank() && !it.startsWith(" ") && "  " !in it })
    }

    @Test
    fun keineDatenImToString() {
        val eigener = EigenerCode("Anna", code.zuText(), Weblink.kontakt(code)).toString()
        assertTrue("Anna" !in eigener && "rohrpost:" !in eigener && "#" !in eigener)
    }
}
