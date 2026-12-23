package de.m3n5ch.rohrpost.desktop

import de.m3n5ch.rohrpost.kern.Gespraech
import java.text.Collator
import java.text.Normalizer
import java.util.Locale

/*
 * Paket „Personen am PC“ (22.12.2026), wie der Reiter „Personen“ am Handy: alle Menschen, die dieser PC kennt, aus
 * Einzelchats und Gruppen, nach dem ABC. Reine Logik, ohne Oberfläche testbar. Nur lokal, ohne Server.
 */

/** Eine Gruppe, in der ein Mensch mit diesem Konto ist. */
internal class Gruppenbezug(val kennung: String, val name: String) {
    override fun toString(): String = "Gruppenbezug"
}

/**
 * Ein Mensch in der Übersicht. [gruppen]: gemeinsame Gruppen, nach dem ABC. [schluesselGeaendert]: Sein Schlüssel hat
 * sich geändert, dann geht wie im Chat kein Anruf, bis der Hinweis im Chat erledigt ist.
 */
internal class Person(val konto: String, val name: String, val gruppen: List<Gruppenbezug>, val schluesselGeaendert: Boolean = false) {
    override fun toString(): String = "Person(${gruppen.size})"
}

/** Eine Gruppe, wie die Übersicht sie braucht: Kennung, Name, Konten der Mitglieder. */
internal class Gruppenmitglieder(val kennung: String, val name: String, val konten: Set<String>) {
    override fun toString(): String = "Gruppenmitglieder(${konten.size})"
}

internal object Personen {
    /** Ab so vielen Personen erscheint das Suchfeld, darunter reicht ein Blick (wie am Handy). */
    const val SUCHE_AB = 8

    private val abc: Collator = Collator.getInstance(Locale.GERMAN).apply { strength = Collator.SECONDARY }

    /** Die Personen aus den Gesprächen: Gruppen zählen nur, solange dieses Konto noch darin ist. */
    fun ausGespraechen(gespraeche: List<Gespraech>, ich: String, schluesselGeaendert: (String) -> Boolean): List<Person> = liste(
        gespraeche.filter { it.gruppe == null }.map { it.konto to it.name },
        gespraeche.mapNotNull { it.gruppe }.filter { it.aktiv }.map { Gruppenmitglieder(it.kennung, it.name, it.mitglieder.toSet()) },
        ich, schluesselGeaendert,
    )

    /** Nach dem ABC, Namen ohne Buchstaben (unter „#“) und ohne Namen hinten. Das eigene Konto [ich] fehlt. */
    fun liste(
        menschen: List<Pair<String, String>>, gruppen: List<Gruppenmitglieder>, ich: String, schluesselGeaendert: (String) -> Boolean = { false },
    ): List<Person> {
        val sortiert = gruppen.sortedWith(compareBy(abc) { it.name })
        return menschen.filter { it.first != ich }.distinctBy { it.first }
            .map { (konto, name) -> Person(konto, name, sortiert.filter { konto in it.konten }.map { Gruppenbezug(it.kennung, it.name) }, schluesselGeaendert(konto)) }
            .sortedWith(compareBy<Person> { buchstabe(it.name) == "#" }.thenBy { it.name.isBlank() }.thenBy(abc) { it.name.trim() })
    }

    /** Der Buchstabe, unter dem ein Name steht: „Ä“ unter „A“, Ziffern und Zeichen unter „#“. */
    fun buchstabe(name: String): String {
        val erstes = name.trim().firstOrNull() ?: return "#"
        if (!erstes.isLetter()) return "#"
        return Normalizer.normalize(erstes.toString(), Normalizer.Form.NFD).first().uppercase(Locale.GERMAN)
    }

    /** Wer zur [suche] passt: Teil des Namens, ohne Rücksicht auf Groß- und Kleinschreibung. Leere Suche zeigt alle. */
    fun filtern(personen: List<Person>, suche: String): List<Person> =
        suche.trim().let { s -> if (s.isEmpty()) personen else personen.filter { it.name.contains(s, ignoreCase = true) } }

    /** Kürzt [name] auf höchstens [bytes] Bytes UTF-8, ohne ein Zeichen zu zerteilen: Längeres nimmt der Kern nicht an. */
    fun gekuerzt(name: String, bytes: Int): String {
        var ende = 0
        var summe = 0
        while (ende < name.length) {
            val punkt = name.codePointAt(ende)
            summe += Character.toString(punkt).encodeToByteArray().size
            if (summe > bytes) break
            ende += Character.charCount(punkt)
        }
        return name.substring(0, ende)
    }
}
