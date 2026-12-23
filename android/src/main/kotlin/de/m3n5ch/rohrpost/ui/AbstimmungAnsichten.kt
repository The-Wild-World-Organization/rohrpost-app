package de.m3n5ch.rohrpost.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.m3n5ch.rohrpost.R
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Was der Chat mit Abstimmungen tun kann (Paket „Abstimmungen“, Wunsch des Eigentümers vom 12.12.2026, Variante A):
 * [senden] stellt eine Frage (Frage, Antworten, mehrere erlaubt), [abstimmen] gibt die eigene Stimme zur Abstimmung
 * hinter einer Blase ab (leer nimmt sie zurück), [beenden] beendet eine eigene.
 */
class Abstimmungswege(
    val senden: (frage: String, antworten: List<String>, mehrere: Boolean) -> Unit = { _, _, _ -> },
    val abstimmen: (schluessel: String, nummer: Int) -> Unit = { _, _ -> },
    val beenden: (schluessel: String) -> Unit = {},
    /** Seit dem Paket „Abstimmung bearbeiten“: neue Fassung der eigenen Abstimmung, alle stimmen neu ab. */
    val bearbeiten: (schluessel: String, frage: String, antworten: List<String>, mehrere: Boolean) -> Unit = { _, _, _, _ -> },
)

/** Höchstens so viele Zeichen in Frage und Antwort, damit sie in UTF-8 unter den Grenzen des Kerns bleiben. */
private const val FRAGE_ZEICHEN = 250
private const val ANTWORT_ZEICHEN = 60
private const val ANTWORTEN_MAX = 10

/**
 * Eine Abstimmung in der Blase, wie bei Signal (Variante A): Frage, darunter jede Antwort mit Kreis (eine Antwort)
 * oder Kästchen (mehrere), den Bildchen derer, die sie gewählt haben, der Zahl und einem Balken. Ein Tipp auf eine
 * Antwort stimmt ab, noch ein Tipp nimmt die Stimme zurück. Unten, wie viele abgestimmt haben, ein Tipp darauf zeigt
 * in Worten, wer was gewählt hat (und für den, der sie gestellt hat, „Abstimmung beenden“).
 */
