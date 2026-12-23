package de.m3n5ch.rohrpost.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

// Regeln des Selbstchecks „Zustellung prüfen“: welche Punkte rot, gelb oder grün sind und wann der Streifen kommt.
class SelbstcheckTest {
    private fun ampel(h: Hintergrund, push: Pushstand = Pushstand.ANGEMELDET): Map<Pruefpunkt, Ampel> =
        Selbstcheck.befunde(h, push).associate { it.punkt to it.ampel }

    @Test
    fun allesEingestelltIstGruenUndOhneStreifen() {
        val b = Selbstcheck.befunde(Hintergrund(), Pushstand.ANGEMELDET)
        assertEquals(Pruefpunkt.entries.toSet(), b.map { it.punkt }.toSet(), "jeder Punkt genau einmal")
        assertEquals(Pruefpunkt.entries.size, b.size)
        assertTrue(b.all { it.ampel == Ampel.OK })
        assertFalse(Selbstcheck.fehlt(b))
        assertFalse(Selbstcheck.streifen(b))
    }

    @Test
    fun wasNachrichtenAufhaeltIstRot() {
        val faelle = listOf(
            Hintergrund(benachrichtigungen = false) to Pruefpunkt.BENACHRICHTIGUNGEN,
            Hintergrund(kanalNachrichten = Kanalstufe.AUS) to Pruefpunkt.KANAL_NACHRICHTEN,
            Hintergrund(akku = false) to Pruefpunkt.AKKU,
            Hintergrund(eingeschraenkt = true) to Pruefpunkt.EINGESCHRAENKT,
            Hintergrund(hintergrunddaten = false) to Pruefpunkt.HINTERGRUNDDATEN,
        )
        for ((h, punkt) in faelle) {
            val a = ampel(h)
            assertEquals(Ampel.FEHLT, a[punkt], punkt.name)
            assertEquals(1, a.values.count { it != Ampel.OK }, "nur $punkt")
            assertTrue(Selbstcheck.streifen(Selbstcheck.befunde(h, Pushstand.ANGEMELDET)))
        }
    }

    @Test
    fun gescheiterteAnmeldungIstRotLaufendeGelb() {
        assertEquals(Ampel.FEHLT, ampel(Hintergrund(), Pushstand.WARTET)[Pruefpunkt.PUSH])
        assertTrue(Selbstcheck.streifen(Selbstcheck.befunde(Hintergrund(), Pushstand.WARTET)))
        // Gleich nach dem Einrichten läuft die Anmeldung noch: kein roter Streifen für Mia.
        for (p in listOf(Pushstand.MELDET, Pushstand.OHNE_FIREBASE)) {
            assertEquals(Ampel.WARNUNG, ampel(Hintergrund(), p)[Pruefpunkt.PUSH], p.name)
            assertFalse(Selbstcheck.streifen(Selbstcheck.befunde(Hintergrund(), p)), p.name)
        }
    }

    @Test
    fun anrufkanalAusIstRotAberOhneStreifen() {
        val b = Selbstcheck.befunde(Hintergrund(kanalAnrufe = Kanalstufe.AUS), Pushstand.ANGEMELDET)
        assertTrue(Selbstcheck.fehlt(b))
        assertFalse(Selbstcheck.streifen(b), "hält keine Nachricht auf")
    }

    @Test
    fun hinweiseSindGelbOhneStreifen() {
        val h = Hintergrund(
            kanalNachrichten = Kanalstufe.LEISE,
            kanalAnrufe = Kanalstufe.LEISE,
            vollbild = false,
            nichtStoeren = true,
        )
        val b = Selbstcheck.befunde(h, Pushstand.ANGEMELDET)
        val a = b.associate { it.punkt to it.ampel }
        assertEquals(Ampel.WARNUNG, a[Pruefpunkt.KANAL_NACHRICHTEN])
        assertEquals(Ampel.WARNUNG, a[Pruefpunkt.KANAL_ANRUFE])
        assertEquals(Ampel.WARNUNG, a[Pruefpunkt.VOLLBILD])
        assertEquals(Ampel.WARNUNG, a[Pruefpunkt.NICHT_STOEREN])
        assertFalse(Selbstcheck.fehlt(b))
    }

    @Test
    fun wichtigstesZuerst() {
        assertEquals(Pruefpunkt.BENACHRICHTIGUNGEN, Selbstcheck.befunde(Hintergrund(), Pushstand.ANGEMELDET).first().punkt)
    }
}
