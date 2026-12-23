package de.m3n5ch.rohrpost.desktop.medien

import java.io.File

/** Wie eine Datei vom PC hinausgeht. `toString` verrät weder Inhalt noch Namen (AGENTS.md, Regel 4). */
internal sealed interface Sendung {
    /** Als Foto, ohne Dateinamen: Handy und PC zeigen es im Chat, auch ältere Fassungen. */
    class Foto(val jpeg: ByteArray) : Sendung {
        override fun toString(): String = "Foto(${jpeg.size} Bytes)"
    }

    /**
     * Unverändert als Datei mit Namen. Auch Videos gehen so: Ohne Namen hielte das Handy sie für eine runde
     * Videonotiz. Der PC spielt Videodateien trotzdem im Chat ab, das Handy bietet sie zum Speichern an.
     */
    class Datei(val art: String, val name: String) : Sendung {
        override fun toString(): String = "Datei($art)"
    }
}

internal object Sendeplan {
    /** Größere Bilder liest der PC nicht ganz ein, sie gehen unverändert als Datei. */
    const val FOTO_LESEN_MAX = 100L * 1024 * 1024

    /**
     * Entscheidet nach dem Inhalt, nicht nach der Endung: Ein Bild, das sich lesen lässt, wird ein Foto, alles
     * andere eine Datei mit der erkannten Art (sonst der Art, die Windows zur Endung kennt).
     */
    fun planen(datei: File): Sendung {
        val kopf = ByteArray(Medienart.KOPF)
        val gelesen = datei.inputStream().use { it.readNBytes(kopf, 0, kopf.size) }
        val art = Medienart.erkennen(kopf.copyOf(gelesen))
        if (art != null && art.alsFoto && datei.length() <= FOTO_LESEN_MAX) {
            val bytes = datei.readBytes()
            try {
                Fotoaufbereitung.aufbereiten(bytes)?.let { return Sendung.Foto(it) }
            } finally {
                bytes.fill(0)
            }
        }
        val mime = art?.mime ?: runCatching { java.nio.file.Files.probeContentType(datei.toPath()) }.getOrNull() ?: "application/octet-stream"
        return Sendung.Datei(mime, datei.name)
    }
}

/** Endungen für die Auswahlfenster „Foto“ und „Video“ (nur Vorfilter, entschieden wird am Inhalt). */
internal object Anhangarten {
    val BILDER = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif")
    val VIDEOS = setOf("mp4", "m4v", "mov", "mkv", "webm", "avi", "3gp")
}
