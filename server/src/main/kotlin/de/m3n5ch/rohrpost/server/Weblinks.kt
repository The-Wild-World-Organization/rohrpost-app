package de.m3n5ch.rohrpost.server

import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.header
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondRedirect
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.get

/**
 * Antippbare Links für Einladung und Kontakt (Paket „Einladung als Link“, `Weblink` im Kern):
 * `https://<server>/einladung#…` und `/kontakt#…`. Den Code hinter `#` schickt kein Browser her, der Server sieht
 * ihn nie. Mit installierter App öffnet Android den Link direkt in Rohrpost, wenn `/.well-known/assetlinks.json`
 * die Signatur der App nennt (App Link). Sonst zeigt der Browser diese feste Seite: „Rohrpost installieren“ und
 * „In Rohrpost öffnen“ (`link.js` reicht den Code nur an die App weiter). Alles fest, ohne Eingabewerte, ohne
 * Protokolleintrag, nichts von fremden Servern.
 */
object Weblinks {
    const val PAKET = "de.m3n5ch.rohrpost"

    /**
     * SHA-256 des Zertifikats, mit dem Google die App signiert (Play Console, App-Integrität, App-Signatur).
     * Öffentlich: Jeder kann ihn aus der App oder dieser Datei lesen. Leer heißt: kein App Link, die Links öffnen
     * dann die Seite mit „In Rohrpost öffnen“.
     */
    val FINGERABDRUECKE: List<String> = listOf()

    private val FINGERABDRUCK = Regex("([0-9A-F]{2}:){31}[0-9A-F]{2}")

    private fun datei(name: String): String =
        checkNotNull(Weblinks::class.java.getResourceAsStream("/web/$name")) { "Datei fehlt" }.use { String(it.readBytes(), Charsets.UTF_8) }

    internal val seite: String by lazy { datei("link.html") }
    internal val skript: String by lazy { datei("link.js") }
    internal val stil: String by lazy { datei("link.css") }
    internal val hilfestil: String by lazy { datei("hilfe.css") }

    /** Nunito (SIL OFL 1.1) für die Infoseite, dieselbe Datei wie in der App (Gradle legt sie nach `web/`). */
    internal val schrift: ByteArray by lazy {
        checkNotNull(Weblinks::class.java.getResourceAsStream("/web/nunito.ttf")) { "Datei fehlt" }.use { it.readBytes() }
    }

    /** `/.well-known/assetlinks.json` für [fingerabdruecke], `null` ohne. */
    internal fun assetlinks(fingerabdruecke: List<String>): String? {
        if (fingerabdruecke.isEmpty()) return null
        require(fingerabdruecke.all(FINGERABDRUCK::matches)) { "Fingerabdruck ungültig" }
        val liste = fingerabdruecke.joinToString(",") { "\"$it\"" }
        return "[{\"relation\":[\"delegate_permission/common.handle_all_urls\"]," +
            "\"target\":{\"namespace\":\"android_app\",\"package_name\":\"$PAKET\",\"sha256_cert_fingerprints\":[$liste]}}]"
    }
}

private fun ApplicationCall.festeKoepfe(dauer: Int = 300) {
    response.header("Content-Security-Policy", CSP_KOPF)
    response.header("Referrer-Policy", "no-referrer")
    response.header("X-Content-Type-Options", "nosniff")
    response.header(HttpHeaders.CacheControl, "public, max-age=$dauer")
}

private suspend fun ApplicationCall.fest(text: String, art: ContentType) {
    festeKoepfe()
    respondText(text, art, HttpStatusCode.OK)
}

/** Inhaltsregeln der Seite: nur eigene Dateien, kein Rahmen, kein Formular, keine Verbindungen. */
private const val CSP_KOPF = "default-src 'none'; script-src 'self'; style-src 'self'; font-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'"

/** Die Wege für die antippbaren Links und die Infoseite, außerhalb von `/v1`, ohne Anmeldung. */
internal fun Route.weblinks(fingerabdruecke: List<String>, betreiber: List<String>? = null) {
    val assetlinks = Weblinks.assetlinks(fingerabdruecke)
    // Gleich beim Start lesen: Eine kaputte CHANGELOG.md oder Themenseite hält den Server an, statt /hilfe mit 500 zu beantworten.
    val hilfe = Hilfe.start
    val hilfeseiten = Hilfe.seiten
    val hilfestil = Weblinks.hilfestil
    val schrift = Weblinks.schrift
    val html = ContentType.Text.Html.withParameter("charset", "utf-8")
    get("/einladung") { call.fest(Weblinks.seite, html) }
    get("/kontakt") { call.fest(Weblinks.seite, html) }
    // Anleitung und Neuigkeiten (Hilfe.kt), die App verlinkt sie aus dem Menü.
    get("/hilfe") { call.fest(hilfe, html) }
    get("/hilfe/{thema}") {
        val seite = hilfeseiten[call.parameters["thema"]]
        if (seite == null) call.respondText("", status = HttpStatusCode.NotFound) else call.fest(seite, html)
    }
    // Datenschutzerklärung und Konto löschen für Google Play (Rechtliches.kt), die App verlinkt beide.
    val datenschutz = Rechtliches.datenschutz(betreiber)
    val kontoLoeschen = Rechtliches.kontoLoeschen(betreiber)
    val regeln = Rechtliches.regeln(betreiber)
    get("/datenschutz") { call.fest(datenschutz, html) }
    get("/konto-loeschen") { call.fest(kontoLoeschen, html) }
    // Regeln und Melden für den Microsoft Store, die PC-App verlinkt sie.
    get("/regeln") { call.fest(regeln, html) }
    // Wer nur die Adresse des Servers eintippt, landet auf der Infoseite statt auf einer leeren 404 (vorübergehend, 302).
    get("/") {
        // Nicht zwischenspeichern, damit sich das Ziel jederzeit ändern lässt.
        call.festeKoepfe(dauer = 0)
        call.respondRedirect("/hilfe", permanent = false)
    }
    get("/link.js") { call.fest(Weblinks.skript, ContentType.Text.JavaScript.withParameter("charset", "utf-8")) }
    get("/link.css") { call.fest(Weblinks.stil, ContentType.Text.CSS.withParameter("charset", "utf-8")) }
    get("/hilfe.css") { call.fest(hilfestil, ContentType.Text.CSS.withParameter("charset", "utf-8")) }
    get("/nunito.ttf") {
        // Die Schrift ändert sich nur mit einem neuen Bau, also einen Tag im Zwischenspeicher statt 5 Minuten.
        call.festeKoepfe(dauer = 86_400)
        call.respondBytes(schrift, ContentType("font", "ttf"), HttpStatusCode.OK)
    }
    get("/.well-known/assetlinks.json") {
        if (assetlinks == null) {
            call.respondText("", status = HttpStatusCode.NotFound)
        } else {
            call.response.header("X-Content-Type-Options", "nosniff")
            call.respondText(assetlinks, ContentType.Application.Json, HttpStatusCode.OK)
        }
    }
}
