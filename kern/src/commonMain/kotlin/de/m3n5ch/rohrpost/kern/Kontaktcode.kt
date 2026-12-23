package de.m3n5ch.rohrpost.kern

import java.util.Base64

/**
 * Was der QR-Code oder Link zum Hinzufügen eines Kontakts trägt (seit M8a): Serveradresse, Konto, Name, mit dem
 * sich das Konto zeigt, Identitätsschlüssel (33 Bytes, wie libsignal ihn serialisiert) und Profilschlüssel. Wer
 * ihn einliest, hat das Konto in seiner Liste und stellt sich ihm vor, das andere Handy legt das Gespräch dann
 * von selbst an. So fügen sich Menschen gegenseitig hinzu, die schon ein Konto haben (Entscheidung des Eigentümers
 * vom 07.12.2026). Ein neues Konto entsteht weiter nur über eine Einladung.
 *
 * Eigenes Format, als Text `rohrpost:` und Base64url ohne Auffüllung wie der [Einladungscode], mit `03` vorn:
 * `03 ‖ text(server) ‖ text(konto) ‖ text(name) ‖ identität(33) ‖ profil(32)`. Keine Krypto. Der Profilschlüssel
 * erlaubt nur, versiegelt an das Konto zu schicken, was jedes Konto auf dem Server auch offen kann. `toString()`
 * zeigt keine Schlüssel.
 */
class Kontaktcode(
    val server: String,
    val konto: String,
    val name: String,
    identitaet: ByteArray,
    profil: ByteArray,
) {
    private val identitaetBytes = identitaet.copyOf()
    private val profilBytes = profil.copyOf()

    val identitaet: ByteArray get() = identitaetBytes.copyOf()
    val profil: ByteArray get() = profilBytes.copyOf()

    init {
        require(Postamt.serveradresse(server)?.toString()?.removeSuffix("/") == server) { "Serveradresse ungültig" }
        require(Geraeteadresse.istKonto(konto)) { "Konto ist keine UUID" }
        require(name.encodeToByteArray().size <= Inhalt.MAX_NAME) { "Name zu lang" }
        require(identitaetBytes.size == Inhalt.IDENTITAET) { "Identitätsschlüssel muss 33 Bytes haben" }
        require(profilBytes.size == Inhalt.PROFIL) { "Profilschlüssel muss 32 Bytes haben" }
    }

    fun zuText(): String {
        val bytes = Schreiber().byte(VERSION).text(server).text(konto).text(name).roh(identitaetBytes).roh(profilBytes).fertig()
        return PRAEFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    override fun toString(): String = "Kontaktcode"

    companion object {
        private const val VERSION = 3
        private const val PRAEFIX = "rohrpost:"
        private const val MAX_SERVER = 200

        /** Ist [text] ein Kontaktcode (und keine Einladung)? Sagt nichts darüber, ob er gültig ist. */
        fun istKontaktcode(text: String): Boolean = runCatching {
            text.startsWith(PRAEFIX) && Base64.getUrlDecoder().decode(text.removePrefix(PRAEFIX).take(4)).first().toInt() == VERSION
        }.getOrDefault(false)

        /** Liest den Text aus dem QR-Code. Alles, was nicht genau passt, wirft [Protokollfehler] mit [Fehlerart.UNGUELTIG]. */
        fun lesen(text: String): Kontaktcode {
            if (!text.startsWith(PRAEFIX)) throw Protokollfehler(Fehlerart.UNGUELTIG)
            val rest = text.removePrefix(PRAEFIX)
            if (rest.any { !(it.isLetterOrDigit() && it.code < 128) && it != '-' && it != '_' }) throw Protokollfehler(Fehlerart.UNGUELTIG)
            val bytes = try {
                Base64.getUrlDecoder().decode(rest)
            } catch (_: IllegalArgumentException) {
                throw Protokollfehler(Fehlerart.UNGUELTIG)
            }
            val leser = Leser(bytes)
            if (leser.byte() != VERSION) throw Protokollfehler(Fehlerart.UNGUELTIG)
            val server = leser.text(MAX_SERVER)
            val konto = leser.text(36)
            val name = leser.text(Inhalt.MAX_NAME)
            val identitaet = leser.roh(Inhalt.IDENTITAET)
            val profil = leser.roh(Inhalt.PROFIL)
            leser.ende()
            return try {
                Kontaktcode(server, konto, name, identitaet, profil)
            } catch (_: IllegalArgumentException) {
                throw Protokollfehler(Fehlerart.UNGUELTIG)
            }
        }
    }
}
