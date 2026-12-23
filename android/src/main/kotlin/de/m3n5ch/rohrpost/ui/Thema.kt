package de.m3n5ch.rohrpost.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.m3n5ch.rohrpost.R
import de.m3n5ch.rohrpost.gestaltung.Farbsatz
import de.m3n5ch.rohrpost.gestaltung.Festwerte
import de.m3n5ch.rohrpost.gestaltung.Hausfarben
import de.m3n5ch.rohrpost.gestaltung.Rundungen
import de.m3n5ch.rohrpost.gestaltung.Schriftstufe
import de.m3n5ch.rohrpost.gestaltung.Schriftstufen

/**
 * Hausfarben aus dem Logo (seit 07.12.2026, docs/DESIGN.md). Die Werte stehen seit dem Paket „PC-Design“ im Modul `gestaltung`: Leinen als Grund, Schiefer als Tinte, Rohrblau für
 * Knöpfe und Stand, Bernstein für eigene Nachrichten und Gruppen, Koralle für Verpasstes und Warnungen, dazu der
 * Verlauf der Symbole von Koralle nach Blau.
 */
@Immutable
class Farben(
    val grund: Color,
    val karte: Color,
    val tinte: Color,
    val leise: Color,
    val blau: Color,
    val aufBlau: Color,
    val bernstein: Color,
    val aufBernstein: Color,
    val bernsteinHell: Color,
    val aufBernsteinHell: Color,
    val koralle: Color,
    val koralleHell: Color,
    val linie: Color,
    val verlaufVon: Color,
    val verlaufBis: Color,
    /** Weicher Grund für die gewählte Stelle in der unteren Leiste. */
    val blauHell: Color,
)

/** Aus dem gemeinsamen Regelwerk (Modul `gestaltung`), damit Handy und PC dieselben Farben haben. */
private fun Farbsatz.alsFarben() = Farben(
    grund = Color(grund), karte = Color(karte), tinte = Color(tinte), leise = Color(leise),
    blau = Color(blau), aufBlau = Color(aufBlau), bernstein = Color(bernstein), aufBernstein = Color(aufBernstein),
    bernsteinHell = Color(bernsteinHell), aufBernsteinHell = Color(aufBernsteinHell), koralle = Color(koralle), koralleHell = Color(koralleHell),
    linie = Color(linie), verlaufVon = Color(verlaufVon), verlaufBis = Color(verlaufBis), blauHell = Color(blauHell),
)

val helleFarben = Hausfarben.hell.alsFarben()

val dunkleFarben = Hausfarben.dunkel.alsFarben()

/** Farben für das Bildchen eines Menschen, fest nach dem Namen gewählt: Koralle, Blau oder Bernstein wie im Logo. */
val bildchenFarben = Hausfarben.bildchen.map { (grund, schrift) -> Color(grund) to Color(schrift) }

val LocalFarben = staticCompositionLocalOf { helleFarben }

/** Nunito (SIL OFL 1.1, liegt in der App, nie aus dem Netz): runde Enden wie Rohre und Symbole. */
val Nunito = FontFamily(
    Font(R.font.nunito, FontWeight.Medium, variationSettings = FontVariation.Settings(FontVariation.weight(500))),
    Font(R.font.nunito, FontWeight.SemiBold, variationSettings = FontVariation.Settings(FontVariation.weight(600))),
    Font(R.font.nunito, FontWeight.Bold, variationSettings = FontVariation.Settings(FontVariation.weight(700))),
    Font(R.font.nunito, FontWeight.ExtraBold, variationSettings = FontVariation.Settings(FontVariation.weight(800))),
    Font(R.font.nunito, FontWeight.Black, variationSettings = FontVariation.Settings(FontVariation.weight(900))),
)

/**
 * Große Schrift wie im Klickentwurf für Mia, eine Stufe kräftiger als üblich: Fließtext 600, Titel und Knöpfe 800,
 * große Namen 900. Ziffern gleich breit (`tnum`), damit Uhrzeit und Anrufdauer nicht springen. Folgt der
 * Schriftgröße von Android. Seit 07.12.2026 skaliert [Groesse] alles zusammen, voreingestellt auf 90 %.
 */
private fun stil(stufe: Schriftstufe) = TextStyle(
    fontFamily = Nunito, fontSize = stufe.groesse.sp, lineHeight = stufe.zeile.sp, fontWeight = FontWeight(stufe.staerke), fontFeatureSettings = "tnum",
)

private val schrift = Typography(
    headlineMedium = stil(Schriftstufen.headlineMedium),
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

@Composable
fun RohrpostThema(dunkel: Boolean = isSystemInDarkTheme(), groesse: Groesse = Groesse.STANDARD, inhalt: @Composable () -> Unit) {
    val f = if (dunkel) dunkleFarben else helleFarben
    val schema = if (dunkel) {
        darkColorScheme(
            primary = f.blau, onPrimary = f.aufBlau, secondary = f.bernstein, onSecondary = f.aufBernstein, background = f.grund, onBackground = f.tinte,
            surface = f.grund, onSurface = f.tinte, surfaceContainer = f.karte, onSurfaceVariant = f.leise,
            outline = f.linie, error = f.koralle, onError = f.karte,
        )
    } else {
        lightColorScheme(
            primary = f.blau, onPrimary = f.aufBlau, secondary = f.bernstein, onSecondary = f.aufBernstein, background = f.grund, onBackground = f.tinte,
            surface = f.grund, onSurface = f.tinte, surfaceContainer = f.karte, onSurfaceVariant = f.leise,
            outline = f.linie, error = f.koralle, onError = f.karte,
        )
    }
    CompositionLocalProvider(LocalFarben provides f) {
        MaterialTheme(colorScheme = schema, typography = schrift, shapes = formen) { MitGroesse(groesse, inhalt) }
    }
}

/** Skala der Rundungen (Entscheidung 17.12.2026, vorher 10 bis 20 dp in Einzelwerten). Ansichten nehmen nur diese Werte. */
object Rundung {
    val klein = Rundungen.KLEIN.dp
    val mittel = Rundungen.MITTEL.dp
    val gross = Rundungen.GROSS.dp
    val blatt = Rundungen.BLATT.dp
}

/**
 * Feste Farben, die in hell und dunkel gleich bleiben. Außer hier steht in Ansichten kein `Color(0x…)` (`OberflaechenRegelnTest`).
 */
object Festfarben {
    /** Grün für „Annehmen“, Rot für „Ablehnen“ und „Auflegen“: so kennt es jeder vom Telefon. */
    val annehmenGruen = Color(Festwerte.ANNEHMEN_GRUEN)
    val auflegenRot = Color(Festwerte.AUFLEGEN_ROT)

    /** Grund der runden Flächen, bevor ein Bild da ist: Schiefer wie das App-Symbol, hell und dunkel gleich. */
    val schiefer = Color(Festwerte.SCHIEFER)

    /** Dunkler Grund für Schrift auf Bildern. */
    val schleier = Color(Festwerte.SCHLEIER)

    val bernsteinVerlauf = Festwerte.bernsteinVerlauf.map { Color(it) }

    val punktNeu = Color(Festwerte.PUNKT_NEU)

    /** Farben der Kachelköpfe, je Projekt fest nach dem Namen. Weiße Schrift darauf (Kontrast mindestens 4,5:1), 30 Farben für bis zu 30 Projekte. */
    val kopfFarben = Festwerte.kopfFarben.map { Color(it) }
}
