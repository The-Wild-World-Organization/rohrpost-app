package de.m3n5ch.rohrpost.kern

import kotlinx.serialization.KSerializer
import kotlinx.serialization.serializer
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.BufferedSink
import okio.source
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.Base64
import java.util.concurrent.TimeUnit

/** Was beim Gespräch mit dem Server schiefging. Feste Wörter, ohne Eingabewerte (AGENTS.md, Regel 4). */
/** Wie weit ein Hochladen in Teilen ist (seit dem Paket „Sende-Fortschritt“): Kennung beim Server, Teile schon dort. */
internal data class Teilstand(val kennung: String, val fertig: Int) {
    override fun toString(): String = "Teilstand($fertig)"

    fun zuBytes(): ByteArray = "$kennung $fertig".encodeToByteArray()

    companion object {
        /** Liest streng, Kaputtes gilt als nicht da (dann beginnt das Hochladen neu). */
        fun lesen(bytes: ByteArray?): Teilstand? {
            val teile = bytes?.decodeToString()?.split(' ') ?: return null
            if (teile.size != 2 || !Geraeteadresse.istKonto(teile[0])) return null
            val fertig = teile[1].toIntOrNull()?.takeIf { it >= 0 } ?: return null
            return Teilstand(teile[0], fertig)
        }
    }
}

enum class Netzfehlerart(internal val text: String) {
    /** Kein Netz, Server nicht erreichbar oder Zeit abgelaufen. Später noch einmal versuchen. */
    KEIN_NETZ("Server nicht erreichbar"),

    /** Der Server kennt dieses Gerät nicht (mehr), etwa nach dem Entfernen. Neu einrichten. */
    ANMELDEN("Anmeldung abgelehnt"),

    /** Nicht erlaubt, etwa eine Einladung aus einem Konto, das nicht einladen darf, oder eine verbrauchte Einladung. */
    ABGELEHNT("Abgelehnt"),

    /** Konto, Gerät oder Nachricht gibt es nicht. */
    UNBEKANNT("Unbekannt"),

    /** Der Server hat die Anfrage nicht verstanden. */
    UNGUELTIG("Anfrage ungültig"),

    /** Der Identitätsschlüssel passt nicht zum Konto. */
    IDENTITAET("Identität passt nicht"),

    ZU_GROSS("Zu groß"),
    ZU_VIELE("Zu viele"),

    /** Der Platz beim Server ist aufgebraucht (gesicherte Anhänge, seit M7c). */
    VOLL("Kein Platz"),

    /** Zu viele Anfragen, etwas warten. */
    SPAETER("Später versuchen"),

    /** Das Mitmach-Wort stimmt nicht (seit 0.47). */
    WORT("Wort stimmt nicht"),

    /** Schon entschieden: freigegeben oder vom neuen Handy eingelöst (Konto zurückholen per Link). */
    ZU_SPAET("Zu spät"),

    /** Fehler beim Server oder eine Antwort, die nicht passt. */
    SERVER("Fehler beim Server"),
}

class Netzfehler internal constructor(val art: Netzfehlerart) : Exception(art.text)

/** Wie sich ein Gerät beim Server anmeldet: `<konto>.<gerät>` und 32 Zufallsbytes, die es selbst erzeugt hat. */
class Anmeldung(val adresse: Geraeteadresse, zugang: ByteArray) {
    private val zugangBytes = zugang.copyOf()

    init {
        require(zugangBytes.size == ZUGANG) { "Zugang muss 32 Bytes haben" }
    }

    internal val zugang: ByteArray get() = zugangBytes.copyOf()

    internal val kopfzeile: String
        get() = Credentials.basic("${adresse.konto}.${adresse.geraet}", Base64.getUrlEncoder().withoutPadding().encodeToString(zugangBytes))

    override fun toString(): String = "Anmeldung"

    companion object {
        const val ZUGANG = 32
    }
}

/** Antwort des Servers auf `PUT /v1/nachrichten/<konto>`. */
internal sealed class Sendeantwort {
    class Angenommen(val kennungen: List<Long>) : Sendeantwort()
    class Abweichung(val fehlend: List<Int>, val ueberzaehlig: List<Int>) : Sendeantwort()
    class Veraltet(val geraete: List<Int>) : Sendeantwort()
}

/**
 * Die Schnittstelle des Servers (docs/SERVER.md) für die App, über OkHttp. Nur zum eigenen Server (AGENTS.md,
 * Regel 6): Die Adresse ist eine Einstellung, nur HTTPS, ohne Pfad, Anmeldedaten oder Abfrage. Weiterleitungen
 * werden nicht verfolgt. Alle Aufrufe blockieren, die App ruft sie außerhalb der Oberfläche auf.
 */
