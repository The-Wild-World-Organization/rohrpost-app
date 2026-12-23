package de.m3n5ch.rohrpost.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.m3n5ch.rohrpost.R

/** Eine Zeile der Einstellungsseite: [text], optional ein kurzer Zustand ([wert]) und ein Pfeil. */
class Einstellungszeile(val text: String, val wert: String? = null, val warnt: Boolean = false, val oeffnen: () -> Unit)

/** Ein Abschnitt mit Überschrift. Ein leerer Abschnitt wird nicht gezeigt. */
class Einstellungsabschnitt(val titel: String, val zeilen: List<Einstellungszeile>)

/**
 * Stufe 1 der Oberfläche (Paket „Einstellungen“): eine Seite mit Abschnitten statt Dreipunkt-Menü. Die Zeilen führen zu den
 * bestehenden Seiten, nichts davon ist hier neu gebaut.
 */
@Composable
fun EinstellungenAnsicht(abschnitte: List<Einstellungsabschnitt>, zurueck: () -> Unit) {
    val f = LocalFarben.current
    Column(Modifier.fillMaxSize().background(f.grund)) {
        Kopfzeile(stringResource(R.string.einstellungen_titel), zurueck = zurueck)
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
            for (a in abschnitte.filter { it.zeilen.isNotEmpty() }) {
                Text(
                    a.titel.uppercase(),
                    Modifier.fillMaxWidth().padding(start = 32.dp, end = 18.dp, top = 22.dp, bottom = 6.dp).semantics { heading() },
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = f.leise,
                )
                Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp).clip(RoundedCornerShape(Rundung.gross)).background(f.karte)) {
                    for ((i, z) in a.zeilen.withIndex()) {
                        if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 18.dp), color = f.linie)
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 56.dp).semantics(mergeDescendants = true) {}.clickable(role = Role.Button, onClick = z.oeffnen)
                                .padding(horizontal = 18.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(z.text, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = f.tinte)
                            if (z.wert != null) {
                                Text(z.wert, style = MaterialTheme.typography.bodyLarge, fontWeight = if (z.warnt) FontWeight.Bold else FontWeight.Normal, color = if (z.warnt) f.koralle else f.leise)
                            }
                            Zeichen(Symbolform.ZURUECK, f.leise, 20.dp, drehung = 180f)
                        }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
