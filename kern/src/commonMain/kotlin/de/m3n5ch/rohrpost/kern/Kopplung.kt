package de.m3n5ch.rohrpost.kern

import org.signal.libsignal.protocol.IdentityKeyPair
import org.signal.libsignal.provisioning.Provisioning
import org.signal.libsignal.provisioning.ProvisioningPublicKey
import org.signal.libsignal.provisioning.RecvProvisionCiphertextState
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Ein neues Gerät koppeln (wie bei Signal): Das neue Gerät zeigt einen QR-Code, ein vorhandenes Gerät des
 * Kontos scannt ihn und schickt den Identitätsschlüssel verschlüsselt über den Server zurück. Ver- und
 * entschlüsselt wird mit dem Provisioning von libsignal (`RecvProvisionCiphertextState`,
 * `Provisioning.encryptProvisionMessage`), hier wird nur zusammengesteckt.
 *
 * Der QR-Code enthält den öffentlichen Schlüssel für diese eine Kopplung und 16 Zufallsbytes. Die Bytes
 * kommen in der verschlüsselten Antwort zurück. So nimmt das neue Gerät nur eine Antwort an, die jemand
 * geschickt hat, der den QR-Code gesehen hat, auch wenn der Server den Schlüssel kennen sollte.
 *
 * Die Anfrage lebt nur im Arbeitsspeicher und gilt für genau eine Kopplung.
 */
class Kopplungsanfrage private constructor(
    private val zustand: RecvProvisionCiphertextState,
    private val geheimnis: ByteArray,
) {
    /** Inhalt des QR-Codes. */
    fun qrInhalt(): ByteArray = Schreiber().byte(VERSION).folge(zustand.publicKey.serialize()).roh(geheimnis).fertig()

    /** Öffnet die Antwort des vorhandenen Geräts. Jede Abweichung bricht mit [Fehlerart.UNGUELTIG] ab. */
    fun annehmen(antwort: ByteArray): Kopplungsdaten {
        val klartext = try {
            zustand.decryptEnvelope(antwort)
        } catch (_: Exception) {
            throw Protokollfehler(Fehlerart.UNGUELTIG)
        }
        try {
            val leser = Leser(klartext)
            if (leser.byte() != VERSION) throw Protokollfehler(Fehlerart.UNGUELTIG)
            if (!MessageDigest.isEqual(leser.roh(GEHEIMNIS), geheimnis)) throw Protokollfehler(Fehlerart.UNGUELTIG)
            val konto = leser.text(36)
            val identitaet = leser.folge(128)
            leser.ende()
            if (!Geraeteadresse.istKonto(konto)) throw Protokollfehler(Fehlerart.UNGUELTIG)
            val paar = try {
                IdentityKeyPair(identitaet)
            } catch (_: Exception) {
                throw Protokollfehler(Fehlerart.UNGUELTIG)
            } finally {
                identitaet.fill(0)
            }
            return Kopplungsdaten(konto, paar)
        } finally {
            klartext.fill(0)
        }
    }

    override fun toString(): String = "Kopplungsanfrage"

    companion object {
        internal const val VERSION = 1
        internal const val GEHEIMNIS = 16
        private val zufall = SecureRandom()

        fun neu(): Kopplungsanfrage =
            Kopplungsanfrage(RecvProvisionCiphertextState.generate(), ByteArray(GEHEIMNIS).also { zufall.nextBytes(it) })

        /** Verschlüsselt den Identitätsschlüssel für das Gerät hinter [qrInhalt]. Nur [Geraet] ruft das. */
        internal fun antworten(qrInhalt: ByteArray, konto: String, identitaet: IdentityKeyPair): ByteArray {
            val leser = Leser(qrInhalt)
            if (leser.byte() != VERSION) throw Protokollfehler(Fehlerart.UNGUELTIG)
            val schluessel = leser.folge(64)
            val geheimnis = leser.roh(GEHEIMNIS)
            leser.ende()
            val ziel = try {
                ProvisioningPublicKey(schluessel)
            } catch (_: Exception) {
                throw Protokollfehler(Fehlerart.UNGUELTIG)
            }
            val paar = identitaet.serialize()
            val klartext = Schreiber().byte(VERSION).roh(geheimnis).text(konto).folge(paar).fertig()
            try {
                return Provisioning.encryptProvisionMessage(ziel, klartext)
            } catch (_: Exception) {
                throw Protokollfehler(Fehlerart.UNGUELTIG)
            } finally {
                paar.fill(0)
                klartext.fill(0)
            }
        }
    }
}

