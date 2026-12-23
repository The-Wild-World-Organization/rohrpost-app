package de.m3n5ch.rohrpost.push

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import androidx.core.content.ContextCompat

/**
 * Ob gerade jemand den Sperrbildschirm sehen könnte (seit M10b). Android selbst verbirgt den Inhalt einer
 * Benachrichtigung mit `VISIBILITY_PRIVATE` nur, wenn der Mensch in den Einstellungen „Vertrauliche Inhalte
 * ausblenden“ gewählt hat, voreingestellt zeigt es alles. Deshalb baut Rohrpost Benachrichtigungen, solange das
 * Handy gesperrt oder der Bildschirm aus ist, selbst ohne Namen und Text und ersetzt sie nach dem Entsperren.
 */
object Sperre {
    fun verdeckt(kontext: Context): Boolean {
        val gesperrt = kontext.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked ?: true
        val an = kontext.getSystemService(PowerManager::class.java)?.isInteractive ?: false
        return gesperrt || !an
    }

    /**
     * Meldet Bildschirm aus ([aus]) und Entsperren ([entsperrt]), solange der Prozess läuft. Als entsperrt gilt
     * auch ein Bildschirm, der ohne Sperre wieder angeht (Sperre erst nach einer Weile, Smart Lock, keine Sperre).
     * Alles sind Meldungen von Android selbst, andere Apps können sie nicht schicken.
     */
    fun beobachten(kontext: Context, aus: () -> Unit, entsperrt: () -> Unit): BroadcastReceiver {
        val empfaenger = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                when (intent?.action) {
                    Intent.ACTION_SCREEN_OFF -> aus()
                    Intent.ACTION_USER_PRESENT -> entsperrt()
                    Intent.ACTION_SCREEN_ON -> if (!verdeckt(kontext)) entsperrt()
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        ContextCompat.registerReceiver(kontext, empfaenger, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        return empfaenger
    }
}
