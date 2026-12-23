package de.m3n5ch.rohrpost.gestaltung

/**
 * Hausfarben aus dem Logo (seit 07.12.2026, Stil „Ruhig“ seit 17.12.2026): Leinen als Grund, Schiefer als Tinte,
 * Rohrblau für Knöpfe und Stand, Bernstein für eigene Nachrichten und Gruppen, Koralle für Symbole, Senden,
 * Verpasstes und Warnungen. Werte als ARGB, die Tabelle in docs/DESIGN.md muss dazu passen (Test im Modul `desktop`).
 */
class Farbsatz(
    val grund: Long,
    val karte: Long,
    val tinte: Long,
    val leise: Long,
    val blau: Long,
    val aufBlau: Long,
    val bernstein: Long,
    val aufBernstein: Long,
    val bernsteinHell: Long,
    val aufBernsteinHell: Long,
    val koralle: Long,
    val koralleHell: Long,
    val linie: Long,
    val verlaufVon: Long,
    val verlaufBis: Long,
    /** Weicher Grund für die gewählte Stelle in der Leiste (Handy unten, PC links). */
    val blauHell: Long,
)

object Hausfarben {
    val hell = Farbsatz(
        grund = 0xFFF7F6F3, karte = 0xFFFFFFFF, tinte = 0xFF232832, leise = 0xFF5A606B,
        blau = 0xFF2D6E9E, aufBlau = 0xFFFFFFFF, bernstein = 0xFFE89A3C, aufBernstein = 0xFF2A1D00,
        bernsteinHell = 0xFFFFE3AE, aufBernsteinHell = 0xFF2A1D00, koralle = 0xFFB8423A, koralleHell = 0xFFFFE4DF,
        linie = 0xFFE1DED7, verlaufVon = 0xFFD9574C, verlaufBis = 0xFF3B84B8, blauHell = 0xFFDCEBF5,
    )

    val dunkel = Farbsatz(
        grund = 0xFF1B1F26, karte = 0xFF262B34, tinte = 0xFFECEDEF, leise = 0xFFB4B9C2,
        blau = 0xFF8CCBF0, aufBlau = 0xFF0B2A40, bernstein = 0xFFF2A640, aufBernstein = 0xFF2A1D00,
        bernsteinHell = 0xFF5C4517, aufBernsteinHell = 0xFFFFE6B8, koralle = 0xFFFF8C7F, koralleHell = 0xFF4A2420,
        linie = 0xFF383E49, verlaufVon = 0xFFFF8C7F, verlaufBis = 0xFF7CC4F0, blauHell = 0xFF24465C,
    )

    /** Bildchen eines Menschen, fest nach dem Namen: Koralle, Blau oder Bernstein wie im Logo (Grund to Schrift). */
    val bildchen: List<Pair<Long, Long>> = listOf(0xFFC9473E to 0xFFFFFFFF, 0xFF3B84B8 to 0xFFFFFFFF, 0xFFE89A3C to 0xFF2A1D00)
}

/** Farben, die in hell und dunkel gleich bleiben. */
object Festwerte {
    /** Grün für „Annehmen“, Rot für „Ablehnen“ und „Auflegen“: so kennt es jeder vom Telefon. */
    const val ANNEHMEN_GRUEN = 0xFF1E7A46
    const val AUFLEGEN_ROT = 0xFFB3261E

    /** Grund der runden Flächen, bevor ein Bild da ist, und des Anrufschirms: Schiefer wie das App-Symbol. */
    const val SCHIEFER = 0xFF343A46

    /** Dunkler Grund für Schrift auf Bildern. */
    const val SCHLEIER = 0xCC232832

    val bernsteinVerlauf: List<Long> = listOf(0xFFF7C163, 0xFFE89A3C)

    const val PUNKT_NEU = 0xFF2E7D4F

    /** Farben der Kachelköpfe in den Neuigkeiten, je Projekt fest nach dem Namen, weiße Schrift (mindestens 4,5:1). */
    val kopfFarben: List<Long> = listOf(
        0xFF2D6E9E, 0xFF2E7D4F, 0xFFA8641A, 0xFF6A4FA0, 0xFF1F7A7A, 0xFFB8423A, 0xFF1212DE, 0xFFBD0FBD,
        0xFF9C0D62, 0xFF603824, 0xFF0A0A7B, 0xFFDE1212, 0xFF686D17, 0xFF1256DE, 0xFF0A7B0A, 0xFF602444,
        0xFF243060, 0xFF730A7B, 0xFF732AC6, 0xFF7B0A28, 0xFF7B300A, 0xFFBD0F49, 0xFFBD490F, 0xFF245060,
        0xFF0F60BD, 0xFF0A287B, 0xFF7A612E, 0xFFAE425F, 0xFF502460, 0xFFBD0F8E,
    )
}

/** Skala der Rundungen in dp (Entscheidung 17.12.2026). Ansichten nehmen nur diese Werte, große runde Knöpfe als Kreis. */
object Rundungen {
    const val KLEIN = 12
    const val MITTEL = 16
    const val GROSS = 20
    const val BLATT = 28
}

/** Abstände in dp: Karten und Seiten atmen gleich auf Handy und PC. */
object Abstaende {
    const val KNAPP = 4
    const val KLEIN = 8
    const val MITTEL = 12
    const val GROSS = 16
    const val SEITE = 22
}

/** Eine Schriftstufe: Größe und Zeilenhöhe in sp, Stärke der Nunito (100 bis 1000). */
class Schriftstufe(val groesse: Int, val zeile: Int, val staerke: Int)

/**
 * Schriftstufen, groß wie im Klickentwurf für Mia und eine Stufe kräftiger als üblich: Fließtext 600, Titel und
 * Knöpfe 800, große Namen 900. Ziffern gleich breit (`tnum`). Namen wie die Rollen von Material 3.
 */
object Schriftstufen {
    val headlineMedium = Schriftstufe(30, 36, 900)
    val titleLarge = Schriftstufe(24, 30, 800)
    val titleMedium = Schriftstufe(20, 26, 800)
    val bodyLarge = Schriftstufe(19, 26, 600)
    val bodyMedium = Schriftstufe(16, 22, 600)
    val bodySmall = Schriftstufe(14, 19, 600)
    val labelLarge = Schriftstufe(19, 24, 800)
    val labelMedium = Schriftstufe(13, 16, 700)
    val labelSmall = Schriftstufe(12, 16, 700)

    /** Am PC ist alles etwas kleiner (Maus statt Finger, näher am Bildschirm). Die Schriftgröße aus den Einstellungen wirkt zusätzlich. */
    const val PC_FAKTOR = 0.86f
}

/** Maße, die nur am PC gelten (breites Fenster, Maus, Tastatur). */
object PcMasse {
    /** Senkrechte Leiste links, wie die untere Leiste am Handy. */
    const val LEISTE = 88

    /** Spalte mit Chats, Personen oder Neuigkeiten. */
    const val LISTE = 340

    /** Nachrichten und Einstellungen werden nie breiter, sie stehen mittig. */
    const val INHALT_MAX = 680

    /** Darunter nur eine Spalte wie am Handy. */
    const val EINSPALTIG_UNTER = 900
}

/** Symbole „Modern Line“: Strichstärke auf einem Raster von 24 Einheiten, runde Enden und Ecken. */
object Symbolmasse {
    const val RASTER = 24f
    const val STRICH = 2.3f
}
