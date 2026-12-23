package de.m3n5ch.rohrpost.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import de.m3n5ch.rohrpost.desktop.medien.Videospieler
import de.m3n5ch.rohrpost.kern.Briefdienst
import de.m3n5ch.rohrpost.kern.Nachricht
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Videos bis zu dieser Größe (Klartext) spielt der PC im Chat, größere nur über „Speichern“. */
internal const val VIDEO_MAX = 400L * 1024 * 1024

/** Videos bis zu dieser Größe zeigen ihr erstes Bild gleich, größere erst nach einem Klick (Entschlüsseln dauert). */
internal const val VIDEO_GLEICH_MAX = 30L * 1024 * 1024

/** Zeit zum Lesen, etwa `0:07`, `1:30` oder `12:05` (wie `Sprache.dauer` am Handy). */
internal fun spielzeit(ms: Long): String {
    val s = ms.coerceAtLeast(0) / 1000
    return "${s / 60}:${(s % 60).toString().padStart(2, '0')}"
}

/**
 * Ein Video im Chat: erstes Bild, darunter Abspielen/Pause, Zeitleiste und Zeit. Ein Klick aufs Bild schaltet
 * auch. Das Video wird erst hier entschlüsselt, nur in den Arbeitsspeicher, und beim Wegscrollen vergessen.
 */
@Composable
internal fun Videoansicht(b: Briefdienst, n: Nachricht, groesse: Long) {
    val bereich = rememberCoroutineScope()
    var spieler by remember(n.kennung.toString()) { mutableStateOf<Videospieler?>(null) }
    var laedt by remember(n.kennung.toString()) { mutableStateOf(false) }
    var kaputt by remember(n.kennung.toString()) { mutableStateOf(false) }

    val weg = remember(n.kennung.toString()) { java.util.concurrent.atomic.AtomicBoolean(false) }

    fun oeffnen(spielen: Boolean) {
        if (laedt || spieler != null || kaputt) return
        laedt = true
        bereich.launch {
            val s = withContext(Dispatchers.IO) {
                runCatching { Videospieler.oeffnen(b.anhangBytes(n.gespraech, n.kennung)) }.getOrNull()
            }
            laedt = false
            if (s != null && weg.get()) {
                // Während des Ladens aus dem Bild gescrollt: sofort schließen, sonst bliebe der Klartext liegen.
                s.schliessen()
                return@launch
            }
            if (s == null) kaputt = true else {
                spieler = s
                if (spielen) s.spielen()
            }
        }
    }

    DisposableEffect(n.kennung.toString()) {
        if (groesse <= VIDEO_GLEICH_MAX) oeffnen(spielen = false)
        onDispose {
            weg.set(true)
            spieler?.schliessen()
        }
    }

    val s = spieler
    Column(Modifier.width(360.dp)) {
        when {
            kaputt -> Text("Das Video lässt sich hier nicht abspielen. Speichern geht.", style = MaterialTheme.typography.bodyMedium)
            s == null -> TextButton(onClick = { oeffnen(spielen = true) }, enabled = !laedt) {
                Text(if (laedt) "Video wird vorbereitet …" else "▶  " + anhangszeile(n.anhang!!))
            }
            else -> {
                Box(Modifier.fillMaxWidth().aspectRatio(s.seitenverhaeltnis.coerceIn(0.3f, 3f)).clickable { s.umschalten() }) {
                    Canvas(Modifier.matchParentSize()) {
                        val bild = s.bild ?: return@Canvas
                        val quer = s.drehung % 180 != 0
                        val zb = if (quer) size.height else size.width
                        val zh = if (quer) size.width else size.height
                        rotate(s.drehung.toFloat()) {
                            drawImage(
                                bild,
                                dstOffset = IntOffset(((size.width - zb) / 2).toInt(), ((size.height - zh) / 2).toInt()),
                                dstSize = IntSize(zb.toInt(), zh.toInt()),
                                filterQuality = FilterQuality.Medium,
                            )
                        }
                    }
                    if (!s.laeuft) {
                        Text("▶", style = MaterialTheme.typography.displayMedium, color = MaterialTheme.colorScheme.surface, modifier = Modifier.align(Alignment.Center))
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { s.umschalten() }) { Text(if (s.laeuft) "Pause" else "Abspielen") }
                    var ziehen by remember { mutableStateOf<Float?>(null) }
                    Slider(
                        value = ziehen ?: if (s.dauerMs > 0) s.positionMs.toFloat() / s.dauerMs else 0f,
                        onValueChange = { ziehen = it },
                        onValueChangeFinished = {
                            ziehen?.let { s.springen((it * s.dauerMs).toLong()) }
                            ziehen = null
                        },
                        modifier = Modifier.weight(1f),
                    )
                    Text(spielzeit(s.positionMs) + " / " + spielzeit(s.dauerMs), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
