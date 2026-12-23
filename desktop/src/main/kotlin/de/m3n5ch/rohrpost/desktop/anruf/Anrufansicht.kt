package de.m3n5ch.rohrpost.desktop.anruf

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.rememberWindowState
import de.m3n5ch.rohrpost.desktop.Bildchen
import de.m3n5ch.rohrpost.desktop.Festfarben
import de.m3n5ch.rohrpost.desktop.LocalFarben
import de.m3n5ch.rohrpost.desktop.Meldung
import de.m3n5ch.rohrpost.desktop.RohrpostThema
import de.m3n5ch.rohrpost.desktop.Rundung
import de.m3n5ch.rohrpost.kern.Briefdienst
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.ImageInfo
import javax.swing.SwingUtilities

/** Kurzer Text zum Stand eines Anrufs, ohne Oberfläche testbar. */
internal fun anrufzeile(s: Anrufstand): String = when (s.phase) {
    Anrufphase.WAEHLT -> "Anruf wird aufgebaut …"
    Anrufphase.KLINGELT_DORT -> "Es klingelt …"
    Anrufphase.KLINGELT_HIER -> if (s.video) "Eingehender Videoanruf" else "Eingehender Anruf"
    Anrufphase.VERBINDET -> "Verbinde …"
    Anrufphase.LAEUFT -> if (s.mikrofonAn) "Im Gespräch" else "Im Gespräch (Mikrofon aus)"
    Anrufphase.VORBEI -> s.grund ?: "Beendet"
}

/** RGBA-Bild des Kerns als Compose-Bild. */
internal fun Videobild.alsBild(): ImageBitmap {
    val bmp = Bitmap()
    bmp.allocPixels(ImageInfo(breite, hoehe, ColorType.RGBA_8888, ColorAlphaType.UNPREMUL))
    bmp.installPixels(rgba)
    return bmp.asComposeImageBitmap()
}

/**
 * Das kleine Anruffenster (Entwurf C, Wahl des Eigentümers am 19.12.2026): Es erscheint, sobald ein Anruf läuft oder klingelt,
 * und verschwindet mit ihm. Das Hauptfenster bleibt unberührt. Zeigt Name, Stand, das Bild der Gegenstelle (bei Ton
 * nur der Anfangsbuchstabe) und Annehmen, Ablehnen, Stumm, Auflegen. Dazu die Töne ([Klaenge]).
 */
