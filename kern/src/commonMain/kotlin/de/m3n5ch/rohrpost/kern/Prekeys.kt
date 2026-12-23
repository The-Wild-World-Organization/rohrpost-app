package de.m3n5ch.rohrpost.kern

import org.signal.libsignal.protocol.IdentityKey
import org.signal.libsignal.protocol.ecc.ECPublicKey
import org.signal.libsignal.protocol.kem.KEMPublicKey
import org.signal.libsignal.protocol.state.PreKeyBundle

/**
 * Öffentlicher Teil eines Prekeys, so wie er zum Server geht: Kennung, öffentlicher Schlüssel in der Form von
 * libsignal und bei signierten Prekeys die Signatur mit dem Identitätsschlüssel. Nichts davon ist geheim.
 */
class OeffentlicherPrekey(val kennung: Int, schluessel: ByteArray, signatur: ByteArray?) {
    private val schluesselBytes = schluessel.copyOf()
    private val signaturBytes = signatur?.copyOf()

    val schluessel: ByteArray get() = schluesselBytes.copyOf()
    val signatur: ByteArray? get() = signaturBytes?.copyOf()

    init {
        require(kennung in 1..Schluesselspeicher.MAX_KENNUNG) { "Kennung außerhalb des Bereichs" }
    }

    internal fun schreiben(schreiber: Schreiber) {
        schreiber.zahl(kennung).folge(schluesselBytes)
        if (signaturBytes == null) schreiber.byte(0) else schreiber.byte(1).folge(signaturBytes)
    }

    override fun equals(other: Any?): Boolean = other is OeffentlicherPrekey && other.kennung == kennung &&
        other.schluesselBytes.contentEquals(schluesselBytes) &&
        other.signaturBytes.contentEquals(signaturBytes)

    override fun hashCode(): Int = kennung

    override fun toString(): String = "OeffentlicherPrekey($kennung)"

    internal companion object {
        // Kyber-1024 hat 1569 Bytes, EC 33, Signaturen 64. Mehr nimmt der Kern nicht an.
        private const val MAX_SCHLUESSEL = 2048
        private const val MAX_SIGNATUR = 64

        fun lesen(leser: Leser): OeffentlicherPrekey {
            val kennung = leser.zahl()
            val schluessel = leser.folge(MAX_SCHLUESSEL)
            val signatur = when (leser.byte()) {
                0 -> null
                1 -> leser.folge(MAX_SIGNATUR)
                else -> throw Protokollfehler(Fehlerart.UNGUELTIG)
            }
            if (kennung !in 1..Schluesselspeicher.MAX_KENNUNG) throw Protokollfehler(Fehlerart.UNGUELTIG)
            return OeffentlicherPrekey(kennung, schluessel, signatur)
        }
    }
}

/**
 * Was ein Gerät zum Server hochlädt: beim Einrichten alles, später nur, was neu ist (nachgefüllte einmalige
 * Prekeys, erneuerter signierter Prekey und Kyber-Prekey für den letzten Ausweg).
 */
class Prekeypaket internal constructor(
    val identitaet: ByteArray,
    val registrierung: Int,
    val signiert: OeffentlicherPrekey?,
    val kyberLetzterAusweg: OeffentlicherPrekey?,
    val einmal: List<OeffentlicherPrekey>,
    val einmalKyber: List<OeffentlicherPrekey>,
) {
    fun zuBytes(): ByteArray {
        val schreiber = Schreiber().byte(VERSION).folge(identitaet).zahl(registrierung)
        for (wahl in listOf(signiert, kyberLetzterAusweg)) {
            if (wahl == null) schreiber.byte(0) else wahl.schreiben(schreiber.byte(1))
        }
        for (liste in listOf(einmal, einmalKyber)) {
            schreiber.zahl(liste.size)
            liste.forEach { it.schreiben(schreiber) }
        }
        return schreiber.fertig()
    }

    /**
     * Prüft die Signaturen mit dem Identitätsschlüssel im Paket (für den Server ab M3, der so keine kaputten
     * Bündel ausliefert). Die Gegenstelle prüft beim Aufbau der Sitzung ohnehin selbst, das macht libsignal.
     */
    fun signaturenStimmen(): Boolean = runCatching {
        val identitaet = IdentityKey(identitaet).publicKey
        val signierte = listOfNotNull(signiert, kyberLetzterAusweg) + einmalKyber
        signierte.all { p -> p.signatur?.let { identitaet.verifySignature(p.schluessel, it) } ?: false } &&
            einmal.all { it.signatur == null }
    }.getOrDefault(false)

    override fun toString(): String = "Prekeypaket(einmal=${einmal.size}, kyber=${einmalKyber.size})"

    companion object {
        private const val VERSION = 1
        private const val MAX_ANZAHL = 1000

        fun lesen(bytes: ByteArray): Prekeypaket {
            val leser = Leser(bytes)
            if (leser.byte() != VERSION) throw Protokollfehler(Fehlerart.UNGUELTIG)
            val identitaet = leser.folge(64)
            val registrierung = leser.zahl()
            val wahl = { if (leser.byte() == 1) OeffentlicherPrekey.lesen(leser) else null }
            val signiert = wahl()
            val kyber = wahl()
            val liste = {
                val anzahl = leser.zahl()
                if (anzahl !in 0..MAX_ANZAHL) throw Protokollfehler(Fehlerart.UNGUELTIG)
                List(anzahl) { OeffentlicherPrekey.lesen(leser) }
            }
            val einmal = liste()
            val einmalKyber = liste()
            leser.ende()
            return Prekeypaket(identitaet, registrierung, signiert, kyber, einmal, einmalKyber)
        }
    }
}

