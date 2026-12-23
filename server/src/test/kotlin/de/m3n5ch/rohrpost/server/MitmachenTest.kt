package de.m3n5ch.rohrpost.server

import de.m3n5ch.rohrpost.kern.Brieftraeger
import de.m3n5ch.rohrpost.kern.Mitmachstand
import de.m3n5ch.rohrpost.kern.Netzfehler
import de.m3n5ch.rohrpost.kern.Netzfehlerart
import de.m3n5ch.rohrpost.kern.SpeicherAblage
import de.m3n5ch.rohrpost.kern.Vertrauen
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import java.net.ServerSocket
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Mitmachen ohne Einladungslink (Paket „Mitmachen“): Ein neues Handy bittet um Aufnahme, Alex’ Handy gibt frei,
 * das neue Handy richtet sich ein. Zwei Briefträger aus dem Kern gegen den echten Server. Alles synthetisch.
 */
class MitmachenTest {
    private val server = Testserver()
    private val port = ServerSocket(0).use { it.localPort }
    private val engine: EmbeddedServer<*, *> =
        embeddedServer(CIO, port = port, host = "127.0.0.1") { rohrpost(server.dienst) }.start(wait = false)
    private val adresse = "http://127.0.0.1:$port"
    private val offen = mutableListOf<Brieftraeger>()

    @AfterTest
    fun aufraeumen() {
        offen.forEach { it.beenden() }
        engine.stop(0, 0)
        server.beenden()
    }

    private fun alex(): Brieftraeger = Brieftraeger.einrichten(SpeicherAblage(), adresse, TESTCODE, "Alex")!!.also { offen += it }

    private fun warten(text: String, bedingung: () -> Boolean) {
        val ende = System.currentTimeMillis() + 10_000
        while (System.currentTimeMillis() < ende) {
            if (bedingung()) return
            Thread.sleep(20)
        }
        fail("Nicht eingetreten: $text")
    }

    @Test
    fun freigebenRichtetDasNeueHandyEin() {
        val alex = alex()
        alex.pushToken("push-token-alex-erfunden-0123")
        alex.anfrageschluesselAblegen()

        val ablage = SpeicherAblage()
        Brieftraeger.mitmachen(ablage, adresse, " Lisa ", "lisa@example.org")
        assertTrue(Brieftraeger.mitmachenOffen(ablage))
        assertEquals("Lisa", Brieftraeger.mitmachenName(ablage))
        assertIs<Mitmachstand.Wartet>(Brieftraeger.mitmachenAbholen(ablage))

        // Alex’ Handy wird geweckt, ohne Inhalt im Push
        warten("Push an Alex") { server.push.gesendet.any { it.first == "push-token-alex-erfunden-0123" && it.second == mapOf("m" to "1") } }

        // Der Server sieht weder Name noch E-Mail
        val gespeichert = server.dienst.speicher.anfragen(server.jetzt).single()
        assertFalse(String(gespeichert.daten, Charsets.ISO_8859_1).contains("Lisa"))
        assertFalse(String(gespeichert.daten, Charsets.ISO_8859_1).contains("example"))

        val anfrage = alex.anfragen().single()
        assertEquals("Lisa", anfrage.name)
        assertEquals("lisa@example.org", anfrage.email)
        alex.freigeben(anfrage)
        assertTrue(alex.anfragen().isEmpty())

        val fertig = assertIs<Mitmachstand.Fertig>(Brieftraeger.mitmachenAbholen(ablage, warten = true))
        val lisa = fertig.brieftraeger.also { offen += it }
        assertFalse(Brieftraeger.mitmachenOffen(ablage))
        assertEquals("Alex", lisa.verlauf.gespraech(alex.adresse.konto).name)
        // Wie nach einem Link: Der Schlüssel des Einladenden gilt nur ungeprüft
        assertEquals(Vertrauen.UNGEPRUEFT, lisa.vertrauen(alex.adresse.konto))

        assertTrue(lisa.zustellen())
        alex.abholen()
        assertEquals("Lisa", alex.verlauf.gespraech(lisa.adresse.konto).name)
        assertTrue(server.dienst.speicher.anfragen(server.jetzt).isEmpty())
    }

    @Test
    fun ablehnenVergisstDieAnfrage() {
        val alex = alex()
        alex.anfrageschluesselAblegen()
        val ablage = SpeicherAblage()
        Brieftraeger.mitmachen(ablage, adresse, "Unbekannt")
        alex.ablehnen(alex.anfragen().single())
        assertIs<Mitmachstand.Abgelehnt>(Brieftraeger.mitmachenAbholen(ablage))
        assertTrue(ablage.schluessel("").isEmpty())
        assertTrue(alex.anfragen().isEmpty())
    }

