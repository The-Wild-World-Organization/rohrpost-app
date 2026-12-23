package de.m3n5ch.rohrpost.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import de.m3n5ch.rohrpost.R
import de.m3n5ch.rohrpost.Stummdauer
import de.m3n5ch.rohrpost.Stummschaltung
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** Paket „Stummschalten“: „Bis wann“ für ein stummes Gespräch, in Worten. */
@Composable
internal fun stummText(bis: Long, zone: ZoneId = ZoneId.systemDefault()): String =
    if (bis == Stummschaltung.IMMER) stringResource(R.string.stumm_immer)
    else stringResource(R.string.stumm_bis, DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).withZone(zone).format(Instant.ofEpochMilli(bis)))

/**
 * Das Blatt zum Stummschalten (Chat und Liste). Ist das Gespräch schon stumm ([stummBis]), steht dort wann es endet und
 * „Ton wieder an“, sonst die drei Zeiten. [waehlen] mit `null` hebt die Stummschaltung auf.
 */
@Composable
internal fun Stummblatt(name: String, stummBis: Long?, waehlen: (Stummdauer?) -> Unit, schliessen: () -> Unit) = Blatt(schliessen) {
    val f = LocalFarben.current
    Text(name.ifBlank { stringResource(R.string.ohne_namen) }, style = MaterialTheme.typography.titleLarge, color = f.tinte)
    if (stummBis != null) {
        Text(stummText(stummBis), style = MaterialTheme.typography.bodyLarge, color = f.leise)
        Dateiknopf(stringResource(R.string.stumm_ton_an), Symbolform.GLOCKE) { waehlen(null) }
    } else {
        Text(stringResource(R.string.stumm_erklaerung), style = MaterialTheme.typography.bodyLarge, color = f.leise)
        Dateiknopf(stringResource(R.string.stumm_8_stunden), Symbolform.GLOCKE_AUS) { waehlen(Stummdauer.ACHT_STUNDEN) }
        Dateiknopf(stringResource(R.string.stumm_1_woche), Symbolform.GLOCKE_AUS) { waehlen(Stummdauer.EINE_WOCHE) }
        Dateiknopf(stringResource(R.string.stumm_immer_knopf), Symbolform.GLOCKE_AUS) { waehlen(Stummdauer.IMMER) }
    }
}

/** Die Glocke oben im Chat: Tipp öffnet das Blatt, bei stummem Gespräch ist sie durchgestrichen. */
@Composable
internal fun Glockenknopf(stumm: Boolean, onClick: () -> Unit) {
    val f = LocalFarben.current
    val beschreibung = stringResource(if (stumm) R.string.stumm_glocke_aus else R.string.stumm_glocke)
    Box(
        Modifier.size(48.dp).clip(CircleShape).background(f.karte).border(1.5.dp, f.linie, CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = beschreibung },
        contentAlignment = Alignment.Center,
    ) { Zeichen(if (stumm) Symbolform.GLOCKE_AUS else Symbolform.GLOCKE, groesse = 24.dp) }
}
