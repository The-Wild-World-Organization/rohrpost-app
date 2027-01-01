package de.m3n5ch.rohrpost.server

import kotlinx.serialization.Serializable
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.time.Instant

/**
 * Patchnotes-Feed: Die CI eines Projekts meldet nach einem Live-Deploy ihre Patchnotes (`POST /v1/feed`, Token je
 * Projekt), die App holt sie auf Wunsch (`GET /v1/feed`, angemeldet). Alles hier ist öffentlich gedacht, nie
 * Nachrichteninhalt. Die Token kennt der Server nur als SHA-256, die Zuordnung steht in `ROHRPOST_FEED_DATEI`.
 */
internal object Feed {
    const val TITEL_MAX = 200
    const val PUNKT_MAX = 600
    const val PUNKTE_JE_GRUPPE = 20
    const val BEHALTEN = 500
    const val SEITE_MAX = 100
    const val SEITE_STANDARD = 50
    const val TOKEN_MIN = 32
    const val TOKEN_MAX = 200

    private val PROJEKT = Regex("[\\p{L}\\p{N}][\\p{L}\\p{N} _.\\-]{0,38}[\\p{L}\\p{N}]")
    private val VERSION = Regex("[0-9A-Za-z][0-9A-Za-z._+\\-]{0,39}")
    private val HEX = Regex("[0-9a-f]{64}")

    /**
     * Liest die Feed-Datei: je Zeile `<SHA-256 des Tokens in Hex> <Projektname>`, Leerzeilen und `#` übergangen.
     * `null`, wenn eine Zeile nicht passt (dann bleibt der Feed zu).
     */
    fun lesen(pfad: Path, schlecht: (Int) -> Unit = {}): Map<String, String>? =
        runCatching { aus(Files.readAllLines(pfad), schlecht) }.getOrNull()

    fun aus(zeilen: List<String>, schlecht: (Int) -> Unit = {}): Map<String, String>? {
        val karte = LinkedHashMap<String, String>()
        for ((nummer, roh) in zeilen.withIndex()) {
            val zeile = roh.trim()
            if (zeile.isEmpty() || zeile.startsWith("#")) continue
            val hash = zeile.substringBefore(' ').lowercase()
            val projekt = zeile.substringAfter(' ', "").trim()
            if (!HEX.matches(hash) || !PROJEKT.matches(projekt) || karte.put(hash, projekt) != null) {
                schlecht(nummer + 1)
                return null
            }
        }
        return karte.takeIf { it.isNotEmpty() }
    }

    /** Projektname zum Token, `null` bei unbekanntem Token. Vergleich in gleichbleibender Zeit. */
    fun projektZu(token: String, tokens: Map<String, String>): String? {
        if (token.length !in TOKEN_MIN..TOKEN_MAX) return null
        val hash = MessageDigest.getInstance("SHA-256").digest(token.toByteArray()).hex()
        var treffer: String? = null
        for ((h, p) in tokens) if (MessageDigest.isEqual(h.toByteArray(), hash.toByteArray())) treffer = p
        return treffer
    }

    fun bearer(kopf: String?): String? = kopf?.takeIf { it.startsWith("Bearer ") }?.removePrefix("Bearer ")?.trim()

    /** Prüft und bereinigt eine Meldung. `null`, wenn sie nicht passt. */
    fun pruefen(projekt: String, m: FeedMeldung): Neuigkeit? {
        if (!m.projekt.equals(projekt, ignoreCase = true)) return null
        if (!VERSION.matches(m.version)) return null
        val titel = m.titel.trim()
        if (titel.isEmpty() || titel.length > TITEL_MAX) return null
        val zeit = runCatching { Instant.parse(m.zeit).toEpochMilli() }.getOrNull() ?: return null
        val gruppen = listOf(m.neu, m.besser, m.behoben).map { liste ->
            if (liste.size > PUNKTE_JE_GRUPPE) return null
            liste.map { it.trim() }.onEach { if (it.isEmpty() || it.length > PUNKT_MAX) return null }
        }
        if (gruppen.all { it.isEmpty() }) return null
        return Neuigkeit(0, projekt, m.version, titel, zeit, gruppen[0], gruppen[1], gruppen[2])
    }

    private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }
}

/** Meldung der CI: `POST /v1/feed`. Zeit als ISO-8601 in UTC, etwa `2026-12-14T09:12:00Z`. */
@Serializable
internal class FeedMeldung(
    val projekt: String,
    val version: String,
    val titel: String,
    val zeit: String,
    val neu: List<String> = emptyList(),
    val besser: List<String> = emptyList(),
    val behoben: List<String> = emptyList(),
)

class Neuigkeit(
    val nummer: Long,
    val projekt: String,
    val version: String,
    val titel: String,
    val zeit: Long,
    val neu: List<String>,
    val besser: List<String>,
    val behoben: List<String>,
)

@Serializable
internal class FeedEintrag(
    val nummer: Long,
    val projekt: String,
    val version: String,
    val titel: String,
    val zeit: String,
    val neu: List<String>,
    val besser: List<String>,
    val behoben: List<String>,
)

/** Antwort von `GET /v1/feed`: neueste zuerst, dazu alle Projekte mit Einträgen für das Dropdown der App. */
@Serializable
internal class FeedAntwort(val eintraege: List<FeedEintrag>, val projekte: List<String>)
