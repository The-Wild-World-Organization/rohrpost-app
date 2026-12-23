package de.m3n5ch.rohrpost

/**
 * Zustellzeiten der angekommenen Nachrichten, zum Vergleich mit der Messung von Signal aus M0. Gemessen wird wie
 * dort: Zeit des Schreibens auf dem Handy des Absenders bis zur Ankunft auf diesem. Beide Uhren stellt Android
 * über das Netz, kleine Abweichungen gehen in die Messung ein, negative Werte zählen als 0.
 * Nur Zahlen, nie Text oder Absender (AGENTS.md, Regel 4).
 */
class Zustellzeiten(
    val anzahl: Int,
    /** Median in Millisekunden, `null` ohne Nachrichten. */
    val median: Long?,
    /** 95 % kamen spätestens nach so vielen Millisekunden an. */
    val p95: Long?,
    val laengste: Long?,
    val ueberMinute: Int,
    /** Die letzten Ankünfte, neueste zuerst: Eingang und Dauer in Millisekunden. */
    val letzte: List<Ankunft>,
) {
    class Ankunft(val eingang: Long, val dauer: Long)

    override fun toString(): String = "Zustellzeiten($anzahl)"

    companion object {
        const val TAGE = 7
        const val LETZTE = 10
        private const val TAG_MS = 24 * 60 * 60 * 1000L

        /** [nachrichten]: Paare aus Zeit des Schreibens und Eingang, beides in Millisekunden. */
        fun auswerten(nachrichten: List<Pair<Long, Long>>, jetzt: Long): Zustellzeiten {
            val grenze = jetzt - TAGE * TAG_MS
            val ankuenfte = nachrichten.filter { it.second >= grenze }
                .map { (zeit, eingang) -> Ankunft(eingang, (eingang - zeit).coerceAtLeast(0)) }
                .sortedByDescending { it.eingang }
            val dauern = ankuenfte.map { it.dauer }.sorted()
            return Zustellzeiten(
                anzahl = dauern.size,
                median = rang(dauern, 50),
                p95 = rang(dauern, 95),
                laengste = dauern.lastOrNull(),
                ueberMinute = dauern.count { it > 60_000 },
                letzte = ankuenfte.take(LETZTE),
            )
        }

        /** Rangwert (nearest rank): der kleinste Wert, bis zu dem [prozent] % der Werte reichen. */
        internal fun rang(sortiert: List<Long>, prozent: Int): Long? {
            if (sortiert.isEmpty()) return null
            val stelle = (prozent * sortiert.size + 99) / 100
            return sortiert[(stelle - 1).coerceIn(0, sortiert.size - 1)]
        }
    }
}
