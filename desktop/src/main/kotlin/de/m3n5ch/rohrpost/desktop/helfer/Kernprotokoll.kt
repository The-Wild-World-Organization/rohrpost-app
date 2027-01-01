package de.m3n5ch.rohrpost.desktop.helfer

import com.google.zxing.common.BitMatrix
import de.m3n5ch.rohrpost.desktop.anruf.Leitung
import de.m3n5ch.rohrpost.kern.Anrufart
import de.m3n5ch.rohrpost.kern.Anrufausgang
import de.m3n5ch.rohrpost.kern.Anrufsignal
import de.m3n5ch.rohrpost.kern.Briefdienst
import de.m3n5ch.rohrpost.kern.Geraeteadresse
import de.m3n5ch.rohrpost.kern.Nachricht
import java.util.Base64
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * Schnittstelle zwischen der Electron-Oberfläche und dem Kern: eine Zeile JSON je Befehl (Standardeingabe) und je
 * Antwort oder Ereignis (Standardausgabe), ohne Netzwerk-Port. Beschreibung in `docs/DESKTOP.md`.
 *
 * Befehl `{"id":1,"befehl":"gespraeche",…}`, Antwort `{"id":1,"ok":true,"wert":…}` oder `{"id":1,"ok":false}`.
 * Ereignis `{"ereignis":"stand",…}`. Fehlertexte gehen nie hinaus (AGENTS.md, Regel 4).
 */
internal class Kernprotokoll(private val ausgabe: (String) -> Unit) {
    @Volatile private var dienst: Briefdienst? = null
    @Volatile private var leitung: Leitung? = null

    /** Ab jetzt beantwortet [neu] die Befehle. [anrufe] fehlt in der Demoansicht. */
    fun anschliessen(neu: Briefdienst, anrufe: Leitung?) {
        dienst = neu
        leitung = anrufe
        neu.beobachten { geaendert() }
        stand("bereit", "verbindung" to JsonPrimitive(neu.verbindung.name), "geraet" to JsonPrimitive(neu.adresse.geraet))
    }

    fun stand(name: String, vararg mehr: Pair<String, JsonElement>) = ereignis("stand") {
        put("stand", name)
        for ((k, v) in mehr) put(k, v)
    }

    fun koppelcode(matrix: BitMatrix) = stand(
        "koppeln",
        "qr" to JsonArray((0 until matrix.height).map { y -> JsonPrimitive(String(CharArray(matrix.width) { x -> if (matrix[x, y]) '1' else '0' })) }),
    )

    fun geaendert() {
        val d = dienst ?: return
        ereignis("geaendert") { put("verbindung", d.verbindung.name) }
    }

    /**
     * Ein angekommenes Anrufsignal. Die Identitätsschlüssel gehen ohne Typbyte hinaus, wie RingRTC sie erwartet. Ein
     * Angebot trägt den Namen des Anrufers, das Anruffenster darf die Chats nicht lesen.
     */
    fun anrufsignal(von: Geraeteadresse, signal: Anrufsignal, alterMs: Long, identitaet: ByteArray) {
        val l = leitung ?: return
        val name = if (signal.art == Anrufart.ANGEBOT) runCatching { dienst?.verlauf?.gespraech(von.konto)?.name }.getOrNull() else null
        ereignis("anrufsignal") {
            put("konto", von.konto)
            if (name != null) put("name", name)
            put("geraet", von.geraet)
            put("eigenesGeraet", l.eigenesGeraet)
            put("art", signal.art.name)
            put("anruf", signal.anruf.toString())
            put("daten", JsonArray(signal.daten.map { JsonPrimitive(Base64.getEncoder().encodeToString(it)) }))
            put("video", signal.video)
            put("auflegen", signal.auflegen)
            put("auflegenGeraet", signal.geraet)
            put("alterMs", alterMs)
            put("identitaet", Base64.getEncoder().encodeToString(ohneTyp(identitaet)))
            put("eigeneIdentitaet", Base64.getEncoder().encodeToString(ohneTyp(l.eigeneIdentitaet)))
        }
    }

    /** Eine Zeile der Oberfläche. Eine unlesbare Zeile wird übergangen. */
    fun zeile(text: String) {
        val befehl = try {
            Json.parseToJsonElement(text).jsonObject
        } catch (_: Exception) {
            return
        }
        val id = befehl["id"]?.jsonPrimitive?.intOrNull ?: return
        try {
            ausfuehren(id, befehl)
        } catch (_: Exception) {
            antwort(id, ok = false)
        }
    }

