package de.m3n5ch.rohrpost.probe

import android.app.ActivityManager
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.random.Random

/**
 * Probe zur täglichen Sicherung nach Drive (Wahl des Eigentümers vom 31.12.2026), nur für sein Handy, fliegt mit der
 * Automatik wieder raus. Sie beantwortet: Darf die App eine einmal gewählte Datei im Hintergrund überschreiben? Bleibt
 * die alte Fassung heil, wenn die App mitten im Schreiben endet? Wie lange dauert eine große Datei?
 *
 * Geschrieben werden nur Zufallsbytes, nie Nachrichten, Namen oder Schlüssel. Das Protokoll nennt weder die Adresse
 * der Datei noch Fehlertexte.
 */
internal object Driveprobe {
    private const val SPEICHER = "driveprobe"
    private const val ZIEL = "ziel"
    private const val STAND = "stand"
    private const val GROSS = "gross"
    private const val LOG = "log"
    private const val ZEILEN = 60

    const val NACHTS = 4
    private const val GLEICH = 5
    private const val NACHTSTUNDE = 1
    private const val GLEICH_MS = 15 * 60 * 1000L

    const val MB = 1024L * 1024
    const val KLEIN = 5 * MB
    private const val GROSS_MINDESTENS = 100 * MB

    /** Nur ein Schreiben zur selben Zeit. */
    private val sperre = Any()

    fun gewaehlt(kontext: Context): Boolean = speicher(kontext).contains(ZIEL)

    fun protokoll(kontext: Context): String = speicher(kontext).getString(LOG, "").orEmpty()

    /** Merkt sich die gewählte Datei samt dauerhafter Erlaubnis und plant den nächtlichen Lauf. */
    fun waehlen(kontext: Context, ziel: Uri, sicherungsgroesse: Long) {
        if (ziel(kontext) != ziel) freigeben(kontext)
        val dauerhaft = try {
            kontext.contentResolver.takePersistableUriPermission(ziel, rechte)
            "ja"
        } catch (e: Exception) {
            "nein (${e.javaClass.simpleName})"
        }
        speicher(kontext).edit()
            .putString(ZIEL, ziel.toString())
            .putInt(STAND, 0)
            .putLong(GROSS, maxOf(sicherungsgroesse, GROSS_MINDESTENS))
            .commit()
        vermerken(kontext, "Datei gewählt bei ${ziel.authority}, dauerhafte Erlaubnis: $dauerhaft")
        planen(kontext)
    }

    /** Die Größe für den Hintergrundlauf: so groß wie die eigene Sicherung samt Anhängen. */
    fun grossBytes(kontext: Context): Long = speicher(kontext).getLong(GROSS, GROSS_MINDESTENS)

    fun planen(kontext: Context) {
        if (!gewaehlt(kontext)) return
        val planer = kontext.getSystemService(JobScheduler::class.java) ?: return
        if (planer.getPendingJob(NACHTS) != null) return
        // Kein periodischer Auftrag: dessen erster Lauf käme frühestens am Ende der ersten Periode, nicht in der Nacht.
        val auftrag = auftrag(kontext, NACHTS)
            .setRequiresCharging(true)
            .setMinimumLatency(bisNacht(System.currentTimeMillis()))
            .build()
        if (planer.schedule(auftrag) != JobScheduler.RESULT_SUCCESS) vermerken(kontext, "Nachtlauf abgelehnt")
    }

