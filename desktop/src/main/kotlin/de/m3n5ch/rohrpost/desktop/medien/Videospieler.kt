package de.m3n5ch.rohrpost.desktop.medien

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import org.bytedeco.ffmpeg.global.avutil
import org.bytedeco.javacv.FFmpegFrameGrabber
import org.bytedeco.javacv.Frame
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import java.io.ByteArrayInputStream
import java.nio.ByteBuffer
import java.nio.ShortBuffer
import java.util.concurrent.Executors
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.SourceDataLine
import kotlin.math.roundToInt

/**
 * Spielt ein Video aus dem Arbeitsspeicher ab, mit FFmpeg über JavaCV (Wahl des Eigentümers 19.12.2026). Der
 * Klartext liegt nur in [bytes], nie auf der Platte (AGENTS.md, Regel 5), [schliessen] überschreibt ihn. Bild und
 * Ton laufen auf einem eigenen Faden, die Uhr ist der Ton (sonst die Wanduhr), Bilder warten auf ihren Zeitpunkt.
 * Was die Oberfläche zeigt, steht in Compose-Zuständen.
 */
internal class Videospieler private constructor(private val bytes: ByteArray) {
    var bild by mutableStateOf<ImageBitmap?>(null)
        private set
    var laeuft by mutableStateOf(false)
        private set
    var positionMs by mutableStateOf(0L)
        private set
    var dauerMs = 0L
        private set

    /** Breite durch Höhe, so wie das Video aufrecht aussieht. */
    var seitenverhaeltnis = 16f / 9f
        private set

    /** Um so viel Grad im Uhrzeigersinn ist das Bild zu drehen (Handyvideos im Hochformat: 90). */
    var drehung = 0
        private set

    private val faden = Executors.newSingleThreadExecutor { r -> Thread(r, "Videospieler").apply { isDaemon = true } }
    private val grabber = FFmpegFrameGrabber(ByteArrayInputStream(bytes), bytes.size).apply {
        // Nie ins Netz oder an andere Dateien, auch wenn ein Container es verlangt (Regel 6).
        setOption("protocol_whitelist", "crypto,data")
    }
    private var ton: SourceDataLine? = null
    private var tonRate = 0
    private var tonKanaele = 0

    // Uhr: Zeitpunkt im Video (µs) zu einem Bezugspunkt des Tons (gespielte Proben) oder der Wanduhr.
    private var basisUs = 0L
    private var basisProben = 0L
    private var basisNanos = 0L

    @Volatile private var weiter = false
    @Volatile private var geschlossen = false

    private fun oeffnen() {
        grabber.pixelFormat = avutil.AV_PIX_FMT_BGRA
        grabber.sampleFormat = avutil.AV_SAMPLE_FMT_S16
        grabber.start()
        // Mehr als Stereo mischt FFmpeg herunter, große Bilder rechnet es kleiner (reicht für den Chat).
        if (grabber.audioChannels > 2) {
            grabber.stop()
            grabber.audioChannels = 2
            grabber.start()
        }
        val (b, h) = Fotoaufbereitung.zielgroesse(grabber.imageWidth, grabber.imageHeight, BILD_KANTE)
        if (b != grabber.imageWidth && b > 0) {
            grabber.stop()
            grabber.imageWidth = b
            grabber.imageHeight = h
            grabber.start()
        }
        dauerMs = (grabber.lengthInTime / 1000).coerceAtLeast(0)
        drehung = drehungImUhrzeigersinn(grabber.displayRotation)
        val breit = grabber.imageWidth.coerceAtLeast(1)
        val hoch = grabber.imageHeight.coerceAtLeast(1)
        seitenverhaeltnis = if (drehung % 180 == 0) breit.toFloat() / hoch else hoch.toFloat() / breit
        if (grabber.audioChannels > 0 && grabber.sampleRate > 0) {
            tonRate = grabber.sampleRate
            tonKanaele = grabber.audioChannels
        }
        erstesBild()
    }

    /** Zeigt das nächste Bild, ohne zu spielen (nach dem Öffnen und nach dem Springen). */
    private fun erstesBild() {
        while (true) {
            val f = grabber.grabFrame(false, true, true, false, false) ?: return
            if (f.image != null) {
                bild = bildAus(f)
                positionMs = f.timestamp / 1000
                return
            }
        }
    }

    fun spielen() {
        if (geschlossen || laeuft) return
        laeuft = true
        weiter = true
        aktiver?.takeIf { it !== this }?.pause()
        aktiver = this
        faden.execute { schleife() }
    }

    fun pause() {
        weiter = false
        laeuft = false
    }

    fun umschalten() = if (laeuft) pause() else spielen()

    /** Springt an [ms] und spielt weiter, wenn es lief. */
    fun springen(ms: Long) {
        val spielte = laeuft
        pause()
        positionMs = ms.coerceIn(0, dauerMs)
        faden.execute {
            if (geschlossen) return@execute
            try {
                grabber.setTimestamp(positionMs * 1000)
                ton?.flush()
                erstesBild()
            } catch (_: Exception) {
                // bewusst ohne Einzelheiten (Regel 4), das Bild bleibt stehen
            }
            if (spielte) spielen()
        }
    }