@Composable
fun AbstimmungInhalt(b: Blase, wege: Abstimmungswege, farbe: Color, details: () -> Unit) {
    val f = LocalFarben.current
    val a = b.abstimmung ?: return
    val leise = if (b.eigen) f.aufBernsteinHell.copy(alpha = 0.75f) else f.leise
    val ich = stringResource(R.string.reaktion_du)
    val ohne = stringResource(R.string.ohne_namen)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(b.text.orEmpty(), color = farbe, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp, lineHeight = 26.sp)
        Text(
            stringResource(
                when {
                    a.beendet -> R.string.abstimmung_beendet
                    a.mehrere -> R.string.abstimmung_mehrere_kurz
                    else -> R.string.abstimmung_eine
                },
            ),
            color = leise,
            style = MaterialTheme.typography.bodyMedium,
        )
        // Seit dem Paket „Abstimmung bearbeiten“ (Variante B): Hinweis mit Datum und Uhrzeit, solange offen mit Bitte.
        a.bearbeitetAm?.let { am ->
            // Jedes Mal mit der aktuellen Zeitzone (Reise, Sommerzeit).
            val zeit = remember(am) { SimpleDateFormat("d.M. 'um' H:mm", Locale.GERMANY).format(Date(am)) }
            Text(
                stringResource(if (a.beendet) R.string.abstimmung_bearbeitet_am else R.string.abstimmung_bearbeitet_neu, zeit),
                color = if (b.eigen) f.aufBernsteinHell else f.tinte,
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(f.bernsteinHell.copy(alpha = if (b.eigen) 0.6f else 0.35f))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
        Spacer(Modifier.height(4.dp))
        a.antworten.forEachIndexed { i, antwort ->
            val namen = antwort.waehler.map { if (it.eigen) ich else it.name.ifBlank { ohne } }
            val stimmen = pluralStringResource(R.plurals.abstimmung_stimmen, antwort.waehler.size, antwort.waehler.size)
            val beschreibung = stringResource(
                R.string.abstimmung_antwort_beschreibung,
                antwort.text,
                if (namen.isEmpty()) stimmen else "$stimmen: ${namen.joinToString(", ")}",
            )
            val waehlen = { wege.abstimmen(b.schluessel, i) }
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(Rundung.klein))
                    .then(
                        when {
                            !a.darfAbstimmen -> Modifier
                            a.mehrere -> Modifier.toggleable(value = antwort.gewaehlt, role = Role.Checkbox, onValueChange = { waehlen() })
                            else -> Modifier.selectable(selected = antwort.gewaehlt, role = Role.RadioButton, onClick = waehlen)
                        },
                    )
                    .semantics(mergeDescendants = true) { contentDescription = beschreibung }
                    .padding(vertical = 6.dp, horizontal = 2.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Wahlzeichen(antwort.gewaehlt, a.mehrere, aktiv = a.darfAbstimmen)
                    Text(antwort.text, Modifier.weight(1f), color = farbe, style = MaterialTheme.typography.bodyLarge, lineHeight = 24.sp)
                    // Bis zu drei Bildchen derer, die gewählt haben, leicht übereinander wie in gängigen Messengern.
                    Row(Modifier.clearAndSetSemantics { }) {
                        namen.take(3).forEachIndexed { j, n ->
                            Box(Modifier.offset(x = (-6 * j).dp).border(2.dp, if (b.eigen) f.bernsteinHell else f.karte, CircleShape)) {
                                Bildchen(n, groesse = 24.dp)
                            }
                        }
                    }
                    Text(antwort.waehler.size.toString(), color = farbe, fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.bodyLarge)
                }
                // Anteil an allen, die abgestimmt haben (bei mehreren Antworten zusammen auch über 100 %).
                Balken(antwort.waehler.size.toFloat() / maxOf(a.abgestimmt, 1), Modifier.padding(start = 34.dp, top = 6.dp))
            }
        }
        HorizontalDivider(color = if (b.eigen) f.aufBernsteinHell.copy(alpha = 0.2f) else f.linie, modifier = Modifier.padding(top = 4.dp))
        val stand = stringResource(R.string.abstimmung_stand, a.abgestimmt, a.teilnehmer)
        Text(
            if (a.beendet) "${stringResource(R.string.abstimmung_beendet)} · $stand" else "$stand · ${stringResource(R.string.abstimmung_wer)}",
            color = if (b.eigen) f.aufBernsteinHell else f.blau,
            fontWeight = FontWeight.Bold,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 44.dp)
                .clip(RoundedCornerShape(Rundung.klein))
                .clickable(role = Role.Button, onClickLabel = stringResource(R.string.abstimmung_wer), onClick = details)
                .padding(vertical = 10.dp),
        )
    }
}

