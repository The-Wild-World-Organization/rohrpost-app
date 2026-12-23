package de.m3n5ch.rohrpost.desktop

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import de.m3n5ch.rohrpost.kern.Sendefortschritt

private const val MB = 1024L * 1024

/**
 * Seit dem Paket „Sende-Fortschritt“ (Variante A, wie am Handy): was unter dem Balken steht. Ab 10 MB in MB, sonst in
 * Prozent. Ohne Oberfläche testbar.
 */
internal fun sendetext(f: Sendefortschritt): String {
    val prozent = (f.anteil * 100).toInt().coerceIn(0, 100)
    return when {
        !f.laeuft -> "Unterbrochen · geht bei $prozent % weiter"
        f.gesamt >= 10 * MB -> "Wird gesendet · ${f.gesendet / MB} von ${(f.gesamt + MB - 1) / MB} MB"
        else -> "Wird gesendet · $prozent %"
    }
}

/**
 * Dünner Balken unter dem Anhang einer eigenen Nachricht, solange er hochgeht, darunter wie weit. Steht still, wenn es
 * unterbrochen ist. [farbe] ist die Textfarbe der Blase (Design „Ruhig“, LocalFarben).
 */
@Composable
internal fun Sendebalken(f: Sendefortschritt, farbe: Color) {
    Column(Modifier.padding(top = 4.dp).width(BALKEN_BREITE)) {
        LinearProgressIndicator(
            progress = { f.anteil },
            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(Rundung.klein)),
            color = if (f.laeuft) farbe else farbe.copy(alpha = 0.45f),
            trackColor = farbe.copy(alpha = 0.18f),
            gapSize = 0.dp,
            drawStopIndicator = {},
        )
        Text(sendetext(f), style = MaterialTheme.typography.labelSmall, color = farbe.copy(alpha = 0.75f), modifier = Modifier.padding(top = 3.dp))
    }
}

private val BALKEN_BREITE = 280.dp