/**
 * Was der Server für ein Gerät ausliefert, damit ein anderes Gerät eine Sitzung beginnen kann: Identität,
 * signierter Prekey, Kyber-Prekey (einmalig oder letzter Ausweg) und, solange vorhanden, ein einmaliger
 * Prekey. Der Server setzt es aus dem zusammen, was das Gerät hochgeladen hat.
 */
class Schluesselbuendel(
    val registrierung: Int,
    val geraet: Int,
    identitaet: ByteArray,
    val signiert: OeffentlicherPrekey,
    val kyber: OeffentlicherPrekey,
    val einmal: OeffentlicherPrekey?,
) {
    private val identitaetBytes = identitaet.copyOf()
    val identitaet: ByteArray get() = identitaetBytes.copyOf()

    fun zuBytes(): ByteArray {
        val schreiber = Schreiber().byte(VERSION).zahl(registrierung).zahl(geraet).folge(identitaetBytes)
        signiert.schreiben(schreiber)
        kyber.schreiben(schreiber)
        if (einmal == null) schreiber.byte(0) else einmal.schreiben(schreiber.byte(1))
        return schreiber.fertig()
    }

    /** Für libsignal. Wirft [Protokollfehler], wenn Schlüssel oder Signaturen fehlen oder kaputt sind. */
    internal fun fuerLibsignal(): PreKeyBundle = try {
        PreKeyBundle(
            registrierung, geraet,
            einmal?.kennung ?: PreKeyBundle.NULL_PRE_KEY_ID, einmal?.let { ECPublicKey(it.schluessel) },
            signiert.kennung, ECPublicKey(signiert.schluessel), signiert.signatur ?: throw Protokollfehler(Fehlerart.UNGUELTIG),
            IdentityKey(identitaetBytes),
            kyber.kennung, KEMPublicKey(kyber.schluessel), kyber.signatur ?: throw Protokollfehler(Fehlerart.UNGUELTIG),
        )
    } catch (fehler: Protokollfehler) {
        throw fehler
    } catch (_: Exception) {
        throw Protokollfehler(Fehlerart.UNGUELTIG)
    }

    override fun toString(): String = "Schluesselbuendel(geraet=$geraet)"

    companion object {
        private const val VERSION = 1

        fun lesen(bytes: ByteArray): Schluesselbuendel {
            val leser = Leser(bytes)
            if (leser.byte() != VERSION) throw Protokollfehler(Fehlerart.UNGUELTIG)
            val registrierung = leser.zahl()
            val geraet = leser.zahl()
            val identitaet = leser.folge(64)
            val signiert = OeffentlicherPrekey.lesen(leser)
            val kyber = OeffentlicherPrekey.lesen(leser)
            val einmal = when (leser.byte()) {
                0 -> null
                1 -> OeffentlicherPrekey.lesen(leser)
                else -> throw Protokollfehler(Fehlerart.UNGUELTIG)
            }
            leser.ende()
            if (geraet !in 1..127) throw Protokollfehler(Fehlerart.UNGUELTIG)
            return Schluesselbuendel(registrierung, geraet, identitaet, signiert, kyber, einmal)
        }
    }
}
