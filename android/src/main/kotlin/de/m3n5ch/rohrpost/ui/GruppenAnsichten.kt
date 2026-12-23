package de.m3n5ch.rohrpost.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.m3n5ch.rohrpost.R

/** Ein Mensch, der in eine Gruppe kann (seit M8c). */
class Wahlzeile(val konto: String, val name: String) {
    override fun toString(): String = "Wahlzeile"
}

/**
 * Gruppe anlegen oder (Verwalter) ändern, seit M8c: oben der Name, darunter eine große Zeile je Mensch zum
 * Ankreuzen. Der Name kommt nicht in den gespeicherten Zustand der Oberfläche.
 *
 * Seit dem Paket „Gruppen verwalten“ (Variante B, Wahl des Eigentümers vom 12.12.2026): Beim Ändern ([verwalter]
 * gesetzt) trägt jeder angekreuzte Mensch darunter einen Schalter „Verwalter“. [fest] ist der Mensch, der die
 * Gruppe angelegt hat, wenn es nicht dieses Handy ist: Er bleibt dabei und Verwalter, beides ist nicht zu ändern.
 */
@Composable
fun GruppeBearbeitenAnsicht(
    neu: Boolean,
    name: String,
    menschen: List<Wahlzeile>,
    gewaehlt: Set<String>,
    laeuft: Boolean,
    fehler: Boolean,
    speichern: (String, List<String>, List<String>) -> Unit,
    abbrechen: () -> Unit,
    verwalter: Set<String>? = null,
    fest: String? = null,
) {
    val f = LocalFarben.current
    var titel by remember { mutableStateOf(name) }
    var wahl by remember { mutableStateOf(gewaehlt) }
    var chefs by remember { mutableStateOf(verwalter.orEmpty()) }
    Seite {
        Titel(stringResource(if (neu) R.string.gruppe_neu_titel else R.string.gruppe_aendern_titel))
        Feld(titel, { if (it.encodeToByteArray().size <= NAME_MAX) titel = it }, stringResource(R.string.gruppe_name))
        Text(stringResource(R.string.gruppe_wer), style = MaterialTheme.typography.titleMedium, color = f.tinte)
        if (menschen.isEmpty()) Absatz(stringResource(R.string.gruppe_niemand))
        if (verwalter != null) Text(stringResource(R.string.gruppe_verwalter_erklaert), style = MaterialTheme.typography.bodyMedium, color = f.leise)
        if (!neu) Text(stringResource(R.string.gruppe_einladen_hinweis), style = MaterialTheme.typography.bodyMedium, color = f.leise)
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(Rundung.gross)).background(f.karte).border(1.dp, f.linie, RoundedCornerShape(Rundung.gross))) {
            menschen.forEach { m ->
                val gesperrt = m.konto == fest
                val an = gesperrt || m.konto in wahl
                val anzeigename = m.name.ifBlank { stringResource(R.string.ohne_namen) }
                Column(Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.fillMaxWidth()
                            .toggleable(value = an, enabled = !gesperrt, role = Role.Checkbox) { wahl = if (it) wahl + m.konto else wahl - m.konto }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Bildchen(anzeigename, groesse = 52.dp)
                        Column(Modifier.weight(1f)) {
                            Text(anzeigename, style = MaterialTheme.typography.titleLarge, fontSize = 21.sp, color = f.tinte, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (gesperrt) Text(stringResource(R.string.gruppe_ersteller), style = MaterialTheme.typography.bodyMedium, color = f.leise)
                        }
                        Haekchen(an)
                    }
                    // Der Schalter nur für Angekreuzte: Verwalter kann nur sein, wer dabei ist.
                    if (verwalter != null && an) {
                        val chef = gesperrt || m.konto in chefs
                        Row(
                            Modifier.fillMaxWidth()
                                .toggleable(value = chef, enabled = !gesperrt, role = Role.Switch) { chefs = if (it) chefs + m.konto else chefs - m.konto }
                                .padding(start = 82.dp, end = 16.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(stringResource(R.string.gruppe_verwalter), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = f.tinte)
                            Switch(checked = chef, onCheckedChange = null, enabled = !gesperrt)
                        }
                    }
                }
            }
        }
        if (fehler) Hinweis(Hinweisart.FEHLER, stringResource(R.string.gruppe_klappte_nicht))
        if (laeuft) {
            Laeuft(stringResource(R.string.einen_moment))
        } else {
            val geht = titel.isNotBlank() && wahl.isNotEmpty()
            Hauptknopf(stringResource(if (neu) R.string.gruppe_anlegen_knopf else R.string.speichern), aktiv = geht) {
                val dabei = menschen.map { it.konto }.filter { it in wahl || it == fest }
                speichern(titel.trim(), dabei, dabei.filter { it in chefs || it == fest })
            }
            Nebenknopf(stringResource(R.string.abbrechen), onClick = abbrechen)
        }
    }
}

