package de.m3n5ch.rohrpost.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.m3n5ch.rohrpost.desktop.anruf.Telefon
import de.m3n5ch.rohrpost.gestaltung.PcMasse
import de.m3n5ch.rohrpost.gestaltung.Symbolform
import de.m3n5ch.rohrpost.kern.Beobachter
import de.m3n5ch.rohrpost.kern.Briefdienst
import de.m3n5ch.rohrpost.kern.Inhalt
import de.m3n5ch.rohrpost.kern.Vertrauen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Was sich auf der Seite „Personen“ tun lässt. [anrufen] fehlt, wenn dieser PC nicht telefonieren kann. */
internal class Personentaten(
    val waehlen: (String?) -> Unit = {},
    val chat: (String) -> Unit = {},
    val anrufen: ((konto: String, video: Boolean) -> Unit)? = null,
    val umbenennen: (konto: String, name: String) -> Unit = { _, _ -> },
)

/** „Personen“ in der Leiste: lädt die Menschen aus dem Verlauf und hält sie aktuell. [chat] öffnet ein Gespräch. */
@Composable
internal fun Personenseite(b: Briefdienst, telefon: Telefon?, gewaehlt: String?, waehlen: (String?) -> Unit, chat: (String) -> Unit) {
    val bereich = rememberCoroutineScope()
    var stand by remember { mutableIntStateOf(0) }
    var personen by remember(b) { mutableStateOf<List<Person>?>(null) }
    var fehler by remember { mutableStateOf("") }
    DisposableEffect(b) {
        val beobachter = Beobachter { stand++ }
        b.beobachten(beobachter)
        onDispose { b.nichtMehrBeobachten(beobachter) }
    }
    LaunchedEffect(b, stand) {
        personen = withContext(Dispatchers.IO) {
            try {
                Personen.ausGespraechen(b.verlauf.gespraeche(), b.adresse.konto) { b.vertrauen(it) == Vertrauen.GEAENDERT }
            } catch (e: Exception) {
                logbuch.fehler("PERSONEN_LESEN", e)
                personen.orEmpty()
            }
        }
    }
    Personenansicht(
        personen ?: return, gewaehlt, fehler,
        Personentaten(
            waehlen = { fehler = ""; waehlen(it) }, chat = chat,
            anrufen = telefon?.let { t -> { konto, video -> t.anrufen(konto, video) } },
            umbenennen = { konto, name ->
                fehler = ""
                bereich.launch(Dispatchers.IO) {
                    try {
                        b.umbenennen(konto, name)
                        logbuch.schreiben("PERSON_UMBENANNT")
                    } catch (e: Exception) {
                        logbuch.fehler("PERSON_UMBENENNEN", e)
                        fehler = "Der Name ließ sich nicht speichern."
                    }
                }
            },
        ),
    )
}

/** Links die Liste nach dem ABC, rechts der gewählte Mensch, schmal nur eins davon (wie bei den Chats). */
@Composable
internal fun Personenansicht(personen: List<Person>, gewaehlt: String?, fehler: String, t: Personentaten) {
    val f = LocalFarben.current
    val person = personen.firstOrNull { it.konto == gewaehlt }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val schmal = maxWidth < (PcMasse.EINSPALTIG_UNTER - PcMasse.LEISTE).dp
        Row(Modifier.fillMaxSize()) {
            if (!schmal || person == null) {
                Personenliste(personen, gewaehlt, t.waehlen, (if (schmal) Modifier.fillMaxWidth() else Modifier.width(PcMasse.LISTE.dp)).fillMaxHeight())
                if (!schmal) Box(Modifier.width(1.dp).fillMaxHeight().background(f.linie))
            }
            if (person != null) {
                Personenblatt(person, zurueck = if (schmal) ({ t.waehlen(null) }) else null, fehler, t, Modifier.weight(1f))
            } else if (!schmal) {
                Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                    if (personen.isNotEmpty()) Text("Links einen Menschen wählen.", style = MaterialTheme.typography.bodyLarge, color = f.leise)
                }
            }
        }
    }
}

