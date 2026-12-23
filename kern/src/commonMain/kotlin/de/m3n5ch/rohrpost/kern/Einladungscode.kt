package de.m3n5ch.rohrpost.kern

import java.util.Base64

/**
 * Was der QR-Code einer Einladung trägt (seit M5): Serveradresse, die 32 Bytes der Einladung, das Konto des
 * Einladenden und den Namen, mit dem er sich zeigt. Das neue Handy braucht sonst nichts, Mia tippt nichts.
 *
 * Seit dem Paket „Schlüssel prüfen“ (Befund M1 aus M10a) dazu der [identitaet]sschlüssel des Einladenden
 * (33 Bytes, wie libsignal ihn serialisiert) und ein [beleg] (32 Zufallsbytes). Weil Mia den QR-Code von
 * Angesicht zu Angesicht vom Handy des Eigentümers scannt, nimmt ihr Handy für den Eigentümer nur diesen Schlüssel an und gilt
 * ihn als geprüft. Den Beleg schickt es verschlüsselt für genau diesen Schlüssel in seiner Vorstellung zurück.
 * Anders als die Einladung, die das neue Handy dem Server zeigt, um das Konto anzulegen, sieht der Server den
 * Beleg nie. Kommt er beim Eigentümer an, kann ihn nur das Handy geschickt haben, das den QR-Code gescannt hat, und
 * auf dem Handy des Eigentümers gilt dessen Schlüssel ebenfalls als geprüft. Keine neue Krypto: Der Beleg ist ein Zufallswert,
 * geschützt wird er von der Sitzung aus libsignal.
 *
 * Eigenes Format, als Text `rohrpost:` und Base64url ohne Auffüllung über
 * `04 ‖ text(server) ‖ einladung(32) ‖ text(konto) ‖ text(name) ‖ identität(33) ‖ beleg(32)` (Texte mit Länge
 * in 4 Bytes, wie in `Bytes.kt`). Für eine Ersatzeinladung ([ersatz], ein neues Handy für ein vorhandenes Konto,
 * seit M7b) steht `05` vorn, der Rest ist gleich. Daran erkennt das neue Handy, dass es nach dem
 * Wiederherstellungscode fragen muss. Die Formate ohne Schlüssel (`01`, `02`) liest es nicht mehr. Einladung
 * und Beleg sind Geheimnisse, bis sie benutzt sind: `toString()` zeigt sie nie.
 */
class Einladungscode(
    val server: String,
    einladung: ByteArray,
    val konto: String,
    val name: String,
    identitaet: ByteArray,
    beleg: ByteArray,
    val ersatz: Boolean = false,
) {
    private val einladungBytes = einladung.copyOf()
    private val identitaetBytes = identitaet.copyOf()
    private val belegBytes = beleg.copyOf()

    val einladung: ByteArray get() = einladungBytes.copyOf()
    val identitaet: ByteArray get() = identitaetBytes.copyOf()
    val beleg: ByteArray get() = belegBytes.copyOf()

    init {
        require(Postamt.serveradresse(server)?.toString()?.removeSuffix("/") == server) { "Serveradresse ungültig" }
        require(einladungBytes.size == EINLADUNG) { "Einladung muss 32 Bytes haben" }
        require(Geraeteadresse.istKonto(konto)) { "Konto ist keine UUID" }
        require(name.encodeToByteArray().size <= Inhalt.MAX_NAME) { "Name zu lang" }
        require(identitaetBytes.size == Inhalt.IDENTITAET) { "Identitätsschlüssel muss 33 Bytes haben" }
        require(belegBytes.size == BELEG) { "Beleg muss 32 Bytes haben" }
    }

    fun zuText(): String {
        val bytes = Schreiber().byte(if (ersatz) VERSION_ERSATZ else VERSION).text(server).roh(einladungBytes).text(konto).text(name)
            .roh(identitaetBytes).roh(belegBytes).fertig()
        return PRAEFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    override fun toString(): String = "Einladungscode"

    companion object {
        const val EINLADUNG = 32
        const val BELEG = 32
        private const val VERSION = 4
        private const val VERSION_ERSATZ = 5
        private const val PRAEFIX = "rohrpost:"
        private const val MAX_SERVER = 200

        /** Liest den Text aus dem QR-Code. Alles, was nicht genau passt, wirft [Protokollfehler] mit [Fehlerart.UNGUELTIG]. */
        fun lesen(text: String): Einladungscode {
            if (!text.startsWith(PRAEFIX)) throw Protokollfehler(Fehlerart.UNGUELTIG)
            val rest = text.removePrefix(PRAEFIX)
            if (rest.any { !(it.isLetterOrDigit() && it.code < 128) && it != '-' && it != '_' }) throw Protokollfehler(Fehlerart.UNGUELTIG)
            val bytes = try {
                Base64.getUrlDecoder().decode(rest)
            } catch (_: IllegalArgumentException) {
                throw Protokollfehler(Fehlerart.UNGUELTIG)
            }
            val leser = Leser(bytes)
            val ersatz = when (leser.byte()) {
                VERSION -> false
                VERSION_ERSATZ -> true
                else -> throw Protokollfehler(Fehlerart.UNGUELTIG)
            }
            val server = leser.text(MAX_SERVER)
            val einladung = leser.roh(EINLADUNG)
            val konto = leser.text(36)
            val name = leser.text(Inhalt.MAX_NAME)
            val identitaet = leser.roh(Inhalt.IDENTITAET)
            val beleg = leser.roh(BELEG)
            leser.ende()
            return try {
                Einladungscode(server, einladung, konto, name, identitaet, beleg, ersatz)
            } catch (_: IllegalArgumentException) {
                throw Protokollfehler(Fehlerart.UNGUELTIG)
            }
        }
    }
}
