package de.m3n5ch.rohrpost.desktop.link

import de.m3n5ch.rohrpost.kern.Linkvorschau
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LinkholerTest {
    private val frist get() = System.currentTimeMillis() + 5_000

    private fun lesen(text: String, max: Int = 1024) = Httpantwort.lesen(ByteArrayInputStream(text.toByteArray(Charsets.ISO_8859_1)), max, frist)

    @Test
    fun liestStatusKopfUndKoerper() {
        val r = assertNotNull(lesen("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nX-A: b\r\n\r\n<title>Hallo</title>"))
        assertEquals(200, r.status)
        assertEquals("text/html; charset=utf-8", r.kopf["content-type"])
        assertEquals("<title>Hallo</title>", String(r.koerper))
        assertFalse(r.abgeschnitten)
    }

    @Test
    fun liestChunked() {
        val r = assertNotNull(lesen("HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n5\r\nHallo\r\n6;x=y\r\n Welt!\r\n0\r\n\r\n"))
        assertEquals("Hallo Welt!", String(r.koerper))
    }

    @Test
    fun schneidetBeiDerGrenzeAbUndMeldetDas() {
        val r = assertNotNull(lesen("HTTP/1.1 200 OK\r\n\r\n" + "x".repeat(100), max = 10))
        assertEquals(10, r.koerper.size)
        assertTrue(r.abgeschnitten)
    }

    @Test
    fun kaputtesOderZuGrossesIstNull() {
        assertNull(lesen("Quatsch\r\n\r\n"))
        assertNull(lesen("HTTP/1.1 200 OK\r\nKein Ende"))
        assertNull(lesen("HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\nzz\r\n"))
        assertNull(Httpantwort.lesen(ByteArrayInputStream(ByteArray(20_000) { 'a'.code.toByte() }), 10, frist))
    }

    @Test
    fun hoertNachContentLengthAuf() {
        // Lässt der Server die Verbindung offen, würde jedes weitere Lesen blockieren.
        val offen = object : InputStream() {
            private val daten = ByteArrayInputStream("HTTP/1.1 200 OK\r\nContent-Length: 5\r\n\r\nHallo".toByteArray())
            override fun read(): Int = daten.read().also { check(it >= 0) { "über das Ende gelesen" } }
        }
        val r = assertNotNull(Httpantwort.lesen(offen, 1024, frist))
        assertEquals("Hallo", String(r.koerper))
        assertFalse(r.abgeschnitten)
        assertFalse(assertNotNull(lesen("HTTP/1.1 200 OK\r\nContent-Length: 5\r\n\r\nHallo", max = 5)).abgeschnitten)
        assertTrue(assertNotNull(lesen("HTTP/1.1 200 OK\r\nContent-Length: 5\r\n\r\nHallo", max = 4)).abgeschnitten)
        assertNull(lesen("HTTP/1.1 200 OK\r\nContent-Length: 50\r\n\r\nHallo"), "zu früh abgebrochen")
    }

    @Test
    fun troepfelndesStueckEndetNachDerFrist() {
        val kopf = ByteArrayInputStream("HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\nFFFFFF\r\n".toByteArray())
        val tropf = object : InputStream() {
            override fun read(): Int = kopf.read().let { if (it >= 0) it else { Thread.sleep(20); 'x'.code } }
            override fun read(b: ByteArray, off: Int, len: Int): Int { b[off] = read().toByte(); return 1 }
        }
        val start = System.currentTimeMillis()
        assertNull(Httpantwort.lesen(tropf, 1024 * 1024, start + 300))
        assertTrue(System.currentTimeMillis() - start < 5_000)
    }

    @Test
    fun bildWirdKleinUndJpeg() {
        val gross = BufferedImage(1200, 800, BufferedImage.TYPE_INT_ARGB)
        val png = ByteArrayOutputStream().also { ImageIO.write(gross, "png", it) }.toByteArray()
        val klein = assertNotNull(Linkholer.klein(png))
        assertTrue(klein.size <= Linkvorschau.MAX_BILD)
        val b = assertNotNull(ImageIO.read(ByteArrayInputStream(klein)))
        assertEquals(320, b.width)
        assertEquals(213, b.height)
        assertNull(Linkholer.klein(byteArrayOf(1, 2, 3)))
    }

    @Test
    fun toStringZeigtNichts() {
        assertEquals("Roh", Roh(200, emptyMap(), ByteArray(0), false).toString())
    }
}
