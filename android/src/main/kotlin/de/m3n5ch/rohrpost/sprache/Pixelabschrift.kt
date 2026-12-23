package de.m3n5ch.rohrpost.sprache

import android.media.AudioFormat
import android.os.Build
import android.os.ParcelFileDescriptor
import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.common.audio.AudioSource
import com.google.mlkit.genai.speechrecognition.SpeechRecognition
import com.google.mlkit.genai.speechrecognition.SpeechRecognizer
import com.google.mlkit.genai.speechrecognition.SpeechRecognizerOptions
import com.google.mlkit.genai.speechrecognition.SpeechRecognizerResponse
import com.google.mlkit.genai.speechrecognition.speechRecognizerOptions
import com.google.mlkit.genai.speechrecognition.speechRecognizerRequest
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale

/**
 * Die Abschrift eingehender Sprachnachrichten durch die eingebaute Spracherkennung des Handys (ML Kit GenAI Speech
 * Recognition, Gemini Nano, „Advanced“, Deutsch). Sie läuft ganz auf dem Gerät, Rohrpost öffnet dafür kein Netz und
 * lädt von selbst kein Modell nach (nur auf Tipp, siehe [einrichten]): Nur wenn das Handy sie schon bietet ([bereit]), gibt es eine Abschrift, sonst bleibt es still
 * bei „Sprachnachricht, 12 Sekunden“. Gedacht für Pixel 10 und neuer. Die Tondaten gehen nur über den Arbeitsspeicher
 * (eine Leitung, `pipe`), nie über eine Datei, und werden danach überschrieben (AGENTS.md, Regel 5).
 */
class Pixelabschrift {
    private companion object {
        /** Rund 20 Sekunden je Stück (16 kHz). */
        const val STUECK_WERTE = 20 * Abschrifttext.RATE

        /** Ein gescheitertes Stück wird höchstens zweimal halbiert (20, 10, 5 Sekunden). */
        const val MAX_TEILUNGEN = 2

        /** Nach so langer Suche (ab dem ersten Stück) wird nicht mehr geteilt, der Rest scheiternder Stücke wird zu „…“. */
        const val GESAMTFRIST_NS = 45_000_000_000L

        /** Kleiner als drei Sekunden wird nicht weiter geteilt. */
        const val KLEINSTES_STUECK = 3 * Abschrifttext.RATE
    }

    private var erkenner: SpeechRecognizer? = null

    /**
     * Warum [bereit] zuletzt „nein“ sagte, als kurzes Wort für die Einstellungen (nie Inhalt): `NICHT_GELADEN`,
     * `LAEDT`, `NICHT_UNTERSTUETZT`, `UNBEKANNT` oder `FEHLER <Art>`. Leer, solange es bereit ist oder nicht geprüft wurde.
     */
    @Volatile var grund: String = ""
        private set

