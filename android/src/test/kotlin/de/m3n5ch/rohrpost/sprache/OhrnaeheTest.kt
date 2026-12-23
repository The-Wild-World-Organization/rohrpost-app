package de.m3n5ch.rohrpost.sprache

import android.media.AudioDeviceInfo
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OhrnaeheTest {
    @Test
    fun nahNurUnterFuenfZentimeternOderUnterDemHoechstwert() {
        // Sensor mit nur zwei Werten: 0 nah, Höchstwert fern.
        assertTrue(Ohrnaehe.nah(0f, 5f))
        assertFalse(Ohrnaehe.nah(5f, 5f))
        // Sensor mit großem Bereich in Zentimetern.
        assertTrue(Ohrnaehe.nah(1f, 10f))
        assertFalse(Ohrnaehe.nah(8f, 10f))
        // Sensor mit kleinem Höchstwert (1 heißt fern).
        assertTrue(Ohrnaehe.nah(0f, 1f))
        assertFalse(Ohrnaehe.nah(1f, 1f))
    }

    @Test
    fun hoermuschelNurOhneKopfhoererBluetoothOderAuto() {
        assertTrue(Ohrnaehe.extern(AudioDeviceInfo.TYPE_WIRED_HEADPHONES))
        assertTrue(Ohrnaehe.extern(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP))
        assertTrue(Ohrnaehe.extern(AudioDeviceInfo.TYPE_BLE_HEADSET))
        assertTrue(Ohrnaehe.extern(AudioDeviceInfo.TYPE_USB_HEADSET))
        assertFalse(Ohrnaehe.extern(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER))
        assertFalse(Ohrnaehe.extern(AudioDeviceInfo.TYPE_BUILTIN_EARPIECE))
        assertFalse(Ohrnaehe.extern(AudioDeviceInfo.TYPE_TELEPHONY))
    }
}