    @Test
    fun ohnePassendesMitmachWortNimmtDerServerKeineAnfrage() {
        val alex = alex()
        alex.anfrageschluesselAblegen()
        alex.mitmachWortSetzen("  Gelbe   Rohrpost ")
        assertEquals("Gelbe Rohrpost", alex.mitmachWort())
        val ohne = assertFailsWith<Netzfehler> { Brieftraeger.mitmachen(SpeicherAblage(), adresse, "Test User", "testuser@testdomain.com") }
        assertEquals(Netzfehlerart.WORT, ohne.art)
        val falsch = assertFailsWith<Netzfehler> { Brieftraeger.mitmachen(SpeicherAblage(), adresse, "Bob", "bob@example.com", "blau") }
        assertEquals(Netzfehlerart.WORT, falsch.art)
        val richtig = SpeicherAblage()
        Brieftraeger.mitmachen(richtig, adresse, "Lisa", "", "gelbe rohrpost")
        assertIs<Mitmachstand.Wartet>(Brieftraeger.mitmachenAbholen(richtig))
        assertEquals(listOf("Lisa"), alex.anfragen().map { it.name })
        assertEquals(listOf("Lisa"), alex.anfrageverlauf().map { it.name })
        // Ohne Wort kommt wieder jede Anfrage durch wie bis 0.46.
        alex.mitmachWortSetzen(" ")
        assertEquals(null, alex.mitmachWort())
        Brieftraeger.mitmachen(SpeicherAblage(), adresse, "Ohne Wort")
        assertEquals(setOf("Lisa", "Ohne Wort"), alex.anfragen().map { it.name }.toSet())
    }

    @Test
    fun dreiFalscheWoerterSperrenDieAdresseEineStunde() {
        val alex = alex()
        alex.anfrageschluesselAblegen()
        alex.mitmachWortSetzen("gelbe rohrpost")
        repeat(2) {
            assertEquals(Netzfehlerart.WORT, assertFailsWith<Netzfehler> { Brieftraeger.mitmachen(SpeicherAblage(), adresse, "Bob", "", "rot") }.art)
        }
        assertEquals(Netzfehlerart.SPAETER, assertFailsWith<Netzfehler> { Brieftraeger.mitmachen(SpeicherAblage(), adresse, "Bob", "", "grün") }.art)
        // Gesperrt hilft auch das richtige Wort nicht, bis die Stunde um ist.
        assertEquals(Netzfehlerart.SPAETER, assertFailsWith<Netzfehler> { Brieftraeger.mitmachen(SpeicherAblage(), adresse, "Lisa", "", "gelbe rohrpost") }.art)
        assertTrue(alex.anfragen().isEmpty())
    }

    @Test
    fun ohneSchluesselDesEigentuemersGehtKeineAnfrage() {
        alex()
        val ablage = SpeicherAblage()
        val fehler = assertFailsWith<Netzfehler> { Brieftraeger.mitmachen(ablage, adresse, "Lisa") }
        assertEquals(Netzfehlerart.UNBEKANNT, fehler.art)
        assertTrue(ablage.schluessel("").isEmpty())
    }

    @Test
    fun nurDerEigentuemerSiehtUndBeantwortetAnfragen() {
        val alex = alex()
        alex.anfrageschluesselAblegen()
        val ablage = SpeicherAblage()
        Brieftraeger.mitmachen(ablage, adresse, "Lisa")
        val lisa = assertIs<Mitmachstand.Fertig>(
            run {
                alex.freigeben(alex.anfragen().single())
                Brieftraeger.mitmachenAbholen(ablage)
            },
        ).brieftraeger.also { offen += it }
        val fehler = assertFailsWith<Netzfehler> { lisa.anfrageschluesselAblegen() }
        assertEquals(Netzfehlerart.ABGELEHNT, fehler.art)
    }

    @Test
    fun hoechstensZehnNeueAnfragenJeStunde() {
        val speicher = server.dienst.speicher
        repeat(Speicher.ANFRAGEN_JE_STUNDE) {
            assertTrue(speicher.anfrageAnlegen(ByteArray(32) { i -> (i + it).toByte() }, byteArrayOf(1), server.jetzt, server.jetzt + 1000))
        }
        assertFalse(speicher.anfrageAnlegen(ByteArray(32) { 99 }, byteArrayOf(1), server.jetzt, server.jetzt + 1000))
        assertTrue(speicher.anfrageAnlegen(ByteArray(32) { 98 }, byteArrayOf(1), server.jetzt + Speicher.STUNDE_MS, server.jetzt + Speicher.STUNDE_MS + 1000))
    }
}
