package de.m3n5ch.rohrpost.sprache

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.PowerManager

/**
 * Seit dem Paket „Bildschirm am Ohr“: Hält jemand das Handy beim Abhören einer Sprachnachricht ans Ohr, geht der
 * Bildschirm aus (Näherungssensor, wie beim Anruf), damit das Ohr keine Knöpfe trifft, und der Ton kommt leise aus
 * der Hörmuschel statt aus dem Lautsprecher. Nicht, wenn Kopfhörer, Bluetooth oder das Auto den Ton bekommen.
 *
 * Nur der Sensor, die Bildschirmsperre und der Tonweg. Was mit der Wiedergabe geschieht, entscheidet die
 * [Sprechstelle]. Alle Aufrufe und Meldungen auf dem Faden der Oberfläche.
 */
class Ohrnaehe(kontext: Context, private val wechsel: (nah: Boolean) -> Unit) {
    private val sensoren = kontext.getSystemService(SensorManager::class.java)
    private val sensor: Sensor? = sensoren?.getDefaultSensor(Sensor.TYPE_PROXIMITY)
    private val energie = kontext.getSystemService(PowerManager::class.java)
    private val ton = kontext.getSystemService(AudioManager::class.java)
    private var sperre: PowerManager.WakeLock? = null
    private var hoererAn = false
    private var alterModus = AudioManager.MODE_NORMAL
    private var hoert = false

    private val lauscher = object : SensorEventListener {
        override fun onSensorChanged(e: SensorEvent) {
            val s = sensor ?: return
            wechsel(nah(e.values.firstOrNull() ?: return, s.maximumRange))
        }

        override fun onAccuracyChanged(s: Sensor?, genauigkeit: Int) = Unit
    }

    /** Ob es den Sensor und die passende Bildschirmsperre gibt. */
    fun moeglich(): Boolean = sensor != null && energie?.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK) == true

    /** Auf das Ohr achten oder nicht mehr. Beim Einschalten meldet der Sensor gleich, wo er steht. */
    fun beobachten(an: Boolean) {
        if (an == hoert) return
        if (an) {
            val s = sensor ?: return
            if (!moeglich()) return
            hoert = sensoren?.registerListener(lauscher, s, SensorManager.SENSOR_DELAY_NORMAL) == true
        } else {
            sensoren?.unregisterListener(lauscher)
            hoert = false
        }
    }

    /** Bildschirm aus, solange etwas nah am Sensor ist. Beim Lösen bleibt er aus, bis das Ohr weg ist. */
    fun bildschirm(aus: Boolean) {
        if (aus) {
            if (sperre?.isHeld == true) return
            val e = energie ?: return
            sperre = e.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "rohrpost:ohr").also {
                // Höchstens so lang wie die längste Sprachnachricht plus Luft, falls das Lösen ausbliebe.
                it.acquire(HOECHSTENS_MS)
            }
        } else {
            sperre?.let { if (it.isHeld) it.release(PowerManager.RELEASE_FLAG_WAIT_FOR_NO_PROXIMITY) }
            sperre = null
        }
    }

    /** Ton an die Hörmuschel oder zurück. Vorher den Spieler mit den Merkmalen für Gespräche bauen. */
    fun hoerer(an: Boolean) {
        val a = ton ?: return
        if (an == hoererAn) return
        hoererAn = an
        if (an) {
            alterModus = a.mode
            a.mode = AudioManager.MODE_IN_COMMUNICATION
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                a.availableCommunicationDevices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE }
                    ?.let { a.setCommunicationDevice(it) }
            } else {
                @Suppress("DEPRECATION")
                a.isSpeakerphoneOn = false
            }
        } else {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) a.clearCommunicationDevice()
            a.mode = alterModus
        }
    }

    /** Hört gerade etwas anderes als das Handy selbst zu: Kopfhörer, Bluetooth, USB, Hörgerät, Auto. */
    fun extern(): Boolean = ton?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)?.any { extern(it.type) } == true

    /** Alles zurück: Sensor aus, Bildschirm frei (sobald das Ohr weg ist), Ton wieder normal. */
    fun aus() {
        beobachten(false)
        bildschirm(false)
        hoerer(false)
    }

    companion object {
        /** Obergrenze für die Bildschirmsperre, falls das Lösen ausbliebe. */
        const val HOECHSTENS_MS = 30 * 60 * 1000L

        /** Viele Sensoren kennen nur nah (0) und fern (Höchstwert), manche messen Zentimeter. Nah heißt unter 5 cm. */
        fun nah(wert: Float, hoechstwert: Float): Boolean = wert < minOf(hoechstwert, 5f)

        // TYPE_BLE_* und TYPE_HEARING_AID kommen aus neueren Fassungen als Zahl, ältere Geräte melden sie nie.
        @SuppressLint("InlinedApi")
        fun extern(art: Int): Boolean = art in setOf(
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_USB_DEVICE,
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_BLE_SPEAKER,
            AudioDeviceInfo.TYPE_HEARING_AID,
            AudioDeviceInfo.TYPE_BUS,
        )
    }
}
