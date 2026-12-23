package de.m3n5ch.rohrpost.desktop.sprachmodell

import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.time.Duration
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/** Antwort auf eine Anfrage: Status, Länge ab dem Anfang der Antwort und der Datenstrom. */
internal class Antwort(val status: Int, val ort: String?, val daten: InputStream)

internal sealed interface Ergebnis {
    data object Fertig : Ergebnis
    data object Abgebrochen : Ergebnis
    /** [grund] ist ein fester Name, nie der Text einer Ausnahme (Regel 4). */
    data class Gescheitert(val grund: String) : Ergebnis
}

/**
 * Lädt eine [Lieferung] in den Ordner [ziel]: nur https und nur von den erlaubten Hosts (auch nach jeder
 * Weiterleitung), in `<name>.teil`, mit Fortsetzen (Range) nach Abbruch, am Ende Größe und SHA-256 prüfen, dann
 * umbenennen. Eine Datei mit falscher Summe wird gelöscht und nie benutzt. Selbstheilend: Reißt die Verbindung
 * ab oder kommt [stehtMs] lang nichts mehr, wird bis zu [versuche]-mal ab der erreichten Stelle weitergemacht.
 */
internal class Herunterlader(
    private val ziel: Path,
    private val hosts: List<String> = Lieferung.ERLAUBTE_HOSTS,
    private val versuche: Int = 5,
    private val stehtMs: Long = 60_000,
    private val log: (String, Any?) -> Unit = { _, _ -> },
    private val oeffnen: (url: String, ab: Long) -> Antwort = ::netz,
) {
    @Volatile
    private var abbruch = false

    @Volatile
    private var strom: InputStream? = null

    /** Hört auf, auch wenn die Verbindung gerade steht. Danach lädt dieser Herunterlader nichts mehr. */
    fun abbrechen() {
        abbruch = true
        strom?.let { schliessen(it) }
    }

    private fun schliessen(s: InputStream) {
        try {
            s.close()
        } catch (_: IOException) {
            // schon zu
        }
    }

    fun laden(l: Lieferung, fortschritt: (Long) -> Unit = {}): Ergebnis {
        Files.createDirectories(ziel)
        val fertig = ziel.resolve(l.name)
        val teil = ziel.resolve(l.name + ".teil")
        if (Files.exists(fertig) && stimmt(fertig, l)) return Ergebnis.Fertig
        Files.deleteIfExists(fertig)
        var fehler = "NETZ"
        repeat(versuche) { versuch ->
            if (abbruch) return Ergebnis.Abgebrochen
            try {
                when (val r = ziehen(l, teil, fortschritt)) {
                    is Ergebnis.Fertig -> {
                        if (!stimmt(teil, l)) {
                            Files.deleteIfExists(teil)
                            log("SPRACHMODELL_PRUEFSUMME_FALSCH", null)
                            return Ergebnis.Gescheitert("PRUEFSUMME")
                        }
                        Files.move(teil, fertig, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
                        log("SPRACHMODELL_GELADEN", null)
                        return Ergebnis.Fertig
                    }
                    is Ergebnis.Abgebrochen -> return r
                    is Ergebnis.Gescheitert -> {
                        if (r.grund != "NETZ") return r
                        fehler = r.grund
                    }
                }
            } catch (e: IOException) {
                if (abbruch) return Ergebnis.Abgebrochen
                fehler = "NETZ"
            }
            log("SPRACHMODELL_NEUER_VERSUCH", versuch + 1)
            try {
                Thread.sleep(minOf(30_000L, 1_000L shl versuch))
            } catch (_: InterruptedException) {
                return Ergebnis.Abgebrochen
            }
        }
        return Ergebnis.Gescheitert(fehler)
    }

    private fun stimmt(datei: Path, l: Lieferung) = Files.size(datei) == l.groesse && Pruefsumme.sha256(datei) == l.sha256

    private fun ziehen(l: Lieferung, teil: Path, fortschritt: (Long) -> Unit): Ergebnis {
        var ab = if (Files.exists(teil)) Files.size(teil) else 0L
        if (ab > l.groesse) {
            Files.delete(teil)
            ab = 0
        }
        if (ab == l.groesse) return Ergebnis.Fertig
        var url = l.url
        var antwort: Antwort? = null
        for (sprung in 0..5) {
            if (!erlaubt(url)) return Ergebnis.Gescheitert("HOST")
            val a = oeffnen(url, ab)
            if (a.status in 300..399 && a.ort != null) {
                a.daten.close()
                url = URI.create(url).resolve(a.ort).toString()
                continue
            }
            antwort = a
            break
        }
        val a = antwort ?: return Ergebnis.Gescheitert("WEITERLEITUNG")
        if (a.status == 416) {
            // Der Rest passt nicht mehr zur Datei dort: Angefangenes verwerfen, nächster Versuch beginnt von vorn.
            a.daten.close()
            Files.deleteIfExists(teil)
            return Ergebnis.Gescheitert("NETZ")
        }
        strom = a.daten
        // Die Zeitgrenze der Anfrage gilt nur bis zum Kopf der Antwort: Steht der Rest, schließt der Wächter den Strom.
        val zuletzt = AtomicLong(System.nanoTime())
        val fertig = AtomicBoolean(false)
        Thread({
            while (!fertig.get()) {
                if (System.nanoTime() - zuletzt.get() > stehtMs * 1_000_000) {
                    log("SPRACHMODELL_STEHT", null)
                    schliessen(a.daten)
                    break
                }
                Thread.sleep(minOf(1_000L, stehtMs))
            }
        }, "Sprachmodell-Wächter").apply { isDaemon = true }.start()
        try {
            return empfangen(a, l, teil, ab, zuletzt, fortschritt)
        } finally {
            fertig.set(true)
            strom = null
        }
    }

    private fun empfangen(a: Antwort, l: Lieferung, teil: Path, start: Long, zuletzt: AtomicLong, fortschritt: (Long) -> Unit): Ergebnis {
        var ab = start
        a.daten.use { rein ->
            when {
                a.status == 206 -> Unit
                a.status == 200 -> if (ab > 0) {
                    // Der Server kennt kein Fortsetzen: von vorn.
                    Files.deleteIfExists(teil)
                    ab = 0
                }
                else -> return if (a.status in 500..599 || a.status == 429) Ergebnis.Gescheitert("NETZ") else Ergebnis.Gescheitert("HTTP_${a.status}")
            }
            Files.newOutputStream(teil, StandardOpenOption.CREATE, StandardOpenOption.APPEND).use { raus ->
                val puffer = ByteArray(1 shl 16)
                var summe = ab
                while (true) {
                    if (abbruch) return Ergebnis.Abgebrochen
                    val n = rein.read(puffer)
                    if (abbruch) return Ergebnis.Abgebrochen
                    if (n < 0) break
                    zuletzt.set(System.nanoTime())
                    summe += n
                    if (summe > l.groesse) {
                        raus.close()
                        Files.deleteIfExists(teil)
                        return Ergebnis.Gescheitert("ZU_GROSS")
                    }
                    raus.write(puffer, 0, n)
                    fortschritt(summe)
                }
                if (summe < l.groesse) return Ergebnis.Gescheitert("NETZ")
            }
        }
        return Ergebnis.Fertig
    }

    private fun erlaubt(url: String): Boolean {
        val u = runCatching { URI.create(url) }.getOrNull() ?: return false
        val h = u.host?.lowercase() ?: return false
        return u.scheme == "https" && hosts.any { h == it || h.endsWith(".$it") }
    }

    companion object {
        private val client: HttpClient by lazy {
            HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).connectTimeout(Duration.ofSeconds(20)).build()
        }

        /** Echte Anfrage, Weiterleitungen folgt [laden] selbst, damit jeder Sprung geprüft wird. */
        fun netz(url: String, ab: Long): Antwort {
            val b = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(60)).header("User-Agent", "Rohrpost-PC")
            if (ab > 0) b.header("Range", "bytes=$ab-")
            val r = client.send(b.GET().build(), HttpResponse.BodyHandlers.ofInputStream())
            return Antwort(r.statusCode(), r.headers().firstValue("location").orElse(null), r.body())
        }
    }
}
