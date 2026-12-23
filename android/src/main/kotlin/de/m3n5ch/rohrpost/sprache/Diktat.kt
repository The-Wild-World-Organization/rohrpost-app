package de.m3n5ch.rohrpost.sprache

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.annotation.RequiresApi
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import de.m3n5ch.rohrpost.ui.Diktathinweis
import de.m3n5ch.rohrpost.ui.Diktattext
import java.util.Locale

/**
 * Diktieren (Paket „Diktieren“, Wunsch des Eigentümers vom 10.12.2026): Gesprochenes erscheint als Text im
 * Schreibfeld, gesendet wird wie immer mit „Senden“. Nur mit der Spracherkennung von Android **auf dem Handy**
 * ([SpeechRecognizer.createOnDeviceSpeechRecognizer], ab Android 12): Die Stimme verlässt das Gerät nie, Rohrpost
 * spricht mit keinem weiteren Ziel (AGENTS.md, Regel 6), es entsteht keine Datei. Wo Android keine Erkennung auf
 * dem Handy hat, sagt es beim Tippen auf den Knopf ein Hinweis ([Diktathinweis.GEHT_NICHT]). Seit 0.30 steht der Knopf
 * ab Android 12 immer da: In 0.29 versteckte ihn `isOnDeviceRecognitionAvailable` auf einem Pixel ohne Erklärung.
 *
 * Die Erkennung hört nach einer Pause von selbst auf. Solange niemand „Fertig“ tippt, beginnt sie nach jedem
 * erkannten Satz neu, erst Stille ohne Wort beendet das Diktat. Alle Aufrufe auf dem Faden der Oberfläche.
 * Erkannter Text steht nur im Arbeitsspeicher und nie im Protokoll (Regel 4).
 */
class Diktat(private val kontext: Context) {
    /** Ob es den Knopf gibt: ab Android 12. Ob das Handy wirklich auf dem Gerät erkennen kann, zeigt erst der Versuch. */
    val verfuegbar: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    var laeuft: Boolean by mutableStateOf(false)
        private set

    /** Alles, was seit dem Beginn erkannt wurde, auch das noch unfertige Stück. */
    var gesagt: String by mutableStateOf("")
        private set

    var hinweis: Diktathinweis? by mutableStateOf(null)
        private set

    private var erkenner: SpeechRecognizer? = null
    private val faden = Handler(Looper.getMainLooper())
    private val fertig = mutableListOf<String>()
    private var teil = ""

    fun erlaubt(): Boolean =
        ContextCompat.checkSelfPermission(kontext, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** Antwort auf die Frage nach dem Mikrofon. */
    fun erlaubnis(gegeben: Boolean) {
        if (gegeben) beginnen() else hinweis = Diktathinweis.MIKROFON_FEHLT
    }

    fun beginnen() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        if (laeuft || !verfuegbar) return
        if (!erlaubt()) {
            hinweis = Diktathinweis.MIKROFON_FEHLT
            return
        }
        hinweis = null
        fertig.clear()
        teil = ""
        gesagt = ""
        laeuft = true
        // Ohne Erkennung auf dem Handy nie auf eine andere ausweichen, die Stimme bliebe nicht hier.
        if (!SpeechRecognizer.isOnDeviceRecognitionAvailable(kontext)) {
            stopp(Diktathinweis.GEHT_NICHT)
            return
        }
        if (!hoeren()) stopp(if (erkenner == null) Diktathinweis.GEHT_NICHT else Diktathinweis.FEHLER)
    }

    /** „Fertig“: hört auf, was schon erkannt ist, bleibt im Feld. */
    fun beenden() {
        if (laeuft) stopp(null)
    }

    /** Verlassen der App oder des Gesprächs: hört auf, ein alter Hinweis verschwindet. */
    fun ruhe() {
        beenden()
        hinweis = null
    }

    fun zerstoeren() {
        stopp(null)
        erkenner?.destroy()
        erkenner = null
    }

    private fun stopp(neu: Diktathinweis?) {
        erkenner?.cancel()
        if (teil.isNotBlank()) fertig += teil
        teil = ""
        gesagt = Diktattext.verbinden(fertig, "")
        laeuft = false
        hinweis = neu
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun hoeren(): Boolean {
        val e = erkenner ?: runCatching { SpeechRecognizer.createOnDeviceSpeechRecognizer(kontext) }.getOrNull()
            ?.also { it.setRecognitionListener(Zuhoerer()); erkenner = it }
            ?: return false
        val absicht = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        return runCatching { e.startListening(absicht) }.isSuccess
    }

    private inner class Zuhoerer : RecognitionListener {
        override fun onPartialResults(teile: Bundle?) {
            if (!laeuft) return
            teil = erstes(teile) ?: return
            gesagt = Diktattext.verbinden(fertig, teil)
        }

        override fun onResults(ergebnis: Bundle?) {
            if (!laeuft) return
            val satz = erstes(ergebnis) ?: teil
            teil = ""
            if (satz.isNotBlank()) fertig += satz
            gesagt = Diktattext.verbinden(fertig, "")
            // Nach einem Satz weiter zuhören, bis „Fertig“ kommt.
            if (satz.isBlank()) {
                stopp(null)
                return
            }
            // Erst nach diesem Rückruf neu beginnen, sonst ist die Erkennung oft noch beschäftigt.
            faden.post {
                if (laeuft && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !hoeren()) stopp(null)
            }
        }

        override fun onError(fehler: Int) {
            if (!laeuft) return
            stopp(
                when (fehler) {
                    // Stille: das Diktat ist einfach zu Ende, still, wenn schon etwas erkannt war.
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
                        if (fertig.isEmpty() && teil.isBlank()) Diktathinweis.NICHTS_GEHOERT else null
                    // Nach einem erkannten Satz ist ein Fehler beim Neubeginn nur ein stilles Ende, der Text steht.
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY, SpeechRecognizer.ERROR_CLIENT ->
                        if (fertig.isEmpty() && teil.isBlank()) Diktathinweis.FEHLER else null
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> Diktathinweis.MIKROFON_FEHLT
                    SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ->
                        if (sprachpaketLaden()) Diktathinweis.SPRACHE_LAEDT else Diktathinweis.GEHT_NICHT
                    SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED -> Diktathinweis.GEHT_NICHT
                    else -> Diktathinweis.FEHLER
                },
            )
        }

        override fun onReadyForSpeech(p: Bundle?) = Unit
        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(pegel: Float) = Unit
        override fun onBufferReceived(puffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit
        override fun onEvent(art: Int, p: Bundle?) = Unit
    }

    /** Ab Android 13 lässt Android die Sprache für das Handy nachladen, über die eigenen Wege des Systems. */
    private fun sprachpaketLaden(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
        val e = erkenner ?: return false
        val absicht = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
        return runCatching { e.triggerModelDownload(absicht) }.isSuccess
    }

    private fun erstes(b: Bundle?): String? =
        b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()
}
