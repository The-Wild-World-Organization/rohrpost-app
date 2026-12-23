package de.m3n5ch.rohrpost.kern

/**
 * Ein Eintrag im Reiter „Neuigkeiten“ (Paket „Neuigkeiten“): die Patchnotes einer Fassung eines Projekts. [zeit] ist
 * ISO-8601 in UTC, die Oberfläche macht daraus „heute 10:12“. Öffentlicher Text vom Server, nie Nachrichteninhalt.
 */
class Feedeintrag(
    val nummer: Long,
    val projekt: String,
    val version: String,
    val titel: String,
    val zeit: String,
    val neu: List<String>,
    val besser: List<String>,
    val behoben: List<String>,
) {
    override fun toString(): String = "Feedeintrag"
}

/** Die Antwort des Servers: die Einträge, neueste zuerst, und alle Projekte, die Einträge haben, für das Dropdown. */
class Neuigkeiten(val eintraege: List<Feedeintrag>, val projekte: List<String>) {
    override fun toString(): String = "Neuigkeiten"
}
