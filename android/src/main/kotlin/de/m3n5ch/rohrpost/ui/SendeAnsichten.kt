package de.m3n5ch.rohrpost.ui

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.m3n5ch.rohrpost.R
import de.m3n5ch.rohrpost.kern.Sendefortschritt

/**
 * Seit dem Paket „Sende-Fortschritt“ (Variante A): wie weit die Anhänge eigener Nachrichten beim Hochladen sind, nach
 * dem Schlüssel der Blase. Die Zentrale hält es aktuell, ohne dafür den Verlauf neu zu lesen.
 */
val LocalSendefortschritte = compositionLocalOf<Map<String, Sendefortschritt>> { emptyMap() }

/** Was neben der Uhrzeit steht, ohne Oberfläche testbar. Ab 10 MB in MB, sonst in Prozent. */
internal sealed interface Sendewort {
    data class Megabyte(val gesendet: Int, val gesamt: Int) : Sendewort
    data class Prozent(val prozent: Int) : Sendewort
    data class Unterbrochen(val prozent: Int) : Sendewort

    companion object {
        private const val MB = 1024L * 1024
        fun aus(f: Sendefortschritt): Sendewort {
            val prozent = (f.anteil * 100).toInt().coerceIn(0, 100)
            return when {
                !f.laeuft -> Unterbrochen(prozent)
                f.gesamt >= 10 * MB -> Megabyte((f.gesendet / MB).toInt(), ((f.gesamt + MB - 1) / MB).toInt())
                else -> Prozent(prozent)
            }
        }
    }
}

/** Der dünne Balken unter Foto, Video oder Datei, so breit wie der Inhalt. Steht still, wenn es unterbrochen ist. */
@Composable
internal fun Sendebalken(f: Sendefortschritt, breite: Dp, farbe: androidx.compose.ui.graphics.Color, modifier: Modifier = Modifier) {
    LinearProgressIndicator(
        progress = { f.anteil },
        modifier = modifier.padding(top = 8.dp).width(breite).height(6.dp).clip(RoundedCornerShape(3.dp)),
        color = if (f.laeuft) farbe else farbe.copy(alpha = 0.45f),
        trackColor = farbe.copy(alpha = 0.18f),
        gapSize = 0.dp,
        drawStopIndicator = {},
    )
}

/** Das Wort in der Zeitzeile statt „wartet“: „Wird gesendet · 120 von 320 MB“. */
@Composable
internal fun Sendetext(f: Sendefortschritt, farbe: androidx.compose.ui.graphics.Color) {
    val text = when (val w = Sendewort.aus(f)) {
        is Sendewort.Megabyte -> stringResource(R.string.sende_fortschritt_mb, w.gesendet, w.gesamt)
        is Sendewort.Prozent -> stringResource(R.string.sende_fortschritt_prozent, w.prozent)
        is Sendewort.Unterbrochen -> stringResource(R.string.sende_unterbrochen, w.prozent)
    }
    Text(text, color = farbe, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
}
