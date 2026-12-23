package de.m3n5ch.rohrpost.kern

import org.signal.libsignal.zkgroup.profiles.ProfileKey
import java.security.SecureRandom

/**
 * Profilschlüssel eines Kontos wie bei Signal (seit M8a): 32 Zufallsbytes, die nur die Kontakte bekommen (in der
 * [Inhalt.Vorstellung] und im [Kontaktcode]). Daraus leitet libsignal den Zugangsschlüssel für Sealed
 * Sender ab (`ProfileKey.deriveAccessKey`, 16 Bytes), den das Konto beim Server ablegt. Wer ihn zeigen kann, darf
 * ohne Anmeldung versiegelt an dieses Konto schicken. Keine eigene Krypto, nur libsignal.
 */
internal object Profilschluessel {
    private val zufall = SecureRandom()

    fun neu(): ByteArray = ByteArray(Inhalt.PROFIL).also { zufall.nextBytes(it) }

    /** Der Zugangsschlüssel zu [profil], oder `null`, wenn libsignal die Bytes nicht als Profilschlüssel annimmt. */
    fun zugangsschluessel(profil: ByteArray): ByteArray? =
        runCatching { ProfileKey(profil).deriveAccessKey() }.getOrNull()?.takeIf { it.size == ZUGANG }

    const val ZUGANG = 16
}
