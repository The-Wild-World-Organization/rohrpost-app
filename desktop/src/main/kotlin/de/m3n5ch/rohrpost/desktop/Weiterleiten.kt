package de.m3n5ch.rohrpost.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.m3n5ch.rohrpost.kern.Gespraech

/**
 * Weiterleiten (Variante A vom 17.12.2026, wie am Handy): Ein Klick auf einen Chat schickt die Nachricht sofort dorthin,
 * ohne weitere Frage. Es geht ein ganz gewöhnlicher Text oder Anhang hinaus, kein Etikett.
 */
@Composable
internal fun WeiterleitenDialog(ziele: List<Gespraech>, weiter: (Gespraech) -> Unit, abbrechen: () -> Unit) {
    val f = LocalFarben.current
    AlertDialog(
        onDismissRequest = abbrechen,
        title = { Text("Weiterleiten an …") },
        text = {
            if (ziele.isEmpty()) {
                Text("Es gibt keinen Chat, an den sich gerade etwas schicken lässt.", style = MaterialTheme.typography.bodyMedium, color = f.leise)
            } else {
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(ziele, key = { it.konto }) { g ->
                        Karte(Modifier.fillMaxWidth(), aktion = { weiter(g) }) {
                            Bildchen(g.name.ifBlank { "?" }, gruppe = g.gruppe != null)
                            Text(gespraechsname(g.konto, g.name, g.gruppe != null), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = abbrechen) { Text("Abbrechen") } },
        shape = RoundedCornerShape(Rundung.blatt),
    )
}

/** Legt [text] in die Zwischenablage. `false`, wenn ein anderes Programm sie gerade gesperrt hält. */
internal fun inZwischenablage(text: String): Boolean =
    try {
        java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(java.awt.datatransfer.StringSelection(text), null)
        true
    } catch (_: Exception) {
        false
    }
