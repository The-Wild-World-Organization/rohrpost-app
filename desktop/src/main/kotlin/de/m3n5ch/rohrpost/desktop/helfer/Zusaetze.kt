package de.m3n5ch.rohrpost.desktop.helfer

import de.m3n5ch.rohrpost.desktop.Schluesselwechsel
import de.m3n5ch.rohrpost.desktop.Suche
import de.m3n5ch.rohrpost.desktop.Suchtreffer
import de.m3n5ch.rohrpost.desktop.aufzaehlen
import de.m3n5ch.rohrpost.desktop.linkrechner
import de.m3n5ch.rohrpost.desktop.neuerSchluesselText
import de.m3n5ch.rohrpost.desktop.neueSchluessel
import de.m3n5ch.rohrpost.desktop.schluesselwechsel
import de.m3n5ch.rohrpost.desktop.stimmname
import de.m3n5ch.rohrpost.desktop.wechseltext
import de.m3n5ch.rohrpost.desktop.wechseltitel
import de.m3n5ch.rohrpost.kern.Abstimmungsstand
import de.m3n5ch.rohrpost.kern.Briefdienst
import de.m3n5ch.rohrpost.kern.Gespraech
import de.m3n5ch.rohrpost.kern.Linkvorschau
import de.m3n5ch.rohrpost.kern.Richtung
import java.io.ByteArrayInputStream
import java.util.Base64
import javax.imageio.ImageIO
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

// Was das Chatfenster für Suche, Schlüsselhinweis, Abstimmungen und Link-Vorschau vom Kern bekommt. Regeln und
// Wortlaut sind dieselben wie in der bisherigen App (`Suche.kt`, `Schluesselwechsel.kt`, `Linkkarte.kt`).

/** Kennungen der Treffer im Gespräch, älteste zuerst. */
internal fun sucheImChat(d: Briefdienst, konto: String, suche: String) =
    JsonArray(Suche.treffer(d.verlauf.nachrichten(konto), suche).map { JsonPrimitive(it.kennung.toString()) })

/** Treffer über alle Chats, neueste zuerst. Gelesen wird nur lokal, gemerkt wird nichts. */
internal fun sucheUeberall(d: Briefdienst, suche: String): JsonArray {
    if (!Suche.gueltig(suche, Suche.MIN_ALLE)) return JsonArray(emptyList())
    val treffer = d.verlauf.gespraeche().flatMap { g ->
        d.verlauf.nachrichten(g.konto).mapNotNull { n ->
            Suche.treffertext(n, suche)?.let { Suchtreffer(g.konto, g.name, g.gruppe != null, n.kennung.toString(), it, n.zeit, n.richtung == Richtung.AUS) }
        }
    }
    return buildJsonArray {
        for (t in treffer.sortedByDescending { it.zeit }.take(Suche.MAX_TREFFER)) {
            val stueck = Suche.ausschnitt(t.text, suche) ?: continue
            add(
                buildJsonObject {
                    put("konto", t.konto)
                    put("name", t.name)
                    put("gruppe", t.gruppe)
                    put("kennung", t.kennung)
                    put("zeit", t.zeit)
                    put("vor", (if (t.eigen) "Du: " else "") + stueck.vor)
                    put("treffer", stueck.treffer)
                    put("nach", stueck.nach)
                },
            )
        }
    }
}

/** Die beiden Hinweise zu neuen Schlüsseln im Gespräch [konto], je `null`, wenn es nichts zu sagen gibt. */
internal fun schluessel(d: Briefdienst, konto: String): JsonObject {
    val g = d.verlauf.gespraeche().firstOrNull { it.konto == konto }
    val zuZweit = g?.gruppe == null
    val wechsel = schluesselwechsel(g, d.adresse.konto, d::schluesselmarke, d::vertrauen)
    val neue = neueSchluessel(g, d.adresse.konto, d.neueSchluessel())
    fun kasten(wer: List<Schluesselwechsel>, text: (String) -> String): kotlinx.serialization.json.JsonElement {
        if (wer.isEmpty()) return JsonNull
        val namen = aufzaehlen(wer.map { it.name.ifBlank { "Unbekannt" } })
        return buildJsonObject {
            put("titel", wechseltitel(namen))
            put("text", text(namen))
            put("wer", JsonArray(wer.map { w -> buildJsonObject { put("konto", w.konto); put("marke", w.marke) } }))
        }
    }
    return buildJsonObject {
        put("wechsel", kasten(wechsel) { wechseltext(it, zuZweit) })
        put("neu", kasten(neue, ::neuerSchluesselText))
        // Zu zweit ginge nichts hinaus, der Hinweis steht an der Stelle des Felds.
        put("gesperrt", zuZweit && wechsel.isNotEmpty())
    }
}

internal fun abstimmungJson(a: Abstimmungsstand, ich: String, g: Gespraech?, kann: Boolean) = buildJsonObject {
    val eigene = a.auswahlVon(ich)
    put("mehrere", a.mehrere)
    put("beendet", a.beendet != null)
    put("kann", kann)
    put("stimmen", a.stimmen.count { it.auswahl.isNotEmpty() })
    put(
        "antworten",
        JsonArray(
            a.antworten.mapIndexed { i, text ->
                val wer = a.waehler(i)
                buildJsonObject {
                    put("text", text)
                    put("gewaehlt", i in eigene)
                    put("wer", JsonArray(wer.map { JsonPrimitive(stimmname(it, ich, g)) }))
                }
            },
        ),
    )
}

/** Die Vorschau kam von einem anderen Gerät: Ein Bild geht nur mit vernünftigen Maßen an die Seite. */
internal fun vorschauJson(v: Linkvorschau) = buildJsonObject {
    put("url", v.url)
    put("titel", v.titel)
    put("beschreibung", v.beschreibung)
    put("rechner", linkrechner(v.url))
    v.bild?.takeIf(::bildmassePassen)?.let { put("bild", Base64.getEncoder().encodeToString(it)) }
}

private const val BILD_KANTE_MAX = 1024

private fun bildmassePassen(bytes: ByteArray): Boolean = runCatching {
    ImageIO.createImageInputStream(ByteArrayInputStream(bytes)).use { ein ->
        val leser = ImageIO.getImageReaders(ein).next()
        try {
            leser.input = ein
            leser.getWidth(0) in 1..BILD_KANTE_MAX && leser.getHeight(0) in 1..BILD_KANTE_MAX
        } finally {
            leser.dispose()
        }
    }
}.getOrDefault(false)
