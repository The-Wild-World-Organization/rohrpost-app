package de.m3n5ch.rohrpost.desktop

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.m3n5ch.rohrpost.gestaltung.PcMasse
import de.m3n5ch.rohrpost.gestaltung.Symbolform
import de.m3n5ch.rohrpost.kern.Briefdienst
import de.m3n5ch.rohrpost.kern.Gespraech
import de.m3n5ch.rohrpost.kern.Gruppe
import de.m3n5ch.rohrpost.kern.Inhalt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal const val NICHT_MEHR_DABEI = "Du bist nicht mehr in dieser Gruppe. Was hier steht, bleibt zum Nachlesen."
private const val KLAPPTE_NICHT = "Das hat gerade nicht geklappt. Bitte noch einmal versuchen."

/**
 * Das Fenster hinter dem Namen einer Gruppe (Paket „Gruppen am PC“): wer dabei ist, für Verwalter „Name oder Mitglieder
 * ändern“, für alle „Gruppe verlassen“. [einladbar] sind die Kontakte, an die gerade eine Einladung hinausgehen kann.
 */
@Composable
internal fun Gruppenfenster(b: Briefdienst, g: Gruppe, gespraeche: List<Gespraech>, einladbar: Set<String>, zu: () -> Unit) {
    val bereich = rememberCoroutineScope()
    var aendern by remember { mutableStateOf<Gruppenblick?>(null) }
    var laeuft by remember { mutableStateOf(false) }
    var fehler by remember { mutableStateOf(false) }
    val menschen = gespraeche.filter { it.gruppe == null }
    val blick = gruppenblick(g, b.adresse.konto, b.kontoname.orEmpty(), menschen.associate { it.konto to it.name })

    /** [danach] läuft auch, wenn es nicht ging (`false`). */
    fun ausfuehren(arbeit: () -> Boolean, danach: (Boolean) -> Unit) {
        if (laeuft) return
        laeuft = true
        fehler = false
        bereich.launch {
            val ok = withContext(Dispatchers.IO) { arbeit() }
            laeuft = false
            fehler = !ok
            danach(ok)
        }
    }

    // Wer inzwischen kein Verwalter mehr ist, landet wieder in der Übersicht.
    val vorher = aendern?.takeIf { blick.darfAendern }
    if (vorher != null) {
        val dabei = vorher.andere.map { it.konto }.toSet()
        val wahl = vorher.andere.map { Wahlmensch(it.konto, it.name, ersteller = it.ersteller, dabei = true) } +
            menschen.filter { it.konto !in dabei && it.konto != b.adresse.konto }.map { Wahlmensch(it.konto, it.name, gesperrt = it.konto !in einladbar) }
        GruppeAendernDialog(
            vorher.name, wahl.sortedWith(compareBy({ it.name.isBlank() }, { it.name.lowercase() })), vorher.andere.filter { it.verwalter }.map { it.konto }.toSet(), laeuft, fehler,
            speichern = { name, gewaehlt, chefs ->
                var stand = vorher
                ausfuehren({ gruppeSpeichern(b, vorher, name, gewaehlt, chefs).also { stand = it.stand }.ok }) { ok -> aendern = if (ok) null else stand }
            },
            abbrechen = { aendern = null; fehler = false },
        )
    } else {
        GruppeInfoDialog(
            blick, laeuft, fehler,
            aendern = { fehler = false; aendern = blick },
            verlassen = {
                ausfuehren({
                    try {
                        b.austreten(g.kennung)
                        logbuch.schreiben("GRUPPE_VERLASSEN")
                        true
                    } catch (e: Exception) {
                        logbuch.fehler("GRUPPE_VERLASSEN_GESCHEITERT", e)
                        false
                    }
                }) { ok -> if (ok) zu() }
            },
            zu = zu,
        )
    }
}

