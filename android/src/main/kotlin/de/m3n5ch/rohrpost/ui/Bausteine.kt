package de.m3n5ch.rohrpost.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalContext
import android.provider.Settings
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import de.m3n5ch.rohrpost.R

/** Großer blauer Knopf für den einen nächsten Schritt, auf Wunsch mit einem Symbol vor dem Wort. */
@Composable
fun Hauptknopf(text: String, modifier: Modifier = Modifier, aktiv: Boolean = true, zeichen: Symbolform? = null, onClick: () -> Unit) {
    val f = LocalFarben.current
    Box(
        modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .then(if (aktiv) Modifier.shadow(4.dp, RoundedCornerShape(Rundung.gross)) else Modifier)
            .clip(RoundedCornerShape(Rundung.gross))
            .background(if (aktiv) f.karte else f.linie)
            .clickable(enabled = aktiv, role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (zeichen != null) Zeichen(zeichen, if (aktiv) f.koralle else f.leise, 26.dp)
            // Gewicht ohne Füllen: sieht gleich aus, aber die Höhe für IntrinsicSize (gleich hohe Knöpfe in der Liste)
            // misst den Text dann in der Breite, die er wirklich hat, sonst einzeilig, und ein Umbruch würde abgeschnitten.
            Text(text, Modifier.weight(1f, fill = false), color = if (aktiv) f.koralle else f.leise, style = MaterialTheme.typography.labelLarge, fontSize = 20.sp, textAlign = TextAlign.Center)
        }
    }
}

/** Leiser Knopf ohne Rahmen für Nebenwege, auf Wunsch mit einem Symbol im Verlauf vor dem Wort. */
@Composable
fun Nebenknopf(text: String, modifier: Modifier = Modifier, zeichen: Symbolform? = null, onClick: () -> Unit) {
    val f = LocalFarben.current
    Box(
        modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .shadow(4.dp, RoundedCornerShape(Rundung.gross))
            .clip(RoundedCornerShape(Rundung.gross))
            .background(f.karte)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (zeichen != null) Zeichen(zeichen, f.leise, 24.dp)
            Text(text, color = f.leise, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
        }
    }
}

/**
 * Runder Kreis mit dem ersten Buchstaben des Namens, in einer der drei Logofarben, fest nach dem Namen gewählt. Eine
 * Gruppe (seit M8c) ist ein Viereck mit runden Ecken in Bernstein mit dem Zeichen für Gruppe, damit Mia sie auf
 * einen Blick von einem Menschen unterscheidet.
 */
@Composable
fun Bildchen(name: String, groesse: Dp = 56.dp, farbe: Color? = null, gruppe: Boolean = false) {
    val f = LocalFarben.current
    if (gruppe) {
        Box(
            Modifier.size(groesse).clip(RoundedCornerShape(groesse * 0.3f))
                .background(Brush.linearGradient(Festfarben.bernsteinVerlauf)),
            contentAlignment = Alignment.Center,
        ) { Zeichen(Symbolform.GRUPPE, Color.White, groesse * 0.5f) }
        return
    }
    val (grund, schrift) = farbe?.let { it to f.grund } ?: bildchenFarben[Math.floorMod(name.trim().lowercase().hashCode(), bildchenFarben.size)]
    Box(Modifier.size(groesse).clip(CircleShape).background(grund), contentAlignment = Alignment.Center) {
        Text(
            name.trim().firstOrNull()?.uppercase() ?: "?",
            color = schrift,
            fontSize = (groesse.value * 0.46f).sp,
            fontWeight = FontWeight.ExtraBold,
        )
    }
}

