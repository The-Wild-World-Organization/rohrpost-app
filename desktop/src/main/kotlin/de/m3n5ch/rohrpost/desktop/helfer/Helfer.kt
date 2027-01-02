package de.m3n5ch.rohrpost.desktop.helfer

import de.m3n5ch.rohrpost.desktop.Abmeldung
import de.m3n5ch.rohrpost.desktop.DateiAblage
import de.m3n5ch.rohrpost.desktop.Einzelstart
import de.m3n5ch.rohrpost.desktop.Kopplungsschritt
import de.m3n5ch.rohrpost.desktop.Schluesselschutz
import de.m3n5ch.rohrpost.desktop.anhangsablage
import de.m3n5ch.rohrpost.desktop.anruf.BrieftraegerLeitung
import de.m3n5ch.rohrpost.desktop.beispiel.Beispieldaten
import de.m3n5ch.rohrpost.desktop.datenordner
import de.m3n5ch.rohrpost.desktop.loeschauftragAbwarten
import de.m3n5ch.rohrpost.desktop.logbuch
import de.m3n5ch.rohrpost.desktop.pcName
import de.m3n5ch.rohrpost.desktop.qrMatrix
import de.m3n5ch.rohrpost.desktop.schritt
import de.m3n5ch.rohrpost.desktop.serverAdresse
import de.m3n5ch.rohrpost.kern.Anrufempfang
import de.m3n5ch.rohrpost.kern.Brieftraeger
import java.io.IOException
import java.io.PrintStream
import kotlin.concurrent.thread
import kotlin.system.exitProcess
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive

/**
 * Der Kern als Kindprozess der Electron-Oberfläche (`desktop-electron/`, Umbauplan Stufe 1). Liest Befehle von der
 * Standardeingabe und endet mit ihr. `--beispiel`: erfundene Chats ohne Server, Schlüssel und Ablage.
 */
fun main(argumente: Array<String>) {
    val draht = PrintStream(System.out, true, Charsets.UTF_8)
    // Auf der Standardausgabe steht nur das Protokoll, was eine Bibliothek dorthin schreibt, wird verworfen.
    System.setOut(PrintStream(java.io.OutputStream.nullOutputStream()))
    val protokoll = Kernprotokoll { draht.println(it) }
    if ("--beispiel" in argumente) {
        logbuch.ruht = true
        protokoll.anschliessen(Beispieldaten.post(), null)
        lesen(protokoll)
        protokoll.abschliessen()
        return
    }
    // Wie in der bisherigen App (Main.kt): Ein unerwarteter Fehler steht im Log, ohne den Text der Ausnahme.
    Thread.setDefaultUncaughtExceptionHandler { _, fehler -> logbuch.fehler("ABSTURZ", fehler) }
    val einzelstart = Einzelstart(datenordner())
    if (!einzelstart.belegen()) {
        protokoll.stand("fehler", "text" to JsonPrimitive("Rohrpost läuft schon. Bitte zuerst dort „Beenden“ wählen."))
        lesen(protokoll)
        return
    }
    thread(isDaemon = true, name = "Start") { gesichert(protokoll) { starten(protokoll) } }
    lesen(protokoll)
    protokoll.abschliessen()
    einzelstart.close()
    exitProcess(0)
}

private fun lesen(protokoll: Kernprotokoll) {
    val eingabe = System.`in`.bufferedReader(Charsets.UTF_8)
    while (true) protokoll.zeile(eingabe.readLine() ?: return)
}

/** Führt [arbeit] aus. Was auch immer dabei wirft (auch eine fehlende native Bibliothek), erreicht Log und Oberfläche. */
internal fun gesichert(protokoll: Kernprotokoll, arbeit: () -> Unit) {
    try {
        arbeit()
    } catch (e: Throwable) {
        logbuch.fehler("HELFER_FEHLER", e)
        protokoll.stand("fehler", "text" to JsonPrimitive("Die Ablage lässt sich nicht öffnen oder das Koppeln ist gescheitert. Bitte Rohrpost neu starten."))
    }
}

