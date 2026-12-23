package de.m3n5ch.rohrpost.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.m3n5ch.rohrpost.gestaltung.PcMasse
import de.m3n5ch.rohrpost.gestaltung.Symbolform
import de.m3n5ch.rohrpost.gestaltung.Symbolmasse

private val strich = Stroke(width = Symbolmasse.STRICH, cap = StrokeCap.Round, join = StrokeJoin.Round)

/** Ein Symbol „Modern Line“, dieselben Pfade wie am Handy (Modul `gestaltung`). Ohne [farbe] in Koralle. */
@Composable
internal fun Zeichen(form: Symbolform, farbe: Color = Color.Unspecified, groesse: Dp = 22.dp, modifier: Modifier = Modifier) {
    val pfad = remember(form) { PathParser().parsePathString(form.pfad).toPath() }
    val flaeche = remember(form) { form.flaeche?.let { PathParser().parsePathString(it).toPath() } }
    val pinsel = SolidColor(if (farbe == Color.Unspecified) LocalFarben.current.koralle else farbe)
    Canvas(modifier.size(groesse)) {
        val e = size.width / Symbolmasse.RASTER
        withTransform({ scale(e, e, pivot = Offset.Zero) }) {
            if (flaeche != null) {
                drawPath(flaeche, pinsel)
                drawPath(pfad, Color.White, style = strich)
            } else {
                drawPath(pfad, pinsel, style = strich)
            }
        }
    }
}

/** Maus darüber: Hand als Zeiger, damit man sieht, dass sich etwas anklicken lässt. */
internal fun Modifier.klickbar(beschreibung: String? = null, aktion: () -> Unit): Modifier =
    pointerHoverIcon(PointerIcon.Hand).clickable(onClickLabel = beschreibung, onClick = aktion)

/**
 * Karte im Stil „Ruhig, weich“: weiß, Rundung groß, weicher Schatten (nur hell). Beim Überfahren mit der Maus hebt sie
 * sich leicht an, [gewaehlt] bekommt einen blauen Rand.
 */
@Composable
internal fun Karte(modifier: Modifier = Modifier, gewaehlt: Boolean = false, aktion: (() -> Unit)? = null, inhalt: @Composable RowScope.() -> Unit) {
    val f = LocalFarben.current
    val quelle = remember { MutableInteractionSource() }
    val ueber by quelle.collectIsHoveredAsState()
    val form = RoundedCornerShape(Rundung.gross)
    val hell = f === helleFarben
    var m = modifier
        .shadow(if (!hell) 0.dp else if (ueber && aktion != null) 6.dp else 2.dp, form, clip = false)
        .clip(form)
        .background(f.karte)
        .hoverable(quelle)
    if (gewaehlt) m = m.border(2.dp, f.blau, form)
    if (aktion != null) m = m.klickbar(aktion = aktion)
    Row(m.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp), content = inhalt)
}

/** Rundes Bildchen mit dem Anfangsbuchstaben, Farbe fest nach dem Namen. Gruppen sind Vierecke mit runden Ecken. */
@Composable
internal fun Bildchen(name: String, gruppe: Boolean = false, groesse: Dp = 42.dp) {
    val f = LocalFarben.current
    // Dieselbe Wahl wie am Handy, damit jeder auf beiden Geräten dieselbe Farbe hat. Gruppen immer in Bernstein.
    val (grund, schrift) = if (gruppe) f.bernstein to f.aufBernstein else bildchenFarben[Math.floorMod(name.trim().lowercase().hashCode(), bildchenFarben.size)]
    val form = if (gruppe) RoundedCornerShape(Rundung.klein) else CircleShape
    Box(Modifier.size(groesse).clip(form).background(grund), contentAlignment = Alignment.Center) {
        Text(name.trim().take(1).uppercase().ifEmpty { "?" }, color = schrift, style = MaterialTheme.typography.titleMedium)
    }
}

/** Zahl ungelesener Nachrichten, Rohrblau. */
@Composable
internal fun Zahl(n: Int, stumm: Boolean = false) {
    val f = LocalFarben.current
    // Stumme Gespräche zählen grau, wie am Handy.
    Box(Modifier.clip(RoundedCornerShape(Rundung.klein)).background(if (stumm) f.leise else f.blau).padding(horizontal = 8.dp, vertical = 1.dp)) {
        Text(if (n > 99) "99+" else n.toString(), color = if (stumm) f.karte else f.aufBlau, style = MaterialTheme.typography.labelMedium)
    }
}

/** Kleiner Symbolknopf (Kopfzeile, Eingabe). Hintergrund erst beim Überfahren. */
@Composable
internal fun Symbolknopf(form: Symbolform, beschreibung: String, farbe: Color = Color.Unspecified, aktiv: Boolean = true, aktion: () -> Unit) {
    val f = LocalFarben.current
    val quelle = remember { MutableInteractionSource() }
    val ueber by quelle.collectIsHoveredAsState()
    Box(
        Modifier.size(40.dp).clip(RoundedCornerShape(Rundung.klein)).background(if (ueber && aktiv) f.blauHell else Color.Transparent)
            .hoverable(quelle).let { if (aktiv) it.klickbar(beschreibung, aktion) else it.alpha(0.38f) },
        contentAlignment = Alignment.Center,
    ) { Zeichen(form, farbe) }
}

