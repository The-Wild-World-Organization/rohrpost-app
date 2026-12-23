package de.m3n5ch.rohrpost.desktop

import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption

/**
 * Rohrpost läuft je Datenordner nur einmal. Zwei Programme auf derselben Ablage würden sich Schlüsselstände und Verlauf
 * gegenseitig überschreiben, und seit es im Infobereich weiterläuft, startet ein Klick im Startmenü leicht ein zweites.
 * Das zweite bittet das laufende über eine Marke, sein Fenster zu zeigen, und endet. Die Sperre hält das Betriebssystem,
 * sie fällt auch nach einem Absturz von selbst.
 */
internal class Einzelstart(private val ordner: Path) : AutoCloseable {
    private var kanal: FileChannel? = null
    private var sperre: FileLock? = null

    /** `true`: Dieses Programm darf laufen. Lässt sich die Sperre gar nicht prüfen, startet Rohrpost lieber als nie. */
    fun belegen(): Boolean {
        try {
            Files.createDirectories(ordner)
            val k = FileChannel.open(ordner.resolve(SPERRE), StandardOpenOption.CREATE, StandardOpenOption.WRITE)
            val s = try {
                k.tryLock()
            } catch (_: OverlappingFileLockException) {
                null
            } catch (e: IOException) {
                k.close()
                throw e
            }
            if (s == null) {
                k.close()
                return false
            }
            kanal = k
            sperre = s
            bitteAbholen() // eine alte Marke gilt nicht mehr
            return true
        } catch (_: IOException) {
            return true
        }
    }

    /**
     * Für das zweite Programm: bittet das laufende um sein Fenster und wartet, bis es die Bitte abholt. `true` heißt, das
     * laufende hat sich inzwischen beendet (etwa Klick gleich nach „Beenden“, das noch einen Anruf auflegt), dann startet
     * dieses hier. Sonst liefe am Ende gar kein Rohrpost.
     */
    fun bittenOderUebernehmen(hoechstensMs: Long = 15_000, schrittMs: Long = 200): Boolean {
        zeigenBitten()
        val ende = System.nanoTime() + hoechstensMs * 1_000_000
        while (System.nanoTime() < ende) {
            // Erst die Bitte, dann die Sperre: belegen() räumt die Marke selbst weg.
            if (!Files.exists(ordner.resolve(BITTE))) return false
            if (belegen()) return true
            Thread.sleep(schrittMs)
        }
        return false
    }

    /** Bittet das laufende Rohrpost um sein Fenster. */
    fun zeigenBitten() {
        try {
            Files.write(ordner.resolve(BITTE), ByteArray(0))
        } catch (_: IOException) {
            // Dann bleibt das Fenster zu, das Symbol im Infobereich öffnet es.
        }
    }

    /** Hat ein zweites Programm um das Fenster gebeten? Die Marke ist danach weg. */
    fun bitteAbholen(): Boolean = try {
        Files.deleteIfExists(ordner.resolve(BITTE))
    } catch (_: IOException) {
        false
    }

    override fun close() {
        try {
            sperre?.release()
            kanal?.close()
        } catch (_: IOException) {
            // Das Betriebssystem gibt sie mit dem Programmende frei.
        }
        sperre = null
        kanal = null
    }

    companion object {
        const val SPERRE = "laeuft"
        const val BITTE = "zeigen"
    }
}
