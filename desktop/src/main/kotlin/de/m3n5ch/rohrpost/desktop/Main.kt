package de.m3n5ch.rohrpost.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import de.m3n5ch.rohrpost.gestaltung.PcMasse
import de.m3n5ch.rohrpost.gestaltung.Symbolform
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Notification
import androidx.compose.ui.window.Tray
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.isTraySupported
import androidx.compose.ui.window.rememberTrayState
import androidx.compose.ui.window.rememberWindowState
import androidx.compose.ui.window.application
import de.m3n5ch.rohrpost.desktop.anruf.Anrufansicht
import de.m3n5ch.rohrpost.desktop.anruf.AblageWahl
import de.m3n5ch.rohrpost.desktop.anruf.Telefon
import de.m3n5ch.rohrpost.desktop.beispiel.Beispielseite
import de.m3n5ch.rohrpost.desktop.galerie.Galeriedienst
import de.m3n5ch.rohrpost.desktop.galerie.Galerieordner
import de.m3n5ch.rohrpost.desktop.galerie.Kerngalerie
import de.m3n5ch.rohrpost.desktop.sprache.Fensterschluss
import de.m3n5ch.rohrpost.desktop.sprachmodell.Modellstand
import de.m3n5ch.rohrpost.desktop.sprachmodell.SprachmodellDialog
import de.m3n5ch.rohrpost.desktop.sprachmodell.LocalSprachwerk
import de.m3n5ch.rohrpost.desktop.sprachmodell.Sprachwerk
import de.m3n5ch.rohrpost.kern.Ablage
import de.m3n5ch.rohrpost.kern.Beobachter
import de.m3n5ch.rohrpost.kern.Brieftraeger
import de.m3n5ch.rohrpost.kern.Koppelsitzung
import de.m3n5ch.rohrpost.kern.Netzfehler
import de.m3n5ch.rohrpost.kern.Netzfehlerart
import de.m3n5ch.rohrpost.kern.OrdnerAnhangsablage
import de.m3n5ch.rohrpost.kern.Quelltext
import de.m3n5ch.rohrpost.kern.Rohrpost
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.file.Path
import java.nio.file.Paths

/** Text der Titelzeile, ohne Oberfläche testbar. */
internal fun fenstertitel(): String = "Rohrpost ${Rohrpost.VERSION}"

/** Datei, an der `tools/pc.ps1` erkennt, dass das Fenster zum Updaten geschlossen wurde und nicht einfach so. */
internal const val NEUSTART_MARKE = "neustart"

internal fun neustartMarkieren(ordner: Path = datenordner()) {
    java.nio.file.Files.createDirectories(ordner)
    java.nio.file.Files.write(ordner.resolve(NEUSTART_MARKE), ByteArray(0))
}

/** Ordner der Ablage: `%APPDATA%\Rohrpost` unter Windows, im Store-Paket dessen eigener Ordner ([Storepaket]). */
internal fun datenordner(): Path {
    Storepaket.datenordner(Storepaket.familie(), System.getenv("LOCALAPPDATA"))?.let { return it }
    val appdata = System.getenv("APPDATA")
    return if (appdata != null) Paths.get(appdata, "Rohrpost") else Paths.get(System.getProperty("user.home"), ".rohrpost")
}

/** Öffnet die Logdatei mit dem Programm, das Windows für `.log` kennt, sonst den Ordner. */
private fun logOeffnen() {
    val datei = datenordner().resolve(Logbuch.DATEI).toFile()
    Thread {
        try {
            if (!datei.exists()) logbuch.schreiben("LOG_ANGELEGT")
            java.awt.Desktop.getDesktop().open(datei)
        } catch (_: Exception) {
            try {
                java.awt.Desktop.getDesktop().open(datei.parentFile)
            } catch (_: Exception) {
                // Kein Programm dafür, die Datei liegt trotzdem in %APPDATA%\Rohrpost.
            }
        }
    }.start()
}

/** Anhänge liegen verschlüsselt (in der Form des Servers, Schlüssel nur in der Ablage) als Dateien neben der Ablage. */
internal fun anhangsablage(ordner: Path = datenordner()): OrdnerAnhangsablage = OrdnerAnhangsablage(ordner.resolve(Abmeldung.ANHAENGE).toFile())