    private fun ausfuehren(id: Int, b: JsonObject) {
        val d = checkNotNull(dienst)
        fun text(name: String) = checkNotNull(b[name]?.jsonPrimitive?.contentOrNull)
        fun zahl(name: String) = b[name]?.jsonPrimitive?.intOrNull
        fun ja(name: String) = b[name]?.jsonPrimitive?.booleanOrNull ?: false
        when (text("befehl")) {
            "gespraeche" -> antwort(id, gespraeche(d))
            "nachrichten" -> antwort(id, buildJsonArray { d.verlauf.nachrichten(text("konto"), 200).forEach { add(nachricht(it)) } })
            "schreiben" -> {
                d.schreiben(text("konto"), text("text"))
                antwort(id)
            }
            "gelesen" -> {
                d.gelesen(text("konto"))
                antwort(id)
            }
            "turn" -> {
                val l = checkNotNull(leitung)
                // Fragt den Server. Auf dem Faden, der die Befehle liest, stünde so lange alles, auch das Auflegen.
                thread(isDaemon = true, name = "Turn") {
                    try {
                        antwort(id, turn(l))
                    } catch (_: Exception) {
                        antwort(id, ok = false)
                    }
                }
            }
            "anrufSignal" -> {
                val signal = Anrufsignal(
                    text("anruf").toLong(),
                    Anrufart.valueOf(text("art")),
                    checkNotNull(b["daten"]).jsonArray.map { Base64.getDecoder().decode(it.jsonPrimitive.content) },
                    ja("video"),
                    zahl("auflegen") ?: 0,
                    zahl("auflegenGeraet") ?: 0,
                    zahl("ziel")?.takeIf { it in 1..127 },
                )
                // Die Antwort kommt erst, wenn der Server das Signal angenommen oder abgelehnt hat.
                val beantwortet = AtomicBoolean()
                checkNotNull(leitung).senden(text("konto"), signal) { ok -> if (beantwortet.compareAndSet(false, true)) antwort(id, ok = ok) }
            }
            "anrufVermerken" -> {
                checkNotNull(leitung).vermerken(
                    text("konto"),
                    ja("eingehend"),
                    Anrufausgang.valueOf(text("ausgang")),
                    b["dauerMs"]?.jsonPrimitive?.longOrNull ?: 0L,
                    ja("video"),
                    checkNotNull(b["zeit"]?.jsonPrimitive?.longOrNull),
                )
                antwort(id)
            }
            else -> antwort(id, ok = false)
        }
    }

    private fun gespraeche(d: Briefdienst) = buildJsonArray {
        for (g in d.verlauf.gespraeche()) {
            add(
                buildJsonObject {
                    put("konto", g.konto)
                    put("name", g.name)
                    put("ungelesen", g.ungelesen)
                    put("gruppe", g.gruppe != null)
                    put("letzte", g.letzte?.let { nachricht(it) } ?: JsonNull)
                },
            )
        }
    }

    private fun nachricht(n: Nachricht) = buildJsonObject {
        put("kennung", n.kennung.toString())
        put("aus", n.richtung == de.m3n5ch.rohrpost.kern.Richtung.AUS)
        put("art", n.art.name)
        put("text", n.text)
        put("geloescht", n.geloescht?.name)
        put("zeit", n.zeit)
        put("zustand", n.zustand.name)
    }

    /** Nur `turn:`- und `turns:`-Adressen mit Zugangsdaten: Anrufe laufen nie direkt (AGENTS.md, Regel 6). */
    private fun turn(l: Leitung) = buildJsonArray {
        for (s in l.turn()) {
            val adressen = s.adressen.filter { it.startsWith("turn:") || it.startsWith("turns:") }
            val benutzer = s.benutzer
            val kennwort = s.kennwort
            if (adressen.isEmpty() || benutzer.isNullOrEmpty() || kennwort.isNullOrEmpty()) continue
            add(
                buildJsonObject {
                    put("urls", JsonArray(adressen.map { JsonPrimitive(it) }))
                    put("username", benutzer)
                    put("password", kennwort)
                },
            )
        }
    }

    private fun antwort(id: Int, wert: JsonElement? = null, ok: Boolean = true) = schreiben(
        buildJsonObject {
            put("id", id)
            put("ok", ok)
            if (wert != null) put("wert", wert)
        },
    )

    private fun ereignis(name: String, inhalt: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit) = schreiben(
        buildJsonObject {
            put("ereignis", name)
            inhalt()
        },
    )

    @Synchronized private fun schreiben(o: JsonObject) = ausgabe(o.toString())

    private fun ohneTyp(schluessel: ByteArray): ByteArray = if (schluessel.size == 33) schluessel.copyOfRange(1, 33) else schluessel
}
