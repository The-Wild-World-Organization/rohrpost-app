package de.m3n5ch.rohrpost.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.m3n5ch.rohrpost.R
import de.m3n5ch.rohrpost.gestaltung.Projektfarben
import de.m3n5ch.rohrpost.kern.Feedeintrag
import java.time.Instant

/** Höhe des Textes einer Kachel im Ruhezustand, alle Kacheln sind gleich hoch (Wahl des Eigentümers vom 14.12.2026). */
private val KACHELTEXT = 112.dp


/** Farbe je Projekt, Regel in [Projektfarben] (gemeinsam mit der PC-App). */
internal fun projektFarben(projekte: Collection<String>): Map<String, Color> =
    Projektfarben.verteilen(projekte).mapValues { Color(it.value) }

/**
 * Paket „Neuigkeiten“ (Variante A, Farbkopf-Kacheln, Wahl des Eigentümers vom 14.12.2026): Inhalt des Reiters
 * „Neuigkeiten“. Oben das Dropdown zum Filtern (Suche, Mehrfachwahl), darunter gleich hohe Kacheln, bei zu viel Text mit
 * „Mehr“ zum Aufklappen. [projekte] sind alle Projekte des Servers, [ausgeblendet] die, die der Nutzer in „Über
 * Rohrpost“ abgewählt hat.
 */
@Composable
fun NeuigkeitenListe(
    eintraege: List<Feedeintrag>,
    projekte: List<String>,
    ausgeblendet: Set<String>,
    laedt: Boolean,
    fehler: Boolean,
    nochmal: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val f = LocalFarben.current
    // Die Wahl überlebt das Drehen, ein Projekt je Zeile.
    var wahl by rememberSaveable { mutableStateOf("") }
    val sichtbar = projekte.filter { it !in ausgeblendet }
    // Ein inzwischen ausgeblendetes Projekt zählt nicht mehr zur Wahl.
    val gewaehlt = wahl.lines().filter { it in sichtbar }.toSet()
    val farben = remember(projekte, eintraege) { projektFarben(projekte + eintraege.map { it.projekt }) }
    val gezeigt = eintraege.filter { it.projekt !in ausgeblendet && (gewaehlt.isEmpty() || it.projekt in gewaehlt) }
    LazyColumn(modifier, contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 16.dp)) {
        item(key = "filter") {
            Projektwahl(sichtbar, gewaehlt) { neu -> wahl = neu.sorted().joinToString("\n") }
        }
        if (fehler && eintraege.isEmpty()) {
            item(key = "fehler") {
                Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Szene(R.drawable.bild_kein_internet, 96.dp)
                    Hinweis(Hinweisart.FEHLER, stringResource(R.string.neuigkeiten_fehler))
                    Nebenknopf(stringResource(R.string.neuigkeiten_nochmal), onClick = nochmal)
                }
            }
        } else if (laedt && eintraege.isEmpty()) {
            item(key = "laedt") { Laeuft(stringResource(R.string.einen_moment)) }
        } else if (gezeigt.isEmpty()) {
            item(key = "leer") {
                Szene(R.drawable.bild_keine_neuigkeiten, 120.dp, Modifier.padding(top = 24.dp))
                Text(
                    stringResource(R.string.neuigkeiten_leer),
                    Modifier.fillMaxWidth().padding(24.dp),
                    style = MaterialTheme.typography.bodyLarge,
                    color = f.leise,
                )
            }
        }
        items(gezeigt, key = { it.nummer }) { Kachel(it, farben[it.projekt] ?: Festfarben.kopfFarben[0]) }
    }
}

/** Das Dropdown: Knopf „Alle Projekte“, darunter aufgeklappt Suchfeld und scrollbare Liste mit Häkchen. */
@Composable
private fun Projektwahl(projekte: List<String>, gewaehlt: Set<String>, aendern: (Set<String>) -> Unit) {
    val f = LocalFarben.current
    var offen by rememberSaveable { mutableStateOf(false) }
    var suche by rememberSaveable { mutableStateOf("") }
    val form = RoundedCornerShape(Rundung.mittel)
    val titel = when (gewaehlt.size) {
        0 -> stringResource(R.string.neuigkeiten_alle)
        1 -> gewaehlt.first()
        else -> stringResource(R.string.neuigkeiten_n, gewaehlt.size)
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(form).background(f.karte).border(1.5.dp, f.blau, form)
                .clickable(role = Role.DropdownList) { offen = !offen }.padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                titel, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                color = f.tinte, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Zeichen(Symbolform.ZURUECK, f.blau, 22.dp, drehung = if (offen) 90f else 270f)
        }
        if (offen) {
            Column(Modifier.fillMaxWidth().padding(top = 6.dp).clip(form).background(f.karte).border(1.dp, f.linie, form)) {
                OutlinedTextField(
                    value = suche,
                    onValueChange = { suche = it },
                    placeholder = { Text(stringResource(R.string.neuigkeiten_suchen), color = f.leise) },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = f.tinte),
                    shape = RoundedCornerShape(Rundung.klein),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = f.blau, unfocusedBorderColor = f.linie,
                        unfocusedContainerColor = f.grund, focusedContainerColor = f.grund, cursorColor = f.blau,
                    ),
                    modifier = Modifier.fillMaxWidth().padding(8.dp),
                )
                Column(Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState())) {
                    Wahlzeile(stringResource(R.string.neuigkeiten_alle), gewaehlt.isEmpty()) { aendern(emptySet()) }
                    for (p in projekte.filter { it.contains(suche.trim(), ignoreCase = true) }) {
                        val an = p in gewaehlt
                        Wahlzeile(p, an) { aendern(if (an) gewaehlt - p else gewaehlt + p) }
                    }
                }
                if (projekte.size > 7) {
                    Text(
                        stringResource(R.string.neuigkeiten_viele, projekte.size),
                        Modifier.fillMaxWidth().padding(10.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = f.leise,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                }
            }
        }
    }
}

