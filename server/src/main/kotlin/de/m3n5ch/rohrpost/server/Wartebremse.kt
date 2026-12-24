package de.m3n5ch.rohrpost.server

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Begrenzt die Abfragen mit `warten=ja` (Kopplung, Mitmach-Anfrage). Beide Wege brauchen keine Anmeldung und fragen
 * alle [WARTEN_SCHRITT_MS] die Datenbank. Ohne Grenze könnte ein Einzelner mit vielen gleichzeitigen Abfragen den
 * Verbindungspool belegen und die Zustellung aufhalten.
 *
 * Höchstens [JE_KENNUNG] je Kennung und [GESAMT] insgesamt fragen wiederholt nach, zusammen über höchstens
 * [VERBINDUNGEN] Datenbankverbindungen zur selben Zeit. Wer darüber liegt, wartet ohne Datenbankzugriff bis zum Ende
 * der Wartezeit und fragt dann noch einmal. Nach außen sieht das wie bisher aus, auch für ältere Apps.
 */
internal class Wartebremse(
    private val uhr: () -> Long,
    private val jeKennung: Int = JE_KENNUNG,
    private val gesamt: Int = GESAMT,
) {
    private val belegt = HashMap<String, Int>()
    private var summe = 0
    private val abfragen = Dispatchers.IO.limitedParallelism(VERBINDUNGEN)

    /**
     * Ruft [abfrage] auf, bis [offen] nicht mehr gilt oder [ende] erreicht ist, und liefert den letzten Stand. Die
     * erste Abfrage geschieht sofort: Eine unbekannte Kennung endet damit gleich und belegt keinen Platz.
     */
    suspend fun <T> abwarten(kennung: String, ende: Long, offen: (T) -> Boolean, abfrage: () -> T): T {
        var stand = withContext(Dispatchers.IO) { abfrage() }
        var platz = false
        try {
            while (offen(stand) && uhr() < ende) {
                if (!platz) platz = belegen(kennung)
                delay(if (platz) WARTEN_SCHRITT_MS else (ende - uhr()).coerceAtLeast(0))
                stand = withContext(abfragen) { abfrage() }
            }
            return stand
        } finally {
            if (platz) freigeben(kennung)
        }
    }

    @Synchronized
    private fun belegen(kennung: String): Boolean {
        val bisher = belegt[kennung] ?: 0
        if (bisher >= jeKennung || summe >= gesamt) return false
        belegt[kennung] = bisher + 1
        summe++
        return true
    }

    @Synchronized
    private fun freigeben(kennung: String) {
        val bisher = belegt[kennung] ?: return
        if (bisher <= 1) belegt.remove(kennung) else belegt[kennung] = bisher - 1
        summe--
    }

    companion object {
        /** Größe des Verbindungspools: Standard von MariaDB Connector/J, solange `ROHRPOST_DB` kein `maxPoolSize` setzt. */
        const val POOL = 8

        /** Verbindungen, die wiederholte Abfragen zusammen höchstens belegen. Der Rest bleibt für die Zustellung. */
        const val VERBINDUNGEN = POOL / 4

        /** Ein Gerät wartet mit einer Abfrage, die zweite deckt einen neuen Versuch nach Verbindungsabbruch ab. */
        const val JE_KENNUNG = 2
        const val GESAMT = POOL * 2
    }
}
