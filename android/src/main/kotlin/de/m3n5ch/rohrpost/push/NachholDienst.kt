package de.m3n5ch.rohrpost.push

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import de.m3n5ch.rohrpost.RohrpostAnwendung
import kotlin.concurrent.thread

/**
 * Holt das Postfach ab, sobald es Internet gibt, wenn ein Push nicht fertig verarbeitet werden konnte (etwa kein
 * Netz für die Quittung oder das Abholen) oder Google Pushs verworfen hat. Läuft über den JobScheduler von
 * Android, ohne Bibliothek und ohne Berechtigung, mit wachsender Pause, bis es geklappt hat.
 */
class NachholDienst : JobService() {
    @Volatile private var abgebrochen = false

    override fun onStartJob(params: JobParameters): Boolean {
        val zentrale = (application as RohrpostAnwendung).zentrale
        thread(name = "Nachholen", isDaemon = true) {
            val geklappt = zentrale.nachholen()
            if (!abgebrochen) jobFinished(params, !geklappt)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        abgebrochen = true
        return true
    }

    companion object {
        private const val AUFTRAG = 1
        private const val PAUSE_MS = 30_000L

        fun planen(kontext: Context) {
            val auftrag = JobInfo.Builder(AUFTRAG, ComponentName(kontext, NachholDienst::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setBackoffCriteria(PAUSE_MS, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
                .build()
            kontext.getSystemService(JobScheduler::class.java)?.schedule(auftrag)
        }
    }
}
