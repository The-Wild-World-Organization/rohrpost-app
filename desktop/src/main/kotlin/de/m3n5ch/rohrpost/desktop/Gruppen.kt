package de.m3n5ch.rohrpost.desktop

import de.m3n5ch.rohrpost.kern.Briefdienst
import de.m3n5ch.rohrpost.kern.Gruppe
import de.m3n5ch.rohrpost.kern.Inhalt

/*
 * Gruppen am PC (Paket „Gruppen am PC“, 22.12.2026), Regeln wie am Handy: Verwalter ändern Namen, Mitglieder und
 * Verwalter, neu Gewählte bekommen eine Einladung, jeder kann gehen. Reine Logik, geprüft wird im Kern.
 */

/** Ein Mitglied, wie das Fenster es zeigt. */
internal class Mitglied(val konto: String, val name: String, val ich: Boolean, val ersteller: Boolean, val verwalter: Boolean) {
    override fun toString(): String = "Mitglied"
}

/** Eine Gruppe, wie das Fenster sie zeigt. [darfAendern]: Dieses Konto ist Verwalter und noch dabei. */
internal class Gruppenblick(val kennung: String, val name: String, val mitglieder: List<Mitglied>, val darfAendern: Boolean, val aktiv: Boolean) {
    val andere: List<Mitglied> get() = mitglieder.filter { !it.ich }

    override fun toString(): String = "Gruppenblick(${mitglieder.size})"
}

/** [name] liefert den Namen zu einem Konto, wie dieser PC ihn zeigt (leer, wenn keiner bekannt ist). Ich zuerst, dann nach dem ABC. */
internal fun gruppenblick(
    kennung: String, titel: String, konten: List<String>, ersteller: String, verwalter: List<String>, aktiv: Boolean, ich: String, name: (String) -> String,
): Gruppenblick = Gruppenblick(
    kennung, titel,
    konten.map { Mitglied(it, name(it), it == ich, it == ersteller, it in verwalter) }.sortedWith(compareBy({ !it.ich }, { it.name.isBlank() }, { it.name.lowercase() })),
    darfAendern = aktiv && ich in verwalter, aktiv = aktiv,
)

/** [namen] sind die Namen aus den Gesprächen zu zweit. Wer dort fehlt, heißt wie im Stand der Gruppe. */
internal fun gruppenblick(g: Gruppe, ich: String, meinName: String, namen: Map<String, String>): Gruppenblick =
    gruppenblick(g.kennung, g.name, g.mitglieder, g.ersteller, g.verwalter, g.aktiv, ich) { konto ->
        if (konto == ich) meinName else namen[konto].orEmpty().ifBlank { g.nameVon(konto).orEmpty() }
    }

/** Was „Speichern“ tut. `null` heißt: bleibt, wie es ist. */
internal class Gruppenplan(val name: String?, val mitglieder: List<String>?, val verwalter: List<String>?, val einladen: List<String>) {
    val aendert: Boolean get() = name != null || mitglieder != null || verwalter != null

    override fun toString(): String = "Gruppenplan"
}

/**
 * Vergleicht die Auswahl ([gewaehlt], [chefs]) mit dem Stand beim Öffnen des Fensters ([vorher]) und überträgt nur die
 * Unterschiede auf den Stand von jetzt. Wer in der Zwischenzeit beigetreten ist, bleibt so drin, statt still wieder
 * hinauszufliegen. Neue kommen nicht in [Gruppenplan.mitglieder], sie werden eingeladen.
 */
internal fun gruppenplan(
    vorher: Gruppenblick, name: String, gewaehlt: Set<String>, chefs: Set<String>,
    jetztName: String, jetztMitglieder: List<String>, jetztVerwalter: List<String>, ich: String,
): Gruppenplan {
    val vorherKonten = vorher.andere.map { it.konto }.toSet()
    val vorherChefs = vorher.andere.filter { it.verwalter }.map { it.konto }.toSet()
    val weg = vorherKonten - gewaehlt
    val jetzt = jetztMitglieder.filter { it != ich }
    val bleiben = jetzt.filter { it !in weg }
    val dabei = bleiben.toSet() + ich
    // Reihenfolge wie bisher, neue Verwalter hinten: Wer zuerst steht, übernimmt nach einem Austritt.
    val bisher = jetztVerwalter.filter { it in dabei }
    val nichtMehr = vorherChefs - chefs
    val verwalter = (bisher.filter { it == ich || it !in nichtMehr } + (chefs - vorherChefs).filter { it in dabei } + ich).distinct()
    val neuerName = name.trim()
    return Gruppenplan(
        name = neuerName.takeIf { it != vorher.name && it != jetztName },
        mitglieder = bleiben.takeIf { it != jetzt },
        verwalter = verwalter.takeIf { it.toSet() != bisher.toSet() },
        einladen = gewaehlt.filter { it !in vorherKonten && it !in jetztMitglieder },
    )
}

