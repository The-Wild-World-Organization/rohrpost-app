package de.m3n5ch.rohrpost.desktop.medien

import de.m3n5ch.rohrpost.desktop.speichername
import de.m3n5ch.rohrpost.desktop.spielzeit
import org.bytedeco.ffmpeg.global.avcodec
import org.bytedeco.javacv.FFmpegFrameRecorder
import org.bytedeco.javacv.Frame
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Codec
import org.jetbrains.skia.Color
import org.jetbrains.skia.Data
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface
import java.io.File
import java.nio.ByteBuffer
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Bilder und Videos am PC: erkennen, als Foto aufbereiten, Video öffnen. Nur synthetische Daten. */
class MedienTest {
    private fun hex(s: String): ByteArray = s.replace(" ", "").chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    private fun kopf(s: String): ByteArray = (hex(s) + ByteArray(40))

    @Test
    fun erkenntBilderUndVideosAmInhalt() {
        // Testvektoren: die ersten Bytes echter Dateien der jeweiligen Art.
        assertEquals(Medienart.JPEG, Medienart.erkennen(kopf("FFD8FFE0 0010 4A464946 00")))
        assertEquals(Medienart.PNG, Medienart.erkennen(kopf("89504E47 0D0A1A0A 0000000D 49484452")))
        assertEquals(Medienart.GIF, Medienart.erkennen(kopf("474946383961")))
        assertEquals(Medienart.WEBP, Medienart.erkennen(kopf("52494646 24080000 57454250 5650384C")))
        assertEquals(Medienart.BMP, Medienart.erkennen(kopf("424D 36000300 00000000 36000000")))
        assertEquals(Medienart.HEIC, Medienart.erkennen(kopf("00000018 66747970 68656963 00000000")))
        assertEquals(Medienart.AVIF, Medienart.erkennen(kopf("0000001C 66747970 61766966 00000000")))
        assertEquals(Medienart.MP4, Medienart.erkennen(kopf("00000020 66747970 69736F6D 00000200")))
        assertEquals(Medienart.MP4, Medienart.erkennen(kopf("0000001C 66747970 6D703432 00000000")))
        assertEquals(Medienart.MOV, Medienart.erkennen(kopf("00000014 66747970 71742020 00000000")))
        assertEquals(Medienart.GP3, Medienart.erkennen(kopf("00000018 66747970 33677034 00000000")))
        assertEquals(Medienart.WEBM, Medienart.erkennen(kopf("1A45DFA3 9F4286 81014282 847765626D")))
        assertEquals(Medienart.MKV, Medienart.erkennen(kopf("1A45DFA3 A34286 81014282 886D6174726F736B61")))
        assertEquals(Medienart.AVI, Medienart.erkennen(kopf("52494646 00000000 41564920 4C495354")))
        // Kein Bild, kein Video, zu kurz, leer
        assertNull(Medienart.erkennen(kopf("25504446 2D312E37"))) // PDF
        assertNull(Medienart.erkennen(kopf("504B0304"))) // ZIP
        assertNull(Medienart.erkennen(hex("FFD8")))
        assertNull(Medienart.erkennen(ByteArray(0)))
        assertNull(Medienart.erkennen(kopf("00000018 66747970 7A7A7A7A"))) // unbekannte Marke
        assertTrue(Medienart.PNG.alsFoto && !Medienart.GIF.alsFoto && !Medienart.HEIC.alsFoto && !Medienart.MP4.alsFoto)
    }

    /** Ein Bild [b]×[h], links rot, rechts blau. */
    private fun bild(b: Int, h: Int, format: EncodedImageFormat): ByteArray {
        val f = Surface.makeRasterN32Premul(b, h)
        f.canvas.drawRect(Rect.makeXYWH(0f, 0f, b / 2f, h.toFloat()), Paint().apply { color = Color.RED })
        f.canvas.drawRect(Rect.makeXYWH(b / 2f, 0f, b / 2f, h.toFloat()), Paint().apply { color = Color.BLUE })
        return f.makeImageSnapshot().encodeToData(format, 95)!!.bytes
    }

