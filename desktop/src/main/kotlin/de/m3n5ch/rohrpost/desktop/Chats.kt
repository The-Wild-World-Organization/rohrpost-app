package de.m3n5ch.rohrpost.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.text.font.FontStyle
import de.m3n5ch.rohrpost.kern.Loeschart
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.zIndex
import androidx.compose.foundation.layout.offset
import de.m3n5ch.rohrpost.desktop.sprachmodell.Abschrifttext
import de.m3n5ch.rohrpost.desktop.sprachmodell.Diktat
import de.m3n5ch.rohrpost.desktop.sprachmodell.Diktatstand
import de.m3n5ch.rohrpost.desktop.sprachmodell.Diktatzeile
import de.m3n5ch.rohrpost.desktop.sprachmodell.Diktierknopf
import de.m3n5ch.rohrpost.desktop.sprachmodell.LocalSprachwerk
import de.m3n5ch.rohrpost.desktop.sprachmodell.SprachmodellDialog
import de.m3n5ch.rohrpost.desktop.sprachmodell.moeglich
import de.m3n5ch.rohrpost.gestaltung.PcMasse
import androidx.compose.runtime.collectAsState
import javax.swing.SwingUtilities
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import de.m3n5ch.rohrpost.gestaltung.Symbolform
import de.m3n5ch.rohrpost.kern.Richtung
import de.m3n5ch.rohrpost.kern.Sendefortschritt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import de.m3n5ch.rohrpost.desktop.anruf.Telefon
import de.m3n5ch.rohrpost.desktop.medien.Anhangarten
import de.m3n5ch.rohrpost.desktop.medien.Eingefuegt
import de.m3n5ch.rohrpost.desktop.medien.Fotoaufbereitung
import de.m3n5ch.rohrpost.desktop.medien.Zwischenablage
import de.m3n5ch.rohrpost.desktop.medien.Sendeplan
import de.m3n5ch.rohrpost.desktop.medien.Sendung
import de.m3n5ch.rohrpost.desktop.sprache.Fensterschluss
import de.m3n5ch.rohrpost.desktop.sprache.Sprachknopf
import de.m3n5ch.rohrpost.kern.Ablage
import de.m3n5ch.rohrpost.kern.Beobachter
import de.m3n5ch.rohrpost.kern.Briefdienst
import de.m3n5ch.rohrpost.kern.Gespraech
import de.m3n5ch.rohrpost.kern.Linkvorschau
import de.m3n5ch.rohrpost.kern.Nachricht
import de.m3n5ch.rohrpost.kern.Nachrichtenkennung
import de.m3n5ch.rohrpost.desktop.link.Linkholer
import de.m3n5ch.rohrpost.kern.Nachrichtenart
import de.m3n5ch.rohrpost.kern.Verbindung
import de.m3n5ch.rohrpost.kern.Zustand
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.util.concurrent.Executors

private val LEISTE_UEBER = 46.dp

/** Dieselben sechs wie am Handy (`REAKTIONEN` in der Android-App), in derselben Reihenfolge. */
internal val EMOJIS = listOf("❤️", "👍", "😂", "😮", "😢", "🙏")

/**
 * Chats: Gespräche links, Nachrichten rechts. Verlauf und Kontakte kommen vom Handy (Paket D3, beim Koppeln ohne
 * Frage), neue Kontakte per eingefügtem Kontaktcode. Mit Antworten, Reaktionen, Dateien und Fotos senden, Gelesen-Haken
 * beim Öffnen, Enter sendet. Aussehen im Stil „Ruhig“ (Variante B, docs/DESIGN.md): Gespräche als Karten, Nachrichten
 * als Blasen mittig mit fester Breite, unter [PcMasse.EINSPALTIG_UNTER] nur eine Spalte wie am Handy.
 * Seit dem Paket „PC-Lücken“ (Entwurf A vom 19.12.2026): Menü „Mehr“ oder Rechtsklick an jeder Nachricht (Antworten,
 * Bearbeiten, Löschen, Abstimmung), „Mehr“ an der Eingabe (Datei, Abstimmung), „Neue Gruppe“.
 */
