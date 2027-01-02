package de.m3n5ch.rohrpost.sicherung

import android.content.ClipData
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.m3n5ch.rohrpost.RohrpostActivity
import de.m3n5ch.rohrpost.datei.Teilanbieter
import de.m3n5ch.rohrpost.kern.Brieftraeger
import de.m3n5ch.rohrpost.kern.Fehlerart
import de.m3n5ch.rohrpost.kern.Protokollfehler
import de.m3n5ch.rohrpost.kern.Sicherungscode
import de.m3n5ch.rohrpost.ui.Dateiarbeit
import de.m3n5ch.rohrpost.ui.Dateiausgang
import de.m3n5ch.rohrpost.ui.Dateistand
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.DigestInputStream
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

private val Dateistand.fragtCode get() = ausgang == Dateiausgang.CODE || ausgang == Dateiausgang.CODE_FALSCH

/** Nach dem Einspielen mehrerer Dateien: was zu zeigen ist, was schon feststeht, und welche noch einen Code brauchen. */
internal class Einspielrest<T>(val stand: Dateistand, val bisher: Dateistand, val offen: List<T>) {
    companion object {
        val LEER = Dateistand(Dateiarbeit.EINSPIELEN, Dateiausgang.FERTIG)
    }
}

/**
 * Spielt [dateien] der Reihe nach ein. Dateien von verschiedenen Handys haben verschiedene Notfallcodes: Eine, die nicht
 * aufgeht, hält die anderen nicht auf, sie bleibt offen, und die Oberfläche fragt nur für sie nach dem Code.
 */
internal fun <T> einspielenNacheinander(dateien: List<T>, bisher: Dateistand, versuch: (T) -> Dateistand): Einspielrest<T> {
    var gesamt = bisher
    val offen = mutableListOf<T>()
    var frage: Dateiausgang? = null
    for (datei in dateien) {
        val s = versuch(datei)
        if (s.fragtCode) {
            offen += datei
            frage = s.ausgang
            continue
        }
        gesamt = gesamt.copy(
            ausgang = if (gesamt.ausgang == Dateiausgang.FERTIG) s.ausgang else gesamt.ausgang,
            nachrichten = gesamt.nachrichten + s.nachrichten,
            fehlen = s.fehlen,
        )
    }
    // Öffnete der getippte Code schon eine Datei, war er nicht falsch, für die übrigen braucht es nur einen anderen.
    if (frage == Dateiausgang.CODE_FALSCH && offen.size < dateien.size) frage = Dateiausgang.CODE
    return Einspielrest(if (frage == null) gesamt else gesamt.copy(ausgang = frage), gesamt, offen)
}

/**
 * Chats als Datei (Paket „Chats als Datei“, Wahl des Eigentümers vom 27.12.2026): speichern, weitergeben, einspielen.
 * Wohin, entscheidet der Mensch im Fenster von Android. Rohrpost kennt keinen Anbieter und tut nichts von selbst.
 *
 * Es gibt zwei Wege hinaus, weil nicht jede App beide kann: „Speichern“ (`ACTION_CREATE_DOCUMENT`, etwa Ordner auf dem
 * Handy und Google Drive) schreibt gleich ans Ziel. „Weitergeben“ (`ACTION_SEND`, etwa OneDrive, das im
 * Speicherfenster fehlt) legt die fertige, verschlüsselte Datei erst in den Zwischenspeicher: Die andere App liest sie
 * in Ruhe, auch noch, wenn Rohrpost inzwischen beendet ist.
 *
 * Läuft auf eigenen Fäden, die Zustellung wartet nicht, und unabhängig von der Seite, die gerade offen ist.
 */
