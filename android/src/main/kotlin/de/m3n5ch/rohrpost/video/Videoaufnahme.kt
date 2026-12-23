package de.m3n5ch.rohrpost.video

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaRecorder
import android.system.Os
import android.system.OsConstants
import android.util.Size
import android.os.Build
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceRequest
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import java.io.FileDescriptor
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import kotlin.math.sqrt

/**
 * Eine Videonotiz aufnehmen (Paket „Videonotizen“). CameraX zeigt das Bild der Kamera vorn ([flaeche], für den
 * runden Sucher) und liefert dieselben Bilder als YUV an Rohrpost (`ImageAnalysis`). Rohrpost schneidet daraus das
 * mittlere Quadrat, dreht es aufrecht und spiegelt es wie die Vorschau ([Ausschnitt]), der H.264-Encoder von
 * `MediaCodec` macht daraus das Video. Der Ton kommt wie bei Sprachnachrichten von `AudioRecord` und dem
 * AAC-Encoder. `MediaMuxer` legt beides in eine MP4-Datei, die nur im Arbeitsspeicher liegt (`memfd_create`, ab
 * Android 11), nie auf der Platte (AGENTS.md, Regel 5). Keine Bibliothek kommt dazu.
 *
 * [starten] und das Lösen der Kamera laufen auf dem Faden der Oberfläche, [beenden] wartet und läuft nie dort.
 * [pegel] meldet vom Faden des Tons Lautstärke und Länge, [voll] einmal, wenn [Video.MAX_MS] erreicht ist oder
 * die Kamera nicht aufging. Braucht CAMERA und RECORD_AUDIO, die Oberfläche fragt vorher.
 */