fun main(argumente: Array<String>) {
    // Seit dem Paket „Logging“: Start und jeder unerwartete Fehler stehen in der Logdatei (ohne Text der Ausnahme).
    logbuch.schreiben("START", "${Rohrpost.VERSION} (${Rohrpost.COMMIT}), ${System.getProperty("os.name")}, Java ${System.getProperty("java.version")}")
    val vorher = Thread.getDefaultUncaughtExceptionHandler()
    Thread.setDefaultUncaughtExceptionHandler { faden, fehler ->
        logbuch.ruht = false
        logbuch.fehler("ABSTURZ", fehler)
        vorher?.uncaughtException(faden, fehler)
    }
    val imHintergrund = Autostart.HINTERGRUND in argumente
    val einzelstart = Einzelstart(datenordner())
    if (!einzelstart.belegen()) {
        logbuch.schreiben("SCHON_OFFEN")
        if (imHintergrund || !einzelstart.bittenOderUebernehmen()) return
        logbuch.schreiben("UEBERNOMMEN")
    }
    fenster(imHintergrund, einzelstart)
}

/** Das offene [Telefon], damit „Beenden“ im Infobereichsmenü einen Anruf vor dem Ende auflegt. */
internal object LaufendesTelefon {
    @Volatile var telefon: Telefon? = null

    fun schliessen() {
        val t = telefon ?: return
        telefon = null
        try {
            t.close()
        } catch (_: RuntimeException) {
            // schon zu
        }
    }
}

private fun fenster(imHintergrund: Boolean, einzelstart: Einzelstart) = application {
    // Ein Symbol im Infobereich trägt alles: Meldungen (Paket „Meldungen“), Hintergrundbetrieb und Autostart (Paket D6).
    // Im installierten Programm (`jpackage.app-path`) lebt Rohrpost nach dem Schließen des Fensters dort weiter, damit
    // Anrufe und Nachrichten ankommen. Aus dem Quelltext (tools/pc.ps1) schließt das Fenster wie bisher das Programm.
    val melder = rememberTrayState()
    val symbol = remember { meldeSymbol() }
    val fenstertand = rememberWindowState()
    var nachVorn by remember { mutableIntStateOf(0) }
    val infobereich = remember { isTraySupported }
    val imPaket = remember { infobereich && System.getProperty("jpackage.app-path") != null }
    var sichtbar by remember { mutableStateOf(!(imHintergrund && imPaket)) }
    val autostart = remember { Autostart.dieserRechner() }
    var beiWindows by remember { mutableStateOf(false) }
    val zeigen: () -> Unit = { sichtbar = true; fenstertand.isMinimized = false; nachVorn++ }
    LaunchedEffect(Unit) {
        while (true) {
            delay(500)
            if (withContext(Dispatchers.IO) { einzelstart.bitteAbholen() }) zeigen()
        }
    }
    if (imPaket) LaunchedEffect(Unit) { beiWindows = withContext(Dispatchers.IO) { autostart.istAn() } }
    if (infobereich) {
        Tray(icon = symbol, state = melder, tooltip = "Rohrpost", onAction = zeigen, menu = {
            if (imPaket) {
                Item("Rohrpost öffnen") { zeigen() }
                if (Storepaket.familie() != null) {
                    Item("Autostart einstellen …") { if (!Storepaket.autostartSeiteOeffnen()) logbuch.schreiben("AUTOSTART_SEITE_FEHLT") }
                } else if (autostart.moeglich) {
                    CheckboxItem("Mit Windows starten", checked = beiWindows) { an ->
                        beiWindows = autostart.setzen(an)
                        logbuch.schreiben(if (beiWindows) "AUTOSTART_AN" else "AUTOSTART_AUS")
                    }
                }
                Separator()
                Item("Beenden") {
                    logbuch.schreiben("ENDE")
                    // Ein laufender Anruf wird vorher sauber beendet und steht im Verlauf (Telefon.close wartet kurz darauf).
                    LaufendesTelefon.schliessen()
                    exitApplication()
                }
            }
        })
    }
    val melden: (Meldung) -> Unit = { m ->
        if (infobereich) melder.sendNotification(Notification(m.titel, m.text, Notification.Type.None))
    }
    Window(visible = sichtbar, state = fenstertand, onCloseRequest = {
        if (imPaket) {
            sichtbar = false
            Fensterschluss.geschlossen()
        } else {
            logbuch.schreiben("ENDE")
            exitApplication()
        }
    }, title = fenstertitel()) {
        LaunchedEffect(nachVorn) {
            if (nachVorn > 0) {
                // Windows lässt ein Programm im Hintergrund nicht nach vorn, toFront() allein blinkt nur in der Taskleiste.
                window.isAlwaysOnTop = true
                window.toFront()
                window.isAlwaysOnTop = false
                window.requestFocus()
            }
        }
        // Design „Ruhig“ wie am Handy (docs/DESIGN.md, Abschnitt „PC“), Farben und Schrift aus dem Modul `gestaltung`.
        var einstellungen by remember { mutableStateOf<Einstellungen?>(null) }
        RohrpostThema(groesse = einstellungen?.groesse ?: Groesse.MITTEL) {
            Box(Modifier.fillMaxSize().background(LocalFarben.current.grund)) {
                Wurzel(melden = melden, ausQuelltext = !imPaket, geoeffnet = { einstellungen = it }, neuLaden = {
                    // Für die Entwicklung: beendet das Fenster mit einer Marke, `tools/pc.ps1` holt dann den neuen Stand und startet neu.
                    logbuch.schreiben("NEUSTART")
                    neustartMarkieren()
                    exitApplication()
                })
            }
        }
    }
}

