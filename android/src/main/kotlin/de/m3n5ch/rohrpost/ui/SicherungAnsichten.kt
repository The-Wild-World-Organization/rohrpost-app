package de.m3n5ch.rohrpost.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.m3n5ch.rohrpost.Einrichtfehler
import de.m3n5ch.rohrpost.R

// Sicherung und neues Handy (seit M7b). Der Wiederherstellungscode heißt in der App „Notfallcode“: Das versteht
// man ohne Erklärung, und er steht im Passwortmanager unter diesem Namen.

/**
 * Das Notfallblatt: der Code in 16 Gruppen zu je vier Zeichen, groß und in fester Breite zum Abtippen in den
 * Passwortmanager. Die Seite sperrt Screenshots und die Vorschau der Übersicht ([Geheimschutz]). [gespeichert] ist `null`, wenn der Code
 * schon gespeichert war und nur noch einmal gezeigt wird.
 */
@Composable
fun NotfallblattAnsicht(
    code: String?,
    name: String,
    kopieren: () -> Unit,
    gespeichert: (() -> Unit)?,
    zurueck: () -> Unit,
) {
    Geheimschutz()
    val f = LocalFarben.current
    var kopiert by remember { mutableStateOf(false) }
    Seite {
        Szene(R.drawable.bild_sicherung, 120.dp)
        Titel(stringResource(R.string.notfall_titel))
        Absatz(stringResource(R.string.notfall_text, name.ifBlank { stringResource(R.string.ohne_namen) }))
        if (code == null) {
            Hinweis(Hinweisart.FEHLER, stringResource(R.string.notfall_fehlt))
        } else {
            val beschreibung = stringResource(R.string.notfall_beschreibung)
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(Rundung.gross)).background(f.karte).padding(vertical = 18.dp, horizontal = 8.dp)
                    .semantics { contentDescription = beschreibung },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                code.split(" ").chunked(4).forEach { reihe ->
                    Text(
                        reihe.joinToString("  "),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = f.tinte,
                        textAlign = TextAlign.Center,
                    )
                }
            }
            Absatz(stringResource(R.string.notfall_geheim))
            if (kopiert) Text(stringResource(R.string.notfall_kopiert), style = MaterialTheme.typography.bodyMedium, color = f.leise)
            Nebenknopf(stringResource(R.string.notfall_kopieren), zeichen = Symbolform.KOPIEREN) {
                kopieren()
                kopiert = true
            }
        }
        if (gespeichert != null && code != null) {
            Hauptknopf(stringResource(R.string.notfall_gespeichert), onClick = gespeichert)
            Nebenknopf(stringResource(R.string.zurueck), onClick = zurueck)
        } else {
            Hauptknopf(stringResource(R.string.fertig), onClick = zurueck)
        }
    }
}

