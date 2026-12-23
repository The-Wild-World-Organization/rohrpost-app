package de.m3n5ch.rohrpost.kern

import org.signal.libsignal.protocol.IdentityKeyPair
import org.signal.libsignal.protocol.SessionBuilder
import org.signal.libsignal.protocol.SessionCipher
import org.signal.libsignal.protocol.SignalProtocolAddress
import org.signal.libsignal.protocol.ecc.ECKeyPair
import org.signal.libsignal.protocol.kem.KEMKeyPair
import org.signal.libsignal.protocol.kem.KEMKeyType
import org.signal.libsignal.protocol.message.CiphertextMessage
import org.signal.libsignal.protocol.message.PreKeySignalMessage
import org.signal.libsignal.protocol.message.SignalMessage
import org.signal.libsignal.protocol.state.KyberPreKeyRecord
import org.signal.libsignal.protocol.state.PreKeyBundle
import org.signal.libsignal.protocol.state.PreKeyRecord
import org.signal.libsignal.protocol.state.SignedPreKeyRecord
import org.signal.libsignal.protocol.state.impl.InMemorySignalProtocolStore
import org.signal.libsignal.protocol.util.KeyHelper

/**
 * Prüft, ob libsignal auf diesem Gerät läuft: Zwei erfundene Geräte bauen im Speicher eine Sitzung
 * (PQXDH mit Kyber-Prekey) und tauschen je eine Nachricht. Alles kommt aus libsignal, hier wird nur
 * zusammengesteckt (AGENTS.md, Regel 1). Es bleibt nichts gespeichert, nichts geht ins Netz.
 *
 * Das ist kein Teil des Protokolls von Rohrpost, sondern nur der Nachweis für das Grundgerüst (M1).
 */
object Selbsttest {
    private val PROBE = "Rohrpost-Probe".encodeToByteArray()
    private val ANTWORT = "Antwort".encodeToByteArray()

    /** `true`, wenn der Austausch klappt. Fehler werden nicht weitergereicht, die Anzeige braucht nur ja oder nein. */
    fun laeuft(): Boolean = runCatching { pruefen() }.isSuccess

    /** Wie [laeuft], wirft aber bei einem Fehler, damit Tests die Ursache zeigen. */
    internal fun pruefen() {
        val anna = Geraet("anna", 1)
        val bernd = Geraet("bernd", 1)

        // Bernd veröffentlicht seine Prekeys, Anna baut daraus die Sitzung.
        SessionBuilder(anna.speicher, bernd.adresse, anna.adresse).process(bernd.prekeyBuendel())
        val hin = SessionCipher(anna.speicher, anna.adresse, bernd.adresse).encrypt(PROBE)
        check(hin.type == CiphertextMessage.PREKEY_TYPE) { "Erste Nachricht ist keine Prekey-Nachricht" }

        val ankunft = SessionCipher(bernd.speicher, bernd.adresse, anna.adresse)
            .decrypt(PreKeySignalMessage(hin.serialize()))
        check(ankunft.contentEquals(PROBE)) { "Nachricht kam verändert an" }

        val zurueck = SessionCipher(bernd.speicher, bernd.adresse, anna.adresse).encrypt(ANTWORT)
        check(zurueck.type == CiphertextMessage.WHISPER_TYPE) { "Antwort ist keine normale Nachricht" }
        val antwort = SessionCipher(anna.speicher, anna.adresse, bernd.adresse)
            .decrypt(SignalMessage(zurueck.serialize()))
        check(antwort.contentEquals(ANTWORT)) { "Antwort kam verändert an" }
    }

    private class Geraet(name: String, geraetenummer: Int) {
        val adresse = SignalProtocolAddress(name, geraetenummer)
        private val identitaet = IdentityKeyPair.generate()
        private val registrierung = KeyHelper.generateRegistrationId(false)
        val speicher = InMemorySignalProtocolStore(identitaet, registrierung)

        fun prekeyBuendel(): PreKeyBundle {
            val zeit = System.currentTimeMillis()
            val prekey = PreKeyRecord(1, ECKeyPair.generate())
            val signiert = ECKeyPair.generate()
            val signiertRecord = SignedPreKeyRecord(
                2, zeit, signiert, identitaet.privateKey.calculateSignature(signiert.publicKey.serialize()),
            )
            val kyber = KEMKeyPair.generate(KEMKeyType.KYBER_1024)
            val kyberRecord = KyberPreKeyRecord(
                3, zeit, kyber, identitaet.privateKey.calculateSignature(kyber.publicKey.serialize()),
            )
            speicher.storePreKey(prekey.id, prekey)
            speicher.storeSignedPreKey(signiertRecord.id, signiertRecord)
            speicher.storeKyberPreKey(kyberRecord.id, kyberRecord)
            return PreKeyBundle(
                registrierung, adresse.deviceId,
                prekey.id, prekey.keyPair.publicKey,
                signiertRecord.id, signiert.publicKey, signiertRecord.signature,
                identitaet.publicKey,
                kyberRecord.id, kyber.publicKey, kyberRecord.signature,
            )
        }
    }
}
