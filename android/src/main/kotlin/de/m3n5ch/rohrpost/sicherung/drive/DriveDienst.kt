package de.m3n5ch.rohrpost.sicherung.drive

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import de.m3n5ch.rohrpost.RohrpostAnwendung
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * Lauf der Sicherung nach Drive: nachts ab 1 Uhr, am Ladekabel und im WLAN. Gelingt er nicht oder beendet Android
 * ihn, wiederholt Android ihn mit wachsender Pause, der Upload geht dann dort weiter, wo er stand.
 */
class DriveDienst : JobService() {
    /** Je Auftrag eine eigene Marke: Android beendet den einen, ohne den anderen zu meinen. */
    private val laeufe = ConcurrentHashMap<Int, AtomicBoolean>()

    override fun onStartJob(params: JobParameters): Boolean {
        val zentrale = (application as RohrpostAnwendung).zentrale
        val abgebrochen = AtomicBoolean()
        laeufe[params.jobId] = abgebrochen
        thread(name = "Drive", isDaemon = true) {
            val fertig = zentrale.driveSichern(abgebrochen::get)
            laeufe.remove(params.jobId, abgebrochen)
            if (abgebrochen.get()) return@thread
            jobFinished(params, !fertig)
            // Erst nach jobFinished: Denselben Auftrag neu zu planen, beendete sonst den laufenden.
            if (fertig && zentrale.driveSicherung.eingeschaltet()) planen(applicationContext, neu = params.jobId == NACHTS)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        laeufe.remove(params.jobId)?.set(true)
        return true
    }

    companion object {
        // 4 und 5 hatte die Probe, [absagen] räumt sie weg.
        private const val NACHTS = 6
        private const val GLEICH = 7
        private const val PAUSE_MS = 10 * 60_000L

        /**
         * Plant den Lauf der nächsten Nacht, wenn keiner geplant ist. [neu] plant auf jeden Fall: Der Lauf, der eben fertig
         * wurde, gilt bei Android womöglich noch als geplant.
         */
        fun planen(kontext: Context, neu: Boolean = false) {
            val planer = kontext.getSystemService(JobScheduler::class.java) ?: return
            planer.cancel(4)
            planer.cancel(5)
            if (!neu && planer.getPendingJob(NACHTS) != null) return
            planer.schedule(
                auftrag(kontext, NACHTS)
                    .setMinimumLatency(Drivezeiten.bisNachts(System.currentTimeMillis()))
                    .setRequiresCharging(true)
                    .build(),
            )
        }

        /** Der erste Lauf nach dem Einschalten: sobald WLAN da ist. */
        fun gleich(kontext: Context) {
            kontext.getSystemService(JobScheduler::class.java)?.schedule(auftrag(kontext, GLEICH).build())
        }

        fun absagen(kontext: Context) {
            val planer = kontext.getSystemService(JobScheduler::class.java) ?: return
            listOf(4, 5, NACHTS, GLEICH).forEach(planer::cancel)
        }

        private fun auftrag(kontext: Context, id: Int) = JobInfo.Builder(id, ComponentName(kontext, DriveDienst::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED)
            .setBackoffCriteria(PAUSE_MS, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
    }
}