@Composable
internal fun Chats(
    b: Briefdienst, telefon: Telefon? = null,
    /** Ein Gespräch, das von außen geöffnet werden soll (Personen, neuer Kontakt), danach [wunschErledigt]. */
    wunsch: String? = null, wunschErledigt: () -> Unit = {}, personZeigen: (String) -> Unit = {},
    ablage: Ablage? = null, einstellungen: Einstellungen? = null, sichtbar: Boolean = true, melden: (Meldung) -> Unit = {},
) {
    var stand by remember { mutableIntStateOf(0) }
    var gewaehlt by remember { mutableStateOf<String?>(null) }
    var text by remember { mutableStateOf("") }
    var antwortAuf by remember { mutableStateOf<Nachricht?>(null) }
    var meldung by remember { mutableStateOf("") }
    var bearbeite by remember { mutableStateOf<Nachricht?>(null) }
    // Was im Feld stand, bevor „Bearbeiten“ es mit dem alten Text füllte. Kommt nach Speichern oder Abbrechen zurück.
    var entwurf by remember { mutableStateOf("") }
    var zuLoeschen by remember { mutableStateOf<Nachricht?>(null) }
    var waehlerVon by remember { mutableStateOf<Nachricht?>(null) }
    // Offenes Abstimmungsfenster: null = zu, sonst neue Abstimmung (ohne Nachricht) oder die zu bearbeitende.
    var abstimmungFenster by remember { mutableStateOf<Abstimmungsfenster?>(null) }
    var gruppeFenster by remember { mutableStateOf(false) }
    // Paket „Gruppen am PC“: das Fenster hinter dem Namen der offenen Gruppe.
    var gruppeAnsehen by remember { mutableStateOf(false) }
    // Paket „Suche, Weiterleiten, Link-Vorschau“: Weiterleiten-Blatt, Suche im Chat und über alle Chats, Sprung zu einem Treffer.
    var weiterleitenVon by remember { mutableStateOf<Nachricht?>(null) }
    // Paket „Personen am PC“: die Auswahl „Kontakt teilen“ ist offen, und wer sich weitergeben lässt oder jemanden bekommen kann.
    var teilenOffen by remember { mutableStateOf(false) }
    var teilbar by remember { mutableStateOf(emptySet<String>()) }
    var bestaetigung by remember { mutableStateOf("") }
    var chatsucheAn by remember { mutableStateOf(false) }
    var chatsucheText by remember { mutableStateOf("") }
    var chatsucheWahl by remember { mutableStateOf<String?>(null) }
    var listensuche by remember { mutableStateOf<String?>(null) }
    var listentreffer by remember { mutableStateOf(emptyList<Suchtreffer>()) }
    var springeZu by remember { mutableStateOf<String?>(null) }
    val vorschauholer = remember { Executors.newSingleThreadExecutor { r -> Thread(r, "Linkvorschau").apply { isDaemon = true } } }
    val sender = remember { Executors.newSingleThreadExecutor { r -> Thread(r, "Senden").apply { isDaemon = true } } }
    // Paket „Abschrift und Diktieren“: Das Gesagte kommt hinter den Text im Feld, gesendet wird erst mit „Senden“.
    val sprachwerk = LocalSprachwerk.current
    val diktat = remember(sprachwerk) {
        sprachwerk?.let { w ->
            Diktat(w.dienst, { text = Abschrifttext.imFeld(text, it) }, { name, wert -> logbuch.schreiben(name, wert) }, { SwingUtilities.invokeLater(it) })
        }
    }
    // Nur ob, nicht wie laut: Der Pegel ändert sich zehnmal je Sekunde und soll nicht den ganzen Chat neu zeichnen.
    val diktiert by remember(diktat) { diktat?.stand?.map { it != Diktatstand.Ruhe } ?: flowOf(false) }.collectAsState(false)
    // Fenster geschlossen: aufhören zuzuhören. Was schon aufgeschrieben wird, kommt noch ins Feld.
    DisposableEffect(diktat) {
        val abmelden = Fensterschluss.hoeren { if (diktat?.stand?.value is Diktatstand.Hoert) diktat.verwerfen() }
        onDispose(abmelden)
    }
    var nimmtAuf by remember { mutableStateOf(false) }
    var modellfenster by remember { mutableStateOf(false) }
    DisposableEffect(b) {
        val beobachter = Beobachter { stand++ }
        b.beobachten(beobachter)
        onDispose { b.nichtMehrBeobachten(beobachter) }
    }
    // Seit dem Paket „Sende-Fortschritt“: eigener Takt für den Balken, ohne den Verlauf neu zu lesen.
    var fortschritt by remember { mutableIntStateOf(0) }
    DisposableEffect(b) {
        val beobachter = Beobachter { fortschritt++ }
        b.fortschrittBeobachten(beobachter)
        onDispose { b.fortschrittNichtMehrBeobachten(beobachter) }
    }
    // Das Lesen der Ablage läuft im Hintergrund, [stand] löst es neu aus.
    var gespraeche by remember { mutableStateOf(emptyList<Gespraech>()) }
    var nachrichten by remember { mutableStateOf(emptyList<Nachricht>()) }
    var uebergabe by remember { mutableStateOf(false) }
    var geladen by remember { mutableStateOf(false) }
    // Zu welchem Gespräch [nachrichten] gehört: Kurz nach einem Wechsel stehen noch die des alten darin.
    var geladenFuer by remember { mutableStateOf<String?>(null) }
    // Paket „Stand am PC“: Haken je Mitglied an der letzten eigenen Nachricht in einer Gruppe, nur dort steht der Stand in Worten.
    var haken by remember { mutableStateOf(emptyMap<String, Zustand>()) }
    // Paket „Nicht angekommen“: eigene Nachrichten, die beim Server verfallen sind.
    var verfallene by remember { mutableStateOf(emptySet<Nachrichtenkennung>()) }
    var standOffen by remember(gewaehlt) { mutableStateOf<Nachrichtenkennung?>(null) }
    LaunchedEffect(stand, gewaehlt) {
        val ziel = gewaehlt
        val (g, n, u) = withContext(Dispatchers.IO) { Triple(b.verlauf.gespraeche(), ziel?.let { b.verlauf.nachrichten(it) }.orEmpty(), b.uebergabeOffen()) }
        val h = withContext(Dispatchers.IO) { n.lastOrNull { traegtStand(it) }?.let { b.verlauf.haken(it.gespraech, it.kennung) }.orEmpty() }
        val verfallen = withContext(Dispatchers.IO) { n.filter { b.verfall(it) != null }.map { it.kennung }.toSet() }
        gespraeche = g
        nachrichten = n
        haken = h
        verfallene = verfallen
        geladenFuer = ziel
        uebergabe = u
        geladen = true
    }
    // Paket „Meldungen“: Stumm je Gespräch (nur dieser PC), die Zeit tickt, damit Abgelaufenes wieder laut wird.
    var stumm by remember(ablage) { mutableStateOf(try { ablage?.let { Stummschaltung.lesen(it) } } catch (fehler: Exception) { logbuch.fehler("STUMM_LESEN", fehler); null } ?: Stummschaltung.KEINE) }
    var jetzt by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(30_000); jetzt = System.currentTimeMillis() } }
    fun stummSchalten(konto: String, dauer: Stummdauer?) {
        val t = System.currentTimeMillis()
        val neu = (if (dauer == null) stumm.aufheben(konto) else stumm.setzen(konto, dauer, t)).bereinigt(t)
        stumm = neu
        jetzt = t
        val a = ablage ?: return
        sender.execute {
            try {
                if (neu.leer()) a.loeschen(Stummschaltung.SCHLUESSEL) else a.schreiben(Stummschaltung.SCHLUESSEL, neu.speichern())
            } catch (fehler: Exception) {
                logbuch.fehler("STUMM_FEHLER", fehler)
            }
        }
    }
    // Windows-Meldung bei neuer Nachricht: nicht, wenn das Gespräch offen vor Augen liegt (Fenster vorn) oder stumm ist.
    // Liegen Einstellungen oder Neuigkeiten davor, sieht niemand das Gespräch: Es gilt nicht als gelesen, und es wird gemeldet.
    val vorn = LocalWindowInfo.current.isWindowFocused && sichtbar
    val meldeplan = remember { Meldeplan() }
    val vornJetzt by rememberUpdatedState(vorn)
    val stummJetzt by rememberUpdatedState(stumm)
    LaunchedEffect(gespraeche, geladen) {
        if (!geladen) return@LaunchedEffect
        val neue = meldeplan.pruefen(gespraeche.map { it.alsStand() }, stummJetzt, System.currentTimeMillis(), if (vornJetzt) gewaehlt else null, uebergabe)
        for (m in neue) melden(m)
    }
    val aktuell = gespraeche.firstOrNull { it.konto == gewaehlt }
    // Wessen geprüfter Schlüssel sich geändert hat (wie am Handy): bis „Trotzdem weiterschreiben“ geht nichts an ihn hinaus.
    var wechsel by remember(gewaehlt) { mutableStateOf(emptyList<Schluesselwechsel>()) }
    var neue by remember(gewaehlt) { mutableStateOf(emptyList<Schluesselwechsel>()) }
    LaunchedEffect(stand, aktuell) {
        val g = aktuell
        neue = withContext(Dispatchers.IO) {
            try { neueSchluessel(g, b.adresse.konto, b.neueSchluessel()) } catch (_: Exception) { emptyList() }
        }
        wechsel = withContext(Dispatchers.IO) {
            try { schluesselwechsel(g, b.adresse.konto, b::schluesselmarke) { b.vertrauen(it) } } catch (_: Exception) { emptyList() }
        }
    }
    LaunchedEffect(stand, gewaehlt) {
        teilbar = withContext(Dispatchers.IO) { try { b.teilbareKontakte().toSet() } catch (_: Exception) { emptySet() } }
    }
    // Wer ein Gespräch offen hat, hat es gelesen (sendet die Haken an die anderen, wie am Handy).
    LaunchedEffect(gewaehlt, aktuell?.ungelesen, vorn) {
        val ziel = gewaehlt
        if (vorn && ziel != null && (aktuell?.ungelesen ?: 0) > 0) withContext(Dispatchers.IO) { try { b.gelesen(ziel) } catch (_: Exception) { /* später wieder */ } }
    }
    val liste = rememberLazyListState()
    LaunchedEffect(nachrichten.size, geladenFuer) { if (nachrichten.isNotEmpty() && springeZu == null && !chatsucheAn) liste.scrollToItem(nachrichten.lastIndex) }
    // Ein Treffer aus der Liste: sobald die Nachrichten des Gesprächs da sind, einmal dorthin springen.
    // Ist der Treffer nicht (mehr) dabei, geht es ans Ende. Der Sprung bleibt nie offen, sonst liefe der Chat nicht mehr mit.
    LaunchedEffect(springeZu, nachrichten, geladenFuer) {
        val ziel = springeZu ?: return@LaunchedEffect
        if (geladenFuer != gewaehlt) return@LaunchedEffect
        val i = nachrichten.indexOfFirst { it.kennung.toString() == ziel }
        if (i >= 0) liste.scrollToItem(i) else if (nachrichten.isNotEmpty()) liste.scrollToItem(nachrichten.lastIndex)
        springeZu = null
    }
    val chatTreffer = remember(nachrichten, chatsucheText, chatsucheAn) { if (chatsucheAn) Suche.treffer(nachrichten, chatsucheText) else emptyList() }
    // Ein neues Suchwort wählt den neuesten Treffer. Danach bleibt die Wahl an der Nachricht, auch wenn neu geladen wird.
    LaunchedEffect(chatsucheText) { chatsucheWahl = chatTreffer.lastOrNull()?.kennung?.toString() }
    LaunchedEffect(chatTreffer) { chatsucheWahl = Suche.wahlBehalten(chatTreffer.map { it.kennung.toString() }, chatsucheWahl) }
    val chatsucheNr = chatTreffer.indexOfFirst { it.kennung.toString() == chatsucheWahl }.coerceAtLeast(0)
    // Gesprungen wird nur bei neuer Wahl, nicht bei jedem Neuladen: Wer vom Treffer wegscrollt, bleibt dort.
    LaunchedEffect(chatsucheWahl, chatsucheText) {
        val i = nachrichten.indexOfFirst { it.kennung.toString() == chatsucheWahl }
        if (i >= 0) liste.scrollToItem(i)
    }
    // Suche über alle Chats: kurz warten, bis zu Ende getippt ist, dann im Hintergrund lesen (nur lokal, nichts wird gemerkt).
    LaunchedEffect(listensuche, stand) {
        val such = listensuche
        if (such == null || !Suche.gueltig(such, Suche.MIN_ALLE)) { listentreffer = emptyList(); return@LaunchedEffect }
        delay(200)
        listentreffer = withContext(Dispatchers.IO) {
            val aus = ArrayList<Suchtreffer>()
            try {
                for (g in b.verlauf.gespraeche()) {
                    ensureActive()
                    for (n in b.verlauf.nachrichten(g.konto)) {
                        val text = Suche.treffertext(n, such) ?: continue
                        aus += Suchtreffer(g.konto, g.name, g.gruppe != null, n.kennung.toString(), text, n.zeit, n.richtung == Richtung.AUS)
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (fehler: Exception) {
                logbuch.fehler("SUCHE_GESCHEITERT", fehler)
            }
            aus.sortedByDescending { it.zeit }.take(Suche.MAX_TREFFER)
        }
    }
    LaunchedEffect(bestaetigung) { if (bestaetigung.isNotEmpty()) { delay(4_000); bestaetigung = "" } }

    /**
     * Führt [arbeit] im Sendefaden aus. Scheitert sie, steht der Grund (nur Name und Stelle) im Log und ein Satz im
     * Fenster. Was hinausgeht, wiederholt der Kern über den Ausgang selbst, bis es ankommt.
     */
    fun imHintergrund(ereignis: String, hinweis: String, arbeit: () -> Unit) {
        sender.execute {
            try {
                arbeit()
                logbuch.schreiben(ereignis)
            } catch (fehler: Exception) {
                logbuch.fehler(ereignis + "_GESCHEITERT", fehler)
                meldung = hinweis
            }
        }
    }

    /** Verlässt das Bearbeiten und gibt dem Feld den Entwurf von vorher zurück. */
    fun bearbeitenBeenden() {
        if (bearbeite == null) return
        bearbeite = null
        text = entwurf
        entwurf = ""
    }

    /** Beim Wechsel des Gesprächs: Antwort, Bearbeiten und Text gehören zum alten. */
    fun gespraechWechseln(ziel: String?) {
        // Gleich hier, nicht erst wenn der Knopf verschwindet: Ein Text, der gerade fertig wird, käme sonst in den neuen Chat.
        diktat?.verwerfen()
        gewaehlt = ziel
        antwortAuf = null
        bearbeite = null
        entwurf = ""
        text = ""
        chatsucheAn = false
        chatsucheText = ""
        bestaetigung = ""
        springeZu = null
        teilenOffen = false
        gruppeAnsehen = false
    }
    LaunchedEffect(wunsch) {
        val ziel = wunsch ?: return@LaunchedEffect
        if (ziel != gewaehlt) gespraechWechseln(ziel)
        wunschErledigt()
    }

    /** Fehlt noch der Name vom Handy, steht das im Fenster, und es geht nichts hinaus. */
    fun nameFehlt(): Boolean = !b.kontaktcodeBereit().also {
        if (!it) meldung = "Dein Handy hat diesem PC noch nicht gesagt, wie du heißt. Bitte am Handy erledigen oder es gleich noch einmal versuchen."
    }

    /** Ja oder Nein auf eine Kontaktfrage. Ein zweiter Klick tut nichts, die Blase zeigt dann schon die Antwort. */
    fun kontaktAntworten(n: Nachricht, ja: Boolean) {
        meldung = ""
        if (ja && nameFehlt()) return
        imHintergrund("KONTAKTFRAGE_BEANTWORTET", "Die Antwort ließ sich nicht senden.") {
            if (b.verlauf.nachricht(n.gespraech, n.kennung)?.let(b::kannKontaktAntworten) == true) b.kontaktAntworten(n.gespraech, n.kennung, ja)
        }
    }

    /** Ja oder Nein auf eine Einladung in eine Gruppe. Bei Ja kommt die Gruppe von selbst in die Liste. */
    fun einladungAntworten(n: Nachricht, ja: Boolean) {
        meldung = ""
        imHintergrund("EINLADUNG_BEANTWORTET", "Die Antwort ließ sich nicht senden.") {
            if (b.verlauf.nachricht(n.gespraech, n.kennung)?.let(b::kannEinladungAntworten) == true) b.einladungAntworten(n.gespraech, n.kennung, ja)
        }
    }

    fun kontakttaten(n: Nachricht) = Kontakttaten(
        antworten = { if (n.art == Nachrichtenart.EINLADUNG) einladungAntworten(n, it) else kontaktAntworten(n, it) },
        hinzufuegen = {
            meldung = ""
            if (!nameFehlt()) {
                imHintergrund("KONTAKTKARTE_HINZUGEFUEGT", "Der Kontakt ließ sich nicht hinzufügen.") {
                    val konto = b.kontaktkarteHinzufuegen(n.gespraech, n.kennung)
                    // Im Sendefaden kann vorher ein großes Video dran sein: Wer inzwischen woanders ist oder schreibt, bleibt dort.
                    SwingUtilities.invokeLater { if (gewaehlt == n.gespraech && text.isBlank()) gespraechWechseln(konto) }
                }
            }
        },
        schreiben = { n.kontakt?.code?.konto?.let { gespraechWechseln(it) } },
    )

    fun ausfuehren(aktion: Aktion, n: Nachricht) {
        meldung = ""
        when (aktion) {
            Aktion.ANTWORTEN -> { bearbeitenBeenden(); antwortAuf = n }
            Aktion.BEARBEITEN -> {
                diktat?.verwerfen()
                antwortAuf = null
                if (bearbeite == null) entwurf = text
                bearbeite = n
                text = n.text.orEmpty()
            }
            Aktion.KOPIEREN -> n.text?.let {
                if (inZwischenablage(it)) bestaetigung = "Text kopiert."
                else { bestaetigung = ""; meldung = "Der Text ließ sich nicht kopieren. Bitte noch einmal versuchen." }
            }
            Aktion.WEITERLEITEN -> weiterleitenVon = n
            Aktion.WAEHLER -> waehlerVon = n
            Aktion.ABSTIMMUNG_BEARBEITEN -> abstimmungFenster = Abstimmungsfenster(n)
            Aktion.ABSTIMMUNG_BEENDEN -> imHintergrund("ABSTIMMUNG_BEENDET", "Die Abstimmung ließ sich nicht beenden.") { b.abstimmungBeenden(n.gespraech, n.kennung) }
            Aktion.BEI_MIR_LOESCHEN, Aktion.FUER_ALLE_LOESCHEN -> zuLoeschen = n
        }
    }

    fun senden() {
        val ziel = gewaehlt ?: return
        // Während des Diktats heißt Enter „Fertig“, und solange der Text noch kommt, geht nichts Halbes hinaus.
        if (diktat != null && diktat.stand.value != Diktatstand.Ruhe) {
            diktat.fertig()
            return
        }
        val t = text.trim()
        if (t.isEmpty()) return
        val alt = bearbeite
        if (alt != null) {
            // Das Feld bleibt, bis der Kern die Bearbeitung angenommen hat: Ist die Frist (wie am Handy) inzwischen
            // abgelaufen, sagt es das Fenster, und der neue Text ist nicht weg.
            imHintergrund("BEARBEITET", "Die Nachricht lässt sich nicht mehr bearbeiten (zu alt oder schon gelöscht). Der Text steht noch im Feld.") {
                b.bearbeiten(alt.gespraech, alt.kennung, t)
                if (bearbeite?.kennung == alt.kennung) bearbeitenBeenden()
            }
            return
        }
        val auf = antwortAuf
        text = ""
        antwortAuf = null
        // Nacheinander, damit die Reihenfolge bleibt. [schreiben] legt die Nachricht sofort in den Ausgang.
        sender.execute {
            try {
                val gesendet = b.schreiben(ziel, t, auf?.kennung)
                // Die Nachricht ist unterwegs. Steht ein https-Link darin, holt dieser PC Titel und Bild und schickt sie als Zusatz hinterher.
                if (einstellungen?.linkvorschau != false) vorschauholer.execute { vorschauHolen(b, ziel, gesendet.kennung, t) }
            } catch (fehler: Exception) {
                logbuch.fehler("SENDEN_GESCHEITERT", fehler)
            }
        }
    }

    fun dateienSenden(dateien: List<File>) {
        val ziel = gewaehlt ?: return
        if (dateien.isEmpty()) return
        antwortAuf = null
        sender.execute {
            for (datei in dateien) try {
                // Am Inhalt erkannt: Bilder als Foto (ohne Dateinamen), alles andere, auch Videos, als Datei mit Namen.
                when (val s = Sendeplan.planen(datei)) {
                    is Sendung.Foto ->
                        b.anhangSenden(ziel, s.jpeg.inputStream(), s.jpeg.size.toLong(), Fotoaufbereitung.ART)
                    is Sendung.Datei ->
                        datei.inputStream().use { b.anhangSenden(ziel, it, datei.length(), s.art, s.name) }
                }
            } catch (fehler: Exception) {
                logbuch.fehler("DATEI_GESCHEITERT", fehler)
                meldung = "Die Datei ließ sich nicht senden (zu groß, nicht lesbar oder kein Netz)."
            }
        }
    }

    /** Eigene Auswahl je Knopf: Foto (mehrere Bilder), Video (mehrere), Datei (alles). */
    fun auswaehlen(titel: String, endungen: Set<String>?) {
        val dialog = FileDialog(null as Frame?, titel, FileDialog.LOAD)
        dialog.isMultipleMode = true
        if (endungen != null) dialog.setFilenameFilter { _, n -> n.substringAfterLast('.', "").lowercase() in endungen }
        dialog.isVisible = true
        // Der Windows-Dialog ignoriert den Filter oft, darum nach der Wahl prüfen.
        val gewaehlt = dialog.files.filter { endungen == null || it.extension.lowercase() in endungen }
        if (gewaehlt.size < dialog.files.size) meldung = "Es gehen nur " + (if (endungen == Anhangarten.VIDEOS) "Videos" else "Bilder") + " über diesen Knopf, andere Dateien über „Mehr“."
        dateienSenden(gewaehlt)
    }
    fun fotoSenden() = auswaehlen("Fotos senden", Anhangarten.BILDER)
    fun videoSenden() = auswaehlen("Videos senden", Anhangarten.VIDEOS)
    fun dateiSenden() = auswaehlen("Datei senden", null)

    /** Strg+V: kopierte Dateien oder ein kopiertes Bild gehen als Anhang, sonst fügt das Feld Text ein. */
    var einfuegeFrage by remember { mutableStateOf<Eingefuegt?>(null) }
    fun einfuegen(): Boolean {
        if (gewaehlt == null) return false
        val z = Zwischenablage.lesen() ?: return false
        einfuegeFrage = z
        return true
    }
    fun einfuegenSenden(z: Eingefuegt) {
        val ziel = gewaehlt ?: return
        when (z) {
            is Eingefuegt.Dateien -> dateienSenden(z.dateien)
            is Eingefuegt.Bild -> {
                antwortAuf = null
                sender.execute {
                    try {
                        val jpeg = Fotoaufbereitung.aufbereiten(z.png) ?: error("Kein Bild")
                        b.anhangSenden(ziel, jpeg.inputStream(), jpeg.size.toLong(), Fotoaufbereitung.ART)
                    } catch (fehler: Exception) {
                        logbuch.fehler("EINFUEGEN_GESCHEITERT", fehler)
                        meldung = "Das Bild ließ sich nicht senden."
                    }
                }
            }
        }
    }

    einfuegeFrage?.let { z ->
        AlertDialog(
            onDismissRequest = { einfuegeFrage = null },
            title = { Text("Einfügen und senden?") },
            text = { Text(if (z is Eingefuegt.Dateien) (if (z.dateien.size == 1) "Die kopierte Datei „${z.dateien[0].name}“ senden." else "${z.dateien.size} kopierte Dateien senden.") else "Das kopierte Bild als Foto senden.", style = MaterialTheme.typography.bodyMedium) },
            confirmButton = { TextButton(onClick = { einfuegeFrage = null; einfuegenSenden(z) }) { Text("Senden") } },
            dismissButton = { TextButton(onClick = { einfuegeFrage = null }) { Text("Abbrechen") } },
            shape = RoundedCornerShape(Rundung.blatt),
        )
    }

    val f = LocalFarben.current
    val verbindung = remember(stand) { b.verbindung }
    val offline = verbindung == Verbindung.KEIN_NETZ
    val letzteEigene = remember(nachrichten) { nachrichten.lastOrNull { traegtStand(it) }?.kennung }
    val mitgliedsstaende = remember(haken, aktuell, gespraeche) { mitgliedsstaende(haken, aktuell, gespraeche) }
    if (standOffen != null && standOffen == letzteEigene && mitgliedsstaende.isNotEmpty()) StandDialog(mitgliedsstaende, offline) { standOffen = null }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val schmal = maxWidth < (PcMasse.EINSPALTIG_UNTER - PcMasse.LEISTE).dp
        Row(Modifier.fillMaxSize()) {
            if (!schmal || aktuell == null) {
                Column(
                    (if (schmal) Modifier.fillMaxWidth() else Modifier.width(PcMasse.LISTE.dp)).fillMaxHeight().padding(horizontal = 16.dp, vertical = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Chats", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
                        Symbolknopf(Symbolform.LUPE, "In allen Chats suchen") { listensuche = if (listensuche == null) "" else null }
                        Symbolknopf(Symbolform.GRUPPE_NEU, "Neue Gruppe") { gruppeFenster = true }
                    }
                    when (verbindung) {
                        Verbindung.VERBUNDEN -> Unit
                        Verbindung.VERBINDET -> Hinweis("Verbinde …")
                        Verbindung.KEIN_NETZ -> Hinweis("Kein Netz, ich versuche es weiter.", warnung = true)
                        Verbindung.ABGEMELDET -> Hinweis("Der Server kennt diesen PC nicht mehr. Die Chats hier bleiben. Bitte in den Einstellungen abmelden und neu koppeln.", warnung = true)
                        Verbindung.AUS -> Hinweis("Nicht verbunden.", warnung = true)
                    }
                    if (uebergabe) Hinweis("Übertrage Verlauf vom Handy …")
                    if (meldung.isNotEmpty() && aktuell == null) Hinweis(meldung, warnung = true)
                    if (gespraeche.isEmpty() && !uebergabe) {
                        Text("Noch keine Gespräche. Das Handy schickt sie nach dem Koppeln, es muss dafür online sein.", style = MaterialTheme.typography.bodyMedium, color = f.leise)
                    }
                    val such = listensuche
                    if (such != null) {
                        Listensuche(
                            such, { listensuche = it }, listentreffer,
                            oeffnen = { t ->
                                // Im schon offenen Chat nur springen, der angefangene Text bleibt stehen.
                                if (t.konto != gewaehlt) gespraechWechseln(t.konto) else { chatsucheAn = false; chatsucheText = "" }
                                springeZu = t.kennung
                                listensuche = null
                            },
                            zu = { listensuche = null }, modifier = Modifier.weight(1f).fillMaxWidth(),
                        )
                    } else LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(4.dp)) {
                        items(gespraeche, key = { it.konto }) { g ->
                            val name = gespraechsname(g.konto, g.name, g.gruppe != null)
                            Karte(Modifier.fillMaxWidth(), gewaehlt = g.konto == gewaehlt, aktion = { gespraechWechseln(g.konto) }) {
                                Bildchen(g.name.ifBlank { "?" }, gruppe = g.gruppe != null)
                                Column(Modifier.weight(1f)) {
                                    Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    g.letzte?.let { l ->
                                        Text(vorschau(l), style = MaterialTheme.typography.bodySmall, color = f.leise, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                                if (stumm.stumm(g.konto, jetzt)) Zeichen(Symbolform.GLOCKE_AUS, f.leise, 18.dp)
                                if (g.ungelesen > 0) Zahl(g.ungelesen, stumm = stumm.stumm(g.konto, jetzt))
                            }
                        }
                    }
                }
                if (!schmal) Box(Modifier.width(1.dp).fillMaxHeight().background(f.linie))
            }
            if (!schmal || aktuell != null) {
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    val ziel = gewaehlt
                    if (ziel == null || aktuell == null) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("Links ein Gespräch wählen.", style = MaterialTheme.typography.bodyLarge, color = f.leise)
                        }
                        return@Column
                    }
                    // Kopfzeile: Zurück (nur einspaltig), Bildchen, Name, Anrufen (nur 1:1, wenn RingRTC da ist).
                    Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (schmal) Symbolknopf(Symbolform.ZURUECK, "Zurück zu den Chats") { gespraechWechseln(null) }
                        // Zu zweit führt ein Klick auf den Namen zur Seite dieses Menschen (gemeinsame Gruppen, Name ändern),
                        // in einer Gruppe zum Fenster mit den Mitgliedern.
                        Row(
                            Modifier.weight(1f).clip(RoundedCornerShape(Rundung.klein)).klickbar(if (aktuell.gruppe == null) "Person ansehen" else "Wer ist in der Gruppe?") { if (aktuell.gruppe == null) personZeigen(ziel) else gruppeAnsehen = true }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Bildchen(aktuell.name.ifBlank { "?" }, gruppe = aktuell.gruppe != null, groesse = 38.dp)
                            Text(gespraechsname(aktuell.konto, aktuell.name, aktuell.gruppe != null), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Symbolknopf(Symbolform.LUPE, "Im Chat suchen") { chatsucheAn = !chatsucheAn; if (!chatsucheAn) chatsucheText = "" }
                        Glocke(stumm.bis(ziel, jetzt)) { stummSchalten(ziel, it) }
                        // Nur 1:1. Die Ansicht kommt als eigenes Fenster (Anrufansicht), Bild senden folgt mit der Kamera.
                        // Fehlt RingRTC, bleibt der Knopf sichtbar, aber grau (statt zu verschwinden).
                        if (aktuell.gruppe == null) Symbolknopf(Symbolform.HOERER, if (telefon != null) "Anrufen" else "Anrufen (am PC nicht eingerichtet)", aktiv = telefon != null) { telefon?.anrufen(ziel) }
                    }
                    Trenner()
                    if (chatsucheAn) {
                        Chatsuche(
                            chatsucheText, { chatsucheText = it }, chatTreffer.size, chatsucheNr,
                            springen = { vor -> if (chatTreffer.isNotEmpty()) chatsucheWahl = chatTreffer[(chatsucheNr + (if (vor) 1 else -1)).mod(chatTreffer.size)].kennung.toString() },
                            zu = { chatsucheAn = false; chatsucheText = "" },
                        )
                        Trenner()
                    }
                    CompositionLocalProvider(LocalSuchwort provides if (chatsucheAn) chatsucheText else "") {
                    LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = liste, horizontalAlignment = Alignment.CenterHorizontally, contentPadding = PaddingValues(vertical = 14.dp)) {
                        items(nachrichten, key = { it.kennung.toString() }) { n ->
                            if (n.art == Nachrichtenart.HINWEIS) Hinweiszeile(n.text.orEmpty()) else Nachrichtenzeile(
                                n, aktuell, b, stand,
                                sendet = remember(fortschritt, stand) { if (n.richtung == Richtung.AUS) b.sendefortschritt(n.gespraech, n.kennung) else null },
                                reagieren = { e -> imHintergrund("REAKTION", "Die Reaktion ließ sich nicht senden.") { b.reagieren(n.gespraech, n.kennung, e) } },
                                antippen = { i -> imHintergrund("STIMME", "Die Stimme ließ sich nicht abgeben.") { b.antwortAntippen(n.gespraech, n.kennung, i) } },
                                ausfuehren = { ausfuehren(it, n) },
                                kontakt = kontakttaten(n),
                                letzte = n.kennung == letzteEigene,
                                haken = if (n.kennung == letzteEigene) mitgliedsstaende else emptyList(),
                                offline = offline,
                                verfallen = n.kennung in verfallene,
                                standAnsehen = { standOffen = n.kennung },
                            )
                        }
                    }
                    }
                    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Column(Modifier.widthIn(max = PcMasse.INHALT_MAX.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            // Fehler beim Senden zeigt der Chat selbst, die Liste ist einspaltig ja nicht zu sehen.
                            if (meldung.isNotEmpty()) Hinweis(meldung, warnung = true)
                            if (bestaetigung.isNotEmpty()) Hinweis(bestaetigung)
                            // Wer nicht mehr in der Gruppe ist, liest nach, schreibt aber nicht mehr hinein.
                            if (aktuell.gruppe?.aktiv == false) {
                                Hinweis(NICHT_MEHR_DABEI)
                                return@Column
                            }
                            antwortAuf?.let { a ->
                                Row(
                                    Modifier.fillMaxWidth().clip(RoundedCornerShape(Rundung.mittel)).background(f.blauHell).padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Zeichen(Symbolform.ANTWORTEN, f.blau, 18.dp)
                                    Text((a.text ?: "Anhang").take(60), modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Symbolknopf(Symbolform.SCHLIESSEN, "Antwort abbrechen", f.leise) { antwortAuf = null }
                                }
                            }
                            bearbeite?.let {
                                Row(
                                    Modifier.fillMaxWidth().clip(RoundedCornerShape(Rundung.mittel)).background(f.bernsteinHell).padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text("Nachricht bearbeiten, Enter speichert", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = f.aufBernsteinHell)
                                    Symbolknopf(Symbolform.SCHLIESSEN, "Bearbeiten abbrechen", f.leise) { bearbeitenBeenden() }
                                }
                            }
                            val zuZweitGesperrt = wechsel.isNotEmpty() && aktuell.gruppe == null
                            if (wechsel.isNotEmpty()) {
                                Wechselhinweis(wechsel, zuZweit = aktuell.gruppe == null) {
                                    val wer = wechsel
                                    imHintergrund("SCHLUESSEL_ANGENOMMEN", "Der neue Schlüssel ließ sich nicht annehmen.") { wer.forEach { b.aenderungAnnehmen(it.konto, it.marke) }; stand++ }
                                }
                            }
                            if (neue.isNotEmpty()) {
                                NeuerSchluesselHinweis(neue) {
                                    val wer = neue
                                    imHintergrund("SCHLUESSEL_GESEHEN", "Der Hinweis ließ sich nicht schließen.") { wer.forEach { b.neuenSchluesselGesehen(it.konto, it.marke) }; stand++ }
                                }
                            }
                            if (diktat != null) Diktatzeile(diktat)
                            if (!zuZweitGesperrt) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                // Foto, Video, Sprache und Mehr wie am Handy (Datei, Abstimmung).
                                if (bearbeite == null) {
                                    Symbolknopf(Symbolform.GALERIE, "Foto senden, auch mehrere") { fotoSenden() }
                                    Symbolknopf(Symbolform.VIDEO, "Video senden") { videoSenden() }
                                }
                                Box {
                                    var plus by remember { mutableStateOf(false) }
                                    Symbolknopf(Symbolform.MEHR, "Mehr: Datei, Abstimmung oder Kontakt") { plus = true }
                                    DropdownMenu(plus, { plus = false }) {
                                        DropdownMenuItem(text = { Text("Datei …") }, leadingIcon = { Zeichen(Symbolform.DATEI, groesse = 20.dp) }, onClick = { plus = false; dateiSenden() })
                                        if (b.kannReagierenIn(ziel)) {
                                            DropdownMenuItem(text = { Text("Abstimmung …") }, leadingIcon = { Zeichen(Symbolform.ABSTIMMUNG, groesse = 20.dp) }, onClick = { plus = false; abstimmungFenster = Abstimmungsfenster(null) })
                                        }
                                        if (ziel in teilbar) {
                                            DropdownMenuItem(text = { Text("Kontakt teilen …") }, leadingIcon = { Zeichen(Symbolform.TEILEN, groesse = 20.dp) }, onClick = { plus = false; teilenOffen = true })
                                        }
                                    }
                                }
                                Eingabe(text, if (bearbeite != null) "Neuer Text" else "Nachricht", { text = it }, Modifier.weight(1f), einfuegen = if (bearbeite == null) ::einfuegen else null,
                                    // Der Knopf hängt am Gespräch: Verschwindet er (anderer Chat, Bearbeiten), endet auch das Diktat.
                                    hinten = if (diktat != null && sprachwerk != null && bearbeite == null && sprachwerk.moeglich()) {
                                        { Diktierknopf(diktat, ziel, sprachwerk, aktiv = !nimmtAuf) { modellfenster = true } }
                                    } else null) { senden() }
                                if (bearbeite == null) Sprachknopf(b, ziel, antwortAuf, sender, verborgen = diktiert, { nimmtAuf = it }) { antwortAuf = null }
                                Sendeknopf(text.isNotBlank() && !diktiert, if (bearbeite != null) "Speichern" else "Senden") { senden() }
                            }
                            if (!zuZweitGesperrt) Text(if (bearbeite != null) "Enter speichern · Umschalt+Enter neue Zeile" else "Enter senden · Umschalt+Enter neue Zeile", style = MaterialTheme.typography.labelSmall, color = f.leise, modifier = Modifier.align(Alignment.CenterHorizontally))
                        }
                    }
                }
            }
        }
    }
    if (modellfenster && sprachwerk != null) SprachmodellDialog(sprachwerk.dienst) { modellfenster = false }
    zuLoeschen?.let { n ->
        LoeschenDialog(
            fuerAlleMoeglich = b.kannFuerAlleLoeschen(n),
            loeschen = { fuerAlle ->
                zuLoeschen = null
                if (bearbeite?.kennung == n.kennung) bearbeitenBeenden()
                if (antwortAuf?.kennung == n.kennung) antwortAuf = null
                imHintergrund(if (fuerAlle) "GELOESCHT_FUER_ALLE" else "GELOESCHT_BEI_MIR", "Die Nachricht ließ sich nicht löschen.") { b.loeschen(n.gespraech, n.kennung, fuerAlle) }
            },
            abbrechen = { zuLoeschen = null },
        )
    }
    weiterleitenVon?.let { n ->
        WeiterleitenDialog(
            ziele = gespraeche.filter { b.kannReagierenIn(it.konto) },
            weiter = { ziel ->
                weiterleitenVon = null
                val name = gespraechsname(ziel.konto, ziel.name, ziel.gruppe != null)
                imHintergrund("WEITERGELEITET", "Das Weiterleiten hat nicht geklappt (zu groß, nicht mehr da oder Schlüssel geändert).") {
                    b.weiterleiten(n.gespraech, n.kennung, ziel.konto)
                    bestaetigung = "Weitergeleitet an $name."
                }
            },
            abbrechen = { weiterleitenVon = null },
        )
    }
    if (teilenOffen && aktuell != null) {
        val an = aktuell.konto
        KontaktTeilenDialog(
            partner = gespraechsname(an, aktuell.name, false),
            menschen = Personen.liste(gespraeche.filter { it.konto != an && it.konto in teilbar }.map { it.konto to it.name }, emptyList(), b.adresse.konto),
            fragen = { wen ->
                teilenOffen = false
                imHintergrund("KONTAKT_GETEILT", "Der Kontakt ließ sich nicht teilen.") { b.kontaktTeilen(an, wen.konto) }
            },
            abbrechen = { teilenOffen = false },
        )
    }
    waehlerVon?.let { n ->
        // Der neueste Stand, nicht der beim Öffnen des Menüs.
        // Bearbeitet oder gelöscht (auch vom Handy aus): Dann gibt es nichts mehr zu zeigen, das Fenster geht zu.
        val aktuelleN = nachrichten.firstOrNull { it.kennung == n.kennung && it.geloescht == null }
        val a = aktuelleN?.abstimmung
        if (a == null) waehlerVon = null else WaehlerDialog(a, { konto -> stimmname(konto, b.adresse.konto, aktuell) }) { waehlerVon = null }
    }
    abstimmungFenster?.let { fenster ->
        val ziel = gewaehlt
        val alt = fenster.alt
        AbstimmungDialog(
            vorher = alt?.abstimmung?.let { Abstimmungsentwurf(alt.text.orEmpty(), it.antworten, it.mehrere) },
            senden = { e ->
                abstimmungFenster = null
                if (ziel == null) return@AbstimmungDialog
                if (alt == null) {
                    imHintergrund("ABSTIMMUNG_GESENDET", "Die Abstimmung ließ sich nicht senden.") { b.abstimmungSenden(ziel, e.frage, e.antworten, e.mehrere) }
                } else {
                    imHintergrund("ABSTIMMUNG_BEARBEITET", "Die Abstimmung lässt sich nicht mehr bearbeiten (beendet oder gelöscht).") { b.abstimmungBearbeiten(alt.gespraech, alt.kennung, e.frage, e.antworten, e.mehrere) }
                }
            },
            abbrechen = { abstimmungFenster = null },
        )
    }
    val offeneGruppe = aktuell?.gruppe
    if (gruppeAnsehen && offeneGruppe != null) {
        Gruppenfenster(b, offeneGruppe, gespraeche, einladbar = teilbar) { gruppeAnsehen = false }
    }
    if (gruppeFenster) {
        GruppeDialog(
            kontakte = gespraeche.filter { it.gruppe == null },
            anlegen = { name, mitglieder ->
                gruppeFenster = false
                sender.execute {
                    try {
                        gespraechWechseln(b.gruppeAnlegen(name, mitglieder))
                        logbuch.schreiben("GRUPPE_ANGELEGT", mitglieder.size)
                    } catch (fehler: Exception) {
                        logbuch.fehler("GRUPPE_GESCHEITERT", fehler)
                        meldung = "Die Gruppe ließ sich nicht anlegen."
                    }
                }
            },
            abbrechen = { gruppeFenster = false },
        )
    }
}

