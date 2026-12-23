package de.m3n5ch.rohrpost.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.m3n5ch.rohrpost.gestaltung.Symbolform

private val ZEICHEN = 16.dp

/** Farbe des Zeichens. „Gelesen“ trägt wie am Handy den farbigen Kreis der Hausfarben (ohne Angabe Koralle). */
@Composable
private fun zeichenfarbe(ton: Standton, leise: Color): Color = when (ton) {
    Standton.LEISE -> leise
    Standton.GELESEN -> Color.Unspecified
    Standton.FEHLER -> LocalFarben.current.koralle
}

@Composable
private fun wortfarbe(ton: Standton, leise: Color): Color = when (ton) {
    Standton.LEISE -> leise
    Standton.GELESEN -> LocalFarben.current.blau
    Standton.FEHLER -> LocalFarben.current.koralle
}

@Composable
private fun Standzeichen(w: Standwort, leise: Color, groesse: Dp = ZEICHEN, beschreiben: Boolean = true) {
    Row(
        if (beschreiben) Modifier.semantics(mergeDescendants = true) { contentDescription = w.beschreibung } else Modifier,
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Zeichen(w.form, zeichenfarbe(w.ton, leise), groesse)
        w.mikrofon?.let { Zeichen(Symbolform.MIKROFON, zeichenfarbe(it, leise), groesse) }
    }
}

/**
 * Der Stand neben der Uhrzeit einer eigenen Nachricht. [mitWort] nur bei der letzten, davor reicht das Zeichen. In einer
 * Gruppe öffnet ein Klick auf das Wort ([ansehen]) die Namen.
 */
@Composable
internal fun Standanzeige(w: Standwort, mitWort: Boolean, ansehen: (() -> Unit)? = null) {
    val leise = LocalFarben.current.aufBernsteinHell.copy(alpha = 0.7f)
    if (!mitWort) return Standzeichen(w, leise)
    Row(
        if (ansehen == null) Modifier else Modifier.clip(RoundedCornerShape(Rundung.klein)).klickbar("Zeigen, wer es gelesen hat", ansehen).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Text(w.text, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = wortfarbe(w.ton, leise))
        Standzeichen(w, leise, beschreiben = w.mikrofon != null)
    }
}

/** Unter der Blase, nur wenn etwas nicht von selbst weitergeht ([standwarnung]). */
@Composable
internal fun Standwarnung(text: String) {
    val f = LocalFarben.current
    Box(Modifier.padding(top = 4.dp).clip(RoundedCornerShape(Rundung.klein)).background(f.koralleHell).padding(horizontal = 10.dp, vertical = 5.dp)) {
        Text(text, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, color = f.koralle)
    }
}

/** Wer die letzte eigene Nachricht in der Gruppe gelesen hat, bei wem sie ankam und zu wem sie unterwegs ist. */
@Composable
internal fun StandDialog(haken: List<Mitgliedsstand>, offline: Boolean, zu: () -> Unit) {
    val f = LocalFarben.current
    AlertDialog(
        onDismissRequest = zu,
        title = { Text("Wer hat es gelesen?") },
        text = {
            Column(Modifier.width(380.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                for (z in Gruppenstand(haken).zeilen(offline)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Standzeichen(z, f.leise, 20.dp, beschreiben = false)
                        Text(z.text, style = MaterialTheme.typography.bodyLarge, color = wortfarbe(z.ton, f.tinte))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = zu) { Text("Schließen") } },
        shape = RoundedCornerShape(Rundung.blatt),
    )
}
