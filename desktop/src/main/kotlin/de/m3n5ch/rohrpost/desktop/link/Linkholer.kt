package de.m3n5ch.rohrpost.desktop.link

import de.m3n5ch.rohrpost.desktop.Textlinks
import de.m3n5ch.rohrpost.kern.Linkvorschau
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.util.Timer
import kotlin.concurrent.schedule
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam
import javax.imageio.stream.MemoryCacheImageInputStream
import javax.imageio.stream.MemoryCacheImageOutputStream
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/** Eine Antwort des Servers: Status, Kopfzeilen (Namen klein), Körper, und ob er bei der Grenze abgeschnitten wurde. */
internal class Roh(val status: Int, val kopf: Map<String, String>, val koerper: ByteArray, val abgeschnitten: Boolean) {
    override fun toString() = "Roh"
}

/** Liest eine HTTP-Antwort (Status, Kopf, Körper, auch „chunked“) aus einem Strom. Reine Logik, ohne Netz testbar. */
internal object Httpantwort {
    private const val KOPF_MAX = 16 * 1024

    fun lesen(ein: InputStream, max: Int, frist: Long): Roh? {
        val kopf = ByteArrayOutputStream()
        var letzte4 = 0
        while (true) {
            if (System.currentTimeMillis() > frist || kopf.size() > KOPF_MAX) return null
            val b = ein.read()
            if (b < 0) return null
            kopf.write(b)
            letzte4 = (letzte4 shl 8) or b
            if (letzte4 == 0x0D0A0D0A) break
        }
        val zeilen = kopf.toString(Charsets.ISO_8859_1).split("\r\n")
        val status = Regex("""HTTP/1\.[01] (\d{3})""").find(zeilen.first())?.groupValues?.get(1)?.toInt() ?: return null
        val felder = HashMap<String, String>()
        for (z in zeilen.drop(1)) {
            val i = z.indexOf(':')
            if (i > 0) felder.putIfAbsent(z.substring(0, i).trim().lowercase(), z.substring(i + 1).trim())
        }
        val aus = ByteArrayOutputStream()
        val roh = if (felder["transfer-encoding"]?.contains("chunked", ignoreCase = true) == true) chunks(ein, max, frist, aus) else gerade(ein, max, frist, felder["content-length"]?.toLongOrNull()?.takeIf { it >= 0 }, aus)
        return roh?.let { Roh(status, felder, aus.toByteArray(), it) }
    }

    /**
     * `true` = bei [max] abgeschnitten, `null` = Frist vorbei oder vor [laenge] (Content-Length) abgebrochen. Mit [laenge]
     * endet das Lesen dort, auch wenn der Server die Verbindung offen lässt.
     */
    private fun gerade(ein: InputStream, max: Int, frist: Long, laenge: Long?, aus: ByteArrayOutputStream): Boolean? {
        val puffer = ByteArray(8192)
        while (true) {
            if (laenge != null && aus.size() >= laenge) return false
            if (System.currentTimeMillis() > frist) return null
            val n = ein.read(puffer, 0, if (laenge == null) puffer.size else minOf(laenge - aus.size(), puffer.size.toLong()).toInt())
            if (n < 0) return if (laenge == null) false else null
            aus.write(puffer, 0, minOf(n, max - aus.size()))
            if (aus.size() >= max && aus.size().toLong() != laenge) return true
        }
    }

    private fun chunks(ein: InputStream, max: Int, frist: Long, aus: ByteArrayOutputStream): Boolean? {
        while (true) {
            val zeile = StringBuilder()
            while (true) {
                if (System.currentTimeMillis() > frist) return null
                val b = ein.read()
                if (b < 0) return null
                if (b == '\n'.code) break
                if (b != '\r'.code) zeile.append(b.toChar())
                if (zeile.length > 32) return null
            }
            val groesse = zeile.toString().substringBefore(';').trim().toIntOrNull(16) ?: return null
            if (groesse == 0) return false
            var rest = groesse
            val puffer = ByteArray(8192)
            while (rest > 0) {
                if (System.currentTimeMillis() > frist) return null
                val n = ein.read(puffer, 0, minOf(rest, puffer.size))
                if (n < 0) return null
                aus.write(puffer, 0, minOf(n, max - aus.size()))
                rest -= n
                if (aus.size() >= max) return true
            }
            ein.read(); ein.read() // CRLF nach dem Stück
        }
    }
}

