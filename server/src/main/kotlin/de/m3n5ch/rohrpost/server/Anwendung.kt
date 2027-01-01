package de.m3n5ch.rohrpost.server

import de.m3n5ch.rohrpost.kern.Geraeteadresse
import de.m3n5ch.rohrpost.kern.Zertifikatsstelle
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.ApplicationCallPipeline
import io.ktor.server.application.call
import io.ktor.server.application.install
import io.ktor.server.request.contentLength
import io.ktor.server.request.receiveChannel
import io.ktor.server.response.respond
import io.ktor.server.response.respondFile
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.pingPeriod
import io.ktor.server.websocket.timeout
import io.ktor.server.websocket.webSocket
import io.ktor.utils.io.readBuffer
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.io.readByteArray
import kotlinx.serialization.encodeToString
import java.util.Base64
import io.ktor.server.plugins.origin
import java.security.MessageDigest
import kotlin.time.Duration.Companion.seconds

/** Alles, was die Wege des Servers brauchen. */
class Dienst(
    val speicher: Speicher,
    val zustellung: Zustellung,
    val anhaenge: Anhaenge,
    val waechter: Waechter,
    /** SHA-256 des Einrichtungscodes für das erste Konto, `null` schaltet das Einrichten ab. */
    val einrichtungscode: ByteArray?,
    val uhr: () -> Long = System::currentTimeMillis,
    /** Stellt Absenderzertifikate für Sealed Sender aus, `null` schaltet es ab (die Apps senden dann offen). */
    val zertifikate: Zertifikatsstelle? = null,
    /**
     * SHA-256 des Ersatzcodes (seit M7d): richtet das Konto des Eigentümers genau einmal auf einem neuen Handy
     * ein, `null` schaltet das ab.
     */
    val ersatzcode: ByteArray? = null,
    /** Zugangsdaten für den Vermittlungsknoten für Anrufe (seit M9a), `null`: kein `GET /v1/turn`. */
    val turn: Turnquelle? = null,
    /** Signaturen der App für `/.well-known/assetlinks.json` (Paket „Einladung als Link“), leer: kein App Link. */
    val appFingerabdruecke: List<String> = Weblinks.FINGERABDRUECKE,
    /**
     * Wer den Server betreibt, für `/datenschutz` und `/konto-loeschen` (Paket „Store-reif“): Zeilen aus der Datei
     * `ROHRPOST_BETREIBER_DATEI`, nie im Repo (Regel 7). `null`: Die Seiten sagen, dass die Angaben fehlen.
     */
    val betreiber: List<String>? = null,
    /** SHA-256 (Hex) der Feed-Token je Projekt aus `ROHRPOST_FEED_DATEI`, `null`/leer: niemand kann melden. */
    val feedtoken: Map<String, String>? = null,
) {
    internal val turnbremse = Turnbremse(uhr = uhr)

    /** Sperre nach falschem Mitmach-Wort (0.47), nur im Arbeitsspeicher. */
    internal val mitmachsperre = Mitmachsperre(uhr)

    /** Neue Kopplungen je Netzadresse, nur im Arbeitsspeicher. */
    internal val kopplungsbremse = Kopplungsbremse(uhr)

    /** Dieselbe Grenze für geöffnete Links zum Zurückholen eines Kontos, eigene Zählung. */
    internal val rueckholbremse = Kopplungsbremse(uhr)

    /** Gleichzeitige Abfragen mit `warten=ja`, nur im Arbeitsspeicher. */
    internal val wartebremse = Wartebremse(uhr)
}

/** Abbruch einer Anfrage mit festem Code und festem Wort, ohne Eingabewerte (AGENTS.md, Regel 4). */
internal class Abbruch(val code: HttpStatusCode, val wort: String) : RuntimeException(null, null, false, false)

private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { block() }

private suspend inline fun <reified T> ApplicationCall.antwort(wert: T, code: HttpStatusCode = HttpStatusCode.OK) =
    respondText(json.encodeToString(wert), ContentType.Application.Json, code)

private suspend fun ApplicationCall.koerper(hoechstens: Int): ByteArray {
    val bytes = receiveChannel().readBuffer(hoechstens.toLong() + 1).readByteArray()
    if (bytes.size > hoechstens) throw Abbruch(HttpStatusCode.PayloadTooLarge, "zu-gross")
    return bytes
}

private suspend inline fun <reified T> ApplicationCall.lesen(hoechstens: Int = 64 * 1024): T {
    val text = koerper(hoechstens).toString(Charsets.UTF_8)
    return try {
        json.decodeFromString<T>(text)
    } catch (_: Exception) {
        throw Abbruch(HttpStatusCode.BadRequest, "ungueltig")
    }
}

private fun pruefen(bedingung: Boolean) {
    if (!bedingung) throw Abbruch(HttpStatusCode.BadRequest, "ungueltig")
}

private suspend fun ApplicationCall.angemeldet(speicher: Speicher): Absender {
    val (absender, zugang) = Zugang.lesen(request.headers[HttpHeaders.Authorization])
        ?: throw Abbruch(HttpStatusCode.Unauthorized, "anmelden")
    if (!io { speicher.anmelden(absender.konto, absender.geraet, zugang) }) throw Abbruch(HttpStatusCode.Unauthorized, "anmelden")
    return absender
}

/**
 * Wie [angemeldet], aber nur für das Handy (Gerät 1). Was über das Konto entscheidet (löschen, koppeln, einladen, Anfragen,
 * Sicherung), darf ein gekoppelter PC nicht, sonst hätte jeder, der an ihm sitzt, das ganze Konto in der Hand.
 */
private suspend fun ApplicationCall.vomHandy(speicher: Speicher): Absender {
    val absender = angemeldet(speicher)
    if (absender.geraet != Speicher.HANDY) throw Abbruch(HttpStatusCode.Forbidden, "abgelehnt")
    return absender
}

private fun ApplicationCall.konto(name: String): String =
    parameters[name]?.takeIf { Zugang.istKonto(it) } ?: throw Abbruch(HttpStatusCode.BadRequest, "ungueltig")

private fun ApplicationCall.zahl(name: String, bereich: LongRange): Long =
    parameters[name]?.toLongOrNull()?.takeIf { it in bereich } ?: throw Abbruch(HttpStatusCode.BadRequest, "ungueltig")

private fun ApplicationCall.bytes(name: String, laenge: Int): ByteArray =
    parameters[name]?.let { Zugang.base64url(it) }?.takeIf { it.size == laenge } ?: throw Abbruch(HttpStatusCode.BadRequest, "ungueltig")

private fun ApplicationCall.pruefsumme(): String =
    parameters["pruefsumme"]?.takeIf { Anhaenge.istPruefsumme(it) } ?: throw Abbruch(HttpStatusCode.BadRequest, "ungueltig")

