package de.m3n5ch.rohrpost.desktop.galerie

import de.m3n5ch.rohrpost.kern.Ablage
import de.m3n5ch.rohrpost.kern.Nachrichtenkennung
import de.m3n5ch.rohrpost.kern.SpeicherAblage
import java.io.IOException
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.time.ZoneOffset
import java.util.Base64
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Galerie am PC mit nachgebautem Verlauf und einem Wegwerfordner, nur erfundene Daten. */
class GalerieTest {
    private val wurzel: Path = Files.createTempDirectory("galerie")
    private val ordner = Galerieordner(wurzel.resolve("Bilder").resolve("Rohrpost"), wurzel.resolve("Videos").resolve("Rohrpost"))
    private val ablage = SpeicherAblage()
    private val offen = ArrayList<AutoCloseable>()
    private val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()) + ByteArray(60) { it.toByte() }
    private val mp4 = byteArrayOf(0, 0, 0, 24) + "ftypisom".encodeToByteArray() + ByteArray(60) { it.toByte() }

    @Volatile private var an = true

    @AfterTest
    fun zu() {
        offen.forEach { it.close() }
        wurzel.toFile().deleteRecursively()
    }

    private fun kennung(n: Int) = Nachrichtenkennung(ByteArray(16) { n.toByte() })
    private fun posten(n: Int, art: String, name: String? = null) = Galerieposten("konto", kennung(n), 1_600_000_000_000L + n, 1_700_000_000_000L + n, Galerie.ziel(art, name)!!)

    private class Quelle(@Volatile var inhalt: Map<Galerieposten, ByteArray>) : Galeriequelle {
        val geschrieben = AtomicInteger()
        override fun posten(alle: Boolean) = inhalt.keys.toList()
        override fun schreiben(p: Galerieposten, aus: OutputStream) {
            geschrieben.incrementAndGet()
            // In kleinen Stücken, damit der Prüfer den Kopf zusammensetzen muss.
            inhalt.getValue(p).toList().chunked(5).forEach { aus.write(it.toByteArray()) }
        }
    }

    private fun dienst(quelle: Galeriequelle, a: Ablage = ablage, wo: () -> Galerieordner? = { ordner }) =
        Galeriedienst(quelle, a, { an }, wo, sammelnMs = 1, wiederholenMs = 20).also { offen += it }

    private fun dateien(p: Path): List<Path> = if (Files.isDirectory(p)) Files.list(p).use { s -> s.toList().sorted() } else emptyList()

    private fun warten(was: String, bedingung: () -> Boolean) {
        val ende = System.currentTimeMillis() + 10_000
        while (!bedingung()) {
            check(System.currentTimeMillis() < ende) { "Zeit um: $was" }
            Thread.sleep(5)
        }
    }

    private fun gemerkt() = ablage.schluessel(Galeriedienst.PRAEFIX).size

    @Test
    fun nurFotosOhneNamenUndVideosMitNamen() {
        assertEquals(Galerieziel(false, "image/jpeg", "jpg"), Galerie.ziel("image/JPEG; q=1", null))
        assertEquals(Galerieziel(true, "video/mp4", "mp4"), Galerie.ziel("video/mp4", "urlaub.exe"))
        assertNull(Galerie.ziel("image/jpeg", "bild.jpg"), "Bild als Datei bleibt in Rohrpost")
        assertNull(Galerie.ziel("video/mp4", null), "Videonotiz bleibt in Rohrpost")
        assertNull(Galerie.ziel("image/svg+xml", null))
        assertNull(Galerie.ziel("audio/ogg", null))
    }

    @Test
    fun dateinameKommtNieVomAbsender() =
        assertEquals("Rohrpost_20231114_221320_0a0b0c0d.jpg", Galerie.dateiname(1_700_000_000_000L, "0a0b0c0d0e0f", "jpg", ZoneOffset.UTC))

    @Test
    fun ordnerAusDerAntwortVonWindows() {
        fun b64(t: String) = Base64.getEncoder().encodeToString(t.encodeToByteArray())
        val o = Galerieordner.ausAntwort(b64("/Benutzer/Joerg/Bilder\n/Benutzer/Joerg/Videos") + "\r\n")!!
        assertTrue(o.bilder.endsWith("Joerg/Bilder/Rohrpost") && o.videos.endsWith("Videos/Rohrpost"))
        for (kaputt in listOf("", b64("/a"), b64("\n/a"), b64("relativ\n/a"), "%%")) assertNull(Galerieordner.ausAntwort(kaputt))
    }

    @Test
    fun legtFotosUndVideosAbUndNurEinmal() {
        val q = Quelle(mapOf(posten(1, "image/jpeg") to jpeg, posten(2, "video/mp4", "../../boese.exe") to mp4))
        val d = dienst(q)
        d.anstossen(alle = true)
        warten("beide gemerkt") { gemerkt() == 2 }
        val bild = dateien(ordner.bilder).single()
        assertContentEquals(jpeg, Files.readAllBytes(bild))
        assertEquals(1_700_000_000_001L, Files.getLastModifiedTime(bild).toMillis())
        assertTrue(dateien(ordner.videos).single().fileName.toString().matches(Regex("Rohrpost_202009\\d{2}_\\d{6}_02020202\\.mp4")))
        // Von Hand gelöscht heißt gelöscht, auch nach einem Neustart.
        Files.delete(bild)
        d.close()
        val neu = Quelle(q.inhalt + (posten(3, "image/jpeg") to jpeg))
        dienst(neu).anstossen()
        warten("drittes gemerkt") { gemerkt() == 3 }
        assertEquals(1, neu.geschrieben.get())
        assertEquals(1, dateien(ordner.bilder).size)
    }

    @Test
    fun ausgeschaltetSchreibtNichtsUndHoltBeimEinschaltenNach() {
        an = false
        val d = dienst(Quelle(mapOf(posten(1, "image/jpeg") to jpeg)))
        d.anstossen(alle = true)
        Thread.sleep(60)
        assertFalse(Files.exists(ordner.bilder))
        an = true
        d.anstossen(alle = true)
        warten("nachgeholt") { gemerkt() == 1 }
    }

    @Test
    fun ausschaltenHaeltEinGrossesVideoAn() {
        val p = posten(1, "video/mp4", "v.mp4")
        val quelle = object : Galeriequelle {
            override fun posten(alle: Boolean) = listOf(p)
            override fun schreiben(p: Galerieposten, aus: OutputStream) {
                aus.write(mp4)
                an = false
                repeat(10) { aus.write(ByteArray(300_000)) }
                error("hätte abbrechen müssen")
            }
        }
        val d = dienst(quelle)
        d.anstossen()
        warten("abgebrochen") { !an && dateien(ordner.videos).isEmpty() }
        d.close()
        assertEquals(0, gemerkt())
        assertNull(d.problem.value)
    }

    @Test
    fun falscherInhaltBleibtDraussenUndHaeltDenRestNichtAuf() {
        val q = Quelle(mapOf(posten(1, "image/jpeg") to "MZ kein Bild, ein Programm".encodeToByteArray(), posten(2, "image/png") to ByteArray(3), posten(3, "image/jpeg") to jpeg))
        dienst(q).anstossen()
        warten("das echte Bild") { gemerkt() == 1 }
        assertEquals(1, dateien(ordner.bilder).size, "keine halben Dateien")
    }

    @Test
    fun klemmtDerOrdnerGehtEsVonSelbstWeiter() {
        // Eine Datei liegt, wo der Ordner hin soll: Schreiben scheitert, bis sie weg ist.
        Files.createDirectories(ordner.bilder.parent)
        Files.write(ordner.bilder, byteArrayOf(1))
        var bekannt = false
        val d = dienst(Quelle(mapOf(posten(1, "image/jpeg") to jpeg))) { if (bekannt) ordner else null }
        d.anstossen()
        warten("Ordner unbekannt") { d.problem.value == Galerieproblem.ORDNER }
        bekannt = true
        warten("Schreiben scheitert") { d.problem.value == Galerieproblem.SCHREIBEN }
        Files.delete(ordner.bilder)
        warten("abgelegt") { gemerkt() == 1 && d.problem.value == null }
    }

    @Test
    fun einUnlesbarerAnhangHaeltDieAnderenNichtAuf() {
        val kaputt = posten(1, "image/jpeg")
        val gut = posten(2, "image/jpeg")
        val lesbar = AtomicBoolean()
        val quelle = object : Galeriequelle {
            override fun posten(alle: Boolean) = listOf(kaputt, gut)
            override fun schreiben(p: Galerieposten, aus: OutputStream) {
                aus.write(jpeg)
                if (p === kaputt && !lesbar.get()) throw IOException("gesperrt")
            }
        }
        val d = dienst(quelle)
        d.anstossen()
        warten("das lesbare") { gemerkt() == 1 }
        assertNull(d.problem.value, "am Ordner liegt es nicht")
        assertEquals(1, dateien(ordner.bilder).count { !it.fileName.toString().startsWith(".") })
        lesbar.set(true)
        warten("von selbst nachgeholt") { gemerkt() == 2 }
    }

    @Test
    fun raeumtNurEigeneHalbeDateienWeg() {
        Files.createDirectories(ordner.bilder)
        val rest = Files.write(ordner.bilder.resolve(".Rohrpost_20260101_000000_00000000.jpg.teil"), byteArrayOf(1))
        val fremd = Files.write(ordner.bilder.resolve("fremd.teil"), byteArrayOf(1))
        dienst(Quelle(mapOf(posten(1, "image/jpeg") to jpeg))).anstossen()
        warten("abgelegt") { gemerkt() == 1 }
        assertFalse(Files.exists(rest))
        assertTrue(Files.exists(fremd))
    }
}