/** Senden: Strichpfeil nach oben, Koralle im Quadrat mit Rundung groß, leer grau (wie am Handy, nie ein Papierflieger). */
@Composable
internal fun Sendeknopf(bereit: Boolean, beschreibung: String = "Senden", aktion: () -> Unit) {
    val f = LocalFarben.current
    Box(
        Modifier.size(46.dp).clip(RoundedCornerShape(Rundung.gross)).background(if (bereit) f.koralle else f.linie).klickbar(beschreibung, aktion),
        contentAlignment = Alignment.Center,
    ) { Zeichen(Symbolform.SENDEN, if (bereit) f.karte else f.leise) }
}

/** Hauptknopf „Ruhig“: weiße Karte, weicher Schatten, Schrift in Koralle, Symbol davor. */
@Composable
internal fun Hauptknopf(text: String, zeichen: Symbolform? = null, aktion: () -> Unit) {
    val f = LocalFarben.current
    Karte(aktion = aktion) {
        zeichen?.let { Zeichen(it) }
        Text(text, color = f.koralle, style = MaterialTheme.typography.labelLarge)
    }
}

/** Nebenknopf „Ruhig“: weiße Karte mit leiser Schrift. */
@Composable
internal fun Nebenknopf(text: String, zeichen: Symbolform? = null, aktion: () -> Unit) {
    val f = LocalFarben.current
    Karte(aktion = aktion) {
        zeichen?.let { Zeichen(it, f.leise) }
        Text(text, color = f.leise, style = MaterialTheme.typography.labelLarge)
    }
}

/** Hinweis über der Liste (Kein Netz, Übertragung vom Handy): Koralle hell für Warnungen, sonst Blau hell. */
@Composable
internal fun Hinweis(text: String, warnung: Boolean = false) {
    val f = LocalFarben.current
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(Rundung.mittel)).background(if (warnung) f.koralleHell else f.blauHell).padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Zeichen(if (warnung) Symbolform.KEIN_INTERNET else Symbolform.INFO, if (warnung) f.koralle else f.blau, 18.dp)
        Text(text, style = MaterialTheme.typography.bodySmall, color = f.tinte)
    }
}

/** Eine Stelle der Leiste links, wie die untere Leiste am Handy: Symbol im weichen Feld, Name darunter, Zahl oben rechts. */
@Composable
internal fun Leistenstelle(form: Symbolform, name: String, gewaehlt: Boolean, zahl: Int = 0, aktion: () -> Unit) {
    val f = LocalFarben.current
    val farbe = if (gewaehlt) f.blau else f.leise
    Column(Modifier.width(76.dp).clip(RoundedCornerShape(Rundung.mittel)).klickbar(name, aktion).padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box {
            Box(Modifier.size(52.dp, 30.dp).clip(RoundedCornerShape(Rundung.mittel)).background(if (gewaehlt) f.blauHell else Color.Transparent), contentAlignment = Alignment.Center) {
                Zeichen(form, farbe, 20.dp)
            }
            if (zahl > 0) Box(Modifier.align(Alignment.TopEnd)) { Zahl(zahl) }
        }
        Text(name, color = farbe, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Runder Neu-Knopf mit dem Verlauf der Hausfarben (Koralle nach Blau), oben in der Leiste. */
@Composable
internal fun Neuknopf(beschreibung: String, aktion: () -> Unit) {
    val f = LocalFarben.current
    Box(
        Modifier.size(54.dp).shadow(4.dp, RoundedCornerShape(Rundung.gross)).clip(RoundedCornerShape(Rundung.gross))
            .background(Brush.linearGradient(listOf(f.verlaufVon, f.verlaufBis))).klickbar(beschreibung, aktion),
        contentAlignment = Alignment.Center,
    ) { Zeichen(Symbolform.PLUS, Festfarben.weiss, 24.dp) }
}

/** Die senkrechte Leiste links (Variante B): Neu-Knopf, Stellen, unten [unten]. */
@Composable
internal fun Leiste(neu: () -> Unit, stellen: @Composable () -> Unit, unten: @Composable () -> Unit) {
    val f = LocalFarben.current
    Row(Modifier.fillMaxHeight()) {
        Column(Modifier.width(PcMasse.LEISTE.dp).fillMaxHeight().padding(vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Neuknopf("Neuer Kontakt", neu)
            Box(Modifier.height(6.dp))
            stellen()
            Box(Modifier.weight(1f))
            unten()
        }
        Box(Modifier.width(1.dp).fillMaxHeight().background(f.linie))
    }
}

/** Blase einer Nachricht: eigene in Bernstein hell rechts, andere als weiße Karte links. Ecke zum Absender hin kleiner. */
@Composable
internal fun Blase(eigen: Boolean, modifier: Modifier = Modifier, inhalt: @Composable () -> Unit) {
    val f = LocalFarben.current
    val g = Rundung.gross
    val form = if (eigen) RoundedCornerShape(g, g, 6.dp, g) else RoundedCornerShape(g, g, g, 6.dp)
    val hell = f === helleFarben
    Box(
        modifier.shadow(if (hell && !eigen) 1.dp else 0.dp, form, clip = false).clip(form)
            .background(if (eigen) f.bernsteinHell else f.karte).padding(horizontal = 14.dp, vertical = 9.dp),
    ) { inhalt() }
}

/** Trennlinie in der Farbe Linie. */
@Composable
internal fun Trenner(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(LocalFarben.current.linie))
}