class Postamt(server: String, internal val anmeldung: Anmeldung?, client: OkHttpClient? = null) {
    internal val basis: HttpUrl = serveradresse(server) ?: throw IllegalArgumentException("Serveradresse ungültig")

    private val client: OkHttpClient = (client ?: standard).newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    /** Dasselbe Postamt, angemeldet als [anmeldung]. */
    internal fun als(anmeldung: Anmeldung) = Postamt(basis.toString(), anmeldung, client)

    // --- Konten und Einladungen -----------------------------------------------------------------------------

    internal fun kontoAnlegen(einladung: ByteArray?, einrichtungscode: String?, zugang: ByteArray): NetzKontoAngelegt =
        anfrage("POST", "konten", NetzKontoAnlegen(einladung, einrichtungscode, zugang), angemeldet = false).als()

    internal fun einladungAnlegen(ersetzt: String? = null): NetzEinladung =
        anfrage("POST", "einladungen", NetzEinladungAnlegen(ersetzt)).als()

    // --- Mitmachen (Paket „Mitmachen“) ------------------------------------------------------------------------

    internal fun anfrageschluesselAblegen(schluessel: ByteArray) {
        anfrage("PUT", "anfragen/schluessel", NetzAnfrageschluessel(schluessel)).close()
    }

    internal fun anfrageschluessel(): ByteArray =
        anfrage("GET", "anfragen/schluessel", null as Unit?, angemeldet = false).als<NetzAnfrageschluessel>().schluessel

    /** [wort]: Prüfwert des Mitmach-Worts (seit 0.47). Falsch: [Netzfehlerart.WORT], nach drei Fehlversuchen [Netzfehlerart.SPAETER]. */
    internal fun anfrageStellen(kennung: ByteArray, daten: ByteArray, wort: ByteArray? = null): NetzAnfrageAngelegt =
        anfrage("POST", "anfragen", NetzAnfrageAnlegen(kennung, daten, wort), angemeldet = false).als()

    /** Prüfwert des Mitmach-Worts ablegen, `null` nimmt ihn weg (seit 0.47). */
    internal fun mitmachwortSetzen(pruefwert: ByteArray?) {
        if (pruefwert == null) anfrage("DELETE", "anfragen/wort").close()
        else anfrage("PUT", "anfragen/wort", NetzMitmachwort(pruefwert)).close()
    }

    /** Der Patchnotes-Feed (Paket „Neuigkeiten“), neueste zuerst, `GET /v1/feed?limit=…`. */
    internal fun feed(limit: Int): NetzFeed {
        val kein: RequestBody? = null
        val antwort = roh("GET", "feed", kein, true, abfrage = listOf("limit" to limit.toString()))
        if (!antwort.isSuccessful) antwort.use { throw fehler(it) }
        return antwort.als()
    }

    internal fun anfragen(): List<NetzAnfrageEintrag> = anfrage("GET", "anfragen").als<NetzAnfrageliste>().anfragen

    internal fun anfrageBeantworten(nummer: Long, antwort: ByteArray) {
        anfrage("PUT", "anfragen/$nummer", NetzAnfrageAntwort(antwort)).close()
    }

    internal fun anfrageAblehnen(nummer: Long) {
        anfrage("DELETE", "anfragen/$nummer").close()
    }

    /** Antwort auf die eigene Anfrage, `null`, solange der Eigentümer nicht entschieden hat. Abgelehnt: [Netzfehlerart.UNBEKANNT]. */
    internal fun anfrageAbholen(kennung: ByteArray, warten: Boolean): ByteArray? = abholenMitKennung("anfragen", kennung, warten)

    private fun abholenMitKennung(weg: String, kennung: ByteArray, warten: Boolean): ByteArray? {
        val pfad = "$weg/abholen/" + Base64.getUrlEncoder().withoutPadding().encodeToString(kennung)
        val antwort = roh("GET", pfad, null as RequestBody?, angemeldet = false, warten = warten)
        if (antwort.code == 204) {
            antwort.close()
            return null
        }
        if (!antwort.isSuccessful) antwort.use { throw fehler(it) }
        return antwort.als<NetzAnfrageAntwort>().antwort
    }

    // --- Konto zurückholen per Link ---------------------------------------------------------------------------

    internal fun rueckholungAnlegen(link: ByteArray): NetzRueckholungAngelegt =
        anfrage("POST", "rueckholungen", NetzRueckholungAnlegen(link)).als()

    /** Löst den Link ein. Dieselbe [kennung] darf es wiederholen. Gilt der Link nicht (mehr): [Netzfehlerart.UNBEKANNT]. */
    internal fun rueckholungEinloesen(link: ByteArray, kennung: ByteArray, daten: ByteArray) {
        anfrage("POST", "rueckholungen/einloesen", NetzRueckholungEinloesen(link, kennung, daten), angemeldet = false).close()
    }

