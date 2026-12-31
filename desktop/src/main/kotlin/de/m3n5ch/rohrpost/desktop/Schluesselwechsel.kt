package de.m3n5ch.rohrpost.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.m3n5ch.rohrpost.gestaltung.Symbolform
import de.m3n5ch.rohrpost.kern.Gespraech
import de.m3n5ch.rohrpost.kern.Vertrauen

/** Wessen Schlüssel sich geändert hat, mit dem Namen, wie dieser PC ihn zeigt. Der Name kommt nie in ein Log (Regel 4). [marke] steht für den gezeigten Schlüssel. */
internal class Schluesselwechsel(val konto: String, val name: String, val marke: String) {
    override fun toString(): String = "Schluesselwechsel"
}

/**
 * Wie am Handy (`Zentrale.kt`): Zu zweit zählt der Gesprächspartner, in einer aktiven Gruppe jedes Mitglied außer
 * [ich]. Gezeigt wird, wessen geprüfter Schlüssel sich geändert hat ([Vertrauen.GEAENDERT]).
 */
internal fun schluesselwechsel(g: Gespraech?, ich: String, marke: (String) -> String?, vertrauen: (String) -> Vertrauen?): List<Schluesselwechsel> =
    betroffene(g, ich) { if (vertrauen(it) == Vertrauen.GEAENDERT) marke(it) else null }

/** Ungeprüfte mit neuem Schlüssel ([neue] aus dem Kern): nur ein Hinweis, es ist nichts gesperrt. */
internal fun neueSchluessel(g: Gespraech?, ich: String, neue: Map<String, String>): List<Schluesselwechsel> =
    betroffene(g, ich) { neue[it] }

private fun betroffene(g: Gespraech?, ich: String, marke: (String) -> String?): List<Schluesselwechsel> {
    g ?: return emptyList()
    val gruppe = g.gruppe
    val konten = when {
        gruppe == null -> listOf(g.konto)
        gruppe.aktiv -> gruppe.mitglieder.filter { it != ich }
        else -> emptyList()
    }
    return konten.mapNotNull { konto ->
        marke(konto)?.let { Schluesselwechsel(konto, if (gruppe == null) g.name else gruppe.nameVon(konto).orEmpty(), it) }
    }
}

/** „Anna“, „Anna und Ben“, „Anna, Ben und Cleo“ (wie `aufzaehlen` am Handy). */
internal fun aufzaehlen(namen: List<String>): String = when (namen.size) {
    0 -> ""
    1 -> namen[0]
    else -> namen.dropLast(1).joinToString(", ") + " und " + namen.last()
}

internal fun wechseltitel(namen: String) = "Neues Handy bei $namen?"

internal fun wechseltext(namen: String, zuZweit: Boolean): String =
    if (zuZweit) {
        "Rohrpost bei $namen hat sich geändert. Das passiert, wenn Rohrpost neu eingerichtet wurde, zum Beispiel auf einem neuen Handy. Wenn ihr davon wisst, schreib einfach weiter. Sonst frag lieber kurz am Telefon nach."
    } else {
        "Rohrpost bei $namen hat sich geändert. Deine Nachrichten in dieser Gruppe kommen dort erst an, wenn du weiterschreibst. Wenn ihr davon wisst, klick unten. Sonst frag lieber kurz am Telefon nach."
    }

internal fun neuerSchluesselText(namen: String) =
    "Rohrpost bei $namen hat sich geändert. Das passiert, wenn Rohrpost neu eingerichtet wurde, zum Beispiel auf einem neuen Handy. Wenn du davon nichts weißt, frag lieber kurz am Telefon nach."

/**
 * Hinweis bei einem geänderten Schlüssel, dieselben Worte wie am Handy: keine Fachwörter, ein Knopf. Zu zweit steht er
 * an Stelle des Schreibfelds (es ginge nichts hinaus), in einer Gruppe darüber.
 */
@Composable
internal fun Wechselhinweis(wer: List<Schluesselwechsel>, zuZweit: Boolean, weiter: () -> Unit) =
    Hinweiskasten(wer, { wechseltext(it, zuZweit) }, "Trotzdem weiterschreiben", weiter)

@Composable
internal fun NeuerSchluesselHinweis(wer: List<Schluesselwechsel>, verstanden: () -> Unit) =
    Hinweiskasten(wer, ::neuerSchluesselText, "Verstanden", verstanden)

@Composable
private fun Hinweiskasten(wer: List<Schluesselwechsel>, text: (String) -> String, knopf: String, aktion: () -> Unit) {
    val f = LocalFarben.current
    val namen = aufzaehlen(wer.map { it.name.ifBlank { "Unbekannt" } })
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(Rundung.gross)).background(f.bernsteinHell).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Zeichen(Symbolform.WARNUNG, f.aufBernsteinHell, 24.dp)
            Text(wechseltitel(namen), color = f.aufBernsteinHell, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
        Text(text(namen), color = f.aufBernsteinHell, style = MaterialTheme.typography.bodyMedium)
        Hauptknopf(knopf, aktion = aktion)
    }
}
