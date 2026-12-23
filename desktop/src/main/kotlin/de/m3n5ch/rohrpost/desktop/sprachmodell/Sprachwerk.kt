package de.m3n5ch.rohrpost.desktop.sprachmodell

import de.m3n5ch.rohrpost.kern.Ablage
import de.m3n5ch.rohrpost.kern.Beobachter
import de.m3n5ch.rohrpost.kern.Brieftraeger
import java.nio.file.Path

/**
 * Alles rund um Sprache zu Text für ein geöffnetes Konto: [dienst] (Modell und Programm) und [abschriften]. Das Modell
 * liegt unverschlüsselt in [ordner] (öffentliche Datei, nichts Persönliches), die Texte in der verschlüsselten Ablage.
 */
internal class Sprachwerk(private val b: Brieftraeger, ablage: Ablage, ordner: Path, log: (String, Any?) -> Unit) : AutoCloseable {
    val dienst = Sprachdienst(ablage, ordner, log = log)
    val abschriften = Abschriften(Kernquelle(b), ablage, dienst, log)
    private val beobachter = Beobachter { abschriften.anstossen() }

    // Endet Rohrpost, endet auch der Kindprozess, gleich auf welchem Weg.
    private val haken = Thread { dienst.close() }

    fun starten() {
        dienst.beiBereit = { abschriften.anstossen() }
        b.beobachten(beobachter)
        Runtime.getRuntime().addShutdownHook(haken)
        dienst.starten()
    }

    override fun close() {
        b.nichtMehrBeobachten(beobachter)
        abschriften.close()
        dienst.close()
        try {
            Runtime.getRuntime().removeShutdownHook(haken)
        } catch (_: IllegalStateException) {
            // Rohrpost endet gerade, der Haken läuft ohnehin.
        }
    }
}
