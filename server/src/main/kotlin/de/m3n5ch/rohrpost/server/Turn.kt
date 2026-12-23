package de.m3n5ch.rohrpost.server

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration

/** Holt kurzlebige Zugangsdaten für den Vermittlungsknoten (seit M9a). `null`, wenn es gerade nicht geht. */
fun interface Turnquelle {
    suspend fun holen(): Turn?
}

/**
 * Cloudflare Realtime TURN (Entscheidung des Eigentümers vom 07.12.2026, AGENTS.md Regel 6): Der Server fragt mit
 * dem API-Token eines TURN-Schlüssels bei `rtc.live.cloudflare.com` kurzlebige Zugangsdaten an
 * (`POST /v1/turn/keys/<Schlüssel>/credentials/generate-ice-servers`) und gibt sie an das Handy weiter. Schlüssel und
 * Token stehen nur in der Datei `ROHRPOST_TURN_DATEI` (siehe [lesen]) und in keinem Log, keiner Meldung und keiner
 * Antwort. Ziel ist nur diese eine Adresse, ohne Weiterleitungen.
 */
class CloudflareTurn internal constructor(
    private val schluessel: String,
    private val token: String,
    private val adresse: String = ADRESSE,
    private val uhr: () -> Long = System::currentTimeMillis,
) : Turnquelle {
    private val http = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(10))
        .followRedirects(HttpClient.Redirect.NEVER)
        .build()

    override suspend fun holen(): Turn? {
        val anfrage = HttpRequest.newBuilder(URI.create("$adresse/v1/turn/keys/$schluessel/credentials/generate-ice-servers"))
            .timeout(Duration.ofSeconds(10))
            .header("Authorization", "Bearer $token")
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString("""{"ttl":${TTL_S}}"""))
            .build()
        val beginn = uhr()
        val antwort = withContext(Dispatchers.IO) { runCatching { http.send(anfrage, HttpResponse.BodyHandlers.ofString()) }.getOrNull() } ?: return null
        if (antwort.statusCode() !in 200..201 || antwort.body().length > ANTWORT_MAX) return null
        val server = runCatching { auswerten(antwort.body()) }.getOrNull() ?: return null
        if (server.isEmpty()) return null
        // Etwas Abstand, damit das Handy nie Daten bekommt, die Cloudflare schon nicht mehr annimmt.
        return Turn(server, beginn + TTL_S * 1000L - SPIELRAUM_MS)
    }

    override fun toString(): String = "CloudflareTurn"

    companion object {
        internal const val ADRESSE = "https://rtc.live.cloudflare.com"

        /**
         * Gültigkeit der Zugangsdaten: kurz, aber länger als jeder Anruf, denn Cloudflare rät, sie länger gelten zu
         * lassen als die Nutzung dauert. Die App holt sie je Anruf und merkt sie sich höchstens zwei Stunden.
         */
        const val TTL_S = 8 * 60 * 60
        private const val SPIELRAUM_MS = 60_000L
        private const val ANTWORT_MAX = 16 * 1024
        private const val WERT_MAX = 512
        private const val ADRESSEN_MAX = 16
        private val SCHLUESSEL = Regex("[A-Za-z0-9_-]{8,128}")
        private val TOKEN = Regex("[A-Za-z0-9._~+/=-]{20,512}")

        /** Nur `stun:`, `turn:` und `turns:` mit Rechnernamen, Port und Transport, nichts anderes geht ans Handy. */
        private val ADRESSE_ICE = Regex("(stun|turn|turns):[A-Za-z0-9.-]{1,253}(:[0-9]{1,5})?(\\?transport=(udp|tcp))?")

        /**
         * Liest die Datei aus `ROHRPOST_TURN_DATEI`: zwei Zeilen `schluessel=<ID des TURN-Schlüssels>` und
         * `token=<API-Token des TURN-Schlüssels>`, wie Cloudflare sie beim Anlegen des Schlüssels zeigt. Leere
         * Zeilen und Zeilen mit `#` vorn zählen nicht. Wirft ohne Inhalt in der Meldung.
         */
        fun lesen(text: String): CloudflareTurn {
            val werte = text.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
                .associate { zeile -> zeile.substringBefore('=').trim() to zeile.substringAfter('=', "").trim() }
            val schluessel = werte["schluessel"]?.takeIf { SCHLUESSEL.matches(it) }
            val token = werte["token"]?.takeIf { TOKEN.matches(it) }
            require(schluessel != null && token != null && werte.size == 2) { "TURN-Datei ungültig" }
            return CloudflareTurn(schluessel, token)
        }

        fun aus(pfad: Path): CloudflareTurn = lesen(Files.readString(pfad))

        /** Die ICE-Server aus der Antwort von Cloudflare, nur was zu WebRTC passt. */
        internal fun auswerten(text: String): List<Iceserver> {
            val liste = json.parseToJsonElement(text) as JsonObject
            val eintraege = liste["iceServers"] as JsonArray
            return eintraege.mapNotNull { e ->
                val o = e as JsonObject
                // `urls` darf wie bei WebRTC eine Adresse oder eine Liste sein.
                val urls = when (val u = o["urls"]) {
                    is JsonPrimitive -> listOfNotNull(u.contentOrNull)
                    is JsonArray -> u.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                    else -> emptyList()
                }.filter { ADRESSE_ICE.matches(it) }.take(ADRESSEN_MAX)
                val benutzer = (o["username"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.length <= WERT_MAX }
                val kennwort = (o["credential"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.length <= WERT_MAX }
                val turn = urls.any { it.startsWith("turn") }
                when {
                    urls.isEmpty() -> null
                    // TURN geht nur mit Zugangsdaten, STUN braucht keine.
                    turn && (benutzer == null || kennwort == null) -> null
                    turn -> Iceserver(urls, benutzer, kennwort)
                    else -> Iceserver(urls)
                }
            }
        }
    }
}

/**
 * Höchstens [anzahl] Abrufe je Gerät in [fensterMs] (seit M9a), damit ein Gerät nicht unbegrenzt Zugangsdaten bei
 * Cloudflare holen lässt. Nur im Arbeitsspeicher.
 */
internal class Turnbremse(private val anzahl: Int = 30, private val fensterMs: Long = 60L * 60 * 1000, private val uhr: () -> Long) {
    private val abrufe = HashMap<String, ArrayDeque<Long>>()

    @Synchronized
    fun erlaubt(konto: String, geraet: Int): Boolean {
        val jetzt = uhr()
        abrufe.values.forEach { d -> while (d.isNotEmpty() && jetzt - d.first() >= fensterMs) d.removeFirst() }
        abrufe.values.removeAll { it.isEmpty() }
        val liste = abrufe.getOrPut("$konto.$geraet") { ArrayDeque() }
        if (liste.size >= anzahl) return false
        liste.addLast(jetzt)
        return true
    }
}
