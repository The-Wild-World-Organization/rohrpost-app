package de.m3n5ch.rohrpost.link

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import de.m3n5ch.rohrpost.kern.Linkvorschau
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Seit dem Paket „Link-Vorschau“ (Freigabe des Eigentümers vom 17.12.2026, Ausnahme von Regel 6 in AGENTS.md): Holt Titel
 * und Bild einer verlinkten Seite. Nur das Handy des Absenders ruft sie ab, nur auf Wunsch (Schalter, voreingestellt
 * an), nur https, nur öffentliche Adressen, ohne Cookies, ohne Zugangsdaten, mit kleinem Zeitlimit und wenig Daten.
 * Was schiefgeht, ergibt keine Vorschau, nie einen Fehler. Nichts davon landet in einem Protokoll.
 */
object Linkholer {
    private const val ZEIT_MS = 5_000
    private const val GESAMT_MS = 9_000L
    private const val SEITE_MAX = 512 * 1024
    private const val BILD_MAX = 2 * 1024 * 1024
    private const val UMLEITUNGEN = 3
    private const val BILD_KANTE = 320

    /** Gebraucht wird [ziel] auf dem IO-Faden. Liefert `null`, wenn es nichts Brauchbares gab. */
    fun holen(ziel: String): Linkvorschau? = runCatching {
        val frist = System.currentTimeMillis() + GESAMT_MS
        val seite = laden(ziel, SEITE_MAX, "text/html", frist) ?: return null
        val kopf = Seitenkopfleser.lesen(seite.text(), seite.adresse)
        // Die Karte öffnet genau den Link aus der Nachricht, nicht das Ziel einer Umleitung.
        val bild = kopf.bild?.let { b -> laden(b, BILD_MAX, "image/", frist)?.let { klein(it.bytes) } }
        if (kopf.titel.isBlank() && bild == null) return null
        Linkvorschau(ziel, kopf.titel, kopf.beschreibung, bild)
    }.getOrNull()

    private class Antwort(val adresse: String, val bytes: ByteArray, val zeichensatz: String?) {
        fun text(): String {
            val kopf = bytes.copyOf(minOf(bytes.size, 2048)).toString(Charsets.ISO_8859_1)
            val name = zeichensatz ?: Regex("""(?i)<meta[^>]+charset\s*=\s*["']?([\w\-]+)""").find(kopf)?.groupValues?.get(1)
            return runCatching { String(bytes, charset(name ?: "UTF-8")) }.getOrElse { String(bytes, Charsets.UTF_8) }
        }
    }

    /**
     * Ein Name wird genau einmal aufgelöst und gilt nur, wenn alle Adressen öffentlich sind. OkHttp verbindet dann nur zu
     * genau diesen Adressen, so hilft auch ein Name nichts, der beim zweiten Mal anders antwortet (DNS-Rebinding).
     */
    private val dns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val alle = Dns.SYSTEM.lookup(hostname)
            if (alle.isEmpty() || !alle.all(Linkziel::oeffentlich)) throw UnknownHostException("gesperrt")
            return alle
        }
    }

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(dns)
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(false)
            .connectTimeout(ZEIT_MS.toLong(), TimeUnit.MILLISECONDS)
            .readTimeout(ZEIT_MS.toLong(), TimeUnit.MILLISECONDS)
            .callTimeout(GESAMT_MS, TimeUnit.MILLISECONDS)
            .build()
    }

    private fun laden(start: String, max: Int, art: String, frist: Long): Antwort? {
        var adresse = start
        repeat(UMLEITUNGEN + 1) {
            if (!Linkziel.adresseErlaubt(adresse) || System.currentTimeMillis() > frist) return null
            val anfrage = Request.Builder().url(adresse)
                .header("User-Agent", "Mozilla/5.0 (compatible; Link-Vorschau)")
                .header("Accept", if (art == "text/html") "text/html,application/xhtml+xml" else "image/*")
                .header("Accept-Language", "de,en;q=0.8")
                .build()
            client.newCall(anfrage).execute().use { r ->
                if (r.code in 301..303 || r.code == 307 || r.code == 308) {
                    adresse = r.header("Location")?.let { r.request.url.resolve(it)?.toString() } ?: return null
                    return@repeat
                }
                if (r.code != 200) return null
                val typ = r.header("Content-Type").orEmpty().lowercase()
                if (!typ.startsWith(art) && !(art == "text/html" && typ.startsWith("application/xhtml"))) return null
                val koerper = r.body
                if (koerper.contentLength() > max) return null
                val zeichensatz = Regex("""charset=["']?([\w\-]+)""").find(typ)?.groupValues?.get(1)
                return Antwort(adresse, lesen(koerper.byteStream(), max, frist) ?: return null, zeichensatz)
            }
        }
        return null
    }

    /** Liest höchstens [max] Bytes. Eine Seite wird bei [max] abgeschnitten (der Kopf steht vorn), ein Bild verworfen. */
    private fun lesen(ein: InputStream, max: Int, frist: Long): ByteArray? {
        val aus = ByteArrayOutputStream()
        val puffer = ByteArray(8192)
        while (true) {
            if (System.currentTimeMillis() > frist) return null
            val n = ein.read(puffer)
            if (n < 0) break
            aus.write(puffer, 0, minOf(n, max - aus.size()))
            if (aus.size() >= max) return if (max == SEITE_MAX) aus.toByteArray() else null
        }
        return aus.toByteArray()
    }

    /** Verkleinert auf höchstens [BILD_KANTE] Pixel und kodiert neu als JPEG unter [Linkvorschau.MAX_BILD]. Metadaten fallen weg. */
    private fun klein(bytes: ByteArray): ByteArray? {
        val maße = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, maße)
        if (maße.outWidth <= 0 || maße.outHeight <= 0 || maße.outWidth.toLong() * maße.outHeight > 40_000_000L) return null
        var teiler = 1
        while (maxOf(maße.outWidth, maße.outHeight) / (teiler * 2) >= BILD_KANTE) teiler *= 2
        val roh = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = teiler }) ?: return null
        val faktor = BILD_KANTE.toFloat() / maxOf(roh.width, roh.height)
        val skaliert = if (faktor < 1f) Bitmap.createScaledBitmap(roh, (roh.width * faktor).toInt().coerceAtLeast(1), (roh.height * faktor).toInt().coerceAtLeast(1), true) else roh
        // Durchsichtiges wird weiß, JPEG kennt keins.
        val flach = Bitmap.createBitmap(skaliert.width, skaliert.height, Bitmap.Config.ARGB_8888)
        Canvas(flach).apply { drawColor(Color.WHITE); drawBitmap(skaliert, 0f, 0f, null) }
        for (qualitaet in intArrayOf(80, 65, 50, 35)) {
            val aus = ByteArrayOutputStream()
            flach.compress(Bitmap.CompressFormat.JPEG, qualitaet, aus)
            if (aus.size() <= Linkvorschau.MAX_BILD) return aus.toByteArray()
        }
        return null
    }
}