    /** Setzt hinter den JPEG-Anfang einen EXIF-Block mit Ausrichtung [o] und einer Kameraangabe, die nicht mitdarf. */
    private fun mitExif(jpeg: ByteArray, o: Int): ByteArray {
        val tiff = hex(
            "4D4D002A 00000008 0002" + // groß-endig, IFD ab 8, zwei Einträge
                "0112 0003 00000001 %04X0000".format(o) + // Orientation
                "010F 0002 00000004 54455354" + // Make = "TEST"
                "00000000",
        )
        val app1 = "Exif".toByteArray() + byteArrayOf(0, 0) + tiff
        val laenge = app1.size + 2
        return jpeg.copyOfRange(0, 2) + byteArrayOf(0xFF.toByte(), 0xE1.toByte(), (laenge shr 8).toByte(), laenge.toByte()) + app1 + jpeg.copyOfRange(2, jpeg.size)
    }

    private fun lesen(jpeg: ByteArray): Bitmap = Codec.makeFromData(Data.makeFromBytes(jpeg)).readPixels()

    @Test
    fun fotoWirdKleinerJpegOhneMetadaten() {
        val aus = assertNotNull(Fotoaufbereitung.aufbereiten(bild(3200, 1000, EncodedImageFormat.PNG)))
        assertEquals(Medienart.JPEG, Medienart.erkennen(aus.copyOf(Medienart.KOPF)))
        val b = lesen(aus)
        assertEquals(1600, b.width)
        assertEquals(500, b.height)
        // Kleine Bilder bleiben so groß, wie sie sind.
        assertEquals(300, lesen(Fotoaufbereitung.aufbereiten(bild(300, 200, EncodedImageFormat.JPEG))!!).width)
    }

    @Test
    fun fotoStehtNachExifAufrechtUndVerliertDieAngaben() {
        // Ausrichtung 6: das gespeicherte Bild ist um 90° im Uhrzeigersinn zu drehen. Links (rot) wird oben.
        // Alle acht Ausrichtungen: wo die rote linke Hälfte des gespeicherten Bilds aufrecht landet (EXIF 2.32).
        val rotOben = mapOf(1 to true, 2 to false, 3 to false, 4 to true, 5 to true, 6 to true, 7 to false, 8 to false)
        for ((o, rot) in rotOben) {
            val bb = lesen(Fotoaufbereitung.aufbereiten(mitExif(bild(40, 20, EncodedImageFormat.JPEG), o))!!)
            assertEquals(if (o >= 5) 20 to 40 else 40 to 20, bb.width to bb.height, "Ausrichtung $o")
            assertEquals(rot, Color.getR(bb.getColor(1, 1)) > 200, "Ausrichtung $o")
        }
        val roh = mitExif(bild(40, 20, EncodedImageFormat.JPEG), 6)
        assertTrue(String(roh, Charsets.ISO_8859_1).contains("TEST"))
        val aus = assertNotNull(Fotoaufbereitung.aufbereiten(roh))
        assertTrue(!String(aus, Charsets.ISO_8859_1).contains("Exif") && !String(aus, Charsets.ISO_8859_1).contains("TEST"))
        val b = lesen(aus)
        assertEquals(20, b.width)
        assertEquals(40, b.height)
        val oben = b.getColor(10, 5)
        val unten = b.getColor(10, 35)
        assertTrue(Color.getR(oben) > 200 && Color.getB(oben) < 60, "oben rot")
        assertTrue(Color.getB(unten) > 200 && Color.getR(unten) < 60, "unten blau")
    }

    @Test
    fun keinBildKeinFoto() {
        assertNull(Fotoaufbereitung.aufbereiten(ByteArray(0)))
        assertNull(Fotoaufbereitung.aufbereiten(hex("FFD8FFE0") + ByteArray(100)))
        assertEquals(1600 to 1, Fotoaufbereitung.zielgroesse(100_000, 10, 1600))
    }

    private fun temp(name: String, inhalt: ByteArray): File =
        Files.createTempDirectory("medien").resolve(name).toFile().apply { writeBytes(inhalt); deleteOnExit(); parentFile.deleteOnExit() }

    @Test
    fun sendeplanEntscheidetNachInhaltNichtNachEndung() {
        // Ein PNG mit falscher Endung wird trotzdem ein Foto.
        assertIs<Sendung.Foto>(Sendeplan.planen(temp("urlaub.dat", bild(64, 64, EncodedImageFormat.PNG))))
        // Ein Video mit Namen und erkannter Art.
        val v = assertIs<Sendung.Datei>(Sendeplan.planen(temp("clip.bin", kopf("00000020 66747970 69736F6D 00000200"))))
        assertEquals("video/mp4", v.art)
        assertEquals("clip.bin", v.name)
        // Endung sagt Bild, Inhalt nicht: geht als Datei, nie als Foto.
        assertIs<Sendung.Datei>(Sendeplan.planen(temp("kein-bild.jpg", ByteArray(500) { 7 })))
        // GIF bleibt Datei (bewegt), mit Bildart.
        assertEquals("image/gif", assertIs<Sendung.Datei>(Sendeplan.planen(temp("a.gif", kopf("474946383961")))).art)
        assertEquals("Datei(image/gif)", Sendung.Datei("image/gif", "geheim.gif").toString())
    }

