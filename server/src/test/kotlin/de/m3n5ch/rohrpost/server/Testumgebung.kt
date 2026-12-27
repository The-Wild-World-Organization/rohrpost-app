package de.m3n5ch.rohrpost.server

import de.m3n5ch.rohrpost.kern.Eingang
import de.m3n5ch.rohrpost.kern.Fehlerart
import de.m3n5ch.rohrpost.kern.Protokollfehler
import de.m3n5ch.rohrpost.kern.Geraet as Kerngeraet
import de.m3n5ch.rohrpost.kern.Geraeteadresse
import de.m3n5ch.rohrpost.kern.Inhalt
import de.m3n5ch.rohrpost.kern.Kopplungsanfrage
import de.m3n5ch.rohrpost.kern.Nachrichtenkennung
import de.m3n5ch.rohrpost.kern.Schluesselbuendel
import de.m3n5ch.rohrpost.kern.SpeicherAblage
import de.m3n5ch.rohrpost.kern.Umschlagart
import de.m3n5ch.rohrpost.kern.Zertifikatsstelle
import io.ktor.client.HttpClient
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.serialization.encodeToString
import org.h2.jdbcx.JdbcDataSource
import org.mariadb.jdbc.MariaDbDataSource
import java.nio.file.Files
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.assertEquals

/** Einrichtungscode nur für Tests, synthetisch. */
internal const val TESTCODE = "testcode-nur-fuer-tests-0123456789"

/** Ersatzcode nur für Tests, synthetisch (seit M7d). */
internal const val ERSATZTESTCODE = "ersatzcode-nur-fuer-tests-0123456789abcdef"

/**
 * Eine leere Datenbank mit Schema: H2 im Modus MariaDB, oder mit `ROHRPOST_TEST_DB` eine echte MariaDB
 * (nur Datenbanken, deren Name `_ci_` oder `test` enthält, denn die Tabellen werden vorher gelöscht).
 */
internal fun testdatenbank(): Datenbank {
    val adresse = System.getenv("ROHRPOST_TEST_DB")
    val db = if (adresse.isNullOrBlank()) {
        Datenbank(JdbcDataSource().apply { setURL("jdbc:h2:mem:t${UUID.randomUUID()};MODE=MariaDB;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1") })
    } else {
        val name = adresse.substringBefore('?').substringAfterLast('/')
        check("_ci_" in name || "test" in name) { "ROHRPOST_TEST_DB muss eine Wegwerf-Datenbank sein" }
        Datenbank(MariaDbDataSource(adresse)).also { db ->
            db.transaktion { v ->
                for (t in listOf("rueckholungen", "abmeldungen", "neuigkeiten", "anfragen", "einrichtungscodes", "serverstand", "anhaenge", "kopplungen", "einladungen", "nachrichten", "prekeys", "geraete", "konten", "schema_version")) {
                    v.createStatement().use { it.execute("DROP TABLE IF EXISTS $t") }
                }
            }
        }
    }
    db.migrieren()
    return db
}

/** Merkt sich jeden Push, statt ihn zu senden. */
internal class Testpush(var ergebnis: Pushergebnis = Pushergebnis.GESENDET) : Pusher {
    val gesendet = CopyOnWriteArrayList<Pair<String, Map<String, String>>>()
    val dringend = CopyOnWriteArrayList<Boolean>()
    override suspend fun senden(token: String, daten: Map<String, String>, dringend: Boolean): Pushergebnis {
        synchronized(this) {
            gesendet += token to daten
            this.dringend += dringend
        }
        return ergebnis
    }

    /**
     * Der letzte dringende Push an [token] (Text, Anruf), sonst `null`. Pushs gehen nebenläufig hinaus: Die Vorstellung
     * aus dem Kennenlernen kann vor oder nach dem Text ankommen, deshalb taugt der letzte Push allein nicht als Text.
     */
    fun dringendAn(token: String): Map<String, String>? =
        synchronized(this) { gesendet.zip(dringend) }.lastOrNull { (push, eilig) -> eilig && push.first == token }?.first?.second
}