private val PUSH_TOKEN = Regex("[A-Za-z0-9_:\\-]{20,4096}")

/**
 * Nur `/health` für die Überwachung des Servers, auf einem eigenen Port, der nie in den Tunnel kommt
 * (`ROHRPOST_HEALTH_PORT`). Alles andere ist 404.
 */
fun Application.gesundheit(dienst: Dienst) {
    routing { health(dienst) }
}

private fun Route.health(dienst: Dienst) {
    get("/health") {
        val gesundheit = dienst.waechter.stand()
        val code = if (gesundheit.status == Gesundheit.Status.FEHLER) HttpStatusCode.ServiceUnavailable else HttpStatusCode.OK
        call.respondText(gesundheit.alsJson(), ContentType.Application.Json, code)
    }
}

/**
 * Alle Wege des Servers: die Schnittstelle Version 1 für die App (`docs/SERVER.md`) und, solange es keinen
 * eigenen Port dafür gibt (`mitHealth`), `/health` für die Überwachung.
 * Ohne Protokoll der Anfragen: Ktor schreibt hier nichts mit, und Fehler erscheinen nur mit festem Text.
 */
fun Application.rohrpost(dienst: Dienst, mitHealth: Boolean = true) {
    val speicher = dienst.speicher
    install(WebSockets) {
        pingPeriod = 20.seconds
        timeout = 15.seconds
        maxFrameSize = 64 * 1024
    }
    intercept(ApplicationCallPipeline.Plugins) {
        try {
            proceed()
        } catch (abbruch: Abbruch) {
            call.antwort(Fehler(abbruch.wort), abbruch.code)
        } catch (abbruch: CancellationException) {
            throw abbruch
        } catch (fehler: Throwable) {
            dienst.waechter.fehler()
            Protokoll.fehler("Anfrage gescheitert", fehler)
            call.antwort(Fehler("server"), HttpStatusCode.InternalServerError)
        }
    }
    routing {
        if (mitHealth) health(dienst)
        weblinks(dienst.appFingerabdruecke, dienst.betreiber)

        route("/v1") {
            // --- Konten und Einladungen ---------------------------------------------------------------------
            post("/konten") {
                val anfrage = call.lesen<KontoAnlegen>()
                pruefen(anfrage.zugang.size == Zugang.LAENGE && (anfrage.einladung == null) != (anfrage.einrichtungscode == null))
                val jetzt = dienst.uhr()
                val ergebnis = if (anfrage.einladung != null) {
                    pruefen(anfrage.einladung.size == Zugang.LAENGE)
                    io { speicher.einladungEinloesen(anfrage.einladung, anfrage.zugang, jetzt) }?.let { Triple(it.first, it.second, false) }
                } else {
                    // Derselbe Weg für das erste Konto und, mit dem Ersatzcode, für ein neues Handy des Eigentümers
                    // (seit M7d). Beide Vergleiche laufen immer, in konstanter Zeit.
                    val gegeben = Speicher.sha256(anfrage.einrichtungscode!!.toByteArray(Charsets.UTF_8))
                    val erst = dienst.einrichtungscode?.let { Zugang.gleich(gegeben, it) } ?: false
                    val ersatz = dienst.ersatzcode?.let { Zugang.gleich(gegeben, it) } ?: false
                    when {
                        erst -> io { speicher.erstkontoAnlegen(gegeben, anfrage.zugang, jetzt) }?.let { Triple(it, null, false) }
                        ersatz -> io { speicher.eigentuemerErsetzen(gegeben, anfrage.zugang, jetzt) }?.let { Triple(it, null, true) }
                        else -> null
                    }
                } ?: throw Abbruch(HttpStatusCode.Forbidden, "abgelehnt")
                call.antwort(KontoAngelegt(ergebnis.first, 1, ergebnis.second, ergebnis.third))
            }

            // Konto löschen (Paket „Store-reif“, Pflicht bei Google Play): alles beim Server zu diesem Konto. Danach
            // löscht die App ihre eigenen Daten. Das Konto, das einlädt, bleibt (403 `eigentuemer`).
            delete("/konto") {
                val absender = call.vomHandy(speicher)
                when (val ergebnis = io { speicher.kontoLoeschen(absender.konto) }) {
                    is Speicher.Loeschung.Geloescht -> {
                        // Das Konto ist schon weg. Scheitert eine Datei (oder schreibt ein laufendes Hochladen sie
                        // gleich danach noch einmal), räumt das stündliche Aufräumen sie weg (Anhaenge.verwaiste).
                        runCatching { io { dienst.anhaenge.kontoLoeschen(absender.konto) } }
                            .onFailure { dienst.waechter.fehler(); Protokoll.fehler("Sicherung des gelöschten Kontos bleibt bis zum Aufräumen", it) }
                        ergebnis.geraete.forEach { dienst.zustellung.entfernt(Absender(absender.konto, it)) }
                        Protokoll.info("Konto gelöscht")
                        call.respond(HttpStatusCode.NoContent)
                    }
                    Speicher.Loeschung.Eigentuemer -> throw Abbruch(HttpStatusCode.Forbidden, "eigentuemer")
                    Speicher.Loeschung.Unbekannt -> throw Abbruch(HttpStatusCode.Unauthorized, "anmelden")
                }
            }

            post("/einladungen") {
                val absender = call.vomHandy(speicher)
                val anfrage = call.lesen<EinladungAnlegen>()
                pruefen(anfrage.ersetzt == null || Zugang.istKonto(anfrage.ersetzt))
                val code = Zugang.zufall()
                val bis = dienst.uhr() + EINLADUNG_MS
                if (!io { speicher.einladungAnlegen(absender.konto, anfrage.ersetzt, code, bis) }) {
                    throw Abbruch(HttpStatusCode.Forbidden, "abgelehnt")
                }
                call.antwort(Einladung(code, bis))
            }

            // --- Prekeys ------------------------------------------------------------------------------------
            put("/prekeys") {
                val absender = call.angemeldet(speicher)
                val anfrage = call.lesen<Prekeys>(2 * 1024 * 1024)
                when (io { speicher.prekeysHochladen(absender.konto, absender.geraet, anfrage.paket) }) {
                    Hochladeergebnis.OK -> call.respond(HttpStatusCode.NoContent)
                    Hochladeergebnis.OK_NEUES_HANDY -> {
                        dienst.zustellung.alleWecken()
                        call.respond(HttpStatusCode.NoContent)
                    }
                    Hochladeergebnis.UNGUELTIG -> throw Abbruch(HttpStatusCode.BadRequest, "ungueltig")
                    Hochladeergebnis.IDENTITAET_ANDERS -> throw Abbruch(HttpStatusCode.Conflict, "identitaet")
                    Hochladeergebnis.ZU_VIELE -> throw Abbruch(HttpStatusCode.PayloadTooLarge, "zu-viele")
                }
            }

            get("/prekeys") {
                val absender = call.angemeldet(speicher)
                val (einmal, kyber) = io { speicher.vorrat(absender.konto, absender.geraet) }
                call.antwort(Vorrat(einmal, kyber, io { speicher.stand() }, io { speicher.wechsel() }))
            }

            get("/prekeys/{konto}/{geraet}") {
                call.angemeldet(speicher)
                val konto = call.konto("konto")
                val geraet = call.zahl("geraet", 1L..127).toInt()
                val buendel = io { speicher.buendel(konto, geraet) } ?: throw Abbruch(HttpStatusCode.NotFound, "unbekannt")
                call.antwort(Buendel(buendel.zuBytes()))
            }

            get("/konten/{konto}/geraete") {
                call.angemeldet(speicher)
                val konto = call.konto("konto")
                if (!io { speicher.kontoBekannt(konto) }) throw Abbruch(HttpStatusCode.NotFound, "unbekannt")
                val geraete = io { speicher.geraeteMitSchluesseln(konto) }
                call.antwort(Geraeteliste(geraete.map { Geraet(it.first, it.second) }))
            }

            // --- Sealed Sender ------------------------------------------------------------------------------
            get("/zertifikat") {
                val absender = call.angemeldet(speicher)
                val stelle = dienst.zertifikate ?: throw Abbruch(HttpStatusCode.NotFound, "unbekannt")
                val identitaet = io { speicher.identitaet(absender.konto) } ?: throw Abbruch(HttpStatusCode.NotFound, "unbekannt")
                val bis = dienst.uhr() + ZERTIFIKAT_MS
                val zertifikat = stelle.ausstellen(Geraeteadresse(absender.konto, absender.geraet), identitaet, bis)
                call.antwort(Zertifikat(zertifikat, stelle.wurzel, bis))
            }

            // --- Anrufe (seit M9a) ---------------------------------------------------------------------------
            get("/turn") {
                val absender = call.angemeldet(speicher)
                val quelle = dienst.turn ?: throw Abbruch(HttpStatusCode.NotFound, "unbekannt")
                if (!dienst.turnbremse.erlaubt(absender.konto, absender.geraet)) throw Abbruch(HttpStatusCode.TooManyRequests, "spaeter")
                val turn = quelle.holen() ?: run {
                    dienst.waechter.fehler()
                    Protokoll.fehler("Zugangsdaten für TURN nicht bekommen")
                    throw Abbruch(HttpStatusCode.ServiceUnavailable, "spaeter")
                }
                call.antwort(turn)
            }

            // Seit M8a: der Zugangsschlüssel, den versiegelte Umschläge an dieses Konto zeigen müssen.
            put("/zugangsschluessel") {
                val absender = call.angemeldet(speicher)
                val anfrage = call.lesen<Zugangsschluessel>()
                pruefen(anfrage.schluessel.size == ZUGANGSSCHLUESSEL)
                io { speicher.zugangsschluesselSetzen(absender.konto, anfrage.schluessel) }
                call.respond(HttpStatusCode.NoContent)
            }

            // --- Nachrichten --------------------------------------------------------------------------------
            put("/nachrichten/{konto}") {
                val ziel = call.konto("konto")
                // Versiegelt (Sealed Sender): ohne Anmeldung, nur mit dem Zustellausweis des Empfängers. Der
                // Server erfährt den Absender dann nicht. Sonst angemeldet wie jede Anfrage.
                val ausweis = call.request.headers[AUSWEIS]
                val absender = if (ausweis != null && call.request.headers[HttpHeaders.Authorization] == null) {
                    val gegeben = runCatching { Base64.getDecoder().decode(ausweis) }.getOrNull()
                    val soll = io { speicher.zustellausweis(ziel) }
                    if (gegeben == null || soll == null || !Zugang.gleich(gegeben, soll)) throw Abbruch(HttpStatusCode.Unauthorized, "anmelden")
                    null
                } else {
                    call.angemeldet(speicher)
                }
                val anfrage = call.lesen<Senden>(SENDEN_MAX)
                val arten = if (absender == null) 3..3 else 1..2
                pruefen(anfrage.umschlaege.size in 1..Speicher.GERAETE_MAX)
                pruefen(anfrage.umschlaege.all { it.geraet in 1..127 && it.art in arten && it.daten.size in 1..NACHRICHT_MAX })
                val jetzt = dienst.uhr()
                val umschlaege = anfrage.umschlaege.map { Eingangsumschlag(it.geraet, it.registrierung, it.art, it.daten) }
                when (val ergebnis = io { speicher.senden(absender, ziel, umschlaege, jetzt) }) {
                    is Sendeergebnis.Angenommen -> {
                        for ((geraet, kennung) in ergebnis.zugestellt) {
                            val u = umschlaege.first { it.geraet == geraet }
                            dienst.zustellung.neu(
                                Absender(ziel, geraet),
                                Postfachnachricht(kennung, absender?.konto, absender?.geraet, u.art, u.daten, jetzt),
                                anfrage.dringend,
                            )
                        }
                        call.antwort(Gesendet(ergebnis.zugestellt.map { it.second }))
                    }
                    Sendeergebnis.KontoUnbekannt -> throw Abbruch(HttpStatusCode.NotFound, "unbekannt")
                    is Sendeergebnis.Abweichung -> call.antwort(Geraeteabweichung(ergebnis.fehlend, ergebnis.ueberzaehlig), HttpStatusCode.Conflict)
                    is Sendeergebnis.Veraltet -> call.antwort(Veraltet(ergebnis.geraete), HttpStatusCode.Gone)
                }
            }

            get("/nachrichten") {
                val absender = call.angemeldet(speicher)
                val liste = io { speicher.abholen(absender.konto, absender.geraet, 0, ABHOLEN_MAX + 1) }
                call.antwort(Postfach(liste.take(ABHOLEN_MAX).map(Nachricht::von), liste.size > ABHOLEN_MAX, io { speicher.wechsel() }))
            }

            delete("/nachrichten/{kennung}") {
                val absender = call.angemeldet(speicher)
                val kennung = call.zahl("kennung", 1L..Long.MAX_VALUE)
                io { speicher.quittieren(absender.konto, absender.geraet, kennung) }
                call.respond(HttpStatusCode.NoContent)
            }

            webSocket("/verbindung") {
                val anmeldung = Zugang.lesen(call.request.headers[HttpHeaders.Authorization])
                val absender = anmeldung?.first
                if (anmeldung == null || absender == null || !io { speicher.anmelden(absender.konto, absender.geraet, anmeldung.second) }) {
                    close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "anmelden"))
                    return@webSocket
                }
                val verbindung = Zustellung.Verbindung(schliessen = { close(CloseReason(CloseReason.Codes.NORMAL, "ersetzt")) })
                dienst.zustellung.anmelden(absender, verbindung)
                try {
                    coroutineScope {
                        launch {
                            // Gesendet, aber noch nicht quittiert: nicht noch einmal schicken
                            val gesendet = HashSet<Long>()
                            for (signal in verbindung.signal) {
                                var nach = 0L
                                while (gesendet.size < UNQUITTIERT_MAX) {
                                    val liste = io { speicher.abholen(absender.konto, absender.geraet, nach, ABHOLEN_MAX) }
                                    for (n in liste) {
                                        if (n.kennung in gesendet) continue
                                        send(Frame.Text(rahmenJson.encodeToString<Rahmen>(Rahmen.Neu(Nachricht.von(n)))))
                                        gesendet += n.kennung
                                    }
                                    if (liste.size < ABHOLEN_MAX) break
                                    nach = liste.last().kennung
                                }
                                send(Frame.Text(rahmenJson.encodeToString<Rahmen>(Rahmen.Leer)))
                                gesendet.retainAll(io { speicher.abholen(absender.konto, absender.geraet, 0, UNQUITTIERT_MAX) }.map { it.kennung }.toSet())
                            }
                        }
                        for (rahmen in incoming) {
                            val quittung = (rahmen as? Frame.Text)?.let { runCatching { rahmenJson.decodeFromString<Rahmen>(it.readText()) }.getOrNull() }
                            if (quittung !is Rahmen.Quittung) {
                                close(CloseReason(CloseReason.Codes.CANNOT_ACCEPT, "ungueltig"))
                                break
                            }
                            io { speicher.quittieren(absender.konto, absender.geraet, quittung.kennung) }
                        }
                        cancel()
                    }
                } catch (_: CancellationException) {
                    // Verbindung zu Ende
                } finally {
                    dienst.zustellung.abmelden(absender, verbindung)
                }
            }

            // --- Geräte und Push ----------------------------------------------------------------------------
            put("/push") {
                val absender = call.angemeldet(speicher)
                val anfrage = call.lesen<PushToken>()
                pruefen(PUSH_TOKEN.matches(anfrage.token))
                io { speicher.pushSetzen(absender.konto, absender.geraet, anfrage.token) }
                Protokoll.info("Push-Kennung angemeldet")
                call.respond(HttpStatusCode.NoContent)
            }

            delete("/push") {
                val absender = call.angemeldet(speicher)
                io { speicher.pushSetzen(absender.konto, absender.geraet, null) }
                Protokoll.info("Push-Kennung abgemeldet")
                call.respond(HttpStatusCode.NoContent)
            }

            get("/geraete") {
                val absender = call.angemeldet(speicher)
                call.antwort(Geraeteliste(io { speicher.eigeneGeraete(absender.konto) }))
            }

            // Das Handy meldet gekoppelte Geräte ab, ein PC nur sich selbst. Das Handy bleibt immer eingetragen.
            delete("/geraete/{nummer}") {
                val absender = call.angemeldet(speicher)
                val nummer = call.zahl("nummer", 1L..127).toInt()
                if (nummer == Speicher.HANDY || (absender.geraet != Speicher.HANDY && absender.geraet != nummer)) {
                    throw Abbruch(HttpStatusCode.Forbidden, "abgelehnt")
                }
                if (!io { speicher.geraetEntfernen(absender.konto, nummer) }) throw Abbruch(HttpStatusCode.NotFound, "unbekannt")
                dienst.zustellung.entfernt(Absender(absender.konto, nummer))
                call.respond(HttpStatusCode.NoContent)
            }

            // Schema 9: abmelden und dem PC einen Ende-zu-Ende verschlüsselten Löschauftrag hinterlassen.
            post("/geraete/{nummer}/abmelden") {
                val absender = call.vomHandy(speicher)
                val nummer = call.zahl("nummer", Speicher.HANDY + 1L..127).toInt()
                val u = call.lesen<Umschlag>()
                pruefen(u.geraet == nummer && u.art in 1..2 && u.daten.size in 1..LOESCHAUFTRAG_MAX)
                when (io { speicher.geraetAbmelden(absender.konto, Eingangsumschlag(u.geraet, u.registrierung, u.art, u.daten), dienst.uhr()) }) {
                    Speicher.Abmeldeergebnis.Abgemeldet -> {
                        dienst.zustellung.entfernt(Absender(absender.konto, nummer))
                        call.respond(HttpStatusCode.NoContent)
                    }
                    Speicher.Abmeldeergebnis.Unbekannt -> throw Abbruch(HttpStatusCode.NotFound, "unbekannt")
                    Speicher.Abmeldeergebnis.Veraltet -> call.antwort(Veraltet(listOf(nummer)), HttpStatusCode.Gone)
                }
            }

            // Der ausgetragene PC meldet sich hier mit seinem alten Zugang. Ohne Auftrag 401 wie überall, daran
            // erkennt er, dass er nichts löschen darf.
            get("/abmeldung") {
                val (absender, zugang) = Zugang.lesen(call.request.headers[HttpHeaders.Authorization])
                    ?: throw Abbruch(HttpStatusCode.Unauthorized, "anmelden")
                val auftrag = io { speicher.loeschauftrag(absender.konto, absender.geraet, zugang) }
                    ?: throw Abbruch(HttpStatusCode.Unauthorized, "anmelden")
                call.antwort(Abmeldeauftrag(auftrag.art, auftrag.daten))
            }

            delete("/abmeldung") {
                val (absender, zugang) = Zugang.lesen(call.request.headers[HttpHeaders.Authorization])
                    ?: throw Abbruch(HttpStatusCode.Unauthorized, "anmelden")
                if (!io { speicher.loeschauftragErledigt(absender.konto, absender.geraet, zugang) }) {
                    throw Abbruch(HttpStatusCode.Unauthorized, "anmelden")
                }
                call.respond(HttpStatusCode.NoContent)
            }

            // --- Kopplung eines weiteren Geräts -------------------------------------------------------------
            post("/kopplungen") {
                val anfrage = call.lesen<KopplungAnlegen>()
                pruefen(anfrage.zugang.size == Zugang.LAENGE)
                // Zuerst die Bremse aus dem Arbeitsspeicher, damit Gebremste die Datenbank nicht belasten.
                if (!dienst.kopplungsbremse.erlaubt(call.absenderadresse())) throw Abbruch(HttpStatusCode.TooManyRequests, "spaeter")
                val kennung = Zugang.zufall()
                val jetzt = dienst.uhr()
                if (!io { speicher.kopplungAnlegen(kennung, anfrage.zugang, jetzt, jetzt + KOPPLUNG_MS) }) {
                    throw Abbruch(HttpStatusCode.TooManyRequests, "spaeter")
                }
                call.antwort(KopplungAngelegt(kennung, jetzt + KOPPLUNG_MS))
            }

            put("/kopplungen/{kennung}") {
                val absender = call.vomHandy(speicher)
                val kennung = call.bytes("kennung", Zugang.LAENGE)
                val anfrage = call.lesen<KopplungAntwort>()
                pruefen(anfrage.antwort.size in 1..KOPPLUNG_ANTWORT_MAX)
                val nummer = io { speicher.kopplungBeantworten(kennung, absender.konto, anfrage.antwort, dienst.uhr()) }
                    ?: throw Abbruch(HttpStatusCode.NotFound, "unbekannt")
                call.antwort(KopplungBeantwortet(nummer))
            }

            get("/kopplungen/{kennung}") {
                val kennung = call.bytes("kennung", Zugang.LAENGE)
                val warten = call.request.queryParameters["warten"] == "ja"
                val ende = dienst.uhr() + if (warten) WARTEN_MS else 0
                val stand = dienst.wartebremse.abwarten(kennung.toHexString(), ende, { it == Kopplungsstand.Offen }) {
                    speicher.kopplungAbholen(kennung, dienst.uhr())
                }
                when (stand) {
                    Kopplungsstand.Unbekannt -> throw Abbruch(HttpStatusCode.NotFound, "unbekannt")
                    is Kopplungsstand.Beantwortet -> call.antwort(KopplungFertig(stand.konto, stand.geraet, stand.antwort))
                    Kopplungsstand.Offen -> call.respond(HttpStatusCode.NoContent)
                }
            }

            // --- Patchnotes-Feed -------------------------------------------------------------------------------
            post("/feed") {
                val tokens = dienst.feedtoken ?: throw Abbruch(HttpStatusCode.NotFound, "unbekannt")
                val projekt = Feed.bearer(call.request.headers[HttpHeaders.Authorization])
                    ?.let { Feed.projektZu(it, tokens) } ?: throw Abbruch(HttpStatusCode.Unauthorized, "anmelden")
                val meldung = call.lesen<FeedMeldung>(64 * 1024)
                if (!meldung.projekt.equals(projekt, ignoreCase = true)) throw Abbruch(HttpStatusCode.Forbidden, "abgelehnt")
                val neuigkeit = Feed.pruefen(projekt, meldung) ?: throw Abbruch(HttpStatusCode.BadRequest, "ungueltig")
                io { speicher.feedMelden(neuigkeit) }
                call.respond(HttpStatusCode.NoContent)
            }

            get("/feed") {
                call.angemeldet(speicher)
                val vor = call.request.queryParameters["vor"]?.let { it.toLongOrNull() ?: throw Abbruch(HttpStatusCode.BadRequest, "ungueltig") }
                val limit = call.request.queryParameters["limit"]
                    ?.let { it.toIntOrNull()?.takeIf { n -> n in 1..Feed.SEITE_MAX } ?: throw Abbruch(HttpStatusCode.BadRequest, "ungueltig") }
                    ?: Feed.SEITE_STANDARD
                val projekte = call.request.queryParameters["projekt"]?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }?.take(40)?.toSet().orEmpty()
                val (eintraege, namen) = io { speicher.feed(vor, limit, projekte) to speicher.feedProjekte() }
                call.antwort(FeedAntwort(eintraege.map { FeedEintrag(it.nummer, it.projekt, it.version, it.titel, java.time.Instant.ofEpochMilli(it.zeit).toString(), it.neu, it.besser, it.behoben) }, namen))
            }

            // --- Mitmachen (Paket „Mitmachen“) ----------------------------------------------------------------
            put("/anfragen/schluessel") {
                val absender = call.vomHandy(speicher)
                val anfrage = call.lesen<Anfrageschluessel>()
                pruefen(anfrage.schluessel.size == ANFRAGESCHLUESSEL)
                if (!io { speicher.anfrageschluesselSetzen(absender.konto, anfrage.schluessel) }) {
                    throw Abbruch(HttpStatusCode.Forbidden, "abgelehnt")
                }
                call.respond(HttpStatusCode.NoContent)
            }

            // Seit 0.47: Mitmach-Wort. Der Server hält nur den Prüfwert aus dem Kern.
            put("/anfragen/wort") {
                val absender = call.vomHandy(speicher)
                val anfrage = call.lesen<Mitmachwort>()
                pruefen(anfrage.pruefwert.size == MITMACHWORT)
                if (!io { speicher.mitmachwortSetzen(absender.konto, anfrage.pruefwert) }) {
                    throw Abbruch(HttpStatusCode.Forbidden, "abgelehnt")
                }
                call.respond(HttpStatusCode.NoContent)
            }

            delete("/anfragen/wort") {
                val absender = call.vomHandy(speicher)
                if (!io { speicher.mitmachwortSetzen(absender.konto, null) }) throw Abbruch(HttpStatusCode.Forbidden, "abgelehnt")
                call.respond(HttpStatusCode.NoContent)
            }

            get("/anfragen/schluessel") {
                val ziel = io { speicher.anfrageziel() } ?: throw Abbruch(HttpStatusCode.NotFound, "unbekannt")
                call.antwort(Anfrageschluessel(ziel.second))
            }

            post("/anfragen") {
                val anfrage = call.lesen<AnfrageAnlegen>()
                pruefen(anfrage.kennung.size == Zugang.LAENGE && anfrage.anfrage.size in 1..ANFRAGE_MAX)
                pruefen(anfrage.wort == null || anfrage.wort.size == MITMACHWORT)
                // Zuerst die Sperre aus dem Arbeitsspeicher, damit Gesperrte die Datenbank nicht belasten.
                val adresse = call.absenderadresse()
                if (dienst.mitmachsperre.gesperrt(adresse)) throw Abbruch(HttpStatusCode.TooManyRequests, "spaeter")
                if (io { speicher.anfrageziel() } == null) throw Abbruch(HttpStatusCode.NotFound, "unbekannt")
                // Mitmach-Wort (seit 0.47): drei falsche in einer Stunde sperren diese Adresse eine Stunde lang.
                val soll = io { speicher.mitmachwort() }
                if (soll != null) {
                    if (anfrage.wort == null || !MessageDigest.isEqual(anfrage.wort, soll)) {
                        if (dienst.mitmachsperre.fehlversuch(adresse)) throw Abbruch(HttpStatusCode.TooManyRequests, "spaeter")
                        throw Abbruch(HttpStatusCode.Forbidden, "wort")
                    }
                }
                val jetzt = dienst.uhr()
                if (!io { speicher.anfrageAnlegen(anfrage.kennung, anfrage.anfrage, jetzt, jetzt + ANFRAGE_MS) }) {
                    throw Abbruch(HttpStatusCode.TooManyRequests, "spaeter")
                }
                dienst.zustellung.anfrageMelden()
                call.antwort(AnfrageAngelegt(jetzt + ANFRAGE_MS))
            }

            get("/anfragen") {
                val absender = call.vomHandy(speicher)
                if (!io { speicher.darfEinladen(absender.konto) }) throw Abbruch(HttpStatusCode.Forbidden, "abgelehnt")
                val liste = io { speicher.anfragen(dienst.uhr()) }
                call.antwort(Anfrageliste(liste.map { AnfrageEintrag(it.nummer, it.daten, it.angelegt) }))
            }

            put("/anfragen/{nummer}") {
                val absender = call.vomHandy(speicher)
                val nummer = call.zahl("nummer", 1..Long.MAX_VALUE)
                val anfrage = call.lesen<AnfrageAntwort>()
                pruefen(anfrage.antwort.size in 1..KOPPLUNG_ANTWORT_MAX)
                if (!io { speicher.darfEinladen(absender.konto) }) throw Abbruch(HttpStatusCode.Forbidden, "abgelehnt")
                val jetzt = dienst.uhr()
                if (!io { speicher.anfrageBeantworten(nummer, anfrage.antwort, jetzt, jetzt + EINLADUNG_MS) }) {
                    throw Abbruch(HttpStatusCode.NotFound, "unbekannt")
                }
                call.respond(HttpStatusCode.NoContent)
            }

            delete("/anfragen/{nummer}") {
                val absender = call.vomHandy(speicher)
                val nummer = call.zahl("nummer", 1..Long.MAX_VALUE)
                if (!io { speicher.darfEinladen(absender.konto) }) throw Abbruch(HttpStatusCode.Forbidden, "abgelehnt")
                if (!io { speicher.anfrageAblehnen(nummer) }) throw Abbruch(HttpStatusCode.NotFound, "unbekannt")
                call.respond(HttpStatusCode.NoContent)
            }

            get("/anfragen/abholen/{kennung}") {
                val kennung = call.bytes("kennung", Zugang.LAENGE)
                val warten = call.request.queryParameters["warten"] == "ja"
                val ende = dienst.uhr() + if (warten) WARTEN_MS else 0
                val stand = dienst.wartebremse.abwarten(kennung.toHexString(), ende, { it == Anfragestand.Offen }) {
                    speicher.anfrageAbholen(kennung, dienst.uhr())
                }
                when (stand) {
                    Anfragestand.Unbekannt -> throw Abbruch(HttpStatusCode.NotFound, "unbekannt")
                    is Anfragestand.Beantwortet -> call.antwort(AnfrageAntwort(stand.antwort))
                    Anfragestand.Offen -> call.respond(HttpStatusCode.NoContent)
                }
            }

            // --- Konto zurückholen per Link -----------------------------------------------------------------------
            post("/rueckholungen") {
                val absender = call.vomHandy(speicher)
                val anfrage = call.lesen<RueckholungAnlegen>()
                pruefen(anfrage.link.size == Zugang.LAENGE)
                if (!io { speicher.darfEinladen(absender.konto) }) throw Abbruch(HttpStatusCode.Forbidden, "abgelehnt")
                val jetzt = dienst.uhr()
                val nummer = io { speicher.rueckholungAnlegen(anfrage.link, jetzt, jetzt + RUECKHOLLINK_MS) }
                    ?: throw Abbruch(HttpStatusCode.TooManyRequests, "spaeter")
                call.antwort(RueckholungAngelegt(nummer, jetzt + RUECKHOLLINK_MS))
            }

            // Ohne Anmeldung: Der Prüfwert des Links ist der Ausweis (256 Zufallsbits, Raten hilft nicht).
            post("/rueckholungen/einloesen") {
                val anfrage = call.lesen<RueckholungEinloesen>()
                pruefen(anfrage.link.size == Zugang.LAENGE && anfrage.kennung.size == Zugang.LAENGE && anfrage.anfrage.size in 1..ANFRAGE_MAX)
                // Wie beim Koppeln: Gebremste belasten die Datenbank nicht.
                if (!dienst.rueckholbremse.erlaubt(call.absenderadresse())) throw Abbruch(HttpStatusCode.TooManyRequests, "spaeter")
                val jetzt = dienst.uhr()
                val (bis, neu) = io { speicher.rueckholungEinloesen(anfrage.link, anfrage.kennung, anfrage.anfrage, jetzt, jetzt + RUECKHOLANFRAGE_MS) }
                    ?: throw Abbruch(HttpStatusCode.NotFound, "unbekannt")
                if (neu) dienst.zustellung.anfrageMelden()
                call.antwort(AnfrageAngelegt(bis))
            }

            get("/rueckholungen") {
                val absender = call.vomHandy(speicher)
                if (!io { speicher.darfEinladen(absender.konto) }) throw Abbruch(HttpStatusCode.Forbidden, "abgelehnt")
                val liste = io { speicher.rueckholungen(dienst.uhr()) }
                call.antwort(Anfrageliste(liste.map { AnfrageEintrag(it.nummer, it.daten, it.eingang) }))
            }

            put("/rueckholungen/{nummer}") {
                val absender = call.vomHandy(speicher)
                val nummer = call.zahl("nummer", 1..Long.MAX_VALUE)
                val anfrage = call.lesen<RueckholungAntwort>()
                pruefen(anfrage.antwort.size in 1..KOPPLUNG_ANTWORT_MAX && anfrage.einladung.size == Zugang.LAENGE)
                if (!io { speicher.darfEinladen(absender.konto) }) throw Abbruch(HttpStatusCode.Forbidden, "abgelehnt")
                call.freigabe(io { speicher.rueckholungBeantworten(nummer, anfrage.antwort, anfrage.einladung, absender.konto, dienst.uhr()) })
            }

            delete("/rueckholungen/{nummer}") {
                val absender = call.vomHandy(speicher)
                val nummer = call.zahl("nummer", 1..Long.MAX_VALUE)
                if (!io { speicher.darfEinladen(absender.konto) }) throw Abbruch(HttpStatusCode.Forbidden, "abgelehnt")
                call.freigabe(io { speicher.rueckholungLoeschen(nummer) })
            }

            get("/rueckholungen/abholen/{kennung}") {
                val kennung = call.bytes("kennung", Zugang.LAENGE)
                val warten = call.request.queryParameters["warten"] == "ja"
                val ende = dienst.uhr() + if (warten) WARTEN_MS else 0
                val stand = dienst.wartebremse.abwarten(kennung.toHexString(), ende, { it == Anfragestand.Offen }) {
                    speicher.rueckholungAbholen(kennung, dienst.uhr())
                }
                when (stand) {
                    Anfragestand.Unbekannt -> throw Abbruch(HttpStatusCode.NotFound, "unbekannt")
                    is Anfragestand.Beantwortet -> call.antwort(AnfrageAntwort(stand.antwort))
                    Anfragestand.Offen -> call.respond(HttpStatusCode.NoContent)
                }
            }

            // --- Anhänge ------------------------------------------------------------------------------------
            post("/anhaenge") {
                call.angemeldet(speicher)
                if (io { dienst.anhaenge.belegt() } >= ANHANG_ORDNER_MAX) throw Abbruch(HttpStatusCode.InsufficientStorage, "voll")
                val (kennung, groesse) = dienst.anhaenge.speichern(call.receiveChannel(), ANHANG_MAX)
                    ?: throw Abbruch(HttpStatusCode.PayloadTooLarge, "zu-gross")
                io { speicher.anhangAnlegen(kennung, groesse, dienst.uhr()) }
                call.antwort(AnhangAngelegt(kennung))
            }

            // In Teilen (seit „Große Videos“): Cloudflare nimmt höchstens 100 MB je Anfrage. Der alte Weg oben bleibt.
            post("/anhaenge/teile") {
                val absender = call.angemeldet(speicher)
                if (io { dienst.anhaenge.belegt() } >= ANHANG_ORDNER_MAX) throw Abbruch(HttpStatusCode.InsufficientStorage, "voll")
                val kennung = io { dienst.anhaenge.teileAnlegen(absender.konto, ANHANG_OFFEN_MAX) } ?: throw Abbruch(HttpStatusCode.InsufficientStorage, "voll")
                call.antwort(AnhangAngelegt(kennung))
            }

            put("/anhaenge/teile/{kennung}/{nummer}") {
                call.angemeldet(speicher)
                val kennung = call.konto("kennung")
                val nummer = call.zahl("nummer", 0L until ANHANG_TEILE_MAX.toLong()).toInt()
                if (!io { dienst.anhaenge.teileOffen(kennung) }) throw Abbruch(HttpStatusCode.NotFound, "unbekannt")
                if (io { dienst.anhaenge.belegt() } >= ANHANG_ORDNER_MAX) throw Abbruch(HttpStatusCode.InsufficientStorage, "voll")
                dienst.anhaenge.teilSpeichern(kennung, nummer, call.receiveChannel(), ANHANG_TEIL_MAX, ANHANG_GESAMT_MAX)
                    ?: throw Abbruch(HttpStatusCode.PayloadTooLarge, "zu-gross")
                call.respond(HttpStatusCode.NoContent)
            }

            post("/anhaenge/teile/{kennung}/fertig/{anzahl}") {
                call.angemeldet(speicher)
                val kennung = call.konto("kennung")
                val anzahl = call.zahl("anzahl", 1L..ANHANG_TEILE_MAX.toLong()).toInt()
                // Kam die Antwort beim ersten Mal nicht an, ist der Anhang schon da.
                if (io { speicher.anhangBekannt(kennung) }) return@post call.antwort(AnhangAngelegt(kennung))
                if (!io { dienst.anhaenge.teileOffen(kennung) }) throw Abbruch(HttpStatusCode.NotFound, "unbekannt")
                val groesse = io { dienst.anhaenge.teileZusammenfuegen(kennung, anzahl, ANHANG_GESAMT_MAX) }
                    ?: throw Abbruch(HttpStatusCode.BadRequest, "ungueltig")
                io {
                    // Eine gleichzeitige zweite Anfrage kann den Eintrag schon angelegt haben.
                    if (!speicher.anhangBekannt(kennung)) speicher.anhangAnlegen(kennung, groesse, dienst.uhr())
                    dienst.anhaenge.teileLoeschen(kennung)
                }
                call.antwort(AnhangAngelegt(kennung))
            }

            get("/anhaenge/{kennung}") {
                call.angemeldet(speicher)
                val kennung = call.konto("kennung")
                if (!io { speicher.anhangBekannt(kennung) }) throw Abbruch(HttpStatusCode.NotFound, "unbekannt")
                call.respondFile(dienst.anhaenge.datei(kennung).toFile())
            }

            // --- Sicherung (seit M7) -----------------------------------------------------------------------
            put("/sicherung") {
                val absender = call.vomHandy(speicher)
                dienst.anhaenge.sicherungSpeichern(absender.konto, call.receiveChannel(), SICHERUNG_MAX)
                    ?: throw Abbruch(HttpStatusCode.PayloadTooLarge, "zu-gross")
                call.respond(HttpStatusCode.NoContent)
            }

            get("/sicherung") {
                val absender = call.vomHandy(speicher)
                val datei = dienst.anhaenge.sicherung(absender.konto) ?: throw Abbruch(HttpStatusCode.NotFound, "unbekannt")
                call.respondFile(datei.toFile())
            }

            // --- Gesicherte Anhänge (seit M7c) ------------------------------------------------------------
            get("/sicherung/anhaenge") {
                val absender = call.vomHandy(speicher)
                val (namen, belegt) = io { dienst.anhaenge.sicherungsanhaenge(absender.konto) }
                call.antwort(Sicherungsanhaenge(namen, belegt, SICHERUNG_ANHAENGE_MAX))
            }

            put("/sicherung/anhaenge/{pruefsumme}") {
                val absender = call.vomHandy(speicher)
                val pruefsumme = call.pruefsumme()
                if (io { dienst.anhaenge.sicherungsanhang(absender.konto, pruefsumme) } != null) {
                    call.respond(HttpStatusCode.NoContent)
                    return@put
                }
                val (_, belegt) = io { dienst.anhaenge.sicherungsanhaenge(absender.konto) }
                val frei = SICHERUNG_ANHAENGE_MAX - belegt
                val laenge = call.request.contentLength()
                if (frei <= 0 || (laenge != null && laenge > frei)) throw Abbruch(HttpStatusCode.InsufficientStorage, "voll")
                when (dienst.anhaenge.sicherungsanhangSpeichern(absender.konto, pruefsumme, call.receiveChannel(), minOf(ANHANG_MAX, frei))) {
                    Anhaenge.Anhangsablage.ABGELEGT -> call.respond(HttpStatusCode.NoContent)
                    Anhaenge.Anhangsablage.ZU_GROSS -> throw Abbruch(HttpStatusCode.PayloadTooLarge, "zu-gross")
                    Anhaenge.Anhangsablage.FALSCH -> throw Abbruch(HttpStatusCode.BadRequest, "ungueltig")
                }
            }

            get("/sicherung/anhaenge/{pruefsumme}") {
                val absender = call.vomHandy(speicher)
                val datei = dienst.anhaenge.sicherungsanhang(absender.konto, call.pruefsumme())
                    ?: throw Abbruch(HttpStatusCode.NotFound, "unbekannt")
                call.respondFile(datei.toFile())
            }

            delete("/sicherung/anhaenge/{pruefsumme}") {
                val absender = call.vomHandy(speicher)
                io { dienst.anhaenge.sicherungsanhangLoeschen(absender.konto, call.pruefsumme()) }
                call.respond(HttpStatusCode.NoContent)
            }
        }
    }
}

