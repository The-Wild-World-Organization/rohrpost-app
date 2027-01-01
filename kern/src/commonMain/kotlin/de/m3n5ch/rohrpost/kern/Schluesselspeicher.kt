package de.m3n5ch.rohrpost.kern

import org.signal.libsignal.protocol.IdentityKey
import org.signal.libsignal.protocol.IdentityKeyPair
import org.signal.libsignal.protocol.InvalidKeyIdException
import org.signal.libsignal.protocol.NoSessionException
import org.signal.libsignal.protocol.ReusedBaseKeyException
import org.signal.libsignal.protocol.SignalProtocolAddress
import org.signal.libsignal.protocol.ecc.ECPublicKey
import org.signal.libsignal.protocol.groups.state.SenderKeyRecord
import org.signal.libsignal.protocol.state.IdentityKeyStore
import org.signal.libsignal.protocol.state.KyberPreKeyRecord
import org.signal.libsignal.protocol.state.PreKeyRecord
import org.signal.libsignal.protocol.state.SessionRecord
import org.signal.libsignal.protocol.state.SignalProtocolStore
import org.signal.libsignal.protocol.state.SignedPreKeyRecord
import java.util.UUID

/** Wie weit ein Kontakt geprüft ist. Gespeichert als Zahl, die Zahlen ändern sich nie. */
enum class Vertrauen(internal val zahl: Int) {
    /** Erster Kontakt ohne Prüfung (wie bei Signal). Ein neuer Schlüssel gilt, die App bekommt einen Hinweis. */
    UNGEPRUEFT(0),

    /**
     * Von Angesicht zu Angesicht bestätigt: Sicherheitsnummer per QR-Code verglichen, Schlüssel aus dem QR-Code
     * einer Einladung oder eines Kontaktcodes, oder Beleg aus einer Einladung zurückbekommen. Ein neuer Schlüssel
     * sperrt das Senden.
     */
    GEPRUEFT(1),

    /** War geprüft, der Schlüssel hat sich seitdem geändert. Senden erst nach [Geraet.aenderungAnnehmen]. */
    GEAENDERT(2),
}

/**
 * Der Zustand eines Geräts für libsignal, abgelegt in einer [Ablage]. Nur hier übersetzt Rohrpost zwischen
 * den Datensätzen von libsignal und der Ablage. Die Datensätze selbst (Sitzungen, Prekeys) serialisiert
 * libsignal, hier wird nichts davon nachgebaut.
 *
 * Identitäten gelten je Konto, nicht je Gerät: Alle Geräte eines Kontos teilen sich den Identitätsschlüssel
 * (wie bei Signal, das neue Gerät bekommt ihn bei der Kopplung).
 */
internal class Schluesselspeicher(internal val ablage: Ablage) : SignalProtocolStore {

    // --- eigene Identität ---------------------------------------------------------------------------------

    override fun getIdentityKeyPair(): IdentityKeyPair =
        IdentityKeyPair(ablage.lesen(EIGENE_IDENTITAET) ?: throw Protokollfehler(Fehlerart.NICHT_EINGERICHTET))

    override fun getLocalRegistrationId(): Int =
        Leser(ablage.lesen(REGISTRIERUNG) ?: throw Protokollfehler(Fehlerart.NICHT_EINGERICHTET)).zahl()

    fun einrichten(identitaet: IdentityKeyPair, registrierung: Int, adresse: Geraeteadresse) {
        ablage.schreiben(EIGENE_IDENTITAET, identitaet.serialize())
        ablage.schreiben(REGISTRIERUNG, Schreiber().zahl(registrierung).fertig())
        ablage.schreiben(ADRESSE, Schreiber().text(adresse.konto).zahl(adresse.geraet).fertig())
    }

    fun adresse(): Geraeteadresse? {
        val leser = Leser(ablage.lesen(ADRESSE) ?: return null)
        return Geraeteadresse(leser.text(36), leser.zahl()).also { leser.ende() }
    }

    // --- fremde Identitäten und Vertrauen ---------------------------------------------------------------

    private class Eintrag(val vertrauen: Vertrauen, val schluessel: IdentityKey)

    private fun eintrag(konto: String): Eintrag? = ablage.lesen(IDENTITAET + konto)?.let { eintragLesen(it) }

    private fun eintragLesen(bytes: ByteArray): Eintrag {
        val leser = Leser(bytes)
        val zahl = leser.byte()
        val schluessel = IdentityKey(leser.folge(64))
        leser.ende()
        val vertrauen = Vertrauen.entries.firstOrNull { it.zahl == zahl } ?: throw Protokollfehler(Fehlerart.UNGUELTIG)
        return Eintrag(vertrauen, schluessel)
    }

