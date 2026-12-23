package de.m3n5ch.rohrpost.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.dp
import de.m3n5ch.rohrpost.kern.Anhangsinfo
import de.m3n5ch.rohrpost.kern.Anhangsstand
import de.m3n5ch.rohrpost.kern.Briefdienst
import de.m3n5ch.rohrpost.kern.Nachricht
import de.m3n5ch.rohrpost.desktop.sprache.Sprachnachricht
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Bilder bis zu dieser Größe (Klartext) zeigt der PC gleich, größere nur als Zeile. */
internal const val BILD_MAX = 20L * 1024 * 1024

/** Zeile unter einer Nachricht: was der Anhang ist und in welchem Stand. Ohne Oberfläche testbar. */
internal fun anhangszeile(info: Anhangsinfo): String = anhangszeile(info.art, info.name, info.groesse, info.stand)

internal fun anhangszeile(art: String, name: String?, groesse: Long, stand: Anhangsstand): String {
    val was = when {
        art.startsWith("image/") -> "Foto"
        art.startsWith("video/") -> "Video"
        art.startsWith("audio/") -> "Sprachnachricht"
        else -> name ?: "Datei"
    }
    val groesse = when {
        groesse >= 1024 * 1024 -> "%.1f MB".format(java.util.Locale.GERMANY, groesse / 1024.0 / 1024.0)
        groesse >= 1024 -> "${groesse / 1024} KB"
        else -> "${groesse} Bytes"
    }
    return when (stand) {
        Anhangsstand.DA -> "$was ($groesse)"
        Anhangsstand.WARTET -> "$was wird geladen …"
        Anhangsstand.ANTIPPEN -> "$was ($groesse)"
        Anhangsstand.ABGELAUFEN -> "$was nicht mehr beim Server"
        Anhangsstand.KAPUTT -> "$was ist beschädigt"
    }
}

/** Ein Foto als Bild, sonst eine Zeile mit „Laden“, solange der PC den Anhang noch nicht hat. */
@Composable
internal fun Anhangsansicht(b: Briefdienst, n: Nachricht, stand: Int) {
    val info = n.anhang ?: return
    var bild by remember(n.kennung.toString(), info.stand) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(n.kennung.toString(), info.stand, stand) {
        if (info.stand == Anhangsstand.DA && info.art.startsWith("image/") && info.groesse <= BILD_MAX) {
            bild = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = b.anhangBytes(n.gespraech, n.kennung)
                    try {
                        org.jetbrains.skia.Image.makeFromEncoded(bytes).toComposeImageBitmap()
                    } finally {
                        bytes.fill(0)
                    }
                }.getOrNull()
            }
        }
    }
    // Sprachnachrichten sind klein und kommen von selbst, auch wenn sie noch nicht geladen sind (wie am Handy).
    LaunchedEffect(n.kennung.toString(), info.stand) {
        if (n.sprache && info.stand == Anhangsstand.ANTIPPEN) withContext(Dispatchers.IO) { de.m3n5ch.rohrpost.desktop.sprache.still { b.anhangLaden(n.gespraech, n.kennung) } }
    }
    if (n.sprache && info.stand == Anhangsstand.DA) {
        Sprachnachricht(b, n)
        return
    }
    Column {
        val b2 = bild
        if (b2 != null) {
            Image(b2, null, modifier = Modifier.widthIn(max = 360.dp).heightIn(max = 360.dp))
        } else if (info.stand == Anhangsstand.DA && info.art.startsWith("video/") && info.groesse <= VIDEO_MAX) {
            Videoansicht(b, n, info.groesse)
        } else {
            Text(anhangszeile(info))
            if (info.stand == Anhangsstand.ANTIPPEN || info.stand == Anhangsstand.KAPUTT) {
                OutlinedButton(onClick = { b.anhangLaden(n.gespraech, n.kennung) }) { Text("Laden") }
            }
        }
        // Dateien (auch Bild- und Videodateien) und Videos lassen sich am PC ablegen, Fotos zeigt der Chat.
        if (info.stand == Anhangsstand.DA && (info.name != null || info.art.startsWith("video/"))) {
            info.name?.takeIf { b2 != null || info.art.startsWith("video/") }?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            TextButton(onClick = { anhangSpeichern(b, n) }) { Text("Speichern …") }
        }
    }
}

/** Vorschlag für den Dateinamen beim Speichern: der des Absenders, sonst nach der Art. Ohne Oberfläche testbar. */
internal fun speichername(art: String, name: String?): String {
    name?.substringAfterLast('/')?.substringAfterLast('\\')?.takeIf { it.isNotBlank() && it != "." && it != ".." }?.let { return it }
    return when {
        art == "image/png" -> "foto.png"
        art.startsWith("image/") -> "foto.jpg"
        art == "video/webm" -> "video.webm"
        art == "video/quicktime" -> "video.mov"
        art.startsWith("video/") -> "video.mp4"
        art.startsWith("audio/") -> "sprachnachricht.m4a"
        else -> "datei"
    }
}

/**
 * Legt einen Anhang dort ab, wo der Mensch es im Dateidialog will: geprüft entschlüsselt (Prüfsumme und MAC im Kern),
 * gestreamt. Scheitert das, verschwindet die angefangene Datei wieder.
 */
private fun anhangSpeichern(b: Briefdienst, n: Nachricht) {
    val info = n.anhang ?: return
    val dialog = java.awt.FileDialog(null as java.awt.Frame?, "Speichern", java.awt.FileDialog.SAVE)
    dialog.file = speichername(info.art, info.name)
    dialog.isVisible = true
    val name = dialog.file ?: return
    val ziel = java.io.File(dialog.directory, name)
    Thread {
        // Erst in eine Teildatei neben dem Ziel, erst nach bestandener Prüfung ersetzt sie die alte Datei.
        val teil = java.io.File(ziel.parentFile, ziel.name + ".teil")
        try {
            teil.outputStream().use { b.anhangOeffnen(n.gespraech, n.kennung, it) }
            java.nio.file.Files.move(teil.toPath(), ziel.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        } catch (_: Exception) {
            teil.delete()
            javax.swing.SwingUtilities.invokeLater {
                javax.swing.JOptionPane.showMessageDialog(null, "Das Speichern hat nicht geklappt. Es wurde nichts abgelegt.", "Speichern", javax.swing.JOptionPane.WARNING_MESSAGE)
            }
        }
    }.apply { isDaemon = true }.start()
}