/** Der Eigentümer: für wen ist das neue Handy? Eine große Zeile je Mensch, wie die Liste. */
@Composable
fun NeuesHandyWahlAnsicht(gespraeche: List<Gespraechszeile>, waehlen: (Gespraechszeile) -> Unit, abbrechen: () -> Unit) {
    val f = LocalFarben.current
    Column(Modifier.fillMaxSize().background(f.grund)) {
        Kopfzeile(stringResource(R.string.neues_handy_titel), zurueck = abbrechen)
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            items(gespraeche.size, key = { gespraeche[it].konto }) { i ->
                val g = gespraeche[i]
                val name = g.name.ifBlank { stringResource(R.string.ohne_namen) }
                Row(
                    Modifier.fillMaxWidth().clickable(role = Role.Button) { waehlen(g) }.padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Bildchen(name, groesse = 60.dp)
                    Text(name, style = MaterialTheme.typography.titleLarge, fontSize = 22.sp, color = f.tinte, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Box(Modifier.fillMaxWidth().padding(14.dp)) { Nebenknopf(stringResource(R.string.abbrechen), onClick = abbrechen) }
    }
}

/**
 * Der Eigentümer: Ist die Person da, der QR-Code der Ersatzeinladung, dann hört das alte Handy auf, sobald das neue ihn
 * scannt. Aus der Ferne ein Link ([linkSchicken]), dann erst, wenn der Eigentümer nach dem Vergleich der Zahl freigibt. Solange
 * ein verschickter Link offen ist ([linkBis], Uhrzeit), lässt er sich noch einmal schicken oder zurückziehen.
 * Hat ihn schon jemand geöffnet ([zahlVergleichen]), geht es hier nur zur Zahl: Ein neuer Link würde das wartende Handy abweisen.
 */
@Composable
fun NeuesHandyAnsicht(
    name: String,
    code: String?,
    laeuft: Boolean,
    fehler: Einrichtfehler?,
    codeHolen: () -> Unit,
    linkBis: String?,
    linkFehler: Int?,
    linkSchicken: () -> Unit,
    linkZurueckziehen: () -> Unit,
    zahlVergleichen: (() -> Unit)?,
    fertig: () -> Unit,
) {
    Geheimschutz()
    val anzeige = name.ifBlank { stringResource(R.string.ohne_namen) }
    Seite {
        if (code == null && zahlVergleichen != null) {
            Szene(R.drawable.bild_handy_wechseln, 120.dp)
            Titel(stringResource(R.string.rueckholung_frage, anzeige))
            Absatz(stringResource(R.string.neues_handy_wartet, anzeige))
            Hauptknopf(stringResource(R.string.rueckholung_zahl_zeigen), onClick = zahlVergleichen)
            Nebenknopf(stringResource(R.string.zurueck), onClick = fertig)
        } else if (code == null && linkBis != null) {
            Titel(stringResource(R.string.neues_handy_link_titel, anzeige))
            Absatz(stringResource(R.string.neues_handy_link_offen, linkBis, anzeige))
            if (linkFehler != null) Hinweis(Hinweisart.FEHLER, stringResource(linkFehler))
            if (laeuft) {
                Laeuft(stringResource(R.string.einen_moment))
            } else {
                Hauptknopf(stringResource(R.string.fertig), onClick = fertig)
                Nebenknopf(stringResource(R.string.neues_handy_link_nochmal), zeichen = Symbolform.TEILEN, onClick = linkSchicken)
                Nebenknopf(stringResource(R.string.neues_handy_link_zurueckziehen), onClick = linkZurueckziehen)
            }
        } else if (code == null) {
            Szene(R.drawable.bild_handy_wechseln, 120.dp)
            Titel(stringResource(R.string.neues_handy_frage, anzeige))
            Hinweis(Hinweisart.FEHLER, stringResource(R.string.neues_handy_warnung, anzeige))
            Absatz(stringResource(R.string.neues_handy_code_haben, anzeige))
            if (fehler != null) Fehlerhinweis(fehler)
            if (linkFehler != null) Hinweis(Hinweisart.FEHLER, stringResource(linkFehler))
            if (laeuft) {
                Laeuft(stringResource(R.string.einen_moment))
            } else {
                Hauptknopf(stringResource(R.string.code_zeigen), zeichen = Symbolform.QR_ZEIGEN, onClick = codeHolen)
                Absatz(stringResource(R.string.neues_handy_fern, anzeige))
                Nebenknopf(stringResource(R.string.neues_handy_link), zeichen = Symbolform.TEILEN, onClick = linkSchicken)
                Nebenknopf(stringResource(R.string.zurueck), onClick = fertig)
            }
        } else {
            Titel(stringResource(R.string.neues_handy_qr_titel, anzeige))
            QrBild(code, stringResource(R.string.neues_handy_qr_beschreibung))
            Absatz(stringResource(R.string.neues_handy_qr_text))
            Hauptknopf(stringResource(R.string.fertig), onClick = fertig)
        }
    }
}

/** Formt eine Eingabe zum Code: nur a–z und 0–9, klein, in Vierergruppen, höchstens 64 Zeichen. */
internal fun codeFormen(eingabe: String): String =
    eingabe.lowercase().filter { it in 'a'..'z' || it in '0'..'9' }.take(64).chunked(4).joinToString(" ")

/** Das Feld für einen Notfallcode, in Vierergruppen und mit Zähler darunter. */
@Composable
internal fun Codefeld(feld: TextFieldValue, geaendert: (TextFieldValue) -> Unit) {
    val f = LocalFarben.current
    OutlinedTextField(
        value = feld,
        onValueChange = { neu ->
            val text = codeFormen(neu.text)
            geaendert(TextFieldValue(text, TextRange(text.length)))
        },
        label = { Text(stringResource(R.string.ersatz_feld)) },
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = f.tinte, fontFamily = FontFamily.Monospace, fontSize = 20.sp),
        shape = RoundedCornerShape(Rundung.gross),
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.None,
            autoCorrectEnabled = false,
            keyboardType = KeyboardType.Password,
        ),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = f.blau, unfocusedBorderColor = f.linie, focusedLabelColor = f.blau,
            unfocusedContainerColor = f.karte, focusedContainerColor = f.karte, cursorColor = f.blau,
        ),
        minLines = 4,
        modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp),
    )
    Text(stringResource(R.string.ersatz_zaehler, feld.text.count { it != ' ' }), style = MaterialTheme.typography.bodyMedium, color = f.leise)
}