class Videoaufnahme(
    private val kontext: Context,
    private val besitzer: LifecycleOwner,
    private val pegel: (Float, Long) -> Unit,
    private val voll: () -> Unit,
    private val flaeche: (SurfaceRequest?) -> Unit,
    /** Kamera, Mikrofon oder Encoder gehen nicht: einmal, sofort, die Aufnahme taugt nichts mehr. */
    private val kaputt: () -> Unit,
) {
    /** Das Ergebnis: MP4 und die Länge in Millisekunden. */
    class Ergebnis(val mp4: ByteArray, val dauerMs: Long) {
        override fun toString(): String = "Ergebnis(${mp4.size} Bytes, $dauerMs ms)"
    }

    @Volatile private var weiter = true
    @Volatile private var fehler = false
    @Volatile private var beginnNs = 0L
    @Volatile private var tonMs = 0L
    @Volatile private var kaputtGemeldet = false

    private val haupt = ContextCompat.getMainExecutor(kontext)
    private val bildfaden = Executors.newSingleThreadExecutor { Thread(it, "rohrpost-videobild") }
    private val tonfaden = Thread(::ton, "rohrpost-videoton")
    private val datei: FileDescriptor =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Os.memfd_create("videonotiz", 0) else error("erst ab Android 11")
    private val mischer = try {
        Mischer(MediaMuxer(datei, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4))
    } catch (e: Exception) {
        try {
            Os.close(datei)
        } catch (_: Exception) {
        }
        throw e
    }

    // Nur auf dem Faden der Oberfläche.
    private var anbieter: ProcessCameraProvider? = null
    private var faelle: Array<androidx.camera.core.UseCase> = emptyArray()
    private var geloest = false

    // Nur auf [bildfaden].
    private var bildcodec: MediaCodec? = null
    private var ebenen: Array<Ausschnitt> = emptyArray()
    private var roh = ByteArray(0)
    private var stuecke: Array<ByteArray> = emptyArray()
    private var letzteUs = -1L
    private val bildInfo = MediaCodec.BufferInfo()

    /** Kamera und Mikrofon an. Auf dem Faden der Oberfläche. */
    fun starten() {
        tonfaden.start()
        val zukunft = ProcessCameraProvider.getInstance(kontext)
        zukunft.addListener({
            if (!weiter) return@addListener
            try {
                val p = zukunft.get()
                anbieter = p
                val vorn = p.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)
                val wahl = if (vorn) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
                val bild = Preview.Builder().build().also { it.setSurfaceProvider { anfrage -> if (!geloest) flaeche(anfrage) } }
                val analyse = ImageAnalysis.Builder()
                    .setResolutionSelector(
                        ResolutionSelector.Builder()
                            .setResolutionStrategy(ResolutionStrategy(Size(640, 480), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER))
                            .build(),
                    )
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
                    .build()
                analyse.setAnalyzer(bildfaden) { bild(it, vorn) }
                faelle = arrayOf(bild, analyse)
                p.bindToLifecycle(besitzer, wahl, bild, analyse)
            } catch (_: Exception) {
                // Kamera belegt (etwa im Anruf) oder keine da. Bewusst ohne Einzelheiten (Regel 4).
                kameraLoesen()
                fehlschlag()
            }
        }, haupt)
    }

    /** Hört auf und gibt die Videonotiz zurück, `null` bei einem Fehler. Wartet, nie auf dem Faden der Oberfläche. */
    fun beenden(): Ergebnis? {
        weiter = false
        haupt.execute(::kameraLoesen)
        tonfaden.join()
        try {
            bildfaden.submit(::bildSchliessen).get()
        } catch (_: Exception) {
            fehler = true
        }
        bildfaden.shutdown()
        val fertig = mischer.beenden()
        val mp4 = try {
            if (fertig && !fehler) lesen() else null
        } catch (_: Exception) {
            null
        } finally {
            try {
                Os.close(datei)
            } catch (_: Exception) {
            }
        }
        return mp4?.let { Ergebnis(it, minOf(tonMs, Video.MAX_MS)) }
    }

    /** Hört auf und vergisst alles. Wartet nicht. */
    fun verwerfen() {
        weiter = false
        haupt.execute(::kameraLoesen)
        Thread { beenden()?.mp4?.fill(0) }.start()
    }

    /** Merkt den Fehler und sagt es einmal, solange die Aufnahme noch läuft. */
    private fun fehlschlag() {
        fehler = true
        if (weiter && !kaputtGemeldet) {
            kaputtGemeldet = true
            kaputt()
        }
    }

    private fun kameraLoesen() {
        if (geloest) return
        geloest = true
        try {
            anbieter?.unbind(*faelle)
        } catch (_: Exception) {
        }
        flaeche(null)
    }

    // --- Bild ----------------------------------------------------------------------------------------------

    private fun bild(proxy: ImageProxy, vorn: Boolean) {
        try {
            val start = beginnNs
            if (!weiter || start == 0L) return
            val us = (System.nanoTime() - start) / 1000
            if (us > Video.MAX_MS * 1000 || us <= letzteUs) return
            val c = bildcodec ?: bildEinrichten(proxy, vorn)
            val index = c.dequeueInputBuffer(WARTEN_US)
            if (index >= 0) {
                val ziel = c.getInputImage(index)
                if (ziel == null) {
                    c.queueInputBuffer(index, 0, 0, us, 0)
                } else {
                    for (e in 0 until 3) {
                        val quelle = proxy.planes[e].buffer
                        quelle.rewind()
                        val n = quelle.remaining()
                        if (roh.size < n) {
                            roh.fill(0)
                            roh = ByteArray(n)
                        }
                        quelle.get(roh, 0, n)
                        ebenen[e].kopieren(roh, n, stuecke[e])
                        val p = ziel.planes[e]
                        schreiben(stuecke[e], ebenen[e].kante, p.buffer, p.rowStride, p.pixelStride)
                    }
                    c.queueInputBuffer(index, 0, ebenen[0].kante * ebenen[0].kante * 3 / 2, us, 0)
                    letzteUs = us
                }
            }
            abholen(c, bildInfo, video = true, bisEnde = false)
        } catch (_: Exception) {
            // Encoder geht nicht oder bricht ab: sofort sagen, nicht erst nach 20 Sekunden.
            fehlschlag()
        } finally {
            proxy.close()
        }
    }

    private fun bildEinrichten(proxy: ImageProxy, vorn: Boolean): MediaCodec {
        val b = proxy.width
        val h = proxy.height
        val k = minOf(Video.KANTE, minOf(b, h) / 16 * 16)
        check(k >= 160)
        val drehung = proxy.imageInfo.rotationDegrees
        ebenen = Array(3) { e ->
            val p = proxy.planes[e]
            if (e == 0) Ausschnitt(k, b, h, drehung, vorn, p.rowStride, p.pixelStride)
            else Ausschnitt(k / 2, b / 2, h / 2, drehung, vorn, p.rowStride, p.pixelStride)
        }
        stuecke = Array(3) { e -> ByteArray(ebenen[e].kante * ebenen[e].kante) }
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, k, k).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            setInteger(MediaFormat.KEY_BIT_RATE, Video.BITRATE)
            setInteger(MediaFormat.KEY_FRAME_RATE, Video.BILDER)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        val c = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        try {
            c.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            c.start()
        } catch (e: Exception) {
            c.release()
            throw e
        }
        bildcodec = c
        return c
    }

    /** Schreibt eine dichte Ebene ([kante] × [kante]) in eine Ebene des Encoders mit ihren Abständen. */
    private fun schreiben(quelle: ByteArray, kante: Int, ziel: ByteBuffer, zeile: Int, schritt: Int) {
        for (y in 0 until kante) {
            val von = y * kante
            if (schritt == 1) {
                ziel.position(y * zeile)
                ziel.put(quelle, von, kante)
            } else {
                val basis = y * zeile
                for (x in 0 until kante) ziel.put(basis + x * schritt, quelle[von + x])
            }
        }
    }

    private fun bildSchliessen() {
        try {
            val c = bildcodec
            if (c == null) {
                fehler = true // nie ein Bild bekommen
                return
            }
            var versuche = 0
            while (versuche++ < 200) {
                val index = c.dequeueInputBuffer(WARTEN_US)
                if (index >= 0) {
                    c.queueInputBuffer(index, 0, 0, letzteUs + 1, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    break
                }
                abholen(c, bildInfo, video = true, bisEnde = false)
            }
            abholen(c, bildInfo, video = true, bisEnde = true)
        } catch (_: Exception) {
            fehler = true
        } finally {
            try {
                bildcodec?.release()
            } catch (_: Exception) {
            }
            bildcodec = null
            roh.fill(0)
            stuecke.forEach { it.fill(0) }
        }
    }

    // --- Ton -----------------------------------------------------------------------------------------------

    @SuppressLint("MissingPermission") // Die Oberfläche startet die Aufnahme erst mit Berechtigung.
    private fun ton() {
        var mikrofon: AudioRecord? = null
        var codec: MediaCodec? = null
        val roh = ShortArray(1024)
        try {
            val minimum = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            check(minimum > 0)
            val m = AudioRecord(MediaRecorder.AudioSource.CAMCORDER, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minimum, RATE))
            mikrofon = m
            check(m.state == AudioRecord.STATE_INITIALIZED)
            val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, RATE, 1).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, Video.TON_BITRATE)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, roh.size * 2)
            }
            val c = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            codec = c
            c.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            c.start()
            m.startRecording()
            beginnNs = System.nanoTime()
            val info = MediaCodec.BufferInfo()
            val maxProben = Video.MAX_MS * RATE / 1000
            var proben = 0L
            var gemeldet = 0L
            var summe = 0.0
            var gezaehlt = 0
            var ende = false
            var schluss = false
            while (!ende) {
                val eingang = c.dequeueInputBuffer(WARTEN_US)
                if (eingang >= 0) {
                    val puffer = c.getInputBuffer(eingang)!!
                    puffer.clear()
                    puffer.order(ByteOrder.nativeOrder())
                    if (!weiter || proben >= maxProben) {
                        c.queueInputBuffer(eingang, 0, 0, proben * 1_000_000 / RATE, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        ende = true
                        if (weiter) voll()
                    } else {
                        val gelesen = m.read(roh, 0, minOf(roh.size, puffer.remaining() / 2))
                        check(gelesen >= 0)
                        for (i in 0 until gelesen) {
                            puffer.putShort(roh[i])
                            summe += roh[i].toDouble() * roh[i]
                        }
                        gezaehlt += gelesen
                        c.queueInputBuffer(eingang, 0, gelesen * 2, proben * 1_000_000 / RATE, 0)
                        proben += gelesen
                        tonMs = proben * 1000 / RATE
                        if (proben - gemeldet >= RATE / 10) {
                            gemeldet = proben
                            val rms = if (gezaehlt == 0) 0.0 else sqrt(summe / gezaehlt) / Short.MAX_VALUE
                            pegel((rms * 4).toFloat().coerceIn(0f, 1f), tonMs)
                            summe = 0.0
                            gezaehlt = 0
                        }
                    }
                }
                if (abholen(c, info, video = false, bisEnde = false)) schluss = true
            }
            m.stop()
            if (!schluss) abholen(c, info, video = false, bisEnde = true)
        } catch (_: Exception) {
            // Mikrofon belegt oder kein Encoder. Bewusst ohne Einzelheiten (Regel 4).
            fehlschlag()
        } finally {
            roh.fill(0)
            try {
                codec?.release()
            } catch (_: Exception) {
            }
            try {
                mikrofon?.release()
            } catch (_: Exception) {
            }
        }
    }

    // --- Gemeinsam -----------------------------------------------------------------------------------------

    /** Holt fertige Stücke eines Encoders ab und gibt sie dem [mischer]. `true`, sobald das Ende kam. */
    private fun abholen(c: MediaCodec, info: MediaCodec.BufferInfo, video: Boolean, bisEnde: Boolean): Boolean {
        var versuche = 0
        while (true) {
            val index = c.dequeueOutputBuffer(info, if (bisEnde) WARTEN_US else 0)
            if (index == MediaCodec.INFO_TRY_AGAIN_LATER) {
                if (bisEnde && ++versuche < 200) continue else return false
            }
            if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                mischer.spur(c.outputFormat, video)
                continue
            }
            if (index < 0) continue
            val puffer = c.getOutputBuffer(index)!!
            val konfig = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
            if (!konfig && info.size > 0) {
                puffer.position(info.offset)
                puffer.limit(info.offset + info.size)
                mischer.schreiben(video, puffer, info)
            }
            c.releaseOutputBuffer(index, false)
            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return true
        }
    }

    private fun lesen(): ByteArray {
        val groesse = Os.fstat(datei).st_size
        check(groesse in 1..MAX_BYTES)
        Os.lseek(datei, 0, OsConstants.SEEK_SET)
        val aus = ByteArray(groesse.toInt())
        var pos = 0
        while (pos < aus.size) {
            val n = Os.read(datei, aus, pos, aus.size - pos)
            if (n <= 0) break
            pos += n
        }
        if (pos != aus.size) {
            aus.fill(0)
            error("kurz")
        }
        return aus
    }

    /**
     * Legt Bild und Ton in die MP4-Datei. `MediaMuxer` beginnt erst, wenn beide Spuren bekannt sind, was der Ton
     * vorher liefert, wartet kopiert im Arbeitsspeicher. Beide Encoder schreiben von ihrem eigenen Faden.
     */
    private class Mischer(private val m: MediaMuxer) {
        private var bildspur = -1
        private var tonspur = -1
        private var laeuft = false
        private var vorbei = false
        private val wartend = ArrayList<Triple<Boolean, ByteArray, MediaCodec.BufferInfo>>()

        @Synchronized
        fun spur(format: MediaFormat, video: Boolean) {
            if (laeuft || vorbei) return
            if (video && bildspur < 0) bildspur = m.addTrack(format)
            if (!video && tonspur < 0) tonspur = m.addTrack(format)
            if (bildspur >= 0 && tonspur >= 0) {
                m.start()
                laeuft = true
                for ((v, daten, info) in wartend) {
                    m.writeSampleData(if (v) bildspur else tonspur, ByteBuffer.wrap(daten), info)
                    daten.fill(0)
                }
                wartend.clear()
            }
        }

        @Synchronized
        fun schreiben(video: Boolean, puffer: ByteBuffer, info: MediaCodec.BufferInfo) {
            if (vorbei) return
            if (laeuft) {
                m.writeSampleData(if (video) bildspur else tonspur, puffer, info)
            } else if (wartend.size < 2000) {
                val daten = ByteArray(info.size)
                puffer.get(daten)
                val kopie = MediaCodec.BufferInfo().apply { set(0, info.size, info.presentationTimeUs, info.flags) }
                wartend += Triple(video, daten, kopie)
            }
        }

        /** Schließt die Datei. `true`, wenn sie vollständig ist. */
        @Synchronized
        fun beenden(): Boolean {
            vorbei = true
            wartend.forEach { it.second.fill(0) }
            wartend.clear()
            return try {
                if (laeuft) m.stop()
                laeuft
            } catch (_: Exception) {
                false
            } finally {
                try {
                    m.release()
                } catch (_: Exception) {
                }
            }
        }
    }

    private companion object {
        const val WARTEN_US = 10_000L
        const val RATE = 44_100
        const val MAX_BYTES = 40L * 1024 * 1024
    }
}
