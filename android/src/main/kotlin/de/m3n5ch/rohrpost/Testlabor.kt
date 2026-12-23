package de.m3n5ch.rohrpost

import android.content.Context
import android.provider.Settings

/**
 * Erkennt Googles Testlabor (Firebase Test Lab), in dem auch die Vorab-Berichte der Play Console laufen.
 *
 * Dort tippt ein Roboter jeden Knopf an. Bei „Ich möchte mitmachen“ landete so am 14.12.2026 eine Anfrage
 * von „Test User“ auf dem Handy des Eigentümers. Im Testlabor bietet die App das deshalb nicht an. Google setzt dafür die
 * Systemeinstellung `firebase.test.lab` auf `true` (Firebase-Doku „Test Lab Troubleshooting“).
 */
object Testlabor {
    const val EINSTELLUNG = "firebase.test.lab"

    fun erkannt(wert: String?): Boolean = wert == "true"

    fun laeuft(kontext: Context): Boolean =
        try {
            erkannt(Settings.System.getString(kontext.contentResolver, EINSTELLUNG))
        } catch (_: Exception) {
            false
        }
}
