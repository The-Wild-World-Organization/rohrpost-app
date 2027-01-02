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
import de.m3n5ch.rohrpost.desktop.Einstellungen
import de.m3n5ch.rohrpost.desktop.VIDEO_GLEICH_MAX
import de.m3n5ch.rohrpost.desktop.Gruppenstand
import de.m3n5ch.rohrpost.desktop.Mitgliedsstand
import de.m3n5ch.rohrpost.desktop.Standton
import de.m3n5ch.rohrpost.desktop.abstimmungsentwurf
import de.m3n5ch.rohrpost.desktop.anhangszeile
import de.m3n5ch.rohrpost.desktop.kopierbar
import de.m3n5ch.rohrpost.desktop.reaktionszeile
import de.m3n5ch.rohrpost.desktop.mitgliedsstaende
import de.m3n5ch.rohrpost.desktop.standwarnung
import de.m3n5ch.rohrpost.desktop.standwort
import de.m3n5ch.rohrpost.desktop.traegtStand
import de.m3n5ch.rohrpost.desktop.vorschauHolen
import de.m3n5ch.rohrpost.desktop.link.Linkholer
import de.m3n5ch.rohrpost.kern.Ablage
import de.m3n5ch.rohrpost.kern.Linkvorschau
import de.m3n5ch.rohrpost.kern.Anhangsstand
import de.m3n5ch.rohrpost.kern.Gespraech
import de.m3n5ch.rohrpost.kern.Nachrichtenart
import de.m3n5ch.rohrpost.kern.Nachrichtenkennung
import de.m3n5ch.rohrpost.kern.Richtung
import de.m3n5ch.rohrpost.kern.Verbindung
import de.m3n5ch.rohrpost.kern.Zitat
import de.m3n5ch.rohrpost.kern.Zitatart
import de.m3n5ch.rohrpost.kern.Zustand
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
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
internal class Kernprotokoll(
    private val vorschauholen: (String) -> Linkvorschau? = { Linkholer.holen(it) },
    aufnahmebau: Aufnahmebau = standardmikrofon,
    // Zuletzt, damit `Kernprotokoll { … }` die Ausgabe meint.
    private val ausgabe: (String) -> Unit,
) {
    // Verschlüsseln und Entschlüsseln dauern. Auf dem Faden, der die Befehle liest, stünde so lange alles.
    private val arbeiter = Executors.newSingleThreadExecutor { Thread(it, "Anhaenge").apply { isDaemon = true } }
    // Text und Anhänge gehen der Reihe nach hinaus, ein Text überholt keine Datei.
    private val sender = Executors.newSingleThreadExecutor { Thread(it, "Senden").apply { isDaemon = true } }
    // Suchen liest viele Chats, das soll weder Befehle noch Anhänge aufhalten.
    private val sucher = Executors.newSingleThreadExecutor { Thread(it, "Suche").apply { isDaemon = true } }
    // Eine träge Seite hält das Senden nicht auf.
    private val vorschauholer = Executors.newSingleThreadExecutor { Thread(it, "Linkvorschau").apply { isDaemon = true } }
    @Volatile private var ablage: Ablage? = null
    // Ohne Ablage (Demoansicht) gilt die Einstellung nur, solange der Kern läuft.
    @Volatile private var linkvorschau = true
    // Ein großes Video zu entschlüsseln dauert, die Bilder sollen nicht darauf warten.
    private val abspieler = Executors.newSingleThreadExecutor { Thread(it, "Medien").apply { isDaemon = true } }
    private val medien = Medien()
    private val sprechen = Sprechen(aufnahmebau) { ereignis("aufnahme", it) }
    private val speichernde = CopyOnWriteArrayList<Thread>()
    @Volatile private var dienst: Briefdienst? = null
    @Volatile private var leitung: Leitung? = null
    private val anhaenge = Anhaenge()
    private val gemeldet = AtomicLong()

    /** Ab jetzt beantwortet [neu] die Befehle. [anrufe] und [speicher] fehlen in der Demoansicht. */
    fun anschliessen(neu: Briefdienst, anrufe: Leitung?, speicher: Ablage? = null) {
        ablage = speicher
        // Derselbe Eintrag wie in der bisherigen App (`Einstellungen.kt`): Ist er da, ist die Vorschau aus.
        linkvorschau = speicher?.lesen(Einstellungen.LINKVORSCHAU_AUS) == null
        dienst = neu
        leitung = anrufe
        neu.beobachten { geaendert() }
        // Der Fortschritt kommt Stück für Stück, die Seite soll nicht bei jedem neu zeichnen.
        neu.fortschrittBeobachten {
            val jetzt = System.nanoTime()
            val vorher = gemeldet.get()
            if (jetzt - vorher > FORTSCHRITT_NS && gemeldet.compareAndSet(vorher, jetzt)) ereignis("fortschritt") {}
        }
        stand("bereit", "verbindung" to JsonPrimitive(neu.verbindung.name), "geraet" to JsonPrimitive(neu.adresse.geraet))
    }

    /**
     * Vor dem Ende des Prozesses: Angenommene Sendungen gehen noch in den Ausgang, laufendes Speichern bricht ab und
     * räumt seine Teildatei weg. Wartet höchstens [fristMs].
     */
    fun abschliessen(fristMs: Long = ENDE_MS) {
        val ende = System.nanoTime() + fristMs * 1_000_000
        anhaenge.abbrechen = true
        sprechen.verwerfen()
        abspieler.shutdownNow()
        arbeiter.shutdown()
        sender.shutdown()
        sucher.shutdownNow()
        vorschauholer.shutdownNow()
        for (e in listOf(arbeiter, sender)) e.awaitTermination(ende - System.nanoTime(), TimeUnit.NANOSECONDS)
        for (t in speichernde) t.join(maxOf(1, (ende - System.nanoTime()) / 1_000_000))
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
        fun kennung(name: String = "kennung") = Nachrichtenkennung(text(name).also { check(KENNUNG.matches(it)) }.chunked(2).map { it.toInt(16).toByte() }.toByteArray())
        // Auch ein Error (etwa zu wenig Speicher) braucht eine Antwort, sonst wartet die Seite für immer.
        fun spaeter(auf: ExecutorService = arbeiter, arbeit: () -> JsonElement?) = auf.execute {
            try {
                antwort(id, arbeit())
            } catch (_: Throwable) {
                antwort(id, ok = false)
            }
        }
        when (text("befehl")) {
            "gespraeche" -> antwort(id, gespraeche(d))
            // `mit`: Ein Suchtreffer kann älter sein als die letzten 200, dann reicht der Verlauf bis zu ihm.
            "nachrichten" -> antwort(id, nachrichten(d, text("konto"), b["mit"]?.let { kennung("mit") }))
            "planen" -> {
                val bisher = b["auswahl"]?.jsonPrimitive?.contentOrNull
                val dateien = b["pfade"]?.jsonArray?.map { File(it.jsonPrimitive.content) }.orEmpty()
                val bild = b["bild"]?.jsonPrimitive?.contentOrNull
                spaeter { anhaenge.planen(bisher, dateien, bild?.let { Base64.getDecoder().decode(it) }) }
            }
            "verwerfen" -> {
                val auswahl = b["auswahl"]?.jsonPrimitive?.contentOrNull
                spaeter {
                    anhaenge.verwerfen(auswahl)
                    null
                }
            }
            "anhangSenden" -> {
                val konto = text("konto")
                val auswahl = text("auswahl")
                val dazu = b["text"]?.jsonPrimitive?.contentOrNull.orEmpty()
                spaeter(sender) { anhaenge.senden(d, konto, auswahl, dazu) }
            }
            "medium" -> {
                val konto = text("konto")
                val k = kennung()
                val ab = checkNotNull(b["ab"]?.jsonPrimitive?.longOrNull)
                val laenge = checkNotNull(zahl("laenge"))
                spaeter(abspieler) { medien.stueck(d, konto, k, ab, laenge) }
            }
            "medienVergessen" -> spaeter(abspieler) {
                medien.vergessen()
                null
            }
            "angehoert" -> {
                d.angehoert(text("konto"), kennung())
                antwort(id)
            }
            "aufnahmeStarten" -> antwort(id, ok = sprechen.starten(text("konto")))
            "aufnahmeVerwerfen" -> {
                sprechen.verwerfen()
                antwort(id)
            }
            "aufnahmeSenden" -> {
                val auf = b["auf"]?.let { kennung("auf") }
                sprechen.senden(d, auf, sender) { antwort(id, it, ok = it != null) }
            }
            "anhangLaden" -> {
                d.anhangLaden(text("konto"), kennung())
                antwort(id)
            }
            "anhangBild" -> {
                val konto = text("konto")
                val k = kennung()
                spaeter { JsonPrimitive(anhaenge.bild(d, konto, k)) }
            }
            "speichername" -> antwort(id, JsonPrimitive(anhaenge.name(d, text("konto"), kennung())))
            "anhangSpeichern" -> {
                val konto = text("konto")
                val k = kennung()
                val ziel = File(text("ziel"))
                check(ziel.isAbsolute)
                // Eigener Faden: Ein großes Video hielte sonst das Senden und die Bilder auf.
                speichernde.removeIf { !it.isAlive }
                speichernde += thread(isDaemon = true, name = "Speichern") {
                    try {
                        anhaenge.speichern(d, konto, k, ziel)
                        antwort(id)
                    } catch (_: Throwable) {
                        antwort(id, ok = false)
                    }
                }
            }
            "schreiben" -> {
                val konto = text("konto")
                val inhalt = text("text")
                val auf = b["auf"]?.let { kennung("auf") }
                spaeter(sender) {
                    val gesendet = d.schreiben(konto, inhalt, auf)
                    // Steht ein https-Link darin, holt dieser PC Titel und Bild und schickt sie hinterher.
                    // Beim Beenden nimmt der Holer nichts mehr an, die Nachricht ist trotzdem hinaus.
                    if (linkvorschau) {
                        try {
                            vorschauholer.execute { vorschauHolen(d, konto, gesendet.kennung, inhalt, vorschauholen) }
                        } catch (_: RejectedExecutionException) {
                        }
                    }
                    null
                }
            }
            "weiterleiten" -> {
                val konto = text("konto")
                val k = kennung()
                val an = text("an")
                spaeter(sender) {
                    d.weiterleiten(konto, k, an)
                    null
                }
            }
            "abstimmen" -> {
                val konto = text("konto")
                val ersetzt = b["ersetzt"]?.let { kennung("ersetzt") }
                val antworten = checkNotNull(b["antworten"]).jsonArray.map { it.jsonPrimitive.content }
                val e = checkNotNull(abstimmungsentwurf(text("frage"), antworten, ja("mehrere")))
                spaeter(sender) {
                    if (ersetzt == null) d.abstimmungSenden(konto, e.frage, e.antworten, e.mehrere)
                    else d.abstimmungBearbeiten(konto, ersetzt, e.frage, e.antworten, e.mehrere)
                    null
                }
            }
            "antippen" -> {
                val konto = text("konto")
                val k = kennung()
                val nummer = checkNotNull(zahl("nummer"))
                spaeter(sender) {
                    d.antwortAntippen(konto, k, nummer)
                    null
                }
            }
            "beenden" -> {
                val konto = text("konto")
                val k = kennung()
                spaeter(sender) {
                    d.abstimmungBeenden(konto, k)
                    null
                }
            }
            "suchen" -> {
                val such = text("text")
                val konto = b["konto"]?.jsonPrimitive?.contentOrNull
                spaeter(sucher) { if (konto == null) sucheUeberall(d, such) else sucheImChat(d, konto, such) }
            }
            "schluessel" -> antwort(id, schluessel(d, text("konto")))
            // Gilt nur für die gezeigten Marken: Ändert sich der Schlüssel inzwischen noch einmal, fragt die Seite neu.
            "schluesselAnnehmen", "schluesselGesehen" -> {
                val annehmen = text("befehl") == "schluesselAnnehmen"
                val wer = checkNotNull(b["wer"]).jsonArray.map { e ->
                    val o = e.jsonObject
                    o.getValue("konto").jsonPrimitive.content to o.getValue("marke").jsonPrimitive.content
                }
                spaeter(sender) {
                    for ((konto, marke) in wer) if (annehmen) d.aenderungAnnehmen(konto, marke) else d.neuenSchluesselGesehen(konto, marke)
                    geaendert()
                    null
                }
            }
            "einstellungen" -> antwort(id, buildJsonObject { put("linkvorschau", linkvorschau) })
            "linkvorschau" -> {
                val an = ja("an")
                ablage?.uebernehmen(mapOf(Einstellungen.LINKVORSCHAU_AUS to if (an) null else byteArrayOf(1)))
                linkvorschau = an
                antwort(id)
            }
            // Erst beim Öffnen des Menüs gefragt: Ob sich etwas noch bearbeiten lässt, hängt auch an der Uhr.
            "aktionen" -> antwort(id, aktionen(d, text("konto"), kennung()))
            // Reagieren, Bearbeiten und Löschen gehen durch den Ausgang, darum in derselben Reihe wie Text.
            "reagieren" -> {
                val konto = text("konto")
                val k = kennung()
                val emoji = text("emoji")
                spaeter(sender) {
                    d.reagieren(konto, k, emoji)
                    null
                }
            }
            "bearbeiten" -> {
                val konto = text("konto")
                val k = kennung()
                val neu = text("text")
                spaeter(sender) {
                    d.bearbeiten(konto, k, neu)
                    null
                }
            }
            "loeschen" -> {
                val konto = text("konto")
                val k = kennung()
                val fuerAlle = ja("fuerAlle")
                spaeter(sender) {
                    d.loeschen(konto, k, fuerAlle)
                    null
                }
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
                    // Ob hier etwas Neues hingehen kann (Weiterleiten, Abstimmung).
                    put("schreibbar", d.kannReagierenIn(g.konto))
                    put("letzte", g.letzte?.let { nachricht(d, it) } ?: JsonNull)
                },
            )
        }
    }

    private fun nachrichten(d: Briefdienst, konto: String, mit: Nachrichtenkennung?): JsonArray {
        val gespraeche = d.verlauf.gespraeche()
        val g = gespraeche.firstOrNull { it.konto == konto }
        val alle = if (mit == null) {
            d.verlauf.nachrichten(konto, 200)
        } else {
            val alles = d.verlauf.nachrichten(konto)
            val i = alles.indexOfFirst { it.kennung == mit }
            if (i < 0) alles.takeLast(200) else alles.drop(minOf(i, maxOf(0, alles.size - 200)))
        }
        // Wie in der bisherigen App: In Gruppen steht nur an der letzten eigenen Nachricht der Stand je Mitglied.
        val letzte = alle.lastOrNull { traegtStand(it) }
        val haken = letzte?.let { mitgliedsstaende(d.verlauf.haken(it.gespraech, it.kennung), g, gespraeche) }.orEmpty()
        return buildJsonArray { alle.forEach { add(nachricht(d, it, g, gespraeche, if (it.kennung == letzte?.kennung) haken else emptyList())) } }
    }

    /** Was das Menü an einer Nachricht anbietet, dieselben Regeln wie in der bisherigen App (`Nachrichtenaktionen.kt`). */
    private fun aktionen(d: Briefdienst, konto: String, kennung: Nachrichtenkennung): JsonObject {
        val n = checkNotNull(d.verlauf.nachricht(konto, kennung))
        return buildJsonObject {
            put("antworten", d.kannAntworten(n))
            put("reagieren", d.kannReagieren(n))
            put("meine", n.reaktionen.firstOrNull { it.von == d.adresse.konto }?.emoji)
            put("kopieren", kopierbar(n))
            put("weiterleiten", d.kannWeiterleiten(n))
            put("abstimmungBearbeiten", d.kannAbstimmungBearbeiten(n))
            put("beenden", d.kannBeenden(n))
            put("bearbeiten", d.kannBearbeiten(n))
            put("beiMir", d.kannLoeschen(n))
            put("fuerAlle", d.kannFuerAlleLoeschen(n))
        }
    }

    private fun zitatzeile(z: Zitat) = z.vorschau.ifBlank {
        when (z.art) {
            Zitatart.TEXT -> "Nachricht"
            Zitatart.FOTO -> "Foto"
            Zitatart.SPRACHE -> "Sprachnachricht"
            Zitatart.DATEI -> "Datei"
            Zitatart.VIDEO -> "Video"
        }
    }

    private fun nachricht(
        d: Briefdienst,
        n: Nachricht,
        g: Gespraech? = null,
        gespraeche: List<Gespraech> = emptyList(),
        haken: List<Mitgliedsstand> = emptyList(),
    ) = buildJsonObject {
        put("kennung", n.kennung.toString())
        put("aus", n.richtung == Richtung.AUS)
        put("art", n.art.name)
        put("text", n.text)
        put("geloescht", n.geloescht?.name)
        put("zeit", n.zeit)
        put("zustand", n.zustand.name)
        if (n.geloescht == null) {
            n.zitat?.let { put("zitat", zitatzeile(it)) }
            if (n.bearbeitet != null) put("bearbeitet", true)
            if (n.reaktionen.isNotEmpty()) put("reaktionen", reaktionszeile(n.reaktionen.map { it.emoji }))
        }
        n.von?.let { von ->
            val name = gespraeche.firstOrNull { it.konto == von && it.gruppe == null }?.name.orEmpty().ifBlank { g?.gruppe?.nameVon(von).orEmpty() }
            put("von", name)
        }
        if (traegtStand(n)) {
            val offline = d.verbindung != Verbindung.VERBUNDEN
            val wort = if (haken.isEmpty()) standwort(n.zustand, n.sprache) else Gruppenstand(haken).wort()
            put("stand", wort?.text)
            put("fehler", wort?.ton == Standton.FEHLER)
            val warnung = standwarnung(n.zustand, haken, offline) ?: "Noch nicht angekommen".takeIf { d.verfall(n) != null }
            put("warnung", warnung)
        }
        if (n.geloescht == null) {
            n.abstimmung?.let { put("abstimmung", abstimmungJson(it, d.adresse.konto, g, d.kannAbstimmen(n))) }
            if (n.art == Nachrichtenart.TEXT) n.linkvorschau?.let { put("vorschau", vorschauJson(it)) }
        }
        val info = n.anhang?.takeIf { n.geloescht == null } ?: return@buildJsonObject
        val fortschritt = if (n.zustand == Zustand.WARTET && n.richtung == Richtung.AUS) d.sendefortschritt(n.gespraech, n.kennung) else null
        put(
            "anhang",
            buildJsonObject {
                put("zeile", anhangszeile(info.art, info.name, info.groesse, info.stand))
                put("bild", info.stand == Anhangsstand.DA && Anhaenge.zeigbar(info.art, info.groesse))
                put("art", info.art)
                put("laden", info.stand == Anhangsstand.ANTIPPEN || info.stand == Anhangsstand.KAPUTT)
                // Fotos, die noch beim Server liegen (alter Verlauf nach dem Koppeln), holt die Seite beim Hinscrollen.
                put("nachladen", info.stand == Anhangsstand.ANTIPPEN && info.name == null && Anhaenge.zeigbar(info.art, info.groesse))
                put("speichern", info.stand == Anhangsstand.DA && (info.name != null || info.art.startsWith("video/") || Anhaenge.zeigbar(info.art, info.groesse)))
                Medien.spielbar(n)?.let {
                    put("medium", it)
                    put("dauer", info.dauerMs)
                    if (it == "video") put("vorab", info.groesse <= VIDEO_GLEICH_MAX)
                }
                fortschritt?.let { put("prozent", (it.anteil * 100).toInt()) }
            },
        )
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

    private companion object {
        const val FORTSCHRITT_NS = 500_000_000L

        /** So lange darf das Ende dauern, `kern.js` wartet etwas länger. */
        const val ENDE_MS = 60_000L
        val KENNUNG = Regex("[0-9a-f]{32}")
    }
}
