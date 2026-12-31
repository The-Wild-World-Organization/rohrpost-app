package de.m3n5ch.rohrpost.kern

import org.signal.libsignal.metadata.InvalidMetadataMessageException
import org.signal.libsignal.metadata.ProtocolDuplicateMessageException
import org.signal.libsignal.metadata.ProtocolException
import org.signal.libsignal.metadata.ProtocolInvalidKeyIdException
import org.signal.libsignal.metadata.ProtocolNoSessionException
import org.signal.libsignal.metadata.ProtocolUntrustedIdentityException
import org.signal.libsignal.metadata.SealedSessionCipher
import org.signal.libsignal.metadata.protocol.UnidentifiedSenderMessageContent
import org.signal.libsignal.protocol.DuplicateMessageException
import org.signal.libsignal.protocol.IdentityKey
import org.signal.libsignal.protocol.IdentityKeyPair
import org.signal.libsignal.protocol.InvalidKeyException
import org.signal.libsignal.protocol.InvalidKeyIdException
import org.signal.libsignal.protocol.NoSessionException
import org.signal.libsignal.protocol.SessionBuilder
import org.signal.libsignal.protocol.SessionCipher
import org.signal.libsignal.protocol.SignalProtocolAddress
import org.signal.libsignal.protocol.UntrustedIdentityException
import org.signal.libsignal.protocol.ecc.ECKeyPair
import org.signal.libsignal.protocol.fingerprint.NumericFingerprintGenerator
import org.signal.libsignal.protocol.groups.GroupCipher
import org.signal.libsignal.protocol.groups.GroupSessionBuilder
import org.signal.libsignal.protocol.state.IdentityKeyStore
import org.signal.libsignal.protocol.message.SenderKeyDistributionMessage
import org.signal.libsignal.protocol.kem.KEMKeyPair
import org.signal.libsignal.protocol.kem.KEMKeyType
import org.signal.libsignal.protocol.message.CiphertextMessage
import org.signal.libsignal.protocol.message.PreKeySignalMessage
import org.signal.libsignal.protocol.message.SignalMessage
import org.signal.libsignal.protocol.state.KyberPreKeyRecord
import org.signal.libsignal.protocol.state.PreKeyRecord
import org.signal.libsignal.protocol.state.SignedPreKeyRecord
import org.signal.libsignal.protocol.util.KeyHelper
import java.nio.ByteBuffer
import java.security.SecureRandom
import java.time.Instant
import java.util.Optional
import java.util.UUID

/** Art einer verschlüsselten Nachricht. Die Zahlen gehen über das Netz und ändern sich nie. */
enum class Umschlagart(val zahl: Int) {
    /** Erste Nachricht einer Sitzung, trägt die Angaben für den Schlüsselaustausch (PQXDH). */
    ERSTNACHRICHT(1),

    /** Jede weitere Nachricht (Double Ratchet). */
    FOLGENACHRICHT(2),

    /**
     * Versiegelt (Sealed Sender, seit M5d): Erst- oder Folgenachricht samt Absenderzertifikat, für den Empfänger
     * verschlüsselt. Den Absender erfährt nur der Empfänger beim Entschlüsseln, der Server nicht.
     */
    VERSIEGELT(3),
    ;

    companion object {
        fun von(zahl: Int): Umschlagart = entries.firstOrNull { it.zahl == zahl } ?: throw Protokollfehler(Fehlerart.UNGUELTIG)
    }
}

/**
 * Eine verschlüsselte Nachricht für genau ein Gerät. [zielRegistrierung] ist die Registrierungsnummer des
 * Geräts, für das die Sitzung gilt: Passt sie beim Server nicht mehr (Gerät neu eingerichtet), meldet er das,
 * und der Absender verwirft die Sitzung ([Geraet.sitzungVerwerfen]).
 */
class Umschlag(val ziel: Geraeteadresse, val zielRegistrierung: Int, val art: Umschlagart, val daten: ByteArray) {
    override fun toString(): String = "Umschlag($art, ${daten.size} Bytes)"
}

/**
 * Eine angekommene Nachricht. Den Absender nennt der Server aus der angemeldeten Verbindung des Absenders, bei
 * [Umschlagart.VERSIEGELT] kennt er ihn nicht ([absender] ist dann `null`, er steht verschlüsselt darin).
 */
class Eingang(val absender: Geraeteadresse?, val art: Umschlagart, val daten: ByteArray) {
    override fun toString(): String = "Eingang($art, ${daten.size} Bytes)"
}

/** Ein entschlüsselter Inhalt und sein Absender (bei versiegelten Nachrichten aus dem geprüften Zertifikat). */
class Empfangen(val absender: Geraeteadresse, val inhalt: Inhalt) {
    override fun toString(): String = "Empfangen"
}

/** Sicherheitsnummer zweier Konten: 60 Ziffern zum Vorlesen und Bytes für den QR-Code (beides von libsignal). */
class Sicherheitsnummer internal constructor(val ziffern: String, val qr: ByteArray) {
    /** In Zwölf Gruppen zu fünf Ziffern, wie Signal sie zeigt. */
    val anzeige: String get() = ziffern.chunked(5).joinToString(" ")

    override fun toString(): String = "Sicherheitsnummer"
}

/**
 * Ein Gerät von Rohrpost mit allem, was es für das Signal-Protokoll braucht. Einzige öffentliche Schicht über
 * libsignal (AGENTS.md): Oberfläche und Server sehen nur diese Klasse und die Typen dieses Pakets.
 *
 * - Sitzungen je Gerät: Eine Nachricht wird für jedes Gerät einzeln verschlüsselt ([verschluesseln]),
 *   auch für die anderen Geräte des eigenen Kontos.
 * - Prekeys: [einrichten] erzeugt den ersten Vorrat, [prekeysPflegen] füllt nach und wechselt den signierten
 *   Prekey und den Kyber-Prekey für den letzten Ausweg regelmäßig.
 * - Vertrauen: Erster Kontakt gilt ungeprüft (wie bei Signal). Nach einem Vergleich der [sicherheitsnummer]
 *   per QR-Code ist ein Kontakt geprüft, dann sperrt ein neuer Identitätsschlüssel das Senden.
 *
 * Alle Aufrufe laufen nacheinander (eine Sperre je Gerät), weil jeder Schritt der Ratsche den Zustand ändert.
 */
