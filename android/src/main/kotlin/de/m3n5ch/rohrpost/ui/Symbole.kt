package de.m3n5ch.rohrpost.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.m3n5ch.rohrpost.gestaltung.Symbolmasse

/** Farbe für [Zeichen], die statt einer festen Farbe den Verlauf der Hausfarben nimmt (Koralle nach Blau). */
val VERLAUF: Color = Color.Unspecified

/** Die Formen liegen seit dem Paket „PC-Design“ im gemeinsamen Modul `gestaltung`, damit Handy und PC dieselben Symbole zeichnen. */
typealias Symbolform = de.m3n5ch.rohrpost.gestaltung.Symbolform

/** Verlauf der Symbole: hell Koralle nach Blau, dunkel dieselben Töne heller. */
@Composable
fun verlauf(): Brush {
    val f = LocalFarben.current
    return Brush.linearGradient(listOf(f.verlaufVon, f.verlaufBis), start = Offset(3f, 3f), end = Offset(21f, 21f))
}

/**
 * Zeichnet ein Symbol aus [Symbolform]. [farbe] [VERLAUF] (der Normalfall) nimmt den Verlauf der Hausfarben, sonst
 * eine feste Farbe, etwa Weiß in den roten und grünen Anrufknöpfen. [drehung] in Grad um die Mitte (Auflegen).
 * Das Symbol trägt keine Beschreibung, die steht am Knopf oder im Text daneben.
 */
@Composable
fun Zeichen(form: Symbolform, farbe: Color = VERLAUF, groesse: Dp = 24.dp, drehung: Float = 0f, modifier: Modifier = Modifier) {
    val pfad = remember(form) { PathParser().parsePathString(form.pfad).toPath() }
    val flaeche = remember(form) { form.flaeche?.let { PathParser().parsePathString(it).toPath() } }
    // Stil „Ruhig“: Symbole sind einfarbig in Koralle, kein Verlauf mehr.
    val pinsel: Brush = SolidColor(if (farbe == VERLAUF) LocalFarben.current.koralle else farbe)
    Canvas(modifier.size(groesse)) {
        val e = size.width / 24f
        rotate(drehung) {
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
}

private val strich = Stroke(width = Symbolmasse.STRICH, cap = StrokeCap.Round, join = StrokeJoin.Round)

