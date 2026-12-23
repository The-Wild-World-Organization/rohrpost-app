package de.m3n5ch.rohrpost.kern

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.ConcurrentHashMap

/**
 * Wo das Handy Anhänge ablegt (seit M6): nur verschlüsselt, genau in der Form, in der sie über den Server
 * gehen (`Anhang.kt`). Schlüssel und Prüfsumme liegen im [Verlauf], also in der verschlüsselten [Ablage]. So
 * steht auf dem Gerät nichts im Klartext (AGENTS.md, Regel 5), und es braucht kein zweites Format.
 *
 * Namen vergibt der [Brieftraeger] (32 Hexzeichen aus dem Zufall), nie der Absender.
 */
interface Anhangsablage {
    /** Schreibt einen Anhang. Sichtbar wird er erst, wenn [block] ohne Fehler fertig ist, dann ganz. */
    fun schreiben(name: String, block: (OutputStream) -> Unit)

    /** Öffnet einen Anhang zum Lesen oder liefert `null`, wenn es ihn nicht gibt. */
    fun lesen(name: String): InputStream?

    fun laenge(name: String): Long?

    fun loeschen(name: String)

    fun namen(): List<String>

    companion object {
        private val NAME = Regex("[0-9a-f]{32}")

        internal fun pruefen(name: String) = require(NAME.matches(name)) { "Name ungültig" }
    }
}

/** Im Arbeitsspeicher, für Tests und den Server-Test. */
class SpeicherAnhangsablage : Anhangsablage {
    private val daten = ConcurrentHashMap<String, ByteArray>()

    override fun schreiben(name: String, block: (OutputStream) -> Unit) {
        Anhangsablage.pruefen(name)
        val aus = ByteArrayOutputStream()
        block(aus)
        daten[name] = aus.toByteArray()
    }

    override fun lesen(name: String): InputStream? = daten[name]?.let { ByteArrayInputStream(it) }

    override fun laenge(name: String): Long? = daten[name]?.size?.toLong()

    override fun loeschen(name: String) {
        daten.remove(name)
    }

    override fun namen(): List<String> = daten.keys.sorted()

    override fun toString(): String = "SpeicherAnhangsablage"
}

/**
 * Ein Ordner mit einer Datei je Anhang (in der App `noBackupFilesDir/anhaenge`). Geschrieben wird in eine
 * Datei `.<name>.teil`, die erst nach `fsync` umbenannt wird. Reste davon räumt [aufraeumen] weg.
 */
class OrdnerAnhangsablage(private val ordner: File) : Anhangsablage {
    init {
        ordner.mkdirs()
    }

    override fun schreiben(name: String, block: (OutputStream) -> Unit) {
        Anhangsablage.pruefen(name)
        val teil = File(ordner, ".$name.teil")
        try {
            FileOutputStream(teil).use { aus ->
                val gepuffert = aus.buffered()
                block(gepuffert)
                gepuffert.flush()
                aus.channel.force(true)
            }
            Files.move(teil.toPath(), File(ordner, name).toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            teil.delete()
        }
    }

    override fun lesen(name: String): InputStream? {
        Anhangsablage.pruefen(name)
        val datei = File(ordner, name)
        return if (datei.isFile) datei.inputStream().buffered() else null
    }

    override fun laenge(name: String): Long? {
        Anhangsablage.pruefen(name)
        return File(ordner, name).takeIf { it.isFile }?.length()
    }

    override fun loeschen(name: String) {
        Anhangsablage.pruefen(name)
        File(ordner, name).delete()
    }

    override fun namen(): List<String> = ordner.list()?.filter { !it.startsWith(".") }?.sorted() ?: emptyList()

    /** Halbe Dateien von einem abgebrochenen Schreiben. Nur aufrufen, wenn gerade nichts geschrieben wird. */
    fun aufraeumen() {
        ordner.listFiles()?.filter { it.name.startsWith(".") && it.name.endsWith(".teil") }?.forEach { it.delete() }
    }

    override fun toString(): String = "OrdnerAnhangsablage"
}