    private fun merken(konto: String, vertrauen: Vertrauen, schluessel: IdentityKey) {
        ablage.schreiben(IDENTITAET + konto, Schreiber().byte(vertrauen.zahl).folge(schluessel.serialize()).fertig())
    }

    fun vertrauen(konto: String): Vertrauen? = eintrag(konto)?.vertrauen

    /** Der aktuelle Schlüssel von [konto] als Text zum Vergleichen: Eine Bestätigung gilt nur für den Schlüssel, den die App gezeigt hat. */
    fun marke(konto: String): String? = identitaet(konto)?.let { hex(it.serialize()) }

    fun identitaet(konto: String): IdentityKey? = eintrag(konto)?.schluessel

    fun vertrauenSetzen(konto: String, vertrauen: Vertrauen) {
        val alt = eintrag(konto) ?: throw Protokollfehler(Fehlerart.KEINE_SITZUNG)
        merken(konto, vertrauen, alt.schluessel)
    }

    /**
     * Merkt den Identitätsschlüssel eines Kontos, das noch keinen hat (seit M8a, aus einem [Kontaktcode]), ungeprüft wie ein erster Kontakt. Ein schon bekannter Schlüssel bleibt, wie er ist: Ändert er
     * sich wirklich, zeigt das die nächste Sitzung wie jeden Schlüsselwechsel.
     */
    fun vorgeben(konto: String, schluessel: ByteArray): Boolean {
        if (eintrag(konto) != null) return false
        val identitaet = try {
            IdentityKey(schluessel)
        } catch (_: Exception) {
            return false
        }
        merken(konto, Vertrauen.UNGEPRUEFT, identitaet)
        return true
    }

    /**
     * Legt den Identitätsschlüssel eines Kontos als geprüft fest (seit dem Paket „Schlüssel prüfen“), weil er von
     * Angesicht zu Angesicht kam: aus dem QR-Code einer Einladung oder einem gescannten [Kontaktcode]. Ein anderer
     * schon bekannter Schlüssel wird ersetzt, die Sitzungen damit fallen weg (sie hingen an einem Schlüssel, den
     * der Mensch gerade nicht gezeigt hat), und der Wechsel steht in [wechsel]. Liefert `false` für Bytes, die kein Schlüssel sind, dann ändert sich nichts.
     */
    fun festlegen(konto: String, schluessel: ByteArray): Boolean {
        val identitaet = try {
            IdentityKey(schluessel)
        } catch (_: Exception) {
            return false
        }
        val alt = eintrag(konto)
        if (alt != null && alt.schluessel != identitaet) {
            for (geraet in getSubDeviceSessions(konto)) ablage.loeschen(sitzung(konto, geraet))
            ablage.schreiben(WECHSEL + konto, ByteArray(0))
        }
        merken(konto, Vertrauen.GEPRUEFT, identitaet)
        return true
    }

    /**
     * Gleicht einen hier schon bekannten Kontakt mit dem Eintrag ab, den das eigene Handy übergeben hat. Der Schlüssel
     * hier bleibt immer, einen anderen übernimmt erst die nächste Sitzung wie jeden Schlüsselwechsel.
     *
     * Anderer Schlüssel: Es gilt, was gälte, wenn dieses Gerät erst den vom Handy und dann seinen gesehen hätte. Waren
     * beide ungeprüft, steht der Wechsel in [wechsel]. War einer von beiden geprüft, sperrt [Vertrauen.GEAENDERT], und
     * das Annehmen gilt dem Schlüssel hier. Gleicher Schlüssel, hier ungeprüft: Die Angabe vom Handy gilt (geprüft oder
     * gesperrt), sonst bliebe ein späterer Wechsel hier ohne Sperre. Ein unlesbarer Eintrag ändert nichts.
     */
    fun abgleichen(konto: String, vomHandy: ByteArray) {
        val (hier, dort) = try {
            (eintrag(konto) ?: return) to eintragLesen(vomHandy)
        } catch (_: Exception) {
            return
        }
        val anderer = hier.schluessel != dort.schluessel
        val vertrauen = when {
            hier.vertrauen == Vertrauen.GEAENDERT -> return
            anderer && hier.vertrauen == Vertrauen.UNGEPRUEFT && dort.vertrauen == Vertrauen.UNGEPRUEFT -> Vertrauen.UNGEPRUEFT
            anderer -> Vertrauen.GEAENDERT
            hier.vertrauen == Vertrauen.UNGEPRUEFT -> dort.vertrauen
            else -> return
        }
        if (vertrauen != hier.vertrauen) merken(konto, vertrauen, hier.schluessel)
        if (anderer || vertrauen == Vertrauen.GEAENDERT) ablage.schreiben(WECHSEL + konto, ByteArray(0))
    }

