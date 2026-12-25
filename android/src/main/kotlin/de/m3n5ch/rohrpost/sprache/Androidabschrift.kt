package de.m3n5ch.rohrpost.sprache

import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.annotation.RequiresApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/**
 * Versuch (Vorschlag zu den Google-Teilen, 24.12.2026): Abschrift einer fertigen Sprachnachricht mit der
 * Spracherkennung von Android auf dem Gerät statt mit ML Kit. Nur zum Vergleich für den Eigentümer
 * („Abschrift erproben“), nichts wird gespeichert oder gesendet. Die Tondaten gehen nur über eine Leitung im
 * Arbeitsspeicher und werden danach überschrieben (AGENTS.md, Regel 5). Kein Inhalt ins Protokoll (Regel 4).
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
class Androidabschrift(private val kontext: Context) {
    /** [code] ist die Fehlernummer von [SpeechRecognizer], nie ein Inhalt. */
    class Fehler(val code: Int) : Exception("Erkennung gescheitert: $code")

    fun verfuegbar(): Boolean = SpeechRecognizer.isOnDeviceRecognitionAvailable(kontext)

    /**
     * [text] ist leer, wenn nichts zu verstehen war. [sekunden] Länge des Tons, [stuecke] gemeldete Teilergebnisse,
     * [abbruch] die Fehlernummer, falls die Erkennung nach ersten Teilen abbrach.
     */
    class Ergebnis(val text: String, val sekunden: Int, val stuecke: Int, val abbruch: Int?)

    /** [tempo] ist das Vielfache des Sprechtempos, in dem der Ton ankommt. Wirft [Fehler] oder bei Zeitablauf. */
    suspend fun abschreiben(aac: ByteArray, tempo: Int): Ergebnis {
        val ton = withContext(Dispatchers.Default) { Tonwandler.dekodieren(aac) }
        val bytes = ByteArray(ton.pcm.size * 2)
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(ton.pcm)
        ton.pcm.fill(0)
        try {
            return erkennen(bytes, tempo)
        } finally {
            bytes.fill(0)
        }
    }

    private suspend fun erkennen(bytes: ByteArray, tempo: Int): Ergebnis = withContext(Dispatchers.Main) {
        val dauerMs = bytes.size / 2 * 1000L / Abschrifttext.RATE
        val (lesen, schreiben) = ParcelFileDescriptor.createPipe()
        val erkenner = SpeechRecognizer.createOnDeviceSpeechRecognizer(kontext)
        val schreiber = Thread {
            try {
                // Gedrosselt: Auf einmal geschrieben, fehlten ganze Stellen. Im Sprechtempo kam alles an.
                ParcelFileDescriptor.AutoCloseOutputStream(schreiben).use { aus ->
                    var ab = 0
                    while (ab < bytes.size) {
                        val n = minOf(HAPPEN, bytes.size - ab)
                        aus.write(bytes, ab, n)
                        ab += n
                        Thread.sleep(HAPPEN_MS / tempo)
                    }
                }
            } catch (_: Exception) {
                // Gegenstelle zu früh zu: die Erkennung meldet es selbst
            }
        }
        try {
            val teile = ArrayList<String>()
            val ende = CompletableDeferred<Int?>()
            erkenner.setRecognitionListener(object : RecognitionListener {
                override fun onSegmentResults(ergebnis: Bundle) {
                    erstes(ergebnis)?.let(teile::add)
                }

                override fun onEndOfSegmentedSession() {
                    ende.complete(null)
                }

                // Manche Dienste übergehen die Stückelung und melden alles auf einmal.
                override fun onResults(ergebnis: Bundle?) {
                    erstes(ergebnis)?.let(teile::add)
                    ende.complete(null)
                }

                override fun onError(fehler: Int) {
                    if (teile.isEmpty()) ende.completeExceptionally(Fehler(fehler))
                    else ende.complete(fehler)
                }

                override fun onReadyForSpeech(p: Bundle?) = Unit
                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(pegel: Float) = Unit
                override fun onBufferReceived(puffer: ByteArray?) = Unit
                override fun onEndOfSpeech() = Unit
                override fun onPartialResults(p: Bundle?) = Unit
                override fun onEvent(art: Int, p: Bundle?) = Unit
            })
            val absicht = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "de-DE")
                .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, lesen)
                .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
                .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, Abschrifttext.RATE)
                .putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_AUDIO_SOURCE)
            schreiber.start()
            erkenner.startListening(absicht)
            val abbruch = withTimeout(dauerMs + FRIST_MS) { ende.await() }
            Ergebnis(Abschrifttext.zusammen(teile).orEmpty(), (dauerMs / 1000).toInt(), teile.size, abbruch)
        } finally {
            schreiber.interrupt()
            leise { erkenner.destroy() }
            leise { lesen.close() }
            leise { schreiben.close() }
        }
    }

    private fun erstes(b: Bundle?): String? =
        b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }

    private companion object {
        const val FRIST_MS = 60_000L

        /** 100 ms Ton (16 kHz, 16 Bit, mono) je Happen. */
        const val HAPPEN = 3_200
        const val HAPPEN_MS = 100L
    }
}
