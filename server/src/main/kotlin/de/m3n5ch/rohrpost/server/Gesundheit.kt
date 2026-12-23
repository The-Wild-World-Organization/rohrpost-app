package de.m3n5ch.rohrpost.server

/**
 * Antwort von `/health` für die Überwachung des Servers: genau sechs Felder,
 * nur Zahlen und feste Wörter, nie Inhalte, Namen oder Kennungen von Menschen oder Chats.
 * HTTP 503 nur bei `fehler`, sonst 200.
 *
 * Die Werte liefert [Waechter] aus seiner Selbstprobe, dort stehen auch die Schwellen.
 */
data class Gesundheit(
    val status: Status,
    val version: String,
    val schema: Int,
    val warteschlange: Int,
    val probeVorSekunden: Long?,
    val fehlerLetzteStunde: Int,
) {
    enum class Status(val wort: String) { OK("ok"), WARNUNG("warnung"), FEHLER("fehler") }

    init {
        require(Regex("[0-9]+[.][0-9]+[.][0-9]+").matches(version)) { "Version hat nicht die Form x.y.z" }
        require(schema >= 0 && warteschlange >= 0 && fehlerLetzteStunde >= 0) { "Zahlen dürfen nicht negativ sein" }
        require(probeVorSekunden == null || probeVorSekunden >= 0) { "Alter der Probe darf nicht negativ sein" }
    }

    /** Von Hand gebaut, weil nur Zahlen und feste Wörter vorkommen und die Version oben geprüft ist. */
    fun alsJson(): String =
        "{\"status\":\"${status.wort}\",\"version\":\"$version\",\"schema\":$schema," +
            "\"warteschlange\":$warteschlange,\"probe_vor_sekunden\":${probeVorSekunden ?: "null"}," +
            "\"fehler_letzte_stunde\":$fehlerLetzteStunde}"
}