    /** Konten, deren Schlüssel sich geändert hat, seit die App zuletzt nachgesehen hat. */
    fun wechsel(): List<String> = ablage.schluessel(WECHSEL).map { it.removePrefix(WECHSEL) }

    fun wechselGesehen(konto: String) = ablage.loeschen(WECHSEL + konto)

    override fun saveIdentity(address: SignalProtocolAddress, identityKey: IdentityKey): IdentityKeyStore.IdentityChange {
        val konto = address.name
        val alt = eintrag(konto)
        if (alt == null) {
            merken(konto, Vertrauen.UNGEPRUEFT, identityKey)
            return IdentityKeyStore.IdentityChange.NEW_OR_UNCHANGED
        }
        if (alt.schluessel == identityKey) return IdentityKeyStore.IdentityChange.NEW_OR_UNCHANGED
        neuerSchluessel(konto, alt.vertrauen, identityKey, behalten = address.deviceId)
        return IdentityKeyStore.IdentityChange.REPLACED_EXISTING
    }

    /**
     * Ein Konto hat einen neuen Identitätsschlüssel (Neuinstallation ohne Sicherung). War es geprüft, ist es
     * jetzt [Vertrauen.GEAENDERT]. Sitzungen mit den anderen Geräten des Kontos hängen am alten Schlüssel und
     * fallen weg (wie bei Signal), nur die Sitzung, die gerade entsteht ([behalten]), bleibt.
     */
    fun neuerSchluessel(konto: String, bisher: Vertrauen, schluessel: IdentityKey, behalten: Int?) {
        val vertrauen = if (bisher == Vertrauen.UNGEPRUEFT) Vertrauen.UNGEPRUEFT else Vertrauen.GEAENDERT
        merken(konto, vertrauen, schluessel)
        ablage.schreiben(WECHSEL + konto, ByteArray(0))
        for (geraet in getSubDeviceSessions(konto)) {
            if (geraet != behalten) ablage.loeschen(sitzung(konto, geraet))
        }
    }

    /** Für ein abgelehntes Schlüsselbündel: den neuen Schlüssel vormerken, damit die App die Änderung zeigt. */
    fun aenderungVormerken(konto: String, schluessel: IdentityKey) {
        val alt = eintrag(konto) ?: return
        if (alt.schluessel != schluessel) neuerSchluessel(konto, alt.vertrauen, schluessel, behalten = null)
    }

    override fun isTrustedIdentity(
        address: SignalProtocolAddress,
        identityKey: IdentityKey,
        direction: IdentityKeyStore.Direction,
    ): Boolean {
        val alt = eintrag(address.name) ?: return true
        // Empfangen geht immer (wie bei Signal), sonst gingen Nachrichten verloren. Gesperrt wird das Senden.
        if (direction == IdentityKeyStore.Direction.RECEIVING) return true
        return when (alt.vertrauen) {
            Vertrauen.UNGEPRUEFT -> true
            Vertrauen.GEPRUEFT -> alt.schluessel == identityKey
            Vertrauen.GEAENDERT -> false
        }
    }

    override fun getIdentity(address: SignalProtocolAddress): IdentityKey? = identitaet(address.name)

    // --- Sitzungen ------------------------------------------------------------------------------------------

    private fun sitzung(konto: String, geraet: Int) = "$SITZUNG$konto/$geraet"

    override fun loadSession(address: SignalProtocolAddress): SessionRecord? =
        ablage.lesen(sitzung(address.name, address.deviceId))?.let { SessionRecord(it) }

    override fun loadExistingSessions(addresses: List<SignalProtocolAddress>): List<SessionRecord> =
        addresses.map { loadSession(it) ?: throw NoSessionException(it, "Keine Sitzung") }

    override fun getSubDeviceSessions(name: String): List<Int> =
        ablage.schluessel("$SITZUNG$name/").map { it.substringAfterLast('/').toInt() }.sorted()

    override fun storeSession(address: SignalProtocolAddress, record: SessionRecord) =
        ablage.schreiben(sitzung(address.name, address.deviceId), record.serialize())

