package de.m3n5ch.rohrpost.desktop.beispiel

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import de.m3n5ch.rohrpost.desktop.Chats
import de.m3n5ch.rohrpost.desktop.Einstellungen
import de.m3n5ch.rohrpost.desktop.Einstellungsansicht
import de.m3n5ch.rohrpost.desktop.Einstellungsstand
import de.m3n5ch.rohrpost.desktop.Einstellungstaten
import de.m3n5ch.rohrpost.desktop.Feedstand
import de.m3n5ch.rohrpost.desktop.Kontaktfenster
import de.m3n5ch.rohrpost.desktop.Leiste
import de.m3n5ch.rohrpost.desktop.Leistenstelle
import de.m3n5ch.rohrpost.desktop.LocalFarben
import de.m3n5ch.rohrpost.desktop.Meldung
import de.m3n5ch.rohrpost.desktop.Nebenknopf
import de.m3n5ch.rohrpost.desktop.NeuigkeitenAnsicht
import de.m3n5ch.rohrpost.desktop.Personenseite
import de.m3n5ch.rohrpost.desktop.Stelle
import de.m3n5ch.rohrpost.desktop.Textlinks
import de.m3n5ch.rohrpost.desktop.Zeichen
import de.m3n5ch.rohrpost.desktop.anruf.Anrufansicht
import de.m3n5ch.rohrpost.desktop.logbuch
import de.m3n5ch.rohrpost.desktop.nurWenn
import de.m3n5ch.rohrpost.desktop.serverAdresse
import de.m3n5ch.rohrpost.desktop.sprache.Fensterschluss
import de.m3n5ch.rohrpost.desktop.sprache.abspieler
import de.m3n5ch.rohrpost.gestaltung.Symbolform
import de.m3n5ch.rohrpost.kern.Beispielpost
import de.m3n5ch.rohrpost.kern.Quelltext
import de.m3n5ch.rohrpost.kern.Rohrpost
import de.m3n5ch.rohrpost.kern.SpeicherAblage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Die Demoansicht hinter „Beispiel ansehen“ (docs/MICROSOFT-STORE.md): Rohrpost mit erfundenen Chats, ohne gekoppeltes
 * Handy, damit Microsofts Prüfer etwas zu sehen haben. Oberfläche und Handgriffe sind die echten, dahinter steht nur die
 * [Beispielpost]. Nichts geht ins Netz, nichts auf die Platte, auch das Log ruht. Mit [verlassen] ist alles vergessen.
 */
@Composable
internal fun Beispielseite(melden: (Meldung) -> Unit, geoeffnet: (Einstellungen?) -> Unit, verlassen: () -> Unit) {
    // Ganz vorn, damit es vor allem anderen gilt und nach allem anderen endet.
    DisposableEffect(Unit) {
        logbuch.ruht = true
        onDispose {
            // Der Abspieler gilt für die ganze App, ohne die Seite hielte ihn niemand mehr an.
            abspieler.beenden()
            logbuch.ruht = false
        }
    }
    Column(Modifier.fillMaxSize().background(LocalFarben.current.grund)) {
        var stelle by remember { mutableStateOf(Stelle.CHATS) }
        Beispielleiste(stelle, verlassen)
        // Foto und Ton entstehen erst jetzt, das gehört nicht in die Oberfläche.
        val post by produceState<Beispielpost?>(null) {
            val neu = withContext(Dispatchers.Default) { Beispieldaten.post() }
            value = neu
            awaitDispose { neu.close() }
        }
        Box(Modifier.weight(1f)) { post?.let { Beispielinhalt(it, stelle, { neu -> stelle = neu }, melden, geoeffnet, verlassen) } }
    }
}

/** Steht über jeder Stelle: Hier ist alles erfunden, und hier geht es hinaus. */
@Composable
private fun Beispielleiste(stelle: Stelle, verlassen: () -> Unit) {
    val f = LocalFarben.current
    Row(
        Modifier.fillMaxWidth().background(f.bernsteinHell).padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Zeichen(Symbolform.INFO, f.aufBernsteinHell, 20.dp)
        Text(
            if (stelle == Stelle.EINSTELLUNGEN) "Beispiel: Die Schalter kannst du ausprobieren, sie ändern nichts an diesem PC."
            else "Beispiel: Alle Menschen und Nachrichten sind erfunden. Was du schreibst, geht an niemanden hinaus.",
            Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = f.aufBernsteinHell,
        )
        Nebenknopf("Beispiel beenden", Symbolform.VERLASSEN, verlassen)
    }
}