class Geraet private constructor(private val ablage: Ablage) {
    private val sperre = Any()

    /** Außerhalb eines [vorgang] liest er direkt aus der Ablage, darin durch die Änderungen des Vorgangs. */
    private var speicher = Schluesselspeicher(ablage)

    /**
     * Ein Schritt unter der Sperre des Geräts: Alles, was er ändert, kommt erst am Ende auf einmal in die
     * Ablage ([Ablage.uebernehmen]). Wirft er, bleibt die Ablage unverändert, außer bei [behaltenBei]: Dann
     * gilt, was bis dahin geschah (etwa ein vorgemerkter Schlüsselwechsel). `crossinline`, damit kein `return`
     * am Übernehmen vorbeiführt.
     */
    private inline fun <T> vorgang(behaltenBei: Set<Fehlerart> = emptySet(), crossinline block: (Vorgang) -> T): T = synchronized(sperre) {
        val vorgang = Vorgang(ablage)
        speicher = Schluesselspeicher(vorgang)
        try {
            val ergebnis = block(vorgang)
            vorgang.fertig()
            ergebnis
        } catch (fehler: Protokollfehler) {
            if (fehler.art in behaltenBei) vorgang.fertig()
            throw fehler
        } finally {
            speicher = Schluesselspeicher(ablage)
        }
    }

    val adresse: Geraeteadresse = speicher.adresse() ?: throw Protokollfehler(Fehlerart.NICHT_EINGERICHTET)

    val registrierung: Int get() = vorgang { speicher.localRegistrationId }

    private val eigene = SignalProtocolAddress(adresse.konto, adresse.geraet)

    private fun libsignal(adresse: Geraeteadresse) = SignalProtocolAddress(adresse.konto, adresse.geraet)

    // --- Prekeys --------------------------------------------------------------------------------------------

    /** Einmalige Prekeys, die noch nicht verbraucht sind (EC und Kyber). */
    fun vorrat(): Pair<Int, Int> = vorgang { speicher.einmalPrekeys() to speicher.einmalKyber() }

    /**
     * Füllt einmalige Prekeys auf [VORRAT] auf, sobald weniger als [NACHFUELLEN_AB] übrig sind, und erneuert
     * signierten Prekey und Kyber-Prekey für den letzten Ausweg, wenn sie älter als [WECHSEL_NACH_MS] sind.
     * Alte werden erst gelöscht, wenn ihr Nachfolger älter als 30 Tage ist, damit verspätete Nachrichten noch
     * ankommen (wie bei Signal). Liefert, was hochgeladen werden muss, oder `null`, wenn nichts neu ist.
     */
    fun prekeysPflegen(jetzt: Long = System.currentTimeMillis()): Prekeypaket? = prekeysPflegen(jetzt) { _, _ -> }

    /** Wie [prekeysPflegen], [nachher] merkt sich das Paket im selben Vorgang (bis es hochgeladen ist). */
    internal fun prekeysPflegen(jetzt: Long, nachher: (Prekeypaket, Ablage) -> Unit): Prekeypaket? = vorgang { vorgang ->
        val identitaet = speicher.identityKeyPair
        val signiertNeu = speicher.loadSignedPreKeys().maxByOrNull { it.timestamp }
            .let { if (it == null || jetzt - it.timestamp > WECHSEL_NACH_MS) neuerSignierter(identitaet, jetzt) else null }
        val kyberNeu = speicher.kyberLetzte().maxByOrNull { it.timestamp }
            .let { if (it == null || jetzt - it.timestamp > WECHSEL_NACH_MS) neuerKyber(identitaet, jetzt, letzterAusweg = true) else null }
        aufraeumen(jetzt)
        val einmal = if (speicher.einmalPrekeys() < NACHFUELLEN_AB) {
            List(VORRAT - speicher.einmalPrekeys()) { neuerEinmaliger() }
        } else {
            emptyList()
        }
        val einmalKyber = if (speicher.einmalKyber() < NACHFUELLEN_AB) {
            List(VORRAT - speicher.einmalKyber()) { neuerKyber(identitaet, jetzt, letzterAusweg = false) }
        } else {
            emptyList()
        }
        if (signiertNeu == null && kyberNeu == null && einmal.isEmpty() && einmalKyber.isEmpty()) return@vorgang null
        Prekeypaket(identitaet.publicKey.serialize(), speicher.localRegistrationId, signiertNeu, kyberNeu, einmal, einmalKyber)
            .also { nachher(it, vorgang) }
    }

    /**
     * Alle Prekeys, die dieses Gerät gerade beim Server braucht: neuester signierter, neuester letzter Ausweg
     * und alle einmaligen, die es noch hat (seit M7c). Nach dem Zurückspielen einer Sicherung des Servers lädt
     * der Briefträger damit alles neu hoch, der Server hat die einmaligen dann verworfen.
     */
    internal fun allePrekeys(): Prekeypaket = vorgang {
        val identitaet = speicher.identityKeyPair
        val signiert = speicher.loadSignedPreKeys().maxByOrNull { it.timestamp }
            ?.let { OeffentlicherPrekey(it.id, it.keyPair.publicKey.serialize(), it.signature) }
        val letzter = speicher.kyberLetzte().maxByOrNull { it.timestamp }
            ?.let { OeffentlicherPrekey(it.id, it.keyPair.publicKey.serialize(), it.signature) }
        val einmal = speicher.einmalListe().map { OeffentlicherPrekey(it.id, it.keyPair.publicKey.serialize(), null) }
        val einmalKyber = speicher.einmalKyberListe().map { OeffentlicherPrekey(it.id, it.keyPair.publicKey.serialize(), it.signature) }
        Prekeypaket(identitaet.publicKey.serialize(), speicher.localRegistrationId, signiert, letzter, einmal, einmalKyber)
    }