/** 204, 404 `unbekannt` oder 409 `zu-spaet`. */
private suspend fun ApplicationCall.freigabe(ergebnis: Speicher.Freigabe) = when (ergebnis) {
    Speicher.Freigabe.OK -> respond(HttpStatusCode.NoContent)
    Speicher.Freigabe.UNBEKANNT -> throw Abbruch(HttpStatusCode.NotFound, "unbekannt")
    Speicher.Freigabe.ZU_SPAET -> throw Abbruch(HttpStatusCode.Conflict, "zu-spaet")
}

/** Grenzen der Schnittstelle. */
const val EINLADUNG_MS = 48L * 60 * 60 * 1000

/** Der Ersatzcode übernimmt das Konto des Eigentümers, deshalb länger als der Einrichtungscode (seit M7d). */
const val ERSATZCODE_MIN = 32
const val KOPPLUNG_MS = 10L * 60 * 1000
const val KOPPLUNG_ANTWORT_MAX = 8192

/** Ein Löschauftrag ist eine leere Steuernachricht, groß macht ihn nur ein neuer Sitzungsaufbau. */
const val LOESCHAUFTRAG_MAX = 8192
const val WARTEN_MS = 25_000L

/** Öffentlicher Schlüssel für Anfragen (33 Bytes, wie libsignal ihn serialisiert), Anfragen bis 2 KiB, 7 Tage offen. */
const val ANFRAGESCHLUESSEL = 33
const val ANFRAGE_MAX = 2048
const val ANFRAGE_MS = 7L * 24 * 60 * 60 * 1000

