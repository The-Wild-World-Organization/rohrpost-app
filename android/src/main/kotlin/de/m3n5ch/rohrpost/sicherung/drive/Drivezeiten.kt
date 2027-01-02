package de.m3n5ch.rohrpost.sicherung.drive

import de.m3n5ch.rohrpost.kern.Drivestand
import java.util.Calendar
import java.util.TimeZone

/** Wann der nächste Lauf darf und wann Rohrpost sich melden muss. */
internal object Drivezeiten {
    const val WARNEN_NACH_MS = 3L * 24 * 60 * 60 * 1000

    /** Zeit bis zum nächsten 1 Uhr nachts. */
    fun bisNachts(jetzt: Long, zone: TimeZone = TimeZone.getDefault()): Long {
        val kalender = Calendar.getInstance(zone).apply {
            timeInMillis = jetzt
            set(Calendar.HOUR_OF_DAY, 1)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (kalender.timeInMillis <= jetzt) kalender.add(Calendar.DAY_OF_MONTH, 1)
        return kalender.timeInMillis - jetzt
    }

    /** Seit drei Tagen nichts bestätigt oder Google will neu gefragt werden, höchstens alle drei Tage einmal. */
    fun melden(stand: Drivestand, jetzt: Long): Boolean {
        if (!stand.an || jetzt - stand.gemeldet < WARNEN_NACH_MS) return false
        return stand.zustimmungFehlt || jetzt - maxOf(stand.bestaetigt, stand.eingeschaltet) >= WARNEN_NACH_MS
    }
}