/** Unter den Seiten vor dem Koppeln: Logdatei öffnen (Paket „Logging“) und neu laden. */
@Composable
private fun Werkzeuge(neuLaden: () -> Unit) {
    Leistenstelle(Symbolform.DATEI, "Log öffnen", gewaehlt = false) { logOeffnen() }
    Leistenstelle(Symbolform.UMDREHEN, "Neu laden", gewaehlt = false, aktion = neuLaden)
}

private sealed interface Start {
    data object Laedt : Start
    data object OhneSchutz : Start
    class Fehler(val text: String) : Start
    class Bereit(val ablage: DateiAblage, val brieftraeger: Brieftraeger?) : Start
}

@Composable
private fun Wurzel(melden: (Meldung) -> Unit, ausQuelltext: Boolean, geoeffnet: (Einstellungen?) -> Unit, neuLaden: () -> Unit) {
    var start by remember { mutableStateOf<Start>(Start.Laedt) }
    var brieftraeger by remember { mutableStateOf<Brieftraeger?>(null) }
    // Demoansicht mit erfundenen Chats, nur vor dem Koppeln erreichbar.
    var beispiel by remember { mutableStateOf(false) }
    // DPAPI startet PowerShell und braucht Sekunden, das gehört nicht in die Oberfläche.
    // Nach „Dieses Gerät abmelden“ zählt [runde] hoch und alles beginnt von vorn, mit der Seite zum Koppeln.
    var runde by remember { mutableIntStateOf(0) }
    var vomHandyAbgemeldet by remember { mutableStateOf(false) }
    LaunchedEffect(runde) {
        start = withContext(Dispatchers.IO) {
            if (!Abmeldung(datenordner()).ausfuehren()) {
                logbuch.schreiben("ABMELDEN_REST")
                return@withContext Start.Fehler("Dieser PC ist abgemeldet, aber Windows hält noch eine Datei fest. Bitte Rohrpost beenden und neu starten, dann räumt es zu Ende auf.")
            }
            val schutz = Schluesselschutz.dieserRechner() ?: return@withContext Start.OhneSchutz.also { logbuch.schreiben("OHNE_SCHUTZ") }
            try {
                val ablage = DateiAblage(datenordner(), schutz)
                Start.Bereit(ablage, Brieftraeger.oeffnen(ablage, anhaenge = anhangsablage()))
                    .also { logbuch.schreiben(if (it.brieftraeger == null) "NICHT_GEKOPPELT" else "ABLAGE_OFFEN") }
            } catch (fehler: Exception) {
                logbuch.fehler("ABLAGE_FEHLER", fehler)
                Start.Fehler("Die Ablage lässt sich nicht öffnen (beschädigt, oder unter einem anderen Windows-Konto angelegt).")
            }
        }
        (start as? Start.Bereit)?.brieftraeger?.let {
            logbuch.anhaengen(it)
            // Nach einem Neustart wieder verbinden, sonst kommt nichts an.
            it.verbinden()
            brieftraeger = it
        }
    }
    when (val s = start) {
        Start.Laedt -> Mitte(neuLaden) { Text("Einen Moment …", style = MaterialTheme.typography.bodyLarge) }
        Start.OhneSchutz -> Mitte(neuLaden) { Text("Rohrpost für den PC läuft vorerst nur unter Windows (Schlüssel brauchen den Windows-Schutz).", style = MaterialTheme.typography.bodyLarge) }
        is Start.Fehler -> Mitte(neuLaden) { Hinweis(s.text, warnung = true) }
        is Start.Bereit -> {
            val b = brieftraeger
            if (b == null) {
                // Der QR-Code bleibt hinter der Demoansicht stehen und ist nach „Beispiel beenden“ gleich wieder da.
                Box(Modifier.fillMaxSize()) {
                    Column(Modifier.fillMaxSize().nurWenn(!beispiel)) {
                        if (vomHandyAbgemeldet) {
                            Box(Modifier.fillMaxWidth().padding(24.dp)) { Hinweis("Dieser PC wurde am Handy abgemeldet. Die Chats auf diesem PC sind gelöscht.") }
                        }
                        Box(Modifier.weight(1f)) {
                            Einrichten(s.ablage, neuLaden, ruht = beispiel, beispiel = { beispiel = true }) { beispiel = false; vomHandyAbgemeldet = false; brieftraeger = it }
                        }
                    }
                    if (beispiel) Beispielseite(melden, geoeffnet) { beispiel = false }
                }
            } else {
                // Anrufe nur, wenn RingRTC (Klasse und DLL aus `ringrtc-jvm`) angegeben ist, siehe docs/DESKTOP.md.
                val telefon = remember(b) {
                    Telefon.oeffnen(b, AblageWahl(s.ablage), log = { name, wert -> logbuch.schreiben(name, wert) }) { name, fehler -> if (fehler == null) logbuch.schreiben(name) else logbuch.fehler(name, fehler) }
                }
                DisposableEffect(telefon) {
                    LaufendesTelefon.telefon = telefon
                    onDispose {
                        if (LaufendesTelefon.telefon === telefon) LaufendesTelefon.telefon = null
                        if (telefon != null) Thread { telefon.close() }.start()
                    }
                }
                // Abschrift und Diktieren (lokales Sprachmodell, nur auf Wunsch geladen).
                val sprachwerk = remember(b) { Sprachwerk(b, s.ablage, datenordner().resolve(Abmeldung.SPRACHMODELL)) { name, wert -> logbuch.schreiben(name, wert) } }
                DisposableEffect(sprachwerk) {
                    sprachwerk.starten()
                    onDispose { Thread { sprachwerk.close() }.start() }
                }
                val einstellungen = remember(s) { Einstellungen(s.ablage, log = { name, wert -> logbuch.schreiben(name, wert) }) }
                DisposableEffect(einstellungen) {
                    geoeffnet(einstellungen)
                    onDispose { geoeffnet(null) }
                }
                val galerie = remember(b) { Galeriedienst(Kerngalerie(b), s.ablage, { einstellungen.galerie }, log = { name, wert -> logbuch.schreiben(name, wert) }) }
                DisposableEffect(galerie) {
                    val beobachter = Beobachter { galerie.anstossen() }
                    b.beobachten(beobachter)
                    galerie.anstossen(alle = true)
                    onDispose {
                        b.nichtMehrBeobachten(beobachter)
                        Thread { galerie.close() }.start()
                    }
                }
                // Das Handy hat diesen PC abgemeldet und das Löschen angeordnet: hier alles löschen, zurück zur Seite zum Koppeln.
                LaunchedEffect(b) {
                    loeschauftragAbwarten(b)
                    while (!withContext(Dispatchers.IO) { fernLoeschen(b, s.ablage, galerie, sprachwerk) }) delay(60_000)
                    // Der Hinweis erscheint erst neben der Seite zum Koppeln. Dorthin führt der neue Durchlauf nur, wenn wirklich
                    // alles gelöscht ist, sonst zeigt er, dass Windows noch eine Datei festhält.
                    vomHandyAbgemeldet = true
                    brieftraeger = null
                    start = Start.Laedt
                    runde++
                }
                // Neuigkeiten: beim Start, stündlich und beim Öffnen, nur wenn eingeschaltet. Der PC läuft oft tagelang durch.
                val feed = remember(b) { Feedstand(s.ablage, einstellungen, log = { name, wert -> logbuch.schreiben(name, wert) }) { b.neuigkeiten() } }
                LaunchedEffect(feed, einstellungen.neuigkeiten) {
                    if (!einstellungen.neuigkeiten) feed.vergessen()
                    while (einstellungen.neuigkeiten) {
                        withContext(Dispatchers.IO) { feed.laden() }
                        delay(feed.pauseMs)
                    }
                }
                var neuOffen by remember { mutableStateOf(false) }
                var chatwunsch by remember { mutableStateOf<String?>(null) }
                var person by remember { mutableStateOf<String?>(null) }
                var gewuenscht by remember { mutableStateOf(Stelle.CHATS) }
                val stelle = if (gewuenscht == Stelle.NEUIGKEITEN && !einstellungen.neuigkeiten) Stelle.CHATS else gewuenscht
                val fokus = LocalFocusManager.current
                val bereich = rememberCoroutineScope()
                fun wechseln(ziel: Stelle) {
                    if (ziel != Stelle.CHATS && stelle == Stelle.CHATS) {
                        // Der Chat bleibt mit angefangenem Text im Hintergrund, aber niemand tippt oder spricht mehr hinein.
                        fokus.clearFocus(force = true)
                        Fensterschluss.geschlossen()
                    }
                    if (ziel == Stelle.NEUIGKEITEN) bereich.launch(Dispatchers.IO) { feed.laden() }
                    gewuenscht = ziel
                }
                fun chatOeffnen(konto: String) {
                    chatwunsch = konto
                    wechseln(Stelle.CHATS)
                }
                if (neuOffen) Kontaktfenster(b, zu = { neuOffen = false }) { neuOffen = false; chatOeffnen(it) }
                if (telefon != null) Anrufansicht(telefon, b, melden)
                // Variante B (Wahl 19.12.2026): Leiste links wie die untere Leiste am Handy, daneben Liste und Chat.
                Row(Modifier.fillMaxSize()) {
                    Leiste(neu = { neuOffen = true }, stellen = {
                        Leistenstelle(Symbolform.CHATS, "Chats", gewaehlt = stelle == Stelle.CHATS) { wechseln(Stelle.CHATS) }
                        Leistenstelle(Symbolform.GRUPPE, "Personen", gewaehlt = stelle == Stelle.PERSONEN) { wechseln(Stelle.PERSONEN) }
                        if (einstellungen.neuigkeiten) {
                            Leistenstelle(Symbolform.NEUIGKEITEN, "Neuigkeiten", gewaehlt = stelle == Stelle.NEUIGKEITEN, zahl = feed.ungelesen) { wechseln(Stelle.NEUIGKEITEN) }
                        }
                    }, unten = {
                        // Neu laden holt über tools/pc.ps1 den neuen Stand. Im installierten Programm gibt es das nicht.
                        if (ausQuelltext) Leistenstelle(Symbolform.UMDREHEN, "Neu laden", gewaehlt = false, aktion = neuLaden)
                        Leistenstelle(Symbolform.EINSTELLUNGEN, "Einstellungen", gewaehlt = stelle == Stelle.EINSTELLUNGEN) { wechseln(Stelle.EINSTELLUNGEN) }
                    })
                    Box(Modifier.weight(1f)) {
                        // Immer da, auch wenn etwas anderes davor liegt: Von hier kommen die Windows-Meldungen.
                        Box(Modifier.nurWenn(stelle == Stelle.CHATS)) {
                            CompositionLocalProvider(LocalSprachwerk provides sprachwerk) {
                                Chats(
                                    b, telefon, wunsch = chatwunsch, wunschErledigt = { chatwunsch = null }, personZeigen = { person = it; wechseln(Stelle.PERSONEN) }, ablage = s.ablage,
                                    einstellungen = einstellungen, sichtbar = stelle == Stelle.CHATS, melden = melden,
                                )
                            }
                        }
                        when (stelle) {
                            Stelle.CHATS -> Unit
                            Stelle.PERSONEN -> Personenseite(b, telefon, person, { person = it }, ::chatOeffnen)
                            Stelle.NEUIGKEITEN -> {
                                // Gesehen ist nur, was vor Augen liegt: Der stündliche Abruf läuft auch bei geschlossenem Fenster.
                                val vorn = LocalWindowInfo.current.isWindowFocused
                                LaunchedEffect(feed.inhalt, vorn) { if (vorn) withContext(Dispatchers.IO) { feed.gesehen() } }
                                NeuigkeitenAnsicht(feed.inhalt, einstellungen.ausgeblendet, feed.laedt, feed.fehler) { bereich.launch(Dispatchers.IO) { feed.laden() } }
                            }
                            Stelle.EINSTELLUNGEN -> Einstellungsseite(b, einstellungen, galerie, sprachwerk, feed) {
                                val warum = withContext(Dispatchers.IO) { abmelden(b, s.ablage, galerie, sprachwerk) }
                                if (warum == null) {
                                    brieftraeger = null
                                    start = Start.Laedt
                                    runde++
                                }
                                warum
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Die Stellen der Leiste links. */
internal enum class Stelle { CHATS, PERSONEN, NEUIGKEITEN, EINSTELLUNGEN }

/** Behält den Inhalt im Speicher, zeigt ihn aber nur, wenn [sichtbar]. Sonst nimmt er weder Maus noch Tasten an. */
internal fun Modifier.nurWenn(sichtbar: Boolean): Modifier = this
    .layout { inhalt, platz ->
        val p = inhalt.measure(platz)
        layout(p.width, p.height) { if (sichtbar) p.place(0, 0) }
    }
    .onPreviewKeyEvent { !sichtbar }
    .focusProperties { onEnter = { if (!sichtbar) cancelFocusChange() } }
    .focusGroup()

/**
 * Meldet diesen PC ab: erst beim Server, dann ist hier alles weg. Liefert, warum es nicht ging, dann bleibt alles, wie
 * es war. Blockiert, gehört in den Hintergrund.
 */
private fun abmelden(b: Brieftraeger, ablage: DateiAblage, galerie: Galeriedienst, sprachwerk: Sprachwerk): String? {
    // Danach nimmt der Server von diesem PC nichts mehr an, auch kein Auflegen: Der andere hinge in einem toten Anruf.
    if (LaufendesTelefon.telefon?.imAnruf == true) return "Gerade läuft ein Anruf. Bitte erst auflegen, dann abmelden."
    try {
        b.geraetAbmelden()
    } catch (fehler: Netzfehler) {
        logbuch.fehler("ABMELDEN_GESCHEITERT", fehler)
        return if (fehler.art == Netzfehlerart.KEIN_NETZ) "Kein Netz. Zum Abmelden muss der Server erreichbar sein." else "Der Server hat das Abmelden nicht angenommen. Bitte später noch einmal versuchen."
    }
    val abmeldung = Abmeldung(datenordner())
    try {
        abmeldung.merken()
    } catch (fehler: java.io.IOException) {
        // Der Server kennt den PC schon nicht mehr. Noch einmal „Abmelden“ holt den Rest nach.
        logbuch.fehler("ABMELDEN_GESCHEITERT", fehler)
        return "Der PC ist beim Server abgemeldet, aber hier ließ sich nichts löschen. Bitte noch einmal versuchen."
    }
    allesLoeschen(abmeldung, ablage, galerie, sprachwerk)
    return null
}

/**
 * Führt den Löschauftrag des Handys aus ([Brieftraeger.loeschauftragHolen]). Ein laufender Anruf endet dabei, der Server
 * vermittelt für diesen PC ohnehin nichts mehr. `false`: Nicht einmal die Marke ließ sich anlegen, später noch einmal.
 */
private fun fernLoeschen(b: Brieftraeger, ablage: DateiAblage, galerie: Galeriedienst, sprachwerk: Sprachwerk): Boolean {
    logbuch.schreiben("LOESCHAUFTRAG")
    val abmeldung = Abmeldung(datenordner())
    try {
        abmeldung.merken()
    } catch (fehler: java.io.IOException) {
        logbuch.fehler("ABMELDEN_GESCHEITERT", fehler)
        return false
    }
    // Erst jetzt: Ab der Marke löscht auch ein Neustart zu Ende, der Server braucht den Auftrag nicht mehr aufzuheben.
    b.loeschauftragErledigen()
    allesLoeschen(abmeldung, ablage, galerie, sprachwerk)
    return true
}

private fun allesLoeschen(abmeldung: Abmeldung, ablage: DateiAblage, galerie: Galeriedienst, sprachwerk: Sprachwerk) {
    LaufendesTelefon.schliessen()
    galerie.close()
    sprachwerk.close()
    ablage.vernichten()
    logbuch.schreiben(if (abmeldung.ausfuehren()) "ABGEMELDET" else "ABMELDEN_REST")
}

/** Die Einstellungen mit allem, was sie schalten. [abmelden] liefert, warum es nicht ging, oder `null`. */
@Composable
private fun Einstellungsseite(b: Brieftraeger, e: Einstellungen, galerie: Galeriedienst, sprachwerk: Sprachwerk, feed: Feedstand, abmelden: suspend () -> String?) {
    val bereich = rememberCoroutineScope()
    var lesebestaetigungen by remember(b) { mutableStateOf(b.lesebestaetigungen()) }
    val problem by galerie.problem.collectAsState()
    val modell by sprachwerk.dienst.stand.collectAsState()
    var modellfenster by remember { mutableStateOf(false) }
    var abmeldefenster by remember { mutableStateOf(false) }
    var meldetAb by remember { mutableStateOf(false) }
    var abmeldefehler by remember { mutableStateOf("") }
    var gescheitert by remember { mutableStateOf(false) }
    Einstellungsansicht(
        Einstellungsstand(
            groesse = e.groesse, lesebestaetigungen = lesebestaetigungen, linkvorschau = e.linkvorschau, galerie = e.galerie, galerieproblem = problem,
            sprachmodell = when (modell) {
                Modellstand.OhneProgramm, Modellstand.Pruefe -> null
                Modellstand.Bereit -> "Eingerichtet"
                is Modellstand.Laedt -> "Wird geladen"
                else -> "Nicht eingerichtet"
            },
            neuigkeiten = e.neuigkeiten, projekte = feed.inhalt?.projekte.orEmpty(), ausgeblendet = e.ausgeblendet,
            nichtGespeichert = e.nichtGespeichert || gescheitert,
            ueber = listOf("Fassung" to "${Rohrpost.VERSION} (${Rohrpost.COMMIT})", "Name dieses PCs" to b.eigenerName, "Server" to b.server),
        ),
        Einstellungstaten(
            groesse = e::groesseSetzen, linkvorschau = e::linkvorschauSetzen, neuigkeiten = e::neuigkeitenSetzen, projekt = e::projektZeigen,
            lesebestaetigungen = { an ->
                lesebestaetigungen = an
                bereich.launch {
                    gescheitert = !withContext(Dispatchers.IO) {
                        try {
                            b.lesebestaetigungenSchalten(an)
                            logbuch.schreiben(if (an) "LESEBESTAETIGUNG_AN" else "LESEBESTAETIGUNG_AUS")
                            true
                        } catch (fehler: Exception) {
                            logbuch.fehler("EINSTELLUNG_FEHLER", fehler)
                            false
                        }
                    }
                    lesebestaetigungen = b.lesebestaetigungen()
                }
            },
            galerie = { an ->
                e.galerieSetzen(an)
                if (an) galerie.anstossen(alle = true)
            },
            galerieOeffnen = { bereich.launch(Dispatchers.IO) { ordnerOeffnen() } },
            sprachmodell = { modellfenster = true },
            anleitung = { Textlinks.imBrowserOeffnen(b.server + "/hilfe") },
            datenschutz = { Textlinks.imBrowserOeffnen(b.server + "/datenschutz") },
            regeln = { Textlinks.imBrowserOeffnen(b.server + "/regeln") },
            quelltext = { Textlinks.imBrowserOeffnen(Quelltext.ADRESSE) },
            protokoll = ::logOeffnen,
            abmelden = { abmeldefehler = ""; abmeldefenster = true },
        ),
    )
    if (modellfenster) SprachmodellDialog(sprachwerk.dienst) { modellfenster = false }
    if (abmeldefenster) AbmeldenDialog(meldetAb, abmeldefehler, abmelden = {
        meldetAb = true
        abmeldefehler = ""
        bereich.launch {
            abmeldefehler = abmelden() ?: return@launch
            meldetAb = false
        }
    }) { abmeldefenster = false }
}

/** `Bilder\Rohrpost` im Explorer, notfalls noch leer. */
private fun ordnerOeffnen() {
    try {
        val ordner = Galerieordner.dieserRechner()?.bilder ?: return
        java.nio.file.Files.createDirectories(ordner)
        java.awt.Desktop.getDesktop().open(ordner.toFile())
    } catch (fehler: Exception) {
        logbuch.fehler("GALERIE_ORDNER_OEFFNEN", fehler)
    }
}

/** Seiten vor dem Koppeln: mittig mit fester Breite, unten Log und Neu laden. */
@Composable
private fun Mitte(neuLaden: () -> Unit, inhalt: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.weight(1f).widthIn(max = PcMasse.INHALT_MAX.dp), verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically)) { inhalt() }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Werkzeuge(neuLaden) }
    }
}

/** Die Serveradresse aus der beim Bau erzeugten Ressource, siehe `desktop/build.gradle.kts`. */
internal fun serverAdresse(): String =
    object {}.javaClass.getResource("/serveradresse.txt")?.readText()?.trim().orEmpty()

internal fun nameBereinigt(roh: String?): String {
    val sauber = roh.orEmpty().filter { !it.isISOControl() }.trim()
    return if (sauber.isEmpty()) "Mein PC" else sauber.offsetByCodePoints(0, minOf(40, sauber.codePointCount(0, sauber.length))).let { sauber.substring(0, it) }
}

/** Name dieses PCs aus dem Rechnernamen, ersatzweise „Mein PC“. */
internal fun pcName(): String {
    val roh = System.getenv("COMPUTERNAME") ?: System.getenv("HOSTNAME")
        ?: runCatching { java.net.InetAddress.getLocalHost().hostName }.getOrNull()
    return nameBereinigt(roh)
}

/**
 * Name und Server stehen fest, QR-Code zeigen, auf das Handy warten. „Beispiel ansehen“ ([beispiel]) führt in die
 * Demoansicht. Solange sie offen ist ([ruht]), beginnt auch ein schon gezeigter Code keine neue Anfrage beim Server, siehe [ausserBeispiel].
 */
@Composable
internal fun Einrichten(ablage: Ablage, neuLaden: () -> Unit, ruht: Boolean, beispiel: () -> Unit, fertig: (Brieftraeger) -> Unit) {
    // Beides steht fest: der Server aus den Einstellungen beim Bau, der Name ist der Rechnername des PCs.
    val server = remember { serverAdresse() }
    val name = remember { pcName() }
    var sitzung by remember { mutableStateOf<Koppelsitzung?>(null) }
    var meldung by remember { mutableStateOf("") }
    val aktuell = sitzung
    val ruhtJetzt by rememberUpdatedState(ruht)

    LaunchedEffect(aktuell) {
        if (aktuell == null) return@LaunchedEffect
        while (true) {
            val schritt = ausserBeispiel({ ruhtJetzt }) { withContext(Dispatchers.IO) { aktuell.schritt() } }
            if (schritt != Kopplungsschritt.Weiter) logbuch.schreiben("KOPPLUNG", schritt.toString())
            when (schritt) {
                Kopplungsschritt.Weiter -> Unit
                Kopplungsschritt.KeinNetz -> {
                    meldung = "Kein Netz, ich versuche es gleich noch einmal."
                    delay(3_000)
                }
                Kopplungsschritt.ServerFehler -> {
                    meldung = "Der Server meldet einen Fehler. Bitte später einen neuen Code anzeigen."
                    sitzung = null
                    return@LaunchedEffect
                }
                Kopplungsschritt.Abgelaufen, Kopplungsschritt.Ungueltig -> {
                    meldung = "Der Code gilt nicht mehr. Bitte einen neuen anzeigen."
                    sitzung = null
                    return@LaunchedEffect
                }
                is Kopplungsschritt.Fertig -> {
                    logbuch.anhaengen(schritt.brieftraeger)
                    schritt.brieftraeger.verbinden()
                    fertig(schritt.brieftraeger)
                    return@LaunchedEffect
                }
            }
        }
    }

    Mitte(neuLaden) {
        Text("PC mit dem Handy koppeln", style = MaterialTheme.typography.headlineMedium)
        if (aktuell == null) {
            Hauptknopf("QR-Code anzeigen", Symbolform.QR_ZEIGEN) {
                meldung = ""
                // Eine halb angelegte Kopplung hinterlässt nichts in der Ablage, bis das Handy geantwortet hat.
                sitzung = try {
                    Brieftraeger.koppeln(ablage, server, name, anhaenge = anhangsablage()).also { logbuch.schreiben("KOPPLUNG", "QR-Code") }
                } catch (fehler: Netzfehler) {
                    logbuch.fehler("KOPPLUNG", fehler)
                    meldung = if (fehler.art == Netzfehlerart.SPAETER) {
                        "Es wurden gerade zu viele Codes angezeigt. Bitte in zehn Minuten noch einmal versuchen."
                    } else {
                        "Der Server antwortet nicht. Bitte später noch einmal versuchen."
                    }
                    null
                } catch (_: IllegalArgumentException) {
                    logbuch.schreiben("KOPPLUNG", "Eingabe ungültig")
                    meldung = "Die Serveradresse oder der Name dieses PCs ist ungültig."
                    null
                }
            }
        } else {
            Text("Am Handy: Rohrpost öffnen, oben rechts auf das Zahnrad tippen, „Meine PCs“ und „PC koppeln“ wählen und diesen Code scannen.", style = MaterialTheme.typography.bodyLarge)
            // Der Code braucht hellen Grund, auch im dunklen Modus.
            Box(Modifier.clip(RoundedCornerShape(Rundung.gross)).background(Festfarben.weiss).padding(12.dp)) { QrBild(aktuell.text, Modifier.width(300.dp)) }
        }
        if (meldung.isNotEmpty()) Hinweis(meldung, warnung = true)
        TextButton(onClick = beispiel) { Text("Beispiel ansehen") }
    }
}
