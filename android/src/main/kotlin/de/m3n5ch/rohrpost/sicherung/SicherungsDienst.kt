package de.m3n5ch.rohrpost.sicherung

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import de.m3n5ch.rohrpost.RohrpostAnwendung
import kotlin.concurrent.thread

/**
 * Sichert von selbst (seit M7b): einmal am Tag, sobald es Internet gibt, und kurz nach dem Einrichten oder
 * Wiederherstellen. Läuft über den JobScheduler von Android, ohne Bibliothek und ohne Berechtigung. Was gesichert
 * wird und wie, entscheidet der Kern ([de.m3n5ch.rohrpost.kern.Brieftraeger.sichern]), beim Server liegt nur
 * Chiffretext.
 *
 * Aufträge überleben keinen Neustart des Handys (dafür bräuchte es `RECEIVE_BOOT_COMPLETED`). Die App plant sie
 * deshalb bei jedem Start ihres Prozesses neu, und den startet spätestens der nächste Push.
 */
class SicherungsDienst : JobService() {
    @Volatile private var abgebrochen = false

    override fun onStartJob(params: JobParameters): Boolean {
        val zentrale = (application as RohrpostAnwendung).zentrale
        thread(name = "Sichern", isDaemon = true) {
            val geklappt = zentrale.sichern()
            // Ein täglicher Auftrag kommt ohnehin wieder, nur ein einmaliger wird bei Fehlern wiederholt.
            if (!abgebrochen) jobFinished(params, !geklappt && params.jobId == BALD)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        abgebrochen = true
        return true
    }

    companion object {
        private const val TAEGLICH = 2
        private const val BALD = 3
        private const val TAG_MS = 24 * 60 * 60 * 1000L
        private const val SPIELRAUM_MS = 6 * 60 * 60 * 1000L
        private const val PAUSE_MS = 60_000L

        /** Plant die tägliche Sicherung, wenn sie nicht schon geplant ist (neu planen schöbe sie immer weiter). */
        fun planen(kontext: Context) {
            val planer = kontext.getSystemService(JobScheduler::class.java) ?: return
            if (planer.getPendingJob(TAEGLICH) != null) return
            val auftrag = JobInfo.Builder(TAEGLICH, ComponentName(kontext, SicherungsDienst::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(TAG_MS, SPIELRAUM_MS)
                .build()
            planer.schedule(auftrag)
        }

        /** Sichert bald einmal, etwa gleich nach dem Einrichten, mit wachsender Pause, bis es klappt. */
        fun bald(kontext: Context) {
            val auftrag = JobInfo.Builder(BALD, ComponentName(kontext, SicherungsDienst::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setBackoffCriteria(PAUSE_MS, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
                .build()
            kontext.getSystemService(JobScheduler::class.java)?.schedule(auftrag)
        }
    }
}
