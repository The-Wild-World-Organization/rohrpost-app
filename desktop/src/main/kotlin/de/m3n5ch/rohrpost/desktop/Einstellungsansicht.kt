package de.m3n5ch.rohrpost.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import de.m3n5ch.rohrpost.desktop.galerie.Galerieproblem
import de.m3n5ch.rohrpost.gestaltung.PcMasse
import de.m3n5ch.rohrpost.gestaltung.Symbolform

/** Was die Einstellungsseite zeigt. Ohne Briefträger, damit sie sich ohne Konto zeichnen lässt (`VorschauTest`). */
internal class Einstellungsstand(
    val groesse: Groesse,
    val lesebestaetigungen: Boolean,
    val linkvorschau: Boolean,
    val galerie: Boolean,
    val galerieproblem: Galerieproblem?,
    /** Kurzer Stand von „Abschrift und Diktieren“, `null`, wenn dieser PC das nicht kann. */
    val sprachmodell: String?,
    val neuigkeiten: Boolean,
    val projekte: List<String>,
    val ausgeblendet: Set<String>,
    val nichtGespeichert: Boolean,
    val ueber: List<Pair<String, String>>,
)

/** Was sich auf der Einstellungsseite tun lässt. */
internal class Einstellungstaten(
    val groesse: (Groesse) -> Unit = {},
    val lesebestaetigungen: (Boolean) -> Unit = {},
    val linkvorschau: (Boolean) -> Unit = {},
    val galerie: (Boolean) -> Unit = {},
    val galerieOeffnen: () -> Unit = {},
    val sprachmodell: () -> Unit = {},
    val neuigkeiten: (Boolean) -> Unit = {},
    val projekt: (String, Boolean) -> Unit = { _, _ -> },
    val anleitung: () -> Unit = {},
    val datenschutz: () -> Unit = {},
    val regeln: () -> Unit = {},
    val quelltext: () -> Unit = {},
    val protokoll: () -> Unit = {},
    val abmelden: () -> Unit = {},
)

/** Die Einstellungen als eine Seite mit Abschnitten, wie hinter dem Zahnrad am Handy. */
@Composable
internal fun Einstellungsansicht(s: Einstellungsstand, t: Einstellungstaten) {
    val f = LocalFarben.current
    Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = PcMasse.INHALT_MAX.dp).fillMaxWidth().padding(24.dp)) {
            Text("Einstellungen", style = MaterialTheme.typography.headlineMedium)
            if (s.nichtGespeichert) Box(Modifier.padding(top = 12.dp)) { Hinweis("Das ließ sich nicht speichern. Ist die Festplatte voll?", warnung = true) }

            Abschnitt("Anzeige") {
                Column(Modifier.padding(horizontal = 18.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Schriftgröße", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (g in Groesse.entries) Wahlfeld(g.bezeichnung, g == s.groesse) { t.groesse(g) }
                    }
                }
            }
            Abschnitt("Privatsphäre") {
                Schalterzeile(
                    "Lesebestätigungen", if (s.lesebestaetigungen) "Andere sehen, wenn du hier am PC gelesen hast, und du siehst es bei ihnen. Fürs Handy gilt der Schalter dort."
                    else "Aus. Vom PC geht kein „gelesen“ hinaus, und du siehst hier keins. Fürs Handy gilt der Schalter dort.",
                    s.lesebestaetigungen, t.lesebestaetigungen,
                )
                Trenner()
                Schalterzeile(
                    "Link-Vorschau", if (s.linkvorschau) "Schickst du einen Link, holt dieser PC Titel und Bild der Seite und schickt sie mit." else "Aus. Links gehen ohne Titel und Bild hinaus.",
                    s.linkvorschau, t.linkvorschau,
                )
            }
            Abschnitt("Nachrichten") {
                Schalterzeile(
                    "Fotos und Videos auf dem PC ablegen",
                    if (s.galerie) "Alle Fotos und Videos aus Rohrpost liegen auch in „Bilder\\Rohrpost“ und „Videos\\Rohrpost“, dort unverschlüsselt. Sichert OneDrive diese Ordner, landen sie auch dort."
                    else "Aus. Fotos und Videos bleiben verschlüsselt in Rohrpost. Was schon abgelegt ist, bleibt liegen.",
                    s.galerie, t.galerie,
                )
                if (s.galerie) {
                    if (s.galerieproblem != null) Box(Modifier.padding(start = 18.dp, end = 18.dp, bottom = 10.dp)) {
                        Hinweis(
                            when (s.galerieproblem) {
                                Galerieproblem.ORDNER -> "Windows verrät gerade nicht, wo deine Bilder liegen. Ich versuche es von selbst wieder."
                                Galerieproblem.SCHREIBEN -> "Das Ablegen klappt gerade nicht (Festplatte voll oder Ordner gesperrt). Ich versuche es von selbst wieder."
                            },
                            warnung = true,
                        )
                    }
                    Trenner()
                    Linkzeile("Ordner mit den Bildern öffnen", aktion = t.galerieOeffnen)
                }
                if (s.sprachmodell != null) {
                    Trenner()
                    Linkzeile("Abschrift und Diktieren", s.sprachmodell, aktion = t.sprachmodell)
                }
            }
            Abschnitt("Neuigkeiten") {
                Schalterzeile(
                    "„Neuigkeiten“ in der Leiste zeigen",
                    if (s.neuigkeiten) "Zeigt, was es Neues in anderen Projekten gibt. Das holt Rohrpost von seinem Server, es sind keine Nachrichten." else "Aus. Dann fragt Rohrpost nie nach Neuigkeiten.",
                    s.neuigkeiten, t.neuigkeiten,
                )
                if (s.neuigkeiten && s.projekte.isNotEmpty()) {
                    Trenner()
                    Text("Diese Projekte zeigen:", Modifier.padding(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 4.dp), style = MaterialTheme.typography.bodyMedium, color = f.leise)
                    for (p in s.projekte) {
                        val an = p !in s.ausgeblendet
                        Row(
                            Modifier.fillMaxWidth().pointerHoverIcon(PointerIcon.Hand).toggleable(an, role = Role.Checkbox) { t.projekt(p, it) }.padding(horizontal = 18.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Checkbox(an, null)
                            Text(p, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                    Box(Modifier.padding(bottom = 6.dp))
                }
            }
            Abschnitt("Hilfe und Info") {
                Linkzeile("Anleitung", "öffnet im Browser", aktion = t.anleitung)
                Trenner()
                Linkzeile("Datenschutz", "öffnet im Browser", aktion = t.datenschutz)
                Trenner()
                Linkzeile("Regeln und Melden", "öffnet im Browser", aktion = t.regeln)
                Trenner()
                Linkzeile("Quelltext", "öffnet im Browser", aktion = t.quelltext)
                Trenner()
                Linkzeile("Protokoll", "für die Fehlersuche", aktion = t.protokoll)
                Trenner()
                Column(Modifier.padding(horizontal = 18.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Über Rohrpost", style = MaterialTheme.typography.titleMedium)
                    for ((was, wert) in s.ueber) Text("$was: $wert", style = MaterialTheme.typography.bodyMedium, color = f.leise)
                }
            }
            Abschnitt("Dieser PC") {
                Linkzeile("Dieses Gerät abmelden", warnt = true, aktion = t.abmelden)
            }
        }
    }
}

@Composable
private fun Abschnitt(titel: String, inhalt: @Composable ColumnScope.() -> Unit) {
    val f = LocalFarben.current
    Text(titel.uppercase(), Modifier.padding(start = 18.dp, top = 22.dp, bottom = 6.dp).semantics { heading() }, style = MaterialTheme.typography.labelLarge, color = f.leise)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(Rundung.gross)).background(f.karte), content = inhalt)
}

@Composable
private fun Schalterzeile(titel: String, text: String, an: Boolean, schalten: (Boolean) -> Unit) {
    val f = LocalFarben.current
    Row(
        Modifier.fillMaxWidth().pointerHoverIcon(PointerIcon.Hand).toggleable(an, role = Role.Switch, onValueChange = schalten).padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(titel, style = MaterialTheme.typography.titleMedium)
            Text(text, style = MaterialTheme.typography.bodyMedium, color = f.leise)
        }
        Switch(
            an, null,
            colors = SwitchDefaults.colors(checkedTrackColor = f.blau, checkedThumbColor = f.aufBlau, uncheckedTrackColor = f.grund, uncheckedThumbColor = f.leise, uncheckedBorderColor = f.linie),
        )
    }
}

