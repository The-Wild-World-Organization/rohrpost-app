package de.m3n5ch.rohrpost.server

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.Path
import java.security.KeyFactory
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.PKCS8EncodedKeySpec
import java.time.Duration
import java.util.Base64

enum class Pushergebnis { GESENDET, TOKEN_UNGUELTIG, FEHLER }

/** Weckt ein Gerät über Google-Push. Die Daten sind nur Chiffretext und Kennungen (AGENTS.md, Regel 6). */
fun interface Pusher {
    /** [dringend]: hohe Priorität (weckt sofort), sonst normale (Android stellt im Ruhemodus gesammelt zu). */
    suspend fun senden(token: String, daten: Map<String, String>, dringend: Boolean): Pushergebnis
}

/** Ohne Dienstkonto gibt es keinen Push, die Geräte holen dann nur über den Websocket ab. */
object KeinPush : Pusher {
    override suspend fun senden(token: String, daten: Map<String, String>, dringend: Boolean) = Pushergebnis.FEHLER
}

/**
 * Firebase Cloud Messaging über die HTTP-v1-Schnittstelle, ohne das Admin-SDK von Firebase: Das Zugriffstoken
 * holt sich der Server mit einem JWT, das er mit dem Schlüssel des Dienstkontos signiert (RS256 aus
 * `java.security`, OAuth 2.0 für Dienstkonten nach RFC 7523). Ziele sind nur `token_uri` des Dienstkontos
 * (oauth2.googleapis.com) und fcm.googleapis.com.
 *
 * Der Schlüssel des Dienstkontos bleibt im Speicher dieses Objekts, er erscheint in keinem Log und keiner Meldung.
 * Die Datei liegt nur auf dem Server, nie im Repo.
 */
