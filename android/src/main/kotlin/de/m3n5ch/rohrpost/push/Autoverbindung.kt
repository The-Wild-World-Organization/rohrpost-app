package de.m3n5ch.rohrpost.push

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.os.Build
import androidx.core.content.ContextCompat
import java.util.concurrent.Executors

/**
 * Ob das Handy gerade mit Android Auto verbunden ist (Paket „Android Auto“, Entscheidung des Eigentümers vom
 * 12.12.2026). Dann zeigt der [Melder] Name und Text auch bei gesperrtem Handy, denn im Auto ist es fast immer
 * gesperrt, und Android Auto liest nur vor, was in der Benachrichtigung steht.
 *
 * Gefragt wird wie `CarConnection` aus der Car App Library, ohne die Bibliothek: Android Auto beantwortet eine
 * Anfrage an den Anbieter `androidx.car.app.connection` mit der Spalte `CarConnectionState` (0 nicht verbunden,
 * 1 Auto mit Android an Bord, 2 Android Auto vom Handy) und meldet jeden Wechsel mit einer Rundsendung. Der
 * Anbieter zählt nur, wenn er Android Auto ist (App des Systems oder `gearhead` aus Play), sonst könnte eine
 * fremde App „im Auto“ vortäuschen und so Inhalte auf den Sperrbildschirm holen. Die Rundsendung selbst ist nur ein
 * Anlass, neu zu fragen. Gefragt wird nie auf dem Hauptfaden, sondern auf einem eigenen.
 */
object Autoverbindung {
    private const val ANBIETER = "androidx.car.app.connection"
    private const val SPALTE = "CarConnectionState"
    const val AKTION = "androidx.car.app.connection.action.CAR_CONNECTION_UPDATED"
    private const val PROJEKTION = 2
    private const val ANDROID_AUTO = "com.google.android.projection.gearhead"
    private const val PLAY = "com.android.vending"

    private val faden = Executors.newSingleThreadExecutor { r -> Thread(r, "Autoverbindung").apply { isDaemon = true } }

    /** Fragt Android Auto, blockiert (Anfrage an einen anderen Prozess). Nur auf [faden]. */
    private fun fragen(kontext: Context): Boolean = try {
        val info = kontext.packageManager.resolveContentProvider(ANBIETER, 0)
        if (info == null || !echt(kontext, info.packageName, info.applicationInfo.flags)) {
            false
        } else {
            kontext.contentResolver.query(Uri.Builder().scheme("content").authority(ANBIETER).build(), arrayOf(SPALTE), null, null, null)
                ?.use { c ->
                    val spalte = c.getColumnIndex(SPALTE)
                    stand(if (spalte >= 0 && c.moveToFirst()) c.getInt(spalte) else null)
                } ?: false
        }
    } catch (_: RuntimeException) {
        // Android Auto fehlt, ist abgeschaltet oder antwortet nicht: wie nicht verbunden, dann bleibt alles verdeckt.
        false
    }

    private fun echt(kontext: Context, paket: String, flags: Int): Boolean =
        vomSystem(flags) || (paket == ANDROID_AUTO && installateur(kontext, paket) == PLAY)

    @Suppress("DEPRECATION")
    private fun installateur(kontext: Context, paket: String): String? = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            kontext.packageManager.getInstallSourceInfo(paket).installingPackageName
        } else {
            kontext.packageManager.getInstallerPackageName(paket)
        }
    } catch (_: Exception) {
        null
    }

    /** Reine Regel: nur Android Auto vom Handy zählt, Autos mit eigenem Android zeigen keine Benachrichtigungen des Handys. */
    fun stand(wert: Int?): Boolean = wert == PROJEKTION

    fun vomSystem(flags: Int): Boolean = flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0

    /**
     * Meldet den Stand gleich einmal und dann nach jedem Wechsel, solange der Prozess läuft, immer auf dem eigenen
     * Faden. Android Auto ist eine andere App, deshalb ist der Empfänger exportiert.
     */
    fun beobachten(kontext: Context, stand: (Boolean) -> Unit): BroadcastReceiver {
        val empfaenger = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action != AKTION) return
                val ende = goAsync()
                faden.execute {
                    try {
                        stand(fragen(kontext))
                    } finally {
                        ende.finish()
                    }
                }
            }
        }
        ContextCompat.registerReceiver(kontext, empfaenger, IntentFilter(AKTION), ContextCompat.RECEIVER_EXPORTED)
        faden.execute { stand(fragen(kontext)) }
        return empfaenger
    }
}