    override fun containsSession(address: SignalProtocolAddress): Boolean =
        ablage.lesen(sitzung(address.name, address.deviceId)) != null

    override fun deleteSession(address: SignalProtocolAddress) = ablage.loeschen(sitzung(address.name, address.deviceId))

    override fun deleteAllSessions(name: String) {
        for (schluessel in ablage.schluessel("$SITZUNG$name/")) ablage.loeschen(schluessel)
    }

    // --- Prekeys --------------------------------------------------------------------------------------------

    // Die Listen übergehen beschädigte Datensätze: [Geraet.prekeysPflegen] läuft vor jedem Zustellen und legt dann
    // neue an, statt mit einer Ausnahme den ganzen Ausgang aufzuhalten.

    override fun loadPreKey(preKeyId: Int): PreKeyRecord =
        PreKeyRecord(ablage.lesen(PREKEY + preKeyId) ?: throw InvalidKeyIdException("Kein Prekey"))

    override fun storePreKey(preKeyId: Int, record: PreKeyRecord) = ablage.schreiben(PREKEY + preKeyId, record.serialize())

    override fun containsPreKey(preKeyId: Int): Boolean = ablage.lesen(PREKEY + preKeyId) != null

    override fun removePreKey(preKeyId: Int) = ablage.loeschen(PREKEY + preKeyId)

    fun einmalPrekeys(): Int = einmalListe().size

    /** Alle einmaligen EC-Prekeys, die noch nicht verbraucht sind. */
    fun einmalListe(): List<PreKeyRecord> = ablage.schluessel(PREKEY).mapNotNull { ablage.lesen(it) }.mapNotNull { lesbar { PreKeyRecord(it) } }

    override fun loadSignedPreKey(signedPreKeyId: Int): SignedPreKeyRecord =
        SignedPreKeyRecord(ablage.lesen(SIGNIERT + signedPreKeyId) ?: throw InvalidKeyIdException("Kein Prekey"))

    override fun loadSignedPreKeys(): List<SignedPreKeyRecord> =
        ablage.schluessel(SIGNIERT).mapNotNull { ablage.lesen(it) }.mapNotNull { lesbar { SignedPreKeyRecord(it) } }

    override fun storeSignedPreKey(signedPreKeyId: Int, record: SignedPreKeyRecord) =
        ablage.schreiben(SIGNIERT + signedPreKeyId, record.serialize())

    override fun containsSignedPreKey(signedPreKeyId: Int): Boolean = ablage.lesen(SIGNIERT + signedPreKeyId) != null

    override fun removeSignedPreKey(signedPreKeyId: Int) = ablage.loeschen(SIGNIERT + signedPreKeyId)

    // Kyber-Prekeys: Einmalige werden nach Gebrauch gelöscht. Der letzte Ausweg (last resort) bleibt und darf
    // mit demselben Basisschlüssel nie zweimal angenommen werden (wie InMemoryKyberPreKeyStore von libsignal).
    // Das erste Byte des Werts sagt, welche Art es ist.

    private fun kyberWert(id: Int): Pair<Boolean, KyberPreKeyRecord>? {
        val leser = Leser(ablage.lesen(KYBER + id) ?: return null)
        val letzter = leser.byte() == 1
        return letzter to KyberPreKeyRecord(leser.folge(MAX_DATENSATZ)).also { leser.ende() }
    }

    private fun kyberLesbar(schluessel: String) = lesbar { kyberWert(schluessel.removePrefix(KYBER).toInt()) }

    fun kyberSpeichern(record: KyberPreKeyRecord, letzterAusweg: Boolean) =
        ablage.schreiben(KYBER + record.id, Schreiber().byte(if (letzterAusweg) 1 else 0).folge(record.serialize()).fertig())

    override fun loadKyberPreKey(kyberPreKeyId: Int): KyberPreKeyRecord =
        kyberWert(kyberPreKeyId)?.second ?: throw InvalidKeyIdException("Kein Prekey")

    override fun loadKyberPreKeys(): List<KyberPreKeyRecord> =
        ablage.schluessel(KYBER).mapNotNull { kyberLesbar(it)?.second }

    fun kyberLetzte(): List<KyberPreKeyRecord> =
        ablage.schluessel(KYBER).mapNotNull { kyberLesbar(it) }.filter { it.first }.map { it.second }

    /** Alle einmaligen Kyber-Prekeys, die noch nicht verbraucht sind (ohne letzten Ausweg). */
    fun einmalKyberListe(): List<KyberPreKeyRecord> =
        ablage.schluessel(KYBER).mapNotNull { kyberLesbar(it) }.filter { !it.first }.map { it.second }