/** Kopfzeile mit optionalem Zurück, Bildchen, Namen und dem Menü „Mehr“. */
@Composable
fun Kopfzeile(
    titel: String,
    untertitel: String? = null,
    bildchen: Boolean = false,
    zurueck: (() -> Unit)? = null,
    menue: List<Pair<String, () -> Unit>> = emptyList(),
    /** Seit M8c: Bildchen einer Gruppe. */
    gruppe: Boolean = false,
    /** Seit M8c: Ein Tipp auf Bildchen und Namen öffnet etwa die Mitglieder einer Gruppe. */
    antippen: (() -> Unit)? = null,
    /** Seit M9b: ein Knopf vor dem Menü, etwa „Anrufen“ im Chat. */
    aktion: (@Composable () -> Unit)? = null,
    /** Seit dem Paket „Chat-Ansicht neu“: Zeilen für den Titel, im Chat zwei, damit lange Namen ganz zu lesen sind. */
    titelZeilen: Int = 1,
    /** Seit Stufe 1 der Oberfläche: Zahnrad für die Einstellungsseite, auf der Liste statt des Dreipunkt-Menüs. */
    einstellungen: (() -> Unit)? = null,
) {
    val f = LocalFarben.current
    Column {
        Row(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = 6.dp, top = 10.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (zurueck != null) {
                val beschreibung = stringResource(R.string.zurueck_zur_liste)
                Box(
                    Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = zurueck)
                        .semantics { contentDescription = beschreibung },
                    contentAlignment = Alignment.Center,
                ) { Zeichen(Symbolform.ZURUECK, groesse = 28.dp) }
            } else {
                Box(Modifier.size(6.dp))
            }
            Row(
                Modifier.weight(1f).then(
                    if (antippen != null) Modifier.clip(RoundedCornerShape(Rundung.mittel)).clickable(role = Role.Button, onClick = antippen) else Modifier,
                ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (bildchen) Bildchen(titel, gruppe = gruppe)
                Column(Modifier.weight(1f)) {
                    Text(titel, style = MaterialTheme.typography.titleLarge, color = f.tinte, maxLines = titelZeilen, overflow = TextOverflow.Ellipsis)
                    if (untertitel != null) {
                        Text(untertitel, style = MaterialTheme.typography.bodyMedium, color = f.leise, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            aktion?.invoke()
            if (einstellungen != null) {
                val beschreibung = stringResource(R.string.einstellungen_titel)
                Box(
                    Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = einstellungen)
                        .semantics { contentDescription = beschreibung },
                    contentAlignment = Alignment.Center,
                ) { Zeichen(Symbolform.EINSTELLUNGEN, f.leise, 28.dp) }
            }
            if (menue.isNotEmpty()) {
                var offen by remember { mutableStateOf(false) }
                val beschreibung = stringResource(R.string.mehr)
                Box {
                    Box(
                        Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button) { offen = true }
                            .semantics { contentDescription = beschreibung },
                        contentAlignment = Alignment.Center,
                    ) { Zeichen(Symbolform.MENUE, f.leise, 28.dp) }
                    DropdownMenu(expanded = offen, onDismissRequest = { offen = false }) {
                        // Das Menü ist ein eigenes Fenster mit der Dichte von Android, die Schriftgröße gilt auch hier.
                        ImFensterMitGroesse {
                            menue.forEach { (text, aktion) ->
                                DropdownMenuItem(
                                    text = { Text(text, style = MaterialTheme.typography.bodyLarge) },
                                    onClick = { offen = false; aktion() },
                                )
                            }
                        }
                    }
                }
            }
        }
        HorizontalDivider(color = f.linie)
    }
}

/** Großes Eingabefeld. */
@Composable
fun Feld(
    wert: String,
    onWert: (String) -> Unit,
    beschriftung: String,
    modifier: Modifier = Modifier,
    gross: Boolean = true,
    woerter: Boolean = true,
    /** Seit M10b: ein Code, den sich die Tastatur nicht merken soll (sichtbar, damit er sich abtippen lässt). */
    geheim: Boolean = false,
) {
    val f = LocalFarben.current
    OutlinedTextField(
        value = wert,
        onValueChange = onWert,
        label = { Text(beschriftung) },
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = f.tinte),
        shape = RoundedCornerShape(Rundung.gross),
        keyboardOptions = KeyboardOptions(
            capitalization = if (woerter) KeyboardCapitalization.Words else KeyboardCapitalization.None,
            autoCorrectEnabled = false,
            keyboardType = if (geheim) KeyboardType.Password else KeyboardType.Text,
        ),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = f.blau, unfocusedBorderColor = f.linie, focusedLabelColor = f.blau,
            unfocusedContainerColor = f.karte, focusedContainerColor = f.karte, cursorColor = f.blau,
        ),
        modifier = modifier.fillMaxWidth().then(if (gross) Modifier.heightIn(min = 64.dp) else Modifier),
    )
}