/**
 * Link-Vorschau am PC (Freigabe des Eigentümers vom 22.12.2026, Ausnahme von Regel 6 wie am Handy): holt Titel und Bild
 * einer verlinkten Seite, nur für Links in der eigenen Nachricht, nur auf Wunsch (Schalter, voreingestellt an), nur https auf
 * Port 443, nur öffentliche Adressen, ohne Cookies und Zugangsdaten, mit kleinem Zeitlimit und wenig Daten. Der Name wird
 * genau einmal aufgelöst und die Verbindung geht nur zu dieser geprüften Adresse (kein DNS-Rebinding). Was schiefgeht,
 * ergibt keine Vorschau, nie einen Fehler. Nichts davon landet in einem Protokoll.
 */
internal object Linkholer {
    private const val ZEIT_MS = 5_000
    private const val GESAMT_MS = 9_000L
    private const val SEITE_MAX = 512 * 1024
    private const val BILD_MAX = 2 * 1024 * 1024
    private const val UMLEITUNGEN = 3
    private const val BILD_KANTE = 320

    /** Blockiert, also auf einem Hintergrundfaden aufrufen. Liefert `null`, wenn es nichts Brauchbares gab. */
    fun holen(ziel: String): Linkvorschau? = runCatching {
        val frist = System.currentTimeMillis() + GESAMT_MS
        val seite = laden(ziel, SEITE_MAX, "text/html", frist) ?: return null
        val kopf = Seitenkopfleser.lesen(zeichen(seite.second), seite.first)
        // Die Karte öffnet genau den Link aus der Nachricht, nicht das Ziel einer Umleitung.
        // Scheitert nur das Bild, bleibt die Karte mit Titel.
        val bild = kopf.bild?.let { b ->
            runCatching { laden(b, BILD_MAX, "image/", frist)?.takeUnless { it.second.abgeschnitten }?.let { klein(it.second.koerper) } }.getOrNull()
        }
        if (kopf.titel.isBlank() && bild == null) return null
        Linkvorschau(ziel, kopf.titel, kopf.beschreibung, bild)
    }.getOrNull()

    private fun zeichen(r: Roh): String {
        val bytes = r.koerper
        val kopf = bytes.copyOf(minOf(bytes.size, 2048)).toString(Charsets.ISO_8859_1)
        val name = Regex("""charset=["']?([\w\-]+)""").find(r.kopf["content-type"].orEmpty().lowercase())?.groupValues?.get(1)
            ?: Regex("""(?i)<meta[^>]+charset\s*=\s*["']?([\w\-]+)""").find(kopf)?.groupValues?.get(1)
        return runCatching { String(bytes, charset(name ?: "UTF-8")) }.getOrElse { String(bytes, Charsets.UTF_8) }
    }

    /** Adresse nach Umleitungen und Antwort, oder `null`. Eine Seite wird bei [max] abgeschnitten (Kopf steht vorn). */
    private fun laden(start: String, max: Int, art: String, frist: Long): Pair<String, Roh>? {
        var adresse = Textlinks.kodieren(start)
        repeat(UMLEITUNGEN + 1) {
            if (!Linkziel.adresseErlaubt(adresse) || System.currentTimeMillis() > frist) return null
            val r = anfrage(adresse, max, art, frist) ?: return null
            if (r.status in 301..303 || r.status == 307 || r.status == 308) {
                adresse = runCatching { URI(adresse).resolve(Textlinks.kodieren(r.kopf["location"] ?: return null)).toString() }.getOrNull() ?: return null
                return@repeat
            }
            if (r.status != 200) return null
            val typ = r.kopf["content-type"].orEmpty().lowercase()
            if (!typ.startsWith(art) && !(art == "text/html" && typ.startsWith("application/xhtml"))) return null
            return adresse to r
        }
        return null
    }

