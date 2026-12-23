package de.m3n5ch.rohrpost.desktop.sprachmodell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import de.m3n5ch.rohrpost.desktop.Hinweis
import de.m3n5ch.rohrpost.desktop.LocalFarben
import de.m3n5ch.rohrpost.desktop.Rundung
import de.m3n5ch.rohrpost.desktop.Symbolknopf
import de.m3n5ch.rohrpost.desktop.klickbar
import de.m3n5ch.rohrpost.desktop.sprache.dauer
import de.m3n5ch.rohrpost.gestaltung.Symbolform
import de.m3n5ch.rohrpost.kern.Nachricht

/** Sprache zu Text des geöffneten Kontos, null in Vorschauen. */
internal val LocalSprachwerk = staticCompositionLocalOf<Sprachwerk?> { null }

/** Ob dieser PC Sprache in Text wandeln kann (whisper.cpp liegt bei). Sonst zeigt die Oberfläche nichts davon. */
@Composable
internal fun Sprachwerk.moeglich(): Boolean {
    val s by dienst.stand.collectAsState()
    return s != Modellstand.OhneProgramm && s != Modellstand.Pruefe
}

/** Unter einer eingehenden Sprachnachricht: ihr Text, „Wird abgeschrieben …“ oder „Abschreiben“. Ohne Modell nur schon Geschriebenes. */
@Composable
internal fun Abschriftzeile(n: Nachricht) {
    val werk = LocalSprachwerk.current ?: return
    if (!Abschriften.abschreibbar(n)) return
    val f = LocalFarben.current
    val stand by werk.abschriften.stand.collectAsState()
    val modell by werk.dienst.stand.collectAsState()
    val posten = Sprachposten(n.gespraech, n.kennung, n.eingang)
    val text = stand.texte[posten.schluessel]
    val klein = MaterialTheme.typography.bodySmall
    when {
        text != null -> if (text.isEmpty()) Text("Kein Text erkannt.", style = klein, color = f.leise) else Text(text, style = MaterialTheme.typography.bodyMedium, color = f.tinte)
        modell != Modellstand.Bereit -> Unit
        posten.schluessel in stand.offen -> Text("Wird abgeschrieben …", style = klein, color = f.leise)
        else -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (posten.schluessel in stand.gescheitert) Text("Das hat nicht geklappt.", style = klein, color = f.koralle)
            Text("Abschreiben", style = klein, color = f.blau, modifier = Modifier.klickbar("Sprachnachricht abschreiben") { werk.abschriften.abschreiben(posten) })
        }
    }
}

/**
 * „Diktieren“ rechts im Schreibfeld, dasselbe Zeichen wie am Handy, während des Zuhörens „Fertig“. Ohne Modell führt
 * er zum [einrichten]. Verschwindet der Knopf oder wechselt [ziel], ist das Diktat verworfen und das Mikrofon zu.
 */
@Composable
internal fun Diktierknopf(diktat: Diktat, ziel: String, werk: Sprachwerk, aktiv: Boolean, einrichten: () -> Unit) {
    val f = LocalFarben.current
    val stand by diktat.stand.collectAsState()
    DisposableEffect(diktat, ziel) { onDispose { diktat.verwerfen() } }
    Box(Modifier.padding(end = 6.dp)) {
        when (stand) {
            Diktatstand.Ruhe -> Symbolknopf(Symbolform.DIKTIEREN, "Diktieren", f.blau, aktiv = aktiv) {
                if (werk.dienst.stand.value == Modellstand.Bereit) diktat.beginnen() else einrichten()
            }
            is Diktatstand.Hoert -> Box(
                Modifier.clip(RoundedCornerShape(Rundung.mittel)).background(f.blau).klickbar("Diktat fertig") { diktat.fertig() }.padding(horizontal = 10.dp, vertical = 7.dp),
            ) { Text("Fertig", style = MaterialTheme.typography.labelLarge, color = f.aufBlau) }
            Diktatstand.Schreibt -> Symbolknopf(Symbolform.UHR, "Schreibt auf", f.leise, aktiv = false) {}
        }
    }
}

/** Über dem Schreibfeld, solange diktiert wird: dass zugehört oder aufgeschrieben wird, oder warum es nicht ging. */
@Composable
internal fun Diktatzeile(diktat: Diktat) {
    val stand by diktat.stand.collectAsState()
    val hinweis by diktat.hinweis.collectAsState()
    Diktatzeile(stand, hinweis) { diktat.verwerfen() }
}

