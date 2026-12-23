package de.m3n5ch.rohrpost.desktop

/**
 * „Mit Windows starten“ (Paket D6): ein Eintrag unter `HKCU\Software\Microsoft\Windows\CurrentVersion\Run`, nur für
 * diesen Benutzer, ohne Adminrechte. Gestartet wird die installierte Rohrpost.exe mit `--hintergrund` (nur Symbol im
 * Infobereich, Fenster zu). Nur im installierten Paket (`jpackage.app-path`), aus dem Quelltext gibt es das nicht.
 * [reg] führt `reg.exe` aus und gibt den Exitcode zurück, so ist es ohne Windows prüfbar.
 */
internal class Autostart(
    private val programm: String?,
    private val reg: (List<String>) -> Int = ::regAusfuehren,
) {
    val moeglich: Boolean get() = programm != null

    fun istAn(): Boolean = moeglich && reg(listOf("query", SCHLUESSEL, "/v", NAME)) == 0

    /** Schaltet um und liefert den Stand danach (nicht den gewünschten): Scheitert `reg.exe`, sieht man es sofort. */
    fun setzen(an: Boolean): Boolean {
        if (!moeglich) return false
        val befehl = if (an) listOf("add", SCHLUESSEL, "/v", NAME, "/t", "REG_SZ", "/d", wert(checkNotNull(programm)), "/f")
        else listOf("delete", SCHLUESSEL, "/v", NAME, "/f")
        // Ob es geklappt hat, zeigt erst die Abfrage danach.
        if (reg(befehl) < 0) return false
        return istAn()
    }

    companion object {
        const val SCHLUESSEL = "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Run"
        const val NAME = "Rohrpost"
        const val HINTERGRUND = "--hintergrund"

        /**
         * Der Wert für `reg add /d`. Java setzt einen Parameter mit Leerzeichen in Anführungszeichen, ohne die inneren zu
         * schützen, `reg.exe` würde sie verschlucken. Mit `\"` bleibt der Pfad in Anführungszeichen (Leerzeichen im Namen).
         */
        fun wert(programm: String): String = "\\\"$programm\\\" $HINTERGRUND"

        /** Im Store-Paket ohne Wirkung (Windows lenkt die Registry dort um), dort gilt [Storepaket.autostartSeiteOeffnen]. */
        fun dieserRechner() = Autostart(
            System.getProperty("jpackage.app-path")?.takeIf { System.getProperty("os.name").lowercase().startsWith("windows") && Storepaket.familie() == null },
        )
    }
}

private fun regAusfuehren(argumente: List<String>): Int = try {
    val p = ProcessBuilder(listOf("reg.exe") + argumente).redirectErrorStream(true).start()
    p.inputStream.use { it.copyTo(java.io.OutputStream.nullOutputStream()) } // Ausgabe verwerfen
    p.waitFor()
} catch (e: java.io.IOException) {
    -1
}