/**
 * Holt die Vorschau des ersten https-Links in [text] und hängt sie an die eigene Nachricht. Scheitert still, dann bleibt
 * es beim Text. In der Demoansicht ([Briefdienst.beispiel]) fragt niemand das Netz.
 */
internal fun vorschauHolen(b: Briefdienst, konto: String, kennung: Nachrichtenkennung, text: String, holen: (String) -> Linkvorschau? = { Linkholer.holen(it) }) {
    if (b.beispiel) return
    try {
        val ziel = Textlinks.finden(text).map { it.adresse }.firstOrNull { it.startsWith("https://", ignoreCase = true) }
            ?.let { "https://" + it.substring(8) } ?: return
        val vorschau = holen(ziel) ?: return
        b.vorschauAnhaengen(konto, kennung, vorschau)
        logbuch.schreiben("LINKVORSCHAU_GEHOLT")
    } catch (fehler: Exception) {
        logbuch.fehler("LINKVORSCHAU_GESCHEITERT", fehler)
    }
}

/** Das Abstimmungsfenster: [alt] ist die Abstimmung, die bearbeitet wird, null für eine neue. */
internal class Abstimmungsfenster(val alt: Nachricht?)

/** Kurzer Text für die Karte in der Liste. */
private fun vorschau(n: Nachricht): String = (if (n.richtung == Richtung.AUS) "Du: " else "") +
    when (n.art) {
        Nachrichtenart.ANHANG -> n.text?.ifBlank { null } ?: "Anhang"
        else -> nachrichtentext(n).orEmpty().lineSequence().firstOrNull().orEmpty()
    }

