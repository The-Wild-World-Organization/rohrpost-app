package de.m3n5ch.rohrpost.desktop.galerie

import de.m3n5ch.rohrpost.desktop.windowsPowershell
import java.io.File
import java.nio.file.InvalidPathException
import java.nio.file.Path
import java.nio.file.Paths
import java.util.Base64
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/** Die Ordner `Bilder\Rohrpost` und `Videos\Rohrpost`. */
internal class Galerieordner(val bilder: Path, val videos: Path) {
    fun fuer(ziel: Galerieziel): Path = if (ziel.video) videos else bilder

    override fun toString(): String = "Galerieordner"

    companion object {
        const val NAME = "Rohrpost"

        /**
         * Die Ordner dieses Benutzers. Windows fragen statt raten: „Bilder“ kann in OneDrive oder auf einer anderen
         * Platte liegen. `null`, wenn Windows nicht antwortet, dann versucht es der [Galeriedienst] später wieder.
         */
        fun dieserRechner(): Galerieordner? {
            if (!System.getProperty("os.name").orEmpty().startsWith("Windows", ignoreCase = true)) {
                val zuhause = Paths.get(System.getProperty("user.home"))
                return Galerieordner(zuhause.resolve("Pictures").resolve(NAME), zuhause.resolve("Videos").resolve(NAME))
            }
            return fragen()?.let { ausAntwort(it) }
        }

        /** Zwei Zeilen (Bilder, Videos) als UTF-8 in Base64, damit Umlaute im Pfad heil bleiben. */
        fun ausAntwort(base64: String): Galerieordner? {
            val zeilen = try {
                Base64.getDecoder().decode(base64.trim()).decodeToString().split('\n').map { it.trim() }
            } catch (_: IllegalArgumentException) {
                return null
            }
            if (zeilen.size != 2 || zeilen.any { it.isEmpty() || !File(it).isAbsolute }) return null
            return try {
                Galerieordner(Paths.get(zeilen[0]).resolve(NAME), Paths.get(zeilen[1]).resolve(NAME))
            } catch (_: InvalidPathException) {
                null
            }
        }

        private fun fragen(): String? {
            val skript = "\$t=[Environment]::GetFolderPath('MyPictures')+[char]10+[Environment]::GetFolderPath('MyVideos'); " +
                "[Console]::Out.Write([Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes(\$t)))"
            return try {
                val prozess = ProcessBuilder(windowsPowershell(), "-NoProfile", "-NonInteractive", "-Command", skript)
                    .redirectError(ProcessBuilder.Redirect.DISCARD).start()
                try {
                    prozess.outputStream.close()
                    val ausgabe = CompletableFuture.supplyAsync { prozess.inputStream.readBytes() }.get(30, TimeUnit.SECONDS)
                    if (prozess.waitFor(5, TimeUnit.SECONDS) && prozess.exitValue() == 0) ausgabe.decodeToString() else null
                } finally {
                    prozess.destroyForcibly()
                }
            } catch (_: Exception) {
                null
            }
        }
    }
}