    private fun anfrage(adresse: String, max: Int, art: String, frist: Long): Roh? {
        val uri = URI(adresse)
        val rechner = uri.host ?: return null
        val alle = InetAddress.getAllByName(rechner)
        if (alle.isEmpty() || !alle.all(Linkziel::oeffentlich)) return null
        val roh = Socket()
        // `soTimeout` gilt nur je Lesen: Wer Byte für Byte tröpfelt (auch beim Handschlag), wird nach der Frist getrennt.
        val wecker = Timer("Linkvorschau-Frist", true)
        try {
            wecker.schedule((frist - System.currentTimeMillis()).coerceAtLeast(1)) { roh.close() }
            roh.connect(InetSocketAddress(alle[0], 443), ZEIT_MS)
            roh.soTimeout = ZEIT_MS
            val ssl = ((SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(roh, rechner, 443, true) as SSLSocket).also {
                it.sslParameters = it.sslParameters.apply { endpointIdentificationAlgorithm = "HTTPS" }
                it.startHandshake()
            }
            val pfad = (uri.rawPath?.ifEmpty { "/" } ?: "/") + (uri.rawQuery?.let { "?$it" } ?: "")
            val accept = if (art == "text/html") "text/html,application/xhtml+xml" else "image/*"
            ssl.getOutputStream().apply {
                write(
                    ("GET $pfad HTTP/1.1\r\nHost: $rechner\r\nUser-Agent: Mozilla/5.0 (compatible; Link-Vorschau)\r\nAccept: $accept\r\n" +
                        "Accept-Language: de,en;q=0.8\r\nAccept-Encoding: identity\r\nConnection: close\r\n\r\n").toByteArray(Charsets.ISO_8859_1),
                )
                flush()
            }
            return Httpantwort.lesen(ssl.getInputStream(), max, frist)
        } finally {
            wecker.cancel()
            try { roh.close() } catch (_: java.io.IOException) { /* schon zu */ }
        }
    }

    /** Verkleinert auf höchstens [BILD_KANTE] Pixel und kodiert als JPEG unter [Linkvorschau.MAX_BILD]. Metadaten fallen weg. Alles im Speicher, nichts als Datei (Regel 5). */
    internal fun klein(bytes: ByteArray): ByteArray? {
        val quelle = MemoryCacheImageInputStream(ByteArrayInputStream(bytes))
        val leser = ImageIO.getImageReaders(quelle).asSequence().firstOrNull() ?: return null
        val roh = try {
            leser.input = quelle
            val b = leser.getWidth(0)
            val h = leser.getHeight(0)
            if (b <= 0 || h <= 0 || b.toLong() * h > 40_000_000L) return null
            leser.read(0)
        } finally {
            leser.dispose()
        }
        val faktor = BILD_KANTE.toDouble() / maxOf(roh.width, roh.height)
        val w = if (faktor < 1.0) (roh.width * faktor).toInt().coerceAtLeast(1) else roh.width
        val h = if (faktor < 1.0) (roh.height * faktor).toInt().coerceAtLeast(1) else roh.height
        // Durchsichtiges wird weiß, JPEG kennt keins.
        val flach = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        flach.createGraphics().apply {
            setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            color = java.awt.Color.WHITE
            fillRect(0, 0, w, h)
            drawImage(roh, 0, 0, w, h, null)
            dispose()
        }
        val schreiber = ImageIO.getImageWritersByFormatName("jpeg").next()
        try {
            for (qualitaet in floatArrayOf(0.8f, 0.65f, 0.5f, 0.35f)) {
                val aus = ByteArrayOutputStream()
                val param = schreiber.defaultWriteParam.apply { compressionMode = ImageWriteParam.MODE_EXPLICIT; compressionQuality = qualitaet }
                MemoryCacheImageOutputStream(aus).use { s ->
                    schreiber.output = s
                    schreiber.write(null, IIOImage(flach, null, null), param)
                }
                if (aus.size() <= Linkvorschau.MAX_BILD) return aus.toByteArray()
            }
            return null
        } finally {
            schreiber.dispose()
        }
    }
}
