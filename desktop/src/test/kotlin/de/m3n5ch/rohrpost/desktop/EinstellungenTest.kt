package de.m3n5ch.rohrpost.desktop

import de.m3n5ch.rohrpost.kern.Ablage
import de.m3n5ch.rohrpost.kern.Feedeintrag
import de.m3n5ch.rohrpost.kern.Neuigkeiten
import de.m3n5ch.rohrpost.kern.SpeicherAblage
import java.io.IOException
import java.io.UncheckedIOException
import java.nio.file.Files
import java.time.Instant
import java.util.concurrent.Executor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Einstellungen, Neuigkeiten und Abmelden am PC, ohne Fenster und mit erfundenen Daten. */
class EinstellungenTest {
    private val sofort = Executor { it.run() }
    private val ablage = SpeicherAblage()
    private fun einstellungen(a: Ablage = ablage) = Einstellungen(a, faden = sofort)

    @Test
    fun abWerkGalerieUndNeuigkeitenAus() {
        val e = einstellungen()
        assertEquals(Groesse.MITTEL, e.groesse)
        assertTrue(e.linkvorschau)
        assertFalse(e.galerie)
        assertFalse(e.neuigkeiten)
    }

    @Test
    fun allesUeberlebtDenNeustart() {
        einstellungen().apply {
            groesseSetzen(Groesse.SEHR_GROSS)
            linkvorschauSetzen(false)
            galerieSetzen(true)
            neuigkeitenSetzen(true)
            projektZeigen("Beta", false)
            projektZeigen("Alpha", false)
            projektZeigen("Beta", true)
        }
        val e = einstellungen()
        assertEquals(Groesse.SEHR_GROSS, e.groesse)
        assertFalse(e.linkvorschau)
        assertTrue(e.galerie && e.neuigkeiten)
        assertEquals(setOf("Alpha"), e.ausgeblendet)
        e.galerieSetzen(false)
        assertFalse(einstellungen().galerie)
    }

    @Test
    fun derAlteSchalterDerLinkVorschauGiltWeiter() {
        ablage.schreiben("desktop/linkvorschau-aus", byteArrayOf(1))
        assertFalse(einstellungen().linkvorschau)
    }

    @Test
    fun scheitertDasSpeichernSpringtDerSchalterZurueck() {
        val kaputt = object : Ablage by ablage {
            override fun uebernehmen(aenderungen: Map<String, ByteArray?>) = throw IOException("voll")
        }
        val e = einstellungen(kaputt)
        e.galerieSetzen(true)
        assertFalse(e.galerie)
        assertTrue(e.nichtGespeichert)
    }

    @Test
    fun zweiGescheiterteKlicksEndenBeimGespeicherten() {
        val warteschlange = ArrayDeque<Runnable>()
        var voll = true
        val a = object : Ablage by ablage {
            override fun uebernehmen(aenderungen: Map<String, ByteArray?>) = if (voll) throw IOException("voll") else ablage.uebernehmen(aenderungen)
        }
        val e = Einstellungen(a, faden = { warteschlange += it })
        e.galerieSetzen(true)
        e.galerieSetzen(false)
        while (warteschlange.isNotEmpty()) warteschlange.removeFirst().run()
        assertFalse(e.galerie, "nie gespeichert, also aus")
        assertTrue(e.nichtGespeichert)

        // Der erste scheitert, der zweite klappt: Der spätere Klick gilt.
        e.galerieSetzen(false)
        e.galerieSetzen(true)
        warteschlange.removeFirst().run()
        assertTrue(e.galerie, "der offene Klick bleibt stehen")
        voll = false
        warteschlange.removeFirst().run()
        assertTrue(e.galerie && einstellungen().galerie)
        e.galerieSetzen(false)
        warteschlange.removeFirst().run()
        assertFalse(e.nichtGespeichert)
    }

    private fun eintrag(n: Long, projekt: String) = Feedeintrag(n, projekt, "1.$n", "", "2026-12-22T09:00:00Z", listOf("Neu"), emptyList(), emptyList())

    @Test
    fun neuigkeitenFragenNurWennEingeschaltet() {
        val e = einstellungen()
        var gefragt = 0
        var eintraege = listOf(eintrag(5, "Alpha"))
        val f = Feedstand(ablage, e) { gefragt++; Neuigkeiten(eintraege, listOf("Alpha", "Beta")) }
        f.laden()
        assertEquals(0, gefragt)
        e.neuigkeitenSetzen(true)
        f.laden()
        assertEquals(0, f.ungelesen, "beim ersten Mal ist nichts neu")
        eintraege = listOf(eintrag(7, "Beta"), eintrag(6, "Alpha")) + eintraege
        f.laden()
        assertEquals(2, f.ungelesen)
        e.projektZeigen("Beta", false)
        assertEquals(1, f.ungelesen)
        f.gesehen()
        assertEquals(0, f.ungelesen)
        assertEquals("7", ablage.lesen(Einstellungen.NEUIGKEITEN_GELESEN)?.decodeToString())
        e.neuigkeitenSetzen(false)
        assertNull(ablage.lesen(Einstellungen.NEUIGKEITEN_GELESEN))
    }

