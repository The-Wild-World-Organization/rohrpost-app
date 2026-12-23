package de.m3n5ch.rohrpost.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.Window
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext
import java.util.WeakHashMap

/**
 * Screenshots sind in Rohrpost erlaubt (AGENTS.md Regel 5, Entscheidung des Eigentümers vom 07.12.2026). Nur
 * Seiten mit einem Geheimnis, mit dem sich ein Konto übernehmen lässt, sperren das Fenster, solange sie zu sehen
 * sind: Notfallblatt, Eingabe des Notfallcodes, QR-Code einer Einladung und einer Ersatzeinladung. So kommt der
 * Code auch nicht in die Vorschau der Übersicht von Android. Mehrere solche Seiten zählen mit, damit ein Wechsel
 * zwischen zwei von ihnen die Sperre nicht kurz aufhebt.
 */
@Composable
internal fun Geheimschutz() {
    val fenster = LocalContext.current.activity()?.window ?: return
    DisposableEffect(fenster) {
        Geheimzaehler.an(fenster)
        onDispose { Geheimzaehler.aus(fenster) }
    }
}

internal object Geheimzaehler {
    private val offen = WeakHashMap<Window, Int>()

    fun an(fenster: Window) {
        val n = (offen[fenster] ?: 0) + 1
        offen[fenster] = n
        if (n == 1) fenster.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    fun aus(fenster: Window) {
        val n = (offen[fenster] ?: 1) - 1
        if (n <= 0) {
            offen.remove(fenster)
            fenster.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            offen[fenster] = n
        }
    }
}

private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}