    private fun neuerSignierter(identitaet: IdentityKeyPair, jetzt: Long): OeffentlicherPrekey {
        val paar = ECKeyPair.generate()
        val signatur = identitaet.privateKey.calculateSignature(paar.publicKey.serialize())
        val record = SignedPreKeyRecord(kennung("signiert"), jetzt, paar, signatur)
        speicher.storeSignedPreKey(record.id, record)
        return OeffentlicherPrekey(record.id, paar.publicKey.serialize(), signatur)
    }

    private fun neuerKyber(identitaet: IdentityKeyPair, jetzt: Long, letzterAusweg: Boolean): OeffentlicherPrekey {
        val paar = KEMKeyPair.generate(KEMKeyType.KYBER_1024)
        val signatur = identitaet.privateKey.calculateSignature(paar.publicKey.serialize())
        val record = KyberPreKeyRecord(kennung("kyber"), jetzt, paar, signatur)
        speicher.kyberSpeichern(record, letzterAusweg)
        return OeffentlicherPrekey(record.id, paar.publicKey.serialize(), signatur)
    }

    private fun neuerEinmaliger(): OeffentlicherPrekey {
        val record = PreKeyRecord(kennung("prekey"), ECKeyPair.generate())
        speicher.storePreKey(record.id, record)
        return OeffentlicherPrekey(record.id, record.keyPair.publicKey.serialize(), null)
    }

    private fun kennung(art: String) = speicher.naechsteKennung(art) { zufall.nextInt(1, Schluesselspeicher.MAX_KENNUNG) }

    /** Behält den neuesten, alle jüngeren als 30 Tage und den letzten älteren davor (wie Signal). */
    private fun aufraeumen(jetzt: Long) {
        fun <T> alte(liste: List<T>, zeit: (T) -> Long): List<T> {
            val sortiert = liste.sortedByDescending(zeit).drop(1)
            val ersterAlter = sortiert.indexOfFirst { jetzt - zeit(it) > AUFBEWAHREN_MS }
            return if (ersterAlter < 0) emptyList() else sortiert.drop(ersterAlter + 1)
        }
        alte(speicher.loadSignedPreKeys()) { it.timestamp }.forEach { speicher.removeSignedPreKey(it.id) }
        alte(speicher.kyberLetzte()) { it.timestamp }.forEach { speicher.kyberLoeschen(it.id) }
    }

    // --- Ver- und Entschlüsseln -----------------------------------------------------------------------------

    /**
     * Verschlüsselt [inhalt] für jedes Gerät in [ziele]. Für Geräte ohne Sitzung holt [buendel] ein
     * Schlüsselbündel vom Server, daraus baut libsignal die Sitzung (PQXDH). Bündel für das eigene Konto müssen
     * den eigenen Identitätsschlüssel tragen, sonst lehnt der Kern ab.
     */
    fun verschluesseln(
        ziele: List<Geraeteadresse>,
        inhalt: Inhalt,
        buendel: (Geraeteadresse) -> Schluesselbuendel?,
        jetzt: Long = System.currentTimeMillis(),
        versiegeln: Absenderzertifikat? = null,
    ): List<Umschlag> = vorgang(behaltenBei = setOf(Fehlerart.IDENTITAET_GEAENDERT)) {
        require(ziele.isNotEmpty() && ziele.distinct().size == ziele.size) { "Ziele leer oder doppelt" }
        require(adresse !in ziele) { "Ein Gerät schickt sich nichts selbst" }
        require(inhalt.kopieFuer == null || ziele.all { it.konto == adresse.konto }) { "Kopien nur an eigene Geräte" }
        require(versiegeln == null || ziele.none { it.konto == adresse.konto }) { "Eigene Geräte kennen den Absender ohnehin" }
        require(versiegeln == null || (versiegeln.konto == adresse.konto && versiegeln.geraet == adresse.geraet)) { "Fremdes Zertifikat" }
        val klartext = Polsterung.anfuegen(inhalt.zuBytes())
        try {
            ziele.map { ziel -> verschluesseln(ziel, klartext, buendel, Instant.ofEpochMilli(jetzt), versiegeln) }
        } finally {
            klartext.fill(0)
        }
    }

    private fun verschluesseln(
        ziel: Geraeteadresse,
        klartext: ByteArray,
        buendel: (Geraeteadresse) -> Schluesselbuendel?,
        jetzt: Instant,
        versiegeln: Absenderzertifikat?,
    ): Umschlag {
        val adresse = libsignal(ziel)
        val vorhanden = try {
            speicher.loadSession(adresse)?.hasSenderChain(jetzt) == true
        } catch (_: Exception) {
            false // Die gespeicherten Bytes sind keine Sitzung mehr, [sitzungAufbauen] ersetzt sie.
        }
        if (!vorhanden) sitzungAufbauen(ziel, buendel, jetzt)
        val cipher = SessionCipher(speicher, eigene, adresse)
        val nachricht = sitzungVerschluesseln(cipher, klartext, jetzt) ?: run {
            // Lesbar, aber innen beschädigt: einmal neu aufbauen. Hilft das nicht, liegt es nicht an der Sitzung.
            if (!vorhanden) throw Protokollfehler(Fehlerart.UNGUELTIG)
            sitzungAufbauen(ziel, buendel, jetzt)
            sitzungVerschluesseln(cipher, klartext, jetzt) ?: throw Protokollfehler(Fehlerart.UNGUELTIG)
        }
        val art = when (nachricht.type) {
            CiphertextMessage.PREKEY_TYPE -> Umschlagart.ERSTNACHRICHT
            CiphertextMessage.WHISPER_TYPE -> Umschlagart.FOLGENACHRICHT
            else -> throw Protokollfehler(Fehlerart.UNGUELTIG)
        }
        if (versiegeln == null) return Umschlag(ziel, cipher.remoteRegistrationId, art, nachricht.serialize())
        // Sealed Sender aus libsignal: Nachricht und Zertifikat zusammen für den Empfänger verschlüsselt.
        val versiegelt = try {
            val inhalt = UnidentifiedSenderMessageContent(
                nachricht,
                versiegeln.zertifikat,
                UnidentifiedSenderMessageContent.CONTENT_HINT_DEFAULT,
                Optional.empty(),
            )
            SealedSessionCipher(speicher, UUID.fromString(this.adresse.konto), null, this.adresse.geraet).encrypt(adresse, inhalt)
        } catch (_: UntrustedIdentityException) {
            throw Protokollfehler(Fehlerart.IDENTITAET_GEAENDERT)
        } catch (_: InvalidKeyException) {
            throw Protokollfehler(Fehlerart.UNGUELTIG)
        }
        return Umschlag(ziel, cipher.remoteRegistrationId, Umschlagart.VERSIEGELT, versiegelt)
    }