/**
 * Ob sich die Auswahl speichern lässt: Name wie im Kern erlaubt, nicht zu viele, und von den [bisher] Dabeigewesenen
 * bleibt jemand, denn Eingeladene zählen erst mit ihrem Ja. War ohnehin niemand mehr dabei, reicht der Name.
 */
internal fun gruppeSpeicherbar(name: String, bisher: Set<String>, gewaehlt: Set<String>): Boolean {
    val n = name.trim()
    return n.isNotEmpty() && n.encodeToByteArray().size <= Inhalt.MAX_NAME && gewaehlt.size < Inhalt.MAX_MITGLIEDER &&
        (bisher.isEmpty() || bisher.any { it in gewaehlt })
}

/**
 * Der Stand, von dem das offene Fenster nach einem halb gelungenen „Speichern“ ausgeht: [vorher] mit dem, was davon schon
 * gilt. Nur eigene Änderungen kommen hinein. Wer inzwischen beigetreten ist, fehlt weiter, sonst flöge er beim nächsten
 * „Speichern“ als „abgewählt“ hinaus.
 */
internal fun gespeicherterBlick(vorher: Gruppenblick, name: String, gewaehlt: Set<String>, chefs: Set<String>): Gruppenblick = Gruppenblick(
    vorher.kennung, name.trim(),
    vorher.mitglieder.filter { it.ich || it.konto in gewaehlt }
        .map { Mitglied(it.konto, it.name, it.ich, it.ersteller, verwalter = it.ich || it.ersteller || it.konto in chefs) },
    vorher.darfAendern, vorher.aktiv,
)

/** Was aus „Speichern“ wurde: [ok], wenn alles ging, und der [stand], mit dem ein neuer Versuch vergleicht. */
internal class Speicherergebnis(val ok: Boolean, val stand: Gruppenblick) {
    override fun toString(): String = "Speicherergebnis($ok)"
}

/** Führt die Änderung aus. Scheitert eine Einladung, gehen die anderen trotzdem hinaus. */
internal fun gruppeSpeichern(b: Briefdienst, vorher: Gruppenblick, name: String, gewaehlt: Set<String>, chefs: Set<String>): Speicherergebnis {
    val g = b.verlauf.gruppe(vorher.kennung) ?: return Speicherergebnis(false, vorher)
    val plan = gruppenplan(vorher, name, gewaehlt, chefs, g.name, g.mitglieder, g.verwalter, b.adresse.konto)
    var ok = true
    var stand = gespeicherterBlick(vorher, name, gewaehlt, chefs)
    if (plan.aendert) {
        try {
            b.gruppeAendern(g.kennung, plan.name, plan.mitglieder, plan.verwalter)
            logbuch.schreiben("GRUPPE_GEAENDERT")
        } catch (fehler: Exception) {
            logbuch.fehler("GRUPPE_AENDERN_GESCHEITERT", fehler)
            ok = false
            stand = vorher
        }
    }
    for (konto in plan.einladen) {
        try {
            b.gruppeEinladen(g.kennung, konto)
            logbuch.schreiben("GRUPPE_EINGELADEN")
        } catch (fehler: Exception) {
            logbuch.fehler("GRUPPE_EINLADEN_GESCHEITERT", fehler)
            ok = false
        }
    }
    return Speicherergebnis(ok, stand)
}

/** Die Einladung, wie sie im Verlauf liegt: erste Zeile der Name der Gruppe, danach je Zeile, wer schon dabei ist. */
internal class Einladungstext(text: String?) {
    private val zeilen = text.orEmpty().lines()
    val gruppe: String = zeilen.first().ifBlank { "Ohne Namen" }
    val dabei: String = zeilen.drop(1).filter { it.isNotBlank() }.joinToString(", ")

    override fun toString(): String = "Einladungstext"
}

/** Der Satz unter der Einladung zur [lage], wie am Handy. [partner] ist der andere in diesem Chat. */
internal fun einladungssatz(lage: Kontaktlage, partner: String): String = when (lage) {
    Kontaktlage.FRAGE_OFFEN -> "$partner lädt dich in diese Gruppe ein."
    Kontaktlage.FRAGE_JA -> "Du bist beigetreten."
    Kontaktlage.FRAGE_NEIN -> "Du hast Nein gesagt."
    Kontaktlage.FRAGE_VORBEI -> "Die Einladung ist abgelaufen."
    Kontaktlage.GETEILT -> "$partner ist beigetreten."
    Kontaktlage.ABGELEHNT -> "$partner möchte lieber nicht beitreten."
    Kontaktlage.KEINE_ANTWORT -> "$partner hat nicht geantwortet. Vielleicht ist Rohrpost dort noch nicht aktuell."
    Kontaktlage.NICHT_GEFRAGT -> "Die Einladung an $partner ging nicht hinaus. Lade bitte noch einmal ein."
    Kontaktlage.GEFRAGT, Kontaktlage.HINZUFUEGEN, Kontaktlage.SCHON_DA, Kontaktlage.NICHT_MOEGLICH -> "Eingeladen. Wartet auf die Antwort von $partner."
}