    /** Ob das Handy die Abschrift schon fertig eingerichtet hat. Ein Download wird hier nie angestoßen. Wirft nie. */
    suspend fun bereit(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            grund = "NICHT_UNTERSTUETZT"
            return false
        }
        return try {
            val status = holen().checkStatus()
            grund = when (status) {
                FeatureStatus.AVAILABLE -> ""
                FeatureStatus.DOWNLOADABLE -> "NICHT_GELADEN"
                FeatureStatus.DOWNLOADING -> "LAEDT"
                FeatureStatus.UNAVAILABLE -> "NICHT_UNTERSTUETZT"
                else -> "UNBEKANNT"
            }
            status == FeatureStatus.AVAILABLE
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            throw e
        } catch (e: Exception) {
            grund = "FEHLER " + e.javaClass.simpleName
            false
        } catch (e: LinkageError) {
            grund = "FEHLER " + e.javaClass.simpleName
            false
        }
    }

    /**
     * Stößt auf ausdrücklichen Wunsch des Menschen (Knopf „Abschrift einrichten“) den Download des Sprachmodells durch
     * Googles AICore an. Rohrpost lädt selbst nichts, Google tut es. Gibt zurück, ob das Modell danach bereit ist,
     * und merkt sich sonst den Grund ([grund]). Wirft nie.
     */
    suspend fun einrichten(fortschritt: (geladen: Long, gesamt: Long) -> Unit = { _, _ -> }): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
        try {
            val e = holen()
            val vorher = e.checkStatus()
            if (vorher == FeatureStatus.DOWNLOADABLE || vorher == FeatureStatus.DOWNLOADING) {
                var fehler: String? = null
                var gesamt = 0L
                e.download().collect { st ->
                    when (st) {
                        is DownloadStatus.DownloadStarted -> {
                            gesamt = st.bytesToDownload
                            fortschritt(0L, gesamt)
                        }
                        is DownloadStatus.DownloadProgress -> fortschritt(st.totalBytesDownloaded, gesamt)
                        is DownloadStatus.DownloadFailed -> fehler = "FEHLER Download " + st.e.javaClass.simpleName
                        else -> Unit
                    }
                }
                fehler?.let {
                    grund = it
                    return false
                }
            }
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            throw e
        } catch (e: Exception) {
            grund = "FEHLER " + e.javaClass.simpleName
            return false
        } catch (e: LinkageError) {
            grund = "FEHLER " + e.javaClass.simpleName
            return false
        }
        return bereit()
    }

    /** Der Text der Sprachnachricht (AAC in ADTS), `null`, wenn nichts zu verstehen war. Wirft, wenn es scheiterte. */
    suspend fun abschreiben(aac: ByteArray): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) error("erst ab Android 11")
        val ton = Tonwandler.dekodieren(aac)
        try {
            if (ton.pcm.isEmpty()) return null
            val teile = ArrayList<String>()
            var letzter: Exception? = null
            var geklappt = 0
            val frist = System.nanoTime() + GESAMTFRIST_NS
            // In Stücken, weil ein Abschnitt mit Geräusch, aber ohne Sprache sonst den ganzen Lauf kippt (AICore:
            // „No results“). Geschnitten wird an der leisesten Stelle kurz vor dem Ende, damit kein Wort zerrissen wird.
            // Scheitert ein Stück, wird es halbiert (siehe [erkennenRobust]), eine Lücke wird mit „…“ gekennzeichnet.
            var anfang = 0
            while (anfang < ton.pcm.size) {
                val ende = Abschrifttext.schnittstelle(ton.pcm, anfang, STUECK_WERTE)
                val werte = ton.pcm.copyOfRange(anfang, ende)
                anfang = ende
                geklappt += erkennenRobust(werte, teile, frist, 0) { letzter = it }
                werte.fill(0)
            }
            if (geklappt == 0) throw letzter ?: IllegalStateException("kein Stück erkannt")
            // Keine zwei Lücken hintereinander, auch nicht über Stückgrenzen.
            val sauber = ArrayList<String>()
            for (t in teile) if (t != Abschrifttext.WEITER || sauber.lastOrNull() != Abschrifttext.WEITER) sauber.add(t)
            return Abschrifttext.zusammen(sauber, ton.abgeschnitten)
        } finally {
            ton.pcm.fill(0)
        }
    }

    /**
     * Erkennt [werte]. Scheitert das (typisch: ein Abschnitt mit Geräusch, aber ohne erkennbare Sprache, dann meldet
     * AICore „No results“ und kippt sonst den ganzen Lauf), wird das Stück an der leisesten Stelle halbiert und jede
     * Hälfte für sich versucht, bis es unter [KLEINSTES_STUECK] Werten ist. Was nicht zu verstehen war, wird als „…“
     * vermerkt (nie zweimal hintereinander). Gibt zurück, wie viele Teilstücke erkannt wurden.
     */
    private suspend fun erkennenRobust(werte: ShortArray, aus: MutableList<String>, frist: Long, tiefe: Int, fehler: (Exception) -> Unit): Int {
        try {
            erkennen(werte)?.let { aus.add(it) }
            return 1
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            throw e
        } catch (e: Exception) {
            fehler(e)
        }
        // Zu klein, zu oft geteilt oder die Gesamtfrist ist um (jeder Fehlversuch kostet Sekunden): als Lücke vermerken.
        if (werte.size < KLEINSTES_STUECK || tiefe >= MAX_TEILUNGEN || System.nanoTime() > frist) {
            if (aus.lastOrNull() != Abschrifttext.WEITER) aus.add(Abschrifttext.WEITER)
            return 0
        }
        val mitte = Abschrifttext.schnittstelle(werte, 0, werte.size / 2)
        val vorn = werte.copyOfRange(0, mitte)
        val hinten = werte.copyOfRange(mitte, werte.size)
        val n = erkennenRobust(vorn, aus, frist, tiefe + 1, fehler) + erkennenRobust(hinten, aus, frist, tiefe + 1, fehler)
        vorn.fill(0)
        hinten.fill(0)
        return n
    }

    /** Erkennt ein Stück Tondaten (16 kHz, mono, 16 Bit) über eine Leitung und gibt den Text zurück, `null` wenn keiner. */
    private suspend fun erkennen(werte: ShortArray): String? {
        val bytes = ByteArray(werte.size * 2)
        var pfd: ParcelFileDescriptor? = null
        var quelle: AudioSource? = null
        var schreiberZu: ParcelFileDescriptor? = null
        var faden: Thread? = null
        try {
            ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(werte)
            val leitung = ParcelFileDescriptor.createPipe()
            pfd = leitung[0]
            val schreiber = leitung[1]
            schreiberZu = schreiber
            val f = Thread {
                try {
                    ParcelFileDescriptor.AutoCloseOutputStream(schreiber).use { it.write(bytes) }
                } catch (_: Exception) {
                    // Gegenstelle zu früh zu: die Erkennung meldet es selbst
                }
            }
            faden = f
            f.start()
            val format = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(Abschrifttext.RATE)
                .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                .build()
            val q = AudioSource.fromPfd(pfd, AudioSource.Mode.ONE_SHOT, format)
            quelle = q
            val anfrage = speechRecognizerRequest { audioSource = q }
            val teile = ArrayList<String>()
            var fehler: Exception? = null
            holen().startRecognition(anfrage).collect { antwort ->
                when (antwort) {
                    is SpeechRecognizerResponse.FinalTextResponse -> teile.add(antwort.text)
                    is SpeechRecognizerResponse.ErrorResponse -> fehler = antwort.e
                    else -> Unit
                }
            }
            fehler?.let { throw it }
            return Abschrifttext.zusammen(teile)
        } finally {
            leise { quelle?.close() }
            leise { pfd?.close() }
            leise { schreiberZu?.close() }
            leise { faden?.join(2_000) }
            bytes.fill(0)
        }
    }

    /** Gibt die Erkennung frei, damit sie nicht im Arbeitsspeicher liegen bleibt. */
    fun freigeben() {
        leise { erkenner?.close() }
        erkenner = null
    }

    private fun holen(): SpeechRecognizer = erkenner ?: SpeechRecognition.getClient(
        speechRecognizerOptions {
            locale = Locale.GERMANY
            preferredMode = SpeechRecognizerOptions.Mode.MODE_ADVANCED
        },
    ).also { erkenner = it }

    override fun toString(): String = "Pixelabschrift"
}
