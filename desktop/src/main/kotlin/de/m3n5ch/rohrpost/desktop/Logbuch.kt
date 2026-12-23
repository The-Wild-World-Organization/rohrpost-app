package de.m3n5ch.rohrpost.desktop

import de.m3n5ch.rohrpost.kern.Beobachter
import de.m3n5ch.rohrpost.kern.Brieftraeger
import de.m3n5ch.rohrpost.kern.Fehlercode
import de.m3n5ch.rohrpost.kern.Netzfehler
import de.m3n5ch.rohrpost.kern.Protokollant
import de.m3n5ch.rohrpost.kern.Protokollfehler
import de.m3n5ch.rohrpost.kern.Verbindung
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Die Logdatei des PCs (seit dem Paket „Logging“): `%APPDATA%\Rohrpost\rohrpost.log`, damit sich Fehler beim
 * Koppeln, bei der Übergabe des Verlaufs und im Hintergrund nachlesen statt erraten lassen.
 *
 * Nur Uhrzeit, ein fester Name und höchstens eine Zahl oder ein fester Wert (Fehlercode, Klassenname, Gerätenummer,
 * Anzahl). Nie Nachrichten, Namen, Kontokennungen, Serveradresse oder Schlüssel, auch nicht der Text einer Ausnahme
 * (AGENTS.md, Regel 4). Deshalb liegt sie im Klartext neben der verschlüsselten Ablage: Sie verrät nichts über
 * Inhalte. Über [GRENZE] Bytes wird sie zu `rohrpost.log.1` (die vorige fällt weg).
 */
internal class Logbuch(private val datei: Path, private val grenze: Long = GRENZE, private val uhr: () -> Long = System::currentTimeMillis) {
    private val format = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.GERMANY)

    /** In der Demoansicht (`beispiel/Beispielseite.kt`) schreibt nichts auf die Platte, auch kein Log. */
    @Volatile var ruht = false

    /** Hängt eine Zeile an. Wirft nie: Ein Log darf nichts aufhalten. */
    @Synchronized
    fun schreiben(ereignis: String, wert: Any? = null) {
        if (ruht) return
        try {
            Files.createDirectories(datei.parent)
            if (Files.exists(datei) && Files.size(datei) > grenze) {
                Files.move(datei, datei.resolveSibling(datei.fileName.toString() + ".1"), StandardCopyOption.REPLACE_EXISTING)
            }
            val zeile = buildString {
                append(format.format(Date(uhr()))).append("  ").append(ereignis)
                if (wert != null) append("  ").append(wert)
                append(System.lineSeparator())
            }
            Files.write(datei, zeile.toByteArray(StandardCharsets.UTF_8), StandardOpenOption.CREATE, StandardOpenOption.APPEND)
        } catch (_: Exception) {
            // bewusst still: nur ein Log
        }
    }

    /** Eine Ausnahme ohne ihren Text: Klasse und die Stellen im eigenen Code (Datei:Zeile), höchstens fünf. */
    fun fehler(ereignis: String, fehler: Throwable) = schreiben(ereignis, Logbuch.fehlerText(fehler))

    /** Hängt das Logbuch an [b]: Ereignisse des Kerns und Wechsel der Verbindung. */
    fun anhaengen(b: Brieftraeger) {
        b.protokollant = Protokollant { e, zahl ->
            schreiben(e.name, if (e in Fehlercode.TRAEGT_FEHLER) Fehlercode.text(zahl) else zahl)
        }
        var zuletzt: Verbindung? = null
        b.beobachten(
            Beobachter {
                val jetzt = b.verbindung
                if (jetzt != zuletzt) {
                    zuletzt = jetzt
                    schreiben("VERBINDUNG", jetzt.name)
                }
            },
        )
        schreiben("GERAET", b.adresse.geraet)
        schreiben("CHATS_AM_PC", runCatching { b.verlauf.gespraeche().size }.getOrNull())
    }

    companion object {
        const val GRENZE = 1_000_000L
        const val DATEI = "rohrpost.log"

        fun fehlerText(fehler: Throwable): String {
            val stellen = fehler.stackTrace.filter { it.className.startsWith("de.m3n5ch.") }.take(5)
                .joinToString(" < ") { "${it.fileName}:${it.lineNumber}" }
            val art = if (fehler is Netzfehler || fehler is Protokollfehler) " [${Fehlercode.text(Fehlercode.von(fehler))}]" else ""
            return fehler.javaClass.simpleName.ifEmpty { "Ausnahme" } + art + if (stellen.isEmpty()) "" else " bei $stellen"
        }
    }
}

/** Das Logbuch dieses PCs, im Ordner der Ablage. */
internal val logbuch: Logbuch by lazy { Logbuch(datenordner().resolve(Logbuch.DATEI)) }