/** Schreibfeld „Ruhig“: weiß mit feinem Rahmen, beim Schreiben blauer Rand (sichtbarer Fokus). Enter sendet, Umschalt+Enter neue Zeile. */
@Composable
private fun Eingabe(text: String, platzhalter: String, aendern: (String) -> Unit, modifier: Modifier, einfuegen: (() -> Boolean)? = null, hinten: (@Composable () -> Unit)? = null, senden: () -> Unit) {
    val f = LocalFarben.current
    // Eigener Stand mit Schreibmarke, damit Umschalt+Enter die neue Zeile an der richtigen Stelle einfügt.
    var wert by remember { mutableStateOf(TextFieldValue(text)) }
    if (wert.text != text) wert = TextFieldValue(text, TextRange(text.length))
    OutlinedTextField(
        wert,
        { wert = it; aendern(it.text) },
        modifier = modifier.onPreviewKeyEvent { e ->
            val enter = e.key == Key.Enter || e.key == Key.NumPadEnter
            when {
                einfuegen != null && e.type == KeyEventType.KeyDown && e.key == Key.V && (e.isCtrlPressed || e.isMetaPressed) && !e.isShiftPressed && !e.isAltPressed -> einfuegen()
                e.type != KeyEventType.KeyDown || !enter -> false
                e.isShiftPressed -> {
                    val von = wert.selection.min
                    val neu = wert.text.replaceRange(von, wert.selection.max, "\n")
                    wert = TextFieldValue(neu, TextRange(von + 1))
                    aendern(neu)
                    true
                }
                else -> {
                    senden()
                    true
                }
            }
        },
        textStyle = MaterialTheme.typography.bodyLarge,
        placeholder = { Text(platzhalter, style = MaterialTheme.typography.bodyLarge, color = f.leise) },
        trailingIcon = hinten,
        maxLines = 6,
        shape = RoundedCornerShape(Rundung.gross),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = f.blau, unfocusedBorderColor = f.linie, focusedContainerColor = f.karte, unfocusedContainerColor = f.karte,
            cursorColor = f.blau, focusedTextColor = f.tinte, unfocusedTextColor = f.tinte,
        ),
    )
}

