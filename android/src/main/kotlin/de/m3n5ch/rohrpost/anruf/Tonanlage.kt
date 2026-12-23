package de.m3n5ch.rohrpost.anruf

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.ToneGenerator
import android.annotation.SuppressLint
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/**
 * Ton eines Anrufs (seit M9b): Android in den Modus für Gespräche schalten, den Weg wählen (Hörmuschel,
 * Lautsprecher, Bluetooth, Kabel) und die Töne, die man vom Telefon kennt (Freiton, besetzt). Die Töne kommen vom
 * [ToneGenerator] von Android, ohne eigene Tondateien. Mikrofon und Wiedergabe selbst macht WebRTC in RingRTC.
 * Nur auf dem Hauptfaden.
 */
class Tonanlage(kontext: Context) {
    private val audio = kontext.getSystemService(AudioManager::class.java)
    private var fokus: AudioFocusRequest? = null
    private var toene: ToneGenerator? = null
    private var gewaehlt: Tonweg? = null
    private var aktiv = false
    private var besetztBis = 0L
    private val haupt = Handler(Looper.getMainLooper())

    /** Das Gespräch beginnt: Modus für Gespräche, Fokus, Ton ans Ohr (oder an Bluetooth oder Kabel, wenn da). */
    fun gespraech() {
        if (aktiv) return
        aktiv = true
        val a = audio ?: return
        val anfrage = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(attribute())
            .build()
        fokus = anfrage
        a.requestAudioFocus(anfrage)
        a.mode = AudioManager.MODE_IN_COMMUNICATION
        waehlen(gewaehlt ?: vorgabe())
    }

    /** Ein Weg, den es gerade gibt, sonst bleibt es beim alten. */
    fun waehlen(weg: Tonweg) {
        gewaehlt = weg
        val a = audio ?: return
        if (!aktiv && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val geraet = a.availableCommunicationDevices.firstOrNull { art(it) == weg }
            if (geraet != null) a.setCommunicationDevice(geraet) else if (weg == Tonweg.OHR) a.clearCommunicationDevice()
        } else {
            @Suppress("DEPRECATION")
            a.isSpeakerphoneOn = weg == Tonweg.LAUTSPRECHER
        }
    }

    fun aktuell(): Tonweg {
        val a = audio ?: return Tonweg.OHR
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            a.communicationDevice?.let(::art) ?: gewaehlt ?: Tonweg.OHR
        } else {
            @Suppress("DEPRECATION")
            if (a.isSpeakerphoneOn) Tonweg.LAUTSPRECHER else if (kabel()) Tonweg.KABEL else Tonweg.OHR
        }
    }

    /** Welche Wege es gibt. Bluetooth erst ab Android 12, vorher wählt Android selbst. */
    fun verfuegbar(): Set<Tonweg> {
        val a = audio ?: return setOf(Tonweg.OHR, Tonweg.LAUTSPRECHER)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            a.availableCommunicationDevices.mapNotNull(::art).toSet() + Tonweg.LAUTSPRECHER
        } else {
            setOf(if (kabel()) Tonweg.KABEL else Tonweg.OHR, Tonweg.LAUTSPRECHER)
        }
    }

    /** Freiton, solange es beim anderen klingelt (wie das Tuten beim Telefon). */
    fun freiton(an: Boolean) {
        if (an) ton(ToneGenerator.TONE_SUP_RINGTONE, -1) else toene?.stopTone()
    }

    /** Kurz das Besetztzeichen, wenn der andere gerade telefoniert. */
    fun besetzt() {
        ton(ToneGenerator.TONE_SUP_BUSY, BESETZT_MS)
        besetztBis = SystemClock.elapsedRealtime() + BESETZT_MS
        haupt.postDelayed({ if (!aktiv) toeneWeg() }, BESETZT_MS.toLong())
    }

    private fun toeneWeg() {
        toene?.stopTone()
        toene?.release()
        toene = null
    }

    /** Ende: Töne aus (das Besetztzeichen darf auslaufen), Android zurück in den normalen Modus. */
    fun ende() {
        if (SystemClock.elapsedRealtime() >= besetztBis) toeneWeg()
        if (!aktiv) return
        aktiv = false
        gewaehlt = null
        val a = audio ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            a.clearCommunicationDevice()
        } else {
            @Suppress("DEPRECATION")
            a.isSpeakerphoneOn = false
        }
        a.mode = AudioManager.MODE_NORMAL
        fokus?.let { a.abandonAudioFocusRequest(it) }
        fokus = null
    }

    private fun ton(art: Int, dauerMs: Int) {
        val t = toene ?: try {
            ToneGenerator(AudioManager.STREAM_VOICE_CALL, LAUTSTAERKE).also { toene = it }
        } catch (_: RuntimeException) {
            return
        }
        t.startTone(art, dauerMs)
    }

    private fun vorgabe(): Tonweg {
        val da = verfuegbar()
        return when {
            Tonweg.BLUETOOTH in da -> Tonweg.BLUETOOTH
            Tonweg.KABEL in da -> Tonweg.KABEL
            else -> Tonweg.OHR
        }
    }

    private fun kabel(): Boolean = audio?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)?.any { art(it) == Tonweg.KABEL } == true

    private fun attribute() = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    // TYPE_BLE_HEADSET (Android 12) ist eine Zahl, die der Übersetzer einsetzt. Ältere Geräte melden sie nie.
    @SuppressLint("InlinedApi")
    private fun art(g: AudioDeviceInfo): Tonweg? = when (g.type) {
        AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> Tonweg.OHR
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> Tonweg.LAUTSPRECHER
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLE_HEADSET -> Tonweg.BLUETOOTH
        AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_USB_HEADSET -> Tonweg.KABEL
        else -> null
    }

    private companion object {
        const val LAUTSTAERKE = 80
        const val BESETZT_MS = 2_500
    }
}
