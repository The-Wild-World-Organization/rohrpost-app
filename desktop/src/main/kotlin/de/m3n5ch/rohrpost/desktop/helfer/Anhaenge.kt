package de.m3n5ch.rohrpost.desktop.helfer

import de.m3n5ch.rohrpost.desktop.medien.Fotoaufbereitung
import de.m3n5ch.rohrpost.desktop.medien.Sendeplan
import de.m3n5ch.rohrpost.desktop.medien.Sendung
import de.m3n5ch.rohrpost.desktop.speichername
import de.m3n5ch.rohrpost.kern.Briefdienst
import de.m3n5ch.rohrpost.kern.Nachrichtenkennung
import java.io.File
import java.io.FilterOutputStream
import java.io.IOException
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Base64
import java.util.UUID
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Größere Bilder zeigt der Chat nicht an, wie die bisherige App. */
internal const val BILD_MAX = 20L * 1024 * 1024

/** So viele Dateien nimmt eine Sendung höchstens. */
internal const val AUSWAHL_MAX = 30

/**
 * Anhänge für die Electron-Oberfläche. Die Auswahl zum Senden liegt hier im Arbeitsspeicher, die Seite kennt nur ihre
 * Nummer. Pfade nimmt nur der Hauptprozess entgegen (Dateidialog, Ablegen), nie die Seite. Entschlüsseltes geht als
 * Base64 an die Seite und nur beim Speichern auf die Platte.
 */
internal class Anhaenge {
    private var nummer: String? = null

    /** Gesetzt, wenn der Prozess endet: Laufendes Speichern bricht dann ab. */
    @Volatile var abbrechen = false
    private val teile = mutableListOf<Teil>()

    private class Teil(val sendung: Sendung, val datei: File?, val name: String, val groesse: Long)

    /**
     * Nimmt [dateien] oder ein eingefügtes [bild] auf, hinter die Auswahl [bisher]. Was sich nicht lesen lässt, zählt
     * als `uebergangen`. Eine andere Auswahl als [bisher] wird verworfen.
     */
    @Synchronized fun planen(bisher: String?, dateien: List<File>, bild: ByteArray?) = buildJsonObject {
        if (bisher == null || bisher != nummer) verwerfen()
        var uebergangen = 0
        for (datei in dateien) {
            val teil = runCatching {
                check(datei.isFile && teile.size < AUSWAHL_MAX)
                when (val s = Sendeplan.planen(datei)) {
                    is Sendung.Foto -> Teil(s, null, datei.name, s.jpeg.size.toLong())
                    is Sendung.Datei -> Teil(s, datei, s.name, datei.length())
                }
            }.getOrNull()
            if (teil == null) uebergangen++ else teile.add(teil)
        }
        if (bild != null) {
            val jpeg = if (teile.size < AUSWAHL_MAX) Fotoaufbereitung.aufbereiten(bild) else null
            if (jpeg == null) uebergangen++ else teile.add(Teil(Sendung.Foto(jpeg), null, "Eingefügtes Bild", jpeg.size.toLong()))
            bild.fill(0)
        }
        if (teile.isNotEmpty() && nummer == null) nummer = UUID.randomUUID().toString()
        put("auswahl", nummer)
        put("uebergangen", uebergangen)
        put(
            "teile",
            JsonArray(
                teile.map { t ->
                    buildJsonObject {
                        put("name", t.name)
                        put("groesse", t.groesse)
                        (t.sendung as? Sendung.Foto)?.let { put("bild", Base64.getEncoder().encodeToString(it.jpeg)) }
                    }
                },
            ),
        )
    }

    /** Verwirft die Auswahl, mit [welche] nur, wenn es noch diese ist. */
    @Synchronized fun verwerfen(welche: String? = null) {
        if (welche != null && welche != nummer) return
        for (t in teile) (t.sendung as? Sendung.Foto)?.jpeg?.fill(0)
        teile.clear()
        nummer = null
    }

    /**
     * Schickt die Auswahl der Reihe nach. Der Text steht unter dem letzten Foto, wie am Handy (`Zentrale.fotosSenden`).
     * Gibt es kein Foto oder scheitert das letzte, geht er als eigene Nachricht hinterher.
     */
    fun senden(d: Briefdienst, konto: String, auswahl: String, text: String) = synchronized(this) {
        check(auswahl == nummer)
        val alle = teile.toList()
        teile.clear()
        nummer = null
        alle
    }.let { alle ->
        val beschriftung = text.trim().takeIf { it.isNotEmpty() }
        val letztesFoto = alle.indexOfLast { it.sendung is Sendung.Foto }
        var beschriftet = false
        var gescheitert = 0
        for ((i, t) in alle.withIndex()) {
            try {
                when (val s = t.sendung) {
                    is Sendung.Foto -> {
                        val unter = beschriftung.takeIf { i == letztesFoto }
                        try {
                            d.anhangSenden(konto, s.jpeg.inputStream(), s.jpeg.size.toLong(), Fotoaufbereitung.ART, text = unter)
                        } finally {
                            s.jpeg.fill(0)
                        }
                        if (unter != null) beschriftet = true
                    }
                    is Sendung.Datei -> checkNotNull(t.datei).let { datei -> datei.inputStream().use { d.anhangSenden(konto, it, datei.length(), s.art, s.name) } }
                }
            } catch (_: Exception) {
                gescheitert++
            }
        }
        val textOffen = beschriftung != null && !beschriftet && runCatching { d.schreiben(konto, beschriftung) }.isFailure
        buildJsonObject {
            put("gescheitert", gescheitert)
            put("textOffen", textOffen)
        }
    }

    /** Das Bild einer Nachricht, geprüft entschlüsselt, als Base64. Nur Bildarten, die der Chat zeigt. */
    fun bild(d: Briefdienst, konto: String, kennung: Nachrichtenkennung): String {
        val info = checkNotNull(d.verlauf.nachricht(konto, kennung)?.anhang)
        check(zeigbar(info.art, info.groesse))
        val bytes = d.anhangBytes(konto, kennung)
        return try {
            Base64.getEncoder().encodeToString(bytes)
        } finally {
            bytes.fill(0)
        }
    }

    fun name(d: Briefdienst, konto: String, kennung: Nachrichtenkennung): String {
        val info = checkNotNull(d.verlauf.nachricht(konto, kennung)?.anhang)
        return speichername(info.art, info.name)
    }

    /**
     * Legt einen Anhang unter [ziel] ab, gestreamt und geprüft: erst in eine Teildatei daneben, erst nach bestandener
     * Prüfung ersetzt sie das Ziel. Scheitert es, bleibt nichts liegen.
     */
    fun speichern(d: Briefdienst, konto: String, kennung: Nachrichtenkennung, ziel: File) {
        val teil = File(ziel.parentFile, ziel.name + ".teil")
        try {
            teil.outputStream().use { d.anhangOeffnen(konto, kennung, abbrechbar(it)) }
            Files.move(teil.toPath(), ziel.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } finally {
            teil.delete()
        }
    }

    private fun abbrechbar(ziel: OutputStream) = object : FilterOutputStream(ziel) {
        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

        override fun write(b: ByteArray, off: Int, len: Int) {
            if (abbrechen) throw IOException()
            out.write(b, off, len)
        }
    }

    companion object {
        private val BILDARTEN = setOf("image/jpeg", "image/png", "image/gif", "image/webp", "image/bmp")

        fun zeigbar(art: String, groesse: Long) = art in BILDARTEN && groesse <= BILD_MAX
    }
}
