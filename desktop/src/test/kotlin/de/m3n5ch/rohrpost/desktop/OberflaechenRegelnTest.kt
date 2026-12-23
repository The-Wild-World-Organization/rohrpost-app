package de.m3n5ch.rohrpost.desktop

import de.m3n5ch.rohrpost.gestaltung.Hausfarben
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

// Hält das Design „Ruhig“ am PC zusammen (docs/DESIGN.md, Abschnitt „PC“): Farben, Rundungen und Schrift kommen aus
// Thema.kt und damit aus dem gemeinsamen Modul `gestaltung`, nicht aus Einzelwerten in den Ansichten.
class OberflaechenRegelnTest {
    private val ordner = File("src/main/kotlin/de/m3n5ch/rohrpost/desktop")
    private val ansichten get() = ordner.walkTopDown().filter { it.extension == "kt" && it.name != "Thema.kt" }.sortedBy { it.path }.toList()

    private fun treffer(muster: Regex) = ansichten.flatMap { datei ->
        datei.readLines().mapIndexedNotNull { i, zeile -> if (muster.containsMatchIn(zeile)) "${datei.name}:${i + 1}" else null }
    }

    @Test
    fun ansichtenKennenDenOrdner() {
        assertTrue(ansichten.size > 5, "Ordner ${ordner.absolutePath} nicht gefunden")
    }

    @Test
    fun keineFestenFarbenInAnsichten() {
        assertEquals(emptyList(), treffer(Regex("""Color\(0x""")), "Farben gehören nach gestaltung/Regelwerk.kt")
    }

    @Test
    fun rundungenNurAusDerSkala() {
        // Kleine Ecken (bis 9 dp) dürfen Einzelwerte haben, alles Größere nimmt Rundung.klein/mittel/gross/blatt.
        assertEquals(emptyList(), treffer(Regex("""RoundedCornerShape\((1\d|2\d|3\d)(\.\d+)?\.dp""")), "Rundung aus der Skala nehmen")
    }

    @Test
    fun keineFestenSchriftgroessen() {
        assertEquals(emptyList(), treffer(Regex("""fontSize = [\d.]+\.sp""")), "Schrift aus MaterialTheme.typography nehmen")
    }

    @Test
    fun nunitoLiegtImProgramm() {
        assertTrue(javaClass.getResource("/schrift/nunito.ttf") != null, "Nunito fehlt, gestaltungKopieren prüfen")
        assertTrue(javaClass.getResource("/acknowledgments/nunito.md") != null, "Lizenzhinweis Nunito fehlt")
        assertTrue(javaClass.getResource("/acknowledgments/lucide.md") != null, "Lizenzhinweis Lucide fehlt")
    }

    @Test
    fun farbtabelleInDesignMdPasstZumRegelwerk() {
        // Jede Zeile der Tabelle „Farben“ in docs/DESIGN.md nennt hell und dunkel, beide müssen im Regelwerk stehen.
        val doku = File("../docs/DESIGN.md").readText()
        val tabelle = doku.substringAfter("## Farben").substringBefore("\n## ")
        val werte = Regex("""\| ([^|]+) \| `#([0-9A-F]{6})`[^|]*\| `#([0-9A-F]{6})`""").findAll(tabelle).map { it.groupValues }.toList()
        assertTrue(werte.size >= 8, "Tabelle „Farben“ in docs/DESIGN.md nicht gefunden")
        fun alle(satz: de.m3n5ch.rohrpost.gestaltung.Farbsatz) = with(satz) {
            listOf(grund, karte, tinte, leise, blau, aufBlau, bernstein, bernsteinHell, koralle, koralleHell, linie, blauHell, verlaufVon).map { "%06X".format(it and 0xFFFFFF) }
        }
        val hell = alle(Hausfarben.hell)
        val dunkel = alle(Hausfarben.dunkel)
        val fehlt = werte.filter { (_, rolle, h, d) -> !rolle.startsWith("Bernstein für Text") && (h !in hell || d !in dunkel) }.map { it[1].trim() }
        assertEquals(emptyList(), fehlt, "Diese Farben in docs/DESIGN.md weichen vom Regelwerk ab")
    }
}
