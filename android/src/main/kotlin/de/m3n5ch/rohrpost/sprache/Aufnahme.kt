package de.m3n5ch.rohrpost.sprache

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaRecorder
import java.nio.ByteOrder
import kotlin.math.sqrt

/**
 * Eine Aufnahme vom Mikrofon (seit M6c): `AudioRecord` liefert Rohdaten, `MediaCodec` macht AAC daraus, jeder
 * Rahmen bekommt einen ADTS-Kopf. Alles bleibt im Arbeitsspeicher, keine Datei (AGENTS.md, Regel 5), Rohdaten
 * werden nach Gebrauch überschrieben. Läuft auf einem eigenen Faden, [pegel] meldet von dort etwa zehnmal je
 * Sekunde Lautstärke (0 bis 1) und bisherige Länge, [voll] einmal, wenn [Sprache.MAX_MS] erreicht ist.
 *
 * Braucht die Berechtigung RECORD_AUDIO, die Oberfläche fragt vorher.
 */
class Aufnahme(
    private val pegel: (Float, Long) -> Unit,
    private val voll: () -> Unit,
) {
    /** Das Ergebnis: AAC in ADTS-Rahmen und die Länge in Millisekunden. */
    class Ergebnis(val aac: ByteArray, val dauerMs: Long) {
        override fun toString(): String = "Ergebnis(${aac.size} Bytes, $dauerMs ms)"
    }

    @Volatile private var weiter = true
    @Volatile private var fehler = false
    private var ergebnis: Ergebnis? = null
    private val faden = Thread(::laufen, "rohrpost-aufnahme")

    fun starten() {
        faden.start()
    }

    /** Hört auf und gibt die Aufnahme zurück, `null` bei einem Fehler. Wartet auf den Faden, nie auf dem der Oberfläche. */
    fun beenden(): Ergebnis? {
        weiter = false
        faden.join()
        return if (fehler) null else ergebnis
    }

    /** Hört auf und vergisst alles. Wartet nicht. */
    fun verwerfen() {
        weiter = false
        Thread {
            faden.join()
            ergebnis?.aac?.fill(0)
            ergebnis = null
        }.start()
    }

    @SuppressLint("MissingPermission") // Die Oberfläche startet die Aufnahme erst mit Berechtigung.
    private fun laufen() {
        var mikrofon: AudioRecord? = null
        var codec: MediaCodec? = null
        val aus = Puffer()
        val roh = ShortArray(Adts.PROBEN)
        try {
            val minimum = AudioRecord.getMinBufferSize(Sprache.RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            check(minimum > 0)
            val m = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                Sprache.RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minimum, Sprache.RATE), // etwa eine halbe Sekunde
            )
            mikrofon = m
            check(m.state == AudioRecord.STATE_INITIALIZED)
            val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, Sprache.RATE, 1).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, Sprache.BITRATE)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, Adts.PROBEN * 2)
            }
            val c = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            codec = c
            c.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            c.start()
            m.startRecording()
            val info = MediaCodec.BufferInfo()
            val maxProben = Sprache.MAX_MS * Sprache.RATE / 1000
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
                    val fertig = !weiter || proben >= maxProben
                    if (fertig) {
                        c.queueInputBuffer(eingang, 0, 0, zeit(proben), MediaCodec.BUFFER_FLAG_END_OF_STREAM)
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
                        c.queueInputBuffer(eingang, 0, gelesen * 2, zeit(proben), 0)
                        proben += gelesen
                        if (proben - gemeldet >= Sprache.RATE / 10) {
                            gemeldet = proben
                            val rms = if (gezaehlt == 0) 0.0 else sqrt(summe / gezaehlt) / Short.MAX_VALUE
                            pegel((rms * 4).toFloat().coerceIn(0f, 1f), proben * 1000 / Sprache.RATE)
                            summe = 0.0
                            gezaehlt = 0
                        }
                    }
                }
                if (abholen(c, info, aus, bisEnde = false)) schluss = true
            }
            m.stop()
            if (!schluss) abholen(c, info, aus, bisEnde = true)
            val aac = aus.fertig()
            val rahmen = Adts.rahmen(aac, Sprache.RATE, 1)
            if (rahmen == null || rahmen == 0) {
                aac.fill(0)
                fehler = true
            } else {
                ergebnis = Ergebnis(aac, minOf(proben * 1000 / Sprache.RATE, Sprache.MAX_MS))
            }
        } catch (_: Exception) {
            // Mikrofon belegt, kein Encoder oder Ähnliches. Bewusst ohne Einzelheiten (Regel 4).
            fehler = true
            aus.vergessen()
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

    /** Holt fertige AAC-Rahmen ab und schreibt sie mit ADTS-Kopf nach [aus]. `true`, sobald das Ende kam. */
    private fun abholen(c: MediaCodec, info: MediaCodec.BufferInfo, aus: Puffer, bisEnde: Boolean): Boolean {
        var versuche = 0
        while (true) {
            val index = c.dequeueOutputBuffer(info, WARTEN_US)
            if (index == MediaCodec.INFO_TRY_AGAIN_LATER) {
                // Am Ende höchstens etwa zwei Sekunden auf den Rest warten.
                if (bisEnde && ++versuche < 200) continue else return false
            }
            if (index < 0) continue // Format geändert: Rate und Kanäle legt Rohrpost selbst fest
            val puffer = c.getOutputBuffer(index)!!
            val konfig = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
            if (!konfig && info.size > 0) {
                val daten = ByteArray(info.size)
                puffer.position(info.offset)
                puffer.get(daten)
                aus.schreiben(Adts.kopf(daten.size, Sprache.RATE, 1))
                aus.schreiben(daten)
                daten.fill(0)
            }
            c.releaseOutputBuffer(index, false)
            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return true
        }
    }

    private fun zeit(proben: Long) = proben * 1_000_000 / Sprache.RATE

    /** Wachsender Puffer, der beim Wachsen und Vergessen den alten Inhalt überschreibt. */
    private class Puffer {
        private var daten = ByteArray(64 * 1024)
        private var laenge = 0

        fun schreiben(b: ByteArray) {
            if (laenge + b.size > daten.size) {
                val neu = daten.copyOf(maxOf(daten.size * 2, laenge + b.size))
                daten.fill(0)
                daten = neu
            }
            b.copyInto(daten, laenge)
            laenge += b.size
        }

        fun fertig(): ByteArray = daten.copyOf(laenge).also { vergessen() }

        fun vergessen() {
            daten.fill(0)
            laenge = 0
        }
    }

    private companion object {
        const val WARTEN_US = 10_000L
    }
}