/** Kreis (eine Antwort) oder Kästchen (mehrere), gewählt im Verlauf der Hausfarben mit weißem Haken. */
@Composable
private fun Wahlzeichen(gewaehlt: Boolean, mehrere: Boolean, aktiv: Boolean) {
    val f = LocalFarben.current
    val form = if (mehrere) RoundedCornerShape(6.dp) else CircleShape
    Box(
        Modifier
            .size(24.dp)
            .clip(form)
            .then(
                if (gewaehlt) {
                    Modifier.background(Brush.linearGradient(listOf(f.verlaufVon, f.verlaufBis)))
                } else {
                    Modifier.border(2.5.dp, if (aktiv) f.leise else f.linie, form)
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (gewaehlt) Zeichen(Symbolform.HAKEN, Color.White, 16.dp)
    }
}

/** Balken für den Anteil der Stimmen, der Hintergrund in der Farbe der Linien. */
@Composable
private fun Balken(anteil: Float, modifier: Modifier = Modifier) {
    val f = LocalFarben.current
    Box(modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(f.linie)) {
        if (anteil > 0f) {
            Box(
                Modifier.fillMaxWidth(anteil.coerceIn(0f, 1f)).height(8.dp).clip(RoundedCornerShape(4.dp))
                    .background(Brush.horizontalGradient(listOf(f.verlaufVon, f.verlaufBis))),
            )
        }
    }
}

/**
 * Blatt „Wer hat was gewählt?“ (Paket „Abstimmungen“): je Antwort die Namen in Worten. Wer die Abstimmung gestellt
 * hat, findet hier „Abstimmung bearbeiten“ (seit dem gleichnamigen Paket) und „Abstimmung beenden“, mit einer
 * Nachfrage, denn das lässt sich nicht zurücknehmen.
 */
@Composable
fun Abstimmungsblatt(b: Blase, beenden: () -> Unit, schliessen: () -> Unit, bearbeiten: () -> Unit = {}) {
    val f = LocalFarben.current
    val a = b.abstimmung ?: return
    val ich = stringResource(R.string.reaktion_du)
    val ohne = stringResource(R.string.ohne_namen)
    var nachfragen by remember(b.schluessel) { mutableStateOf(false) }
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)).clickable(onClick = schliessen),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = Rundung.blatt, topEnd = Rundung.blatt)).background(f.karte)
                .pointerInput(Unit) { detectTapGestures { } }
                .verticalScroll(rememberScrollState())
                .padding(start = 18.dp, end = 18.dp, top = 22.dp, bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(b.text.orEmpty(), color = f.tinte, fontWeight = FontWeight.Bold, fontSize = 20.sp)
            for (antwort in a.antworten) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(antwort.text, Modifier.weight(1f), color = f.tinte, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
                        Text(pluralStringResource(R.plurals.abstimmung_stimmen, antwort.waehler.size, antwort.waehler.size), color = f.leise, style = MaterialTheme.typography.bodyMedium)
                    }
                    Text(
                        if (antwort.waehler.isEmpty()) stringResource(R.string.abstimmung_niemand) else antwort.waehler.joinToString(", ") { if (it.eigen) ich else it.name.ifBlank { ohne } },
                        color = f.leise,
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            }
            if (a.darfBearbeiten && !nachfragen) {
                Nebenknopf(stringResource(R.string.abstimmung_bearbeiten), onClick = bearbeiten)
            }
            if (a.darfBeenden) {
                if (nachfragen) {
                    Text(stringResource(R.string.abstimmung_beenden_frage), color = f.tinte, style = MaterialTheme.typography.bodyLarge)
                    Hauptknopf(stringResource(R.string.abstimmung_beenden_ja), onClick = beenden)
                } else {
                    Nebenknopf(stringResource(R.string.abstimmung_beenden), zeichen = Symbolform.STOPP) { nachfragen = true }
                }
            }
            Nebenknopf(stringResource(if (nachfragen) R.string.abbrechen else R.string.schliessen), onClick = schliessen)
        }
    }
}

/**
 * Neue Abstimmung (Paket „Abstimmungen“): eine eigene Seite über dem Chat mit Frage, Antworten und einem Schalter.
 * Es beginnt mit zwei leeren Antworten, sobald die letzte etwas enthält, kommt eine weitere dazu (bis 10). Leere
 * Antworten fallen beim Senden weg. Eingaben bleiben nur im Arbeitsspeicher. Mit [vorher] (seit dem Paket
 * „Abstimmung bearbeiten“) ist alles ausgefüllt, oben steht „Abstimmung bearbeiten“, unten der Hinweis, dass alle
 * Stimmen verfallen.
 */
