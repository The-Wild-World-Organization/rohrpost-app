package de.m3n5ch.rohrpost.kern

import java.util.UUID

/**
 * Ein Gerät eines Kontos: [konto] ist die Kennung des Kontos (UUID in Kleinbuchstaben, vergibt der Server),
 * [geraet] die Nummer des Geräts in diesem Konto (1 bis 127, wie bei libsignal). Kennungen sind keine
 * Geheimnisse, aber persönliche Daten: Sie gehören trotzdem nicht in Logs des Servers (AGENTS.md, Regel 4).
 */
data class Geraeteadresse(val konto: String, val geraet: Int) {
    init {
        require(istKonto(konto)) { "Kontokennung ist keine UUID" }
        require(geraet in 1..127) { "Gerätenummer außerhalb von 1 bis 127" }
    }

    /** Ohne Kennung (Prüfung M10a): Eine Adresse in einer Meldung oder einem Absturzbericht verrät kein Konto. */
    override fun toString(): String = "Geraeteadresse"

    internal companion object {
        fun istKonto(konto: String): Boolean =
            konto.length == 36 && runCatching { UUID.fromString(konto).toString() == konto }.getOrDefault(false)
    }
}