    @Test
    fun neuigkeitenOhneNetzBehaltenDasAlte() {
        val e = einstellungen().apply { neuigkeitenSetzen(true) }
        var kaputt = false
        val f = Feedstand(ablage, e) { if (kaputt) throw IOException("weg") else Neuigkeiten(listOf(eintrag(1, "Alpha")), listOf("Alpha")) }
        f.laden()
        kaputt = true
        f.laden()
        assertTrue(f.fehler)
        assertFalse(f.laedt)
        assertNotNull(f.inhalt)
        // Nach einem Fehler bald wieder, dann immer seltener, höchstens stündlich.
        assertEquals(60_000L, f.pauseMs)
        f.laden()
        assertEquals(120_000L, f.pauseMs)
        repeat(80) { f.laden() }
        assertEquals(3_600_000L, f.pauseMs)
        kaputt = false
        f.laden()
        assertEquals(3_600_000L, f.pauseMs)
        kaputt = true
        f.laden()
        assertEquals(60_000L, f.pauseMs)
    }

    @Test
    fun feedzeitHeuteGesternUndFrueher() {
        val jetzt = Instant.parse("2026-12-22T12:00:00Z")
        assertEquals("heute 10:12", feedzeit("2026-12-22T09:12:00Z", jetzt))
        assertEquals("gestern 19:00", feedzeit("2026-12-21T18:00:00Z", jetzt))
        assertEquals("03.12.", feedzeit("2026-12-03T18:00:00Z", jetzt))
        assertEquals("31.12.2025", feedzeit("2025-12-31T18:00:00Z", jetzt))
        assertEquals("", feedzeit("kaputt", jetzt))
    }

    private val ohneSchutz = object : Schluesselschutz {
        override fun schuetzen(klar: ByteArray) = klar.copyOf()
        override fun oeffnen(geschuetzt: ByteArray) = geschuetzt.copyOf()
    }

    @Test
    fun abmeldenLoeschtAllesUndDanachGehtEinNeuerAnfang() {
        val ordner = Files.createTempDirectory("abmelden")
        try {
            val alt = DateiAblage(ordner, ohneSchutz).apply { schreiben("a", byteArrayOf(1)); verdichten(); schreiben("b", byteArrayOf(2)) }
            Files.createDirectories(ordner.resolve("anhaenge"))
            Files.write(ordner.resolve("anhaenge/00112233445566778899aabbccddeeff"), byteArrayOf(1))
            Files.createDirectories(ordner.resolve("sprachmodell/tief"))
            Files.write(ordner.resolve("rohrpost.log"), byteArrayOf(1))
            val schluessel = Files.readAllBytes(ordner.resolve(DateiAblage.SCHLUESSEL_DATEI))

            // Ohne Marke rührt der Start nichts an.
            assertTrue(Abmeldung(ordner).ausfuehren())
            assertTrue(Files.exists(ordner.resolve(DateiAblage.ABLAGE_DATEI)))

            Abmeldung(ordner).merken()
            alt.vernichten()
            assertTrue(Abmeldung(ordner).ausfuehren())
            assertNull(alt.lesen("a"))
            // Ein Faden, der noch läuft, legt die Dateien nicht wieder an.
            assertFailsWith<IllegalStateException> { alt.schreiben("c", byteArrayOf(3)) }
            assertEquals(listOf("rohrpost.log"), Files.list(ordner).use { s -> s.map { it.fileName.toString() }.toList() })

            val neu = DateiAblage(ordner, ohneSchutz)
            assertEquals(emptyList(), neu.schluessel(""))
            assertFalse(schluessel.contentEquals(Files.readAllBytes(ordner.resolve(DateiAblage.SCHLUESSEL_DATEI))))
            neu.schreiben("d", byteArrayOf(4))
            assertTrue(Abmeldung(ordner).ausfuehren())
            assertNotNull(DateiAblage(ordner, ohneSchutz).lesen("d"), "die neue Kopplung bleibt")
        } finally {
            ordner.toFile().deleteRecursively()
        }
    }

    @Test
    fun auchEinFehlerBeimDurchsuchenWirdWiederholt() {
        val ordner = Files.createTempDirectory("abmelden")
        try {
            var male = 0
            val a = Abmeldung(ordner) { if (male++ == 0) throw UncheckedIOException(IOException("gerade weg")) }
            a.merken()
            assertFalse(a.ausfuehren(versuche = 1))
            assertTrue(a.offen)
            assertTrue(a.ausfuehren(versuche = 2, pauseMs = 1))
            assertFalse(a.offen)
        } finally {
            ordner.toFile().deleteRecursively()
        }
    }

    @Test
    fun haengtEineDateiBleibtDieMarkeFuerDenNaechstenStart() {
        val ordner = Files.createTempDirectory("abmelden")
        try {
            val a = Abmeldung(ordner)
            a.merken()
            // Ein nicht leerer Ordner anstelle der Datei lässt sich so wenig löschen wie eine offene Datei unter Windows.
            val sperre = Files.createDirectories(ordner.resolve(DateiAblage.ABLAGE_DATEI))
            Files.write(sperre.resolve("x"), byteArrayOf(1))
            assertFalse(a.ausfuehren(versuche = 2, pauseMs = 1))
            assertTrue(a.offen)
            Files.delete(sperre.resolve("x"))
            assertTrue(a.ausfuehren(versuche = 1))
            assertFalse(a.offen)
        } finally {
            ordner.toFile().deleteRecursively()
        }
    }
}
