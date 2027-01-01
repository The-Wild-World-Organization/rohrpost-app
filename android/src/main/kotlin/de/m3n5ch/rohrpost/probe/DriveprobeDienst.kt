package de.m3n5ch.rohrpost.probe

import android.app.job.JobParameters
import android.app.job.JobService
import android.os.Build
import android.os.SystemClock
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/** Der Hintergrundlauf der Probe ([Driveprobe]). Hält Android ihn an, steht Grund und Dauer im Protokoll. */
class DriveprobeDienst : JobService() {
    /** Je Lauf eigener Schalter und Beginn: Nacht- und 15-Minuten-Lauf können sich überschneiden. */
    private class Lauf(val beginn: Long = SystemClock.elapsedRealtime(), val abgebrochen: AtomicBoolean = AtomicBoolean())

    private val laeufe = ConcurrentHashMap<Int, Lauf>()

    override fun onStartJob(params: JobParameters): Boolean {
        val lauf = Lauf()
        laeufe[params.jobId] = lauf
        val anlass = if (params.jobId == Driveprobe.NACHTS) "Nachtlauf" else "15-Minuten-Lauf"
        thread(name = "Driveprobe", isDaemon = true) {
            Driveprobe.vermerken(this, "$anlass: ${Driveprobe.umstaende(this)}")
            Driveprobe.schreiben(this, anlass, Driveprobe.grossBytes(this), gestoppt = { lauf.abgebrochen.get() })
            if (!lauf.abgebrochen.get()) {
                jobFinished(params, false)
                // Den nächsten Nachtlauf erst jetzt: dieselbe Nummer früher zu planen bräche diesen ab.
                if (params.jobId == Driveprobe.NACHTS) Driveprobe.planen(this)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        val lauf = laeufe.remove(params.jobId) ?: return false
        lauf.abgebrochen.set(true)
        val grund = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) " (Grund ${params.stopReason})" else ""
        val sekunden = (SystemClock.elapsedRealtime() - lauf.beginn) / 1000
        Driveprobe.vermerken(this, "Android hat den Lauf nach $sekunden s angehalten$grund")
        // Den Nachtlauf soll Android nachholen, der 15-Minuten-Lauf ist einmalig.
        return params.jobId == Driveprobe.NACHTS
    }
}