    /**
     * Baut die Sitzung mit [ziel] aus einem Schlüsselbündel auf (PQXDH). Eine beschädigte fällt vorher weg, sonst
     * scheitert libsignal an ihr. Der bekannte Identitätsschlüssel bleibt, ein anderer im Bündel gilt wie immer
     * als Schlüsselwechsel und sperrt bei einem geprüften Kontakt das Senden.
     */
    private fun sitzungAufbauen(ziel: Geraeteadresse, buendel: (Geraeteadresse) -> Schluesselbuendel?, jetzt: Instant) {
        val adresse = libsignal(ziel)
        val neu = buendel(ziel) ?: throw Protokollfehler(Fehlerart.KEINE_SITZUNG)
        if (neu.geraet != ziel.geraet) throw Protokollfehler(Fehlerart.UNGUELTIG)
        val vorlage = neu.fuerLibsignal()
        if (ziel.konto == this.adresse.konto && vorlage.identityKey != speicher.identityKeyPair.publicKey) {
            throw Protokollfehler(Fehlerart.UNGUELTIG)
        }
        if (beschaedigt(adresse, jetzt)) speicher.deleteSession(adresse)
        try {
            SessionBuilder(speicher, adresse, eigene).process(vorlage, jetzt)
        } catch (_: UntrustedIdentityException) {
            speicher.aenderungVormerken(ziel.konto, vorlage.identityKey)
            throw Protokollfehler(Fehlerart.IDENTITAET_GEAENDERT)
        } catch (_: InvalidKeyException) {
            throw Protokollfehler(Fehlerart.UNGUELTIG)
        }
    }

    /**
     * `null`, wenn libsignal an der gespeicherten Sitzung scheitert. Das meldet es auch mit Ausnahmen, die es nicht
     * ankündigt (`IllegalStateException` aus der quantensicheren Ratsche, Fund aus einem Dauerbeschuss).
     */
    private fun sitzungVerschluesseln(cipher: SessionCipher, klartext: ByteArray, jetzt: Instant): CiphertextMessage? = try {
        cipher.encrypt(klartext, jetzt)
    } catch (fehler: Protokollfehler) {
        throw fehler
    } catch (_: UntrustedIdentityException) {
        throw Protokollfehler(Fehlerart.IDENTITAET_GEAENDERT)
    } catch (_: NoSessionException) {
        throw Protokollfehler(Fehlerart.KEINE_SITZUNG)
    } catch (_: Exception) {
        null
    }

    /**
     * Ist die gespeicherte Sitzung mit [adresse] unbrauchbar? Verschlüsselt zur Probe über einer Kopie, die danach
     * wegfällt: Weder die Ratsche noch der Geheimtext verlassen diese Funktion.
     */
    private fun beschaedigt(adresse: SignalProtocolAddress, jetzt: Instant): Boolean {
        if (!speicher.containsSession(adresse)) return false
        val probe = Schluesselspeicher(Vorgang(speicher.ablage))
        return try {
            if (probe.loadSession(adresse)?.hasSenderChain(jetzt) == true) SessionCipher(probe, eigene, adresse).encrypt(ByteArray(1), jetzt)
            false
        } catch (_: Protokollfehler) {
            false // Der Eintrag zur Identität ist beschädigt, nicht die Sitzung. Ihn ersetzt nichts von selbst.
        } catch (_: UntrustedIdentityException) {
            false
        } catch (_: NoSessionException) {
            false
        } catch (_: Exception) {
            true
        }
    }

    /**
     * Entschlüsselt eine angekommene Nachricht. Wirft [Protokollfehler]: [Fehlerart.DOPPELT] für eine schon
     * empfangene Nachricht, [Fehlerart.UNGUELTIG] für alles Veränderte (falsche MAC bricht immer ab).
     */
    fun entschluesseln(eingang: Eingang, jetzt: Long = System.currentTimeMillis()): Inhalt =
        empfangen(eingang, emptyList(), jetzt).inhalt

    /**
     * Wie [entschluesseln], liefert dazu den Absender. Versiegelte Nachrichten ([Umschlagart.VERSIEGELT]) prüft
     * libsignal gegen die [wurzeln] (öffentliche Schlüssel, siehe [Zertifikatsstelle]) zur Zeit [eingang] des
     * Servers. Passt das Zertifikat nicht, wirft es [Fehlerart.ZERTIFIKAT], die Ratsche bleibt unverändert.
     */
    fun empfangen(
        eingang: Eingang,
        wurzeln: List<ByteArray>,
        jetzt: Long = System.currentTimeMillis(),
        zeitDesServers: Long = jetzt,
    ): Empfangen = entschluesseln(eingang, wurzeln, jetzt, zeitDesServers) { absender, inhalt, _ -> Empfangen(absender, inhalt) }

