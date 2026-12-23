package de.m3n5ch.rohrpost.desktop.sprachmodell

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

/**
 * Wo das beigelegte whisper.cpp liegt: im Installationspaket unter `whisper\whisper-server.exe` (Ressourcenordner von
 * Compose, `desktop/paket-ressourcen/windows-x64/whisper`). Kein Download des Programms (eigenes Netzziel, keine
 * Freigabe). Fehlt es (Entwicklung, Linux, Paket ohne), ist die Abschrift am PC schlicht nicht da.
 */
internal object Engine {
    const val NAME = "whisper-server.exe"

    /** whisper.cpp v1.9.6 (Release b5907, `whisper-bin-x64.zip`). */
    const val EXE_SHA256 = "214418f6705775f8a10fa21f9e4c76f1cd64b3446253cb4d6d9ce0d7c54e9292"

    /** Nur das Programm mit der festen Summe wird gestartet, jedes andere im Ordner gilt als nicht da. */
    fun finden(ressourcen: String? = System.getProperty("compose.application.resources.dir"), erwartet: String = EXE_SHA256): Path? {
        if (ressourcen.isNullOrBlank()) return null
        val p = Paths.get(ressourcen).resolve("whisper").resolve(NAME)
        return p.takeIf { Files.isRegularFile(it) && Pruefsumme.sha256(it) == erwartet }
    }
}
