package de.m3n5ch.rohrpost.server

import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption

/**
 * Merkt, ob die Datenbank aus einer Sicherung zurückgespielt wurde, auch wenn niemand `server wiederhergestellt` aufgerufen
 * hat, beim Start und im laufenden Betrieb. Dazu zählt der Dienst alle [Waechter.PROBE_MS] und beim Beenden eine Zahl hoch,
 * erst in der Datenbank, dann in [datei]. Die Datei liegt im Ordner der Anhänge, aber nicht unter `sicherungen`, und wird
 * deshalb nicht mitgesichert (docs/BETRIEB.md). Steht in der Datenbank weniger als in der Datei oder gar nichts, ist die
 * Datenbank älter. Fehlt die Datei, obwohl die Datenbank schon gezählt hat, ist die Maschine neu.
 *
 * Ein Absturz zwischen beiden Schritten lässt die Datei höchstens zurück, das löst nichts aus. Ein Irrtum schadet
 * nicht: Die Handys laden Prekeys neu hoch und schicken Unbestätigtes noch einmal, offene Einladungen verfallen.
 *
 * [zurueckgespielt] läuft, sobald die Datenbank aufgeräumt ist, auch wenn danach das Zählen scheitert.
 */
internal class Rueckspielwaechter(private val db: Datenbank, private val datei: Path, private val zurueckgespielt: () -> Unit = {}) {
    private var gehoben = false

    /**
     * Vergleicht und zählt weiter: einmal vor dem ersten Zugriff eines Geräts, danach regelmäßig. Liefert `true`, wenn die
     * Datenbank zurückgespielt war und jetzt aufgeräumt ist. Scheitert es, bleibt alles stehen, was darauf hinweist, und
     * der nächste Aufruf versucht es wieder.
     */
    @Synchronized
    fun pruefen(jetzt: Long): Boolean {
        val inDatei = lesen()
        val inDb = zahl()
        val zurueck = if (inDatei == null) inDb != null else inDb == null || inDb < inDatei
        // Lässt sich die Datei gar nicht anlegen, sagt ihr Fehlen nichts. Sonst räumte jeder Neustart wieder auf.
        if (inDatei == null && inDb != null) schreiben(inDb + 1)
        val neu = maxOf(inDb ?: 0, inDatei ?: 0) + 1
        if (zurueck) {
            db.neuerStand(jetzt)
            gehoben = false
            zaehlen(neu)
            zurueckgespielt()
        } else {
            zaehlen(neu)
        }
        if (!gehoben) {
            Speicher(db).kennungenHeben(jetzt)
            gehoben = true
        }
        schreiben(neu)
        return zurueck
    }

    private fun zahl(): Long? = db.transaktion { v ->
        v.prepareStatement("SELECT geaendert FROM serverstand WHERE nummer = $ZEILE").use { a ->
            a.executeQuery().use { if (it.next()) it.getLong(1) else null }
        }
    }

    private fun zaehlen(neu: Long) = db.transaktion { v ->
        val geaendert = v.prepareStatement("UPDATE serverstand SET geaendert = ? WHERE nummer = $ZEILE").use {
            it.setLong(1, neu)
            it.executeUpdate()
        }
        if (geaendert == 0) {
            v.prepareStatement("INSERT INTO serverstand (nummer, stand, geaendert) VALUES ($ZEILE, '', ?)").use {
                it.setLong(1, neu)
                it.executeUpdate()
            }
        }
    }

    private fun schreiben(neu: Long) {
        val teil = datei.resolveSibling("${datei.fileName}.neu")
        FileChannel.open(teil, StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING).use {
            it.write(ByteBuffer.wrap(neu.toString().toByteArray()))
            it.force(true)
        }
        Files.move(teil, datei, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }

    private fun lesen(): Long? = try {
        Files.readString(datei).trim().toLongOrNull()
    } catch (_: NoSuchFileException) {
        null
    }

    private companion object {
        /** Eigene Zeile in `serverstand`, neben dem Stand (1) und [Speicher.wechsel] (2). */
        const val ZEILE = 3
    }
}
