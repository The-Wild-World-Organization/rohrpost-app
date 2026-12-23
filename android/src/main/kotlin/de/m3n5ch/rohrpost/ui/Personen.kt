package de.m3n5ch.rohrpost.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.m3n5ch.rohrpost.R
import java.text.Collator
import java.text.Normalizer
import java.util.Locale

/*
 * Paket „Kontaktübersicht“ (Variante A, Wahl des Eigentümers vom 13.12.2026): Auf der Startseite zwei Reiter,
 * „Chats“ und „Personen“. Die Personen sind alle Menschen, die dieses Handy kennt, aus Einzelchats und aus Gruppen,
 * nach dem ABC, mit dem Namen aus „Umbenennen“. Nur in der App, ohne Server und ohne neues Format.
 */

/** Eine Gruppe, in der ein Mensch mit diesem Handy ist. */
class Gruppenbezug(val kennung: String, val name: String) {
    override fun toString(): String = "Gruppenbezug"
}

/**
 * Ein Mensch in der Übersicht „Personen“. [gruppen]: gemeinsame Gruppen, nach dem ABC. [schluesselGeaendert]: Sein
 * Schlüssel hat sich geändert, dann geht wie im Chat kein Anruf, bis der Hinweis im Chat erledigt ist.
 */
class Personenzeile(val konto: String, val name: String, val gruppen: List<Gruppenbezug>, val schluesselGeaendert: Boolean = false) {
    override fun toString(): String = "Personenzeile(${gruppen.size})"
}

/** Eine Gruppe, wie die Übersicht sie braucht: Kennung, Name, Konten der Mitglieder. */
class Gruppenmitglieder(val kennung: String, val name: String, val konten: Collection<String>) {
    override fun toString(): String = "Gruppenmitglieder(${konten.size})"
}

private val abc: Collator = Collator.getInstance(Locale.GERMAN).apply { strength = Collator.SECONDARY }

/**
 * Die Personen aus den [menschen] (Konto und Name, ohne Gruppen) mit ihren gemeinsamen [gruppen] (nur solche, in
 * denen dieses Handy noch ist). Das eigene Konto [ich] fehlt. Nach dem ABC, Namen ohne Buchstaben vorn (unter „#“)
 * und ohne Namen ganz hinten.
 */
fun personenliste(
    menschen: List<Pair<String, String>>,
    gruppen: List<Gruppenmitglieder>,
    ich: String,
    schluesselGeaendert: (String) -> Boolean = { false },
): List<Personenzeile> {
    val gruppenSortiert = gruppen.sortedWith(compareBy(abc) { it.name })
    return menschen.asSequence()
        .filter { (konto, _) -> konto != ich }
        .distinctBy { it.first }
        .map { (konto, name) ->
            Personenzeile(konto, name, gruppenSortiert.filter { konto in it.konten }.map { Gruppenbezug(it.kennung, it.name) }, schluesselGeaendert(konto))
        }
        .sortedWith(compareBy<Personenzeile> { anfangsbuchstabe(it.name) == "#" }.thenBy { it.name.isBlank() }.thenBy(abc) { it.name.trim() })
        .toList()
}

/** Der Buchstabe, unter dem ein Name in der Liste steht: „Ä“ unter „A“, Ziffern und Zeichen unter „#“. */
fun anfangsbuchstabe(name: String): String {
    val erstes = name.trim().firstOrNull() ?: return "#"
    if (!erstes.isLetter()) return "#"
    val ohneZeichen = Normalizer.normalize(erstes.toString(), Normalizer.Form.NFD).first()
    return ohneZeichen.uppercase(Locale.GERMAN)
}

/** Wer zur [suche] passt: Teil des Namens, ohne Rücksicht auf Groß- und Kleinschreibung. Leere Suche zeigt alle. */
fun personenFiltern(personen: List<Personenzeile>, suche: String): List<Personenzeile> {
    val s = suche.trim()
    if (s.isEmpty()) return personen
    return personen.filter { it.name.contains(s, ignoreCase = true) }
}

/** Ab so vielen Personen erscheint das Suchfeld, darunter reicht ein Blick. */
const val SUCHE_AB = 8