/**
 * Neues Handy: den Notfallcode eintippen (der Eigentümer tippt ihn aus dem Passwortmanager). Das Feld gilt als Passwort,
 * damit Tastaturen nichts lernen, zeigt die Zeichen aber zum Vergleichen. Die Eingabe kommt nicht in den
 * gespeicherten Zustand der Oberfläche.
 */
@Composable
fun WiederherstellenAnsicht(
    von: String,
    laeuft: Boolean,
    fehler: Einrichtfehler?,
    passt: (String) -> Boolean,
    holen: (String) -> Unit,
    /** Name der ausgesuchten Sicherungsdatei (Paket „Chats als Datei“), `null` ohne Datei. */
    datei: String?,
    dateiAussuchen: () -> Unit,
    ohneDatei: () -> Unit,
    /** Nur mit der Datei weiter, obwohl beim Server eine Sicherung mit einem anderen Notfallcode liegt. */
    nurDatei: (String) -> Unit = {},
    /** Schon getippter Code, wenn die Seite nach einem Fehlversuch wechselt. */
    vorbelegt: String = "",
    ohneCode: () -> Unit,
    zurueck: (() -> Unit)?,
) {
    Geheimschutz()
    var feld by remember { mutableStateOf(TextFieldValue(codeFormen(vorbelegt))) }
    val zeichen = feld.text.count { it != ' ' }
    Seite {
        Kapsel()
        Titel(stringResource(R.string.ersatz_titel))
        Absatz(if (von.isBlank()) stringResource(R.string.ersatz_text_ohne) else stringResource(R.string.ersatz_text, von))
        Codefeld(feld) { feld = it }
        if (datei != null) Absatz(stringResource(R.string.ersatz_mit_datei, datei))
        if (fehler != null) Fehlerhinweis(fehler)
        if (laeuft) {
            Laeuft(stringResource(R.string.ersatz_holt))
        } else {
            Hauptknopf(stringResource(R.string.ersatz_holen), aktiv = zeichen == 64 && passt(feld.text)) { holen(feld.text) }
            if (datei != null && fehler == Einrichtfehler.ANDERE_SICHERUNG && zeichen == 64 && passt(feld.text)) {
                Nebenknopf(stringResource(R.string.ersatz_nur_datei)) { nurDatei(feld.text) }
            }
            if (datei == null) {
                Nebenknopf(stringResource(R.string.ersatz_datei), zeichen = Symbolform.DATEI, onClick = dateiAussuchen)
            } else {
                Nebenknopf(stringResource(R.string.ersatz_ohne_datei), onClick = ohneDatei)
            }
            Nebenknopf(stringResource(R.string.ersatz_ohne_code), onClick = ohneCode)
            if (zurueck != null) Nebenknopf(stringResource(R.string.zurueck), onClick = zurueck)
        }
    }
}

/** Ohne Code: noch einmal deutlich sagen, was dann passiert, und nach dem Namen fragen. */
@Composable
fun OhneCodeAnsicht(laeuft: Boolean, fehler: Einrichtfehler?, weiter: (String) -> Unit, zurueck: () -> Unit) {
    var name by remember { mutableStateOf("") }
    Seite {
        Titel(stringResource(R.string.ohne_code_titel))
        Hinweis(Hinweisart.FEHLER, stringResource(R.string.ohne_code_text))
        Absatz(stringResource(R.string.name_frage))
        Feld(name, { if (it.encodeToByteArray().size <= 64) name = it }, stringResource(R.string.name_feld))
        if (fehler != null) Fehlerhinweis(fehler)
        if (laeuft) {
            Laeuft(stringResource(R.string.richte_ein))
        } else {
            Hauptknopf(stringResource(R.string.ohne_code_weiter)) { weiter(name) }
            Nebenknopf(stringResource(R.string.zurueck), onClick = zurueck)
        }
    }
}