    /**
     * Wie [empfangen], dazu schreibt [nachher] in denselben Vorgang: Die weitergedrehte Ratsche und, was
     * [nachher] mit dem Inhalt ablegt (der Verlauf), kommen zusammen in die Ablage oder gar nicht.
     *
     * Scheitert es an einer beschädigten gespeicherten Sitzung, fällt sie weg, und es versucht es noch einmal: Eine
     * [Umschlagart.ERSTNACHRICHT] baut die Sitzung selbst neu auf. Sonst [Fehlerart.SITZUNG_BESCHAEDIGT].
     */
    internal fun <T> entschluesseln(
        eingang: Eingang,
        wurzeln: List<ByteArray>,
        jetzt: Long,
        zeitDesServers: Long,
        nachher: (Geraeteadresse, Inhalt, Ablage) -> T,
    ): T = synchronized(sperre) {
        try {
            einmalEntschluesseln(eingang, wurzeln, zeitDesServers, nachher)
        } catch (fehler: Protokollfehler) {
            val von = eingang.absender ?: fehler.absender
            if (fehler.art != Fehlerart.UNGUELTIG || von == null || !vorgang { beschaedigt(libsignal(von), Instant.ofEpochMilli(jetzt)) }) throw fehler
            sitzungVerwerfen(von)
            try {
                einmalEntschluesseln(eingang, wurzeln, zeitDesServers, nachher)
            } catch (_: Protokollfehler) {
                throw Protokollfehler(Fehlerart.SITZUNG_BESCHAEDIGT, von)
            }
        }
    }

    private fun <T> einmalEntschluesseln(
        eingang: Eingang,
        wurzeln: List<ByteArray>,
        zeitDesServers: Long,
        nachher: (Geraeteadresse, Inhalt, Ablage) -> T,
    ): T = vorgang { vorgang ->
        val (absenderAdresse, gepolstert) = if (eingang.art == Umschlagart.VERSIEGELT) {
            versiegeltOeffnen(eingang.daten, wurzeln, zeitDesServers)
        } else {
            val von = eingang.absender ?: throw Protokollfehler(Fehlerart.UNGUELTIG)
            von to offenEntschluesseln(von, eingang)
        }
        try {
            val inhalt = Inhalt.lesen(Polsterung.entfernen(gepolstert))
            if (inhalt.kopieFuer != null && absenderAdresse.konto != adresse.konto) throw Protokollfehler(Fehlerart.UNGUELTIG)
            nachher(absenderAdresse, inhalt, vorgang)
        } finally {
            gepolstert.fill(0)
        }
    }

    /**
     * Sealed Sender aus libsignal: prüft das Zertifikat gegen die Wurzeln und entschlüsselt mit der Sitzung des
     * Absenders, den das Zertifikat nennt. Versiegelt schicken nur andere Konten (eigene Geräte kennen sich).
     */
    private fun versiegeltOeffnen(daten: ByteArray, wurzeln: List<ByteArray>, zeit: Long): Pair<Geraeteadresse, ByteArray> {
        if (wurzeln.isEmpty()) throw Protokollfehler(Fehlerart.ZERTIFIKAT)
        val pruefer = pruefer(wurzeln)
        val ergebnis = try {
            SealedSessionCipher(speicher, UUID.fromString(adresse.konto), null, adresse.geraet).decrypt(pruefer, daten, zeit)
        } catch (fehler: Protokollfehler) {
            throw fehler
        } catch (_: InvalidMetadataMessageException) {
            throw Protokollfehler(Fehlerart.ZERTIFIKAT)
        } catch (fehler: ProtocolException) {
            // Das Zertifikat stimmte, erst die Nachricht darin nicht: Der Absender ist dann bekannt.
            val art = when (fehler) {
                is ProtocolDuplicateMessageException -> Fehlerart.DOPPELT
                is ProtocolInvalidKeyIdException -> Fehlerart.PREKEY_FEHLT
                is ProtocolNoSessionException -> Fehlerart.KEINE_SITZUNG
                is ProtocolUntrustedIdentityException -> Fehlerart.IDENTITAET_GEAENDERT
                else -> Fehlerart.UNGUELTIG
            }
            val von = runCatching { Geraeteadresse(fehler.sender, fehler.senderDevice) }.getOrNull()?.takeIf { it.konto != adresse.konto }
            throw Protokollfehler(art, von)
        } catch (_: Exception) {
            // Etwa eine beschädigte Sitzung: Ohne den Absender verschwände die Nachricht spurlos.
            throw Protokollfehler(Fehlerart.UNGUELTIG, pruefer.bestanden?.takeIf { it.konto != adresse.konto })
        }
        // Nur, was die Sitzung oder der Sender Key selbst beglaubigt. libsignal nimmt versiegelt auch einen
        // PlaintextContent an: Für den bürgt allein das Zertifikat, also der Server. Rohrpost verschickt keinen.
        // Ohne Absender in der Ausnahme: Mit Absender würde eine Fälschung die Sitzungserneuerung auslösen.
        if (ergebnis.ciphertextMessageType !in BEGLAUBIGTE_ARTEN) {
            ergebnis.paddedMessage.fill(0)
            throw Protokollfehler(Fehlerart.UNGUELTIG)
        }
        val absender = try {
            Geraeteadresse(ergebnis.senderUuid, ergebnis.deviceId)
        } catch (_: IllegalArgumentException) {
            throw Protokollfehler(Fehlerart.UNGUELTIG)
        }
        if (absender.konto == adresse.konto) {
            ergebnis.paddedMessage.fill(0)
            throw Protokollfehler(Fehlerart.UNGUELTIG)
        }
        return absender to ergebnis.paddedMessage
    }

