package de.m3n5ch.rohrpost.sicherung.drive

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import java.io.IOException
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Antwort von Google. Die Namen der Kopfzeilen sind kleingeschrieben. */
internal class Antwort(val code: Int, val kopf: Map<String, String> = emptyMap(), val text: String = "")

/** Die Leitung zu Google, im Test durch ein nachgestelltes Drive ersetzt. */
internal interface Drivenetz {
    fun anfrage(methode: String, adresse: String, kopf: Map<String, String>, koerper: ByteArray? = null, laenge: Int = 0): Antwort

    /** Holt [adresse] nach [ziel] und liefert den Antwortcode. */
    fun laden(adresse: String, kopf: Map<String, String>, ziel: OutputStream, gelesen: (Long) -> Unit): Int
}

/** [Drivenetz] über die Plattform. Spricht nur mit [HOST], auch wenn eine Antwort woandershin zeigt. */
internal class Googleleitung : Drivenetz {
    private fun verbindung(methode: String, adresse: String, kopf: Map<String, String>): HttpURLConnection {
        if (!adresse.startsWith("$HOST/")) throw IOException()
        return (URL(adresse).openConnection() as HttpURLConnection).apply {
            requestMethod = methode
            // 308 heißt bei Google „weiter hochladen“ und ist keine Umleitung.
            instanceFollowRedirects = false
            connectTimeout = 30_000
            readTimeout = 120_000
            kopf.forEach { (name, wert) -> setRequestProperty(name, wert) }
        }
    }

    override fun anfrage(methode: String, adresse: String, kopf: Map<String, String>, koerper: ByteArray?, laenge: Int): Antwort {
        val v = verbindung(methode, adresse, kopf)
        try {
            if (koerper != null) {
                v.doOutput = true
                v.setFixedLengthStreamingMode(laenge)
                v.outputStream.use { it.write(koerper, 0, laenge) }
            }
            val code = v.responseCode
            val text = (if (code >= 400) v.errorStream else v.inputStream)?.use { it.readBytes().decodeToString() }.orEmpty()
            val kopfzeilen = v.headerFields.entries.filter { it.key != null }
                .associate { it.key.lowercase() to it.value.first() }
            return Antwort(code, kopfzeilen, text)
        } finally {
            v.disconnect()
        }
    }

    override fun laden(adresse: String, kopf: Map<String, String>, ziel: OutputStream, gelesen: (Long) -> Unit): Int {
        val v = verbindung("GET", adresse, kopf)
        try {
            val code = v.responseCode
            if (code != 200) return code
            var bisher = 0L
            v.inputStream.use { ein ->
                val puffer = ByteArray(64 * 1024)
                while (true) {
                    val n = ein.read(puffer)
                    if (n < 0) break
                    ziel.write(puffer, 0, n)
                    bisher += n
                    gelesen(bisher)
                }
            }
            return code
        } finally {
            v.disconnect()
        }
    }

    companion object {
        const val HOST = "https://www.googleapis.com"
    }
}

/** Was schiefging, ohne Einzelheiten (Regel 4). */
internal enum class Driveproblem { ZUGANG, VOLL, SONST }

internal class Drivefehler(val problem: Driveproblem) : IOException()

/** Eine Datei, die Rohrpost in Drive angelegt hat. */
internal data class Drivedatei(
    val id: String,
    val groesse: Long,
    val md5: String,
    val erstellt: String,
    val gross: Boolean,
    val konto: String,
    val geraet: String,
)

/** Wie weit ein Upload ist. */
internal sealed interface Uploadstand {
    data class Weiter(val ab: Long) : Uploadstand
    data class Fertig(val id: String, val groesse: Long, val md5: String) : Uploadstand

    /** Die Sitzung ist abgelaufen, der Upload beginnt von vorn. */
    data object Weg : Uploadstand
}

