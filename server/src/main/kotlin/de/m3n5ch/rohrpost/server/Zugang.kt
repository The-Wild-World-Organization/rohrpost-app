package de.m3n5ch.rohrpost.server

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID

/**
 * Anmeldung eines Geräts: HTTP Basic mit `<konto>.<gerät>` als Name und dem Zugang (32 Zufallsbytes,
 * Base64url ohne Auffüllung) als Kennwort. Den Zugang erzeugt das Gerät selbst, der Server speichert nur
 * SHA-256 davon. Nur über HTTPS (Cloudflare-Tunnel), der Server selbst bindet an `127.0.0.1`.
 */
object Zugang {
    const val LAENGE = 32
    private val zufall = SecureRandom()

    fun zufall(laenge: Int = LAENGE): ByteArray = ByteArray(laenge).also { zufall.nextBytes(it) }

    /** Liest die Kopfzeile `Authorization`. `null` bei allem, was nicht genau passt. */
    fun lesen(kopfzeile: String?): Pair<Absender, ByteArray>? {
        if (kopfzeile == null || !kopfzeile.startsWith("Basic ") || kopfzeile.length > 512) return null
        val text = runCatching { String(Base64.getDecoder().decode(kopfzeile.substring(6).trim()), Charsets.UTF_8) }.getOrNull() ?: return null
        val name = text.substringBefore(':', "")
        val kennwort = text.substringAfter(':', "")
        val konto = name.substringBefore('.', "")
        val geraet = name.substringAfter('.', "").toIntOrNull() ?: return null
        if (!istKonto(konto) || geraet !in 1..127) return null
        val zugang = base64url(kennwort) ?: return null
        if (zugang.size != LAENGE) return null
        return Absender(konto, geraet) to zugang
    }

    fun kopfzeile(konto: String, geraet: Int, zugang: ByteArray): String {
        val text = "$konto.$geraet:" + Base64.getUrlEncoder().withoutPadding().encodeToString(zugang)
        return "Basic " + Base64.getEncoder().encodeToString(text.toByteArray(Charsets.UTF_8))
    }

    fun base64url(text: String): ByteArray? = runCatching { Base64.getUrlDecoder().decode(text) }.getOrNull()

    fun istKonto(text: String): Boolean =
        text.length == 36 && runCatching { UUID.fromString(text).toString() == text }.getOrDefault(false)

    /** Vergleich in konstanter Zeit über SHA-256, auch bei verschiedenen Längen. */
    fun gleich(a: ByteArray, b: ByteArray): Boolean = MessageDigest.isEqual(Speicher.sha256(a), Speicher.sha256(b))
}
