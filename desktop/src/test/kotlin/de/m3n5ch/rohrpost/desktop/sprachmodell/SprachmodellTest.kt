package de.m3n5ch.rohrpost.desktop.sprachmodell

import com.sun.net.httpserver.HttpServer
import de.m3n5ch.rohrpost.desktop.sprache.Ton
import java.nio.file.Path
import java.io.ByteArrayInputStream
import java.net.InetSocketAddress
import java.nio.file.Files
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

// Sprachmodell am PC: feste Summe, Fortsetzen, Host-Prüfung, WAV im Speicher, whisper-server als Kindprozess (hier ein Stand-in).
class SprachmodellTest {
    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
    private val inhalt = ByteArray(200_000) { (it * 31).toByte() }
    private fun lieferung(b: ByteArray = inhalt, summe: String = sha(b)) = Lieferung("m.bin", "https://huggingface.co/x", b.size.toLong(), summe)

    @Test
    fun festeWerteDesModells() {
        assertEquals(574_041_195L, Lieferung.MODELL.groesse)
        assertEquals("15e92e3db0993c52fffa781513eec9253475331c1be808f8fb409285c9d9d030", Lieferung.MODELL.sha256)
        assertTrue(Lieferung.MODELL.url.contains("/resolve/d9431a78952938533dc46e75395a9b0b7237fa69/"))
    }

