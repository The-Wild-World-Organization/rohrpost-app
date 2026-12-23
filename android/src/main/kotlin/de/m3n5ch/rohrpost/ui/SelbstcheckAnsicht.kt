package de.m3n5ch.rohrpost.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.m3n5ch.rohrpost.R

/**
 * Selbstcheck „Zustellung prüfen“: je Punkt eine Karte mit Ampel (Haken, gelb, rot) in einfachen Worten. Fehlt
 * etwas, öffnet der Knopf genau die Seite von Android, auf der es sich einstellen lässt ([einstellen]). Beim
 * Zurückkommen liest das Fenster alles neu, die Karte wird dann von selbst grün.
 */
@Composable
fun SelbstcheckAnsicht(
    befunde: List<Befund>,
    push: Pushstand,
    version: String,
    einstellen: (Pruefpunkt) -> Unit,
    zurueck: () -> Unit,
) {
    val f = LocalFarben.current
    Column(Modifier.fillMaxSize().background(f.grund)) {
        Kopfzeile(stringResource(R.string.pruefen_titel), zurueck = zurueck)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val zusammenfassung = when {
                Selbstcheck.fehlt(befunde) -> R.string.pruefen_fehlt
                befunde.any { it.ampel == Ampel.WARNUNG } -> R.string.pruefen_nur_hinweise
                else -> R.string.pruefen_alles_gut
            }
            Text(stringResource(zusammenfassung), style = MaterialTheme.typography.bodyLarge, color = f.tinte)
            befunde.forEach { b -> Pruefkarte(b, push) { einstellen(b.punkt) } }
            Text(version, style = MaterialTheme.typography.bodyMedium, color = f.leise)
        }
    }
}

@Composable
private fun Pruefkarte(b: Befund, push: Pushstand, onClick: () -> Unit) {
    val f = LocalFarben.current
    val text = texte(b, push)
    val (zeichen, farbe, wort) = when (b.ampel) {
        Ampel.OK -> Triple(Symbolform.FERTIG, f.blau, R.string.pruefen_ok)
        Ampel.WARNUNG -> Triple(Symbolform.WARNUNG, f.bernstein, R.string.pruefen_warnung)
        Ampel.FEHLT -> Triple(Symbolform.WARNUNG, f.koralle, R.string.pruefen_mangel)
    }
    val zustand = stringResource(wort)
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(Rundung.gross))
            .background(if (b.ampel == Ampel.FEHLT) f.koralleHell else f.karte)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            Modifier.semantics(mergeDescendants = true) { contentDescription = "$zustand: ${text.titel}" },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Zeichen(zeichen, farbe, 28.dp)
            Text(text.titel, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = f.tinte, modifier = Modifier.weight(1f))
        }
        if (b.ampel != Ampel.OK) {
            Text(text.erklaerung, style = MaterialTheme.typography.bodyLarge, color = f.tinte)
            if (text.knopf != null) Nebenknopf(stringResource(text.knopf), zeichen = text.zeichen, onClick = onClick)
        }
    }
}

private class Pruefworte(val titel: String, val erklaerung: String, val knopf: Int?, val zeichen: Symbolform)

@Composable
private fun texte(b: Befund, push: Pushstand): Pruefworte {
    val leise = b.ampel == Ampel.WARNUNG
    return when (b.punkt) {
        Pruefpunkt.BENACHRICHTIGUNGEN -> Pruefworte(
            stringResource(R.string.pruefen_benachrichtigungen), stringResource(R.string.pruefen_benachrichtigungen_fehlt),
            R.string.pruefen_einschalten, Symbolform.GLOCKE,
        )
        Pruefpunkt.KANAL_NACHRICHTEN -> Pruefworte(
            stringResource(R.string.pruefen_kanal_nachrichten),
            stringResource(if (leise) R.string.pruefen_kanal_nachrichten_leise else R.string.pruefen_kanal_nachrichten_aus),
            R.string.pruefen_einstellen, Symbolform.GLOCKE,
        )
        Pruefpunkt.EINGESCHRAENKT -> Pruefworte(
            stringResource(R.string.pruefen_eingeschraenkt), stringResource(R.string.pruefen_eingeschraenkt_fehlt),
            R.string.pruefen_oeffnen, Symbolform.AKKU,
        )
        Pruefpunkt.AKKU -> Pruefworte(
            stringResource(R.string.pruefen_akku), stringResource(R.string.pruefen_akku_fehlt),
            R.string.pruefen_erlauben, Symbolform.AKKU,
        )
        Pruefpunkt.HINTERGRUNDDATEN -> Pruefworte(
            stringResource(R.string.pruefen_daten), stringResource(R.string.pruefen_daten_fehlt),
            R.string.pruefen_erlauben, Symbolform.KEIN_INTERNET,
        )
        Pruefpunkt.PUSH -> Pruefworte(
            stringResource(R.string.pruefen_push),
            stringResource(
                when (push) {
                    Pushstand.OHNE_FIREBASE -> R.string.pruefen_push_ohne
                    Pushstand.MELDET -> R.string.pruefen_push_meldet
                    else -> R.string.pruefen_push_wartet
                },
            ),
            if (push == Pushstand.WARTET) R.string.pruefen_erneut else null, Symbolform.GLOCKE,
        )
        Pruefpunkt.KANAL_ANRUFE -> Pruefworte(
            stringResource(R.string.pruefen_kanal_anrufe),
            stringResource(if (leise) R.string.pruefen_kanal_anrufe_leise else R.string.pruefen_kanal_anrufe_aus),
            R.string.pruefen_einstellen, Symbolform.HOERER,
        )
        Pruefpunkt.VOLLBILD -> Pruefworte(
            stringResource(R.string.pruefen_vollbild), stringResource(R.string.pruefen_vollbild_fehlt),
            R.string.pruefen_erlauben, Symbolform.HOERER,
        )
        Pruefpunkt.NICHT_STOEREN -> Pruefworte(
            stringResource(R.string.pruefen_stoeren), stringResource(R.string.pruefen_stoeren_an),
            R.string.pruefen_oeffnen, Symbolform.GLOCKE,
        )
    }
}