/** Stufe 1 (Teil 3): die zwei Arten von Hinweis, beide sind koralle, FEHLER mit Warndreieck. */
enum class Hinweisart { ACHTUNG, FEHLER }

/**
 * EIN Baustein für jeden Hinweis in der App (statt Warnhinweis, Hinweisstreifen und dem Streifen im Chat). Ohne [knopf] ein
 * Text mit Zeichen, mit [knopf] zusätzlich eine Taste rechts. [streifen] zieht ihn über die ganze Breite (oben an einer
 * Seite), sonst ist er ein abgerundeter Kasten im Inhalt. Wer das Zeichen nicht angibt, bekommt das der Art.
 */
@Composable
fun Hinweis(
    art: Hinweisart,
    text: String,
    modifier: Modifier = Modifier,
    knopf: String? = null,
    zeichen: Symbolform? = null,
    streifen: Boolean = false,
    onClick: () -> Unit = {},
) {
    val f = LocalFarben.current
    val farbe = f.koralle
    val grund = f.koralleHell
    val symbol = zeichen ?: when (art) {
        Hinweisart.ACHTUNG -> Symbolform.INFO
        Hinweisart.FEHLER -> Symbolform.WARNUNG
    }
    val form = if (streifen) modifier else modifier.clip(RoundedCornerShape(Rundung.mittel))
    Row(
        form.fillMaxWidth().background(grund).padding(horizontal = if (streifen) 18.dp else 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Zeichen(symbol, farbe, 24.dp)
        Text(text, color = farbe, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        if (knopf != null) {
            Text(
                knopf,
                color = farbe,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(RoundedCornerShape(Rundung.klein)).background(f.grund)
                    .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp),
            )
        }
    }
}

/**
 * Ein Bild für leere Listen, Einrichten und Fehler (Strichstil, flach). Es ist Schmuck: Der Text daneben sagt dasselbe,
 * darum ohne Beschreibung für TalkBack. Auf Dunkel liegt eine aufgehellte Fassung in `drawable-night-nodpi`.
 */
@Composable
fun Szene(@DrawableRes bild: Int, groesse: Dp = 160.dp, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Image(painterResource(bild), contentDescription = null, modifier = Modifier.size(groesse))
    }
}

/**
 * Stufe 1 (Teil 3): blendet beim Wechsel der Seite kurz über, aber nur zwischen zwei [ruhig]en Seiten (ohne eigene
 * Effekte, Kamera oder Zurück-Tasten-Behandlung, die sonst während der Blende doppelt liefen). Sonst, bei [an] aus oder wenn
 * Android Animationen abgeschaltet hat, wechselt es sofort. Der Aufbau ist immer derselbe, so geht beim Umschalten kein
 * Zustand verloren.
 */
@Composable
fun <T> Uebergang(ziel: T, an: Boolean, ruhig: (T) -> Boolean, inhalt: @Composable (T) -> Unit) {
    val kontext = LocalContext.current
    // Die Seite davor wird nur beim Wechsel festgehalten (nicht in jedem Bild neu), sonst kippt die Blende mittendrin.
    var jetzt by remember { mutableStateOf(ziel) }
    var vorher by remember { mutableStateOf(ziel) }
    if (jetzt != ziel) { vorher = jetzt; jetzt = ziel }
    // Die Einstellung von Android gilt sofort, auch wenn sie während der Sitzung umgeschaltet wird.
    val system = Settings.Global.getFloat(kontext.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
    val weich = an && system && ruhig(ziel) && ruhig(vorher)
    androidx.compose.animation.Crossfade(
        ziel,
        animationSpec = if (weich) androidx.compose.animation.core.tween(140) else androidx.compose.animation.core.snap(),
        label = "seite",
    ) { inhalt(it) }
}
