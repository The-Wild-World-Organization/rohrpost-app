package de.m3n5ch.rohrpost.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import de.m3n5ch.rohrpost.gestaltung.Symbolform
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val BIS: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM. HH:mm")

/** „Bis wann“ für ein stummes Gespräch in Worten, dieselben wie am Handy. Ohne Oberfläche testbar. */
internal fun stummText(bis: Long, zone: ZoneId = ZoneId.of("Europe/Berlin")): String =
    if (bis == Stummschaltung.IMMER) "Immer stumm" else "Stumm bis ${BIS.format(Instant.ofEpochMilli(bis).atZone(zone))}"

/**
 * Die Glocke in der Kopfzeile eines Chats (Variante A, wie am Handy): Klick öffnet ein kleines Menü mit der Dauer. Ist
 * das Gespräch schon stumm ([stummBis]), ist die Glocke durchgestrichen, das Menü nennt das Ende und bietet „Ton wieder
 * an“. [waehlen] mit `null` hebt die Stummschaltung auf.
 */
@Composable
internal fun Glocke(stummBis: Long?, waehlen: (Stummdauer?) -> Unit) {
    var offen by remember { mutableStateOf(false) }
    Box {
        Symbolknopf(if (stummBis != null) Symbolform.GLOCKE_AUS else Symbolform.GLOCKE, if (stummBis != null) "Stumm, klicken zum Ändern" else "Stumm schalten") { offen = true }
        DropdownMenu(offen, { offen = false }) {
            if (stummBis != null) {
                Text(stummText(stummBis), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                DropdownMenuItem(text = { Text("Ton wieder an") }, leadingIcon = { Zeichen(Symbolform.GLOCKE, groesse = 20.dp) }, onClick = { offen = false; waehlen(null) })
            } else {
                Text("Keine Meldung bei neuen Nachrichten. Anrufe melden sich weiter.", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                for ((text, dauer) in listOf("8 Stunden stumm" to Stummdauer.ACHT_STUNDEN, "1 Woche stumm" to Stummdauer.EINE_WOCHE, "Immer stumm" to Stummdauer.IMMER)) {
                    DropdownMenuItem(text = { Text(text) }, leadingIcon = { Zeichen(Symbolform.GLOCKE_AUS, groesse = 20.dp) }, onClick = { offen = false; waehlen(dauer) })
                }
            }
        }
    }
}
