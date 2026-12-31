package de.m3n5ch.rohrpost.server

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import de.m3n5ch.rohrpost.kern.Zertifikatsstelle
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.PosixFilePermissions
import kotlin.system.exitProcess

/** So viele Verbindungen zur Datenbank hält der Server höchstens offen. */
internal const val DB_VERBINDUNGEN = 8

/**
 * Einstellungen zur Laufzeit, alle aus der Umgebung (die Dienstdatei entsteht beim Einrichten des Servers). Geheimnisse stehen
 * nie in der Umgebung, dort steht nur der Pfad einer Datei, die nur der Dienst lesen kann.
 *
 * - `ROHRPOST_HOST`, `ROHRPOST_PORT`: Adresse, ohne Angabe `127.0.0.1:8080`
 * - `ROHRPOST_HEALTH_HOST`, `ROHRPOST_HEALTH_PORT`: eigener Port nur für `/health` (ohne Host `127.0.0.1`).
 *   Mit ihm gibt es `/health` auf dem Port für die App nicht mehr, so kommt es nie durch den Tunnel.
 * - `ROHRPOST_DB`: JDBC-Adresse von MariaDB, etwa `jdbc:mariadb://localhost/rohrpost?localSocket=…`
 * - `ROHRPOST_DB_BENUTZER`, `ROHRPOST_DB_KENNWORT_DATEI`: Konto, Kennwort nur als Datei (bei unix_socket leer)
 * - `ROHRPOST_ANHAENGE`: Ordner für verschlüsselte Anhänge
 * - `ROHRPOST_EINRICHTUNGSCODE_DATEI`: Code für das erste Konto (mindestens 20 Zeichen), danach wirkungslos
 * - `ROHRPOST_ERSATZCODE_DATEI`: Code für ein neues Handy des Eigentümers (mindestens 32 Zeichen, seit M7d), gilt einmal
 * - `ROHRPOST_FCM_DIENSTKONTO`: JSON-Datei des Firebase-Dienstkontos, ohne sie kein Push
 * - `ROHRPOST_ZERTIFIKAT_DATEI`: Schlüssel für Absenderzertifikate (Sealed Sender, `server zertifikat <datei>`),
 *   ohne sie senden die Apps offen
 * - `ROHRPOST_TURN_DATEI`: TURN-Schlüssel von Cloudflare Realtime TURN für Anrufe (seit M9a, zwei Zeilen
 *   `schluessel=…` und `token=…`, [CloudflareTurn.lesen]), ohne sie gibt es keinen Vermittlungsknoten
 * - `ROHRPOST_FEED_DATEI`: Patchnotes-Feed, je Zeile `<SHA-256 des Tokens in Hex> <Projektname>`, nur Hashes, nie die
 *   Token selbst; ohne Datei nimmt der Server keine Patchnotes an
 * - `ROHRPOST_BETREIBER_DATEI`: wer den Server betreibt, für `/datenschutz` und `/konto-loeschen` (Paket
 *   „Store-reif“, [Rechtliches]), kein Geheimnis, aber persönlich und deshalb nicht im Repo
 */
internal class Einstellungen(private val umgebung: (String) -> String? = System::getenv) {
    private fun wert(name: String): String? = umgebung(name)?.takeIf { it.isNotBlank() }
    private fun pflicht(name: String): String = wert(name) ?: fehlt(name)
    private fun fehlt(name: String): Nothing {
        Protokoll.fehler("Einstellung $name fehlt")
        exitProcess(2)
    }

    val host = wert("ROHRPOST_HOST") ?: "127.0.0.1"
    val port = wert("ROHRPOST_PORT")?.let { portAus("ROHRPOST_PORT", it) } ?: 8080
    val healthHost = wert("ROHRPOST_HEALTH_HOST") ?: "127.0.0.1"
    val healthPort = wert("ROHRPOST_HEALTH_PORT")?.let { portAus("ROHRPOST_HEALTH_PORT", it) }

    private fun portAus(name: String, text: String): Int = text.toIntOrNull()?.takeIf { it in 1..65535 } ?: run {
        Protokoll.fehler("Einstellung $name ist kein Port")
        exitProcess(2)
    }

