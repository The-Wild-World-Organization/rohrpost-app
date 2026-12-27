package de.m3n5ch.rohrpost.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import de.m3n5ch.rohrpost.Einrichtfehler
import de.m3n5ch.rohrpost.R
import de.m3n5ch.rohrpost.datei.Datei
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Chats als Datei (Paket „Chats als Datei“): Der Abschnitt auf der Seite „Sicherung“, der Streifen beim Einspielen und
// die Frage nach dem Notfallcode von damals.

/** Was der Abschnitt auf der Seite „Sicherung“ tun kann. */
class Dateiknoepfe(
    val speichern: () -> Unit = {},
    val weitergeben: () -> Unit = {},
    /** Die fertige Datei noch einmal anbieten, etwa wenn die Auswahl zuging. */
    val nochmal: () -> Unit = {},
    val einspielen: () -> Unit = {},
)

/** Eine Datei mit allen Chats: speichern, einer anderen App geben oder Chats aus einer solchen Datei holen. */
@Composable
internal fun Dateiblock(s: Sicherungsstand, knoepfe: Dateiknoepfe) {
    val f = LocalFarben.current
    val datei = s.datei
    Text(stringResource(R.string.chatdatei_titel), Modifier.padding(top = 14.dp), style = MaterialTheme.typography.titleMedium, color = f.tinte)
    Text(stringResource(R.string.chatdatei_text), style = MaterialTheme.typography.bodyLarge, color = f.tinte)
    if (s.letzteDatei != null) {
        val tag = remember { SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.GERMANY) }
        Text(stringResource(R.string.chatdatei_zuletzt, tag.format(Date(s.letzteDatei))), style = MaterialTheme.typography.bodyLarge, color = f.tinte)
    }
    if (datei != null && datei.laeuft) {
        // Beim Einspielen steht der Fortschritt schon im Streifen oben.
        if (datei.arbeit == Dateiarbeit.EINSPIELEN) return
        Bildschirmwach()
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(R.string.chatdatei_schreibt),
                style = MaterialTheme.typography.bodyLarge,
                color = f.leise,
            )
            Balken(datei.prozent)
        }
        return
    }
    // Wie das Einspielen ausging, sagt der Streifen oben.
    if (datei?.ausgang != null && datei.arbeit != Dateiarbeit.EINSPIELEN) Dateiergebnis(datei, knoepfe.nochmal)
    if (s.dateigroesse != null && s.dateigroesse >= GROSS) {
        Text(stringResource(R.string.chatdatei_groesse, Datei.groesse(s.dateigroesse)), style = MaterialTheme.typography.bodyMedium, color = f.leise)
    }
    Nebenknopf(stringResource(R.string.chatdatei_speichern), zeichen = Symbolform.DATEI, onClick = knoepfe.speichern)
    Nebenknopf(stringResource(R.string.chatdatei_weitergeben), zeichen = Symbolform.TEILEN, onClick = knoepfe.weitergeben)
    Nebenknopf(stringResource(R.string.chatdatei_einspielen), zeichen = Symbolform.SICHERUNG, onClick = knoepfe.einspielen)
}

@Composable
private fun Dateiergebnis(d: Dateistand, nochmal: () -> Unit) {
    val f = LocalFarben.current
    when (d.ausgang) {
        Dateiausgang.FERTIG -> Text(
            stringResource(if (d.weitergeben == null) R.string.chatdatei_gespeichert else R.string.chatdatei_bereit),
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.SemiBold,
            color = f.tinte,
        )
        Dateiausgang.UNGEPRUEFT -> Text(stringResource(R.string.chatdatei_ungeprueft), style = MaterialTheme.typography.bodyLarge, color = f.tinte)
        Dateiausgang.KEIN_PLATZ -> Hinweis(Hinweisart.FEHLER, stringResource(R.string.chatdatei_kein_platz))
        else -> Hinweis(Hinweisart.FEHLER, stringResource(R.string.chatdatei_klappte_nicht))
    }
    if (d.fehlen > 0) Hinweis(Hinweisart.ACHTUNG, pluralStringResource(R.plurals.chatdatei_fehlen, d.fehlen, d.fehlen))
    if (d.nichtGeladen > 0) Hinweis(Hinweisart.ACHTUNG, pluralStringResource(R.plurals.chatdatei_nicht_geladen, d.nichtGeladen, d.nichtGeladen))
    if (d.weitergeben != null) Nebenknopf(stringResource(R.string.chatdatei_nochmal), zeichen = Symbolform.TEILEN, onClick = nochmal)
}