@Composable
private fun Wahlzeile(text: String, an: Boolean, schalten: () -> Unit) {
    val f = LocalFarben.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(value = an, role = Role.Checkbox, onValueChange = { schalten() })
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge,
            fontWeight = if (an) FontWeight.Bold else FontWeight.Normal, color = if (an) f.blau else f.tinte,
        )
        Checkbox(checked = an, onCheckedChange = null)
    }
}

/** Eine Kachel: Kopf in der Farbe des Projekts mit Name, Fassung und Zeit, darunter bis zu der festen Höhe die Punkte. */
@Composable
private fun Kachel(e: Feedeintrag, kopfFarbe: Color) {
    val f = LocalFarben.current
    val form = RoundedCornerShape(Rundung.mittel)
    var auf by rememberSaveable(e.nummer) { mutableStateOf(false) }
    var vollPx by remember(e.nummer) { mutableIntStateOf(0) }
    val kollabiertPx = with(LocalDensity.current) { KACHELTEXT.roundToPx() }
    val ueberlauf = vollPx > kollabiertPx
    val millis = try { Instant.parse(e.zeit).toEpochMilli() } catch (_: java.time.format.DateTimeParseException) { 0L }
    val zeit = if (millis > 0) anfrageZeit(millis) else ""
    val punkte = buildList {
        e.neu.forEach { add(Triple(Festfarben.punktNeu, R.string.neuigkeiten_neu, it)) }
        e.behoben.forEach { add(Triple(f.koralle, R.string.neuigkeiten_repariert, it)) }
        e.besser.forEach { add(Triple(f.bernstein, R.string.neuigkeiten_anders, it)) }
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 7.dp).clip(form).background(f.karte).border(1.dp, f.linie, form)) {
        Row(
            Modifier.fillMaxWidth().background(kopfFarbe).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "${e.projekt} ${e.version}", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(zeit, Modifier.padding(start = 8.dp), fontSize = 13.sp, color = Color.White, maxLines = 1)
        }
        Box(Modifier.fillMaxWidth().then(if (auf) Modifier else Modifier.height(KACHELTEXT)).clipToBounds()) {
            Column(
                Modifier.fillMaxWidth().wrapContentHeight(Alignment.Top, unbounded = true).onSizeChanged { vollPx = it.height }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (e.titel.isNotBlank()) {
                    Text(e.titel, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold, color = f.tinte)
                }
                for ((farbe, art, text) in punkte) {
                    val artText = stringResource(art)
                    Row(verticalAlignment = Alignment.Top) {
                        Box(
                            Modifier.padding(top = 7.dp, end = 10.dp).size(10.dp).clip(CircleShape).background(farbe)
                                .semantics { contentDescription = artText },
                        )
                        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = f.tinte)
                    }
                }
            }
            if (!auf && ueberlauf) {
                Box(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(28.dp)
                        .background(Brush.verticalGradient(listOf(Color.Transparent, f.karte))),
                )
            }
        }
        // Die Zeile bleibt immer stehen, damit kurze und lange Kacheln gleich hoch sind.
        Box(Modifier.fillMaxWidth().height(36.dp), contentAlignment = Alignment.Center) {
            if (ueberlauf || auf) {
                Row(
                    Modifier.clickable(role = Role.Button) { auf = !auf }.padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        stringResource(if (auf) R.string.neuigkeiten_weniger else R.string.neuigkeiten_mehr),
                        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = f.blau,
                    )
                    Zeichen(Symbolform.ZURUECK, f.blau, 18.dp, drehung = if (auf) 90f else 270f)
                }
            } else Spacer(Modifier.height(1.dp))
        }
    }
}
