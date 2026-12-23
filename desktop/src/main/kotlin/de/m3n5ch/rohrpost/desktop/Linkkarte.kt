package de.m3n5ch.rohrpost.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.m3n5ch.rohrpost.kern.Linkvorschau
import java.net.URI

/** Rechnername einer Vorschau ohne „www.“, leer bei einer unlesbaren Adresse. */
internal fun linkrechner(url: String): String = runCatching { URI(Textlinks.kodieren(url)).host.orEmpty().removePrefix("www.") }.getOrDefault("")

/**
 * Link-Vorschau (Variante A, wie am Handy): Karte unter dem Text mit Bild, Titel, Zeile und Rechnername. Das Handy des
 * Absenders hat die Seite geholt, der PC lädt nichts, er zeigt nur, was ankam. Ein Klick öffnet den Link im Browser.
 */
@Composable
internal fun Linkkarte(v: Linkvorschau, aufBernstein: Boolean, modifier: Modifier = Modifier) {
    val f = LocalFarben.current
    // Das Bild kam von einem anderen Gerät: nie abstürzen, nichts Großes dekodieren.
    val bild = remember(v) {
        runCatching {
            v.bild?.let { b -> org.jetbrains.skia.Image.makeFromEncoded(b).takeIf { it.width in 1..1024 && it.height in 1..1024 }?.toComposeImageBitmap() }
        }.getOrNull()
    }
    val rechner = remember(v) { linkrechner(v.url) }
    val leise = if (aufBernstein) f.aufBernsteinHell.copy(alpha = 0.75f) else f.leise
    Column(
        modifier.width(280.dp).clip(RoundedCornerShape(Rundung.klein))
            .background(if (aufBernstein) f.tinte.copy(alpha = 0.07f) else f.blau.copy(alpha = 0.10f))
            .klickbar("Seite öffnen: ${v.titel.ifBlank { rechner }}") { Textlinks.imBrowserOeffnen(v.url) },
    ) {
        bild?.let { Image(it, null, Modifier.fillMaxWidth().heightIn(max = 160.dp), contentScale = ContentScale.Crop) }
        Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
            if (v.titel.isNotBlank()) Text(v.titel, color = if (aufBernstein) f.aufBernsteinHell else f.tinte, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (v.beschreibung.isNotBlank()) Text(v.beschreibung, color = leise, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(rechner, color = leise, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