@Composable
fun NeueAbstimmungAnsicht(senden: (frage: String, antworten: List<String>, mehrere: Boolean) -> Unit, zurueck: () -> Unit, vorher: Blase? = null) {
    val f = LocalFarben.current
    BackHandler(onBack = zurueck)
    val alt = vorher?.abstimmung
    var frage by remember { mutableStateOf(vorher?.text.orEmpty()) }
    val antworten = remember {
        val liste = alt?.antworten?.map { it.text }.orEmpty().ifEmpty { listOf("", "") }
        (if (liste.size < ANTWORTEN_MAX) liste + "" else liste).toMutableStateList()
    }
    var mehrere by remember { mutableStateOf(alt?.mehrere ?: false) }
    // Beim Bearbeiten erst senden, wenn sich etwas geändert hat.
    val unveraendert = alt != null && frage.trim() == vorher.text.orEmpty().trim() && mehrere == alt.mehrere &&
        antworten.map { it.trim() }.filter { it.isNotEmpty() } == alt.antworten.map { it.text }
    val gefuellt = antworten.map { it.trim() }.filter { it.isNotEmpty() }
    val bereit = frage.isNotBlank() && gefuellt.size >= 2 && !unveraendert
    // Nimmt jede Berührung, sonst ginge ein Tipp auf eine leere Stelle der Kopfzeile an den Chat darunter („Anrufen“).
    Column(Modifier.fillMaxSize().background(f.grund).pointerInput(Unit) { detectTapGestures { } }) {
        Kopfzeile(stringResource(if (alt != null) R.string.abstimmung_bearbeiten else R.string.abstimmung_neu_titel), zurueck = zurueck)
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).imePadding().padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(stringResource(R.string.abstimmung_frage), color = f.tinte, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyLarge)
            Eingabe(frage, { frage = it.take(FRAGE_ZEICHEN) }, stringResource(R.string.abstimmung_frage_beispiel), einzeilig = false)
            Text(stringResource(R.string.abstimmung_antworten), color = f.tinte, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 8.dp))
            antworten.forEachIndexed { i, text ->
                val platzhalter = if (i >= 2 && i == antworten.lastIndex) stringResource(R.string.abstimmung_weitere) else stringResource(R.string.abstimmung_antwort_nr, i + 1)
                Eingabe(text, { neu ->
                    antworten[i] = neu.take(ANTWORT_ZEICHEN)
                    // Ist die letzte nicht mehr leer, kommt eine leere dazu, bis zehn.
                    if (antworten.last().isNotBlank() && antworten.size < ANTWORTEN_MAX) antworten.add("")
                }, platzhalter)
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp).heightIn(min = 56.dp)
                    .toggleable(value = mehrere, role = Role.Switch, onValueChange = { mehrere = it }),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.abstimmung_mehrere), Modifier.weight(1f), color = f.tinte, style = MaterialTheme.typography.bodyLarge)
                Switch(checked = mehrere, onCheckedChange = null)
            }
            if (alt != null) {
                Text(
                    stringResource(R.string.abstimmung_bearbeiten_hinweis),
                    color = f.tinte,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(Rundung.klein)).background(f.bernsteinHell.copy(alpha = 0.35f)).padding(12.dp),
                )
            } else {
                Text(stringResource(R.string.abstimmung_neu_hinweis), color = f.leise, style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(Modifier.height(8.dp))
            Hauptknopf(stringResource(if (alt != null) R.string.abstimmung_bearbeiten_senden else R.string.abstimmung_senden), aktiv = bereit, zeichen = Symbolform.SENDEN) {
                senden(frage.trim(), gefuellt, mehrere)
            }
        }
    }
}

@Composable
private fun Eingabe(wert: String, onWert: (String) -> Unit, platzhalter: String, einzeilig: Boolean = true) {
    val f = LocalFarben.current
    OutlinedTextField(
        value = wert,
        onValueChange = onWert,
        placeholder = { Text(platzhalter, color = f.leise) },
        singleLine = einzeilig,
        maxLines = if (einzeilig) 1 else 4,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = f.tinte),
        shape = RoundedCornerShape(Rundung.mittel),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = f.blau, unfocusedBorderColor = f.linie,
            unfocusedContainerColor = f.karte, focusedContainerColor = f.karte, cursorColor = f.blau,
        ),
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
    )
}
