package de.m3n5ch.rohrpost.desktop

import java.io.IOException
import java.io.UncheckedIOException
import java.nio.file.Files
import java.nio.file.Path

/**
 * „Dieses Gerät abmelden“: löscht, was Rohrpost auf diesem PC hält (Schlüssel, Ablage, Anhänge, Sprachmodell). Erst wenn
 * der Server den PC vergessen hat, setzt [merken] eine Marke, dann löscht [ausfuehren]. Endet Rohrpost dazwischen oder
 * hält Windows eine Datei fest, macht der nächste Start damit weiter, bevor er die Ablage öffnet. Die Marke fällt erst,
 * wenn alles weg ist, sonst träfe sie eine spätere Kopplung.
 *
 * Es bleiben die Logdatei (ohne Inhalte) und was der Mensch selbst gespeichert oder in die Galerie gelegt hat.
 */
internal class Abmeldung(private val ordner: Path, private val baumLoeschen: (Path) -> Unit = ::loeschen) {
    private val marke = ordner.resolve(MARKE)

    val offen: Boolean get() = Files.exists(marke)

    fun merken() {
        Files.createDirectories(ordner)
        if (!offen) Files.createFile(marke)
    }

    /** Löscht zu Ende, falls eine Abmeldung offen ist. `false`: Etwas ließ sich nicht löschen, die Marke bleibt. */
    fun ausfuehren(versuche: Int = 5, pauseMs: Long = 300): Boolean {
        if (!offen) return true
        repeat(versuche) { i ->
            if (i > 0) Thread.sleep(pauseMs)
            try {
                // Der Schlüssel zuerst: Ohne ihn ist der Rest unlesbar, auch wenn danach etwas hängt.
                for (d in DATEIEN) for (endung in listOf("", ".neu")) Files.deleteIfExists(ordner.resolve(d + endung))
                for (u in UNTERORDNER) baumLoeschen(ordner.resolve(u))
                Files.deleteIfExists(marke)
                return true
            } catch (_: IOException) {
                // Windows hält eine Datei noch fest (Video offen, Programm endet gerade): gleich noch einmal.
            } catch (_: UncheckedIOException) {
                // So meldet Files.walk dasselbe, etwa wenn ein Faden gerade noch eine Datei anlegt oder wegräumt.
            }
        }
        return false
    }

    companion object {
        const val MARKE = "abgemeldet"
        const val ANHAENGE = "anhaenge"
        const val SPRACHMODELL = "sprachmodell"
        private val DATEIEN = listOf(DateiAblage.SCHLUESSEL_DATEI, DateiAblage.ABLAGE_DATEI, DateiAblage.VERLAUF_DATEI)
        private val UNTERORDNER = listOf(ANHAENGE, SPRACHMODELL)

        private fun loeschen(baum: Path) {
            if (!Files.exists(baum)) return
            // Verknüpfungen werden gelöscht, nicht verfolgt (Voreinstellung von walk).
            Files.walk(baum).use { w -> w.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) } }
        }
    }
}