    private fun offenEntschluesseln(von: Geraeteadresse, eingang: Eingang): ByteArray {
        val absender = libsignal(von)
        if (von == adresse) throw Protokollfehler(Fehlerart.UNGUELTIG)
        val cipher = SessionCipher(speicher, eigene, absender)
        return try {
            when (eingang.art) {
                Umschlagart.ERSTNACHRICHT -> {
                    val nachricht = PreKeySignalMessage(eingang.daten)
                    if (von.konto == adresse.konto && nachricht.identityKey != speicher.identityKeyPair.publicKey) {
                        throw Protokollfehler(Fehlerart.UNGUELTIG)
                    }
                    cipher.decrypt(nachricht)
                }
                Umschlagart.FOLGENACHRICHT -> cipher.decrypt(SignalMessage(eingang.daten))
                Umschlagart.VERSIEGELT -> throw Protokollfehler(Fehlerart.UNGUELTIG)
            }
        } catch (fehler: Protokollfehler) {
            throw fehler
        } catch (_: DuplicateMessageException) {
            throw Protokollfehler(Fehlerart.DOPPELT)
        } catch (_: InvalidKeyIdException) {
            throw Protokollfehler(Fehlerart.PREKEY_FEHLT)
        } catch (_: NoSessionException) {
            throw Protokollfehler(Fehlerart.KEINE_SITZUNG)
        } catch (_: UntrustedIdentityException) {
            throw Protokollfehler(Fehlerart.IDENTITAET_GEAENDERT)
        } catch (_: Exception) {
            // InvalidMessage, InvalidKey, InvalidVersion, LegacyMessage, ReusedBaseKey und Fehler beim Lesen
            throw Protokollfehler(Fehlerart.UNGUELTIG)
        }
    }

    // --- Gruppen (seit M8b) ----------------------------------------------------------------------------------

    /**
     * Der eigene Sender Key dieses Geräts für die Verteilung [verteilung] (eine je Gruppe und Stand der Mitglieder),
     * als `SenderKeyDistributionMessage` aus libsignal. Gibt es ihn noch nicht, entsteht er jetzt.
     */
    internal fun senderschluessel(verteilung: UUID): ByteArray = vorgang {
        try {
            GroupSessionBuilder(speicher).create(eigene, verteilung).serialize()
        } catch (_: Exception) {
            throw Protokollfehler(Fehlerart.UNGUELTIG)
        }
    }

    /**
     * Ist der gespeicherte eigene Sender Key der Verteilung unbrauchbar? Dann braucht die Gruppe eine neue
     * Verteilung. Probe über einer Kopie wie bei [beschaedigt].
     */
    internal fun senderschluesselBeschaedigt(verteilung: UUID): Boolean = vorgang {
        if (!speicher.hatSenderKey(eigene, verteilung)) return@vorgang false
        try {
            GroupCipher(Schluesselspeicher(Vorgang(speicher.ablage)), eigene).encrypt(verteilung, ByteArray(1))
            false
        } catch (_: Exception) {
            true
        }
    }

    /**
     * Verschlüsselt [inhalt] einmal mit dem eigenen Sender Key der Verteilung [verteilung] (`GroupCipher` aus
     * libsignal) und versiegelt das Ergebnis für jedes Gerät in [ziele] einzeln (Sealed Sender), so sieht der
     * Server keine Gruppe. Jedes Ziel braucht eine Sitzung (über sie kam der Sender Key, und sie nennt die
     * Registrierung), sonst [Fehlerart.KEINE_SITZUNG]. Ein geänderter Schlüssel eines geprüften Kontakts sperrt
     * wie beim Senden zu zweit.
     */
    internal fun gruppeVerschluesseln(
        verteilung: UUID,
        ziele: List<Geraeteadresse>,
        inhalt: Inhalt,
        zertifikat: Absenderzertifikat,
        jetzt: Long = System.currentTimeMillis(),
    ): List<Umschlag> = vorgang {
        val gruppe = requireNotNull(inhalt.gruppe) { "Keine Gruppennachricht" }
        require(ziele.isNotEmpty() && ziele.distinct().size == ziele.size) { "Ziele leer oder doppelt" }
        require(ziele.none { it.konto == adresse.konto }) { "Eigene Geräte bekommen Kopien" }
        require(zertifikat.konto == adresse.konto && zertifikat.geraet == adresse.geraet) { "Fremdes Zertifikat" }
        val klartext = Polsterung.anfuegen(inhalt.zuBytes())
        try {
            val adressen = ziele.map { libsignal(it) }
            val registrierungen = adressen.map { a ->
                if (!speicher.containsSession(a)) throw Protokollfehler(Fehlerart.KEINE_SITZUNG)
                val nummer = try {
                    SessionCipher(speicher, eigene, a).remoteRegistrationId
                } catch (_: Exception) {
                    // Beschädigt: Wer sie neu aufbaut (der Sender Key geht dann zu zweit), kann danach weiter.
                    throw Protokollfehler(Fehlerart.KEINE_SITZUNG)
                }
                val identitaet = speicher.getIdentity(a) ?: throw Protokollfehler(Fehlerart.KEINE_SITZUNG)
                if (!speicher.isTrustedIdentity(a, identitaet, IdentityKeyStore.Direction.SENDING)) {
                    throw Protokollfehler(Fehlerart.IDENTITAET_GEAENDERT)
                }
                nummer
            }
            val nachricht = GroupCipher(speicher, eigene).encrypt(verteilung, klartext)
            val inhaltVersiegelt = UnidentifiedSenderMessageContent(
                nachricht,
                zertifikat.zertifikat,
                UnidentifiedSenderMessageContent.CONTENT_HINT_DEFAULT,
                Optional.of(gruppe.encodeToByteArray()),
            )
            val versiegler = SealedSessionCipher(speicher, UUID.fromString(adresse.konto), null, adresse.geraet)
            ziele.mapIndexed { i, ziel ->
                Umschlag(ziel, registrierungen[i], Umschlagart.VERSIEGELT, versiegler.encrypt(adressen[i], inhaltVersiegelt))
            }
        } catch (fehler: Protokollfehler) {
            throw fehler
        } catch (_: NoSessionException) {
            throw Protokollfehler(Fehlerart.KEINE_SITZUNG)
        } catch (_: UntrustedIdentityException) {
            throw Protokollfehler(Fehlerart.IDENTITAET_GEAENDERT)
        } catch (_: Exception) {
            throw Protokollfehler(Fehlerart.UNGUELTIG)
        } finally {
            klartext.fill(0)
        }
    }

