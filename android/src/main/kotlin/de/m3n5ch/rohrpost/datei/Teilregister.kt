package de.m3n5ch.rohrpost.datei

import de.m3n5ch.rohrpost.kern.Nachrichtenkennung
import java.util.UUID

/** Ein Anhang, den der Mensch an eine andere App gibt: wo er im Verlauf liegt und was die App darüber erfährt. */
class Teilstueck(val konto: String, val kennung: Nachrichtenkennung, val name: String, val art: String, val groesse: Long) {
    override fun toString(): String = "Teilstueck($art, $groesse Bytes)"
}

/**
 * Was gerade geteilt wird, unter einer zufälligen Marke. Nur im Arbeitsspeicher: Nach einem Neustart der App gibt
 * eine alte Adresse nichts mehr her. Höchstens [MAX] Einträge, die ältesten fallen weg.
 */
class Teilregister {
    private val stuecke = LinkedHashMap<String, Teilstueck>()

    @Synchronized
    fun eintragen(stueck: Teilstueck): String {
        val marke = UUID.randomUUID().toString()
        stuecke[marke] = stueck
        while (stuecke.size > MAX) stuecke.remove(stuecke.keys.first())
        return marke
    }

    @Synchronized
    fun holen(marke: String?): Teilstueck? = marke?.let { stuecke[it] }

    companion object {
        const val MAX = 20
    }
}