    @Test
    fun sha256Testvektor() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", Pruefsumme.sha256(ByteArrayInputStream("abc".toByteArray())))
    }

    @Test
    fun ladenPruefenUmbenennen() {
        val ordner = Files.createTempDirectory("modell")
        val r = Herunterlader(ordner, oeffnen = { _, ab -> Antwort(if (ab > 0) 206 else 200, null, ByteArrayInputStream(inhalt, ab.toInt(), inhalt.size - ab.toInt())) })
            .laden(lieferung())
        assertIs<Ergebnis.Fertig>(r)
        assertTrue(Files.exists(ordner.resolve("m.bin")))
        assertFalse(Files.exists(ordner.resolve("m.bin.teil")))
    }

    @Test
    fun falscheSummeWirdGeloescht() {
        val ordner = Files.createTempDirectory("modell")
        val r = Herunterlader(ordner, oeffnen = { _, _ -> Antwort(200, null, ByteArrayInputStream(inhalt)) }).laden(lieferung(summe = "0".repeat(64)))
        assertEquals(Ergebnis.Gescheitert("PRUEFSUMME"), r)
        assertTrue(Files.list(ordner).use { it.count() } == 0L)
    }

    @Test
    fun setztNachAbbruchFort() {
        val ordner = Files.createTempDirectory("modell")
        Files.write(ordner.resolve("m.bin.teil"), inhalt.copyOf(50_000))
        var ersteAb = -1L
        val r = Herunterlader(ordner, oeffnen = { _, ab ->
            if (ersteAb < 0) ersteAb = ab
            Antwort(206, null, ByteArrayInputStream(inhalt, ab.toInt(), inhalt.size - ab.toInt()))
        }).laden(lieferung())
        assertIs<Ergebnis.Fertig>(r)
        assertEquals(50_000L, ersteAb)
    }

    @Test
    fun reissenDerVerbindungHeiltSich() {
        val ordner = Files.createTempDirectory("modell")
        var aufrufe = 0
        val r = Herunterlader(ordner, versuche = 3, oeffnen = { _, ab ->
            aufrufe++
            val ende = if (aufrufe == 1) 80_000 else inhalt.size
            Antwort(if (ab > 0) 206 else 200, null, ByteArrayInputStream(inhalt, ab.toInt(), ende - ab.toInt()))
        }).laden(lieferung())
        assertIs<Ergebnis.Fertig>(r)
        assertEquals(2, aufrufe)
    }

    @Test
    fun fremderHostUndWeiterleitungDorthinWerdenAbgelehnt() {
        val ordner = Files.createTempDirectory("modell")
        val fremd = Lieferung("m.bin", "https://example.org/x", 10, "0".repeat(64))
        assertEquals(Ergebnis.Gescheitert("HOST"), Herunterlader(ordner, oeffnen = { _, _ -> error("darf nicht") }).laden(fremd))
        val sprung = Herunterlader(ordner, oeffnen = { _, _ -> Antwort(302, "http://huggingface.co/x", ByteArrayInputStream(ByteArray(0))) }).laden(lieferung())
        assertEquals(Ergebnis.Gescheitert("HOST"), sprung)
        val cdn = Herunterlader(ordner, oeffnen = { u, _ ->
            if (u.startsWith("https://huggingface.co")) Antwort(302, "https://us.aws.cdn.hf.co/y", ByteArrayInputStream(ByteArray(0)))
            else Antwort(200, null, ByteArrayInputStream(inhalt))
        }).laden(lieferung())
        assertIs<Ergebnis.Fertig>(cdn)
    }

    @Test
    fun wavKopfUndLaenge() {
        val w = Wav.aus(Ton(ShortArray(16_000) { 100 }, 16_000))
        assertEquals(44 + 32_000, w.size)
        assertEquals("RIFF", String(w, 0, 4))
        assertEquals("WAVE", String(w, 8, 4))
        assertEquals(0x80, w[24].toInt() and 0xFF) // 16000 = 0x3E80
        assertEquals(0x3E, w[25].toInt())
    }

    @Test
    fun jsonText() {
        assertEquals("Grüße \"Mia\"\nok", Wav.textAusJson("""{"text":"Gr\u00fc\u00dfe \"Mia\"\nok"}"""))
        assertNull(Wav.textAusJson("""{"fehler":1}"""))
    }

    @Test
    fun kindprozessStandInSchreibtAbUndHeiltSich() {
        var start = 0
        val modi = mutableListOf<Abschreiber.Modus>()
        val a = Abschreiber(Files.createTempFile("e", ".exe"), Files.createTempFile("m", ".bin"), bereitSekunden = 5, starten = { port, m ->
            start++
            modi += m
            // Erster Start (Grafikkarte): Prozess stirbt sofort. Zweiter (CPU): antwortet.
            if (start == 1) return@Abschreiber Abschreiber.Kindprozess({ false }) {}
            val s = HttpServer.create(InetSocketAddress("127.0.0.1", port), 0)
            s.createContext("/") { x ->
                val ant = if (x.requestURI.path == "/inference") {
                    assertTrue(String(x.requestBody.readAllBytes(), Charsets.ISO_8859_1).contains("RIFF"))
                    """{"text":" Hallo Welt "}""".toByteArray()
                } else ByteArray(0)
                x.sendResponseHeaders(200, if (ant.isEmpty()) -1 else ant.size.toLong())
                if (ant.isNotEmpty()) x.responseBody.write(ant)
                x.close()
            }
            s.start()
            Abschreiber.Kindprozess({ true }) { s.stop(0) }
        })
        a.use { assertEquals("Hallo Welt", it.abschreiben(Ton(ShortArray(8000), 16_000))) }
        assertEquals(listOf(Abschreiber.Modus.AUTO, Abschreiber.Modus.CPU), modi)
    }

    @Test
    fun scheitertDasVorwaermenGehtEsAufDerCpuWeiter() {
        val a = Abschreiber(Path.of("w"), Path.of("m"), bereitSekunden = 1, starten = { _, _ -> Abschreiber.Kindprozess({ false }) {} })
        a.use {
            it.vorwaermen()
            assertEquals(Abschreiber.Modus.CPU, it.modus)
        }
    }

    @Test
    fun fehlerBeiDerAnfrageSchaltetNichtAufCpu() {
        var start = 0
        val modi = mutableListOf<Abschreiber.Modus>()
        val a = Abschreiber(Files.createTempFile("e", ".exe"), Files.createTempFile("m", ".bin"), bereitSekunden = 5, starten = { port, m ->
            start++
            modi += m
            val s = HttpServer.create(InetSocketAddress("127.0.0.1", port), 0)
            val ersterStart = start == 1
            s.createContext("/") { x ->
                x.requestBody.readAllBytes()
                val ant = if (x.requestURI.path == "/inference" && !ersterStart) """{"text":"ok"}""".toByteArray() else ByteArray(0)
                val fehler = x.requestURI.path == "/inference" && ersterStart
                x.sendResponseHeaders(if (fehler) 500 else 200, if (ant.isEmpty()) -1 else ant.size.toLong())
                if (ant.isNotEmpty()) x.responseBody.write(ant)
                x.close()
            }
            s.start()
            Abschreiber.Kindprozess({ true }) { s.stop(0) }
        })
        a.use { assertEquals("ok", it.abschreiben(Ton(ShortArray(8000), 16_000))) }
        assertEquals(listOf(Abschreiber.Modus.AUTO, Abschreiber.Modus.AUTO), modi)
    }

    @Test
    fun geschlossenStartetNichtMehr() {
        var start = 0
        val a = Abschreiber(Files.createTempFile("e", ".exe"), Files.createTempFile("m", ".bin"), starten = { _, _ -> start++; Abschreiber.Kindprozess({ true }) {} })
        a.close()
        assertNull(a.abschreiben(Ton(ShortArray(100), 16_000)))
        assertEquals(0, start)
    }

    @Test
    fun wavKopfByteGenau() {
        val w = Wav.aus(Ton(ShortArray(3) { (it + 1).toShort() }, 16_000))
        val soll = "52494646" + "2a000000" + "57415645" + "666d7420" + "10000000" + "0100" + "0100" + "803e0000" + "007d0000" + "0200" + "1000" +
            "64617461" + "06000000" + "010002000300"
        assertEquals(soll, w.joinToString("") { "%02x".format(it) })
    }

    @Test
    fun formularEnthaeltFelderUndDatei() {
        val f = String(Wav.formular(byteArrayOf(1, 2), "G", "de"), Charsets.ISO_8859_1)
        assertTrue(f.startsWith("--G\r\n"))
        assertTrue(f.contains("name=\"file\"; filename=\"a.wav\""))
        assertTrue(f.contains("name=\"response_format\"\r\n\r\njson"))
        assertTrue(f.endsWith("\r\n--G--\r\n"))
    }

    @Test
    fun ohneProgrammNichtBereit() {
        assertFalse(Abschreiber.bereit(Files.createTempDirectory("x").resolve("fehlt.exe"), Files.createTempFile("m", ".bin")))
    }
}

class EngineTest {
    @Test
    fun findetBeigelegtesProgramm() {
        val r = Files.createTempDirectory("res")
        assertNull(Engine.finden(r.toString()))
        assertNull(Engine.finden(null))
        Files.createDirectories(r.resolve("whisper"))
        Files.write(r.resolve("whisper").resolve(Engine.NAME), byteArrayOf(1))
        assertNull(Engine.finden(r.toString())) // falsche Summe: nicht benutzen
        val soll = Pruefsumme.sha256(r.resolve("whisper").resolve(Engine.NAME))
        assertEquals(r.resolve("whisper").resolve(Engine.NAME), Engine.finden(r.toString(), soll))
    }
}