    internal fun rueckholungen(): List<NetzAnfrageEintrag> = anfrage("GET", "rueckholungen").als<NetzAnfrageliste>().anfragen

    /** Freigabe mit der Ersatzeinladung [einladung] in [antwort]. Schon freigegeben: [Netzfehlerart.ZU_SPAET]. */
    internal fun rueckholungBeantworten(nummer: Long, antwort: ByteArray, einladung: ByteArray) {
        anfrage("PUT", "rueckholungen/$nummer", NetzRueckholungAntwort(antwort, einladung)).close()
    }

    /** Nimmt auch eine Freigabe zurück, solange sie niemand eingelöst hat, danach [Netzfehlerart.ZU_SPAET]. */
    internal fun rueckholungLoeschen(nummer: Long) {
        anfrage("DELETE", "rueckholungen/$nummer").close()
    }

    /** Die Freigabe, `null`, solange der Eigentümer nicht entschieden hat. Abgelehnt oder abgelaufen: [Netzfehlerart.UNBEKANNT]. */
    internal fun rueckholungAbholen(kennung: ByteArray, warten: Boolean): ByteArray? = abholenMitKennung("rueckholungen", kennung, warten)

    // --- Geräte koppeln -------------------------------------------------------------------------------------

    /** Neues Gerät: legt eine Kopplung an (ohne Anmeldung), [zugang] ist sein künftiger Zugang. */
    internal fun kopplungAnlegen(zugang: ByteArray): NetzKopplungAngelegt =
        anfrage("POST", "kopplungen", NetzKopplungAnlegen(zugang), angemeldet = false).als()

    /** Neues Gerät: die Antwort des vorhandenen Geräts, `null`, solange sie fehlt. Abgelaufen: [Netzfehlerart.UNBEKANNT]. */
    internal fun kopplungAbholen(kennung: ByteArray, warten: Boolean): NetzKopplungFertig? {
        val pfad = "kopplungen/" + Base64.getUrlEncoder().withoutPadding().encodeToString(kennung)
        val antwort = roh("GET", pfad, null as RequestBody?, angemeldet = false, warten = warten)
        if (antwort.code == 204) {
            antwort.close()
            return null
        }
        if (!antwort.isSuccessful) antwort.use { throw fehler(it) }
        return antwort.als<NetzKopplungFertig>()
    }

    /** Vorhandenes Gerät: antwortet auf eine gescannte Kopplung, liefert die Nummer des neuen Geräts. */
    internal fun kopplungBeantworten(kennung: ByteArray, antwort: ByteArray): Int {
        val pfad = "kopplungen/" + Base64.getUrlEncoder().withoutPadding().encodeToString(kennung)
        return anfrage("PUT", pfad, NetzKopplungAntwort(antwort)).als<NetzKopplungBeantwortet>().geraet
    }

    // --- Prekeys und Geräte ---------------------------------------------------------------------------------

    internal fun prekeysHochladen(paket: Prekeypaket) {
        anfrage("PUT", "prekeys", NetzPrekeys(paket.zuBytes())).close()
    }

    internal fun vorrat(): NetzVorrat = anfrage("GET", "prekeys").als()

    /** Schlüsselbündel eines Geräts oder `null`, wenn es (noch) keine Schlüssel hat. */
    internal fun buendel(ziel: Geraeteadresse): Schluesselbuendel? = try {
        val antwort = anfrage("GET", "prekeys/${ziel.konto}/${ziel.geraet}").als<NetzBuendel>()
        try {
            Schluesselbuendel.lesen(antwort.buendel)
        } catch (_: Protokollfehler) {
            throw Netzfehler(Netzfehlerart.SERVER)
        }
    } catch (fehler: Netzfehler) {
        if (fehler.art == Netzfehlerart.UNBEKANNT) null else throw fehler
    }

    /** Geräte eines Kontos mit Schlüsseln. */
    internal fun geraete(konto: String): List<Int> =
        anfrage("GET", "konten/$konto/geraete").als<NetzGeraeteliste>().geraete.filter { it.bereit }.map { it.geraet }

    // --- Nachrichten ----------------------------------------------------------------------------------------