    private fun schleife() {
        if (geschlossen) return
        // Die Audioleitung gibt es nur, solange das Video spielt (sonst hielte jedes sichtbare Video eine).
        if (ton == null && tonRate > 0) {
            ton = runCatching {
                AudioSystem.getSourceDataLine(AudioFormat(tonRate.toFloat(), 16, tonKanaele, true, false)).apply {
                    open(format, tonRate * tonKanaele * 2 / 4) // eine Viertelsekunde Puffer
                }
            }.getOrNull()
        }
        val t = ton
        // Bezugspunkt der Uhr setzen: ab hier zählt die Zeit von der aktuellen Stelle.
        basisUs = positionMs * 1000
        basisProben = t?.longFramePosition ?: 0
        basisNanos = System.nanoTime()
        t?.start()
        try {
            while (weiter && !geschlossen) {
                val f = grabber.grabFrame(t != null, true, true, false, false)
                if (f == null) {
                    // Zu Ende: Ton ausklingen lassen, dann zurück an den Anfang (wie am Handy).
                    t?.drain()
                    laeuft = false
                    weiter = false
                    positionMs = 0
                    grabber.setTimestamp(0)
                    erstesBild()
                    return
                }
                val samples = f.samples
                if (samples != null && t != null) {
                    val roh = tonBytes(samples[0] as ShortBuffer)
                    t.write(roh, 0, roh.size)
                }
                if (f.image != null) {
                    val neu = bildAus(f)
                    val ziel = f.timestamp
                    while (weiter && !geschlossen) {
                        val warten = (ziel - uhrUs()) / 1000
                        if (warten <= 0) break
                        Thread.sleep(minOf(warten, 20))
                    }
                    if (!weiter) return
                    bild = neu
                    positionMs = ziel / 1000
                }
            }
        } catch (_: Exception) {
            // bewusst ohne Einzelheiten (Regel 4): kaputtes Video, Gerät weg
            laeuft = false
            weiter = false
        } finally {
            if (!weiter) {
                // Pause oder Ende: Leitung freigeben (verwirft auch den Rest im Puffer), beim Weiterspielen wieder auf.
                t?.stop()
                t?.close()
                ton = null
            }
        }
    }

    private fun uhrUs(): Long {
        val t = ton
        return if (t != null) {
            basisUs + (t.longFramePosition - basisProben) * 1_000_000 / tonRate
        } else {
            basisUs + (System.nanoTime() - basisNanos) / 1000
        }
    }

    private fun tonBytes(s: ShortBuffer): ByteArray {
        val n = s.remaining()
        val aus = ByteArray(n * 2)
        for (i in 0 until n) {
            val v = s.get(s.position() + i).toInt()
            aus[2 * i] = v.toByte()
            aus[2 * i + 1] = (v shr 8).toByte()
        }
        return aus
    }

    /** Schließt den Spieler und überschreibt den Klartext. Danach tut er nichts mehr. */
    fun schliessen() {
        geschlossen = true
        weiter = false
        laeuft = false
        if (aktiver === this) aktiver = null
        faden.execute {
            try {
                ton?.close()
                grabber.close()
            } catch (_: Exception) {
                // schon zu
            }
            bytes.fill(0)
        }
        faden.shutdown()
    }

    override fun toString(): String = "Videospieler(${dauerMs} ms)"

    companion object {
        /** Längste Kante, in der der PC Videobilder rechnet. */
        const val BILD_KANTE = 1280

        /** Es spielt immer nur eins (wie am Handy). */
        @Volatile private var aktiver: Videospieler? = null

        /**
         * Öffnet ein Video aus [bytes] (übernimmt sie, überschreibt sie bei Fehler und beim Schließen). Langsam:
         * nicht auf dem Faden der Oberfläche aufrufen. Wirft, wenn es sich nicht lesen lässt.
         */
        fun oeffnen(bytes: ByteArray): Videospieler {
            // FFmpeg schreibt sonst Titel und andere Angaben aus dem Video auf die Konsole (Regel 4).
            avutil.av_log_set_level(avutil.AV_LOG_QUIET)
            // Nur echte Videocontainer: Der Absender nennt die Art selbst, und FFmpeg würde aus einer Playlist-Datei
            // (HLS, concat, SDP) Adressen abrufen (Regel 6).
            if (Medienart.erkennen(bytes.copyOf(minOf(bytes.size, Medienart.KOPF)))?.video != true) {
                bytes.fill(0)
                throw IllegalArgumentException("Kein Videoformat")
            }
            val s = Videospieler(bytes)
            try {
                s.faden.submit { s.oeffnen() }.get()
            } catch (fehler: Exception) {
                s.schliessen()
                throw IllegalArgumentException("Video nicht lesbar", fehler.cause ?: fehler)
            }
            return s
        }

        /**
         * Aus der Drehangabe des Containers (FFmpeg: Grad gegen den Uhrzeigersinn, Handy im Hochformat meist -90)
         * die Drehung im Uhrzeigersinn, auf Vielfache von 90 gerundet.
         */
        fun drehungImUhrzeigersinn(anzeige: Double): Int {
            if (anzeige.isNaN()) return 0
            val r = ((-anzeige / 90.0).roundToInt() * 90) % 360
            return if (r < 0) r + 360 else r
        }

        /** Ein Bild aus FFmpeg (BGRA) als Compose-Bild. */
        internal fun bildAus(f: Frame): ImageBitmap {
            val b = f.imageWidth
            val h = f.imageHeight
            val quelle = f.image[0] as ByteBuffer
            val zeile = f.imageStride // bei BGRA in Bytes
            val pixel = ByteArray(b * h * 4)
            for (y in 0 until h) quelle.get(y * zeile, pixel, y * b * 4, b * 4)
            return Image.makeRaster(ImageInfo(b, h, ColorType.BGRA_8888, ColorAlphaType.OPAQUE), pixel, b * 4).toComposeImageBitmap()
        }
    }
}