/** Was das neue Gerät aus der Kopplung bekommt. Enthält den privaten Identitätsschlüssel, nur für [Geraet.gekoppelt]. */
class Kopplungsdaten internal constructor(val konto: String, internal val identitaet: IdentityKeyPair) {
    override fun toString(): String = "Kopplungsdaten"
}

/**
 * Inhalt des QR-Codes, den ein neues Gerät zeigt: Version (1), Kennung der Kopplung beim Server (32 Bytes) und
 * danach [Kopplungsanfrage.qrInhalt]. Das vorhandene Gerät braucht die Kennung für `PUT /v1/kopplungen/<kennung>`.
 * Der Server steht nicht darin, das vorhandene Gerät spricht mit seinem eigenen.
 *
 * Als Text (so liegt er im QR-Code) `rohrpost-pc:` und Base64url ohne Auffüllung. Ein eigenes Präfix, damit die
 * App ihn nie mit einer Einladung (`rohrpost:`) oder einem Kontaktcode verwechselt.
 */
internal object Kopplungscode {
    private const val VERSION = 1
    internal const val KENNUNG = 32

    private const val PRAEFIX = "rohrpost-pc:"

    fun zuText(code: ByteArray): String = PRAEFIX + java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(code)

    fun istText(text: String): Boolean = text.trim().startsWith(PRAEFIX)

    /** Bytes aus dem Text eines QR-Codes. Anderes: [Fehlerart.UNGUELTIG]. */
    fun ausText(text: String): ByteArray {
        val rein = text.trim()
        if (!rein.startsWith(PRAEFIX)) throw Protokollfehler(Fehlerart.UNGUELTIG)
        return try {
            java.util.Base64.getUrlDecoder().decode(rein.removePrefix(PRAEFIX))
        } catch (_: IllegalArgumentException) {
            throw Protokollfehler(Fehlerart.UNGUELTIG)
        }
    }

    fun bauen(kennung: ByteArray, qrInhalt: ByteArray): ByteArray {
        require(kennung.size == KENNUNG) { "Kennung muss 32 Bytes haben" }
        return Schreiber().byte(VERSION).roh(kennung).roh(qrInhalt).fertig()
    }

    /** Zerlegt einen gescannten Code in Kennung und [Kopplungsanfrage.qrInhalt]. Anderes: [Fehlerart.UNGUELTIG]. */
    fun lesen(code: ByteArray): Pair<ByteArray, ByteArray> {
        if (code.size <= 1 + KENNUNG || code[0].toInt() != VERSION) throw Protokollfehler(Fehlerart.UNGUELTIG)
        return code.copyOfRange(1, 1 + KENNUNG) to code.copyOfRange(1 + KENNUNG, code.size)
    }
}

/**
 * Eine laufende Kopplung auf dem neuen Gerät ([Brieftraeger.koppeln]): zeigt [code] als QR-Code und wartet
 * auf das vorhandene Gerät. Lebt nur im Arbeitsspeicher, nach [gueltigBis] (Millisekunden, Serveruhr) gilt sie nicht mehr.
 */
class Koppelsitzung internal constructor(
    /** Inhalt des QR-Codes (Binärdaten, als Bytes in den QR-Code legen). */
    val code: ByteArray,
    val gueltigBis: Long,
    private val abholen: (warten: Boolean) -> Brieftraeger?,
) {
    /** [code] als Text für den QR-Code (`rohrpost-pc:…`). */
    val text: String get() = Kopplungscode.zuText(code)

    /** Fragt nach der Antwort, wartet bis 25 Sekunden. `null`: noch nicht gescannt, später wieder fragen. */
    fun warten(): Brieftraeger? = abholen(true)

    override fun toString(): String = "Koppelsitzung"
}