    /**
     * Verbindungsvorrat aus HikariCP. Der eigene Vorrat des MariaDB-Treibers verlor unter gleichzeitigen Anfragen
     * Verbindungen, bis keine mehr übrig war und der Server hing (Befund B8, `DatenbankTest.andrangVerliertKeineVerbindung`).
     */
    fun datenbank(): Datenbank {
        val vorrat = HikariConfig()
        vorrat.jdbcUrl = pflicht("ROHRPOST_DB")
        wert("ROHRPOST_DB_BENUTZER")?.let { vorrat.username = it }
        wert("ROHRPOST_DB_KENNWORT_DATEI")?.let { vorrat.password = Files.readString(Path.of(it)).trim() }
        vorrat.poolName = "rohrpost"
        vorrat.maximumPoolSize = DB_VERBINDUNGEN
        return Datenbank(HikariDataSource(vorrat))
    }

    fun anhaenge() = Anhaenge(Path.of(pflicht("ROHRPOST_ANHAENGE")))

    // Fehlt die Datei, ist das gewollt (erstes Konto schon eingerichtet bzw. noch kein Dienstkonto): nur ein Hinweis.
    private fun datei(name: String): Path? = wert(name)?.let { Path.of(it) }?.takeIf { Files.exists(it) }

    fun einrichtungscode(): ByteArray? = code(
        "ROHRPOST_EINRICHTUNGSCODE_DATEI", 20,
        "Einrichten abgeschaltet (kein Einrichtungscode)", "Einrichtungscode nicht lesbar oder zu kurz, Einrichten abgeschaltet",
    )

    /** Ersatzcode für ein neues Handy des Eigentümers (seit M7d), länger als der Einrichtungscode. */
    fun ersatzcode(): ByteArray? = code(
        "ROHRPOST_ERSATZCODE_DATEI", ERSATZCODE_MIN,
        "Ersetzen abgeschaltet (kein Ersatzcode)", "Ersatzcode nicht lesbar oder zu kurz, Ersetzen abgeschaltet",
    )

    // Nur feste Texte im Protokoll (AGENTS.md, Regel 4), deshalb beide Meldungen als Parameter.
    private fun code(name: String, mindestens: Int, fehlt: String, kaputt: String): ByteArray? {
        val pfad = datei(name) ?: run {
            Protokoll.info(fehlt)
            return null
        }
        val code = runCatching { Files.readString(pfad).trim() }.getOrNull()
        if (code == null || code.length < mindestens) {
            Protokoll.fehler(kaputt)
            return null
        }
        return Speicher.sha256(code.toByteArray(Charsets.UTF_8))
    }

    fun zertifikate(): Zertifikatsstelle? {
        val pfad = datei("ROHRPOST_ZERTIFIKAT_DATEI") ?: run {
            Protokoll.info("Sealed Sender abgeschaltet (keine Zertifikatsdatei)")
            return null
        }
        return runCatching { Zertifikatsstelle.lesen(Files.readString(pfad)) }.getOrElse {
            Protokoll.fehler("Zertifikatsdatei nicht nutzbar, Sealed Sender abgeschaltet")
            null
        }
    }

    fun turn(): Turnquelle? {
        val pfad = datei("ROHRPOST_TURN_DATEI") ?: run {
            Protokoll.info("Vermittlungsknoten abgeschaltet (keine TURN-Datei)")
            return null
        }
        return runCatching { CloudflareTurn.aus(pfad) }.getOrElse {
            Protokoll.fehler("TURN-Datei nicht nutzbar, Vermittlungsknoten abgeschaltet")
            null
        }
    }

    fun betreiber(): List<String>? {
        val pfad = datei("ROHRPOST_BETREIBER_DATEI") ?: run {
            Protokoll.info("Angaben zum Betreiber fehlen (keine Betreiberdatei)")
            return null
        }
        return Rechtliches.betreiberAus(pfad) ?: run {
            Protokoll.fehler("Betreiberdatei hat nicht die erwartete Form")
            null
        }
    }

    /** Feed-Token (nur als Hash), `null` ohne Datei: dann nimmt der Server keine Patchnotes an. */
    fun feed(): Map<String, String>? {
        val pfad = datei("ROHRPOST_FEED_DATEI") ?: run {
            Protokoll.info("Patchnotes-Feed zu (keine Feed-Datei)")
            return null
        }
        return Feed.lesen(pfad) { Protokoll.fehler("Feed-Datei: Zeile $it passt nicht (Hash, Projektname oder doppelt)") }?.also { Protokoll.info("Patchnotes-Feed offen für ${it.size} Projekte") } ?: run {
            Protokoll.fehler("Feed-Datei hat nicht die erwartete Form")
            null
        }
    }