@Composable
internal fun Anrufansicht(telefon: Telefon, b: Briefdienst, melden: (Meldung) -> Unit = {}) {
    var stand by remember(telefon) { mutableStateOf(telefon.stand) }
    var bild by remember(telefon) { mutableStateOf<ImageBitmap?>(null) }
    var eigenes by remember(telefon) { mutableStateOf<ImageBitmap?>(null) }
    val klaenge = remember { Klaenge() }
    DisposableEffect(telefon) {
        // Der Faden des Telefons ist nicht der der Oberfläche.
        telefon.beiAenderung = { neu ->
            SwingUtilities.invokeLater {
                stand = neu
                if (neu == null || neu.phase != Anrufphase.LAEUFT) bild = null
                if (neu == null || !neu.kameraAn) eigenes = null
                klaenge.spielen(klangFuer(neu))
            }
        }
        // Nur das neueste Bild wartet auf die Oberfläche, nichts staut sich, und ein altes Bild kommt nie nach dem Ende zurück.
        val neuestes = java.util.concurrent.atomic.AtomicReference<ImageBitmap?>(null)
        telefon.beiBild = { b2 ->
            if (neuestes.getAndSet(b2.alsBild()) == null) {
                SwingUtilities.invokeLater {
                    val i = neuestes.getAndSet(null)
                    if (i != null && telefon.stand?.phase == Anrufphase.LAEUFT) bild = i
                }
            }
        }
        val neuestesEigenes = java.util.concurrent.atomic.AtomicReference<ImageBitmap?>(null)
        telefon.beiEigenemBild = { b2 ->
            if (neuestesEigenes.getAndSet(b2.alsBild()) == null) {
                SwingUtilities.invokeLater {
                    val i = neuestesEigenes.getAndSet(null)
                    if (i != null && telefon.stand?.kameraAn == true) eigenes = i
                }
            }
        }
        // Was zwischen dem ersten Bild und diesem Moment geschah, ginge sonst verloren.
        stand = telefon.stand
        klaenge.spielen(klangFuer(stand))
        onDispose {
            telefon.beiAenderung = null
            telefon.beiBild = null
            telefon.beiEigenemBild = null
            klaenge.close()
        }
    }
    var geraete by remember(telefon) { mutableStateOf(telefon.geraete) }
    DisposableEffect(telefon) {
        telefon.beiGeraeten = { neu -> SwingUtilities.invokeLater { geraete = neu } }
        geraete = telefon.geraete
        telefon.geraeteAuffrischen()
        onDispose { telefon.beiGeraeten = null }
    }
    val s = stand ?: return
    var name by remember(s.konto) { mutableStateOf("") }
    LaunchedEffect(s.konto) {
        name = withContext(Dispatchers.IO) {
            try {
                b.verlauf.gespraeche().firstOrNull { it.konto == s.konto && it.gruppe == null }?.name.orEmpty()
            } catch (_: Exception) {
                ""
            }
        }
    }
    val anzeige = name.ifBlank { "Anruf" }
    // Paket „Meldungen“: Ein eingehender Anruf meldet sich in Windows, auch wenn das Fenster nicht vorn ist (Stumm gilt nicht für Anrufe).
    val klingelt = s.phase == Anrufphase.KLINGELT_HIER
    val nameJetzt by rememberUpdatedState(anzeige)
    LaunchedEffect(s.konto, klingelt) {
        // Kurz warten, bis der Name aus dem Verlauf da ist (steht er nicht darin, heißt der Anruf „Anruf“).
        if (klingelt) { delay(400); melden(Meldung(nameJetzt, if (s.video) "Eingehender Videoanruf" else "Eingehender Anruf")) }
    }
    val zustand = rememberWindowState(size = DpSize(420.dp, 470.dp), position = WindowPosition(Alignment.BottomEnd))
    Window(onCloseRequest = { telefon.auflegen() }, title = "Rohrpost · $anzeige" + if (b.beispiel) " (Beispiel)" else "", state = zustand, alwaysOnTop = true, resizable = true) {
        RohrpostThema {
            Column(
                Modifier.fillMaxSize().background(Festfarben.schiefer).padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(anzeige, color = Festfarben.weiss, style = MaterialTheme.typography.titleLarge)
                Text(if (b.beispiel) "Beispiel: ${anrufzeile(s)}" else anrufzeile(s), color = Festfarben.weiss.copy(alpha = 0.8f), style = MaterialTheme.typography.bodySmall)
                Box(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(Rundung.klein)).background(Festfarben.schleier), contentAlignment = Alignment.Center) {
                    val bm = bild
                    if (bm != null && s.phase == Anrufphase.LAEUFT) {
                        Image(bm, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                    } else {
                        Bildchen(anzeige, groesse = 90.dp)
                    }
                    // Eigenes Bild klein unten rechts, solange die Kamera am PC läuft.
                    val eb = eigenes
                    if (eb != null && s.kameraAn && s.phase != Anrufphase.VORBEI) {
                        Image(
                            eb, contentDescription = null, contentScale = ContentScale.Crop,
                            modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp).size(112.dp, 63.dp).clip(RoundedCornerShape(8.dp)),
                        )
                    }
                }
                Row(Modifier.fillMaxWidth().height(44.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                    when (s.phase) {
                        Anrufphase.KLINGELT_HIER -> {
                            Button(onClick = { telefon.annehmen() }, colors = ButtonDefaults.buttonColors(containerColor = Festfarben.annehmenGruen, contentColor = Festfarben.weiss)) { Text("Annehmen") }
                            Button(onClick = { telefon.auflegen() }, colors = ButtonDefaults.buttonColors(containerColor = Festfarben.auflegenRot, contentColor = Festfarben.weiss)) { Text("Ablehnen") }
                        }
                        Anrufphase.VORBEI -> Unit
                        else -> {
                            if (s.phase == Anrufphase.LAEUFT) {
                                OutlinedButton(onClick = { telefon.mikrofon(!s.mikrofonAn) }, colors = aufSchiefer, border = randAufSchiefer) { Text(if (s.mikrofonAn) "Stumm" else "Ton an") }
                            }
                            if (geraete.tonWaehlbar) Geraetepfeil(telefon, geraete, ton = true)
                            OutlinedButton(onClick = { telefon.kamera(!s.kameraAn) }, colors = aufSchiefer, border = randAufSchiefer) { Text(if (s.kameraAn) "Kamera aus" else "Kamera an") }
                            if (geraete.kameraWaehlbar) Geraetepfeil(telefon, geraete, ton = false)
                            Button(onClick = { telefon.auflegen() }, colors = ButtonDefaults.buttonColors(containerColor = Festfarben.auflegenRot, contentColor = Festfarben.weiss)) { Text("Auflegen") }
                        }
                    }
                }
            }
        }
    }
}

