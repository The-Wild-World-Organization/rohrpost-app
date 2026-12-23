package de.m3n5ch.rohrpost.server

import java.util.concurrent.ConcurrentLinkedDeque

/**
 * Hält den Zustand für `/health` bereit, ohne dass jede Abfrage die Datenbank fragt: Eine Selbstprobe alle
 * [PROBE_MS] liest Schema und Länge der Warteschlange. Fehler der letzten Stunde zählt [fehler].
 *
 * Schwellen (AGENTS.md, Server):
 * - `fehler` (503): Die letzte gelungene Probe ist älter als [FEHLER_AB_S], oder das Schema passt nicht.
 * - `warnung`: Probe älter als [WARNUNG_AB_S], mindestens [FEHLER_WARNUNG] Fehler in der letzten Stunde oder
 *   mindestens [WARTESCHLANGE_WARNUNG] Nachrichten in der Warteschlange.
 */
class Waechter(private val speicher: Speicher, private val db: Datenbank, private val uhr: () -> Long) {
    private val fehlerzeiten = ConcurrentLinkedDeque<Long>()
    private val start = uhr()

    @Volatile private var letzteProbe: Long? = null
    @Volatile private var schema = 0
    @Volatile private var warteschlange = 0

    fun probe() {
        try {
            schema = db.schema()
            warteschlange = speicher.warteschlange()
            letzteProbe = uhr()
        } catch (fehler: Exception) {
            fehler()
            Protokoll.fehler("Selbstprobe fehlgeschlagen", fehler)
        }
    }

    fun fehler() {
        val jetzt = uhr()
        fehlerzeiten.addLast(jetzt)
        while ((fehlerzeiten.peekFirst() ?: jetzt) < jetzt - STUNDE_MS) fehlerzeiten.pollFirst()
        while (fehlerzeiten.size > 10_000) fehlerzeiten.pollFirst()
    }

    fun stand(): Gesundheit {
        val jetzt = uhr()
        val fehlerStunde = fehlerzeiten.count { it >= jetzt - STUNDE_MS }
        val alter = letzteProbe?.let { (jetzt - it) / 1000 }
        val status = when {
            schema != Datenbank.SCHEMA && letzteProbe != null -> Gesundheit.Status.FEHLER
            alter == null && jetzt - start > FEHLER_AB_S * 1000 -> Gesundheit.Status.FEHLER
            alter != null && alter > FEHLER_AB_S -> Gesundheit.Status.FEHLER
            alter == null || alter > WARNUNG_AB_S -> Gesundheit.Status.WARNUNG
            fehlerStunde >= FEHLER_WARNUNG || warteschlange >= WARTESCHLANGE_WARNUNG -> Gesundheit.Status.WARNUNG
            else -> Gesundheit.Status.OK
        }
        return Gesundheit(status, Baustand.VERSION, schema, warteschlange, alter, fehlerStunde)
    }

    companion object {
        const val PROBE_MS = 30_000L
        const val WARNUNG_AB_S = 120L
        const val FEHLER_AB_S = 300L
        const val FEHLER_WARNUNG = 5
        const val WARTESCHLANGE_WARNUNG = 1000
        private const val STUNDE_MS = 60 * 60 * 1000L
    }
}