/** Ein Link zum Zurückholen eines Kontos gilt eine Stunde. Ist er geöffnet, wartet die Anfrage einen Tag auf den Eigentümer. */
const val RUECKHOLLINK_MS = 60L * 60 * 1000
const val RUECKHOLANFRAGE_MS = 24L * 60 * 60 * 1000

/** Länge des Prüfwerts für das Mitmach-Wort (SHA-256, seit 0.47). */
const val MITMACHWORT = 32

/**
 * Adresse des Absenders für [Mitmachsperre] und [Kopplungsbremse]: Der Server hört nur auf 127.0.0.1, davor steht der Tunnel von
 * Cloudflare, der die echte Adresse in `CF-Connecting-IP` mitgibt (und eine mitgeschickte überschreibt). Dem Kopf
 * traut der Server nur, wenn die Anfrage von der eigenen Maschine kommt (der Tunnel) und er eine echte IP-Adresse
 * enthält, sonst zählt die Gegenstelle. Ohne Tunnel (Tests) ist das die Gegenstelle.
 */
internal fun ApplicationCall.absenderadresse(): String {
    val gegenstelle = request.origin.remoteHost
    if (!istLoopback(gegenstelle)) return gegenstelle
    val kopf = request.headers["CF-Connecting-IP"]?.trim().orEmpty()
    return if (istIpAdresse(kopf)) kopf else gegenstelle
}

