package de.m3n5ch.rohrpost.kern

import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull

/**
 * Zugangsschlüssel für Sealed Sender (M8a) aus libsignal (`ProfileKey.deriveAccessKey`). Gegenprobe mit der
 * Beschreibung von Signal: AES-256-GCM über 16 Nullbytes mit dem Profilschlüssel und einer Nonce aus 12 Nullbytes,
 * davon die ersten 16 Bytes (Signal-Android `UnidentifiedAccess.deriveAccessKeyFrom`, heute in libsignal).
 */
class ProfilschluesselTest {
    private fun nachBeschreibung(profil: ByteArray): ByteArray {
        val aes = Cipher.getInstance("AES/GCM/NoPadding")
        aes.init(Cipher.ENCRYPT_MODE, SecretKeySpec(profil, "AES"), GCMParameterSpec(128, ByteArray(12)))
        return aes.doFinal(ByteArray(16)).copyOf(16)
    }

    @Test
    fun zugangsschluesselWieBeiSignal() {
        val feste = listOf(ByteArray(32), ByteArray(32) { it.toByte() }, ByteArray(32) { 0xFF.toByte() })
        for (profil in feste + List(5) { Profilschluessel.neu() }) {
            val zugang = assertNotNull(Profilschluessel.zugangsschluessel(profil))
            assertEquals(Profilschluessel.ZUGANG, zugang.size)
            assertContentEquals(nachBeschreibung(profil), zugang)
        }
    }

    @Test
    fun jederProfilschluesselIstNeu() {
        val a = Profilschluessel.neu()
        val b = Profilschluessel.neu()
        assertEquals(Inhalt.PROFIL, a.size)
        assertFalse(a.contentEquals(b))
        assertFalse(Profilschluessel.zugangsschluessel(a)!!.contentEquals(Profilschluessel.zugangsschluessel(b)!!))
    }
}