/** Oben über jeder Seite, solange Chats aus einer Datei kommen, und danach mit dem Ergebnis, bis jemand „OK“ tippt. */
@Composable
internal fun Dateistreifen(d: Dateistand, erledigt: () -> Unit) {
    val f = LocalFarben.current
    if (d.laeuft) Bildschirmwach()
    Row(
        Modifier.fillMaxWidth().background(f.karte).padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val text = when (d.ausgang) {
                null -> stringResource(R.string.chatdatei_holt)
                Dateiausgang.FERTIG ->
                    if (d.nachrichten > 0) pluralStringResource(R.plurals.chatdatei_geholt, d.nachrichten, d.nachrichten) else stringResource(R.string.chatdatei_nichts_neu)
                Dateiausgang.ABGESCHNITTEN -> stringResource(R.string.chatdatei_abgeschnitten)
                Dateiausgang.KEINE_DATEI -> stringResource(R.string.chatdatei_keine)
                else -> stringResource(R.string.chatdatei_einspielen_klappte_nicht)
            }
            Text(text, style = MaterialTheme.typography.bodyLarge, color = f.tinte)
            if (d.laeuft) Balken(d.prozent)
            if (d.ausgang == Dateiausgang.FERTIG && d.fehlen > 0) {
                Text(pluralStringResource(R.plurals.chatdatei_fehlen, d.fehlen, d.fehlen), style = MaterialTheme.typography.bodyMedium, color = f.leise)
            }
        }
        if (!d.laeuft) {
            Text(
                stringResource(R.string.chatdatei_ok),
                color = f.blau,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(RoundedCornerShape(Rundung.klein)).background(f.grund)
                    .clickable(role = Role.Button, onClick = erledigt).padding(horizontal = 14.dp, vertical = 10.dp),
            )
        }
    }
}

/** Die Datei gehört zu einem früheren Notfallcode dieses Kontos (oder zu keinem davon): danach fragen. */
@Composable
internal fun DateicodeAnsicht(feld: TextFieldValue, getippt: (TextFieldValue) -> Unit, falsch: Boolean, passt: (String) -> Boolean, weiter: (String) -> Unit, abbrechen: () -> Unit) {
    Geheimschutz()
    Seite {
        Titel(stringResource(R.string.chatdatei_code_titel))
        Absatz(stringResource(R.string.chatdatei_code_text))
        Codefeld(feld, getippt)
        if (falsch) Fehlerhinweis(Einrichtfehler.DATEI_CODE)
        Hauptknopf(stringResource(R.string.ersatz_holen), aktiv = feld.text.count { it != ' ' } == 64 && passt(feld.text)) { weiter(feld.text) }
        Nebenknopf(stringResource(R.string.abbrechen), onClick = abbrechen)
    }
}

@Composable
private fun Balken(prozent: Int?) {
    val f = LocalFarben.current
    // Manche Anbieter nennen die Größe nicht, dann läuft der Balken ohne Ziel.
    if (prozent == null) {
        LinearProgressIndicator(Modifier.fillMaxWidth(), color = f.blau, trackColor = f.linie)
    } else {
        LinearProgressIndicator(progress = { prozent / 100f }, modifier = Modifier.fillMaxWidth(), color = f.blau, trackColor = f.linie)
    }
}

/** Ginge der Bildschirm aus, hielte Android die Arbeit an der Datei womöglich an. */
@Composable
private fun Bildschirmwach() {
    val ansicht = LocalView.current
    DisposableEffect(Unit) {
        ansicht.keepScreenOn = true
        onDispose { ansicht.keepScreenOn = false }
    }
}

/** Ab hier lohnt der Hinweis auf die Größe (WLAN, Platz beim Anbieter). */
private const val GROSS = 50_000_000L