/** Auf dem Schiefer des Anruffensters: weiße Schrift und weißer Rand, in hell und dunkel gleich gut lesbar. */
private val aufSchiefer @Composable get() = ButtonDefaults.outlinedButtonColors(contentColor = Festfarben.weiss)
private val randAufSchiefer = BorderStroke(1.dp, Festfarben.weiss.copy(alpha = 0.7f))

/** Name in der Auswahl: „Automatisch (Windows)“ für keine feste Wahl. */
internal const val AUTOMATISCH = "Automatisch (Windows)"

/**
 * Der kleine Pfeil neben „Stumm“ ([ton]) oder „Kamera“ (Variante A, Wahl vom 19.12.2026): öffnet die Liste der
 * Mikrofone und Lautsprecher bzw. Kameras. Die Wahl gilt sofort, auch im Gespräch, und bleibt für den nächsten Anruf.
 * Fehlt das gewählte Gerät, nimmt Rohrpost von selbst das von Windows und kehrt zurück, sobald es wieder da ist.
 */
@Composable
private fun Geraetepfeil(telefon: Telefon, g: Geraeteuebersicht, ton: Boolean) {
    var offen by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(
            onClick = { telefon.geraeteAuffrischen(); offen = true },
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp),
            modifier = Modifier.width(36.dp),
            colors = aufSchiefer,
            border = randAufSchiefer,
        ) { Text("▾") }
        DropdownMenu(expanded = offen, onDismissRequest = { offen = false }) {
            @Composable
            fun abschnitt(titel: String, art: Geraeteart, eintraege: List<Pair<String, String>>, wunsch: String?) {
                Text(titel, style = MaterialTheme.typography.labelSmall, color = LocalFarben.current.leise, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
                val gewaehlt = wunsch?.takeIf { w -> eintraege.any { it.first == w } }
                (listOf<Pair<String?, String>>(null to AUTOMATISCH) + eintraege).forEach { (wert, name) ->
                    DropdownMenuItem(
                        text = { Text((if (wert == gewaehlt) "✓ " else "    ") + name, maxLines = 1) },
                        onClick = { telefon.waehlen(art, wert); offen = false },
                    )
                }
            }
            if (ton) {
                abschnitt("MIKROFON", Geraeteart.MIKROFON, g.mikrofone.map { it.kennung to it.name }, g.mikrofonWunsch)
                abschnitt("LAUTSPRECHER", Geraeteart.LAUTSPRECHER, g.lautsprecher.map { it.kennung to it.name }, g.lautsprecherWunsch)
            } else {
                abschnitt("KAMERA", Geraeteart.KAMERA, g.kameras.map { it.name to it.name }, g.kameraWunsch)
            }
        }
    }
}