    /** Millisekunden bis zum nächsten Mal 1 Uhr. */
    fun bisNacht(jetzt: Long, zone: TimeZone = TimeZone.getDefault()): Long {
        val nacht = Calendar.getInstance(zone).apply {
            timeInMillis = jetzt
            set(Calendar.HOUR_OF_DAY, NACHTSTUNDE)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= jetzt) add(Calendar.DAY_OF_MONTH, 1)
        }
        return nacht.timeInMillis - jetzt
    }

    /** Ein Lauf frühestens in 15 Minuten, ohne Ladekabel, damit man nicht bis zur Nacht warten muss. */
    fun gleich(kontext: Context) {
        val ergebnis = kontext.getSystemService(JobScheduler::class.java)
            ?.schedule(auftrag(kontext, GLEICH).setMinimumLatency(GLEICH_MS).build())
        val geplant = ergebnis == JobScheduler.RESULT_SUCCESS
        vermerken(kontext, "Hintergrundlauf in 15 Minuten " + if (geplant) "geplant" else "abgelehnt")
    }

    private fun auftrag(kontext: Context, id: Int) =
        JobInfo.Builder(id, ComponentName(kontext, DriveprobeDienst::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED)

    fun beenden(kontext: Context) {
        val planer = kontext.getSystemService(JobScheduler::class.java)
        planer?.cancel(NACHTS)
        planer?.cancel(GLEICH)
        freigeben(kontext)
        // Das Protokoll ist das Ergebnis der Probe und bleibt.
        speicher(kontext).edit().remove(ZIEL).remove(STAND).remove(GROSS).commit()
    }

    private fun freigeben(kontext: Context) {
        val alt = ziel(kontext) ?: return
        try {
            kontext.contentResolver.releasePersistableUriPermission(alt, rechte)
        } catch (_: Exception) {
            // Ohne dauerhafte Erlaubnis gibt es nichts zurückzugeben.
        }
    }

    /** Ob die App gerade sichtbar ist und die Erlaubnis noch dauerhaft gilt, damit ein Erfolg richtig gelesen wird. */
    fun umstaende(kontext: Context): String {
        val prozess = ActivityManager.RunningAppProcessInfo().also(ActivityManager::getMyMemoryState)
        val vorn = prozess.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE
        val ziel = ziel(kontext)
        val dauerhaft = kontext.contentResolver.persistedUriPermissions.any { it.uri == ziel && it.isWritePermission }
        val alter = (SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime()) / 1000
        return "App sichtbar: ${jaNein(vorn)}, Prozess seit $alter s, dauerhafte Erlaubnis: ${jaNein(dauerhaft)}"
    }

    private fun jaNein(wert: Boolean) = if (wert) "ja" else "nein"

    /**
     * Schreibt den nächsten Stand mit [bytes] Zufallsbytes, je Stand ein MB mehr, damit man ihn in Drive an der Größe
     * erkennt. [abbruch] beendet nach der Hälfte den ganzen Prozess, wie ein Absturz mitten im Schreiben.
     */
    fun schreiben(kontext: Context, anlass: String, bytes: Long, abbruch: Boolean = false, gestoppt: () -> Boolean = { false }) {
        synchronized(sperre) {
            val ziel = ziel(kontext) ?: return
            // Während des Wartens angehalten: die Datei gar nicht erst öffnen, sonst wäre die alte Fassung leer.
            if (gestoppt()) return
            val stand = speicher(kontext).getInt(STAND, 0) + 1
            speicher(kontext).edit().putInt(STAND, stand).commit()
            val laenge = bytes + stand * MB
            val was = "$anlass, Stand $stand, ${laenge / MB} MB"
            vermerken(kontext, "$was: Start" + if (abbruch) " (bricht nach der Hälfte ab)" else "")
            val wach = kontext.getSystemService(PowerManager::class.java)
                ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "rohrpost:probe")
            wach?.acquire(30 * 60_000L)
            val beginn = SystemClock.elapsedRealtime()
            try {
                val datei = kontext.contentResolver.openFileDescriptor(ziel, "wt") ?: throw IOException()
                try {
                    val aus = FileOutputStream(datei.fileDescriptor)
                    Probedatei.schreiben(aus, stand, laenge) { geschrieben ->
                        if (gestoppt()) throw IOException()
                        if (abbruch && geschrieben >= laenge / 2) {
                            aus.flush()
                            vermerken(kontext, "$was: Abbruch jetzt")
                            Process.killProcess(Process.myPid())
                        }
                    }
                    datei.close()
                } catch (e: Exception) {
                    // Ein normales Schließen sähe für die Gegenseite wie eine fertige Datei aus.
                    try {
                        datei.closeWithError("Abgebrochen")
                    } catch (_: IOException) {
                    }
                    throw e
                }
                vermerken(kontext, "$was: angenommen nach ${dauer(beginn)}")
            } catch (e: Exception) {
                vermerken(kontext, "$was: gescheitert nach ${dauer(beginn)} (${e.javaClass.simpleName})")
            } finally {
                if (wach?.isHeld == true) wach.release()
            }
        }
    }

    fun nachlesen(kontext: Context) {
        synchronized(sperre) {
            val ziel = ziel(kontext) ?: return
            val ergebnis = try {
                (kontext.contentResolver.openInputStream(ziel) ?: throw IOException()).use(Probedatei::lesen)
            } catch (e: Exception) {
                "gescheitert (${e.javaClass.simpleName})"
            }
            vermerken(kontext, "Nachgelesen: $ergebnis")
        }
    }

    @Synchronized
    fun vermerken(kontext: Context, zeile: String) {
        val zeit = SimpleDateFormat("dd.MM. HH:mm:ss", Locale.GERMANY).format(Date())
        val alle = (protokoll(kontext).lines().filter { it.isNotEmpty() } + "$zeit $zeile").takeLast(ZEILEN)
        speicher(kontext).edit().putString(LOG, alle.joinToString("\n")).commit()
    }

    private val rechte get() = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION

    private fun dauer(beginn: Long) = "${(SystemClock.elapsedRealtime() - beginn) / 1000} s"

    private fun ziel(kontext: Context): Uri? = speicher(kontext).getString(ZIEL, null)?.let(Uri::parse)

    private fun speicher(kontext: Context) = kontext.getSharedPreferences(SPEICHER, Context.MODE_PRIVATE)
}