@Composable
internal fun Diktatzeile(s: Diktatstand, hinweis: String, verwerfen: () -> Unit) {
    val f = LocalFarben.current
    if (s == Diktatstand.Ruhe) {
        if (hinweis.isNotEmpty()) Hinweis(hinweis, warnung = true)
        return
    }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(Rundung.mittel)).background(f.blauHell).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (s is Diktatstand.Hoert) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(f.koralle))
            Text("Ich höre zu. Sprich einfach.", style = MaterialTheme.typography.bodyMedium, color = f.tinte, modifier = Modifier.weight(1f))
            LinearProgressIndicator(progress = { s.pegel }, modifier = Modifier.width(80.dp), color = f.koralle, trackColor = f.linie)
            Text(dauer(s.ms), style = MaterialTheme.typography.labelMedium, color = f.leise)
        } else {
            Text("Ich schreibe es auf …", style = MaterialTheme.typography.bodyMedium, color = f.tinte, modifier = Modifier.weight(1f))
        }
        Symbolknopf(Symbolform.SCHLIESSEN, "Diktat verwerfen", f.leise, aktion = verwerfen)
    }
}

/** Einrichten, Fortschritt und Entfernen des Sprachmodells. */
@Composable
internal fun SprachmodellDialog(dienst: Sprachdienst, schliessen: () -> Unit) {
    val stand by dienst.stand.collectAsState()
    AlertDialog(
        onDismissRequest = schliessen,
        title = { Text("Abschrift und Diktieren") },
        text = { Modellinhalt(stand) },
        confirmButton = {
            when (stand) {
                Modellstand.Fehlt -> TextButton(onClick = { dienst.laden() }) { Text("Laden (${mb(Lieferung.MODELL.groesse)} MB)") }
                is Modellstand.Gescheitert -> TextButton(onClick = { dienst.laden() }) { Text("Noch einmal versuchen") }
                else -> TextButton(onClick = schliessen) { Text("Schließen") }
            }
        },
        dismissButton = {
            when (stand) {
                Modellstand.Fehlt, is Modellstand.Gescheitert -> TextButton(onClick = schliessen) { Text("Nicht jetzt") }
                is Modellstand.Laedt -> TextButton(onClick = { dienst.abbrechen() }) { Text("Laden abbrechen") }
                Modellstand.Bereit -> TextButton(onClick = { dienst.entfernen() }) { Text("Vom PC entfernen") }
                else -> Unit
            }
        },
        shape = RoundedCornerShape(Rundung.blatt),
    )
}

private fun mb(bytes: Long) = bytes / 1_000_000

@Composable
internal fun Modellinhalt(stand: Modellstand) {
    val f = LocalFarben.current
    val text = MaterialTheme.typography.bodyMedium
    Column(Modifier.widthIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        when (stand) {
            Modellstand.Bereit -> Text("Eingerichtet. Neue Sprachnachrichten schreibt dieser PC von selbst ab, bei älteren hilft „Abschreiben“ darunter. Zum Diktieren klickst du im Schreibfeld auf das Mikrofon mit den Zeilen.", style = text)
            is Modellstand.Laedt -> {
                Text(
                    if (stand.wartet) "Gerade kein Netz. Es geht von selbst weiter, sobald es wieder da ist."
                    else "Das Sprachmodell wird geladen. Du kannst Rohrpost solange weiter benutzen, auch dieses Fenster schließen.",
                    style = text,
                )
                LinearProgressIndicator(progress = { stand.bytes.toFloat() / Lieferung.MODELL.groesse }, modifier = Modifier.fillMaxWidth(), color = f.blau, trackColor = f.linie)
                Text("${mb(stand.bytes)} von ${mb(Lieferung.MODELL.groesse)} MB", style = MaterialTheme.typography.bodySmall, color = f.leise)
            }
            is Modellstand.Gescheitert -> Text(
                when (stand.grund) {
                    "PLATZ" -> "Auf der Festplatte ist zu wenig Platz. Das Sprachmodell braucht rund 800 MB."
                    "PRUEFSUMME" -> "Die geladene Datei war beschädigt und wurde gelöscht."
                    else -> "Das Laden hat nicht geklappt."
                },
                style = text, color = f.koralle,
            )
            else -> Text("Dieser PC kann Sprachnachrichten als Text zeigen und aufschreiben, was du sagst. Dafür lädt er einmal ein Sprachmodell von huggingface.co. Danach geht alles ohne Internet, deine Stimme bleibt auf diesem PC.", style = text)
        }
    }
}
