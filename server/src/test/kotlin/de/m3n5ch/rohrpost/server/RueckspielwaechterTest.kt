package de.m3n5ch.rohrpost.server

import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** Merkt der Dienst selbst, dass seine Datenbank aus einer Sicherung kommt? Alles synthetisch. */
class RueckspielwaechterTest {
    private val ordner: Path = Files.createTempDirectory("rueckspiel")
    private val datei = ordner.resolve("zaehlerstand")
    private val db = testdatenbank()
    private val speicher = Speicher(db)
    private val jetzt = 1_800_000_000_000L

    private fun start() = Rueckspielwaechter(db, datei).pruefen(jetzt)

    @AfterTest
    fun aufraeumen() {
        ordner.toFile().deleteRecursively()
    }

    private fun zaehler(): Long = db.transaktion { v ->
        v.createStatement().use { a -> a.executeQuery("SELECT geaendert FROM serverstand WHERE nummer = 3").use { it.next(); it.getLong(1) } }
    }

    /** Wie eine Datenbank aus einer Sicherung: Der Zähler steht wieder, wo er damals stand. */
    private fun zurueck(auf: Long) = db.transaktion { v -> v.createStatement().use { it.executeUpdate("UPDATE serverstand SET geaendert = $auf WHERE nummer = 3") } }

    @Test
    fun neustartsLoesenNichtsAus() {
        repeat(3) { assertFalse(start()) }
        val w = Rueckspielwaechter(db, datei)
        w.pruefen(jetzt)
        repeat(3) { assertFalse(w.pruefen(jetzt)) }
        assertFalse(start())
        assertEquals("", speicher.stand())
        assertEquals("", speicher.wechsel())
    }

    @Test
    fun aeltereDatenbankFaelltAuf() {
        start()
        val sicherung = zaehler()
        repeat(2) { start() }
        zurueck(sicherung)
        assertTrue(start())
        assertNotEquals("", speicher.stand())
        assertNotEquals("", speicher.wechsel())
        // Nur einmal, danach zählen beide gemeinsam weiter.
        val stand = speicher.stand()
        assertFalse(start())
        assertEquals(stand, speicher.stand())
    }

    @Test
    fun neueMaschineFaelltAuf() {
        start()
        Files.delete(datei)
        assertTrue(start())
        assertFalse(start())
    }

    /** Absturz, nachdem die Datenbank gezählt hat und bevor die Datei geschrieben war. */
    @Test
    fun absturzDazwischenLoestNichtsAus() {
        start()
        zurueck(zaehler() + 1)
        assertFalse(start())
    }

    /** Die Sicherung stammt von einer Fassung, die noch nicht gezählt hat. */
    @Test
    fun sicherungOhneZaehlerFaelltAuf() {
        start()
        db.transaktion { v -> v.createStatement().use { it.executeUpdate("DELETE FROM serverstand WHERE nummer = 3") } }
        assertTrue(start())
        assertFalse(start())
    }

    /** Zurückgespielt, während der Dienst läuft. */
    @Test
    fun auchImLaufendenBetriebFaelltEsAuf() {
        var gemeldet = 0
        val w = Rueckspielwaechter(db, datei) { gemeldet++ }
        repeat(3) { assertFalse(w.pruefen(jetzt)) }
        zurueck(1)
        assertTrue(w.pruefen(jetzt))
        assertFalse(w.pruefen(jetzt))
        assertEquals(1, gemeldet)
    }

    /** Lässt sich die Datei nicht schreiben, wird höchstens einmal aufgeräumt und trotzdem Bescheid gegeben. */
    @Test
    fun ohneSchreibbareDateiRaeumtErNichtImmerWiederAuf() {
        repeat(3) { start() }
        zurueck(1)
        val sperre = Files.createDirectory(ordner.resolve("zaehlerstand.neu"))
        var gemeldet = 0
        repeat(3) { assertTrue(runCatching { Rueckspielwaechter(db, datei) { gemeldet++ }.pruefen(jetzt) }.isFailure) }
        assertEquals(1, gemeldet)
        val stand = speicher.stand()

        // Fehlt die Datei, sagt das erst etwas, wenn sie sich anlegen lässt.
        Files.delete(datei)
        repeat(2) { assertTrue(runCatching { Rueckspielwaechter(db, datei) { gemeldet++ }.pruefen(jetzt) }.isFailure) }
        assertEquals(1, gemeldet)
        assertEquals(stand, speicher.stand())
        Files.delete(sperre)
        assertTrue(start())
        assertFalse(start())
    }

    /** Scheitert die Prüfung beim Start, bleibt der Hinweis stehen, und der nächste Versuch findet ihn. */
    @Test
    fun gescheitertePruefungVerwischtNichts() {
        repeat(3) { start() }
        zurueck(1)
        db.transaktion { v -> v.createStatement().use { it.executeUpdate("ALTER TABLE serverstand RENAME TO weg") } }
        val w = Rueckspielwaechter(db, datei)
        assertTrue(runCatching { w.pruefen(jetzt) }.isFailure)
        db.transaktion { v -> v.createStatement().use { it.executeUpdate("ALTER TABLE weg RENAME TO serverstand") } }
        assertTrue(w.pruefen(jetzt))
    }

    /** Neue Nachrichten bekommen nach dem Start Kennungen über der Uhrzeit, auch mehrere zugleich. Nur MariaDB zählt nach einer festen Kennung weiter. */
    @Test
    fun kennungenBeginnenBeiDerUhrzeit() {
        if (System.getenv("ROHRPOST_TEST_DB").isNullOrBlank()) return
        val konto = "00000000-0000-4000-8000-000000000001"
        db.transaktion { v ->
            v.createStatement().use {
                it.executeUpdate("INSERT INTO konten (kennung, identitaet, einladen, angelegt) VALUES ('$konto', X'01', 0, 1)")
                it.executeUpdate("INSERT INTO geraete (konto, nummer, zugang, angelegt) VALUES ('$konto', 1, X'${"02".repeat(32)}', 1)")
            }
        }
        repeat(2) { start() }
        val kennung = db.transaktion { v ->
            v.createStatement().use { a ->
                a.executeQuery("SELECT COUNT(*) FROM nachrichten").use { it.next(); assertEquals(0, it.getInt(1)) }
                a.executeUpdate("INSERT INTO nachrichten (konto, geraet, art, daten, eingang) VALUES ('$konto', 1, 1, X'01', 1)")
                a.executeQuery("SELECT MAX(kennung) FROM nachrichten").use { it.next(); it.getLong(1) }
            }
        }
        assertTrue(kennung > jetzt * Datenbank.KENNUNG_JE_MS, "$kennung")
    }

    /** Der Zählerstand wird alle 30 Sekunden ersetzt und zählt beim Platz für Anhänge nicht mit. */
    @Test
    fun zaehlerstandZaehltNichtAlsAnhang() {
        val anhaenge = Anhaenge(ordner)
        Files.writeString(anhaenge.zaehlerstand, "12345")
        Files.writeString(ordner.resolve("zaehlerstand.neu"), "12346")
        assertEquals(0, anhaenge.belegt())
    }
}
