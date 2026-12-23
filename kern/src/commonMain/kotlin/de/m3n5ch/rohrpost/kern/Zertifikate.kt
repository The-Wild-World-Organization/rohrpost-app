package de.m3n5ch.rohrpost.kern

import org.signal.libsignal.metadata.certificate.CertificateValidator
import org.signal.libsignal.metadata.certificate.SenderCertificate
import org.signal.libsignal.metadata.certificate.ServerCertificate
import org.signal.libsignal.protocol.IdentityKey
import org.signal.libsignal.protocol.ecc.ECKeyPair
import org.signal.libsignal.protocol.ecc.ECPrivateKey
import org.signal.libsignal.protocol.ecc.ECPublicKey
import java.util.Base64
import java.util.Optional

// Sealed Sender (M5d): Zertifikate aus libsignal (`org.signal.libsignal.metadata.certificate`), hier wird nur
// zusammengesteckt. Wie bei Signal stellt der Server jedem Gerät ein kurzlebiges Absenderzertifikat aus (Konto,
// Gerät, Identitätsschlüssel), unterschrieben mit seinem Serverschlüssel, dessen Zertifikat wiederum die Wurzel
// unterschreibt. Der Absender steckt es verschlüsselt in die Nachricht, nur der Empfänger sieht es und prüft es
// gegen die Wurzel. Der Server sieht dann nicht mehr, wer wem schreibt.

/** Ein Absenderzertifikat, wie der Server es diesem Gerät ausgestellt hat. */
class Absenderzertifikat private constructor(internal val zertifikat: SenderCertificate) {
    val bytes: ByteArray get() = zertifikat.serialized
    val konto: String get() = zertifikat.senderUuid
    val geraet: Int get() = zertifikat.senderDeviceId
    val gueltigBis: Long get() = zertifikat.expiration

    override fun toString(): String = "Absenderzertifikat"

    companion object {
        fun lesen(bytes: ByteArray): Absenderzertifikat = try {
            Absenderzertifikat(SenderCertificate(bytes))
        } catch (_: Exception) {
            throw Protokollfehler(Fehlerart.UNGUELTIG)
        }
    }
}

/**
 * Die Prüfung aus libsignal, merkt sich dazu den Absender aus dem zuletzt bestandenen Zertifikat: Scheitert danach
 * erst das Innere mit einer nicht angekündigten Ausnahme (beschädigte Sitzung), nennt libsignal ihn nicht mehr.
 */
internal class Zertifikatspruefer(wurzeln: List<ECPublicKey>) : CertificateValidator(wurzeln) {
    var bestanden: Geraeteadresse? = null
        private set

    override fun validate(certificate: SenderCertificate, validationTime: Long) {
        bestanden = null
        super.validate(certificate, validationTime)
        bestanden = runCatching { Geraeteadresse(certificate.senderUuid, certificate.senderDeviceId) }.getOrNull()
    }
}

/** Öffentlicher Schlüssel der Wurzel, gegen die Empfänger Absenderzertifikate prüfen. */
internal fun pruefer(wurzeln: List<ByteArray>): Zertifikatspruefer = try {
    Zertifikatspruefer(wurzeln.map { ECPublicKey(it) })
} catch (_: Exception) {
    throw Protokollfehler(Fehlerart.UNGUELTIG)
}

/**
 * Stellt auf dem Server Absenderzertifikate aus. Hält das Zertifikat des Servers (von der Wurzel unterschrieben)
 * und den privaten Serverschlüssel, nie den privaten Schlüssel der Wurzel: Den verwirft [erzeugen] sofort.
 *
 * Gespeichert wird sie als Textdatei (eigenes Format Version 1, `server zertifikat <datei>`), die der Server
 * wie jedes Geheimnis nur über ihren Pfad bekommt (`ROHRPOST_ZERTIFIKAT_DATEI`):
 *
 * ```
 * rohrpost-zertifikat 1
 * wurzel <öffentlicher Schlüssel der Wurzel, Base64>
 * server <Zertifikat des Servers, Base64>
 * schluessel <privater Serverschlüssel, Base64>
 * ```
 *
 * Genau diese vier Zeilen in dieser Reihenfolge, je mit `\n`, ohne Leerzeilen. Beim Lesen muss die Wurzel das
 * Serverzertifikat unterschrieben haben und der private Schlüssel zum Serverzertifikat passen.
 */
class Zertifikatsstelle private constructor(
    val wurzel: ByteArray,
    private val server: ServerCertificate,
    private val schluessel: ECPrivateKey,
) {
    /** Stellt das Zertifikat für ein Gerät aus. [identitaet] ist der Identitätsschlüssel des Kontos. */
    fun ausstellen(absender: Geraeteadresse, identitaet: ByteArray, gueltigBis: Long): ByteArray = try {
        server.issue(schluessel, absender.konto, Optional.empty(), absender.geraet, IdentityKey(identitaet).publicKey, gueltigBis).serialized
    } catch (_: Exception) {
        throw Protokollfehler(Fehlerart.UNGUELTIG)
    }

    fun zuText(): String = buildString {
        append(KOPF).append('\n')
        append("wurzel ").append(b64.encodeToString(wurzel)).append('\n')
        append("server ").append(b64.encodeToString(server.serialized)).append('\n')
        append("schluessel ").append(b64.encodeToString(schluessel.serialize())).append('\n')
    }

    override fun toString(): String = "Zertifikatsstelle"

    companion object {
        private const val KOPF = "rohrpost-zertifikat 1"
        private const val SCHLUESSELNUMMER = 1
        private val b64 = Base64.getEncoder()

        /** Neue Wurzel und neuer Serverschlüssel. Der private Schlüssel der Wurzel wird nicht behalten. */
        fun erzeugen(): Zertifikatsstelle {
            val wurzel = ECKeyPair.generate()
            val server = ECKeyPair.generate()
            val zertifikat = ServerCertificate(wurzel.privateKey, SCHLUESSELNUMMER, server.publicKey)
            return Zertifikatsstelle(wurzel.publicKey.serialize(), zertifikat, server.privateKey)
        }

        fun lesen(text: String): Zertifikatsstelle {
            val zeilen = text.split('\n')
            if (zeilen.size != 5 || zeilen[0] != KOPF || zeilen[4].isNotEmpty()) throw Protokollfehler(Fehlerart.UNGUELTIG)
            fun wert(zeile: String, name: String): ByteArray {
                if (!zeile.startsWith("$name ")) throw Protokollfehler(Fehlerart.UNGUELTIG)
                return try {
                    Base64.getDecoder().decode(zeile.substring(name.length + 1))
                } catch (_: IllegalArgumentException) {
                    throw Protokollfehler(Fehlerart.UNGUELTIG)
                }
            }
            val wurzel = wert(zeilen[1], "wurzel")
            val serverBytes = wert(zeilen[2], "server")
            val privat = wert(zeilen[3], "schluessel")
            return try {
                val server = ServerCertificate(serverBytes)
                CertificateValidator(ECPublicKey(wurzel)).validate(server)
                val schluessel = ECPrivateKey(privat)
                val probe = "rohrpost-zertifikat".encodeToByteArray()
                if (!server.key.verifySignature(probe, schluessel.calculateSignature(probe))) throw Protokollfehler(Fehlerart.UNGUELTIG)
                Zertifikatsstelle(wurzel, server, schluessel)
            } catch (fehler: Protokollfehler) {
                throw fehler
            } catch (_: Exception) {
                throw Protokollfehler(Fehlerart.UNGUELTIG)
            } finally {
                privat.fill(0)
            }
        }
    }
}
