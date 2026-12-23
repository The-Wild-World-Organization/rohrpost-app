package de.m3n5ch.rohrpost.desktop

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.m3n5ch.rohrpost.gestaltung.Farbsatz
import de.m3n5ch.rohrpost.gestaltung.Festwerte
import de.m3n5ch.rohrpost.gestaltung.Hausfarben
import de.m3n5ch.rohrpost.gestaltung.Rundungen
import de.m3n5ch.rohrpost.gestaltung.Schriftstufe
import de.m3n5ch.rohrpost.gestaltung.Schriftstufen

/**
 * Design „Ruhig“ am PC (docs/DESIGN.md, Abschnitt „PC“). Alle Werte kommen aus dem gemeinsamen Modul `gestaltung`,
 * dieselben wie in der Android-App. Ansichten nehmen Farben nur aus [LocalFarben], Schrift aus `MaterialTheme.typography`
 * und Rundungen aus [Rundung]. Außer hier steht in Ansichten kein `Color(0x…)` (`OberflaechenRegelnTest`).
 */
@Immutable
internal class Farben(val satz: Farbsatz) {
    val grund = Color(satz.grund)
    val karte = Color(satz.karte)
    val tinte = Color(satz.tinte)
    val leise = Color(satz.leise)
    val blau = Color(satz.blau)
    val aufBlau = Color(satz.aufBlau)
    val blauHell = Color(satz.blauHell)
    val bernstein = Color(satz.bernstein)
    val aufBernstein = Color(satz.aufBernstein)
    val bernsteinHell = Color(satz.bernsteinHell)
    val aufBernsteinHell = Color(satz.aufBernsteinHell)
    val koralle = Color(satz.koralle)
    val koralleHell = Color(satz.koralleHell)
    val linie = Color(satz.linie)
    val verlaufVon = Color(satz.verlaufVon)
    val verlaufBis = Color(satz.verlaufBis)
}

internal val helleFarben = Farben(Hausfarben.hell)
internal val dunkleFarben = Farben(Hausfarben.dunkel)
internal val LocalFarben = staticCompositionLocalOf { helleFarben }

/** Bildchen eines Menschen, fest nach dem Namen: Koralle, Blau oder Bernstein wie im Logo (wie am Handy). */
internal val bildchenFarben = Hausfarben.bildchen.map { (grund, schrift) -> Color(grund) to Color(schrift) }

/** Feste Farben, die in hell und dunkel gleich bleiben. */
internal object Festfarben {
    val annehmenGruen = Color(Festwerte.ANNEHMEN_GRUEN)
    val auflegenRot = Color(Festwerte.AUFLEGEN_ROT)
    val schiefer = Color(Festwerte.SCHIEFER)
    val schleier = Color(Festwerte.SCHLEIER)
    val weiss = Color.White
    val punktNeu = Color(Festwerte.PUNKT_NEU)
}

/** Skala der Rundungen, wie am Handy. */
internal object Rundung {
    val klein = Rundungen.KLEIN.dp
    val mittel = Rundungen.MITTEL.dp
    val gross = Rundungen.GROSS.dp
    val blatt = Rundungen.BLATT.dp
}

private const val NUNITO = "/schrift/nunito.ttf"

/** Nunito aus dem Programm selbst (kopiert aus der Android-App beim Bau), nie aus dem Netz (Regel 6). */
private val nunitoDaten: ByteArray? by lazy { Farben::class.java.getResourceAsStream(NUNITO)?.use { it.readBytes() } }

internal val Nunito: FontFamily by lazy {
    val daten = nunitoDaten ?: return@lazy FontFamily.SansSerif
    FontFamily(
        listOf(500, 600, 700, 800, 900).map { s ->
            Font("nunito-$s", daten, FontWeight(s), variationSettings = FontVariation.Settings(FontVariation.weight(s)))
        },
    )
}

/** Am PC etwas kleiner als am Handy (Maus statt Finger). Die Schriftgröße aus den Einstellungen kommt in [RohrpostThema] dazu. */
private fun stil(stufe: Schriftstufe) = TextStyle(
    fontFamily = Nunito,
    fontSize = (stufe.groesse * Schriftstufen.PC_FAKTOR).sp,
    lineHeight = (stufe.zeile * Schriftstufen.PC_FAKTOR).sp,
    fontWeight = FontWeight(stufe.staerke),
    fontFeatureSettings = "tnum",
)

private val schrift = Typography(
    headlineMedium = stil(Schriftstufen.headlineMedium),
    headlineSmall = stil(Schriftstufen.titleLarge),
    titleLarge = stil(Schriftstufen.titleLarge),
    titleMedium = stil(Schriftstufen.titleMedium),
    bodyLarge = stil(Schriftstufen.bodyLarge),
    bodyMedium = stil(Schriftstufen.bodyMedium),
    bodySmall = stil(Schriftstufen.bodySmall),
    labelLarge = stil(Schriftstufen.labelLarge),
    labelMedium = stil(Schriftstufen.labelMedium),
    labelSmall = stil(Schriftstufen.labelSmall),
)

private val formen = Shapes(
    small = RoundedCornerShape(Rundung.klein), medium = RoundedCornerShape(Rundung.mittel),
    large = RoundedCornerShape(Rundung.gross), extraLarge = RoundedCornerShape(Rundung.blatt),
)

/** Hell und dunkel folgen Windows. [groesse] wächst über die Dichte: Schrift, Knöpfe und Abstände zusammen, wie am Handy. */
@Composable
internal fun RohrpostThema(dunkel: Boolean = isSystemInDarkTheme(), groesse: Groesse = Groesse.MITTEL, inhalt: @Composable () -> Unit) {
    val f = if (dunkel) dunkleFarben else helleFarben
    val schema = (if (dunkel) darkColorScheme() else lightColorScheme()).copy(
        primary = f.blau, onPrimary = f.aufBlau, secondary = f.bernstein, onSecondary = f.aufBernstein,
        background = f.grund, onBackground = f.tinte, surface = f.grund, onSurface = f.tinte, surfaceContainer = f.karte,
        surfaceContainerHigh = f.karte, onSurfaceVariant = f.leise, outline = f.linie, error = f.koralle, onError = f.karte,
    )
    val dichte = LocalDensity.current
    CompositionLocalProvider(LocalFarben provides f, LocalDensity provides Density(dichte.density * groesse.faktor, dichte.fontScale)) {
        MaterialTheme(colorScheme = schema, typography = schrift, shapes = formen) {
            // Text ohne eigene Farbe nimmt Tinte, auch im dunklen Modus.
            CompositionLocalProvider(LocalContentColor provides f.tinte, content = inhalt)
        }
    }
}