    /**
     * [dringend]: Der Server weckt das Ziel per Push mit hoher Priorität (nur für etwas, das Android anzeigt).
     * Mit [ausweis] (versiegelte Umschläge, Sealed Sender) geht die Anfrage ohne Anmeldung hinaus, nur mit dem
     * Zustellausweis des Empfängers, damit der Server den Absender nicht erfährt.
     */
    internal fun senden(konto: String, umschlaege: List<Umschlag>, dringend: Boolean, ausweis: ByteArray? = null): Sendeantwort {
        val koerper = NetzSenden(umschlaege.map { NetzUmschlag(it.ziel.geraet, it.zielRegistrierung, it.art.zahl, it.daten) }, dringend)
        val json = netzJson.encodeToString(NetzSenden.serializer(), koerper).toRequestBody(JSON)
        val antwort = roh("PUT", "nachrichten/$konto", json, angemeldet = ausweis == null, ausweis = ausweis)
        antwort.use {
            return when (antwort.code) {
                200 -> Sendeantwort.Angenommen(antwort.lesen<NetzGesendet>().kennungen)
                409 -> antwort.lesen<NetzAbweichung>().let { Sendeantwort.Abweichung(it.fehlend, it.ueberzaehlig) }
                410 -> Sendeantwort.Veraltet(antwort.lesen<NetzVeraltet>().veraltet)
                else -> throw fehler(antwort)
            }
        }
    }

    /**
     * Absenderzertifikat für dieses Gerät samt Wurzel (Sealed Sender), oder `null`, wenn der Server keins
     * ausstellt (ohne Zertifikatsdatei oder bevor das Konto Schlüssel hat).
     */
    internal fun zertifikat(): NetzZertifikat? = try {
        anfrage("GET", "zertifikat").als<NetzZertifikat>()
    } catch (fehler: Netzfehler) {
        if (fehler.art == Netzfehlerart.UNBEKANNT) null else throw fehler
    }

    /** Zugang zum Vermittlungsknoten für Anrufe (seit M9a), `null`, wenn der Server keinen anbietet. */
    internal fun turn(): NetzTurn? = try {
        anfrage("GET", "turn").als<NetzTurn>()
    } catch (fehler: Netzfehler) {
        if (fehler.art == Netzfehlerart.UNBEKANNT) null else throw fehler
    }

    /** Legt den Zugangsschlüssel des eigenen Kontos ab (seit M8a), versiegelte Umschläge müssen ihn zeigen. */
    internal fun zugangsschluessel(schluessel: ByteArray) {
        anfrage("PUT", "zugangsschluessel", NetzZugangsschluessel(schluessel)).close()
    }

    /** Löscht das eigene Konto beim Server (Paket „Store-reif“). Das Konto, das einlädt, lehnt er ab. */
    internal fun kontoLoeschen() {
        anfrage("DELETE", "konto").close()
    }

    /** Alle Geräte des eigenen Kontos, auch das anfragende. Ältere Server nennen kein `angelegt`. */
    internal fun eigeneGeraete(): List<NetzGeraet> = anfrage("GET", "geraete").als<NetzGeraeteliste>().geraete

    /** Entfernt ein Gerät des eigenen Kontos samt Postfach beim Server. */
    internal fun geraetEntfernen(nummer: Int) {
        anfrage("DELETE", "geraete/$nummer").close()
    }

    /**
     * Trägt das Gerät aus, für das [auftrag] verschlüsselt ist, und hinterlässt ihm den Umschlag beim Server. `false`:
     * Das Gerät hat inzwischen eine andere Registrierung, nichts ist geschehen. [Netzfehlerart.UNBEKANNT]: Der Server
     * kennt das Gerät nicht oder (vor Schema 9) diesen Weg nicht.
     */
    internal fun geraetAbmelden(auftrag: Umschlag): Boolean {
        val koerper = NetzUmschlag(auftrag.ziel.geraet, auftrag.zielRegistrierung, auftrag.art.zahl, auftrag.daten)
        return roh("POST", "geraete/${auftrag.ziel.geraet}/abmelden", koerper).use {
            when {
                it.isSuccessful -> true
                it.code == 410 -> false
                else -> throw fehler(it)
            }
        }
    }

    /** Der Löschauftrag für dieses schon ausgetragene Gerät. Ohne Auftrag [Netzfehlerart.ANMELDEN]. */
    internal fun loeschauftrag(): NetzAbmeldeauftrag = anfrage("GET", "abmeldung").als()

    internal fun loeschauftragErledigt() {
        anfrage("DELETE", "abmeldung").close()
    }

    internal fun abholen(): NetzPostfach = anfrage("GET", "nachrichten").als()

    internal fun quittieren(kennung: Long) {
        anfrage("DELETE", "nachrichten/$kennung").close()
    }

    internal fun pushToken(token: String?) {
        if (token == null) anfrage("DELETE", "push").close() else anfrage("PUT", "push", NetzPushToken(token)).close()
    }

    // --- Anhänge (seit M6) -----------------------------------------------------------------------------------