@Composable
private fun Linkzeile(titel: String, wert: String? = null, warnt: Boolean = false, aktion: () -> Unit) {
    val f = LocalFarben.current
    Row(
        Modifier.fillMaxWidth().klickbar(titel, aktion).heightIn(min = 48.dp).padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(titel, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = if (warnt) f.koralle else f.tinte)
        if (wert != null) Text(wert, style = MaterialTheme.typography.bodyMedium, color = f.leise)
        if (warnt) Zeichen(Symbolform.VERLASSEN, f.koralle, 18.dp) else Zeichen(Symbolform.ZURUECK, f.leise, 18.dp, Modifier.rotate(180f))
    }
}

@Composable
private fun Wahlfeld(text: String, gewaehlt: Boolean, aktion: () -> Unit) {
    val f = LocalFarben.current
    val form = RoundedCornerShape(Rundung.klein)
    Box(
        Modifier.clip(form).background(if (gewaehlt) f.blauHell else f.karte).border(if (gewaehlt) 2.dp else 1.dp, if (gewaehlt) f.blau else f.linie, form)
            .pointerHoverIcon(PointerIcon.Hand).selectable(gewaehlt, role = Role.RadioButton, onClick = aktion).padding(horizontal = 14.dp, vertical = 8.dp),
    ) { Text(text, style = MaterialTheme.typography.bodyLarge) }
}

/** Fragt vor dem Abmelden einmal nach. [fehler] sagt, warum es zuletzt nicht ging. */
@Composable
internal fun AbmeldenDialog(laeuft: Boolean, fehler: String, abmelden: () -> Unit, schliessen: () -> Unit) {
    AlertDialog(
        onDismissRequest = { if (!laeuft) schliessen() },
        title = { Text("Dieses Gerät abmelden?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Rohrpost löscht auf diesem PC alle Chats, Anhänge und das Sprachmodell. Was noch nicht gesendet ist, geht nicht mehr hinaus. Dein Handy und dein Konto bleiben, wie sie sind.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text("Selbst gespeicherte und abgelegte Fotos und Videos bleiben auf dem PC. Du kannst ihn jederzeit neu koppeln.", style = MaterialTheme.typography.bodyMedium)
                if (fehler.isNotEmpty()) Hinweis(fehler, warnung = true)
            }
        },
        confirmButton = { TextButton(onClick = abmelden, enabled = !laeuft) { Text(if (laeuft) "Einen Moment …" else "Abmelden", color = LocalFarben.current.koralle) } },
        dismissButton = { TextButton(onClick = schliessen, enabled = !laeuft) { Text("Abbrechen") } },
        shape = RoundedCornerShape(Rundung.blatt),
    )
}