/** Inhalt der Probedatei: eine Kopfzeile mit Stand und Länge, danach Zufall, damit Drive wirklich alles hochlädt. */
internal object Probedatei {
    private const val PUFFER = 64 * 1024
    private const val KOPF = 64
    private val MUSTER = Regex("ROHRPOST-PROBE stand=(\\d+) bytes=(\\d+) *\n")

    fun kopf(stand: Int, laenge: Long): ByteArray =
        "ROHRPOST-PROBE stand=$stand bytes=$laenge".padEnd(KOPF - 1).plus("\n").encodeToByteArray()

    /** Schreibt Kopf und [laenge] Bytes, [dazwischen] bekommt nach jedem Block die Zahl der bisherigen. */
    fun schreiben(aus: OutputStream, stand: Int, laenge: Long, dazwischen: (Long) -> Unit = {}) {
        aus.write(kopf(stand, laenge))
        val puffer = ByteArray(PUFFER)
        var bisher = 0L
        while (bisher < laenge) {
            Random.nextBytes(puffer)
            val n = minOf(PUFFER.toLong(), laenge - bisher).toInt()
            aus.write(puffer, 0, n)
            bisher += n
            dazwischen(bisher)
        }
    }

    /** Was in der Datei steht und ob sie ganz ist, als Zeile fürs Protokoll. */
    fun lesen(ein: InputStream): String {
        val puffer = ByteArray(PUFFER)
        var da = 0
        while (da < KOPF) {
            val n = ein.read(puffer, da, KOPF - da)
            if (n < 0) break
            da += n
        }
        val treffer = MUSTER.matchEntire(puffer.decodeToString(0, da)) ?: return "kein Probekopf, $da Bytes am Anfang"
        val (stand, soll) = treffer.destructured
        var ist = 0L
        while (true) {
            val n = ein.read(puffer)
            if (n < 0) break
            ist += n
        }
        val urteil = if (ist == soll.toLong()) "ganz" else "UNVOLLSTÄNDIG"
        return "Stand $stand, $urteil ($ist von $soll Bytes)"
    }
}