    fun einmalKyber(): Int =
        ablage.schluessel(KYBER).mapNotNull { kyberLesbar(it) }.count { !it.first }

    fun kyberLoeschen(id: Int) {
        ablage.loeschen(KYBER + id)
        for (schluessel in ablage.schluessel("$KYBER_BASIS$id/")) ablage.loeschen(schluessel)
    }

    /** Nur einmalige Kyber-Prekeys sollen hier landen, libsignal speichert selbst keine. */
    override fun storeKyberPreKey(kyberPreKeyId: Int, record: KyberPreKeyRecord) = kyberSpeichern(record, letzterAusweg = false)

    override fun containsKyberPreKey(kyberPreKeyId: Int): Boolean = ablage.lesen(KYBER + kyberPreKeyId) != null

    override fun markKyberPreKeyUsed(kyberPreKeyId: Int, signedPreKeyId: Int, baseKey: ECPublicKey) {
        val (letzter, _) = kyberWert(kyberPreKeyId) ?: return
        if (!letzter) {
            ablage.loeschen(KYBER + kyberPreKeyId)
            return
        }
        val merker = "$KYBER_BASIS$kyberPreKeyId/$signedPreKeyId/" + hex(baseKey.serialize())
        if (ablage.lesen(merker) != null) throw ReusedBaseKeyException("Basisschlüssel schon benutzt")
        ablage.schreiben(merker, ByteArray(0))
    }

    // --- Sender Keys (Gruppen, ab M8) ---------------------------------------------------------------------

    private fun senderKey(address: SignalProtocolAddress, verteilung: UUID) =
        "$SENDER_KEY${address.name}/${address.deviceId}/$verteilung"

    override fun storeSenderKey(sender: SignalProtocolAddress, distributionId: UUID, record: SenderKeyRecord) =
        ablage.schreiben(senderKey(sender, distributionId), record.serialize())

    fun hatSenderKey(sender: SignalProtocolAddress, verteilung: UUID): Boolean = ablage.lesen(senderKey(sender, verteilung)) != null

    /** Ein beschädigter Datensatz gilt als fehlend: Dann fordert der Briefträger den Sender Key neu an, und der neue ersetzt ihn. */
    override fun loadSenderKey(sender: SignalProtocolAddress, distributionId: UUID): SenderKeyRecord? =
        ablage.lesen(senderKey(sender, distributionId))?.let { lesbar { SenderKeyRecord(it) } }

    /** `null`, wenn libsignal einen eigenen gespeicherten Datensatz nicht mehr lesen kann. */
    private inline fun <T : Any> lesbar(block: () -> T?): T? = try {
        block()
    } catch (_: Exception) {
        null
    }

    // --- Zähler für Kennungen von Prekeys --------------------------------------------------------------

    /** Nächste Kennung (1 bis 0xFFFFFF, danach wieder von vorn), Start zufällig wie bei Signal. */
    fun naechsteKennung(art: String, start: () -> Int): Int {
        val schluessel = ZAEHLER + art
        val bisher = ablage.lesen(schluessel)?.let { Leser(it).zahl() } ?: start()
        val naechste = if (bisher >= MAX_KENNUNG) 1 else bisher + 1
        ablage.schreiben(schluessel, Schreiber().zahl(naechste).fertig())
        return naechste
    }

    override fun toString(): String = "Schluesselspeicher"

    companion object {
        const val MAX_KENNUNG = 0xFFFFFF
        private const val MAX_DATENSATZ = 1 shl 16
        /** Sind [bytes] ein Identitätsschlüssel, wie libsignal ihn serialisiert? */
        internal fun istSchluessel(bytes: ByteArray): Boolean = runCatching { IdentityKey(bytes) }.isSuccess

        internal const val EIGENE_IDENTITAET = "eigen/identitaet"
        private const val REGISTRIERUNG = "eigen/registrierung"
        private const val ADRESSE = "eigen/adresse"
        internal const val IDENTITAET = "identitaet/"
        internal const val WECHSEL = "wechsel/"
        private const val SITZUNG = "sitzung/"
        private const val PREKEY = "prekey/"
        private const val SIGNIERT = "signiert/"
        private const val KYBER = "kyber/"
        private const val KYBER_BASIS = "kyberbasis/"
        private const val SENDER_KEY = "senderkey/"
        private const val ZAEHLER = "zaehler/"

        private fun hex(bytes: ByteArray) = bytes.joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }
    }
}
