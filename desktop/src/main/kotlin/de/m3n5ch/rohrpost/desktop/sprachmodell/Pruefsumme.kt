package de.m3n5ch.rohrpost.desktop.sprachmodell

import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest

internal object Pruefsumme {
    fun sha256(daten: InputStream): String {
        val md = MessageDigest.getInstance("SHA-256")
        val puffer = ByteArray(1 shl 16)
        while (true) {
            val n = daten.read(puffer)
            if (n < 0) break
            md.update(puffer, 0, n)
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    fun sha256(datei: Path): String = Files.newInputStream(datei).use { sha256(it) }
}