private fun istLoopback(text: String): Boolean =
    text == "localhost" || (istIpAdresse(text) && runCatching { java.net.InetAddress.getByName(text).isLoopbackAddress }.getOrDefault(false))

/**
 * Nur eine IP-Adresse als Text, nie ein Name: IPv4 mit vier Zahlen 0 bis 255, IPv6 nur aus Hexzeichen und
 * Doppelpunkten (und Punkten für die eingebettete IPv4). So löst `getByName` nichts über einen Namensdienst auf.
 */
internal fun istIpAdresse(text: String): Boolean {
    if (text.length !in 2..45) return false
    if (!text.contains(':')) {
        val teile = text.split('.')
        return teile.size == 4 && teile.all { t -> t.length in 1..3 && t.all { it in '0'..'9' } && t.toInt() <= 255 }
    }
    return text.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' || it == '.' || it == ':' } &&
        runCatching { java.net.InetAddress.getByName(text) }.isSuccess
}

const val WARTEN_SCHRITT_MS = 250L
const val NACHRICHT_MAX = 256 * 1024
const val SENDEN_MAX = 4 * 1024 * 1024
const val ABHOLEN_MAX = 100
const val UNQUITTIERT_MAX = 1000
const val ANHANG_MAX = 100L * 1024 * 1024