class Dateisicherung(
    private val kontext: Context,
    /** Schlüssel der App, die mit in die Sicherung gehen. */
    private val app: Set<String>,
    private val brieftraeger: () -> Brieftraeger?,
) {
    private val bereich = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Was gerade läuft oder zuletzt ausging. `null`, wenn es nichts zu zeigen gibt. */
    var stand: Dateistand? by mutableStateOf(null)
        private set

    /** Dateien, für die der Notfallcode fehlt, was die anderen brachten, und was mit erledigten geschieht. */
    private class Offen(val rest: Einspielrest<Uri>, val fertig: (Uri) -> Unit)

    private var einzuspielen: Offen? = null

    /** Vorschlag für den Namen im Speicherfenster. */
    fun name(): String = dateiname(System.currentTimeMillis())

    /** Räumt den Hinweis weg, wenn nichts läuft. */
    fun erledigt() {
        if (stand?.laeuft != true) {
            stand = null
            val offen = einzuspielen ?: return
            einzuspielen = null
            bereich.launch { offen.rest.offen.forEach(offen.fertig) }
        }
    }

    @Synchronized
    private fun anfangen(arbeit: Dateiarbeit): Boolean {
        if (stand?.laeuft == true) return false
        stand = Dateistand(arbeit)
        return true
    }

    private fun prozent(arbeit: Dateiarbeit, bisher: Long, gesamt: Long) {
        val neu = if (gesamt <= 0) null else (bisher * 100 / gesamt).toInt().coerceIn(0, 100)
        val alt = stand
        if (alt?.arbeit == arbeit && alt.laeuft && alt.prozent != neu) stand = alt.copy(prozent = neu)
    }

    /** Schreibt die Datei dorthin, wo der Mensch sie haben will. */
    fun speichern(ziel: Uri) {
        if (!anfangen(Dateiarbeit.SPEICHERN)) return
        bereich.launch { stand = wach(Dateiarbeit.SPEICHERN) { speichernJetzt(ziel) } }
    }

    private fun speichernJetzt(ziel: Uri): Dateistand {
        val arbeit = Dateiarbeit.SPEICHERN
        val aufloeser = kontext.contentResolver
        val b = brieftraeger() ?: return Dateistand(arbeit, Dateiausgang.GESCHEITERT)
        val summe = MessageDigest.getInstance("SHA-256")
        // Wer im Speicherfenster eine vorhandene Datei ersetzt, behält sie, wenn schon das Öffnen scheitert.
        var unsere = istLeer(ziel)
        fun wegwerfen() {
            if (!unsere) return
            try {
                DocumentsContract.deleteDocument(aufloeser, ziel)
            } catch (_: Exception) {
                // Manche Orte lassen nicht löschen, dann bleibt eine unvollständige Datei
            }
        }
        val bericht = try {
            val aus = aufloeser.openOutputStream(ziel, "wt") ?: throw IOException()
            unsere = true
            schreiben(b, DigestOutputStream(aus, summe), arbeit)
        } catch (_: Exception) {
            // Ohne Einzelheiten (Regel 4): Speicher voll, Anbieter weg, Datei nicht beschreibbar
            wegwerfen()
            return Dateistand(arbeit, Dateiausgang.GESCHEITERT)
        }
        // Nachlesen. Ein Anbieter, der noch hochlädt, darf das ablehnen: Dann sagt Rohrpost, dass es nicht geprüft ist.
        val geprueft = try {
            val nach = MessageDigest.getInstance("SHA-256")
            val ein = aufloeser.openInputStream(ziel) ?: throw IOException()
            DigestInputStream(ein, nach).use { durchlesen(it) }
            MessageDigest.isEqual(summe.digest(), nach.digest())
        } catch (_: Exception) {
            null
        }
        // Ganz gelesen, aber anders als geschrieben: Diese Datei ginge nie wieder auf.
        if (geprueft == false) {
            wegwerfen()
            return Dateistand(arbeit, Dateiausgang.GESCHEITERT)
        }
        try {
            b.dateiVermerken()
        } catch (_: Exception) {
            // Etwa Speicher voll: Die Datei selbst ist trotzdem gut.
        }
        val ausgang = if (geprueft == true) Dateiausgang.FERTIG else Dateiausgang.UNGEPRUEFT
        return Dateistand(arbeit, ausgang, nachrichten = bericht.nachrichten, fehlen = bericht.anhaengeFehlen, nichtGeladen = bericht.nichtGeladen)
    }

    /** Hat das Speicherfenster [ziel] gerade erst leer angelegt? Im Zweifel nein. */
    private fun istLeer(ziel: Uri): Boolean = try {
        kontext.contentResolver.query(ziel, arrayOf(OpenableColumns.SIZE), null, null, null)?.use {
            it.moveToFirst() && !it.isNull(0) && it.getLong(0) == 0L
        } ?: false
    } catch (_: Exception) {
        false
    }

    private fun schreiben(b: Brieftraeger, aus: OutputStream, arbeit: Dateiarbeit) =
        BufferedOutputStream(aus, PUFFER).use { gepuffert ->
            b.inDateiSichern(gepuffert, app) { bisher, gesamt -> prozent(arbeit, bisher, gesamt) }
        }

    /**
     * Baut die Datei im Zwischenspeicher und liefert die Auswahl von Android dafür, `null`, wenn es nicht klappt oder
     * schon etwas läuft. Der Intent steht danach auch in [stand], falls der Mensch inzwischen woanders war.
     */
    suspend fun weitergeben(): Intent? {
        if (!anfangen(Dateiarbeit.WEITERGEBEN)) return null
        return bereich.async {
            wach(Dateiarbeit.WEITERGEBEN) { weitergebenJetzt() }.also { stand = it }.weitergeben
        }.await()
    }

    private fun weitergebenJetzt(): Dateistand {
        val arbeit = Dateiarbeit.WEITERGEBEN
        val b = brieftraeger() ?: return Dateistand(arbeit, Dateiausgang.GESCHEITERT)
        ordner(kontext).listFiles()?.forEach { it.deleteRecursively() }
        // Jede Weitergabe hat ihre eigene Adresse: Eine App, die noch die vorige holt, bekommt nie eine halbe Datei.
        val marke = UUID.randomUUID().toString()
        val ordner = File(ordner(kontext), marke)
        if (!ordner.isDirectory && !ordner.mkdirs()) return Dateistand(arbeit, Dateiausgang.GESCHEITERT)
        if (ordner.usableSpace < b.dateigroesse() + LUFT) return Dateistand(arbeit, Dateiausgang.KEIN_PLATZ)
        val name = name()
        val datei = File(ordner, name)
        val bericht = try {
            schreiben(b, datei.outputStream(), arbeit)
        } catch (_: Exception) {
            ordner.deleteRecursively()
            return Dateistand(arbeit, Dateiausgang.GESCHEITERT)
        }
        val uri = Teilanbieter.sicherung(kontext, marke, name)
        val senden = Intent(Intent.ACTION_SEND).setType(ART)
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        senden.clipData = ClipData.newRawUri(name, uri)
        val auswahl = Intent.createChooser(senden, null)
            .putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(ComponentName(kontext, RohrpostActivity::class.java)))
        return Dateistand(arbeit, Dateiausgang.FERTIG, nachrichten = bericht.nachrichten, fehlen = bericht.anhaengeFehlen, nichtGeladen = bericht.nichtGeladen, weitergeben = auswahl)
    }

    /** Ist [uri] lesbar und beginnt wie eine Sicherungsdatei? */
    fun passt(uri: Uri): Boolean = try {
        oeffnen(uri).use(Brieftraeger::istSicherungsdatei)
    } catch (_: Exception) {
        false
    }

    fun oeffnen(uri: Uri): InputStream =
        BufferedInputStream(kontext.contentResolver.openInputStream(uri) ?: throw IOException(), PUFFER)

    /** Holt Chats aus [uri] dazu. Öffnet der Notfallcode dieses Handys die Datei nicht, fragt die Oberfläche nach dem alten. */
    fun einspielen(uri: Uri) = einspielen(listOf(uri)) {}

    /**
     * Mehrere Dateien nacheinander, die neueste zuerst (aus Drive: die kleine, dann die große). [fertig] bekommt jede,
     * sobald sie niemand mehr braucht. `false`, wenn gerade eine andere Arbeit läuft.
     */
    fun einspielen(uris: List<Uri>, fertig: (Uri) -> Unit): Boolean =
        einspielen(Einspielrest(Einspielrest.LEER, Einspielrest.LEER, uris), null, fertig)

    /** Noch einmal die Dateien, die offen blieben, mit dem getippten Notfallcode von damals. */
    fun einspielenMit(eingabe: String) {
        val offen = einzuspielen ?: return
        val code = Sicherungscode.lesen(eingabe) ?: return
        einspielen(offen.rest, code, offen.fertig)
    }

    private fun einspielen(vorher: Einspielrest<Uri>, code: Sicherungscode?, fertig: (Uri) -> Unit): Boolean {
        if (!anfangen(Dateiarbeit.EINSPIELEN)) return false
        bereich.launch {
            stand = wach(Dateiarbeit.EINSPIELEN) {
                val rest = einspielenNacheinander(vorher.offen, vorher.bisher) { uri ->
                    einspielenJetzt(uri, code).also { if (!it.fragtCode) fertig(uri) }
                }
                einzuspielen = Offen(rest, fertig).takeIf { rest.offen.isNotEmpty() }
                rest.stand
            }
        }
        return true
    }

    private fun einspielenJetzt(uri: Uri, code: Sicherungscode?): Dateistand {
        val arbeit = Dateiarbeit.EINSPIELEN
        val b = brieftraeger() ?: return Dateistand(arbeit, Dateiausgang.GESCHEITERT)
        if (!passt(uri)) return Dateistand(arbeit, Dateiausgang.KEINE_DATEI)
        val gesamt = try {
            kontext.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1
        } catch (_: Exception) {
            -1
        }
        return try {
            val bericht = b.ausDateiEinspielen({ oeffnen(uri) }, code ?: b.sicherungscode(), app) { prozent(arbeit, it, gesamt) }
            val ausgang = if (bericht.abgeschnitten) Dateiausgang.ABGESCHNITTEN else Dateiausgang.FERTIG
            Dateistand(arbeit, ausgang, nachrichten = bericht.nachrichten, fehlen = bericht.anhaengeFehlen)
        } catch (e: Protokollfehler) {
            val ausgang = when {
                e.art != Fehlerart.UNGUELTIG -> Dateiausgang.GESCHEITERT
                code == null -> Dateiausgang.CODE
                else -> Dateiausgang.CODE_FALSCH
            }
            Dateistand(arbeit, ausgang)
        } catch (_: Exception) {
            Dateistand(arbeit, Dateiausgang.GESCHEITERT)
        }
    }

    private fun durchlesen(ein: InputStream) {
        val puffer = ByteArray(PUFFER)
        while (ein.read(puffer) >= 0) {
            // Nur zählen lassen, der Inhalt selbst zählt nicht.
        }
    }

    /**
     * Hält die CPU wach, solange die Datei entsteht. Höchstens eine halbe Stunde, dann entscheidet Android. Was unterwegs
     * unerwartet scheitert, wird zum Ergebnis statt zum Absturz.
     */
    private inline fun wach(art: Dateiarbeit, arbeit: () -> Dateistand): Dateistand {
        val sperre = (kontext.getSystemService(Context.POWER_SERVICE) as? PowerManager)
            ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "rohrpost:datei")
        sperre?.acquire(30 * 60_000L)
        try {
            return arbeit()
        } catch (_: Exception) {
            return Dateistand(art, Dateiausgang.GESCHEITERT)
        } finally {
            if (sperre?.isHeld == true) sperre.release()
        }
    }

    /** Löscht eine weitergegebene Datei, die seit einem Tag liegt. Bis dahin hat die andere App sie geholt. */
    fun aufraeumen() {
        bereich.launch {
            val alt = System.currentTimeMillis() - AUFHEBEN_MS
            ordner(kontext).listFiles()?.filter { it.lastModified() < alt }?.forEach { it.deleteRecursively() }
        }
    }

    companion object {
        /** Neutrale Art: Andere Apps sollen die Datei nur aufheben, nicht öffnen oder umwandeln. */
        const val ART = "application/octet-stream"
        private const val PUFFER = 64 * 1024
        private const val LUFT = 200L * 1024 * 1024
        private const val AUFHEBEN_MS = 24L * 60 * 60 * 1000
        private val NAME = Regex("Rohrpost-Chats-\\d{4}-\\d{2}-\\d{2}\\.rohrpost")

        fun dateiname(zeit: Long): String = "Rohrpost-Chats-${SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date(zeit))}.rohrpost"

        /** Marke einer Weitergabe, Teil ihrer Adresse und Name ihres Ordners. */
        private val MARKE = Regex("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")

        fun istMarke(marke: String?): Boolean = marke != null && MARKE.matches(marke)

        fun istName(name: String?): Boolean = name != null && NAME.matches(name)

        private fun ordner(kontext: Context) = File(kontext.cacheDir, "sicherungsdatei")

        /** Die Datei zum Weitergeben, nur unter einer Marke und einem Namen, die Rohrpost selbst vergibt. */
        fun datei(kontext: Context, marke: String?, name: String?): File? =
            if (istMarke(marke) && istName(name)) File(File(ordner(kontext), marke!!), name!!).takeIf { it.isFile } else null
    }
}
