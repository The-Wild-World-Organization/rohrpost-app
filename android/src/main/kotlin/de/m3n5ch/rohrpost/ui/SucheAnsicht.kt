package de.m3n5ch.rohrpost.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.remember
import de.m3n5ch.rohrpost.R
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Die Lupe in der Kopfzeile (Liste und Chat). */
@Composable
fun LupeKnopf(onClick: () -> Unit) {
    val f = LocalFarben.current
    val beschreibung = stringResource(R.string.suche_oeffnen)
    Box(
        Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = beschreibung },
        contentAlignment = Alignment.Center,
    ) { Zeichen(Symbolform.LUPE, f.leise, 28.dp) }
}

/** Ein kleiner runder Knopf mit Zeichen und Beschreibung, für Pfeile und Schließen in der Suchleiste. */
@Composable
private fun Suchknopf(form: Symbolform, beschreibung: String, drehung: Float = 0f, aktiv: Boolean = true, onClick: () -> Unit) {
    val f = LocalFarben.current
    Box(
        Modifier.size(44.dp).clip(CircleShape).then(if (aktiv) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .semantics { contentDescription = beschreibung },
        contentAlignment = Alignment.Center,
    ) { Zeichen(form, if (aktiv) f.tinte else f.linie, 26.dp, drehung) }
}

/** Das Suchfeld, holt sich beim Erscheinen die Tastatur. */
@Composable
private fun Suchfeld(wert: String, onWert: (String) -> Unit, hinweis: String, modifier: Modifier = Modifier) {
    val fokus = remember { FocusRequester() }
    LaunchedEffect(Unit) { fokus.requestFocus() }
    Feld(wert, onWert, hinweis, modifier.focusRequester(fokus), gross = false, woerter = false)
}

/** Oben in der Liste statt der Kopfzeile: Zurück und das Suchfeld. */
@Composable
fun Suchkopf(wert: String, onWert: (String) -> Unit, zu: () -> Unit) {
    val f = LocalFarben.current
    Column {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 14.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Suchknopf(Symbolform.ZURUECK, stringResource(R.string.suche_schliessen), onClick = zu)
            Suchfeld(wert, onWert, stringResource(R.string.suche_alle_hint), Modifier.weight(1f))
        }
        HorizontalDivider(color = f.linie)
    }
}

/**
 * Im Chat unter der Kopfzeile: Feld, „2 von 3“, Pfeile zum vorigen und nächsten Treffer, Schließen. [anzahl] und
 * [nummer] (ab 1) beschreiben die Treffer, die der Chat selbst gefunden hat.
 */
@Composable
fun Suchleiste(wert: String, onWert: (String) -> Unit, anzahl: Int, nummer: Int, vorige: () -> Unit, naechste: () -> Unit, zu: () -> Unit) {
    val f = LocalFarben.current
    Column {
        Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            Suchfeld(wert, onWert, stringResource(R.string.suche_chat_hint), Modifier.weight(1f))
            if (Suche.gueltig(wert)) {
                Text(
                    if (anzahl == 0) stringResource(R.string.suche_keine) else stringResource(R.string.suche_zaehler, nummer, anzahl),
                    color = f.leise, style = MaterialTheme.typography.bodyMedium, maxLines = 1, modifier = Modifier.padding(horizontal = 6.dp),
                )
            }
            Suchknopf(Symbolform.ZURUECK, stringResource(R.string.suche_vorige), drehung = 90f, aktiv = anzahl > 0, onClick = vorige)
            Suchknopf(Symbolform.ZURUECK, stringResource(R.string.suche_naechste), drehung = -90f, aktiv = anzahl > 0, onClick = naechste)
            Suchknopf(Symbolform.SCHLIESSEN, stringResource(R.string.suche_schliessen), onClick = zu)
        }
        HorizontalDivider(color = f.linie)
    }
}

/** Die Trefferliste über alle Chats. [treffer] `null`: wird noch gesucht. Ein Tipp öffnet den Chat an der Nachricht. */
@Composable
fun SuchTreffer(suche: String, treffer: List<Suchtreffer>?, oeffnen: (konto: String, schluessel: String) -> Unit, modifier: Modifier = Modifier) {
    val f = LocalFarben.current
    val zone = remember { ZoneId.systemDefault() }
    val datum = remember { DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT) }
    when {
        !Suche.gueltig(suche, Suche.MIN_ALLE) -> Text(
            stringResource(R.string.suche_zu_kurz), modifier.fillMaxWidth().padding(24.dp),
            style = MaterialTheme.typography.bodyLarge, color = f.leise, textAlign = TextAlign.Center,
        )
        treffer == null -> Box(modifier)
        treffer.isEmpty() -> Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Szene(R.drawable.bild_keine_treffer, 120.dp, Modifier.padding(top = 24.dp))
            Text(
                stringResource(R.string.suche_keine), Modifier.fillMaxWidth().padding(24.dp),
                style = MaterialTheme.typography.bodyLarge, color = f.leise, textAlign = TextAlign.Center,
            )
        }
        else -> LazyColumn(modifier.fillMaxWidth()) {
            item {
                Text(
                    pluralStringResource(R.plurals.suche_treffer, treffer.size, treffer.size),
                    Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 4.dp),
                    color = f.leise, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium,
                )
            }
            items(treffer, key = { it.konto + "/" + it.schluessel }) { t ->
                val name = t.name.ifBlank { stringResource(R.string.ohne_namen) }
                val a = remember(t, suche) { Suche.ausschnitt(t.text, suche) }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp).clip(RoundedCornerShape(Rundung.gross)).background(f.karte)
                        .clickable(role = Role.Button) { oeffnen(t.konto, t.schluessel) }.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Bildchen(name, groesse = 48.dp, gruppe = t.gruppe)
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = f.tinte, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(datum.format(Instant.ofEpochMilli(t.zeit).atZone(zone)), color = f.leise, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                        }
                        val text = if (a == null) AnnotatedString(t.text) else Suche.hervorheben(AnnotatedString(a.vor + a.treffer + a.nach), suche, f.bernstein, f.aufBernstein)
                        val mitDu = if (t.eigen) AnnotatedString(stringResource(R.string.suche_du, "")) + text else text
                        Text(mitDu, style = MaterialTheme.typography.bodyMedium, color = f.leise, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}