@Composable
private fun Personenliste(personen: List<Person>, gewaehlt: String?, waehlen: (String) -> Unit, modifier: Modifier) {
    val f = LocalFarben.current
    var suche by remember { mutableStateOf("") }
    // Ohne Suchfeld gilt auch keine Suche mehr (es kann verschwinden, wenn jemand wegfällt).
    val mitSuche = personen.size >= Personen.SUCHE_AB
    val sichtbar = if (mitSuche) Personen.filtern(personen, suche) else personen
    Column(modifier.padding(horizontal = 16.dp, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Personen", style = MaterialTheme.typography.headlineMedium)
        if (mitSuche) OutlinedTextField(suche, { suche = it }, Modifier.fillMaxWidth(), singleLine = true, shape = RoundedCornerShape(Rundung.gross), placeholder = { Text("Name suchen") })
        if (sichtbar.isEmpty()) {
            Text(if (personen.isEmpty()) "Noch niemand da. Mit dem Plus links oben fügst du jemanden hinzu." else "Niemand mit diesem Namen.", style = MaterialTheme.typography.bodyMedium, color = f.leise)
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(4.dp)) {
            // Jeder Buchstabe genau einmal, auch wenn das ABC einen Namen anders einsortiert als sein erstes Zeichen.
            for ((buchstabe, gruppe) in sichtbar.groupBy { Personen.buchstabe(it.name) }) {
                item(key = "abc-$buchstabe") {
                    Text(buchstabe, style = MaterialTheme.typography.labelMedium, color = f.leise, modifier = Modifier.padding(start = 6.dp, top = 6.dp).semantics { heading() })
                }
                items(gruppe, key = { it.konto }) { p ->
                    Karte(Modifier.fillMaxWidth(), gewaehlt = p.konto == gewaehlt, aktion = { waehlen(p.konto) }) {
                        Bildchen(p.name.ifBlank { "?" })
                        Column(Modifier.weight(1f)) {
                            Text(gespraechsname(p.konto, p.name, false), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                if (p.gruppen.isEmpty()) "Keine gemeinsame Gruppe" else p.gruppen.joinToString(" · ") { it.name },
                                style = MaterialTheme.typography.bodySmall, color = f.leise, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Die Seite eines Menschen: Bildchen und Name, Schreiben und Anrufen, gemeinsame Gruppen, „Name ändern“. */
@Composable
private fun Personenblatt(p: Person, zurueck: (() -> Unit)?, fehler: String, t: Personentaten, modifier: Modifier) {
    val f = LocalFarben.current
    val name = gespraechsname(p.konto, p.name, false)
    var umbenennen by remember(p.konto) { mutableStateOf(false) }
    Box(modifier.fillMaxHeight().verticalScroll(rememberScrollState()), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = PcMasse.INHALT_MAX.dp).fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (zurueck != null) Box(Modifier.fillMaxWidth()) { Symbolknopf(Symbolform.ZURUECK, "Zurück zu den Personen", aktion = zurueck) }
            Bildchen(p.name.ifBlank { "?" }, groesse = 88.dp)
            Text(name, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Hauptknopf("Schreiben", Symbolform.CHATS) { t.chat(p.konto) }
                if (t.anrufen != null && !p.schluesselGeaendert) {
                    Nebenknopf("Anrufen", Symbolform.HOERER) { t.anrufen.invoke(p.konto, false) }
                    Nebenknopf("Videoanruf", Symbolform.VIDEO) { t.anrufen.invoke(p.konto, true) }
                }
            }
            if (p.schluesselGeaendert) Hinweis("$name hat vielleicht ein neues Handy. Der Hinweis dazu steht im Chat, danach geht auch Anrufen wieder.", warnung = true)
            Personenabschnitt("Gemeinsame Gruppen") {
                if (p.gruppen.isEmpty()) Text("Ihr seid in keiner gemeinsamen Gruppe.", style = MaterialTheme.typography.bodyMedium, color = f.leise)
                for (g in p.gruppen) {
                    Karte(Modifier.fillMaxWidth(), aktion = { t.chat(g.kennung) }) {
                        Bildchen(g.name.ifBlank { "?" }, gruppe = true, groesse = 34.dp)
                        Text(g.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    }
                }
            }
            Personenabschnitt("Name an diesem PC") {
                Text(NAMENSHINWEIS, style = MaterialTheme.typography.bodyMedium, color = f.leise)
                if (fehler.isNotEmpty()) Hinweis(fehler, warnung = true)
                Nebenknopf("Name ändern") { umbenennen = true }
            }
        }
    }
    if (umbenennen) {
        NamensDialog(p.name, speichern = { neu ->
            umbenennen = false
            if (neu != p.name.trim()) t.umbenennen(p.konto, neu)
        }) { umbenennen = false }
    }
}

private const val NAMENSHINWEIS = "Der Name gilt nur an diesem PC. Dein Handy behält seinen, und die andere Person erfährt nichts davon."

@Composable
private fun Personenabschnitt(titel: String, inhalt: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(titel, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
        inhalt()
    }
}

/** „Name ändern“: höchstens so lang, wie der Kern annimmt, leer geht nicht. */
@Composable
internal fun NamensDialog(alt: String, speichern: (String) -> Unit, abbrechen: () -> Unit) {
    var name by remember { mutableStateOf(alt) }
    AlertDialog(
        onDismissRequest = abbrechen,
        title = { Text("Name ändern") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(name, { name = Personen.gekuerzt(it, Inhalt.MAX_NAME) }, Modifier.fillMaxWidth(), singleLine = true, shape = RoundedCornerShape(Rundung.mittel), label = { Text("Name") })
                Text(NAMENSHINWEIS, style = MaterialTheme.typography.bodyMedium)
            }
        },
        confirmButton = { TextButton(onClick = { speichern(name.trim()) }, enabled = name.isNotBlank()) { Text("Speichern") } },
        dismissButton = { TextButton(onClick = abbrechen) { Text("Abbrechen") } },
        shape = RoundedCornerShape(Rundung.blatt),
    )
}