    /**
     * Lädt einen verschlüsselten Anhang hoch ([laenge] Bytes, [quelle] liefert sie) und liefert die Kennung des
     * Servers. Der Körper wird gestreamt, nie ganz im Speicher gehalten. [fortschritt] bekommt, wie viele Bytes schon
     * hinaus sind (seit dem Paket „Sende-Fortschritt“, von diesem Faden, darf nicht blockieren).
     *
     * Große Anhänge gehen in Teilen: [stand] ist ein vorher abgebrochenes Hochladen, dort geht es weiter, statt bei 0
     * anzufangen. [merken] bekommt nach jedem Teil den neuen Stand (oder `null`, wenn der Server das angefangene
     * Hochladen nicht mehr kennt und es neu beginnt), damit es auch ein Neustart der App wiederfindet.
     */
    internal fun anhangHochladen(
        laenge: Long,
        stand: Teilstand? = null,
        merken: (Teilstand?) -> Unit = {},
        fortschritt: (Long) -> Unit = {},
        quelle: () -> InputStream,
    ): String {
        if (laenge > EINZEL_MAX) {
            val anzahl = ((laenge + TEIL - 1) / TEIL).toInt()
            if (stand != null && stand.fertig in 0..anzahl) {
                try {
                    return anhangInTeilenHochladen(stand.kennung, stand.fertig, laenge, merken, fortschritt, quelle)
                } catch (fehler: Netzfehler) {
                    // Nach 24 h räumt der Server Angefangenes weg: dann von vorn mit neuer Kennung.
                    if (fehler.art != Netzfehlerart.UNBEKANNT) throw fehler
                    merken(null)
                }
            }
            val kennung = teileAnlegen()
            // Ein Server ohne die Teile-Wege (noch nicht deployt) kennt nur den alten Weg: bis zu dessen Grenze dort hinauf.
            if (kennung != null) {
                merken(Teilstand(kennung, 0))
                return anhangInTeilenHochladen(kennung, 0, laenge, merken, fortschritt, quelle)
            }
            if (laenge > ALT_MAX) throw Netzfehler(Netzfehlerart.SERVER)
        }
        val koerper = object : RequestBody() {
            override fun contentType() = OKTETTE
            override fun contentLength() = laenge
            override fun writeTo(sink: BufferedSink) {
                quelle().use { ein -> kopieren(ein, sink, laenge, 0, fortschritt) }
            }
        }
        val antwort = roh("POST", "anhaenge", koerper, angemeldet = true)
        if (!antwort.isSuccessful) antwort.use { throw fehler(it) }
        val kennung = antwort.als<NetzAnhangAngelegt>().kennung
        if (!Geraeteadresse.istKonto(kennung)) throw Netzfehler(Netzfehlerart.SERVER)
        return kennung
    }

    /**
     * Für Anhänge über [EINZEL_MAX] (seit „Große Videos“): Cloudflare nimmt höchstens 100 MB je Anfrage, darum geht der
     * Anhang in Teilen zu je [TEIL] Bytes (`POST /v1/anhaenge/teile`, `PUT …/teile/<kennung>/<n>`, `POST …/fertig/<anzahl>`).
     * Jeder Teil wird bei einem Netzfehler bis zu dreimal neu geschickt, ein Teil ersetzt beim Server den gleichen Teil.
     * Die Kennung des fertigen Anhangs ist die des Anlegens, ein wiederholtes „fertig“ liefert sie noch einmal.
     */
    private fun teileAnlegen(): String? {
        val antwort = roh("POST", "anhaenge/teile", ByteArray(0).toRequestBody(OKTETTE), angemeldet = true)
        // 404 oder 405: ältere Server kennen den Weg nicht.
        if (antwort.code == 404 || antwort.code == 405) return antwort.use { null }
        if (!antwort.isSuccessful) antwort.use { throw fehler(it) }
        val kennung = antwort.als<NetzAnhangAngelegt>().kennung
        if (!Geraeteadresse.istKonto(kennung)) throw Netzfehler(Netzfehlerart.SERVER)
        return kennung
    }