/** Großes Kästchen zum Ankreuzen, gut zu treffen und zu sehen. */
@Composable
private fun Haekchen(an: Boolean) {
    val f = LocalFarben.current
    val form = RoundedCornerShape(Rundung.klein)
    Box(
        Modifier.size(34.dp).clip(form).background(if (an) f.blau else f.grund).border(2.dp, if (an) f.blau else f.leise, form),
        contentAlignment = Alignment.Center,
    ) {
        if (an) Zeichen(Symbolform.HAKEN, f.aufBlau, 24.dp)
    }
}

/**
 * Wer in der Gruppe ist (seit M8c). Verwalter (bis zum Paket „Gruppen verwalten“ nur, wer sie angelegt hat)
 * ändern Namen, Mitglieder und Verwalter, jeder kann sie verlassen.
 * Verlassen fragt einmal nach, der Chat bleibt danach zum Nachlesen.
 */
@Composable
fun GruppeInfoAnsicht(
    gruppe: Gruppenansicht,
    aendern: (() -> Unit)?,
    verlassen: (() -> Unit)?,
    laeuft: Boolean,
    fehler: Boolean,
    zurueck: () -> Unit,
) {
    val f = LocalFarben.current
    var fragen by remember { mutableStateOf(false) }
    Seite {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Bildchen(gruppe.name, groesse = 68.dp, gruppe = true)
            Titel(gruppe.name)
        }
        if (!gruppe.aktiv) Hinweis(Hinweisart.ACHTUNG, stringResource(R.string.gruppe_nicht_mehr_dabei))
        Text(pluralStringResource(R.plurals.gruppe_mitglieder, gruppe.mitglieder.size, gruppe.mitglieder.size), style = MaterialTheme.typography.titleMedium, color = f.tinte)
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(Rundung.gross)).background(f.karte).border(1.dp, f.linie, RoundedCornerShape(Rundung.gross))) {
            gruppe.mitglieder.forEach { m ->
                val anzeigename = if (m.ich) stringResource(R.string.du_selbst) else m.name.ifBlank { stringResource(R.string.ohne_namen) }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Bildchen(if (m.ich) m.name.ifBlank { anzeigename } else anzeigename, groesse = 48.dp)
                    Column(Modifier.weight(1f)) {
                        Text(anzeigename, style = MaterialTheme.typography.titleLarge, fontSize = 20.sp, color = f.tinte, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (m.ersteller) Text(stringResource(R.string.gruppe_ersteller), style = MaterialTheme.typography.bodyMedium, color = f.leise)
                    }
                    if (m.verwalter) Verwalterschild()
                }
            }
        }
        if (fehler) Hinweis(Hinweisart.FEHLER, stringResource(R.string.gruppe_klappte_nicht))
        if (laeuft) {
            Laeuft(stringResource(R.string.einen_moment))
        } else if (fragen && verlassen != null) {
            Hinweis(Hinweisart.ACHTUNG, stringResource(R.string.gruppe_verlassen_frage, gruppe.name))
            Hauptknopf(stringResource(R.string.gruppe_verlassen_ja)) { fragen = false; verlassen() }
            Nebenknopf(stringResource(R.string.doch_nicht)) { fragen = false }
        } else {
            if (aendern != null) Hauptknopf(stringResource(R.string.gruppe_aendern_knopf), onClick = aendern)
            if (aendern == null && gruppe.aktiv) Absatz(stringResource(R.string.gruppe_nur_ersteller))
            if (verlassen != null) Nebenknopf(stringResource(R.string.gruppe_verlassen), zeichen = Symbolform.VERLASSEN) { fragen = true }
            Nebenknopf(stringResource(R.string.zurueck), onClick = zurueck)
        }
    }
}

/** Kleines blaues Schild „Verwalter“ rechts in der Zeile eines Mitglieds. */
@Composable
private fun Verwalterschild() {
    val f = LocalFarben.current
    val form = RoundedCornerShape(Rundung.mittel)
    Text(
        stringResource(R.string.gruppe_verwalter),
        Modifier.border(1.5.dp, f.blau, form).padding(horizontal = 10.dp, vertical = 3.dp),
        style = MaterialTheme.typography.labelLarge,
        color = f.blau,
    )
}

/** Höchstens so viele Bytes hat ein Name im Kern (Inhalt.MAX_NAME). */
private const val NAME_MAX = 64
