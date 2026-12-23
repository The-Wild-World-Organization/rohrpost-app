package de.m3n5ch.rohrpost.desktop

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.m3n5ch.rohrpost.kern.Abstimmungsstand
import de.m3n5ch.rohrpost.kern.Gespraech

private val ROT get() = Festfarben.auflegenRot

/** Die Abstimmung als Karte: Antworten zum Anklicken (Kästchen bei mehreren, sonst Kreis), Balken und Zahl. */
@Composable
internal fun Abstimmungskarte(frage: String, a: Abstimmungsstand, ich: String, kannAbstimmen: Boolean, antippen: (Int) -> Unit) {
    val eigene = a.auswahlVon(ich)
    val gesamt = a.stimmen.size
    Column(Modifier.padding(vertical = 2.dp)) {
        Text(frage, fontWeight = FontWeight.Bold)
        Text(
            when {
                a.beendet != null -> "Abstimmung beendet"
                a.mehrere -> "Abstimmung, mehrere Antworten möglich"
                else -> "Abstimmung"
            },
            style = MaterialTheme.typography.bodySmall,
        )
        a.antworten.forEachIndexed { i, antwort ->
            val zahl = a.waehler(i).size
            val an = i in eigene
            Row(
                Modifier.fillMaxWidth().clickable(enabled = kannAbstimmen) { antippen(i) }.padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (a.mehrere) Checkbox(an, { antippen(i) }, enabled = kannAbstimmen) else RadioButton(an, { antippen(i) }, enabled = kannAbstimmen)
                Column(Modifier.weight(1f)) {
                    Text(antwort)
                    LinearProgressIndicator(progress = { anteil(zahl, gesamt) }, modifier = Modifier.fillMaxWidth())
                }
                Text("$zahl")
            }
        }
    }
}

/** Wer was gewählt hat, je Antwort die Namen. */
@Composable
internal fun WaehlerDialog(a: Abstimmungsstand, name: (String) -> String, schliessen: () -> Unit) {
    AlertDialog(
        onDismissRequest = schliessen,
        confirmButton = { TextButton(onClick = schliessen) { Text("Schließen") } },
        title = { Text("Wer hat was gewählt") },
        text = {
            Column(Modifier.heightIn(max = 400.dp)) {
                a.antworten.forEachIndexed { i, antwort ->
                    val wer = a.waehler(i)
                    Text("$antwort (${wer.size})", fontWeight = FontWeight.Bold)
                    Text(if (wer.isEmpty()) "Niemand" else wer.joinToString(", ") { name(it) })
                }
            }
        },
    )
}

/** Rückfrage vor dem Löschen wie am Handy (Variante A vom 18.12.2026): „Bei mir“ oder, wo es geht, „Für alle“. */
@Composable
internal fun LoeschenDialog(fuerAlleMoeglich: Boolean, loeschen: (fuerAlle: Boolean) -> Unit, abbrechen: () -> Unit) {
    AlertDialog(
        onDismissRequest = abbrechen,
        title = { Text("Nachricht löschen?") },
        text = {
            Text(
                if (fuerAlleMoeglich) {
                    "Bei „Für alle“ steht bei allen „Nachricht gelöscht“. Wer eine ältere Rohrpost hat, sieht sie noch."
                } else {
                    "Die Nachricht verschwindet nur an diesem PC, auf dem Handy bleibt sie."
                },
            )
        },
        dismissButton = { TextButton(onClick = abbrechen) { Text("Abbrechen") } },
        confirmButton = {
            Row {
                TextButton(onClick = { loeschen(false) }) { Text("Bei mir") }
                if (fuerAlleMoeglich) TextButton(onClick = { loeschen(true) }) { Text("Für alle", color = ROT) }
            }
        },
    )
}

/**
 * Neue Abstimmung oder eine bearbeiten ([vorher] gesetzt). Die Antwortzeilen wachsen von selbst ([antwortzeilen]),
 * „Senden“ geht erst, wenn der Kern die Abstimmung annimmt ([abstimmungsentwurf]).
 */
@Composable
internal fun AbstimmungDialog(vorher: Abstimmungsentwurf?, senden: (Abstimmungsentwurf) -> Unit, abbrechen: () -> Unit) {
    var frage by remember { mutableStateOf(vorher?.frage.orEmpty()) }
    var zeilen by remember { mutableStateOf(antwortzeilen(vorher?.antworten.orEmpty())) }
    var mehrere by remember { mutableStateOf(vorher?.mehrere ?: false) }
    val entwurf = abstimmungsentwurf(frage, zeilen, mehrere)
    AlertDialog(
        onDismissRequest = abbrechen,
        title = { Text(if (vorher == null) "Abstimmung" else "Abstimmung bearbeiten") },
        text = {
            Column(Modifier.width(420.dp).heightIn(max = 520.dp)) {
                if (vorher != null) {
                    Text("Alle bisherigen Stimmen werden gelöscht, alle müssen neu abstimmen. Die Abstimmung kommt unten im Chat neu.", style = MaterialTheme.typography.bodySmall)
                }
                OutlinedTextField(frage, { frage = it }, label = { Text("Frage") }, modifier = Modifier.fillMaxWidth())
                LazyColumn(Modifier.weight(1f, fill = false)) {
                    items(zeilen.size) { i ->
                        OutlinedTextField(
                            zeilen[i],
                            { neu -> zeilen = antwortzeilen(zeilen.toMutableList().also { it[i] = neu }) },
                            label = { Text("Antwort ${i + 1}") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Switch(mehrere, { mehrere = it })
                    Text("Mehrere Antworten")
                }
            }
        },
        dismissButton = { TextButton(onClick = abbrechen) { Text("Abbrechen") } },
        confirmButton = { TextButton(onClick = { entwurf?.let(senden) }, enabled = entwurf != null) { Text("Senden") } },
    )
}

/** Neue Gruppe: Name und Häkchen bei den Kontakten (nur Gespräche zu zweit, wie am Handy). */
@Composable
internal fun GruppeDialog(kontakte: List<Gespraech>, anlegen: (String, List<String>) -> Unit, abbrechen: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var gewaehlt by remember { mutableStateOf(emptySet<String>()) }
    AlertDialog(
        onDismissRequest = abbrechen,
        title = { Text("Gruppe anlegen") },
        text = {
            Column(Modifier.width(380.dp).heightIn(max = 520.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Name der Gruppe") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (kontakte.isEmpty()) Text("Noch keine Kontakte. Erst mit jemandem schreiben, dann eine Gruppe anlegen.", fontStyle = FontStyle.Italic)
                LazyColumn(Modifier.weight(1f, fill = false)) {
                    items(kontakte, key = { it.konto }) { k ->
                        val an = k.konto in gewaehlt
                        val schalten = { gewaehlt = if (an) gewaehlt - k.konto else gewaehlt + k.konto }
                        Row(Modifier.fillMaxWidth().clickable(onClick = schalten), verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(an, { schalten() })
                            Text(gespraechsname(k.konto, k.name, false))
                        }
                    }
                }
            }
        },
        dismissButton = { TextButton(onClick = abbrechen) { Text("Abbrechen") } },
        confirmButton = {
            TextButton(onClick = { anlegen(name.trim(), gewaehlt.toList()) }, enabled = gruppeGueltig(name, gewaehlt.size)) { Text("Anlegen") }
        },
    )
}