/** Wer in der Gruppe ist. Verlassen fragt einmal nach, der Chat bleibt danach zum Nachlesen. */
@Composable
internal fun GruppeInfoDialog(g: Gruppenblick, laeuft: Boolean, fehler: Boolean, aendern: () -> Unit, verlassen: () -> Unit, zu: () -> Unit) {
    val f = LocalFarben.current
    var fragen by remember { mutableStateOf(false) }
    // Solange etwas läuft, bleibt das Fenster offen: Sonst sähe niemand, wenn es scheitert.
    AlertDialog(
        onDismissRequest = { if (!laeuft) zu() },
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Bildchen(g.name, gruppe = true)
                Text(g.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        },
        text = {
            Column(Modifier.width(400.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!g.aktiv) Hinweis(NICHT_MEHR_DABEI)
                Text(if (g.mitglieder.size == 1) "1 Mitglied" else "${g.mitglieder.size} Mitglieder", style = MaterialTheme.typography.titleMedium, color = f.tinte)
                LazyColumn(Modifier.weight(1f, fill = false).heightIn(max = 340.dp)) {
                    items(g.mitglieder, key = { it.konto }) { m ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Bildchen(m.name.ifBlank { if (m.ich) "Du" else "?" }, groesse = 38.dp)
                            Column(Modifier.weight(1f)) {
                                Text(if (m.ich) "Du selbst" else gespraechsname(m.konto, m.name, false), style = MaterialTheme.typography.titleMedium, color = f.tinte, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (m.ersteller) Text("Hat die Gruppe angelegt", style = MaterialTheme.typography.bodySmall, color = f.leise)
                            }
                            if (m.verwalter) Text(
                                "Verwalter", color = f.blau, style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.border(1.5.dp, f.blau, RoundedCornerShape(Rundung.mittel)).padding(horizontal = 10.dp, vertical = 3.dp),
                            )
                        }
                    }
                }
                if (fehler) Hinweis(KLAPPTE_NICHT, warnung = true)
                when {
                    laeuft -> Text("Einen Moment …", style = MaterialTheme.typography.bodyMedium, color = f.leise)
                    fragen && g.aktiv -> {
                        Hinweis("„${g.name}“ wirklich verlassen? Du bekommst dann keine Nachrichten mehr aus der Gruppe. Was schon da ist, bleibt zum Nachlesen.", warnung = true)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Nebenknopf("Doch nicht") { fragen = false }
                            Hauptknopf("Ja, verlassen") { fragen = false; verlassen() }
                        }
                    }
                    g.aktiv -> {
                        if (g.darfAendern) Hauptknopf("Name oder Mitglieder ändern", aktion = aendern)
                        else Text("Namen und Mitglieder ändern die Verwalter.", style = MaterialTheme.typography.bodyMedium, color = f.leise)
                        Nebenknopf("Gruppe verlassen", Symbolform.VERLASSEN) { fragen = true }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = zu, enabled = !laeuft) { Text("Schließen") } },
        shape = RoundedCornerShape(Rundung.blatt),
    )
}

/**
 * Eine Zeile zum Ankreuzen. [ersteller] bleibt immer dabei und Verwalter. [dabei]: schon Mitglied, nur dann gibt es
 * den Schalter „Verwalter“. [gesperrt]: An diesen Kontakt kann gerade keine Einladung hinaus.
 */
internal class Wahlmensch(val konto: String, val name: String, val ersteller: Boolean = false, val dabei: Boolean = false, val gesperrt: Boolean = false) {
    override fun toString(): String = "Wahlmensch"
}

/** „Gruppe ändern“: Name, Häkchen und für Mitglieder der Schalter „Verwalter“. */
@Composable
internal fun GruppeAendernDialog(
    name: String, menschen: List<Wahlmensch>, verwalter: Set<String>, laeuft: Boolean, fehler: Boolean,
    speichern: (name: String, gewaehlt: Set<String>, chefs: Set<String>) -> Unit, abbrechen: () -> Unit,
) {
    val f = LocalFarben.current
    // Ändert sich nach einem halb gelungenen „Speichern“, die Auswahl darunter bleibt.
    val bisher = menschen.filter { it.dabei }.map { it.konto }.toSet()
    var titel by remember { mutableStateOf(name) }
    var wahl by remember { mutableStateOf(bisher) }
    var chefs by remember { mutableStateOf(verwalter) }
    AlertDialog(
        onDismissRequest = { if (!laeuft) abbrechen() },
        title = { Text("Gruppe ändern") },
        text = {
            Column(Modifier.width(420.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(titel, { titel = Personen.gekuerzt(it, Inhalt.MAX_NAME) }, Modifier.fillMaxWidth(), singleLine = true, shape = RoundedCornerShape(Rundung.mittel), label = { Text("Name der Gruppe") })
                Text("Verwalter dürfen den Namen ändern, Leute hinzufügen und herausnehmen. Neu Ausgewählte bekommen eine Einladung und treten erst mit Ja bei.", style = MaterialTheme.typography.bodyMedium, color = f.leise)
                LazyColumn(Modifier.weight(1f, fill = false).heightIn(max = 380.dp)) {
                    items(menschen, key = { it.konto }) { m ->
                        val an = m.konto in wahl
                        val frei = !m.ersteller && !m.gesperrt && !laeuft
                        Column(Modifier.fillMaxWidth()) {
                            Row(
                                Modifier.fillMaxWidth().toggleable(an, enabled = frei, role = Role.Checkbox) { wahl = if (it) wahl + m.konto else wahl - m.konto }.padding(vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Bildchen(m.name.ifBlank { "?" }, groesse = 38.dp)
                                Column(Modifier.weight(1f)) {
                                    Text(gespraechsname(m.konto, m.name, false), style = MaterialTheme.typography.titleMedium, color = if (m.gesperrt) f.leise else f.tinte, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    val dazu = when {
                                        m.ersteller -> "Hat die Gruppe angelegt"
                                        m.gesperrt -> "Lässt sich gerade nicht einladen"
                                        an && !m.dabei -> "Bekommt eine Einladung"
                                        !an && m.dabei -> "Wird herausgenommen"
                                        else -> null
                                    }
                                    if (dazu != null) Text(dazu, style = MaterialTheme.typography.bodySmall, color = f.leise)
                                }
                                Checkbox(an, onCheckedChange = null, enabled = frei)
                            }
                            if (an && m.dabei) {
                                val chef = m.ersteller || m.konto in chefs
                                Row(
                                    Modifier.fillMaxWidth().toggleable(chef, enabled = frei, role = Role.Switch) { chefs = if (it) chefs + m.konto else chefs - m.konto }.padding(start = 50.dp, bottom = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text("Verwalter", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = f.tinte)
                                    Switch(
                                        chef, onCheckedChange = null, enabled = frei,
                                        colors = SwitchDefaults.colors(checkedTrackColor = f.blau, checkedThumbColor = f.aufBlau, uncheckedTrackColor = f.grund, uncheckedThumbColor = f.leise, uncheckedBorderColor = f.leise),
                                    )
                                }
                            }
                        }
                    }
                }
                if (bisher.isNotEmpty() && bisher.none { it in wahl }) Hinweis("Jemand von bisher muss dabeibleiben. Willst du nicht mehr mitmachen, verlass die Gruppe.")
                if (fehler) Hinweis(KLAPPTE_NICHT, warnung = true)
                if (laeuft) Text("Einen Moment …", style = MaterialTheme.typography.bodyMedium, color = f.leise)
            }
        },
        // Wer abgewählt ist, kann kein Verwalter bleiben.
        confirmButton = { TextButton(onClick = { speichern(titel, wahl, chefs.filter { it in wahl }.toSet()) }, enabled = !laeuft && gruppeSpeicherbar(titel, bisher, wahl)) { Text("Speichern") } },
        dismissButton = { TextButton(onClick = abbrechen, enabled = !laeuft) { Text("Abbrechen") } },
        shape = RoundedCornerShape(Rundung.blatt),
    )
}

/** Einladung in eine Gruppe in der Blase, Sätze wie am Handy. Bei eigenen nur der Stand. */
@Composable
internal fun Einladungsinhalt(text: String?, partner: String, lage: Kontaktlage, farbe: Color, antworten: (Boolean) -> Unit) {
    val e = remember(text) { Einladungstext(text) }
    Column(Modifier.widthIn(max = 340.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Einladung: „${e.gruppe}“", style = MaterialTheme.typography.titleMedium, color = farbe)
        Text(einladungssatz(lage, partner), style = MaterialTheme.typography.bodyMedium, color = farbe)
        if (lage == Kontaktlage.FRAGE_OFFEN) {
            if (e.dabei.isNotEmpty()) Text("Schon dabei: ${e.dabei}", style = MaterialTheme.typography.bodyMedium, color = farbe)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Nebenknopf("Nein") { antworten(false) }
                Hauptknopf("Ja, beitreten") { antworten(true) }
            }
        }
    }
}

/** Stille Zeile im Verlauf einer Gruppe (hinzugekommen, entfernt, gegangen), ohne Blase und ohne Menü. */
@Composable
internal fun Hinweiszeile(text: String) {
    Box(Modifier.widthIn(max = PcMasse.INHALT_MAX.dp).fillMaxWidth().padding(horizontal = 24.dp, vertical = 5.dp), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodySmall, color = LocalFarben.current.leise, textAlign = TextAlign.Center)
    }
}
