package de.m3n5ch.rohrpost.server

import java.sql.Connection
import java.sql.SQLException
import javax.sql.DataSource

/**
 * Zugang zur Datenbank (MariaDB 12.3, in Tests auch H2 im Modus MariaDB). Alle Zugriffe laufen über
 * [transaktion]: eine Verbindung, eine Transaktion, bei einem Fehler zurückgerollt.
 *
 * Das Schema legt nur [migrieren] an, aufgerufen mit `server migrieren` und dem Konto für Migrationen.
 * Der laufende Dienst prüft nur, ob das Schema passt ([schema]), und braucht nur Rechte auf Daten.
 */
class Datenbank(private val quelle: DataSource) : AutoCloseable {
    fun <T> transaktion(block: (Connection) -> T): T {
        quelle.connection.use { verbindung ->
            verbindung.autoCommit = false
            verbindung.transactionIsolation = Connection.TRANSACTION_READ_COMMITTED
            try {
                val ergebnis = block(verbindung)
                verbindung.commit()
                return ergebnis
            } catch (fehler: Throwable) {
                try {
                    verbindung.rollback()
                } catch (_: SQLException) {
                    // Der ursprüngliche Fehler zählt
                }
                throw fehler
            }
        }
    }

    /** Schließt den Verbindungsvorrat, wenn die Quelle einen hat. */
    override fun close() {
        (quelle as? AutoCloseable)?.close()
    }

    /** Stand des Schemas, 0 ohne Tabelle `schema_version`. */
    fun schema(): Int = transaktion { v ->
        try {
            v.prepareStatement("SELECT MAX(version) FROM schema_version").use { a ->
                a.executeQuery().use { if (it.next()) it.getInt(1) else 0 }
            }
        } catch (_: SQLException) {
            0
        }
    }

    /** Spielt alle fehlenden Schritte aus `db/V<n>.sql` ein, in einer Transaktion je Schritt. */
    fun migrieren(jetzt: Long = System.currentTimeMillis()): Int {
        transaktion { v ->
            v.createStatement().use {
                it.execute("CREATE TABLE IF NOT EXISTS schema_version (version INT NOT NULL PRIMARY KEY, angelegt BIGINT NOT NULL)")
            }
        }
        val stand = schema()
        for (version in (stand + 1)..SCHEMA) {
            val text = Datenbank::class.java.getResourceAsStream("/db/V$version.sql")?.use { String(it.readBytes()) }
                ?: error("Migration $version fehlt")
            transaktion { v ->
                for (anweisung in anweisungen(text)) v.createStatement().use { it.execute(anweisung) }
                v.prepareStatement("INSERT INTO schema_version (version, angelegt) VALUES (?, ?)").use {
                    it.setInt(1, version)
                    it.setLong(2, jetzt)
                    it.executeUpdate()
                }
            }
        }
        return schema()
    }

    /**
     * Nach dem Zurückspielen einer Sicherung des Servers (seit M7c, `server wiederhergestellt`, mit dem Konto
     * für Migrationen, docs/BETRIEB.md). Die Sicherung ist älter als das, was die Handys schon kennen:
     *
     * - Einmalige Prekeys (EC und Kyber) fallen weg. Darunter wären solche, die ein Handy schon verbraucht hat,
     *   eine Nachricht damit könnte es nicht lesen. Bis die Handys nachgeladen haben, gehen Bündel mit
     *   signiertem Prekey und letztem Ausweg hinaus.
     * - Ein neuer [Speicher.stand]: Daran sehen die Handys, dass sie alle ihre Prekeys neu hochladen müssen.
     * - Offene Einladungen, Kopplungen, Anfragen und Rückholungen fallen weg, darunter wären schon eingelöste.
     * - Neue Nachrichten bekommen Kennungen weit über allen alten: ab der Uhrzeit in Millisekunden mal 1000
     *   ([KENNUNG_JE_MS]). So weit kommt kein Server mit einer Nachricht nach der anderen, auch nicht nach
     *   mehreren Wiederherstellungen. Die Handys merken sich Kennungen, die sie schon hatten, und würden eine
     *   neue Nachricht mit alter Kennung als doppelt verwerfen.
     * - Ein neuer [Speicher.wechsel]: Die Handys schicken noch einmal, was in der Zwischenzeit im Postfach lag.
     *
     * Vergisst jemand den Befehl, holt der Dienst alles nach ([Rueckspielwaechter], [neuerStand]). Die Kennungen hebt er bei
     * jedem Start selbst an ([Speicher.kennungenHeben]).
     *
     * Liefert den neuen Stand.
     */
    fun wiederhergestellt(jetzt: Long = System.currentTimeMillis()): String {
        val stand = neuerStand(jetzt)
        val hoechste = transaktion { v ->
            v.prepareStatement("SELECT COALESCE(MAX(kennung), 0) FROM nachrichten").use { a ->
                a.executeQuery().use { it.next(); it.getLong(1) }
            }
        }
        val naechste = maxOf(hoechste + 1, jetzt * KENNUNG_JE_MS)
        transaktion { v ->
            val h2 = v.metaData.databaseProductName.contains("H2", ignoreCase = true)
            v.createStatement().use {
                it.execute(
                    if (h2) "ALTER TABLE nachrichten ALTER COLUMN kennung RESTART WITH $naechste"
                    else "ALTER TABLE nachrichten AUTO_INCREMENT = $naechste",
                )
            }
        }
        return stand
    }

    /** Der Teil von [wiederhergestellt], für den Rechte auf Daten genügen. Liefert den neuen Stand. */
    internal fun neuerStand(jetzt: Long): String {
        val stand = ByteArray(16).also { java.security.SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        transaktion { v ->
            v.createStatement().use { a ->
                a.executeUpdate("DELETE FROM prekeys WHERE art IN (${Speicher.EINMAL}, ${Speicher.EINMAL_KYBER})")
                a.executeUpdate("DELETE FROM einladungen")
                a.executeUpdate("DELETE FROM kopplungen")
                a.executeUpdate("DELETE FROM anfragen")
                a.executeUpdate("DELETE FROM rueckholungen")
            }
            v.prepareStatement("UPDATE serverstand SET stand = ?, geaendert = ? WHERE nummer = 1").use {
                it.setString(1, stand)
                it.setLong(2, jetzt)
                check(it.executeUpdate() == 1) { "Kein Serverstand" }
            }
            Speicher.wechselSetzen(v)
        }
        return stand
    }

    companion object {
        /** Nach [wiederhergestellt] beginnen die Kennungen der Nachrichten bei der Uhrzeit (ms) mal diesem Wert. */
        const val KENNUNG_JE_MS = 1000L

        /** Schema, das dieser Stand des Servers braucht. */
        const val SCHEMA = 10

        /** Teilt eine Migration an Semikolons am Zeilenende, Kommentarzeilen mit `--` fallen weg. */
        internal fun anweisungen(text: String): List<String> = text.lines()
            .filterNot { it.trimStart().startsWith("--") }
            .joinToString("\n")
            .split(Regex(";\\s*(\\n|$)"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
    }
}