internal class Testserver(
    val db: Datenbank = testdatenbank(),
    val push: Testpush = Testpush(),
    var jetzt: Long = 1_800_000_000_000L,
    inhalt: Pushinhalt = Pushinhalt.MIT_INHALT,
    quittungMs: Long = 60_000,
    code: String? = TESTCODE,
    zertifikate: Zertifikatsstelle? = null,
    ersatzcode: String? = ERSATZTESTCODE,
    turn: Turnquelle? = null,
    feedtoken: Map<String, String>? = null,
) {
    val bereich = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val ordner = Files.createTempDirectory("rohrpost-anhaenge")
    val dienst = dienst(
        db, Anhaenge(ordner), push, code?.let { Speicher.sha256(it.toByteArray()) }, bereich, { jetzt }, inhalt,
        hintergrund = false, quittungMs = quittungMs, zertifikate = zertifikate,
        ersatzcode = ersatzcode?.let { Speicher.sha256(it.toByteArray()) }, turn = turn,
        feedtoken = feedtoken,
    )

    fun beenden() {
        bereich.cancel()
        ordner.toFile().deleteRecursively()
    }
}

/** Startet die Anwendung mit einem frischen Testserver. */
internal fun mitServer(server: Testserver = Testserver(), block: suspend ApplicationTestBuilder.(Testserver) -> Unit) = try {
    testApplication {
        application { rohrpost(server.dienst) }
        block(server)
    }
} finally {
    server.beenden()
}

internal suspend inline fun <reified T> HttpClient.json(
    methode: String,
    pfad: String,
    koerper: T,
    anmeldung: String? = null,
): HttpResponse {
    val text = json.encodeToString(koerper)
    val block: io.ktor.client.request.HttpRequestBuilder.() -> Unit = {
        contentType(ContentType.Application.Json)
        anmeldung?.let { header(HttpHeaders.Authorization, it) }
        setBody(text)
    }
    return when (methode) {
        "POST" -> post(pfad, block)
        "PUT" -> put(pfad, block)
        else -> error("Methode")
    }
}

internal suspend inline fun <reified T> HttpResponse.als(): T = json.decodeFromString(bodyAsText())

/**
 * Ein Handy wie in M5: Gerät aus dem Kern plus Zugang zum Server. Nur für Tests, alles synthetisch. Zeigt, wie
 * die App die Schnittstelle benutzt (Senden mit Nachfassen bei 409 und 410).
 */
internal class Handy(val http: HttpClient, val geraet: Kerngeraet, val zugang: ByteArray) {
    val adresse: Geraeteadresse get() = geraet.adresse
    val anmeldung: String get() = Zugang.kopfzeile(adresse.konto, adresse.geraet, zugang)

    suspend fun prekeysHochladen() {
        val paket = geraet.prekeysPflegen() ?: return
        val antwort = http.json("PUT", "/v1/prekeys", Prekeys(paket.zuBytes()), anmeldung)
        assertEquals(HttpStatusCode.NoContent, antwort.status)
    }

    suspend fun buendel(ziel: Geraeteadresse): Schluesselbuendel? {
        val antwort = http.get("/v1/prekeys/${ziel.konto}/${ziel.geraet}") { header(HttpHeaders.Authorization, anmeldung) }
        if (antwort.status != HttpStatusCode.OK) return null
        return Schluesselbuendel.lesen(antwort.als<Buendel>().buendel)
    }

    suspend fun geraete(konto: String): List<Int> =
        http.get("/v1/konten/$konto/geraete") { header(HttpHeaders.Authorization, anmeldung) }.als<Geraeteliste>().geraete.map { it.geraet }

    /** Schickt [inhalt] an alle Geräte von [konto] und fasst nach, bis der Server die Geräteliste annimmt. */
    suspend fun senden(konto: String, inhalt: Inhalt): List<Long> {
        var geraete = geraete(konto).filterNot { konto == adresse.konto && it == adresse.geraet }
        repeat(4) {
            val umschlaege = geraete.map { verschluesseln(Geraeteadresse(konto, it), inhalt) }
            val antwort = http.json(
                "PUT", "/v1/nachrichten/$konto",
                Senden(umschlaege.map { Umschlag(it.ziel.geraet, it.zielRegistrierung, it.art.zahl, it.daten) }),
                anmeldung,
            )
            when (antwort.status) {
                HttpStatusCode.OK -> return antwort.als<Gesendet>().kennungen
                HttpStatusCode.Conflict -> {
                    val abweichung = antwort.als<Geraeteabweichung>()
                    abweichung.ueberzaehlig.forEach { geraet.sitzungVerwerfen(Geraeteadresse(konto, it)) }
                    geraete = (geraete - abweichung.ueberzaehlig.toSet() + abweichung.fehlend).sorted()
                }
                HttpStatusCode.Gone -> antwort.als<Veraltet>().veraltet.forEach { geraet.sitzungVerwerfen(Geraeteadresse(konto, it)) }
                else -> error("Senden abgelehnt: ${antwort.status}")
            }
        }
        error("Senden nicht angenommen")
    }

