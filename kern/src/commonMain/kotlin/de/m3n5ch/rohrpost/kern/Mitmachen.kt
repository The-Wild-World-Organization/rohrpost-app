package de.m3n5ch.rohrpost.kern

import org.signal.libsignal.protocol.ecc.ECKeyPair
import org.signal.libsignal.protocol.ecc.ECPrivateKey
import org.signal.libsignal.protocol.ecc.ECPublicKey

/**
 * Mitmachen ohne Einladungslink (Paket „Mitmachen“, Wahl des Eigentümers vom 13.12.2026): Wer die App neu hat,
 * bittet aus der App um Aufnahme, das Handy des Eigentümers gibt frei und schickt die Einladung zurück.
 *
 * Verschlüsselt wird nur mit libsignal: `ECPublicKey.seal` und `ECPrivateKey.open` (HPKE nach RFC 9180, wie
 * libsignal es anbietet). Hier wird nur zusammengesteckt.
 *
 * - Das Handy des Eigentümers legt beim Server einen eigenen öffentlichen Schlüssel für Anfragen ab (nicht den
 *   Identitätsschlüssel, ein Schlüssel für genau diesen Zweck).
 * - Die Anfrage `01 ‖ antwortschlüssel(33) ‖ text(name) ‖ text(email)` ist für diesen Schlüssel versiegelt. Der
 *   Server sieht weder Name noch E-Mail. Seit 0.47 hängt hinten `text(wort)` an, das Mitmach-Wort, das der Eigentümer
 *   Leuten sagt (Befund vom 14.12.2026: Googles Prüfroboter schickte Anfragen). Ohne Wort fehlt das Feld ganz, die
 *   Bytes sind dann dieselben wie vorher.
 * - Die Antwort `01 ‖ text(einladungscode)` ist für den Antwortschlüssel aus der Anfrage versiegelt. Den gibt es
 *   nur für diese eine Anfrage.
 *
 * Wie bei einem Einladungslink gilt der Schlüssel des Einladenden danach nur ungeprüft: Der Server reicht die
 * Schlüssel weiter und könnte sie tauschen. Geprüft wird später wie bei jedem Kontakt über einen gescannten
 * Kontaktcode. Texte mit Länge in 4 Bytes wie in `Bytes.kt`, Testvektor in `MitmachenTest`.
 */
internal object Mitmachen {
    const val VERSION = 1
    const val SCHLUESSEL = 33
    const val MAX_EMAIL = 254
    const val MAX_WORT = 64
    private const val MAX_CODE = 1024
    const val INFO_ANFRAGE = "Rohrpost Mitmachen Anfrage 1"
    const val INFO_ANTWORT = "Rohrpost Mitmachen Antwort 1"

    /** Was in einer Anfrage steht. */
    class Anfrageinhalt(val antwortschluessel: ByteArray, val name: String, val email: String, val wort: String = "") {
        override fun toString(): String = "Mitmachinhalt"
    }

    fun anfrageBytes(antwortschluessel: ByteArray, name: String, email: String, wort: String = ""): ByteArray {
        require(antwortschluessel.size == SCHLUESSEL) { "Schlüssel ungültig" }
        require(name.encodeToByteArray().size <= Inhalt.MAX_NAME) { "Name zu lang" }
        require(email.encodeToByteArray().size <= MAX_EMAIL) { "E-Mail zu lang" }
        require(wort.encodeToByteArray().size <= MAX_WORT) { "Wort zu lang" }
        val schreiber = Schreiber().byte(VERSION).roh(antwortschluessel).text(name).text(email)
        if (wort.isNotEmpty()) schreiber.text(wort)
        return schreiber.fertig()
    }

    const val INFO_WORT = "Rohrpost Mitmach-Wort 1"

