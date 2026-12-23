package de.m3n5ch.rohrpost.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.m3n5ch.rohrpost.gestaltung.Symbolform

/** Suchfeld mit Fokus beim Öffnen, Escape schließt, Enter geht weiter ([weiter] mit Umschalt: `false` = zurück). */
@Composable
private fun Suchfeld(text: String, aendern: (String) -> Unit, platzhalter: String, modifier: Modifier, weiter: ((Boolean) -> Unit)?, zu: () -> Unit) {
    val f = LocalFarben.current
    val fokus = remember { FocusRequester() }
    LaunchedEffect(Unit) { fokus.requestFocus() }
    OutlinedTextField(
        text, aendern,
        modifier = modifier.focusRequester(fokus).onPreviewKeyEvent { e ->
            when {
                e.type != KeyEventType.KeyDown -> false
                e.key == Key.Escape -> { zu(); true }
                weiter != null && (e.key == Key.Enter || e.key == Key.NumPadEnter) -> { weiter(!e.isShiftPressed); true }
                else -> false
            }
        },
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge,
        placeholder = { Text(platzhalter, style = MaterialTheme.typography.bodyLarge, color = f.leise) },
        shape = RoundedCornerShape(Rundung.gross),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = f.blau, unfocusedBorderColor = f.linie, focusedContainerColor = f.karte, unfocusedContainerColor = f.karte,
            cursorColor = f.blau, focusedTextColor = f.tinte, unfocusedTextColor = f.tinte,
        ),
    )
}

/** Suchleiste im Chat: Feld, „2 von 3“, Pfeile (Enter = nächster, Umschalt+Enter = vorheriger) und Schließen. [nr] zählt ab 0. */
@Composable
internal fun Chatsuche(text: String, aendern: (String) -> Unit, anzahl: Int, nr: Int, springen: (Boolean) -> Unit, zu: () -> Unit) {
    val f = LocalFarben.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Suchfeld(text, aendern, "Im Chat suchen", Modifier.weight(1f), springen, zu)
        Text(
            when {
                !Suche.gueltig(text) -> ""
                anzahl == 0 -> "Keine Treffer"
                else -> "${nr + 1} von $anzahl"
            },
            style = MaterialTheme.typography.bodySmall, color = f.leise,
        )
        if (anzahl > 1) {
            Pfeil("▲", "Vorheriger Treffer (Umschalt+Enter)") { springen(false) }
            Pfeil("▼", "Nächster Treffer (Enter)") { springen(true) }
        }
        Symbolknopf(Symbolform.SCHLIESSEN, "Suche schließen (Esc)", f.leise) { zu() }
    }
}

/**
 * Suche über alle Chats, in der Gesprächsliste: Feld und darunter die Treffer mit Name und Ausschnitt, neueste zuerst.
 * Ein Klick öffnet das Gespräch an der Stelle.
 */
@Composable
internal fun Listensuche(text: String, aendern: (String) -> Unit, treffer: List<Suchtreffer>, oeffnen: (Suchtreffer) -> Unit, zu: () -> Unit, modifier: Modifier = Modifier) {
    val f = LocalFarben.current
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Suchfeld(text, aendern, "In allen Chats suchen", Modifier.weight(1f), null, zu)
            Symbolknopf(Symbolform.SCHLIESSEN, "Suche schließen (Esc)", f.leise) { zu() }
        }
        when {
            !Suche.gueltig(text, Suche.MIN_ALLE) -> Text("Mindestens ${Suche.MIN_ALLE} Buchstaben eingeben.", style = MaterialTheme.typography.bodyMedium, color = f.leise)
            treffer.isEmpty() -> Text("Nichts gefunden.", style = MaterialTheme.typography.bodyMedium, color = f.leise)
            else -> LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(4.dp)) {
                items(treffer, key = { it.konto + "/" + it.kennung }) { t ->
                    Karte(Modifier.fillMaxWidth(), aktion = { oeffnen(t) }) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                gespraechsname(t.konto, t.name, t.gruppe) + " · " + uhrzeit(t.zeit),
                                style = MaterialTheme.typography.labelMedium, color = f.leise, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                            val a = Suche.ausschnitt(t.text, text)
                            if (a != null) {
                                Text(
                                    buildAnnotatedString {
                                        if (t.eigen) append("Du: ")
                                        append(a.vor)
                                        withStyle(SpanStyle(background = f.bernstein, color = f.aufBernstein, fontWeight = FontWeight.Bold)) { append(a.treffer) }
                                        append(a.nach)
                                    },
                                    style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Pfeil(zeichen: String, beschreibung: String, aktion: () -> Unit) {
    Box(Modifier.size(34.dp).clip(RoundedCornerShape(Rundung.klein)).klickbar(beschreibung, aktion), contentAlignment = Alignment.Center) {
        Text(zeichen, color = LocalFarben.current.leise)
    }
}