    /** Öffentlicher Identitätsschlüssel eines bekannten Kontos (für den Zustellausweis beim versiegelten Senden). */
    internal fun identitaet(konto: String): ByteArray? = vorgang { speicher.identitaet(konto)?.serialize() }

    /** Eigener öffentlicher Identitätsschlüssel (der des Kontos, für Tests von Zertifikaten). */
    internal fun eigeneIdentitaet(): ByteArray = vorgang { speicher.identityKeyPair.publicKey.serialize() }

    /** Geräte eines Kontos, mit denen es eine Sitzung gibt. */
    fun geraeteMitSitzung(konto: String): List<Int> = vorgang { speicher.getSubDeviceSessions(konto) }

    /** Verwirft die Sitzung mit einem Gerät, etwa wenn der Server meldet, dass es entfernt oder neu eingerichtet ist. */
    fun sitzungVerwerfen(ziel: Geraeteadresse) = vorgang { speicher.deleteSession(libsignal(ziel)) }

    // --- Vertrauen und Sicherheitsnummer -------------------------------------------------------------------

    fun vertrauen(konto: String): Vertrauen? = vorgang { speicher.vertrauen(konto) }

    /** Konten mit neuem Identitätsschlüssel, die die App noch nicht gezeigt hat. */
    fun schluesselwechsel(): List<String> = vorgang { speicher.wechsel() }

    /** Kennzeichen des aktuellen Schlüssels von [konto], für [schluesselwechselGesehen]. */
    fun schluesselmarke(konto: String): String? = vorgang { speicher.marke(konto) }

    /** Bestätigt den Wechsel zum Schlüssel mit der [marke]. Gilt inzwischen ein anderer, bleibt der Hinweis stehen. */
    fun schluesselwechselGesehen(konto: String, marke: String) = vorgang {
        if (speicher.marke(konto) == marke) speicher.wechselGesehen(konto)
    }

    /**
     * Ungeprüfte Konten mit einem neuen Schlüssel, den noch niemand bestätigt hat. Sie bekommen einen Hinweis, gesperrt
     * wird nichts. Geprüfte sperren über [Vertrauen.GEAENDERT]. Zu jedem Konto die Marke seines Schlüssels.
     */
    fun neueSchluessel(): Map<String, String> = vorgang {
        speicher.wechsel().filter { speicher.vertrauen(it) == Vertrauen.UNGEPRUEFT }.associateWith { speicher.marke(it)!! }
    }

    /** Nimmt den neuen Schlüssel eines geprüften Kontakts an. Er gilt dann als ungeprüft, Senden geht wieder. */
    fun aenderungAnnehmen(konto: String) = vorgang {
        if (speicher.vertrauen(konto) == Vertrauen.GEAENDERT) speicher.vertrauenSetzen(konto, Vertrauen.UNGEPRUEFT)
    }

    fun sicherheitsnummer(konto: String): Sicherheitsnummer = vorgang {
        val fremd = speicher.identitaet(konto) ?: throw Protokollfehler(Fehlerart.KEINE_SITZUNG)
        sicherheitsnummer(kontoBytes(adresse.konto), speicher.identityKeyPair.publicKey, kontoBytes(konto), fremd)
    }

    /**
     * Vergleicht den gescannten QR-Code des anderen Geräts mit der eigenen Sicherheitsnummer (libsignal).
     * Stimmt er, gilt der Kontakt als geprüft.
     */
    fun sicherheitsnummerPruefen(konto: String, gescannt: ByteArray): Boolean = vorgang {
        val stimmt = runCatching {
            val fremd = speicher.identitaet(konto) ?: return@vorgang false
            fingerabdruck(kontoBytes(adresse.konto), speicher.identityKeyPair.publicKey, kontoBytes(konto), fremd)
                .scannableFingerprint.compareTo(gescannt)
        }.getOrDefault(false)
        if (stimmt) speicher.vertrauenSetzen(konto, Vertrauen.GEPRUEFT)
        stimmt
    }

    // --- Kopplung -------------------------------------------------------------------------------------------

    /** Antwort an ein neues Gerät, dessen QR-Code dieses Gerät gescannt hat (siehe [Kopplungsanfrage]). */
    fun kopplungBeantworten(qrInhalt: ByteArray): ByteArray = vorgang {
        Kopplungsanfrage.antworten(qrInhalt, adresse.konto, speicher.identityKeyPair)
    }

    override fun toString(): String = "Geraet"

