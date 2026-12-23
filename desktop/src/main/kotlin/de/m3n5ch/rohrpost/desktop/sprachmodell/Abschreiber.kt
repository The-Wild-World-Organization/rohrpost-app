package de.m3n5ch.rohrpost.desktop.sprachmodell

import de.m3n5ch.rohrpost.desktop.sprache.Ton
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration

/**
 * whisper.cpp als Kindprozess (`whisper-server`, nur `127.0.0.1`, zufälliger Port): Das Modell wird einmal geladen,
 * der Ton geht als WAV aus dem Arbeitsspeicher per HTTP hinein, nie über eine Datei auf der Platte. Der Prozess
 * schreibt nichts mit (Ausgabe verworfen, Regel 4) und endet mit [close].
 *
 * Selbstheilend: Ist der Prozess weg oder antwortet nicht, startet [abschreiben] ihn neu (bis [NEUSTARTS]-mal je
 * Aufruf). Scheitert der Start mit der Grafikkarte, geht es auf der CPU weiter ([modus] wird dann [Modus.CPU]).
 */
internal class Abschreiber(
    private val engine: Path,
    private val modell: Path,
    modus: Modus = Modus.AUTO,
    private val threads: Int = maxOf(2, Runtime.getRuntime().availableProcessors() / 2),
    private val log: (String, Any?) -> Unit = { _, _ -> },
    private val bereitSekunden: Long = 120,
    private val starten: (Int, Modus) -> Kindprozess = { port, m -> prozessStarten(engine, modell, port, m, threads) },
) : AutoCloseable {
    /** Handle auf den Kindprozess: lebt er noch, und beenden. */
    class Kindprozess(val lebt: () -> Boolean, private val beenden: () -> Unit) : AutoCloseable {
        override fun close() = beenden()
    }

    /** Der Prozess ist nicht hochgekommen (gestorben oder nicht bereit): Hier kann die Grafikkarte schuld sein. */
    private class StartFehler : IOException("Start")

    enum class Modus { AUTO, CPU }

    @Volatile
    var modus: Modus = modus
        private set
    @Volatile
    private var kind: Kindprozess? = null

    @Volatile
    private var geschlossen = false
    private var port = 0
    private val client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()

    /** Lädt das Modell schon einmal, damit die nächste Abschrift gleich beginnt. Scheitert still, [abschreiben] versucht es neu. */
    @Synchronized
    fun vorwaermen() {
        if (geschlossen || kind != null) return
        try {
            hochfahren()
        } catch (e: IOException) {
            herunterfahren()
            startBewerten(e)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }

    /** Nur ein Start, der scheitert, spricht für die Grafikkarte; ein Fehler bei der Anfrage nicht. */
    private fun startBewerten(e: IOException) {
        if (e !is StartFehler || modus != Modus.AUTO) return
        modus = Modus.CPU
        log("SPRACHMODELL_NUR_CPU", null)
    }

    /** Schreibt [ton] ab. Leer, wenn nichts zu verstehen war, null, wenn es auch nach Neustarts nicht ging. */
    @Synchronized
    fun abschreiben(ton: Ton): String? {
        val wav = Wav.aus(ton)
        repeat(NEUSTARTS + 1) {
            if (geschlossen) return null
            try {
                if (kind == null) hochfahren()
                return anfragen(wav)
            } catch (_: java.net.http.HttpTimeoutException) {
                // Zu lang für diesen PC: nicht noch einmal, der Prozess rechnet womöglich noch, also weg damit.
                log("SPRACHMODELL_ZEITUEBERSCHREITUNG", null)
                herunterfahren()
                return null
            } catch (e: IOException) {
                log("SPRACHMODELL_ABSCHRIFT_FEHLER", e.javaClass.simpleName)
                herunterfahren()
                startBewerten(e)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return null
            }
        }
        return null
    }

    private fun hochfahren() {
        port = ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { it.localPort }
        val k = starten(port, modus)
        kind = k
        val ende = System.nanoTime() + bereitSekunden * 1_000_000_000L
        while (System.nanoTime() < ende) {
            if (geschlossen) {
                herunterfahren()
                throw IOException("geschlossen")
            }
            if (!k.lebt()) throw StartFehler()
            try {
                val r = client.send(
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:$port/")).timeout(Duration.ofSeconds(2)).GET().build(),
                    HttpResponse.BodyHandlers.discarding(),
                )
                if (r.statusCode() == 200) {
                    log("SPRACHMODELL_BEREIT", modus.name)
                    return
                }
            } catch (_: IOException) {
                // noch nicht bereit
            }
            Thread.sleep(250)
        }
        throw StartFehler()
    }

    private fun anfragen(wav: ByteArray): String {
        val grenze = "rohrpost" + System.nanoTime()
        val r = client.send(
            HttpRequest.newBuilder(URI.create("http://127.0.0.1:$port/inference")).timeout(Duration.ofMinutes(10))
                .header("Content-Type", "multipart/form-data; boundary=$grenze")
                .POST(HttpRequest.BodyPublishers.ofByteArray(Wav.formular(wav, grenze, "de"))).build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        if (r.statusCode() != 200) throw IOException("Status")
        return Wav.textAusJson(r.body())?.trim() ?: throw IOException("Antwort")
    }

    private fun herunterfahren() {
        try { kind?.close() } catch (_: Exception) {
            // schon weg
        }
        kind = null
    }

    override fun close() {
        geschlossen = true
        herunterfahren()
    }

    companion object {
        const val NEUSTARTS = 2

        /** Sind Programm und Modell da? Sonst bietet die Oberfläche die Abschrift gar nicht an. */
        fun bereit(engine: Path, modell: Path) = Files.isRegularFile(engine) && Files.isRegularFile(modell)

        fun prozessStarten(engine: Path, modell: Path, port: Int, modus: Modus, threads: Int): Kindprozess {
            val befehl = mutableListOf(
                engine.toString(), "--host", "127.0.0.1", "--port", port.toString(),
                "-m", modell.toString(), "-l", "de", "-t", threads.toString(), "--no-timestamps",
            )
            if (modus == Modus.CPU) befehl += "-ng"
            val p = ProcessBuilder(befehl).directory(engine.parent.toFile())
                .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
            return Kindprozess(p::isAlive) {
                p.destroy()
                if (!p.waitFor(3, java.util.concurrent.TimeUnit.SECONDS)) p.destroyForcibly()
            }
        }
    }
}