class Fcm private constructor(
    private val projekt: String,
    private val email: String,
    private val schluesselId: String,
    private val schluessel: PrivateKey,
    private val tokenAdresse: String,
    private val fcmAdresse: String = "https://fcm.googleapis.com",
    private val uhr: () -> Long = System::currentTimeMillis,
) : Pusher {
    private val http = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(10))
        .followRedirects(HttpClient.Redirect.NEVER)
        .build()

    @Volatile private var zugriff: Pair<String, Long>? = null

    override suspend fun senden(token: String, daten: Map<String, String>, dringend: Boolean): Pushergebnis {
        val koerper = nachricht(token, daten, dringend).toString()
        val stufe = if (dringend) "hoch" else "normal"
        repeat(VERSUCHE) { versuch ->
            val antwort = try {
                val anfrage = HttpRequest.newBuilder(URI.create("$fcmAdresse/v1/projects/$projekt/messages:send"))
                    .timeout(Duration.ofSeconds(15))
                    .header("Authorization", "Bearer ${zugriffstoken()}")
                    .header("Content-Type", "application/json; charset=UTF-8")
                    .POST(HttpRequest.BodyPublishers.ofString(koerper))
                    .build()
                http.send(anfrage, HttpResponse.BodyHandlers.ofString())
            } catch (e: Zugriffsfehler) {
                Protokoll.fehler("Zugriffstoken für FCM abgelehnt (${e.grund}), Versuch ${versuch + 1}")
                null
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Protokoll.fehler("FCM nicht erreichbar, Versuch ${versuch + 1}", e)
                null
            }
            val code = antwort?.statusCode()
            if (antwort != null && code != 200) {
                Protokoll.fehler("FCM antwortet HTTP $code (${fehlerwort(antwort.body())}), Versuch ${versuch + 1}")
            }
            when {
                antwort == null -> Unit
                code == 200 -> {
                    Protokoll.info("Push an FCM übergeben ($stufe)")
                    return Pushergebnis.GESENDET
                }
                // UNREGISTERED (404) oder ein kaputtes Token (400): Das Gerät meldet beim nächsten Start ein neues
                code == 404 || code == 400 -> return Pushergebnis.TOKEN_UNGUELTIG
                code == 401 -> zugriff = null
                code == 429 || code!! >= 500 -> Unit
                else -> return Pushergebnis.FEHLER
            }
            if (versuch < VERSUCHE - 1) kotlinx.coroutines.delay(500L shl versuch)
        }
        return Pushergebnis.FEHLER
    }

    /** Zugriffstoken für FCM, eine Stunde gültig, nach 50 Minuten neu. */
    private fun zugriffstoken(): String {
        zugriff?.let { (token, bis) -> if (uhr() < bis) return token }
        val jwt = jwt(email, schluesselId, schluessel, tokenAdresse, uhr() / 1000)
        val koerper = "grant_type=" + URLEncoder.encode("urn:ietf:params:oauth:grant-type:jwt-bearer", Charsets.UTF_8) +
            "&assertion=" + jwt
        val anfrage = HttpRequest.newBuilder(URI.create(tokenAdresse))
            .timeout(Duration.ofSeconds(15))
            .header("Content-Type", "application/x-www-form-urlencoded")
            .POST(HttpRequest.BodyPublishers.ofString(koerper))
            .build()
        val antwort = http.send(anfrage, HttpResponse.BodyHandlers.ofString())
        if (antwort.statusCode() != 200) throw Zugriffsfehler("HTTP ${antwort.statusCode()} ${oauthWort(antwort.body())}")
        val token = json.parseToJsonElement(antwort.body()).jsonObject["access_token"]?.jsonPrimitive?.content
            ?: error("Zugriffstoken fehlt")
        zugriff = token to uhr() + 50 * 60 * 1000
        return token
    }

    override fun toString(): String = "Fcm"

    /** Google hat das JWT nicht gegen ein Zugriffstoken getauscht. [grund] ist nur HTTP-Code und ein festes Wort. */
    private class Zugriffsfehler(val grund: String) : Exception() {
        override val message: String get() = "Zugriffstoken abgelehnt"
    }

    companion object {
        private const val VERSUCHE = 3

        /** Fehlerwörter von FCM (FcmError und google.rpc.Code), nur diese kommen ins Protokoll. */
        private val FCM_WOERTER = setOf(
            "UNSPECIFIED_ERROR", "INVALID_ARGUMENT", "UNREGISTERED", "SENDER_ID_MISMATCH", "QUOTA_EXCEEDED", "UNAVAILABLE",
            "INTERNAL", "THIRD_PARTY_AUTH_ERROR", "PERMISSION_DENIED", "UNAUTHENTICATED", "NOT_FOUND", "RESOURCE_EXHAUSTED",
            "FAILED_PRECONDITION", "DEADLINE_EXCEEDED",
        )

        /** Fehlerwörter von OAuth 2.0 (RFC 6749, 5.2), nur diese kommen ins Protokoll. */
        private val OAUTH_WOERTER = setOf("invalid_request", "invalid_client", "invalid_grant", "unauthorized_client", "unsupported_grant_type", "invalid_scope")

        /**
         * Das genaueste Fehlerwort einer Antwort von FCM: `errorCode` aus den Details (etwa SENDER_ID_MISMATCH),
         * sonst `status`. Nur Wörter aus [FCM_WOERTER], sonst „unbekannt“: Die Antwort kann Kennungen enthalten.
         */
        internal fun fehlerwort(koerper: String): String {
            val fehler = runCatching { json.parseToJsonElement(koerper).jsonObject["error"]?.jsonObject }.getOrNull() ?: return "unbekannt"
            val details = runCatching {
                (fehler["details"] as? kotlinx.serialization.json.JsonArray)?.mapNotNull { (it as? JsonObject)?.get("errorCode")?.jsonPrimitive?.content }
            }.getOrNull().orEmpty()
            val status = runCatching { fehler["status"]?.jsonPrimitive?.content }.getOrNull()
            return (details + listOfNotNull(status)).firstOrNull { it in FCM_WOERTER } ?: "unbekannt"
        }

        internal fun oauthWort(koerper: String): String =
            runCatching { json.parseToJsonElement(koerper).jsonObject["error"]?.jsonPrimitive?.content }.getOrNull()
                ?.takeIf { it in OAUTH_WOERTER } ?: "unbekannt"
        const val BEREICH = "https://www.googleapis.com/auth/firebase.messaging"

        /** Liest die JSON-Datei des Dienstkontos. Fehler nennen nie den Inhalt. */
        fun aus(datei: Path, uhr: () -> Long = System::currentTimeMillis): Fcm {
            val daten = runCatching { json.parseToJsonElement(Files.readString(datei)).jsonObject }.getOrNull()
                ?: error("Dienstkonto für FCM nicht lesbar")
            fun feld(name: String) = daten[name]?.jsonPrimitive?.content ?: error("Dienstkonto für FCM unvollständig")
            check(feld("type") == "service_account") { "Datei ist kein Dienstkonto" }
            val tokenAdresse = feld("token_uri")
            check(tokenAdresse == "https://oauth2.googleapis.com/token") { "token_uri des Dienstkontos ist unerwartet" }
            return Fcm(feld("project_id"), feld("client_email"), feld("private_key_id"), privaterSchluessel(feld("private_key")), tokenAdresse, uhr = uhr)
        }

        internal fun privaterSchluessel(pem: String): PrivateKey {
            val rein = pem.replace("-----BEGIN PRIVATE KEY-----", "").replace("-----END PRIVATE KEY-----", "").filterNot { it.isWhitespace() }
            val bytes = runCatching { Base64.getDecoder().decode(rein) }.getOrNull() ?: error("Schlüssel des Dienstkontos nicht lesbar")
            return KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(bytes))
        }

        /** JWT für den Tausch gegen ein Zugriffstoken (RS256, eine Stunde gültig). */
        internal fun jwt(email: String, schluesselId: String, schluessel: PrivateKey, ziel: String, sekunden: Long): String {
            val b64 = Base64.getUrlEncoder().withoutPadding()
            val kopf = buildJsonObject {
                put("alg", "RS256")
                put("typ", "JWT")
                put("kid", schluesselId)
            }
            val inhalt = buildJsonObject {
                put("iss", email)
                put("scope", BEREICH)
                put("aud", ziel)
                put("iat", sekunden)
                put("exp", sekunden + 3600)
            }
            val zuSignieren = b64.encodeToString(kopf.toString().toByteArray()) + "." + b64.encodeToString(inhalt.toString().toByteArray())
            val signatur = Signature.getInstance("SHA256withRSA").run {
                initSign(schluessel)
                update(zuSignieren.toByteArray())
                sign()
            }
            return zuSignieren + "." + b64.encodeToString(signatur)
        }

        /**
         * Nachricht für FCM: nur Daten (keine Anzeige durch Android, die App entscheidet) und 28 Tage Lebensdauer.
         * Hohe Priorität nur für [dringend] (Text und Anhang an andere), damit Android die App auch im Ruhemodus
         * sofort weckt. Bestätigungen und Kopien an eigene Geräte zeigen keine Benachrichtigung. Mit hoher
         * Priorität würde Android die App dafür zurückstufen (FCM: „deprioritized“), auch für echte Nachrichten.
         */
        internal fun nachricht(token: String, daten: Map<String, String>, dringend: Boolean): JsonObject = buildJsonObject {
            putJsonObject("message") {
                // FCM stellt auf die Firebase Installation ID um, die App meldet seit M5c die FID (`fid`). Ein altes
                // Registrierungstoken (mit Doppelpunkt, aus onNewToken) geht als `token`, FIDs haben keinen.
                put(if (':' in token) "token" else "fid", token)
                put("data", JsonObject(daten.mapValues { JsonPrimitive(it.value) }))
                putJsonObject("android") {
                    put("priority", if (dringend) "HIGH" else "NORMAL")
                    put("ttl", "2419200s")
                }
            }
        }
    }
}
