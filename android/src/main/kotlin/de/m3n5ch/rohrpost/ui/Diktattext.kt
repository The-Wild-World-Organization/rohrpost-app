package de.m3n5ch.rohrpost.ui

/**
 * Text beim Diktieren (Paket „Diktieren“), ohne Android, damit es sich ohne Gerät prüfen lässt: Erkannte Sätze
 * stehen mit Leerzeichen hintereinander, an das, was schon im Feld stand, kommt das Diktat mit einem Leerzeichen.
 */
object Diktattext {
    fun verbinden(saetze: List<String>, teil: String): String =
        (saetze + teil).map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" ")

    /** Text im Feld: [vorher] bleibt, das Diktat kommt dahinter. */
    fun imFeld(vorher: String, gesagt: String): String = when {
        gesagt.isBlank() -> vorher
        vorher.isBlank() -> gesagt.replaceFirstChar { it.uppercase() }
        vorher.endsWith(" ") || vorher.endsWith("\n") -> vorher + gesagt
        else -> "$vorher $gesagt"
    }
}

/** Ein kurzer Satz unter dem Schreibfeld rund ums Diktieren. */
enum class Diktathinweis { MIKROFON_FEHLT, NICHTS_GEHOERT, SPRACHE_LAEDT, GEHT_NICHT, FEHLER }

/** Was das Schreibfeld fürs Diktieren braucht. Ohne [verfuegbar] gibt es den Knopf nicht. */
class Diktierwege(
    val verfuegbar: Boolean = false,
    /** Beginnt, fragt vorher nach dem Mikrofon, wenn nötig. */
    val beginnen: () -> Unit = {},
    /** „Fertig“. */
    val beenden: () -> Unit = {},
)

/** Stand des Diktats: läuft es, und was wurde seit dem Beginn erkannt. */
data class Diktatstand(val laeuft: Boolean = false, val gesagt: String = "", val hinweis: Diktathinweis? = null)