    fun pusher(): Pusher = datei("ROHRPOST_FCM_DIENSTKONTO")?.let { pfad ->
        runCatching { Fcm.aus(pfad).also { Protokoll.info("Push über FCM eingeschaltet") } }.getOrElse {
            Protokoll.fehler("Dienstkonto für FCM nicht nutzbar, Push abgeschaltet")
            null
        }
    } ?: KeinPush.also { Protokoll.info("Push abgeschaltet (kein Dienstkonto)") }
}

/**
 * `server migrieren` legt das Schema an oder hebt es an (mit dem Konto für Migrationen) und endet.
 * `server zertifikat <datei>` legt die Schlüssel für Sealed Sender an (nur für den Eigentümer, nie überschreiben)
 * und endet. `server wiederhergestellt` gehört genau einmal hinter das Zurückspielen einer Sicherung des Servers
 * (mit dem Konto für Migrationen, [Datenbank.wiederhergestellt]) und endet. `server konten` listet die Konten
 * (Kennung, angelegt, Geräte, ohne Namen) und `server konto-loeschen <kennung>` löscht eins, für Löschwünsche ohne
 * App (Paket „Store-reif“), beide mit dem Konto des Dienstes. Ohne Argument startet der Dienst. Er startet nur, wenn das Schema genau passt.
 */
fun main(args: Array<String>) {
    if (args.size == 2 && args[0] == "zertifikat") {
        exitProcess(zertifikatAnlegen(Path.of(args[1])))
    }
    val einstellungen = Einstellungen()
    val db = einstellungen.datenbank()
    if (args.size == 2 && args[0] == "konto-loeschen") {
        exitProcess(kontoLoeschen(db, einstellungen.anhaenge(), args[1]))
    }
    when (args.singleOrNull()) {
        "konten" -> {
            schemaPruefen(db)
            Speicher(db).konten().forEach { println(kontozeile(it)) }
            return
        }
        "migrieren" -> {
            val stand = db.migrieren()
            Protokoll.info("Schema $stand")
            return
        }
        "wiederhergestellt" -> {
            if (db.schema() != Datenbank.SCHEMA) {
                Protokoll.fehler("Schema passt nicht, zuerst migrieren")
                exitProcess(3)
            }
            db.wiederhergestellt()
            Protokoll.info("Neuer Serverstand gesetzt, Prekeys und Einladungen geleert")
            return
        }
        null -> Unit
        else -> {
            Protokoll.fehler("Unbekannter Befehl")
            exitProcess(2)
        }
    }
    if (db.schema() != Datenbank.SCHEMA) {
        Protokoll.fehler("Schema passt nicht, zuerst migrieren")
        exitProcess(3)
    }
    val bereich = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val dienst = dienst(
        db, einstellungen.anhaenge(), einstellungen.pusher(), einstellungen.einrichtungscode(), bereich,
        zertifikate = einstellungen.zertifikate(), ersatzcode = einstellungen.ersatzcode(), turn = einstellungen.turn(),
        betreiber = einstellungen.betreiber(),
        feedtoken = einstellungen.feed(),
        beimBeenden = { Runtime.getRuntime().addShutdownHook(Thread(it)) },
    )
    Protokoll.info("Rohrpost ${Baustand.VERSION} startet")
    val healthPort = einstellungen.healthPort
    if (healthPort != null) {
        if (healthPort == einstellungen.port) {
            Protokoll.fehler("Port für /health ist der Port für die App")
            exitProcess(2)
        }
        embeddedServer(CIO, port = healthPort, host = einstellungen.healthHost) { gesundheit(dienst) }.start(wait = false)
    }
    embeddedServer(CIO, port = einstellungen.port, host = einstellungen.host) {
        rohrpost(dienst, mitHealth = healthPort == null)
    }.start(wait = true)
}

private fun schemaPruefen(db: Datenbank) {
    if (db.schema() != Datenbank.SCHEMA) {
        Protokoll.fehler("Schema passt nicht, zuerst migrieren")
        exitProcess(3)
    }
}

/** Eine Zeile für `server konten`: Kennung, Tag des Anlegens (UTC), Zahl der Geräte, ob es einlädt. */
internal fun kontozeile(k: Speicher.Kontozeile): String =
    "${k.kennung}  ${java.time.Instant.ofEpochMilli(k.angelegt).toString().take(10)}  Geräte ${k.geraete}" + if (k.einladen) "  lädt ein" else ""