/** Die Liste im Reiter „Personen“: Buchstaben als Zwischenzeilen, darunter klein die gemeinsamen Gruppen. */
@Composable
fun PersonenListe(personen: List<Personenzeile>, oeffnen: (String) -> Unit, modifier: Modifier = Modifier, unten: Dp = 0.dp) {
    val f = LocalFarben.current
    var suche by remember { mutableStateOf("") }
    val mitSuche = personen.size >= SUCHE_AB
    // Ohne Suchfeld gilt auch keine Suche mehr (es kann verschwinden, wenn jemand wegfällt).
    val sichtbar = if (mitSuche) personenFiltern(personen, suche) else personen
    Column(modifier) {
        if (mitSuche) {
            Feld(suche, { suche = it }, stringResource(R.string.personen_suchen), Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), gross = false)
        }
        if (personen.isEmpty() || sichtbar.isEmpty()) {
            Szene(if (personen.isEmpty()) R.drawable.bild_keine_personen else R.drawable.bild_keine_treffer, 120.dp, Modifier.padding(top = 24.dp))
            Text(
                stringResource(if (personen.isEmpty()) R.string.personen_leer else R.string.personen_keiner),
                Modifier.fillMaxWidth().padding(24.dp),
                style = MaterialTheme.typography.bodyLarge,
                color = f.leise,
                textAlign = TextAlign.Center,
            )
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(bottom = unten)) {
            // Jeder Buchstabe genau einmal, auch wenn das ABC einen Namen anders einsortiert als sein erstes Zeichen.
            for ((buchstabe, gruppe) in sichtbar.groupBy { anfangsbuchstabe(it.name) }) {
                item(key = "abc-$buchstabe") {
                    Text(
                        buchstabe,
                        Modifier.fillMaxWidth().background(f.linie).padding(horizontal = 18.dp, vertical = 3.dp).semantics { heading() },
                        fontWeight = FontWeight.Bold,
                        color = f.leise,
                        fontSize = 15.sp,
                    )
                }
                for (p in gruppe) item(key = p.konto) {
                    val name = p.name.ifBlank { stringResource(R.string.ohne_namen) }
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 5.dp).clip(RoundedCornerShape(Rundung.gross)).background(f.karte)
                            .clickable(role = Role.Button) { oeffnen(p.konto) }.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Bildchen(name, groesse = 56.dp)
                        Column(Modifier.weight(1f)) {
                            Text(name, style = MaterialTheme.typography.titleLarge, fontSize = 21.sp, color = f.tinte, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                if (p.gruppen.isEmpty()) stringResource(R.string.person_nur_einzelchat) else p.gruppen.joinToString(" · ") { it.name },
                                style = MaterialTheme.typography.bodyMedium,
                                color = f.leise,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Die Seite eines Menschen: groß Bildchen und Name, darunter Schreiben, Anrufen, Video, die gemeinsamen Gruppen und
 * „Name ändern“ (nur auf diesem Handy, wie im Chat). [anrufen] und [videoAnrufen] fehlen, wenn kein Anruf geht.
 */
@Composable
fun PersonAnsicht(
    person: Personenzeile,
    zurueck: () -> Unit,
    schreiben: () -> Unit,
    anrufen: (() -> Unit)?,
    videoAnrufen: (() -> Unit)?,
    umbenennen: (String) -> Unit,
    gruppeOeffnen: (String) -> Unit,
    namensblattOffen: Boolean = false,
) {
    val f = LocalFarben.current
    var namensblatt by remember { mutableStateOf(namensblattOffen) }
    BackHandler { if (namensblatt) namensblatt = false else zurueck() }
    val name = person.name.ifBlank { stringResource(R.string.ohne_namen) }
    Column(Modifier.fillMaxSize().background(f.grund)) {
        Kopfzeile(name, zurueck = zurueck)
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Bildchen(name, groesse = 104.dp)
            Spacer(Modifier.height(10.dp))
            Text(name, style = MaterialTheme.typography.headlineMedium, color = f.tinte, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(18.dp))
            Hauptknopf(stringResource(R.string.person_schreiben), Modifier.fillMaxWidth(), onClick = schreiben)
            if (anrufen != null || videoAnrufen != null) {
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    anrufen?.let { Nebenknopf(stringResource(R.string.anrufen), Modifier.weight(1f), zeichen = Symbolform.HOERER, onClick = it) }
                    videoAnrufen?.let { Nebenknopf(stringResource(R.string.videoanruf), Modifier.weight(1f), zeichen = Symbolform.VIDEO, onClick = it) }
                }
            }
            Spacer(Modifier.height(22.dp))
            Kaestchen(stringResource(R.string.person_gruppen)) {
                if (person.gruppen.isEmpty()) {
                    Text(stringResource(R.string.person_keine_gruppe), style = MaterialTheme.typography.bodyLarge, color = f.leise)
                } else {
                    for (g in person.gruppen) {
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(Rundung.klein)).clickable(role = Role.Button) { gruppeOeffnen(g.kennung) }.padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Bildchen(g.name, groesse = 36.dp, gruppe = true)
                            Text(g.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = f.tinte, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Kaestchen(stringResource(R.string.person_name_hier)) {
                Text(stringResource(R.string.name_aendern_hinweis), style = MaterialTheme.typography.bodyMedium, color = f.leise)
                Spacer(Modifier.height(8.dp))
                Nebenknopf(stringResource(R.string.name_aendern_titel), Modifier.fillMaxWidth()) { namensblatt = true }
            }
        }
    }
    if (namensblatt) {
        Aenderungsblatt(
            person.name,
            titel = stringResource(R.string.name_aendern_titel),
            hinweis = stringResource(R.string.name_aendern_hinweis),
            einzeilig = true,
            speichern = { neu ->
                namensblatt = false
                if (neu.isNotBlank() && neu.trim() != person.name.trim()) umbenennen(neu.trim())
            },
            schliessen = { namensblatt = false },
        )
    }
}

@Composable
private fun Kaestchen(titel: String, inhalt: @Composable () -> Unit) {
    val f = LocalFarben.current
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(Rundung.mittel)).background(f.karte).padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text(titel, style = MaterialTheme.typography.titleSmall, color = f.leise, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        inhalt()
    }
}