    /** Schickt die Teile ab [ab] (die davor liegen schon beim Server) und meldet den Anhang fertig. */
    private fun anhangInTeilenHochladen(
        kennung: String,
        ab: Int,
        laenge: Long,
        merken: (Teilstand?) -> Unit,
        fortschritt: (Long) -> Unit,
        quelle: () -> InputStream,
    ): String {
        val leer = ByteArray(0).toRequestBody(OKTETTE)
        val anzahl = ((laenge + TEIL - 1) / TEIL).toInt()
        fortschritt(minOf(ab * TEIL, laenge))
        if (ab < anzahl) {
            var ein = quelle().also { vorspulen(it, ab * TEIL) }
            try {
                for (nummer in ab until anzahl) {
                    val groesse = minOf(TEIL, laenge - nummer * TEIL)
                    var versuch = 0
                    while (true) {
                        val strom = ein
                        val koerper = object : RequestBody() {
                            override fun contentType() = OKTETTE
                            override fun contentLength() = groesse
                            // Der Strom läuft nur vorwärts: ein Wiederholen übernimmt die Schleife unten, nicht OkHttp.
                            override fun isOneShot() = true
                            override fun writeTo(sink: BufferedSink) {
                                kopieren(strom, sink, groesse, nummer * TEIL, fortschritt)
                            }
                        }
                        try {
                            roh("PUT", "anhaenge/teile/$kennung/$nummer", koerper, angemeldet = true).use { if (!it.isSuccessful) throw fehler(it) }
                            break
                        } catch (fehler: Netzfehler) {
                            if (fehler.art != Netzfehlerart.KEIN_NETZ || ++versuch >= TEIL_VERSUCHE) throw fehler
                            // Die Eingabe läuft nur vorwärts: für das erneute Senden frisch öffnen und zum Anfang des Teils springen.
                            ein.close()
                            ein = quelle().also { vorspulen(it, nummer * TEIL) }
                            fortschritt(nummer * TEIL)
                        }
                    }
                    merken(Teilstand(kennung, nummer + 1))
                }
            } finally {
                ein.close()
            }
        }
        val fertig = roh("POST", "anhaenge/teile/$kennung/fertig/$anzahl", leer, angemeldet = true).let { antwort ->
            if (!antwort.isSuccessful) antwort.use { throw fehler(it) }
            antwort.als<NetzAnhangAngelegt>().kennung
        }
        if (fertig != kennung) throw Netzfehler(Netzfehlerart.SERVER)
        return kennung
    }

    /** Schreibt [anzahl] Bytes aus [ein] nach [sink] und meldet nach jedem Stück, wie weit es ist ([schon] davor). */
    private fun kopieren(ein: InputStream, sink: BufferedSink, anzahl: Long, schon: Long, fortschritt: (Long) -> Unit) {
        val puffer = ByteArray(KOPIER_PUFFER)
        var offen = anzahl
        while (offen > 0) {
            val n = ein.read(puffer, 0, minOf(puffer.size.toLong(), offen).toInt())
            if (n < 0) throw IOException("Anhang kürzer als erwartet")
            sink.write(puffer, 0, n)
            offen -= n
            fortschritt(schon + anzahl - offen)
        }
    }

    private fun vorspulen(ein: InputStream, bytes: Long) {
        var offen = bytes
        while (offen > 0) {
            val n = ein.skip(offen)
            if (n > 0) {
                offen -= n
            } else {
                if (ein.read() < 0) throw IOException("Anhang kürzer als erwartet")
                offen--
            }
        }
    }

    /**
     * Lädt einen Anhang herunter und schreibt ihn nach [ausgabe], höchstens [hoechstens] Bytes. Liefert die Länge.
     * Mehr als erlaubt ist [Netzfehlerart.ZU_GROSS].
     */
    internal fun anhangLaden(kennung: String, hoechstens: Long, ausgabe: OutputStream): Long {
        require(Geraeteadresse.istKonto(kennung)) { "Kennung ist keine UUID" }
        return herunterladen("anhaenge/$kennung", hoechstens, ausgabe)
    }

    // --- Sicherung (seit M7) ---------------------------------------------------------------------------------

    /** Legt die verschlüsselte Sicherung dieses Kontos beim Server ab, sie ersetzt die vorige. */
    internal fun sicherungHochladen(datei: ByteArray) {
        val antwort = roh("PUT", "sicherung", datei.toRequestBody(OKTETTE), angemeldet = true)
        antwort.use { if (!it.isSuccessful) throw fehler(it) }
    }

    /** Holt die Sicherung dieses Kontos, oder `null`, wenn es keine gibt. Mehr als [hoechstens] Bytes ist [Netzfehlerart.ZU_GROSS]. */
    internal fun sicherungLaden(hoechstens: Long): ByteArray? {
        val aus = java.io.ByteArrayOutputStream()
        val antwort = roh("GET", "sicherung", null, angemeldet = true)
        antwort.use {
            if (antwort.code == 404) return null
            if (!antwort.isSuccessful) throw fehler(antwort)
            var laenge = 0L
            try {
                antwort.body.byteStream().use { ein ->
                    val puffer = ByteArray(64 * 1024)
                    while (true) {
                        val n = ein.read(puffer)
                        if (n < 0) break
                        laenge += n
                        if (laenge > hoechstens) throw Netzfehler(Netzfehlerart.ZU_GROSS)
                        aus.write(puffer, 0, n)
                    }
                }
            } catch (_: IOException) {
                throw Netzfehler(Netzfehlerart.KEIN_NETZ)
            }
        }
        return aus.toByteArray()
    }

