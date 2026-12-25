package de.m3n5ch.rohrpost.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import de.m3n5ch.rohrpost.desktop.galerie.Galerieproblem
import de.m3n5ch.rohrpost.desktop.sprachmodell.Diktatstand
import de.m3n5ch.rohrpost.desktop.sprachmodell.Diktatzeile
import de.m3n5ch.rohrpost.desktop.sprachmodell.Modellinhalt
import de.m3n5ch.rohrpost.desktop.sprachmodell.Modellstand
import de.m3n5ch.rohrpost.gestaltung.PcMasse
import de.m3n5ch.rohrpost.gestaltung.Symbolform
import de.m3n5ch.rohrpost.kern.Feedeintrag
import de.m3n5ch.rohrpost.kern.Neuigkeiten
import de.m3n5ch.rohrpost.kern.Zustand
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Zeichnet die Bausteine „Ruhig“ ohne Fenster in ein Bild (build/vorschau/), hell und dunkel. Prüft, dass Thema,
 * Schrift und Symbole sich zeichnen lassen. Die Bilder dienen als Vorschau für Änderungen am Design, mit erfundenen Namen.
 */
class VorschauTest {
    @Composable
    private fun Muster() {
        val f = LocalFarben.current
        Row(Modifier.fillMaxSize().background(f.grund)) {
            Leiste(neu = {}, stellen = { Leistenstelle(Symbolform.CHATS, "Chats", gewaehlt = true, zahl = 2) {} }, unten = {
                Leistenstelle(Symbolform.DATEI, "Log öffnen", gewaehlt = false) {}
                Leistenstelle(Symbolform.UMDREHEN, "Neu laden", gewaehlt = false) {}
            })
            Column(Modifier.width(PcMasse.LISTE.dp).fillMaxHeight().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Chats", style = MaterialTheme.typography.headlineMedium)
                Hinweis("Kein Netz, ich versuche es weiter.", warnung = true)
                listOf(Triple("Anna Beispiel", "Du: Bin gleich da", 3), Triple("Familie", "Foto", 0), Triple("Bernd", "Danke, bis Montag", 1)).forEachIndexed { i, (n, v, z) ->
                    Karte(Modifier.fillMaxWidth(), gewaehlt = i == 0, aktion = {}) {
                        Bildchen(n, gruppe = i == 1)
                        Column(Modifier.weight(1f)) {
                            Text(n, style = MaterialTheme.typography.titleMedium)
                            Text(v, style = MaterialTheme.typography.bodySmall, color = f.leise)
                        }
                        if (z > 0) Zahl(z)
                    }
                }
            }
            Box(Modifier.width(1.dp).fillMaxHeight().background(f.linie))
            Column(Modifier.weight(1f).fillMaxHeight().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Bildchen("Anna Beispiel", groesse = 38.dp)
                    Text("Anna Beispiel", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    Symbolknopf(Symbolform.HOERER, "Anrufen") {}
                }
                Trenner()
                Blase(eigen = false) { Text("Hast du die Fotos schon gesehen?", style = MaterialTheme.typography.bodyLarge) }
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                    Blase(eigen = true) { Text("Ja, sehr schön! Bin gleich da.", style = MaterialTheme.typography.bodyLarge, color = f.aufBernsteinHell) }
                }
                Box(Modifier.weight(1f))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Hauptknopf("QR-Code anzeigen", Symbolform.QR_ZEIGEN) {}
                    Nebenknopf("Abbrechen") {}
                    Box(Modifier.weight(1f))
                    Sendeknopf(true) {}
                }
            }
        }
    }

    /** Paket „Abschrift und Diktieren“: das Einrichten in jedem Stand und die Zeile über dem Schreibfeld. */
    @Composable
    private fun Sprachmuster() {
        Column(Modifier.fillMaxSize().background(LocalFarben.current.grund).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            for (s in listOf(Modellstand.Fehlt, Modellstand.Laedt(200_000_000), Modellstand.Laedt(200_000_000, wartet = true), Modellstand.Bereit, Modellstand.Gescheitert("PLATZ"))) {
                Karte { Modellinhalt(s) }
            }
            Diktatzeile(Diktatstand.Hoert(0.6f, 7_000), "") {}
            Diktatzeile(Diktatstand.Schreibt, "") {}
            Diktatzeile(Diktatstand.Ruhe, "Kein Mikrofon gefunden. Bitte eins anschließen.") {}
        }
    }

    /** Paket „Einstellungen am PC“: Leiste mit allen Stellen, daneben die Seite. */
    @Composable
    private fun Seitenmuster(stelle: String, seite: @Composable () -> Unit) {
        Row(Modifier.fillMaxSize().background(LocalFarben.current.grund)) {
            Leiste(neu = {}, stellen = {
                Leistenstelle(Symbolform.CHATS, "Chats", gewaehlt = false) {}
                Leistenstelle(Symbolform.GRUPPE, "Personen", gewaehlt = stelle == "Personen") {}
                Leistenstelle(Symbolform.NEUIGKEITEN, "Neuigkeiten", gewaehlt = stelle == "Neuigkeiten", zahl = 2) {}
            }, unten = { Leistenstelle(Symbolform.EINSTELLUNGEN, "Einstellungen", gewaehlt = stelle == "Einstellungen") {} })
            Box(Modifier.weight(1f)) { seite() }
        }
    }

    private fun einstellungen(groesse: Groesse, problem: Galerieproblem? = null) = Einstellungsstand(
        groesse, lesebestaetigungen = true, linkvorschau = true, galerie = problem != null, galerieproblem = problem, sprachmodell = "Eingerichtet",
        neuigkeiten = true, projekte = listOf("Alpha", "Beta"), ausgeblendet = setOf("Beta"), nichtGespeichert = false,
        ueber = listOf("Fassung" to "0.1 (abc1234)", "Name dieses PCs" to "Beispiel-PC", "Server" to "https://rohrpost.example"),
    )

    private val feed = Neuigkeiten(
        listOf(
            Feedeintrag(3, "Alpha", "1.3", "Schneller Start", "2026-12-22T09:00:00Z", listOf("Die App startet sofort."), listOf("Größere Knöpfe."), listOf("Kein Absturz beim Drehen.", "Töne sind wieder da.", "Die Uhr geht richtig.", "Noch eine Zeile mehr.")),
            Feedeintrag(2, "Beta", "0.9", "", "2026-12-21T09:00:00Z", listOf("Erste Fassung."), emptyList(), emptyList()),
        ),
        listOf("Alpha", "Beta"),
    )

    private fun zeichnen(dunkel: Boolean, name: String = "bausteine", groesse: Groesse = Groesse.MITTEL, hoehe: Int = 760, muster: @Composable () -> Unit = { Muster() }): File = aufDemAwtFaden {
        val szene = ImageComposeScene(1100, hoehe, Density(1f)) { RohrpostThema(dunkel = dunkel, groesse = groesse) { muster() } }
        try {
            // Gemessene Höhen und Einblendungen wirken erst in späteren Bildern.
            repeat(3) { szene.render(it * 500_000_000L) }
            val bild = szene.render(2_000_000_000L)
            val datei = File("build/vorschau/$name-${if (dunkel) "dunkel" else "hell"}.png").apply { parentFile.mkdirs() }
            datei.writeBytes(requireNotNull(bild.encodeToData(EncodedImageFormat.PNG)).bytes)
            datei
        } finally {
            szene.close()
        }
    }

    @Test
    fun bausteineLassenSichZeichnen() {
        for (dunkel in listOf(false, true)) assertTrue(zeichnen(dunkel).length() > 10_000)
    }

    @Test
    fun abschriftUndDiktierenLassenSichZeichnen() {
        for (dunkel in listOf(false, true)) assertTrue(zeichnen(dunkel, "sprachmodell") { Sprachmuster() }.length() > 10_000)
    }

    @Test
    fun einstellungenLassenSichZeichnen() {
        for (dunkel in listOf(false, true)) {
            assertTrue(zeichnen(dunkel, "einstellungen", hoehe = 1500) { Seitenmuster("Einstellungen") { Einstellungsansicht(einstellungen(Groesse.MITTEL), Einstellungstaten()) } }.length() > 10_000)
        }
        val gross = zeichnen(false, "einstellungen-gross", Groesse.SEHR_GROSS, 1500) {
            Seitenmuster("Einstellungen") { Einstellungsansicht(einstellungen(Groesse.SEHR_GROSS, Galerieproblem.SCHREIBEN), Einstellungstaten()) }
        }
        assertTrue(gross.length() > 10_000)
        assertTrue(zeichnen(false, "abmelden", Groesse.SEHR_GROSS) { AbmeldenDialog(false, "Kein Netz. Zum Abmelden muss der Server erreichbar sein.", {}, {}) }.length() > 1_000)
    }

    @Test
    fun neuigkeitenLassenSichZeichnen() {
        for (dunkel in listOf(false, true)) {
            assertTrue(zeichnen(dunkel, "neuigkeiten") { Seitenmuster("Neuigkeiten") { NeuigkeitenAnsicht(feed, emptySet(), laedt = false, fehler = false) {} } }.length() > 10_000)
        }
    }

    /** Paket „Personen am PC“, mit erfundenen Namen und einem erfundenen Code. */
    @Test
    fun personenUndKontakteLassenSichZeichnen() {
        val gruppen = listOf(Gruppenmitglieder("g1", "Wandergruppe", setOf("2", "4")), Gruppenmitglieder("g2", "Ausflug", setOf("2")))
        val menschen = listOf("2" to "Anna Beispiel", "3" to "Ärmel", "4" to "Bernd", "5" to "Clara", "6" to "Dora", "7" to "Emil", "8" to "Frieda", "9" to "3 Tannen", "10" to "")
        val personen = Personen.liste(menschen, gruppen, "1") { it == "4" }
        val taten = Personentaten(anrufen = { _, _ -> })
        val code = EigenerCode("Anna Beispiel", "rohrpost:" + "Beispiel_".repeat(20), "https://post.example.org/kontakt#" + "Beispiel_".repeat(20))
        for (dunkel in listOf(false, true)) {
            assertTrue(zeichnen(dunkel, "personen") { Seitenmuster("Personen") { Personenansicht(personen, "2", "", taten) } }.length() > 10_000)
            assertTrue(zeichnen(dunkel, "kontaktcode", hoehe = 900) { KontaktDialog(code, true, "", null, "", false, {}, {}, {}, {}) }.length() > 1_000)
            assertTrue(zeichnen(dunkel, "kontaktkarten", hoehe = 900) { Kontaktmuster() }.length() > 10_000)
        }
        assertTrue(zeichnen(false, "personen-leer") { Seitenmuster("Personen") { Personenansicht(emptyList(), null, "", taten) } }.length() > 5_000)
        assertTrue(zeichnen(false, "personen-gross", Groesse.SEHR_GROSS) { Seitenmuster("Personen") { Personenansicht(personen, "4", "Der Name ließ sich nicht speichern.", taten) } }.length() > 10_000)
        assertTrue(zeichnen(false, "kontaktcode-wartet") { KontaktDialog(null, false, "Quatsch", null, Kontaktfehler.KEINER.satz, false, {}, {}, {}, {}) }.length() > 1_000)
        assertTrue(zeichnen(false, "kontakt-teilen") { KontaktTeilenDialog("Clara", personen.take(3), {}, {}) }.length() > 1_000)
        assertTrue(zeichnen(false, "person-umbenennen") { NamensDialog("Bernd", {}, {}) }.length() > 1_000)
    }

    @Composable
    private fun Kontaktmuster() {
        Column(Modifier.fillMaxSize().background(LocalFarben.current.grund).padding(24.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            for (lage in listOf(Kontaktlage.FRAGE_OFFEN, Kontaktlage.GEFRAGT, Kontaktlage.HINZUFUEGEN, Kontaktlage.SCHON_DA, Kontaktlage.KEINE_ANTWORT)) {
                Kontaktinhalt(lage == Kontaktlage.FRAGE_OFFEN, "Anna Beispiel", "Clara", lage, MaterialTheme.colorScheme.onSurface, Kontakttaten())
            }
        }
    }

    /** Paket „Gruppen am PC“, mit erfundenen Namen. */
    @Test
    fun gruppenLassenSichZeichnen() {
        val namen = mapOf("1" to "Clara", "2" to "Anna Beispiel", "3" to "Bernd", "4" to "Dora")
        fun blick(ich: String, aktiv: Boolean = true) = gruppenblick("g", "Wandergruppe", listOf("1", "2", "3"), "2", listOf("2", "1"), aktiv, ich) { namen.getValue(it) }
        val wahl = listOf(
            Wahlmensch("2", "Anna Beispiel", ersteller = true, dabei = true), Wahlmensch("3", "Bernd", dabei = true),
            Wahlmensch("4", "Dora"), Wahlmensch("5", "Emil", gesperrt = true),
        )
        for (dunkel in listOf(false, true)) {
            assertTrue(zeichnen(dunkel, "gruppe") { GruppeInfoDialog(blick("1"), false, false, {}, {}, {}) }.length() > 1_000)
            assertTrue(zeichnen(dunkel, "gruppe-aendern") { GruppeAendernDialog("Wandergruppe", wahl, setOf("2"), false, false, { _, _, _ -> }, {}) }.length() > 1_000)
            assertTrue(zeichnen(dunkel, "gruppe-einladung", hoehe = 900) { Einladungsmuster() }.length() > 10_000)
        }
        assertTrue(zeichnen(false, "gruppe-weg") { GruppeInfoDialog(blick("3", aktiv = false), false, false, {}, {}, {}) }.length() > 1_000)
        assertTrue(zeichnen(false, "gruppe-gross", Groesse.SEHR_GROSS) { GruppeInfoDialog(blick("1"), false, true, {}, {}, {}) }.length() > 1_000)
        assertTrue(zeichnen(false, "gruppe-aendern-gross", Groesse.SEHR_GROSS) { GruppeAendernDialog("Wandergruppe", wahl, setOf("2"), false, true, { _, _, _ -> }, {}) }.length() > 1_000)
    }

    @Composable
    private fun Einladungsmuster() {
        Column(Modifier.fillMaxSize().background(LocalFarben.current.grund).padding(24.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            for (lage in listOf(Kontaktlage.FRAGE_OFFEN, Kontaktlage.FRAGE_JA, Kontaktlage.GEFRAGT, Kontaktlage.ABGELEHNT)) {
                Blase(eigen = lage == Kontaktlage.GEFRAGT || lage == Kontaktlage.ABGELEHNT) {
                    Einladungsinhalt("Wandergruppe\nAnna Beispiel\nBernd", "Clara", lage, MaterialTheme.colorScheme.onSurface) {}
                }
            }
            Hinweiszeile("Anna Beispiel hat Bernd hinzugefügt.")
            Hinweis(NICHT_MEHR_DABEI)
        }
    }

    /** Paket „Stand am PC“: jeder Stand neben der Uhrzeit, die Warnungen und das Fenster mit den Namen. */
    @Test
    fun zustellstandLaesstSichZeichnen() {
        val haken = listOf(Mitgliedsstand("Mia", Zustand.GELESEN), Mitgliedsstand("Alex", Zustand.GELESEN), Mitgliedsstand("Bernd", Zustand.ANGEKOMMEN), Mitgliedsstand("Clara", Zustand.GESENDET), Mitgliedsstand("Dora", Zustand.NICHT_GESENDET))
        for (dunkel in listOf(false, true)) {
            assertTrue(zeichnen(dunkel, "zustellstand", hoehe = 1000) { Standmuster(haken) }.length() > 10_000)
            assertTrue(zeichnen(dunkel, "zustellstand-namen") { StandDialog(haken, false) {} }.length() > 1_000)
        }
        assertTrue(zeichnen(false, "zustellstand-gross", Groesse.SEHR_GROSS, 1300) { Standmuster(haken) }.length() > 10_000)
    }

    @Composable
    private fun Standmuster(haken: List<Mitgliedsstand>) {
        val f = LocalFarben.current
        Column(Modifier.fillMaxSize().background(f.grund).padding(24.dp), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            @Composable
            fun Zeile(wort: Standwort, mitWort: Boolean, warnung: String? = null, ansehen: (() -> Unit)? = null) {
                Column(horizontalAlignment = Alignment.End) {
                    Blase(eigen = true) {
                        Column(horizontalAlignment = Alignment.End) {
                            Text("Bin gleich da.", style = MaterialTheme.typography.bodyLarge, color = f.aufBernsteinHell)
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("22.12. 21:03", style = MaterialTheme.typography.labelSmall, color = f.leise)
                                Standanzeige(wort, mitWort, ansehen)
                            }
                        }
                    }
                    warnung?.let { Standwarnung(it) }
                }
            }
            for (z in listOf(Zustand.GESENDET, Zustand.ANGEKOMMEN, Zustand.GELESEN)) Zeile(standwort(z, false)!!, mitWort = false)
            for (z in listOf(Zustand.WARTET, Zustand.ANGEKOMMEN, Zustand.GELESEN)) Zeile(standwort(z, false)!!, mitWort = true)
            for (z in listOf(Zustand.GELESEN, Zustand.ANGEHOERT)) Zeile(standwort(z, true)!!, mitWort = true)
            Zeile(standwort(Zustand.NICHT_GESENDET, false)!!, true, standwarnung(Zustand.NICHT_GESENDET, emptyList(), false))
            Zeile(Gruppenstand(haken).wort(), true, standwarnung(Zustand.ANGEKOMMEN, haken, false)) {}
        }
    }

    @Test
    fun verdeckterChatIstUnsichtbar() = aufDemAwtFaden {
        // Der Chat bleibt im Hintergrund da (Entwurf, Meldungen), zeichnet aber nichts und nimmt keinen Platz weg.
        var gebaut = false
        val szene = ImageComposeScene(200, 200, Density(1f)) {
            Box(Modifier.fillMaxSize().background(Festfarben.weiss)) {
                Box(Modifier.nurWenn(false)) { gebaut = true; Box(Modifier.fillMaxSize().background(Festfarben.auflegenRot)) }
            }
        }
        try {
            val farben = org.jetbrains.skia.Bitmap.makeFromImage(szene.render()).readPixels()!!.toSet()
            assertTrue(gebaut)
            assertTrue(farben == setOf((-1).toByte()), "etwas scheint durch")
        } finally {
            szene.close()
        }
    }
}