    /**
     * Prüfwert des Mitmach-Worts für den Server: SHA-256 über `INFO_WORT ‖ 00 ‖ wortNormal(wort)` in UTF-8. Der
     * Server vergleicht nur diesen Wert, das Wort selbst sieht er nicht. Testvektor in `MitmachenTest`.
     */
    fun wortPruefwert(wort: String): ByteArray =
        java.security.MessageDigest.getInstance("SHA-256").digest((INFO_WORT + "\u0000" + wortNormal(wort)).encodeToByteArray())

    /**
     * Das Wort zum Vergleich: Unicode in NFC (ein „ü“ aus u und Pünktchen ist dasselbe wie ein fertiges), ohne
     * Leerraum an den Rändern, Leerraum innen einfach, Groß und klein gleich.
     */
    fun wortNormal(wort: String): String =
        java.text.Normalizer.normalize(wort, java.text.Normalizer.Form.NFC).trim().split(Regex("\\s+")).joinToString(" ").lowercase()

    fun anfrageLesen(bytes: ByteArray): Anfrageinhalt {
        val leser = Leser(bytes)
        if (leser.byte() != VERSION) throw Protokollfehler(Fehlerart.UNGUELTIG)
        val schluessel = leser.roh(SCHLUESSEL)
        val name = leser.text(Inhalt.MAX_NAME)
        val email = leser.text(MAX_EMAIL)
        // Apps bis 0.46 schicken kein Wort.
        val wort = if (leser.amEnde()) "" else leser.text(MAX_WORT)
        leser.ende()
        return Anfrageinhalt(schluessel, name, email, wort)
    }

    fun antwortBytes(code: String): ByteArray = Schreiber().byte(VERSION).text(code).fertig()

    fun antwortLesen(bytes: ByteArray): String {
        val leser = Leser(bytes)
        if (leser.byte() != VERSION) throw Protokollfehler(Fehlerart.UNGUELTIG)
        val code = leser.text(MAX_CODE)
        leser.ende()
        return code
    }

    /** Neues Schlüsselpaar, als `öffentlich(33) ‖ privat(32)` zum Ablegen in der verschlüsselten Ablage. */
    fun schluesselpaar(): ByteArray {
        val paar = ECKeyPair.generate()
        return Schreiber().roh(paar.publicKey.serialize()).roh(paar.privateKey.serialize()).fertig()
    }

    fun oeffentlich(paar: ByteArray): ByteArray = paar.copyOfRange(0, SCHLUESSEL)

    fun versiegeln(schluessel: ByteArray, klartext: ByteArray, info: String): ByteArray = try {
        ECPublicKey(schluessel).seal(klartext, info, ByteArray(0))
    } catch (_: Exception) {
        throw Protokollfehler(Fehlerart.UNGUELTIG)
    }

    fun oeffnen(paar: ByteArray, chiffre: ByteArray, info: String): ByteArray = try {
        ECPrivateKey(paar.copyOfRange(SCHLUESSEL, paar.size)).open(chiffre, info, ByteArray(0))
    } catch (_: Exception) {
        throw Protokollfehler(Fehlerart.UNGUELTIG)
    }
}

/** Eine Anfrage zum Mitmachen, wie das Handy des Eigentümers sie zeigt. */
class Mitmachanfrage internal constructor(
    val nummer: Long,
    val name: String,
    val email: String,
    val eingang: Long,
    internal val antwortschluessel: ByteArray,
) {
    override fun toString(): String = "Mitmachanfrage"
}

/** Stand der eigenen Anfrage auf dem neuen Handy. */
sealed interface Mitmachstand {
    /** Der Eigentümer hat noch nicht entschieden. */
    data object Wartet : Mitmachstand

    /** Abgelehnt oder abgelaufen, die Anfrage ist weg. */
    data object Abgelehnt : Mitmachstand

    /** Freigegeben: Das Handy ist eingerichtet. */
    class Fertig(val brieftraeger: Brieftraeger) : Mitmachstand {
        override fun toString(): String = "Fertig"
    }
}
