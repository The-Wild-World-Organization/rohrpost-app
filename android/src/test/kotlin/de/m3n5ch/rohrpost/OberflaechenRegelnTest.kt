package de.m3n5ch.rohrpost

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

// Hält das Design zusammen (docs/DESIGN.md): Farben, Rundungen und Schriftgrößen kommen aus Thema.kt, nicht aus Einzelwerten in den Ansichten.
class OberflaechenRegelnTest {
    private val ordner = File("src/main/kotlin/de/m3n5ch/rohrpost/ui")
    private val ansichten get() = ordner.listFiles { f -> f.extension == "kt" && f.name != "Thema.kt" }.orEmpty().sortedBy { it.name }

    private fun treffer(muster: Regex) = ansichten.flatMap { datei ->
        datei.readLines().mapIndexedNotNull { i, zeile -> if (muster.containsMatchIn(zeile)) "${datei.name}:${i + 1}" else null }
    }

    @Test
    fun ansichtenKennenDenOrdner() {
        assertTrue(ansichten.size > 10, "Ordner ${ordner.absolutePath} nicht gefunden")
    }

    @Test
    fun keineFestenFarbenInAnsichten() {
        val funde = treffer(Regex("""Color\(0x"""))
        assertTrue(funde.isEmpty(), "Festfarben gehören nach Thema.kt (Festfarben): $funde")
    }

    @Test
    fun rundungenNurAusDerSkala() {
        // Kleine Balken und Haken (bis 9 dp) dürfen Einzelwerte haben, alles Größere nimmt Rundung.klein/mittel/gross/blatt.
        val funde = treffer(Regex("""RoundedCornerShape\((1\d|2\d|3\d)(\.\d+)?\.dp\)"""))
        assertTrue(funde.isEmpty(), "Rundung aus der Skala nehmen: $funde")
    }

    @Test
    fun festeSchriftgroessenWachsenNicht() {
        // Ziel ist 0: nach und nach auf MaterialTheme.typography umstellen, die Grenze nur senken.
        val grenze = 57
        val anzahl = ansichten.sumOf { d -> Regex("""fontSize = [\d.]+\.sp""").findAll(d.readText()).count() }
        assertTrue(anzahl <= grenze, "Feste Schriftgrößen: $anzahl, erlaubt $grenze")
    }
}