private fun starten(protokoll: Kernprotokoll) {
    fun fehler(text: String) = protokoll.stand("fehler", "text" to JsonPrimitive(text))
    if (!Abmeldung(datenordner()).ausfuehren()) return fehler("Dieser PC ist abgemeldet, aber Windows hält noch eine Datei fest. Bitte neu starten.")
    val schutz = Schluesselschutz.dieserRechner() ?: return fehler("Rohrpost für den PC läuft nur unter Windows.")
    val ablage = DateiAblage(datenordner(), schutz)
    val b = Brieftraeger.oeffnen(ablage, anhaenge = anhangsablage()) ?: koppeln(protokoll, ablage)
    logbuch.anhaengen(b)
    protokoll.anschliessen(b, BrieftraegerLeitung(b), ablage)
    // Vor dem Verbinden, damit kein Anrufsignal verloren geht.
    b.anrufempfang = Anrufempfang { von, signal, alterMs, identitaet -> protokoll.anrufsignal(von, signal, alterMs, identitaet) }
    b.verbinden()
    abmeldungAbwarten(protokoll, b, ablage)
}

/** Zeigt QR-Codes, bis das Handy einen gescannt hat. Ohne Netz und nach Ablauf geht es von selbst weiter. */
private fun koppeln(protokoll: Kernprotokoll, ablage: DateiAblage): Brieftraeger {
    val name = pcName()
    var pause = 5_000L
    while (true) {
        try {
            val sitzung = Brieftraeger.koppeln(ablage, serverAdresse(), name, anhaenge = anhangsablage())
            protokoll.koppelcode(qrMatrix(sitzung.text))
            logbuch.schreiben("KOPPLUNG", "QR-Code")
            pause = 5_000L
            while (true) {
                when (val schritt = sitzung.schritt()) {
                    is Kopplungsschritt.Fertig -> return schritt.brieftraeger
                    Kopplungsschritt.Weiter -> {}
                    Kopplungsschritt.KeinNetz -> Thread.sleep(3_000)
                    Kopplungsschritt.Abgelaufen, Kopplungsschritt.Ungueltig, Kopplungsschritt.ServerFehler -> break
                }
            }
        } catch (e: de.m3n5ch.rohrpost.kern.Netzfehler) {
            logbuch.fehler("KOPPLUNG", e)
            protokoll.stand("fehler", "text" to JsonPrimitive("Der Server antwortet nicht. Rohrpost versucht es gleich wieder."))
        }
        // Wachsende Pause, damit die Sperre des Servers gegen zu viele Codes nie greift.
        Thread.sleep(pause)
        pause = minOf(pause * 2, 600_000L)
    }
}

/** Meldet das Handy diesen PC ab und ordnet das Löschen an, löscht er sich wie die bisherige App (`Fernabmeldung.kt`). */
private fun abmeldungAbwarten(protokoll: Kernprotokoll, b: Brieftraeger, ablage: DateiAblage) {
    runBlocking { loeschauftragAbwarten(b) }
    logbuch.schreiben("LOESCHAUFTRAG")
    val text = fernLoeschen(Abmeldung(datenordner()), { Thread.sleep(60_000) }) {
        b.loeschauftragErledigen()
        ablage.vernichten()
    }
    protokoll.stand("fehler", "text" to JsonPrimitive(text))
}

/**
 * Löscht alles auf diesem PC und liefert, was die Oberfläche dazu sagt. Lässt sich die Marke nicht anlegen, versucht er es
 * nach jeder [pause] neu. Erst mit ihr, wenn auch ein Neustart zu Ende löscht, darf [leeren] den Auftrag quittieren.
 */
internal fun fernLoeschen(abmeldung: Abmeldung, pause: () -> Unit, leeren: () -> Unit): String {
    while (true) {
        try {
            abmeldung.merken()
            break
        } catch (e: IOException) {
            logbuch.fehler("ABMELDEN_GESCHEITERT", e)
        }
        pause()
    }
    leeren()
    val alles = abmeldung.ausfuehren()
    logbuch.schreiben(if (alles) "ABGEMELDET" else "ABMELDEN_REST")
    return if (alles) {
        "Dieser PC wurde am Handy abgemeldet, seine Daten sind gelöscht."
    } else {
        "Dieser PC wurde am Handy abgemeldet, aber Windows hält noch eine Datei fest. Bitte Rohrpost neu starten, dann löscht es den Rest."
    }
}