/** Die wenigen Aufrufe der Drive API v3, die die tägliche Sicherung braucht. */
internal class Driveapi(
    private val netz: Drivenetz,
    private var token: String,
    /** Liefert für einen abgelaufenen Zugang einen neuen, `null`, wenn es keinen gibt. Ein Zugang gilt eine Stunde. */
    private val erneuern: (String) -> String? = { null },
) {
    /** Schickt [ruf] mit dem Zugang, nach 401 noch einmal mit einem neuen. */
    private fun <T> mitZugang(code: (T) -> Int, ruf: (Map<String, String>) -> T): T {
        val erste = ruf(mapOf("Authorization" to "Bearer $token"))
        if (code(erste) != 401) return erste
        token = erneuern(token) ?: return erste
        return ruf(mapOf("Authorization" to "Bearer $token"))
    }

    private fun anfrage(methode: String, adresse: String, kopf: Map<String, String> = emptyMap(), koerper: ByteArray? = null, laenge: Int = 0): Antwort =
        mitZugang(Antwort::code) { netz.anfrage(methode, adresse, it + kopf, koerper, laenge) }

    /** Der Ordner „Rohrpost“, angelegt, wenn er fehlt. Mit `drive.file` sieht die App nur, was sie selbst anlegt. */
    fun ordner(): String {
        val frage = "name='$ORDNER' and mimeType='$ORDNERART' and trashed=false"
        val gefunden = json(rufen("GET", "$DATEIEN?q=${kodiert(frage)}&fields=files(id)"))["files"] as? JsonArray
        (gefunden?.firstOrNull() as? JsonObject)?.let { return it.text("id") }
        val neu = buildJsonObject {
            put("name", JsonPrimitive(ORDNER))
            put("mimeType", JsonPrimitive(ORDNERART))
        }.toString().encodeToByteArray()
        return json(rufen("POST", "$DATEIEN?fields=id", mapOf("Content-Type" to JSON_ART), neu)).text("id")
    }

    /**
     * Alle Sicherungen in [ordner], ohne Angabe in der ganzen Drive: Auch in einem umbenannten Ordner oder verschoben
     * zählen sie, Rohrpost erkennt sie an ihrer Kennzeichnung.
     */
    fun dateien(ordner: String? = null): List<Drivedatei> {
        val liste = mutableListOf<Drivedatei>()
        var seite = ""
        do {
            val frage = if (ordner == null) "trashed=false" else "'$ordner' in parents and trashed=false"
            val antwort = json(
                rufen("GET", "$DATEIEN?q=${kodiert(frage)}&pageSize=100&fields=nextPageToken,files($FELDER)$seite"),
            )
            (antwort["files"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>().forEach { d ->
                val merkmale = d["appProperties"] as? JsonObject ?: return@forEach
                liste += Drivedatei(
                    id = d.text("id"),
                    groesse = d.text("size").toLongOrNull() ?: -1,
                    md5 = d.text("md5Checksum"),
                    erstellt = d.text("createdTime"),
                    gross = merkmale.text("art") == GROSS,
                    konto = merkmale.text("konto"),
                    geraet = merkmale.text("geraet"),
                )
            }
            val weiter = antwort.text("nextPageToken")
            seite = "&pageToken=${kodiert(weiter)}"
        } while (weiter.isNotEmpty())
        return liste
    }

    /** Legt eine neue Datei an und liefert die Adresse, an die ihr Inhalt geht. */
    fun beginnen(ordner: String, name: String, laenge: Long, gross: Boolean, konto: String, geraet: String): String {
        val angaben = buildJsonObject {
            put("name", JsonPrimitive(name))
            put("parents", buildJsonArray { add(JsonPrimitive(ordner)) })
            put(
                "appProperties",
                buildJsonObject {
                    put("art", JsonPrimitive(if (gross) GROSS else KLEIN))
                    put("konto", JsonPrimitive(konto))
                    put("geraet", JsonPrimitive(geraet))
                },
            )
        }.toString().encodeToByteArray()
        val kopf = mapOf("Content-Type" to JSON_ART, "X-Upload-Content-Type" to INHALTSART, "X-Upload-Content-Length" to "$laenge")
        val antwort = anfrage("POST", "$HOCHLADEN?uploadType=resumable&fields=id,size,md5Checksum", kopf, angaben, angaben.size)
        if (antwort.code != 200) throw fehler(antwort)
        return antwort.kopf["location"] ?: throw Drivefehler(Driveproblem.SONST)
    }

    /** Fragt, wie viel von der Sitzung schon bei Google ist. */
    fun stand(sitzung: String, laenge: Long): Uploadstand =
        uploadstand(anfrage("PUT", sitzung, mapOf("Content-Range" to "bytes */$laenge"), ByteArray(0), 0))

    /** Schickt das Stück ab [ab]. Alle Stücke außer dem letzten sind ein Vielfaches von 256 KiB. */
    fun stueck(sitzung: String, daten: ByteArray, anzahl: Int, ab: Long, laenge: Long): Uploadstand {
        val kopf = mapOf("Content-Range" to "bytes $ab-${ab + anzahl - 1}/$laenge")
        return uploadstand(anfrage("PUT", sitzung, kopf, daten, anzahl))
    }

    private fun uploadstand(antwort: Antwort): Uploadstand = when (antwort.code) {
        200, 201 -> json(antwort).let { Uploadstand.Fertig(it.text("id"), it.text("size").toLongOrNull() ?: -1, it.text("md5Checksum")) }
        308 -> Uploadstand.Weiter(antwort.kopf["range"]?.substringAfter('-')?.toLongOrNull()?.plus(1) ?: 0)
        // Später geht es an derselben Stelle weiter.
        408, 429 -> throw fehler(antwort)
        in 400..499 -> {
            val fehler = fehler(antwort)
            if (fehler.problem != Driveproblem.SONST || antwort.code == 403 && "ateLimitExceeded" in antwort.text) throw fehler
            // Jede andere Ablehnung heißt bei Google: Die Sitzung taugt nicht mehr.
            Uploadstand.Weg
        }
        else -> throw fehler(antwort)
    }

    fun loeschen(id: String) {
        val antwort = anfrage("DELETE", "$DATEIEN/${kodiert(id)}")
        if (antwort.code !in 200..299 && antwort.code != 404) throw fehler(antwort)
    }

    fun laden(id: String, ziel: OutputStream, gelesen: (Long) -> Unit) {
        val code = mitZugang<Int>({ it }) { netz.laden("$DATEIEN/${kodiert(id)}?alt=media", it, ziel, gelesen) }
        if (code != 200) throw fehler(Antwort(code))
    }

    private fun rufen(methode: String, adresse: String, kopf: Map<String, String> = emptyMap(), koerper: ByteArray? = null): Antwort {
        val antwort = anfrage(methode, adresse, kopf, koerper, koerper?.size ?: 0)
        if (antwort.code != 200) throw fehler(antwort)
        return antwort
    }

    private fun fehler(antwort: Antwort) = Drivefehler(
        when {
            "storageQuotaExceeded" in antwort.text -> Driveproblem.VOLL
            antwort.code == 401 || "insufficientPermissions" in antwort.text -> Driveproblem.ZUGANG
            else -> Driveproblem.SONST
        },
    )

    private fun json(antwort: Antwort): JsonObject =
        runCatching { Json.parseToJsonElement(antwort.text) as JsonObject }.getOrNull() ?: throw Drivefehler(Driveproblem.SONST)

    private fun JsonObject.text(name: String): String = (this[name] as? JsonPrimitive)?.contentOrNull.orEmpty()

    private fun kodiert(text: String) = URLEncoder.encode(text, "UTF-8")

    private companion object {
        const val DATEIEN = "${Googleleitung.HOST}/drive/v3/files"
        const val HOCHLADEN = "${Googleleitung.HOST}/upload/drive/v3/files"
        const val ORDNER = "Rohrpost"
        const val ORDNERART = "application/vnd.google-apps.folder"
        const val JSON_ART = "application/json; charset=UTF-8"
        const val INHALTSART = "application/octet-stream"
        const val FELDER = "id,size,md5Checksum,createdTime,appProperties"
        const val GROSS = "gross"
        const val KLEIN = "klein"
    }
}
