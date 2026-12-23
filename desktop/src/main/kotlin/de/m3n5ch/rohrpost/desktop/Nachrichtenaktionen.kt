package de.m3n5ch.rohrpost.desktop

import de.m3n5ch.rohrpost.kern.Briefdienst
import de.m3n5ch.rohrpost.kern.Inhalt
import de.m3n5ch.rohrpost.kern.Nachricht
import de.m3n5ch.rohrpost.kern.Nachrichtenart

/**
 * Was sich mit einer Nachricht am PC tun lässt (Paket „PC-Lücken“, Entwurf A vom 19.12.2026: Menü „⋯“ und
 * Rechtsklick). Die Prüfungen macht der Kern wie am Handy, hier steht nur Reihenfolge und Wortlaut.
 */
internal enum class Aktion(val text: String) {
    ANTWORTEN("Antworten"),
    KOPIEREN("Text kopieren"),
    WEITERLEITEN("Weiterleiten …"),
    BEARBEITEN("Bearbeiten"),
    ABSTIMMUNG_BEARBEITEN("Abstimmung bearbeiten"),
    ABSTIMMUNG_BEENDEN("Abstimmung beenden"),
    WAEHLER("Wer hat was gewählt"),
    BEI_MIR_LOESCHEN("Bei mir löschen"),
    FUER_ALLE_LOESCHEN("Für alle löschen"),
}

/** Die Menüpunkte in fester Reihenfolge, Löschen immer zuletzt. Ohne Oberfläche und ohne Kern testbar. */
internal fun aktionen(
    antworten: Boolean,
    bearbeiten: Boolean,
    abstimmung: Boolean,
    abstimmungBearbeiten: Boolean,
    beenden: Boolean,
    beiMirLoeschen: Boolean,
    fuerAlleLoeschen: Boolean,
    kopieren: Boolean = false,
    weiterleiten: Boolean = false,
): List<Aktion> = buildList {
    if (antworten) add(Aktion.ANTWORTEN)
    if (kopieren) add(Aktion.KOPIEREN)
    if (weiterleiten) add(Aktion.WEITERLEITEN)
    if (bearbeiten) add(Aktion.BEARBEITEN)
    if (abstimmung) add(Aktion.WAEHLER)
    if (abstimmungBearbeiten) add(Aktion.ABSTIMMUNG_BEARBEITEN)
    if (beenden) add(Aktion.ABSTIMMUNG_BEENDEN)
    if (beiMirLoeschen) add(Aktion.BEI_MIR_LOESCHEN)
    if (fuerAlleLoeschen) add(Aktion.FUER_ALLE_LOESCHEN)
}

internal fun aktionen(b: Briefdienst, n: Nachricht): List<Aktion> = aktionen(
    antworten = b.kannAntworten(n),
    bearbeiten = b.kannBearbeiten(n),
    abstimmung = n.abstimmung != null && n.geloescht == null,
    abstimmungBearbeiten = b.kannAbstimmungBearbeiten(n),
    beenden = b.kannBeenden(n),
    beiMirLoeschen = b.kannLoeschen(n),
    fuerAlleLoeschen = b.kannFuerAlleLoeschen(n),
    kopieren = kopierbar(n),
    weiterleiten = b.kannWeiterleiten(n),
)

/** Ob es an [n] einen Text zum Kopieren gibt (Text, Beschriftung eines Anhangs; nicht bei gelöschten). */
internal fun kopierbar(n: Nachricht): Boolean =
    n.geloescht == null && (n.art == Nachrichtenart.TEXT || n.art == Nachrichtenart.ANHANG) && !n.text.isNullOrBlank()

/** Eine Abstimmung, wie sie aus dem Fenster kommt: leere Antwortzeilen fallen weg, Ränder auch. */
internal class Abstimmungsentwurf(val frage: String, val antworten: List<String>, val mehrere: Boolean)

/** Der Entwurf, wenn ihn der Kern annimmt ([Inhalt.abstimmungGueltig]), sonst null (der Knopf bleibt dann grau). */
internal fun abstimmungsentwurf(frage: String, antworten: List<String>, mehrere: Boolean): Abstimmungsentwurf? {
    val f = frage.trim()
    val a = antworten.map { it.trim() }.filter { it.isNotEmpty() }
    return if (Inhalt.abstimmungGueltig(f, a)) Abstimmungsentwurf(f, a, mehrere) else null
}

/**
 * Die Antwortzeilen im Fenster: Am Ende steht immer genau eine leere Zeile, bis [Inhalt.MAX_ANTWORTEN] erreicht
 * sind, mindestens aber zwei Zeilen. So braucht es keinen Knopf „Antwort hinzufügen“. Leere Zeilen in der Mitte
 * bleiben stehen (sonst spränge der Cursor), beim Senden fallen sie weg ([abstimmungsentwurf]).
 */
internal fun antwortzeilen(zeilen: List<String>): List<String> {
    val basis = zeilen.dropLastWhile { it.isBlank() }.take(Inhalt.MAX_ANTWORTEN)
    val mitLeer = if (basis.size < Inhalt.MAX_ANTWORTEN) basis + "" else basis
    return mitLeer + List(maxOf(0, 2 - mitLeer.size)) { "" }
}

/** Anteil der Stimmen für den Balken einer Antwort, 0 bei keiner Stimme. */
internal fun anteil(stimmen: Int, gesamt: Int): Float = if (gesamt <= 0) 0f else (stimmen.toFloat() / gesamt).coerceIn(0f, 1f)

/** Ob „Gruppe anlegen“ gehen kann: Name nicht leer und nicht zu lang, mindestens ein Mitglied, höchstens so viele wie erlaubt. */
internal fun gruppeGueltig(name: String, mitglieder: Int): Boolean {
    val n = name.trim()
    return n.isNotEmpty() && n.encodeToByteArray().size <= Inhalt.MAX_NAME && mitglieder in 1 until Inhalt.MAX_MITGLIEDER
}