    // --- Gesicherte Anhänge (seit M7c) -----------------------------------------------------------------------

    /** Prüfsummen (Hex) der Anhänge, die der Server für dieses Konto gesichert hat. */
    internal fun sicherungsanhaenge(): NetzSicherungsanhaenge {
        val liste = anfrage("GET", "sicherung/anhaenge").als<NetzSicherungsanhaenge>()
        if (liste.anhaenge.any { !PRUEFSUMME.matches(it) }) throw Netzfehler(Netzfehlerart.SERVER)
        return liste
    }

    /** Sichert einen Anhang in seiner verschlüsselten Form, benannt nach [pruefsumme] (Hex), gestreamt. */
    internal fun sicherungsanhangHochladen(pruefsumme: String, laenge: Long, quelle: () -> InputStream) {
        require(PRUEFSUMME.matches(pruefsumme)) { "Keine Prüfsumme" }
        val koerper = object : RequestBody() {
            override fun contentType() = OKTETTE
            override fun contentLength() = laenge
            override fun writeTo(sink: BufferedSink) {
                quelle().use { ein -> sink.writeAll(ein.source()) }
            }
        }
        roh("PUT", "sicherung/anhaenge/$pruefsumme", koerper, angemeldet = true).use { if (!it.isSuccessful) throw fehler(it) }
    }

    /** Lädt einen gesicherten Anhang nach [ausgabe], höchstens [hoechstens] Bytes. Nicht da: [Netzfehlerart.UNBEKANNT]. */
    internal fun sicherungsanhangLaden(pruefsumme: String, hoechstens: Long, ausgabe: OutputStream): Long {
        require(PRUEFSUMME.matches(pruefsumme)) { "Keine Prüfsumme" }
        return herunterladen("sicherung/anhaenge/$pruefsumme", hoechstens, ausgabe)
    }

    internal fun sicherungsanhangLoeschen(pruefsumme: String) {
        require(PRUEFSUMME.matches(pruefsumme)) { "Keine Prüfsumme" }
        anfrage("DELETE", "sicherung/anhaenge/$pruefsumme").close()
    }

    private fun herunterladen(pfad: String, hoechstens: Long, ausgabe: OutputStream): Long {
        val antwort = roh("GET", pfad, null, angemeldet = true)
        antwort.use {
            if (!antwort.isSuccessful) throw fehler(antwort)
            var laenge = 0L
            try {
                antwort.body.byteStream().use { ein ->
                    val puffer = ByteArray(64 * 1024)
                    while (true) {
                        val n = ein.read(puffer)
                        if (n < 0) break
                        laenge += n
                        if (laenge > hoechstens) throw Netzfehler(Netzfehlerart.ZU_GROSS)
                        ausgabe.write(puffer, 0, n)
                    }
                }
            } catch (_: IOException) {
                throw Netzfehler(Netzfehlerart.KEIN_NETZ)
            }
            return laenge
        }
    }

    /** Öffnet `/v1/verbindung`. OkHttp schickt alle 15 Sekunden einen Ping, bleibt die Antwort aus, gilt die Verbindung als weg. */
    internal fun verbinden(zuhoerer: WebSocketListener): WebSocket {
        val adresse = basis.newBuilder().addPathSegments("v1/verbindung").build()
        val anfrage = Request.Builder().url(adresse).header("Authorization", angemeldet().kopfzeile).build()
        return client.newBuilder().pingInterval(PING_S, TimeUnit.SECONDS).build().newWebSocket(anfrage, zuhoerer)
    }

    // --- Hilfen ---------------------------------------------------------------------------------------------

    private fun angemeldet(): Anmeldung = anmeldung ?: throw Netzfehler(Netzfehlerart.ANMELDEN)

    private inline fun <reified T> anfrage(methode: String, pfad: String, koerper: T, angemeldet: Boolean = true): Response {
        val antwort = roh(methode, pfad, koerper, angemeldet)
        if (!antwort.isSuccessful) antwort.use { throw fehler(it) }
        return antwort
    }

    private fun anfrage(methode: String, pfad: String): Response = anfrage<Unit?>(methode, pfad, null)

    private inline fun <reified T> roh(methode: String, pfad: String, koerper: T, angemeldet: Boolean = true): Response =
        roh(methode, pfad, koerper?.let { netzJson.encodeToString(serializer<T>(), it).toRequestBody(JSON) }, angemeldet)

