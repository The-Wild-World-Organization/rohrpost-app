package de.m3n5ch.rohrpost.desktop

import androidx.compose.runtime.snapshotFlow
import de.m3n5ch.rohrpost.kern.Brieftraeger
import de.m3n5ch.rohrpost.kern.Koppelsitzung
import de.m3n5ch.rohrpost.kern.Netzfehler
import de.m3n5ch.rohrpost.kern.Netzfehlerart
import de.m3n5ch.rohrpost.kern.Protokollfehler
import kotlinx.coroutines.flow.first

/** Ein Schritt beim Warten auf das Handy. */
internal sealed interface Kopplungsschritt {
    /** Noch nicht gescannt, weiter fragen. */
    data object Weiter : Kopplungsschritt

    /** Kein Netz, in ein paar Sekunden noch einmal. */
    data object KeinNetz : Kopplungsschritt

    /** Der QR-Code gilt nicht mehr (zehn Minuten oder schon benutzt). Ein neuer muss her. */
    data object Abgelaufen : Kopplungsschritt

    /** Der Server meldet etwas, das Warten nicht behebt (Fehler, zu viele Anfragen). Ein neuer Code, später. */
    data object ServerFehler : Kopplungsschritt

    /** Die Antwort ließ sich nicht öffnen. Ein neuer QR-Code, die Kopplung ist verbraucht. */
    data object Ungueltig : Kopplungsschritt

    class Fertig(val brieftraeger: Brieftraeger) : Kopplungsschritt {
        override fun toString() = "Fertig"
    }
}

/** Fragt einmal nach der Antwort des Handys (blockiert bis 25 Sekunden) und übersetzt Fehler in einen [Kopplungsschritt]. */
internal fun Koppelsitzung.schritt(): Kopplungsschritt = try {
    warten()?.let { Kopplungsschritt.Fertig(it) } ?: Kopplungsschritt.Weiter
} catch (fehler: Netzfehler) {
    when (fehler.art) {
        Netzfehlerart.KEIN_NETZ -> Kopplungsschritt.KeinNetz
        Netzfehlerart.UNBEKANNT -> Kopplungsschritt.Abgelaufen
        else -> Kopplungsschritt.ServerFehler
    }
} catch (_: Protokollfehler) {
    Kopplungsschritt.Ungueltig
}

/**
 * Beginnt [schritt] erst, wenn die Demoansicht zu ist ([ruht], ein Compose-Zustand), und liefert sein Ergebnis auch erst
 * dann. Eine schon laufende Anfrage endet von selbst: Der Server gibt die Antwort des Handys nur einmal heraus, ein
 * Abbruch könnte sie verlieren.
 */
internal suspend fun <T> ausserBeispiel(ruht: () -> Boolean, schritt: suspend () -> T): T {
    snapshotFlow(ruht).first { !it }
    val ergebnis = schritt()
    snapshotFlow(ruht).first { !it }
    return ergebnis
}