/**
 * `server konto-loeschen <kennung>`: löscht ein Konto wie `DELETE /v1/konto`, für Löschwünsche ohne App. Läuft der
 * Dienst, merkt ein noch verbundenes Gerät das spätestens bei der nächsten Anfrage (Anmeldung abgelehnt).
 */
internal fun kontoLoeschen(db: Datenbank, anhaenge: Anhaenge, kennung: String): Int {
    if (!Zugang.istKonto(kennung)) {
        Protokoll.fehler("Keine Kontokennung")
        return 2
    }
    schemaPruefen(db)
    return when (Speicher(db).kontoLoeschen(kennung)) {
        is Speicher.Loeschung.Geloescht -> {
            anhaenge.kontoLoeschen(kennung)
            Protokoll.info("Konto gelöscht")
            0
        }
        Speicher.Loeschung.Eigentuemer -> {
            Protokoll.fehler("Das Konto, das einlädt, wird nicht gelöscht")
            4
        }
        Speicher.Loeschung.Unbekannt -> {
            Protokoll.fehler("Konto unbekannt")
            5
        }
    }
}

/**
 * Schreibt eine neue [Zertifikatsstelle] in [datei], nur für den Besitzer lesbar. Eine vorhandene Datei bleibt
 * unangetastet: Mit neuer Wurzel müssten alle Apps sie erst nachfragen.
 */
internal fun zertifikatAnlegen(datei: Path): Int {
    if (Files.exists(datei)) {
        Protokoll.fehler("Zertifikatsdatei gibt es schon, sie wird nicht überschrieben")
        return 2
    }
    val text = Zertifikatsstelle.erzeugen().zuText()
    val rechte = PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------"))
    Files.createFile(datei, rechte)
    Files.writeString(datei, text, StandardOpenOption.TRUNCATE_EXISTING)
    Protokoll.info("Zertifikatsdatei angelegt")
    return 0
}

/** Baut den Dienst und startet Selbstprobe (alle 30 Sekunden) und Aufräumen (stündlich). */
internal fun dienst(
    db: Datenbank,
    anhaenge: Anhaenge,
    pusher: Pusher,
    einrichtungscode: ByteArray?,
    bereich: CoroutineScope,
    uhr: () -> Long = System::currentTimeMillis,
    inhalt: Pushinhalt = Pushinhalt.MIT_INHALT,
    hintergrund: Boolean = true,
    quittungMs: Long = Zustellung.QUITTUNG_MS,
    zertifikate: Zertifikatsstelle? = null,
    ersatzcode: ByteArray? = null,
    turn: Turnquelle? = null,
    betreiber: List<String>? = null,
    feedtoken: Map<String, String>? = null,
    beimBeenden: (() -> Unit) -> Unit = {},
): Dienst {
    val speicher = Speicher(db)
    val waechter = Waechter(speicher, db, uhr)
    val zustellung = Zustellung(speicher, pusher, bereich, inhalt, quittungMs) { waechter.fehler() }
    waechter.probe()
    if (hintergrund) {
        val rueckspiel = Rueckspielwaechter(db, anhaenge.zaehlerstand) {
            Protokoll.info("Datenbank ist älter als dieser Dienst: neuer Serverstand gesetzt, Prekeys und Einladungen geleert")
            zustellung.alleWecken()
        }
        // Nie auf Kosten des Starts: Scheitert es, läuft der Dienst wie bisher und versucht es weiter.
        val zaehlen = {
            runCatching { rueckspiel.pruefen(uhr()) }.onFailure { waechter.fehler(); Protokoll.fehler("Zählerstand nicht prüfbar", it) }
            Unit
        }
        zaehlen()
        beimBeenden(zaehlen)
        bereich.launch(Dispatchers.IO) {
            while (isActive) {
                delay(Waechter.PROBE_MS)
                waechter.probe()
                zaehlen()
            }
        }
        bereich.launch(Dispatchers.IO) {
            while (isActive) {
                runCatching {
                    anhaenge.loeschen(speicher.aufraeumen(uhr()))
                    anhaenge.teileAufraeumen(uhr(), 24L * 60 * 60 * 1000)
                    anhaenge.verwaiste(speicher::kontoBekannt)
                }
                    .onFailure { waechter.fehler(); Protokoll.fehler("Aufräumen fehlgeschlagen", it) }
                delay(60 * 60 * 1000L)
            }
        }
    }
    return Dienst(speicher, zustellung, anhaenge, waechter, einrichtungscode, uhr, zertifikate, ersatzcode, turn, betreiber = betreiber, feedtoken = feedtoken)
}
