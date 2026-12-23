package de.m3n5ch.rohrpost

import android.app.Application
import de.m3n5ch.rohrpost.push.Zustellereignis

/** Hält die [Zentrale] für die ganze App, solange der Prozess läuft. */
class RohrpostAnwendung : Application() {
    lateinit var zentrale: Zentrale
        private set

    override fun onCreate() {
        super.onCreate()
        // Seit M10b: Absturzberichte ohne Meldungen (Regel 4).
        Absturz.einschalten()
        zentrale = Zentrale(this).also {
            it.starten()
            it.vermerken(Zustellereignis.START)
        }
    }
}