    @Test
    fun drehungAusDerContainerAngabe() {
        assertEquals(0, Videospieler.drehungImUhrzeigersinn(0.0))
        assertEquals(90, Videospieler.drehungImUhrzeigersinn(-90.0))
        assertEquals(270, Videospieler.drehungImUhrzeigersinn(90.0))
        assertEquals(180, Videospieler.drehungImUhrzeigersinn(180.0))
        assertEquals(90, Videospieler.drehungImUhrzeigersinn(-89.6))
        assertEquals(0, Videospieler.drehungImUhrzeigersinn(Double.NaN))
    }

    @Test
    fun hilfenDerAnsicht() {
        assertEquals("0:00", spielzeit(-5))
        assertEquals("1:05", spielzeit(65_400))
        assertEquals("brief.pdf", speichername("application/pdf", "brief.pdf"))
        assertEquals("b.pdf", speichername("application/pdf", "..\\a/b.pdf"))
        assertEquals("foto.jpg", speichername("image/jpeg", null))
        assertEquals("video.mp4", speichername("video/mp4", null))
        assertEquals("datei", speichername("application/octet-stream", ".."))
    }

    /** Ein kurzes synthetisches Video (MPEG-4 Teil 2 in MP4, ohne Ton) mit Drehangabe wie vom Handy. */
    private fun video(b: Int, h: Int, bilder: Int, drehung: Double): ByteArray {
        val datei = Files.createTempFile("video", ".mp4").toFile().apply { deleteOnExit() }
        FFmpegFrameRecorder(datei, b, h, 0).apply {
            format = "mp4"
            videoCodec = avcodec.AV_CODEC_ID_MPEG4
            frameRate = 10.0
            setDisplayRotation(drehung)
            start()
        }.use { r ->
            for (i in 0 until bilder) {
                val f = Frame(b, h, Frame.DEPTH_UBYTE, 3)
                val puffer = f.image[0] as ByteBuffer
                for (p in 0 until puffer.capacity()) puffer.put(p, ((i * 20 + p) % 256).toByte())
                r.record(f)
            }
            r.stop()
        }
        return datei.readBytes().also { datei.delete() }
    }

    /** Der Spieler überschreibt den Klartext auf seinem eigenen Faden, auf vollen Rechnern dauert das länger. */
    private fun warteAufLeeren(bytes: ByteArray) {
        val ende = System.nanoTime() + 10_000_000_000
        while (bytes.any { it != 0.toByte() } && System.nanoTime() < ende) Thread.sleep(20)
        assertTrue(bytes.all { it == 0.toByte() }, "Klartext nach 10 s nicht überschrieben")
    }

    @Test
    fun videoOeffnetAusDemArbeitsspeicher() {
        val bytes = video(64, 48, 10, -90.0)
        assertEquals(Medienart.MP4, Medienart.erkennen(bytes.copyOf(Medienart.KOPF)))
        val s = Videospieler.oeffnen(bytes)
        try {
            assertNotNull(s.bild)
            assertEquals(90, s.drehung)
            assertEquals(48f / 64f, s.seitenverhaeltnis)
            assertTrue(s.dauerMs in 800..1200, "Dauer ${s.dauerMs}")
            assertEquals("Videospieler(${s.dauerMs} ms)", s.toString())
        } finally {
            s.schliessen()
        }
        // Nach dem Schließen ist der Klartext überschrieben.
        warteAufLeeren(bytes)
    }

    @Test
    fun kaputtesVideoWirft() {
        val bytes = ByteArray(1000) { 3 }
        assertTrue(runCatching { Videospieler.oeffnen(bytes) }.isFailure)
        warteAufLeeren(bytes)
    }

    @Test
    fun playlistAlsVideoWirdAbgelehnt() {
        // Ein Absender kann `video/mp4` behaupten: FFmpeg darf aus einer Playlist nie Adressen abrufen (Regel 6).
        val bytes = "#EXTM3U\n#EXTINF:1,\nhttp://127.0.0.1:9/x.ts\n".toByteArray()
        assertTrue(runCatching { Videospieler.oeffnen(bytes) }.isFailure)
        assertTrue(bytes.all { it == 0.toByte() })
    }
}