    private fun roh(
        methode: String,
        pfad: String,
        koerper: RequestBody?,
        angemeldet: Boolean,
        ausweis: ByteArray? = null,
        warten: Boolean = false,
        abfrage: List<Pair<String, String>> = emptyList(),
    ): Response {
        val adresse = basis.newBuilder().addPathSegment("v1").addPathSegments(pfad)
            .apply {
                if (warten) addQueryParameter("warten", "ja")
                abfrage.forEach { (name, wert) -> addQueryParameter(name, wert) }
            }.build()
        val anfrage = Request.Builder().url(adresse).method(methode, koerper)
        if (angemeldet) anfrage.header("Authorization", angemeldet().kopfzeile)
        if (ausweis != null) anfrage.header(AUSWEIS, Base64.getEncoder().encodeToString(ausweis))
        return try {
            client.newCall(anfrage.build()).execute()
        } catch (_: IOException) {
            throw Netzfehler(Netzfehlerart.KEIN_NETZ)
        }
    }

    private inline fun <reified T> Response.als(): T = use { lesen<T>() }

    private inline fun <reified T> Response.lesen(): T = lesen(serializer<T>())

    private fun <T> Response.lesen(format: KSerializer<T>): T {
        val text = try {
            body.string()
        } catch (_: IOException) {
            throw Netzfehler(Netzfehlerart.KEIN_NETZ)
        }
        return try {
            netzJson.decodeFromString(format, text)
        } catch (fehler: Netzfehler) {
            throw fehler
        } catch (_: Exception) {
            throw Netzfehler(Netzfehlerart.SERVER)
        }
    }

    private fun fehler(antwort: Response): Netzfehler {
        val wort = runCatching { netzJson.decodeFromString(NetzFehlerAntwort.serializer(), antwort.body.string()).fehler }.getOrNull()
        val art = when (wort) {
            "anmelden" -> Netzfehlerart.ANMELDEN
            "abgelehnt" -> Netzfehlerart.ABGELEHNT
            "unbekannt" -> Netzfehlerart.UNBEKANNT
            "ungueltig" -> Netzfehlerart.UNGUELTIG
            "identitaet" -> Netzfehlerart.IDENTITAET
            "zu-gross" -> Netzfehlerart.ZU_GROSS
            "zu-viele" -> Netzfehlerart.ZU_VIELE
            "spaeter" -> Netzfehlerart.SPAETER
            "voll" -> Netzfehlerart.VOLL
            "wort" -> Netzfehlerart.WORT
            "zu-spaet" -> Netzfehlerart.ZU_SPAET
            else -> when (antwort.code) {
                401 -> Netzfehlerart.ANMELDEN
                403 -> Netzfehlerart.ABGELEHNT
                404 -> Netzfehlerart.UNBEKANNT
                // Auch die Grenze von Cloudflare (100 MB je Anfrage) antwortet so, ohne festes Wort.
                413 -> Netzfehlerart.ZU_GROSS
                429 -> Netzfehlerart.SPAETER
                // 502 bis 504: Tunnel oder Server gerade weg, wie kein Netz behandeln.
                502, 503, 504 -> Netzfehlerart.KEIN_NETZ
                else -> Netzfehlerart.SERVER
            }
        }
        return Netzfehler(art)
    }

    override fun toString(): String = "Postamt"

    companion object {
        /** Bis hierher geht ein Anhang in einer Anfrage, darüber in Teilen (Cloudflare: 100 MB je Anfrage). */
        internal const val EINZEL_MAX = 64L * 1024 * 1024
        internal const val TEIL = 50L * 1024 * 1024
        private const val ALT_MAX = 90_000_000L
        private const val TEIL_VERSUCHE = 3
        private const val KOPIER_PUFFER = 64 * 1024
        private val JSON = "application/json; charset=utf-8".toMediaType()
        private val OKTETTE = "application/octet-stream".toMediaType()
        private const val PING_S = 15L
        private val PRUEFSUMME = Regex("[0-9a-f]{64}")

        /** Kopfzeile für versiegeltes Senden ohne Anmeldung (docs/SERVER.md). */
        internal const val AUSWEIS = "Zustellausweis"

        private val standard: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .build()
        }

        /**
         * Prüft eine Serveradresse: nur `https://rechner[:port]`, ohne Pfad, Anmeldedaten, Abfrage oder Anker.
         * HTTP nur für `127.0.0.1` und `localhost` (Tests und Entwicklung am eigenen Rechner).
         */
        fun serveradresse(text: String): HttpUrl? {
            val adresse = text.trim().removeSuffix("/").toHttpUrlOrNull() ?: return null
            val lokal = adresse.host == "127.0.0.1" || adresse.host == "localhost"
            if (!adresse.isHttps && !lokal) return null
            if (adresse.username.isNotEmpty() || adresse.password.isNotEmpty()) return null
            if (adresse.encodedPath != "/" || adresse.query != null || adresse.fragment != null) return null
            if ("@" in text || "\\" in text) return null
            return adresse
        }
    }
}
