package de.m3n5ch.rohrpost.desktop

import java.io.File
import java.io.IOException
import java.nio.file.Path
import java.nio.file.Paths

/**
 * Das Paket aus dem Microsoft Store (MSIX, docs/MICROSOFT-STORE.md). Der Paketbau trägt die Paketfamilie als
 * Systemeigenschaft in die Startdateien ein, sonst läuft Rohrpost wie bisher (MSI oder aus dem Quelltext).
 */
internal object Storepaket {
    const val EIGENSCHAFT = "rohrpost.paketfamilie"

    /** Name und Herausgeberkürzel, etwa `Firma.Rohrpost_8wekyb3d8bbwe`. Alles andere wäre kein Ordnername und zählt nicht. */
    private val FORM = Regex("[A-Za-z0-9.-]{3,50}_[0-9a-hjkmnp-tv-z]{13}")

    fun familie(wert: String? = System.getProperty(EIGENSCHAFT)): String? = wert?.takeIf { FORM.matches(it) }

    /**
     * Der eigene Datenordner des Pakets. `%APPDATA%` lenkt Windows im Paket um: Neues läge an einem anderen Ort als
     * gedacht (der Editor fände die Logdatei nicht), eine Ablage der MSI-Fassung würden aber beide beschreiben. Hier ist
     * der Pfad echt, und Windows räumt ihn beim Deinstallieren ab.
     */
    fun datenordner(familie: String?, lokal: String?): Path? =
        if (familie == null || lokal == null) null else Paths.get(lokal, "Packages", familie, "LocalState")

    /** Öffnet die Autostart-Seite von Windows. Im Paket verwaltet Windows den Autostart (`windows.startupTask`), nicht die Registry. */
    fun autostartSeiteOeffnen(starten: (List<String>) -> Unit = { ProcessBuilder(it).start() }): Boolean = try {
        starten(listOf(File(System.getenv("SystemRoot") ?: "C:\\Windows", "explorer.exe").path, "ms-settings:startupapps"))
        true
    } catch (_: IOException) {
        false
    }
}