    /** Je Ziel einzeln: Fehlt die Sitzung, holt es ein Bündel und versucht es noch einmal (der Kern hat dann nichts verändert). */
    private suspend fun verschluesseln(ziel: Geraeteadresse, inhalt: Inhalt): de.m3n5ch.rohrpost.kern.Umschlag {
        var gefragt = false
        try {
            return geraet.verschluesseln(listOf(ziel), inhalt, { gefragt = true; null }).single()
        } catch (fehler: Protokollfehler) {
            if (!gefragt || fehler.art != Fehlerart.KEINE_SITZUNG) throw fehler
        }
        val neu = buendel(ziel)
        return geraet.verschluesseln(listOf(ziel), inhalt, { neu }).single()
    }

    suspend fun text(konto: String, text: String, kopieFuer: String? = null): List<Long> =
        senden(konto, Inhalt.Text(Nachrichtenkennung.neu(), 1L, text, kopieFuer))

    /** Holt alles ab, entschlüsselt und quittiert. */
    suspend fun abholen(): List<Inhalt> {
        val postfach = http.get("/v1/nachrichten") { header(HttpHeaders.Authorization, anmeldung) }.als<Postfach>()
        return postfach.nachrichten.map { n ->
            val inhalt = geraet.entschluesseln(eingang(n))
            assertEquals(HttpStatusCode.NoContent, http.delete("/v1/nachrichten/${n.kennung}") { header(HttpHeaders.Authorization, anmeldung) }.status)
            inhalt
        }
    }

    suspend fun texte(): List<String> = abholen().map { (it as Inhalt.Text).text }

    companion object {
        fun eingang(n: Nachricht) = Eingang(Geraeteadresse(n.absender!!, n.absenderGeraet!!), Umschlagart.von(n.art), n.daten)

        /** Erstes Konto mit dem Einrichtungscode. */
        suspend fun erstkonto(http: HttpClient): Handy = anlegen(http, KontoAnlegen(einrichtungscode = TESTCODE, zugang = Zugang.zufall()))

        suspend fun eingeladen(http: HttpClient, einladung: ByteArray): Handy =
            anlegen(http, KontoAnlegen(einladung = einladung, zugang = Zugang.zufall()))

        private suspend fun anlegen(http: HttpClient, anfrage: KontoAnlegen): Handy {
            val antwort = http.json("POST", "/v1/konten", anfrage)
            assertEquals(HttpStatusCode.OK, antwort.status)
            val angelegt = antwort.als<KontoAngelegt>()
            val handy = Handy(http, Kerngeraet.einrichten(SpeicherAblage(), Geraeteadresse(angelegt.konto, angelegt.geraet)), anfrage.zugang)
            handy.prekeysHochladen()
            return handy
        }

        /** Koppelt ein weiteres Gerät an das Konto von [vorhanden], wie mit dem QR-Code. */
        suspend fun gekoppelt(http: HttpClient, vorhanden: Handy): Handy {
            val zugang = Zugang.zufall()
            val angelegt = http.json("POST", "/v1/kopplungen", KopplungAnlegen(zugang)).als<KopplungAngelegt>()
            val anfrage = Kopplungsanfrage.neu()
            // Der QR-Code trägt qrInhalt() und die Kennung der Kopplung
            val antwort = vorhanden.geraet.kopplungBeantworten(anfrage.qrInhalt())
            val beantwortet = http.json("PUT", "/v1/kopplungen/${base64url(angelegt.kennung)}", KopplungAntwort(antwort), vorhanden.anmeldung)
            assertEquals(HttpStatusCode.OK, beantwortet.status)
            val fertig = http.get("/v1/kopplungen/${base64url(angelegt.kennung)}?warten=ja").als<KopplungFertig>()
            assertEquals(vorhanden.adresse.konto, fertig.konto)
            val handy = Handy(http, Kerngeraet.gekoppelt(SpeicherAblage(), anfrage.annehmen(fertig.antwort), fertig.geraet), zugang)
            handy.prekeysHochladen()
            return handy
        }
    }
}

internal suspend fun Handy.einladen(ersetzt: String? = null): ByteArray {
    val antwort = http.json("POST", "/v1/einladungen", EinladungAnlegen(ersetzt), anmeldung)
    assertEquals(HttpStatusCode.OK, antwort.status)
    return antwort.als<Einladung>().einladung
}

internal suspend fun HttpClient.loeschen(pfad: String, anmeldung: String): Int =
    delete(pfad) { header(HttpHeaders.Authorization, anmeldung) }.status.value

internal suspend fun HttpClient.holen(pfad: String, anmeldung: String?): HttpResponse =
    get(pfad) { anmeldung?.let { header(HttpHeaders.Authorization, it) } }