@Composable
private fun Beispielinhalt(post: Beispielpost, stelle: Stelle, zu: (Stelle) -> Unit, melden: (Meldung) -> Unit, geoeffnet: (Einstellungen?) -> Unit, verlassen: () -> Unit) {
    val ablage = remember { SpeicherAblage() }
    val einstellungen = remember { Einstellungen(ablage).also { it.neuigkeitenSetzen(true) } }
    DisposableEffect(einstellungen) {
        geoeffnet(einstellungen)
        onDispose { geoeffnet(null) }
    }
    val telefon = remember(post) { beispieltelefon(post) }
    DisposableEffect(telefon) { onDispose { Thread { telefon.close() }.start() } }
    val feed = remember { Feedstand(ablage, einstellungen) { Beispieldaten.neuigkeiten() } }
    LaunchedEffect(feed, einstellungen.neuigkeiten) { if (einstellungen.neuigkeiten) feed.laden() else feed.vergessen() }

    var neuOffen by remember { mutableStateOf(false) }
    var chatwunsch by remember { mutableStateOf<String?>(Beispieldaten.MIA) }
    var person by remember { mutableStateOf<String?>(null) }
    val fokus = LocalFocusManager.current
    fun wechseln(ziel: Stelle) {
        if (ziel != Stelle.CHATS && stelle == Stelle.CHATS) {
            fokus.clearFocus(force = true)
            Fensterschluss.geschlossen()
        }
        zu(ziel)
    }
    fun chatOeffnen(konto: String) {
        chatwunsch = konto
        wechseln(Stelle.CHATS)
    }
    val alsBeispiel: (Meldung) -> Unit = { melden(Meldung("Beispiel: ${it.titel}", it.text)) }
    if (neuOffen) Kontaktfenster(post, zu = { neuOffen = false }) { neuOffen = false; chatOeffnen(it) }
    Anrufansicht(telefon, post, alsBeispiel)
    Row(Modifier.fillMaxSize()) {
        Leiste(neu = { neuOffen = true }, stellen = {
            Leistenstelle(Symbolform.CHATS, "Chats", gewaehlt = stelle == Stelle.CHATS) { wechseln(Stelle.CHATS) }
            Leistenstelle(Symbolform.GRUPPE, "Personen", gewaehlt = stelle == Stelle.PERSONEN) { wechseln(Stelle.PERSONEN) }
            if (einstellungen.neuigkeiten) Leistenstelle(Symbolform.NEUIGKEITEN, "Neuigkeiten", gewaehlt = stelle == Stelle.NEUIGKEITEN) { wechseln(Stelle.NEUIGKEITEN) }
        }, unten = {
            Leistenstelle(Symbolform.EINSTELLUNGEN, "Einstellungen", gewaehlt = stelle == Stelle.EINSTELLUNGEN) { wechseln(Stelle.EINSTELLUNGEN) }
        })
        Box(Modifier.weight(1f)) {
            Box(Modifier.nurWenn(stelle == Stelle.CHATS)) {
                Chats(
                    post, telefon, wunsch = chatwunsch, wunschErledigt = { chatwunsch = null }, personZeigen = { person = it; wechseln(Stelle.PERSONEN) },
                    ablage = ablage, einstellungen = einstellungen, sichtbar = stelle == Stelle.CHATS, melden = alsBeispiel,
                )
            }
            when (stelle) {
                Stelle.CHATS -> Unit
                Stelle.PERSONEN -> Personenseite(post, telefon, person, { person = it }, ::chatOeffnen)
                Stelle.NEUIGKEITEN -> NeuigkeitenAnsicht(feed.inhalt, einstellungen.ausgeblendet, feed.laedt, feed.fehler) { feed.laden() }
                Stelle.EINSTELLUNGEN -> Beispieleinstellungen(einstellungen, feed, verlassen)
            }
        }
    }
}

/** Die echte Seite, aber jeder Schalter gilt nur im Beispiel. „Abmelden“ beendet es. */
@Composable
private fun Beispieleinstellungen(e: Einstellungen, feed: Feedstand, verlassen: () -> Unit) {
    var lesebestaetigungen by remember { mutableStateOf(true) }
    Einstellungsansicht(
        Einstellungsstand(
            groesse = e.groesse, lesebestaetigungen = lesebestaetigungen, linkvorschau = e.linkvorschau, galerie = e.galerie, galerieproblem = null, sprachmodell = null,
            neuigkeiten = e.neuigkeiten, projekte = feed.inhalt?.projekte.orEmpty(), ausgeblendet = e.ausgeblendet, nichtGespeichert = false,
            ueber = listOf("Fassung" to Rohrpost.VERSION, "Name dieses PCs" to "Beispiel-PC", "Server" to "keiner, das ist ein Beispiel"),
        ),
        Einstellungstaten(
            groesse = e::groesseSetzen, lesebestaetigungen = { lesebestaetigungen = it }, linkvorschau = e::linkvorschauSetzen, galerie = e::galerieSetzen,
            neuigkeiten = e::neuigkeitenSetzen, projekt = e::projektZeigen,
            // Öffentliche Seiten, sie öffnet der Browser und nur auf Klick.
            anleitung = { Textlinks.imBrowserOeffnen(serverAdresse() + "/hilfe") }, datenschutz = { Textlinks.imBrowserOeffnen(serverAdresse() + "/datenschutz") },
            regeln = { Textlinks.imBrowserOeffnen(serverAdresse() + "/regeln") },
            quelltext = { Textlinks.imBrowserOeffnen(Quelltext.ADRESSE) },
            abmelden = verlassen,
        ),
    )
}
