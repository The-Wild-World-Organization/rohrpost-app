package de.m3n5ch.rohrpost.datei

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.result.contract.ActivityResultContract
import androidx.core.content.IntentCompat

/**
 * Eine Datei, die gleich hinausgehen soll, aus dem Dateidialog oder aus „Teilen“. Nur die Adresse und was Android
 * über sie sagt, nie der Inhalt: Gelesen wird erst beim Senden, direkt in die verschlüsselte Ablage.
 */
class Stueck(val uri: Uri, val name: String, val art: String, val groesse: Long?) {
    val alsFoto: Boolean get() = Datei.alsFoto(art)

    override fun toString(): String = "Stueck($art, $groesse Bytes)"
}

/** Was eine andere App über „Teilen“ geschickt hat (seit M6d): Dateien oder ein Text, etwa ein Link. */
class Geteiltes(val dateien: List<Stueck>, val text: String?, val zuGross: Int = 0) {
    val leer: Boolean get() = dateien.isEmpty() && text.isNullOrBlank() && zuGross == 0

    override fun toString(): String = "Geteiltes(${dateien.size} Dateien)"
}

object Dateien {
    /**
     * Name, Art und Größe einer Adresse, so wie die andere App sie nennt. `null`, wenn Rohrpost sie nicht lesen
     * darf ([Datei.erlaubt]) oder Android nichts über sie weiß. Läuft nicht auf dem Faden der Oberfläche.
     */
    fun lesen(kontext: Context, uri: Uri): Stueck? {
        if (!Datei.erlaubt(uri.scheme, uri.authority, kontext.packageName)) return null
        val aufloeser = kontext.contentResolver
        var name: String? = null
        var groesse: Long? = null
        try {
            aufloeser.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val n = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val g = c.getColumnIndex(OpenableColumns.SIZE)
                    if (n >= 0 && !c.isNull(n)) name = c.getString(n)
                    if (g >= 0 && !c.isNull(g)) groesse = c.getLong(g).takeIf { it >= 0 }
                }
            }
        } catch (_: Exception) {
            return null
        }
        val art = Datei.art(try { aufloeser.getType(uri) } catch (_: Exception) { null })
        return Stueck(uri, Datei.name(name) ?: Datei.OHNE_NAMEN, art, groesse)
    }

    /**
     * Wie viele Bytes die Datei wirklich hat: was Android sagt, sonst einmal durchgezählt (höchstens bis
     * [grenze] + 1). `null`, wenn sie sich nicht lesen lässt.
     */
    fun zaehlen(aufloeser: ContentResolver, stueck: Stueck, grenze: Long): Long? {
        stueck.groesse?.let { return it }
        return try {
            aufloeser.openInputStream(stueck.uri)?.use { ein ->
                val puffer = ByteArray(64 * 1024)
                var summe = 0L
                while (summe <= grenze) {
                    val n = ein.read(puffer)
                    if (n < 0) break
                    summe += n
                }
                puffer.fill(0)
                summe
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Die Adressen und der Text aus einem Intent von „Teilen“ (`SEND` und `SEND_MULTIPLE`), noch ungeprüft.
     * Höchstens [Datei.MAX_TEILEN] Adressen, alles andere aus dem Intent nimmt Rohrpost nicht an.
     */
    fun geteilt(intent: Intent): Pair<List<Uri>, String?>? {
        val adressen = when (intent.action) {
            Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            else -> return null
        }
        val text = if (adressen.isEmpty()) intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.trim()?.takeIf { it.isNotEmpty() } else null
        return adressen.distinct().take(Datei.MAX_TEILEN) to text
    }
}

/**
 * Der Dateidialog von Android zum Speichern (`ACTION_CREATE_DOCUMENT`), mit vorgeschlagenem Namen und Art.
 * Rohrpost sieht nur den einen Ort, den der Mensch wählt, und braucht dafür keine Berechtigung.
 */
class Speichern : ActivityResultContract<Pair<String, String>, Uri?>() {
    override fun createIntent(context: Context, input: Pair<String, String>): Intent =
        Intent(Intent.ACTION_CREATE_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType(input.second)
            .putExtra(Intent.EXTRA_TITLE, input.first)

    override fun parseResult(resultCode: Int, intent: Intent?): Uri? =
        if (resultCode == android.app.Activity.RESULT_OK) intent?.data else null
}