/** Anhänge in Teilen (seit „Große Videos“): ein Teil bleibt unter der Grenze von Cloudflare (100 MB je Anfrage), alles zusammen für 1 GB samt Polsterung. */
const val ANHANG_TEIL_MAX = 64L * 1024 * 1024
const val ANHANG_TEILE_MAX = 40
const val ANHANG_GESAMT_MAX = 1_200_000_000L

/** Alle Anhänge auf dem Server zusammen höchstens 30 GB (Entscheidung des Eigentümers vom 15.12.2026), danach antwortet er `voll`. */
const val ANHANG_ORDNER_MAX = 30L * 1000 * 1000 * 1000

/** Je Konto höchstens so viele angefangene Uploads in Teilen zugleich. */
const val ANHANG_OFFEN_MAX = 3

/** Größte Sicherung (seit M7): der Kern bleibt mit Polsterung darunter, unter der Grenze von Cloudflare (100 MB). */
const val SICHERUNG_MAX = 80L * 1024 * 1024

/** Höchstens so viel gesicherte Anhänge je Konto (seit M7c), danach antwortet der Server `voll`. */
const val SICHERUNG_ANHAENGE_MAX = 20L * 1024 * 1024 * 1024

/** Absenderzertifikate gelten einen Tag, die App erneuert ab der Hälfte. */
const val ZERTIFIKAT_MS = 24L * 60 * 60 * 1000

/** Kopfzeile für versiegeltes Senden: Identitätsschlüssel des Empfängers (Base64), den nur Konten kennen. */
const val AUSWEIS = "Zustellausweis"
const val ZUGANGSSCHLUESSEL = 16

/** Base64url ohne Auffüllung, so stehen Kennungen von Kopplungen im Pfad. */
fun base64url(bytes: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