/**
 * Eine Nachricht als Blase, höchstens [PcMasse.INHALT_MAX] breit und mittig. Beim Überfahren mit der Maus erscheint
 * über der Blase eine kleine Leiste mit Antworten, Reaktionen und „Mehr“ (am Handy: lange drücken). Rechtsklick
 * öffnet dasselbe Menü (Entwurf A vom 19.12.2026). Für alle gelöschte Nachrichten bleiben als Platzhalter stehen.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun Nachrichtenzeile(
    n: Nachricht,
    g: Gespraech,
    b: Briefdienst,
    stand: Int,
    /** Seit dem Paket „Sende-Fortschritt“: wie weit der eigene Anhang beim Hochladen ist. */
    sendet: Sendefortschritt?,
    reagieren: (String) -> Unit,
    antippen: (Int) -> Unit,
    ausfuehren: (Aktion) -> Unit,
    kontakt: Kontakttaten,
    /** Die letzte eigene Nachricht: Ihr Stand steht in Worten da, in Gruppen mit [haken] je Mitglied. */
    letzte: Boolean,
    haken: List<Mitgliedsstand>,
    offline: Boolean,
    verfallen: Boolean,
    standAnsehen: () -> Unit,
) {
    val f = LocalFarben.current
    val eigen = n.richtung == Richtung.AUS
    val quelle = remember { MutableInteractionSource() }
    val ueber by quelle.collectIsHoveredAsState()
    var menue by remember { mutableStateOf(false) }
    // Erst beim Öffnen fragen: Ob sich etwas noch bearbeiten lässt, hängt auch an der Uhr.
    val punkte = if (menue) aktionen(b, n) else emptyList()
    val hatMenue = n.geloescht == null
    // Beim Überfahren liegt die Zeile über den Nachbarn, damit ihre kleine Leiste nach oben über den Rand darf.
    Box(
        Modifier.zIndex(if (ueber) 1f else 0f).widthIn(max = PcMasse.INHALT_MAX.dp).fillMaxWidth().hoverable(quelle)
            .onPointerEvent(PointerEventType.Press) { e -> if (hatMenue && e.buttons.isSecondaryPressed) menue = true }
            .padding(horizontal = 16.dp, vertical = 5.dp),
    ) {
        Column(Modifier.align(if (eigen) Alignment.CenterEnd else Alignment.CenterStart).fillMaxWidth(0.78f), horizontalAlignment = if (eigen) Alignment.End else Alignment.Start) {
            Blase(eigen) {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    if (g.gruppe != null && !eigen) Text(absendername(n, g), style = MaterialTheme.typography.labelMedium, color = f.blau)
                    if (n.geloescht != null) {
                        Text(if (n.geloescht == Loeschart.BEI_MIR) "Du hast diese Nachricht gelöscht" else "Nachricht gelöscht", style = MaterialTheme.typography.bodyLarge, fontStyle = FontStyle.Italic, color = f.leise)
                        return@Column
                    }
                    n.zitat?.let { z ->
                        Row(Modifier.clip(RoundedCornerShape(Rundung.klein)).background(f.grund).padding(horizontal = 8.dp, vertical = 4.dp)) {
                            Text(z.vorschau, style = MaterialTheme.typography.bodySmall, color = f.leise, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    val textfarbe = if (eigen) f.aufBernsteinHell else f.tinte
                    val suchwort = LocalSuchwort.current
                    // Links anklickbar, Suchtreffer hinterlegt (wie am Handy).
                    fun verlinkt(t: String) = Suche.hervorheben(Textlinks.markieren(t), suchwort, f.bernstein, f.aufBernstein)
                    val abstimmung = n.abstimmung
                    // Hängt am Verlauf ([stand]): beantwortet, abgelaufen, inzwischen hinzugefügt.
                    val lage = remember(n, stand) { kontaktlage(b, n) }
                    when {
                        n.art == Nachrichtenart.ANHANG -> {
                            Anhangsansicht(b, n, stand)
                            sendet?.let { Sendebalken(it, textfarbe) }
                            nachrichtentext(n)?.let { Text(verlinkt(it), style = MaterialTheme.typography.bodyLarge, color = textfarbe) }
                        }
                        n.art == Nachrichtenart.ABSTIMMUNG && abstimmung != null ->
                            Abstimmungskarte(n.text ?: "Abstimmung", abstimmung, b.adresse.konto, b.kannAbstimmen(n), antippen)
                        n.art == Nachrichtenart.EINLADUNG && lage != null ->
                            Einladungsinhalt(n.text, gespraechsname(g.konto, g.name, false), lage, textfarbe, kontakt.antworten)
                        lage != null ->
                            Kontaktinhalt(n.art == Nachrichtenart.KONTAKTFRAGE, n.text.orEmpty(), gespraechsname(g.konto, g.name, false), lage, textfarbe, kontakt)
                        else -> {
                            nachrichtentext(n)?.let { Text(verlinkt(it), style = MaterialTheme.typography.bodyLarge, color = textfarbe) }
                            if (n.art == Nachrichtenart.TEXT) n.linkvorschau?.let { Linkkarte(it, aufBernstein = eigen) }
                        }
                    }
                    Row(Modifier.align(Alignment.End), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(uhrzeit(n.zeit) + if (n.bearbeitet != null) " · bearbeitet" else "", style = MaterialTheme.typography.labelSmall, color = f.leise)
                        if (traegtStand(n)) {
                            // Beim Hochladen sagt es der Balken, ohne Netz die Zeile unter der Blase: Dann reicht das Zeichen.
                            val wort = if (haken.isEmpty()) standwort(n.zustand, n.sprache) else Gruppenstand(haken).wort()
                            wort?.let { Standanzeige(it, mitWort = letzte && sendet == null && !(offline && n.zustand == Zustand.WARTET), ansehen = if (haken.isEmpty()) null else standAnsehen) }
                        }
                    }
                }
            }
            val reaktionen = reaktionszeile(n.reaktionen.map { it.emoji })
            if (reaktionen.isNotEmpty()) {
                Box(Modifier.padding(top = 2.dp).clip(RoundedCornerShape(Rundung.klein)).background(f.karte).border(1.dp, f.linie, RoundedCornerShape(Rundung.klein)).padding(horizontal = 8.dp, vertical = 2.dp)) {
                    Text(reaktionen, style = MaterialTheme.typography.bodySmall)
                }
            }
            if (traegtStand(n) && (letzte || n.zustand == Zustand.NICHT_GESENDET)) standwarnung(n.zustand, haken, offline)?.let { Standwarnung(it) }
            // Paket „Nicht angekommen“: Neu gesendet wird vom Handy aus, hier steht nur der Hinweis.
            if (verfallen) Text("Noch nicht angekommen", style = MaterialTheme.typography.labelMedium, color = f.leise)
        }
        if ((ueber || menue) && hatMenue) {
            Box(Modifier.align(if (eigen) Alignment.TopEnd else Alignment.TopStart).offset { IntOffset(0, -LEISTE_UEBER.roundToPx()) }) {
                // Über der Blase statt auf ihr, damit sie keinen Text verdeckt (Höhe der Leiste plus etwas Luft).
                Row(
                    Modifier.clip(RoundedCornerShape(Rundung.klein)).background(f.karte).border(1.dp, f.linie, RoundedCornerShape(Rundung.klein)).padding(2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (b.kannAntworten(n)) Symbolknopf(Symbolform.ANTWORTEN, "Antworten", f.leise) { ausfuehren(Aktion.ANTWORTEN) }
                    if (b.kannReagieren(n)) {
                        for (e in EMOJIS) Box(Modifier.size(34.dp).clip(RoundedCornerShape(Rundung.klein)).klickbar("Reagieren mit $e") { reagieren(e) }, contentAlignment = Alignment.Center) { Text(e) }
                    }
                    Symbolknopf(Symbolform.MENUE, "Mehr zu dieser Nachricht", f.leise) { menue = true }
                }
                DropdownMenu(menue, { menue = false }) {
                    for (p in punkte) {
                        DropdownMenuItem(
                            text = { Text(p.text, color = if (p == Aktion.FUER_ALLE_LOESCHEN) f.koralle else f.tinte) },
                            onClick = { menue = false; ausfuehren(p) },
                        )
                    }
                }
            }
        }
    }
}