    companion object {
        /** Versiegelt angenommene Arten: Erstnachricht, Folgenachricht, Gruppe. */
        private val BEGLAUBIGTE_ARTEN = setOf(
            CiphertextMessage.PREKEY_TYPE,
            CiphertextMessage.WHISPER_TYPE,
            CiphertextMessage.SENDERKEY_TYPE,
        )
        /** So viele einmalige Prekeys jeder Art hält ein Gerät beim Server vor. */
        const val VORRAT = 100
        const val NACHFUELLEN_AB = 20
        const val WECHSEL_NACH_MS = 2L * 24 * 60 * 60 * 1000
        const val AUFBEWAHREN_MS = 30L * 24 * 60 * 60 * 1000
        private const val FINGERABDRUCK_RUNDEN = 5200
        private const val FINGERABDRUCK_VERSION = 2
        private val zufall = SecureRandom()

        /**
         * Richtet ein Gerät mit neuem Identitätsschlüssel ein: für ein neues Konto oder nach einer Neuinstallation
         * ohne Sicherung. Die Ablage muss leer sein. Danach [prekeysPflegen] aufrufen und hochladen.
         */
        fun einrichten(ablage: Ablage, adresse: Geraeteadresse): Geraet =
            anlegen(ablage, adresse, IdentityKeyPair.generate())

        /** Wie [einrichten], [dazu] kommt im selben Vorgang in die Ablage (etwa der Zugang zum Server). */
        internal fun einrichten(
            ablage: Ablage,
            adresse: Geraeteadresse,
            dazu: Map<String, ByteArray?>,
            vorhanden: Set<String> = emptySet(),
        ): Geraet = anlegen(ablage, adresse, IdentityKeyPair.generate(), dazu, vorhanden)

        /** Richtet ein gekoppeltes Gerät mit dem Identitätsschlüssel des Kontos ein (siehe [Kopplungsanfrage]). */
        fun gekoppelt(ablage: Ablage, daten: Kopplungsdaten, geraet: Int): Geraet =
            anlegen(ablage, Geraeteadresse(daten.konto, geraet), daten.identitaet)

        /** Wie [gekoppelt], [dazu] kommt im selben Vorgang in die Ablage (Server, Zugang, Name). */
        internal fun gekoppelt(ablage: Ablage, daten: Kopplungsdaten, geraet: Int, dazu: Map<String, ByteArray?>): Geraet =
            anlegen(ablage, Geraeteadresse(daten.konto, geraet), daten.identitaet, dazu)

        /** Öffnet ein eingerichtetes Gerät wieder, etwa nach einem Neustart der App. */
        fun oeffnen(ablage: Ablage): Geraet = Geraet(ablage)

        /**
         * Richtet ein Gerät mit dem Identitätsschlüssel aus einer Sicherung ein (seit M7, [Sicherung]). In der
         * Ablage dürfen nur [vorhanden] stehen, [dazu] kommt im selben Vorgang hinein (`null` löscht).
         */
        internal fun wiederherstellen(
            ablage: Ablage,
            adresse: Geraeteadresse,
            identitaet: ByteArray,
            dazu: Map<String, ByteArray?>,
            vorhanden: Set<String>,
        ): Geraet {
            val paar = try {
                IdentityKeyPair(identitaet)
            } catch (_: Exception) {
                throw Protokollfehler(Fehlerart.UNGUELTIG)
            }
            return anlegen(ablage, adresse, paar, dazu, vorhanden)
        }

        private fun anlegen(
            ablage: Ablage,
            adresse: Geraeteadresse,
            identitaet: IdentityKeyPair,
            dazu: Map<String, ByteArray?> = emptyMap(),
            vorhanden: Set<String> = emptySet(),
        ): Geraet {
            require(ablage.schluessel("").all { it in vorhanden }) { "Ablage ist nicht leer" }
            val vorgang = Vorgang(ablage)
            Schluesselspeicher(vorgang).einrichten(identitaet, KeyHelper.generateRegistrationId(false), adresse)
            vorgang.uebernehmen(dazu)
            vorgang.fertig()
            return Geraet(ablage)
        }

        /**
         * Nimmt den Sender Key eines anderen Geräts an ([Inhalt.Senderschluessel], seit M8b), im Vorgang [v] der
         * Entschlüsselung, die ihn brachte. Danach entschlüsselt libsignal dessen Gruppennachrichten.
         */
        internal fun senderschluesselAnnehmen(v: Ablage, absender: Geraeteadresse, verteilung: ByteArray) {
            try {
                GroupSessionBuilder(Schluesselspeicher(v))
                    .process(SignalProtocolAddress(absender.konto, absender.geraet), SenderKeyDistributionMessage(verteilung))
            } catch (_: Exception) {
                throw Protokollfehler(Fehlerart.UNGUELTIG)
            }
        }

        /**
         * Beendet im Vorgang [v] die Sitzung mit einem Gerät, dessen Nachricht sich nicht öffnen ließ: Die nächste
         * Nachricht dorthin baut eine neue auf. libsignal hebt die alte auf, was darin noch unterwegs ist, bleibt lesbar.
         */
        internal fun sitzungAblegen(v: Ablage, ziel: Geraeteadresse) {
            val speicher = Schluesselspeicher(v)
            val adresse = SignalProtocolAddress(ziel.konto, ziel.geraet)
            try {
                val sitzung = speicher.loadSession(adresse) ?: return
                sitzung.archiveCurrentState()
                speicher.storeSession(adresse, sitzung)
            } catch (_: Exception) {
                // Nicht lesbar: Sie bleibt, wie sie ist, das nächste Senden ersetzt sie ([sitzungAufbauen]).
            }
        }

        private fun kontoBytes(konto: String): ByteArray {
            val uuid = UUID.fromString(konto)
            return ByteBuffer.allocate(16).putLong(uuid.mostSignificantBits).putLong(uuid.leastSignificantBits).array()
        }

        private fun fingerabdruck(eigenesKonto: ByteArray, eigene: IdentityKey, fremdesKonto: ByteArray, fremd: IdentityKey) =
            NumericFingerprintGenerator(FINGERABDRUCK_RUNDEN).createFor(FINGERABDRUCK_VERSION, eigenesKonto, eigene, fremdesKonto, fremd)

        /** Für Tests mit den Testvektoren von libsignal, die beliebige Kennungen nutzen. */
        internal fun sicherheitsnummer(
            eigenesKonto: ByteArray,
            eigene: IdentityKey,
            fremdesKonto: ByteArray,
            fremd: IdentityKey,
            version: Int = FINGERABDRUCK_VERSION,
        ): Sicherheitsnummer {
            val abdruck = NumericFingerprintGenerator(FINGERABDRUCK_RUNDEN).createFor(version, eigenesKonto, eigene, fremdesKonto, fremd)
            return Sicherheitsnummer(abdruck.displayableFingerprint.displayText, abdruck.scannableFingerprint.serialized)
        }
    }
}
