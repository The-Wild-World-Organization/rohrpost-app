package de.m3n5ch.rohrpost.ablage

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Verpackt den Schlüssel der [DateiAblage], damit er nie offen im Speicher des Handys liegt. */
interface Schluesselhuelle {
    fun verpacken(roh: ByteArray): ByteArray

    fun auspacken(verpackt: ByteArray): ByteArray
}

/**
 * [Schluesselhuelle] mit einem AES-256-GCM-Schlüssel im Android-Keystore, der das Handy nie verlässt (StrongBox,
 * wo es eine gibt). Ohne Abfrage von Fingerabdruck oder PIN und auch bei gesperrtem Handy nutzbar, denn
 * Nachrichten sollen ankommen, während das Handy in der Tasche liegt (Anforderung Nr. 1). Format: 12 Bytes IV
 * vom Keystore, dann Chiffretext mit Tag.
 */
class KeystoreHuelle : Schluesselhuelle {
    private fun schluessel(): SecretKey {
        val speicher = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (speicher.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return try {
            erzeugen(strongBox = true)
        } catch (_: StrongBoxUnavailableException) {
            erzeugen(strongBox = false)
        }
    }

    private fun erzeugen(strongBox: Boolean): SecretKey {
        val spec = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setKeySize(256)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true)
            .setIsStrongBoxBacked(strongBox)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE).apply { init(spec) }.generateKey()
    }

    override fun verpacken(roh: ByteArray): ByteArray {
        val aes = Cipher.getInstance(VERFAHREN).apply { init(Cipher.ENCRYPT_MODE, schluessel()) }
        val iv = aes.iv
        check(iv.size == IV)
        return iv + aes.doFinal(roh)
    }

    override fun auspacken(verpackt: ByteArray): ByteArray {
        if (verpackt.size <= IV) throw AblageFehler(AblageFehler.Art.SCHLUESSEL_FEHLT)
        val speicher = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        val schluessel = speicher.getKey(ALIAS, null) as? SecretKey ?: throw AblageFehler(AblageFehler.Art.SCHLUESSEL_FEHLT)
        return try {
            Cipher.getInstance(VERFAHREN).apply {
                init(Cipher.DECRYPT_MODE, schluessel, GCMParameterSpec(128, verpackt, 0, IV))
            }.doFinal(verpackt, IV, verpackt.size - IV)
        } catch (_: Exception) {
            throw AblageFehler(AblageFehler.Art.SCHLUESSEL_FEHLT)
        }
    }

    override fun toString(): String = "KeystoreHuelle"

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "rohrpost-ablage"
        const val VERFAHREN = "AES/GCM/NoPadding"
        const val IV = 12
    }
}
