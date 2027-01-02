package de.m3n5ch.rohrpost.ui

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
import androidx.compose.runtime.MutableState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.clickable
import androidx.compose.ui.graphics.asImageBitmap
import de.m3n5ch.rohrpost.kern.Linkvorschau
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.foundation.layout.imePadding
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.platform.LocalHapticFeedback
import de.m3n5ch.rohrpost.R
import de.m3n5ch.rohrpost.Stummdauer
import de.m3n5ch.rohrpost.kern.Verbindung
import de.m3n5ch.rohrpost.kern.Zitatart
import de.m3n5ch.rohrpost.kern.Verfall
import de.m3n5ch.rohrpost.kern.Zustand
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.animation.core.animate
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.size

/**
 * Der Chat, wie im Klickentwurf für Mia: großer Name oben, Streifen „Kein Internet“, Blasen in großer Schrift,
 * in der letzten eigenen Nachricht neben der Uhrzeit in einem Wort, wo sie steht (seit dem Paket „Gelesen ohne
 * Verschieben“, vorher eine eigene Zeile darunter). Unten das Feld zum Schreiben und der Knopf
 * „Foto“ (seit M6b), der fragt, ob ein neues Foto oder eins aus der Galerie, daneben
 * „Sprechen“ (seit M6c, seit dem Paket „Aufnahme erst nach Hochziehen“ wie in gängigen Messengern): Drücken
 * und nach oben ziehen nimmt auf, „Stopp“ zeigt eine Vorschau zum Anhören, erst „Senden“ schickt. Ganz rechts
 * „Mehr“ (Paket „Knopf Mehr“) für eine Datei (seit M6d) und eine Abstimmung.
 */
@Composable
fun ChatAnsicht(
    name: String,
    blasen: List<Blase>,
    /** Seit dem Paket „Suche in Chats“: Der Chat springt beim Öffnen zu dieser Nachricht (Treffer aus der Liste). */
    springeZu: String? = null,
    springeErledigt: () -> Unit = {},
    verbindung: Verbindung,
    /** Ob Android ein Netz mit Internet meldet (Übergabe Nr. 99): dann liegt es am Server, nicht am Handy. */
    handynetz: Boolean = true,
    zurueck: (() -> Unit)?,
    menue: List<Pair<String, () -> Unit>>,
    senden: (String) -> Unit,
    fotos: Fotowege = Fotowege(),
    zone: ZoneId = ZoneId.systemDefault(),
    heute: LocalDate = LocalDate.now(zone),
    fotoWahlOffen: Boolean = false,
    sprechen: Sprechwege = Sprechwege(),
    /** Seit dem Paket „Diktieren“: Gesprochenes als Text ins Schreibfeld, nur mit Erkennung auf dem Handy. */
    diktieren: Diktierwege = Diktierwege(),
    diktat: Diktatstand = Diktatstand(),
    aufnahme: Aufnahmestand? = null,
    /** Seit dem Paket „Sprachnachrichten überarbeiten“: die fertige Aufnahme, die noch nicht hinausging. */
    sprachvorschau: Sprachvorschau? = null,
    wiedergabe: Wiedergabestand = Wiedergabestand(),
    hinweis: Sprechhinweis? = null,
    dateien: Dateiwege = Dateiwege(),
    dateihinweis: Dateihinweis? = null,
    /** Öffnet den Dateidialog von Android zum Senden (seit M6d). */
    dateiAussuchen: () -> Unit = {},
    /** Seit M8c: die Gruppe hinter diesem Chat, sonst `null`. */
    gruppe: Gruppenansicht? = null,
    /** Seit M8c: Mitglieder der Gruppe zeigen (Tipp auf den Namen oben). */
    gruppeAnsehen: (() -> Unit)? = null,
    /**
     * Seit dem Paket „Personen umbenennen“: neuer Name für den Menschen in diesem Chat, nur auf diesem Handy (nur zu
     * zweit). Ein Tipp auf Bild und Namen oben und „Name ändern“ im Menü öffnen das Blatt.
     */
    umbenennen: ((String) -> Unit)? = null,
    /** Seit dem Paket „Stummschalten“: stumm bis dahin ([Stummschaltung.IMMER] ohne Ende), sonst `null`. */
    stummBis: Long? = null,
    /** Stumm schalten für die Dauer, `null` hebt auf. */
    stummSchalten: ((Stummdauer?) -> Unit)? = null,
    /** Nur für Vorschaubilder: das Blatt „Name ändern“ gleich offen. */
    namensblattOffen: Boolean = false,
    /** Seit M9b: den anderen anrufen (nur zu zweit, nie in Gruppen). */
    anrufen: (() -> Unit)? = null,
    /** Seit M9c: den anderen per Video anrufen. */
    videoAnrufen: (() -> Unit)? = null,
    /** Seit dem Paket „Schlüssel prüfen“: Menschen in diesem Chat, deren geprüfter Schlüssel sich geändert hat. */
    schluesselwechsel: List<Schluesselwechsel> = emptyList(),
    neueSchluessel: List<Schluesselwechsel> = emptyList(),
    neueSchluesselGesehen: (List<Schluesselwechsel>) -> Unit = {},
    /** „Trotzdem weiterschreiben“: nimmt die neuen Schlüssel dieser Konten an. */
    trotzdemWeiterschreiben: (List<Schluesselwechsel>) -> Unit = {},
    /** Seit dem Paket „Nachrichten bearbeiten“: neuer Text für die eigene Nachricht hinter einer Blase. */
    bearbeiten: (schluessel: String, text: String) -> Unit = { _, _ -> },
    /** Seit dem Paket „Emoji-Auswahl“: die zuletzt benutzten Emojis, die neuesten zuerst. */
    emojisZuletzt: List<String> = emptyList(),
    /** Ein Emoji wurde aus der Auswahl eingesetzt (für die zuletzt benutzten). */
    emojiBenutzt: (String) -> Unit = {},
    /** Nur für Vorschauen: die Emoji-Auswahl ist schon offen. */
    emojiOffen: Boolean = false,
    /** Seit dem Paket „Trennlinien im Chat“: Über dieser Blase steht „Neue Nachrichten“, der Chat öffnet dort. */
    neuAb: String? = null,
    /**
     * Wo die Liste steht und zu welchem [neuAb] sie schon gesprungen ist. Liegt außerhalb der Ansicht, damit der Chat
     * nach Vollbild oder Kamera dort weitergeht, wo man war, und nicht noch einmal zur Linie springt.
     */
    lage: Chatlage = remember { Chatlage() },
    gesprungen: MutableState<String?> = remember { mutableStateOf(null) },
    /** Seit dem Paket „Reaktionen“: die Nachricht hinter einer Blase mit einem Emoji markieren, leer nimmt es weg. */
    reagieren: (schluessel: String, emoji: String) -> Unit = { _, _ -> },
    /** Nur für Vorschaubilder: das Blatt für Reaktionen gleich offen an dieser Blase. */
    reaktionsblattOffen: String? = null,
    /** Seit dem Paket „Abstimmungen“: Abstimmung stellen, abstimmen, beenden. */
    abstimmungen: Abstimmungswege = Abstimmungswege(),
    /** Nur für Vorschaubilder: die Seite „Neue Abstimmung“ gleich offen. */
    neueAbstimmungOffen: Boolean = false,
    /** Seit dem Paket „Antworten“: worauf man gerade antwortet (Zeile über dem Schreibfeld), sonst `null`. */
    antwort: Zitatanzeige? = null,
    /** Antworten auf die Blase mit diesem Schlüssel, `null` bricht ab. */
    antworten: (String?) -> Unit = {},
    /** Seit dem Paket „Kontakt teilen“: nur zu zweit, dann steht „Kontakt teilen“ im Menü. */
    kontakte: Kontaktwege? = null,
    /** Nur für Vorschaubilder: das Blatt „Kontakt teilen“ gleich offen. */
    teilenOffen: Boolean = false,
    /** Seit dem Paket „Weiterleiten“: wohin sich Nachrichten weiterleiten lassen (Konto, Name) und das Weiterleiten selbst. */
    weiterleiten: Weiterleitwege = Weiterleitwege(),
    /** Der Chat mit sich selbst: keine Abstimmungen, dafür „In einen Chat setzen“. */
    notizen: Boolean = false,
    /** „In einen Chat setzen“: der Text geht in das Schreibfeld des Chats, abgeschickt wird er dort. */
    inChatSetzen: (konto: String, text: String) -> Unit = { _, _ -> },
    /** Text, der in das Schreibfeld dieses Chats gehört, und der Bescheid, dass er dort steht. */
    einsatz: String? = null,
    einsatzErledigt: () -> Unit = {},
    /** Seit dem Paket „Nachrichten löschen“: löscht die Nachricht hinter dem Schlüssel, `true` für alle. */
    loeschen: (schluessel: String, fuerAlle: Boolean) -> Unit = { _, _ -> },
    /** Seit dem Paket „Nicht angekommen“: die Nachricht hinter der Blase noch einmal senden. */
    erneutSenden: (schluessel: String) -> Unit = {},
) {
    val f = LocalFarben.current
    val anzeigename = name.ifBlank { stringResource(R.string.ohne_namen) }
    // Seit dem Paket „Kontakt teilen“: das Blatt mit den Menschen, die man weitergeben kann.
    var teilen by remember { mutableStateOf(teilenOffen) }
    // Seit dem Paket „Weiterleiten“: die Blase, die gerade weitergeleitet wird (Blatt mit den Chats).
    var weiterleitenAn by remember { mutableStateOf<String?>(null) }
    // Notizen: der Text, für den gerade der Chat gewählt wird.
    var setzenText by remember { mutableStateOf<String?>(null) }
    if (setzenText != null) BackHandler { setzenText = null }
    // Seit dem Paket „Nachrichten löschen“: die Blase, nach der die Rückfrage „Bei mir“ oder „Für alle“ gerade fragt.
    var loeschenFrage by remember { mutableStateOf<String?>(null) }
    if (loeschenFrage != null) BackHandler { loeschenFrage = null }
    if (teilen) BackHandler { teilen = false }
    if (weiterleitenAn != null) BackHandler { weiterleitenAn = null }
    val kontaktwege = kontakte ?: Kontaktwege()
    var wahl by remember { mutableStateOf(fotoWahlOffen) }
    var mehrOffen by remember { mutableStateOf(false) }
    if (wahl) BackHandler { wahl = false }
    if (mehrOffen) BackHandler { mehrOffen = false }
    // Seit dem Paket „Gelesen ohne Verschieben“: In Gruppen zeigt ein Tipp auf das Wort in der Blase die Namen.
    var statusVon by remember(name, gruppe?.kennung) { mutableStateOf<String?>(null) }
    val statusBlase = statusVon?.let { s -> blasen.firstOrNull { it.schluessel == s && it.haken.isNotEmpty() } }
    if (statusBlase != null) BackHandler { statusVon = null }
    // Die Blase, deren Text gerade geändert wird (langes Drücken), nur im Arbeitsspeicher wie jede Eingabe.
    var aendern by remember { mutableStateOf<Blase?>(null) }
    if (aendern != null) BackHandler { aendern = null }
    // Seit dem Paket „Personen umbenennen“: Das Blatt „Name ändern“ ist offen, die Eingabe nur im Arbeitsspeicher.
    var namensblatt by remember { mutableStateOf(namensblattOffen) }
    var stummblatt by remember { mutableStateOf(false) }
    if (stummblatt && stummSchalten != null) BackHandler { stummblatt = false }
    if (namensblatt && umbenennen != null) BackHandler { namensblatt = false }
    // Ein laufendes Diktat endet, sonst schriebe es hinter dem Blatt weiter ins Schreibfeld.
    val namenAendern: (() -> Unit)? = umbenennen?.let { { if (diktat.laeuft) diktieren.beenden(); namensblatt = true } }
    val teilenEintrag = if (kontakte != null && kontakte.teilenMoeglich) listOf(stringResource(R.string.kontakt_teilen) to { if (diktat.laeuft) diktieren.beenden(); teilen = true }) else emptyList()
    val kopfmenue = (if (namenAendern != null) listOf(stringResource(R.string.name_aendern_titel) to namenAendern) else emptyList()) + teilenEintrag + menue
    // Seit dem Paket „Reaktionen“: Blase, an der das Blatt mit den Emojis offen ist (langes Drücken oder Tipp auf die
    // Reaktionen). Gemerkt wird nur der Schlüssel, so zeigt das Blatt immer den neuesten Stand der Blase.
    var reaktionAn by remember { mutableStateOf(reaktionsblattOffen) }
    val reaktionBlase = reaktionAn?.let { s -> blasen.firstOrNull { it.schluessel == s && (it.reagierbar || it.reaktionen.isNotEmpty() || it.bearbeitbarBis > 0 || it.antwortbar || it.kopierbar || it.loeschbar || it.teilbar || (it.weiterleitbar && weiterleiten.ziele.isNotEmpty())) } }
    if (reaktionBlase != null) BackHandler { reaktionAn = null }
    // Seit dem Paket „Abstimmungen“: die Seite zum Anlegen und das Blatt „Wer hat was gewählt?“.
    var neueAbstimmung by remember { mutableStateOf(neueAbstimmungOffen) }
    var abstimmungAn by remember { mutableStateOf<String?>(null) }
    // Seit dem Paket „Abstimmung bearbeiten“: die eigene Abstimmung, die gerade bearbeitet wird (fest gemerkt, so
    // schließt sich die Seite nicht, wenn das Zweitgerät sie inzwischen ersetzt hat).
    var aendernBlase by remember { mutableStateOf<Blase?>(null) }
    val abstimmungBlase = abstimmungAn?.let { s -> blasen.firstOrNull { it.schluessel == s && it.abstimmung != null } }
    if (abstimmungBlase != null) BackHandler { abstimmungAn = null }
    // Seit dem Paket „Antworten“: Ein Tipp auf ein Zitat springt zum Original und hebt es kurz hervor. Ist es nicht
    // (mehr) im Chat, sagt es ein Satz. Jedes „Antworten“ holt die Tastatur, gezählt, damit es auch zweimal klappt.
    val scope = rememberCoroutineScope()
    val kontext = LocalContext.current
    var hervor by remember { mutableStateOf<String?>(null) }
    var zitatWeg by remember { mutableStateOf(0) }
    var antwortFokus by remember { mutableStateOf(0) }
    LaunchedEffect(zitatWeg) { if (zitatWeg > 0) { delay(3_000); zitatWeg = 0 } }
    // Seit dem Paket „Suche in Chats“: die Lupe im Kopf öffnet eine Suchleiste, Treffer sind markiert, Pfeile springen.
    var sucheAn by remember { mutableStateOf(false) }
    var sucheText by remember { mutableStateOf("") }
    // Jede neue Eingabe beginnt beim neuesten Treffer.
    var sucheNr by remember(sucheText, sucheAn) { mutableStateOf(Int.MAX_VALUE) }
    val sucheTreffer = remember(blasen, sucheText, sucheAn) { if (sucheAn) Suche.treffer(blasen, sucheText) else emptyList() }
    val sucheAktuell = sucheTreffer.getOrNull(sucheNr.coerceIn(0, maxOf(sucheTreffer.size - 1, 0)))
    if (sucheAn) BackHandler { sucheAn = false; sucheText = "" }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().background(f.grund)) {
            // Seit dem Paket „Chat-Ansicht neu“ (Variante B, Wahl des Eigentümers vom 13.12.2026): voller Name auf bis
            // zu zwei Zeilen, ohne die Zeile „Rohrpost“ darunter, und ein Hörer, der Anrufen oder Videoanruf anbietet.
            val untertitel = if (gruppe != null) mitgliederzeile(gruppe) else null
            Kopfzeile(
                anzeigename, untertitel = untertitel, bildchen = true, zurueck = zurueck, menue = kopfmenue, gruppe = gruppe != null,
                antippen = gruppeAnsehen ?: namenAendern,
                aktion = {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        LupeKnopf { sucheAn = true }
                        if (stummSchalten != null) Glockenknopf(stummBis != null) { if (diktat.laeuft) diktieren.beenden(); stummblatt = true }
                        if (anrufen != null) AnrufWahl(anrufen, videoAnrufen)
                    }
                },
                titelZeilen = 2,
            )
            if (sucheAn) {
                val nr = sucheNr.coerceIn(0, maxOf(sucheTreffer.size - 1, 0))
                Suchleiste(
                    sucheText, { sucheText = it }, sucheTreffer.size, nr + 1,
                    vorige = { sucheNr = if (nr > 0) nr - 1 else sucheTreffer.size - 1 },
                    naechste = { sucheNr = if (nr < sucheTreffer.size - 1) nr + 1 else 0 },
                    zu = { sucheAn = false; sucheText = "" },
                )
            }
            Streifen(verbindung, handynetz)
            val liste = lage.liste
            val eintraege = remember(blasen, heute, neuAb) { eintraege(blasen, zone, heute, neuAb) }
            LaunchedEffect(eintraege) {
                val vorher = lage.vorher
                val n = eintraege.size
                val linie = eintraege.indexOfFirst { it is Eintrag.Neu }
                when {
                    n == 0 -> {}
                    // Mit Ungelesenem öffnet der Chat an der Linie „Neue Nachrichten“, einmal je Linie.
                    linie >= 0 && gesprungen.value != neuAb -> {
                        gesprungen.value = neuAb
                        liste.scrollToItem(linie)
                    }
                    n != vorher -> {
                        // Neues rutscht nur ins Bild, wenn man unten war oder gerade auf diesem Handy geschrieben hat
                        // (wartet noch, Kopien eigener Geräte kommen schon gesendet an), sonst liest man oben weiter.
                        val unten = vorher == 0 || (liste.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= vorher - 1
                        val selbst = (eintraege.last() as? Eintrag.Nachricht)?.blase?.let { it.eigen && it.zustand == Zustand.WARTET } == true
                        if (unten || selbst) liste.scrollToItem(n - 1)
                    }
                }
                lage.vorher = n
            }
            // Wird der Chat niedriger (Emoji-Auswahl, Tastatur) und stand er unten, bleibt die neueste Nachricht zu sehen.
            LaunchedEffect(liste) {
                var vorher: Pair<Int, Boolean>? = null
                snapshotFlow { liste.layoutInfo.viewportSize.height to liste.canScrollForward }.collect { jetzt ->
                    val v = vorher
                    val n = liste.layoutInfo.totalItemsCount
                    if (v != null && jetzt.first < v.first && !v.second && n > 0) liste.scrollToItem(n - 1)
                    vorher = jetzt
                }
            }
            val letzteEigene = blasen.lastOrNull { it.eigen && it.art != Blasenart.ANRUF && !it.ohneHaken }?.schluessel
            val wartet = wartetext(verbindung, handynetz)
            val offline = wartet != null
            val springen: (String) -> Unit = { ziel ->
                val i = eintraege.indexOfFirst { it is Eintrag.Nachricht && it.blase.schluessel == ziel }
                if (i < 0) {
                    zitatWeg++
                } else {
                    scope.launch {
                        // Eine Zeile darüber mit ins Bild, so steht das Original nicht ganz oben am Rand.
                        liste.animateScrollToItem(maxOf(i - 1, 0))
                        hervor = ziel
                        delay(1_600)
                        if (hervor == ziel) hervor = null
                    }
                }
            }
            // Ein Treffer aus der Liste: dorthin springen und kurz hervorheben, einmal.
            LaunchedEffect(springeZu, eintraege.isEmpty()) {
                if (springeZu != null && eintraege.isNotEmpty()) {
                    springen(springeZu)
                    springeErledigt()
                }
            }
            LaunchedEffect(sucheAktuell) {
                val i = if (sucheAktuell == null) -1 else eintraege.indexOfFirst { it is Eintrag.Nachricht && it.blase.schluessel == sucheAktuell }
                if (i >= 0) liste.animateScrollToItem(maxOf(i - 1, 0))
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
              CompositionLocalProvider(LocalSuchwort provides if (sucheAn) sucheText else "") {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    state = liste,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(eintraege.size, key = { eintraege[it].schluessel }) { i ->
                        when (val e = eintraege[i]) {
                            is Eintrag.Tag -> Tageszeile(e)
                            is Eintrag.Neu -> Trennlinie(stringResource(R.string.neue_nachrichten), hervorgehoben = true)
                            is Eintrag.Nachricht -> if (e.blase.art == Blasenart.HINWEIS) {
                                HinweisZeile(e.blase.text.orEmpty())
                            } else if (e.blase.art == Blasenart.ANRUF) {
                                AnrufZeile(e.blase, e.uhrzeit, if (e.blase.anrufVideo) videoAnrufen ?: anrufen else anrufen)
                            } else Column(Modifier.fillMaxWidth()) {
                                val b = e.blase
                                val letzte = b.eigen && b.schluessel == letzteEigene
                                val inGruppe = gruppe != null && b.haken.isNotEmpty()
                                // Der Stand steht als Wort in der Zeitzeile der Blase, so verschiebt nichts die Blasen,
                                // wenn er sich ändert. Darunter stehen nur Warnungen, bei denen jemand etwas tun muss.
                                val zusatz: (@Composable () -> Unit)? = when {
                                    !letzte -> null
                                    inGruppe -> { { GruppenKurzwort(b) { statusVon = b.schluessel } } }
                                    else -> { { Kurzwort(b.zustand, offline, b.art == Blasenart.SPRACHE) } }
                                }
                                BlasenZeile(
                                    b, e.uhrzeit, fotos, sprechen, wiedergabe, dateien, e.zeigeVon, zusatz,
                                    abstimmungen, { abstimmungAn = b.schluessel },
                                    partner = anzeigename,
                                    kontakte = kontaktwege,
                                    hervorgehoben = hervor == b.schluessel || sucheAktuell == b.schluessel,
                                    zitatAntippen = springen,
                                    weiterleitenMoeglich = weiterleiten.ziele.isNotEmpty(),
                                    wischen = if (b.antwortbar) ({ antworten(b.schluessel); antwortFokus++ }) else null,
                                ) { reaktionAn = b.schluessel }
                                if (b.eigen && !b.ohneHaken && (letzte || b.zustand == Zustand.NICHT_GESENDET)) {
                                    if (inGruppe) Gruppenwarnungen(b, wartet) else Warnungen(b.zustand, wartet)
                                }
                                // Auch unter älteren Nachrichten: sonst fiele es nie auf.
                                b.verfall?.let { Verfallzeile(it) { erneutSenden(b.schluessel) } }
                            }
                        }
                    }
                }
              }
                if (zitatWeg > 0) {
                    Text(
                        stringResource(R.string.zitat_weg),
                        color = f.tinte,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.align(Alignment.BottomCenter).padding(12.dp)
                            .clip(RoundedCornerShape(Rundung.mittel)).background(f.karte).border(1.dp, f.linie, RoundedCornerShape(Rundung.mittel))
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                }
            }
            if (gruppe != null && !gruppe.aktiv) {
                // Seit M8c: Wer nicht mehr in der Gruppe ist, liest nach, schreibt aber nicht mehr hinein.
                Column(Modifier.fillMaxWidth().background(f.grund)) {
                    HorizontalDivider(color = f.linie)
                    Text(
                        stringResource(R.string.gruppe_nicht_mehr_dabei),
                        style = MaterialTheme.typography.bodyLarge,
                        color = f.leise,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 18.dp),
                    )
                }
            } else if (schluesselwechsel.isNotEmpty() && gruppe == null) {
                // Zu zweit ginge nichts hinaus: Der Hinweis steht an Stelle des Schreibfelds.
                Wechselhinweis(schluesselwechsel, zuZweit = true) { trotzdemWeiterschreiben(schluesselwechsel) }
            } else {
                // In einer Gruppe bekommen die anderen weiter alles, der Hinweis steht über dem Schreibfeld.
                if (schluesselwechsel.isNotEmpty()) {
                    Wechselhinweis(schluesselwechsel, zuZweit = false) { trotzdemWeiterschreiben(schluesselwechsel) }
                }
                if (neueSchluessel.isNotEmpty()) {
                    NeuerSchluesselHinweis(neueSchluessel) { neueSchluesselGesehen(neueSchluessel) }
                }
                Schreibfeld(
                    senden, foto = { wahl = true }, mehr = { mehrOffen = true }, sprechen, aufnahme, sprachvorschau, wiedergabe, hinweis, dateihinweis,
                    emojisZuletzt, emojiBenutzt, emojiOffen, diktieren, diktat,
                    antwort = antwort, antwortZeigen = springen, antwortWeg = { antworten(null) }, antwortFokus = antwortFokus, antwortFokusErledigt = { antwortFokus = 0 },
                    einsatz = einsatz, einsatzErledigt = einsatzErledigt,
                )
            }
        }
        if (stummblatt && stummSchalten != null) {
            Stummblatt(anzeigename, stummBis, { stummblatt = false; stummSchalten(it) }, { stummblatt = false })
        }
        if (namensblatt && umbenennen != null) {
            Aenderungsblatt(
                name,
                titel = stringResource(R.string.name_aendern_titel),
                hinweis = stringResource(R.string.name_aendern_hinweis),
                einzeilig = true,
                speichern = { neu ->
                    namensblatt = false
                    if (neu.isNotBlank() && neu.trim() != name.trim()) umbenennen(neu.trim())
                },
                schliessen = { namensblatt = false },
            )
        }
        aendern?.let { b ->
            Aenderungsblatt(
                b.text.orEmpty(),
                titel = stringResource(R.string.bearbeiten_titel),
                hinweis = stringResource(R.string.bearbeiten_hinweis),
                speichern = { neu ->
                    aendern = null
                    if (neu.isNotBlank() && neu.trim() != b.text?.trim()) bearbeiten(b.schluessel, neu)
                },
                schliessen = { aendern = null },
            )
        }
        reaktionBlase?.let { b ->
            Reaktionsblatt(
                b,
                waehlen = { emoji ->
                    reaktionAn = null
                    // Noch einmal dasselbe nimmt die eigene Reaktion weg, wie in gängigen Messengern.
                    reagieren(b.schluessel, if (emoji == b.eigeneReaktion) "" else emoji)
                },
                aendern = if (b.bearbeitbarBis > 0 && System.currentTimeMillis() <= b.bearbeitbarBis) {
                    { reaktionAn = null; aendern = b }
                } else {
                    null
                },
                gruppe = gruppe != null,
                schliessen = { reaktionAn = null },
                antworten = if (b.antwortbar) {
                    { reaktionAn = null; antworten(b.schluessel); antwortFokus++ }
                } else {
                    null
                },
                kopieren = b.text.takeIf { b.kopierbar }?.let { text -> { reaktionAn = null; textKopieren(kontext, text) } },
                weiterleiten = if (b.teilbar || (b.weiterleitbar && weiterleiten.ziele.isNotEmpty())) {
                    { reaktionAn = null; weiterleitenAn = b.schluessel }
                } else {
                    null
                },
                inChatSetzen = b.text.takeIf { notizen && b.kopierbar && weiterleiten.ziele.isNotEmpty() }
                    ?.let { text -> { reaktionAn = null; setzenText = text } },
                loeschen = if (b.loeschbar) {
                    { reaktionAn = null; loeschenFrage = b.schluessel }
                } else {
                    null
                },
            )
        }
        loeschenFrage?.let { s ->
            val b = blasen.firstOrNull { it.schluessel == s }
            if (b == null || !b.loeschbar) {
                loeschenFrage = null
            } else {
                LoeschenBlatt(
                    fuerAlle = b.fuerAlleLoeschbar,
                    schliessen = { loeschenFrage = null },
                    loeschen = { alle -> loeschenFrage = null; loeschen(s, alle) },
                )
            }
        }
        weiterleitenAn?.let { s ->
            WeiterleitBlatt(
                weiterleiten.ziele,
                schliessen = { weiterleitenAn = null },
                andereApp = if (blasen.any { it.schluessel == s && it.teilbar }) {
                    { weiterleitenAn = null; dateien.teilen(s) }
                } else {
                    null
                },
            ) { an -> weiterleitenAn = null; weiterleiten.senden(s, an) }
        }
        setzenText?.let { text ->
            WeiterleitBlatt(
                weiterleiten.ziele,
                schliessen = { setzenText = null },
                titel = R.string.in_chat_setzen_an,
                hinweis = R.string.in_chat_setzen_hinweis,
            ) { an -> setzenText = null; inChatSetzen(an, text) }
        }
        if (wahl) {
            Fotowahl(
                machen = { wahl = false; fotos.machen() },
                aussuchen = { wahl = false; fotos.aussuchen() },
                schliessen = { wahl = false },
            )
        }
        if (mehrOffen) {
            Mehrwahl(
                datei = { mehrOffen = false; dateiAussuchen() },
                abstimmung = if (notizen) null else ({ mehrOffen = false; neueAbstimmung = true }),
                schliessen = { mehrOffen = false },
            )
        }
        abstimmungBlase?.let { b ->
            Abstimmungsblatt(
                b,
                beenden = { abstimmungAn = null; abstimmungen.beenden(b.schluessel) },
                bearbeiten = { abstimmungAn = null; aendernBlase = b },
                schliessen = { abstimmungAn = null },
            )
        }
        if (neueAbstimmung) {
            NeueAbstimmungAnsicht(
                senden = { frage, antworten, mehrere ->
                    neueAbstimmung = false
                    abstimmungen.senden(frage, antworten, mehrere)
                },
                zurueck = { neueAbstimmung = false },
            )
        }
        if (teilen && kontakte != null && kontakte.teilenMoeglich) KontaktTeilenBlatt(anzeigename, kontakte) { teilen = false }
        aendernBlase?.let { b ->
            NeueAbstimmungAnsicht(
                senden = { frage, antworten, mehrere ->
                    aendernBlase = null
                    abstimmungen.bearbeiten(b.schluessel, frage, antworten, mehrere)
                },
                zurueck = { aendernBlase = null },
                vorher = b,
            )
        }
        if (statusBlase != null) Statusblatt(statusBlase, wartetext(verbindung, handynetz)) { statusVon = null }
    }
}

/**
 * Hinweis bei einem geänderten Schlüssel (seit dem Paket „Schlüssel prüfen“), in einfachen Worten für Mia: Meist
 * hat der andere Rohrpost neu eingerichtet. Wer das weiß, schreibt weiter, sonst lieber kurz anrufen. Ein Knopf,
 * keine Fachwörter, keine Sicherheitsnummer.
 */
@Composable
internal fun Wechselhinweis(wer: List<Schluesselwechsel>, zuZweit: Boolean, weiter: () -> Unit) =
    Hinweiskasten(wer, if (zuZweit) R.string.wechsel_text else R.string.wechsel_text_gruppe, R.string.wechsel_weiter, weiter)

/** Wie [Wechselhinweis], für ungeprüfte Kontakte: Es ist nichts gesperrt. */
@Composable
internal fun NeuerSchluesselHinweis(wer: List<Schluesselwechsel>, verstanden: () -> Unit) =
    Hinweiskasten(wer, R.string.neuer_schluessel_text, R.string.neuer_schluessel_ok, verstanden)

@Composable
private fun Hinweiskasten(wer: List<Schluesselwechsel>, text: Int, knopf: Int, aktion: () -> Unit) {
    val f = LocalFarben.current
    val namen = aufzaehlen(wer.map { it.name.ifBlank { stringResource(R.string.ohne_namen) } })
    Column(Modifier.fillMaxWidth().background(f.grund)) {
        HorizontalDivider(color = f.linie)
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp)
                .clip(RoundedCornerShape(Rundung.gross)).background(f.bernsteinHell).padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Zeichen(Symbolform.WARNUNG, f.aufBernsteinHell, 26.dp)
                Text(
                    stringResource(R.string.wechsel_titel, namen),
                    color = f.aufBernsteinHell,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    fontSize = 19.sp,
                )
            }
            Text(
                stringResource(text, namen),
                color = f.aufBernsteinHell,
                style = MaterialTheme.typography.bodyLarge,
                fontSize = 17.sp,
            )
            Hauptknopf(stringResource(knopf), onClick = aktion)
        }
    }
}

/** Was die Blasen und der Knopf „Foto“ brauchen. Ohne Gerät (Vorschaubilder) bleibt alles leer. */
class Fotowege(
    /** Das Foto hinter einer Blase, längste Kante höchstens so viele Pixel. */
    val bild: suspend (schluessel: String, kante: Int) -> ImageBitmap? = { _, _ -> null },
    /** Schon gelesene Vorschau ohne Warten, damit beim Blättern nichts flackert. */
    val sofort: (schluessel: String) -> ImageBitmap? = { null },
    val laden: (String) -> Unit = {},
    val zeigen: (String) -> Unit = {},
    val machen: () -> Unit = {},
    val aussuchen: () -> Unit = {},
)

/**
 * Was der Streifen sagt. Seit Übergabe Nr. 99 unterscheidet er „kein Internet“ (Android meldet kein Netz mit
 * Internet, etwa im Flugmodus) von „Server nicht erreichbar“ (das Handy hat Netz, nur der Server antwortet nicht),
 * damit Mia den Fehler nicht am eigenen Handy sucht.
 */
enum class Netzlage { OK, KEIN_INTERNET, SERVER_WEG, ABGEMELDET }

fun netzlage(verbindung: Verbindung, handynetz: Boolean): Netzlage = when (verbindung) {
    Verbindung.KEIN_NETZ -> if (handynetz) Netzlage.SERVER_WEG else Netzlage.KEIN_INTERNET
    Verbindung.ABGEMELDET -> Netzlage.ABGEMELDET
    else -> Netzlage.OK
}

/** Satz an wartenden Nachrichten, `null`, solange der Server erreichbar ist. */
@Composable
private fun wartetext(verbindung: Verbindung, handynetz: Boolean): String? = when (netzlage(verbindung, handynetz)) {
    Netzlage.KEIN_INTERNET -> stringResource(R.string.status_wartet)
    Netzlage.SERVER_WEG -> stringResource(R.string.status_wartet_server)
    else -> null
}

/** Streifen über dem Chat, wenn das Handy den Server nicht erreicht. */
@Composable
fun Streifen(verbindung: Verbindung, handynetz: Boolean = true) {
    val lage = netzlage(verbindung, handynetz)
    val text = when (lage) {
        Netzlage.KEIN_INTERNET -> stringResource(R.string.kein_internet)
        Netzlage.SERVER_WEG -> stringResource(R.string.server_weg)
        Netzlage.ABGEMELDET -> stringResource(R.string.abgemeldet)
        Netzlage.OK -> return
    }
    Hinweis(Hinweisart.FEHLER, text, zeichen = if (lage == Netzlage.KEIN_INTERNET) Symbolform.KEIN_INTERNET else Symbolform.WARNUNG, streifen = true)
}

@Composable
private fun Tageszeile(tag: Eintrag.Tag) {
    val text = when (tag.art) {
        Tagesart.HEUTE -> stringResource(R.string.heute)
        Tagesart.GESTERN -> stringResource(R.string.gestern)
        Tagesart.DATUM -> tag.text
    }
    Trennlinie(text, hervorgehoben = false)
}

/** Paket „Gruppenhinweise“: wer hinzugekommen oder gegangen ist, als leise Zeile in der Mitte. */
@Composable
private fun HinweisZeile(text: String) {
    val f = LocalFarben.current
    Text(
        text, color = f.leise, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 2.dp),
    )
}

/**
 * Eine Linie quer durch den Chat mit einem Wort in der Mitte (seit dem Paket „Trennlinien im Chat“): beim neuen Tag
 * das Datum, über der ersten ungelesenen Nachricht „Neue Nachrichten“ in Rohrblau, damit man es auf einen Blick sieht.
 */
@Composable
private fun Trennlinie(text: String, hervorgehoben: Boolean) {
    val f = LocalFarben.current
    val farbe = if (hervorgehoben) f.blau else f.linie
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp).semantics(mergeDescendants = true) { heading() },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        HorizontalDivider(Modifier.weight(1f), thickness = if (hervorgehoben) 2.dp else 1.dp, color = farbe)
        Text(
            text,
            color = if (hervorgehoben) f.aufBlau else f.tinte,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 15.sp,
            modifier = Modifier.clip(RoundedCornerShape(Rundung.mittel))
                .background(if (hervorgehoben) f.blau else f.karte)
                .then(if (hervorgehoben) Modifier else Modifier.border(1.dp, f.linie, RoundedCornerShape(Rundung.mittel)))
                .padding(horizontal = 14.dp, vertical = 4.dp),
        )
        HorizontalDivider(Modifier.weight(1f), thickness = if (hervorgehoben) 2.dp else 1.dp, color = farbe)
    }
}

@Composable
private fun BlasenZeile(
    b: Blase,
    uhrzeit: String,
    fotos: Fotowege,
    sprechen: Sprechwege,
    wiedergabe: Wiedergabestand,
    dateien: Dateiwege,
    zeigeVon: Boolean = false,
    /** Nur an der letzten eigenen Nachricht: das Wort für ihren Stand, steht an Stelle des Hakens. */
    zusatz: (@Composable () -> Unit)? = null,
    /** Seit dem Paket „Abstimmungen“: abstimmen in der Blase und das Blatt „Wer hat was gewählt?“. */
    abstimmungen: Abstimmungswege = Abstimmungswege(),
    abstimmungDetails: () -> Unit = {},
    /** Seit dem Paket „Kontakt teilen“: Name des anderen im Chat und was Fragen und Karten tun können. */
    partner: String = "",
    kontakte: Kontaktwege = Kontaktwege(),
    /** Seit dem Paket „Weiterleiten“: es gibt einen anderen Chat, in den sich etwas weiterleiten lässt. */
    weiterleitenMoeglich: Boolean = false,
    /** Seit dem Paket „Antworten“: kurz hervorheben, nachdem ein Tipp auf ein Zitat hierher sprang. */
    hervorgehoben: Boolean = false,
    /** Ein Tipp auf das Zitat in der Blase: zum Original springen. */
    zitatAntippen: (String) -> Unit = {},
    /** Seit dem Paket „Antworten“: Blase nach rechts ziehen beginnt eine Antwort, `null` ohne. */
    wischen: (() -> Unit)? = null,
    /** Langes Drücken oder Tipp auf die Reaktionen: öffnet das Blatt mit Emojis (und „Nachricht ändern“). */
    blatt: () -> Unit = {},
) {
    val f = LocalFarben.current
    val blattText = stringResource(R.string.reagieren)
    val haptik = LocalHapticFeedback.current
    // Die Zeit läuft auch, während der Chat offen ist: geprüft wird beim langen Drücken selbst.
    val nochAenderbar = { b.bearbeitbarBis > 0 && System.currentTimeMillis() <= b.bearbeitbarBis }
    val weiterleitbar = b.teilbar || (b.weiterleitbar && weiterleitenMoeglich)
    val langDruck = b.reagierbar || b.bearbeitbarBis > 0 || b.antwortbar || b.kopierbar || weiterleitbar || b.loeschbar
    val oeffnen = {
        if (b.reagierbar || b.antwortbar || b.kopierbar || weiterleitbar || b.loeschbar || nochAenderbar()) {
            haptik.performHapticFeedback(HapticFeedbackType.LongPress)
            blatt()
        }
    }
    val form = if (b.eigen) {
        RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp)
    } else {
        RoundedCornerShape(20.dp, 20.dp, 20.dp, 6.dp)
    }
    // Höchstens 82 % der Breite, sonst so schmal wie der Inhalt, eigene bündig rechts, andere links. Vorher teilte
    // eine Row mit Gewichten den Platz: Der Abstand nahm immer 18 %, die schmale Blase stand dahinter und ließ rechts
    // eine Lücke. Ohne BoxWithConstraints, das in jeder Zeile der Liste eine Subkomposition kostete.
    val seite = if (b.eigen) Alignment.TopEnd else Alignment.TopStart
    // Seit dem Paket „Antworten“: Nach rechts ziehen schiebt die Blase mit, links erscheint der Pfeil. Ab der Schwelle
    // ruckelt es kurz, Loslassen beginnt dann die Antwort, die Blase springt zurück. Hoch und runter scrollt wie immer.
    val dichte = LocalDensity.current
    val schwelle = with(dichte) { 64.dp.toPx() }
    // Der Zug lebt als einfacher Zustand, so zählt jede Bewegung des Fingers sofort, auch mehrere je Bild.
    var zug by remember { mutableFloatStateOf(0f) }
    val wischAktuell by rememberUpdatedState(wischen)
    Box(
        Modifier.fillMaxWidth().then(
            if (wischen != null) {
                Modifier.draggable(
                    orientation = Orientation.Horizontal,
                    state = rememberDraggableState { delta ->
                        val vorher = zug
                        val neu = (vorher + delta).coerceIn(0f, schwelle * 1.4f)
                        if (vorher < schwelle && neu >= schwelle) haptik.performHapticFeedback(HapticFeedbackType.LongPress)
                        zug = neu
                    },
                    onDragStopped = {
                        if (zug >= schwelle) wischAktuell?.invoke()
                        animate(zug, 0f) { wert, _ -> zug = wert }
                    },
                )
            } else {
                Modifier
            },
        ),
        contentAlignment = seite,
    ) {
        if (zug > 0f) {
            Box(Modifier.align(Alignment.CenterStart).padding(start = 4.dp).alpha((zug / schwelle).coerceIn(0f, 1f))) {
                Zeichen(Symbolform.ANTWORTEN, f.blau, 26.dp)
            }
        }
        Column(
            Modifier.fillMaxWidth(0.82f).offset { IntOffset(zug.roundToInt(), 0) },
            horizontalAlignment = if (b.eigen) Alignment.End else Alignment.Start,
        ) {
            Column(
                Modifier
                    .clip(form)
                    .background(if (b.eigen) f.bernsteinHell else f.karte)
                    .then(
                        when {
                            hervorgehoben -> Modifier.border(3.dp, f.blau, form)
                            b.eigen -> Modifier
                            else -> Modifier.border(1.dp, f.linie, form)
                        },
                    )
                    // Seit dem Paket „Reaktionen“: langes Drücken auf jede Blase öffnet die Emojis, bei eigenem Text bis
                    // 24 Stunden danach auch „Nachricht ändern“ (Paket „Nachrichten bearbeiten“). Auch auf Fotos und
                    // Knöpfen in der Blase, ein kurzer Tipp bleibt dort, was er war. TalkBack bietet die Aktion an.
                    .then(
                        if (langDruck) {
                            Modifier
                                .langDruecken(b.schluessel) { oeffnen() }
                                .semantics { onLongClick(blattText) { oeffnen(); true } }
                        } else {
                            Modifier
                        },
                    )
                    .then(
                        if (b.art == Blasenart.FOTO || b.art == Blasenart.VIDEO) {
                            Modifier.padding(start = 6.dp, end = 6.dp, top = 6.dp, bottom = 8.dp)
                        } else {
                            Modifier.padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 8.dp)
                        },
                    ),
            ) {
                val farbe = if (b.eigen) f.aufBernsteinHell else f.tinte
                // Seit dem Paket „Links antippbar“: Webadressen im Text öffnen sich mit einem Tipp im Browser.
                val linkKontext = LocalContext.current
                val suchwort = LocalSuchwort.current
                fun verlinkt(t: String) = Suche.hervorheben(Textlinks.markieren(t) { Textlinks.imBrowserOeffnen(linkKontext, it) }, suchwort, f.bernstein, f.aufBernstein)
                // Seit M8c: In einer Gruppe steht über fremden Nachrichten, wer schrieb (bei mehreren hintereinander einmal).
                if (zeigeVon && b.von != null) {
                    Text(
                        b.von.ifBlank { stringResource(R.string.ohne_namen) },
                        color = f.blau,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = if (b.art == Blasenart.FOTO || b.art == Blasenart.VIDEO) 8.dp else 0.dp, bottom = 4.dp),
                    )
                }
                // Seit dem Paket „Antworten“: worauf sie antwortet, oben in der Blase. Ein Tipp springt dorthin.
                b.zitat?.let { z ->
                    ZitatKasten(
                        z, b.eigen,
                        Modifier.padding(bottom = 6.dp).then(if (b.art == Blasenart.FOTO || b.art == Blasenart.SPRACHE) Modifier.width(240.dp) else Modifier),
                    ) { zitatAntippen(z.ziel) }
                }
                when (b.art) {
                    Blasenart.TEXT -> {
                        // Seit dem Paket „Emoji-Auswahl“: Nachrichten aus bis zu drei Emojis groß, im Text normal.
                        val emojis = remember(b.text) { Emojitext.anzahl(b.text.orEmpty()) }
                        if (emojis in 1..Emojitext.GROSS_MAX) {
                            val groesse = emojiGroesse(emojis)
                            Text(b.text.orEmpty().trim(), color = farbe, fontSize = groesse.sp, lineHeight = (groesse * 1.25f).sp)
                        } else {
                            Text(verlinkt(b.text.orEmpty()), color = farbe, style = MaterialTheme.typography.bodyLarge, lineHeight = 26.sp)
                        }
                        // Seit dem Paket „Link-Vorschau“: Titel und Bild der Seite, vom Absender geholt. Ein Tipp öffnet sie.
                        b.linkvorschau?.let { v -> Linkkarte(v, b.eigen, Modifier.padding(top = 8.dp)) { Textlinks.imBrowserOeffnen(linkKontext, v.url) } }
                    }
                    // Die Beschriftung bricht unter dem Foto um, statt die Blase breiter zu machen.
                    Blasenart.FOTO -> Column(Modifier.width(240.dp)) {
                        FotoInhalt(b, fotos)
                        if (!b.text.isNullOrBlank()) {
                            Text(verlinkt(b.text), color = farbe, style = MaterialTheme.typography.bodyLarge, lineHeight = 26.sp, modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 8.dp))
                        }
                    }
                    Blasenart.SPRACHE -> Column(Modifier.width(240.dp)) {
                        SpracheInhalt(b, sprechen, wiedergabe)
                        if (!b.text.isNullOrBlank()) {
                            Text(verlinkt(b.text), color = farbe, style = MaterialTheme.typography.bodyLarge, lineHeight = 26.sp, modifier = Modifier.padding(top = 8.dp))
                        }
                    }
                    // Seit dem Paket „Videonotizen“: rund, ein Tipp spielt mit Ton.
                    Blasenart.VIDEO -> Column(Modifier.width(VIDEO_BLASE)) {
                        VideoInhalt(b, sprechen, wiedergabe)
                        if (!b.text.isNullOrBlank()) {
                            Text(verlinkt(b.text), color = farbe, style = MaterialTheme.typography.bodyLarge, lineHeight = 26.sp, modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 8.dp))
                        }
                    }
                    Blasenart.ANHANG -> Column(Modifier.width(260.dp)) {
                        DateiMitVorschau(b, dateien, farbe)
                        if (!b.text.isNullOrBlank()) {
                            Text(verlinkt(b.text), color = farbe, style = MaterialTheme.typography.bodyLarge, lineHeight = 26.sp, modifier = Modifier.padding(top = 8.dp))
                        }
                    }
                    // Seit dem Paket „Nachrichten löschen“: Der Absender hat sie zurückgezogen.
                    Blasenart.GELOESCHT -> Text(stringResource(if (b.beiMirGeloescht) R.string.nachricht_bei_mir_geloescht else R.string.nachricht_geloescht), color = f.leise, style = MaterialTheme.typography.bodyLarge, fontStyle = FontStyle.Italic)
                    Blasenart.UNLESBAR -> Text(stringResource(R.string.unlesbar), color = f.leise, style = MaterialTheme.typography.bodyLarge, fontStyle = FontStyle.Italic)
                    // Von einer neueren App-Fassung (Paket „Verträglichkeit“): sagt, was zu tun ist.
                    Blasenart.NEUER -> Text(stringResource(R.string.neuere_fassung), color = f.leise, style = MaterialTheme.typography.bodyLarge, fontStyle = FontStyle.Italic)
                    // Anrufe zeigt der Chat als eigene Zeile (AnrufZeile), nie als Blase.
                    // Hinweise zeigt der Chat als eigene Zeile (HinweisZeile), nie als Blase.
                    Blasenart.ANRUF, Blasenart.HINWEIS -> Unit
                    Blasenart.ABSTIMMUNG -> Column(Modifier.width(272.dp)) {
                        AbstimmungInhalt(b, abstimmungen, farbe, abstimmungDetails)
                    }
                    Blasenart.KONTAKTFRAGE, Blasenart.KONTAKTKARTE -> Column(Modifier.width(272.dp)) {
                        KontaktInhalt(b, partner, kontakte, farbe)
                    }
                    Blasenart.EINLADUNG -> Column(Modifier.width(272.dp)) {
                        EinladungInhalt(b, partner, kontakte, farbe)
                    }
                }
                // Seit dem Paket „Sende-Fortschritt“ (Variante A): Balken unter dem Inhalt, solange der Anhang hochgeht.
                val sendet = if (b.eigen) LocalSendefortschritte.current[b.schluessel] else null
                val randInnen = if (b.art == Blasenart.FOTO || b.art == Blasenart.VIDEO) 8.dp else 0.dp
                if (sendet != null) {
                    val breite = when (b.art) {
                        Blasenart.FOTO, Blasenart.SPRACHE -> 240.dp
                        Blasenart.VIDEO -> VIDEO_BLASE
                        else -> 260.dp
                    }
                    Sendebalken(sendet, breite - randInnen * 2, farbe, Modifier.padding(horizontal = randInnen))
                }
                Row(
                    Modifier.align(Alignment.End).padding(top = 2.dp, end = randInnen),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val leise = if (b.eigen) f.aufBernsteinHell.copy(alpha = 0.7f) else f.leise
                    if (b.bearbeitet) Text(stringResource(R.string.bearbeitet), color = leise, style = MaterialTheme.typography.labelMedium, fontStyle = FontStyle.Italic)
                    Text(uhrzeit, color = leise, style = MaterialTheme.typography.labelMedium)
                    if (sendet != null) {
                        Sendetext(sendet, leise)
                        Haken(b.zustand, sprache = b.art == Blasenart.SPRACHE)
                    } else if (zusatz != null) zusatz() else if (b.eigen && !b.ohneHaken) Haken(b.zustand, sprache = b.art == Blasenart.SPRACHE)
                }
            }
            if (b.reaktionen.isNotEmpty()) Reaktionsleiste(b, blatt)
        }
    }
}

/**
 * Langes Drücken, das auch über Fotos, Wiedergabe- und Speicherknöpfen in der Blase gilt (seit dem Paket
 * „Reaktionen“): Es hört schon im ersten Durchgang mit, bevor die Knöpfe den Finger nehmen. Bewegt sich der Finger
 * (die Liste scrollt) oder hebt er vor der Zeit ab, ist es kein langes Drücken, und der Tipp gilt wie immer. Danach
 * nimmt es den Rest der Berührung, damit nicht noch ein Foto aufgeht.
 */
private fun Modifier.langDruecken(schluessel: Any, aktion: () -> Unit): Modifier = pointerInput(schluessel) {
    awaitEachGesture {
        val unten = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val abgebrochen = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
            while (true) {
                val ereignis = awaitPointerEvent(PointerEventPass.Initial)
                if (ereignis.changes.size > 1) break
                val finger = ereignis.changes.firstOrNull { it.id == unten.id } ?: break
                if (!finger.pressed || finger.isConsumed) break
                if ((finger.position - unten.position).getDistance() > viewConfiguration.touchSlop) break
            }
            true
        }
        if (abgebrochen == null) {
            aktion()
            do {
                val ereignis = awaitPointerEvent(PointerEventPass.Initial)
                ereignis.changes.forEach { it.consume() }
            } while (ereignis.changes.any { it.pressed })
        }
    }
}

/**
 * Die Reaktionen unter einer Blase (seit dem Paket „Reaktionen“), klein und leicht über ihren Rand gezogen wie in
 * gängigen Messengern: jedes Emoji einmal, dahinter die Zahl, wenn es mehr als eins sind. Ein Tipp öffnet das Blatt,
 * dort steht, wer reagiert hat, und die eigene lässt sich ändern oder wegnehmen.
 */
@Composable
private fun Reaktionsleiste(b: Blase, antippen: () -> Unit) {
    val f = LocalFarben.current
    val emojis = b.reaktionen.map { it.emoji }.distinct()
    val ich = stringResource(R.string.reaktion_du)
    val ohne = stringResource(R.string.ohne_namen)
    val beschreibung = stringResource(
        R.string.reaktionen_beschreibung,
        b.reaktionen.joinToString(", ") { "${it.emoji} ${if (it.eigen) ich else it.name.ifBlank { ohne }}" },
    )
    Row(
        Modifier
            .padding(horizontal = 10.dp)
            .offset(y = (-6).dp)
            .clip(RoundedCornerShape(Rundung.mittel))
            .background(f.karte)
            .border(1.dp, if (b.eigeneReaktion != null) f.blau else f.linie, RoundedCornerShape(Rundung.mittel))
            .clickable(onClickLabel = stringResource(R.string.reagieren), role = Role.Button, onClick = antippen)
            .semantics(mergeDescendants = true) { contentDescription = beschreibung }
            .padding(horizontal = 8.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(emojis.joinToString(""), fontSize = 17.sp)
        if (b.reaktionen.size > 1) Text(b.reaktionen.size.toString(), color = f.leise, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(start = 2.dp))
    }
}

/**
 * Blatt mit Emojis (seit dem Paket „Reaktionen“): liegt unten über dem Chat wie die Fotowahl. Eine Reihe großer
 * Emojis, das eigene ist umrandet, noch einmal Tippen nimmt es weg. Darunter, wer schon reagiert hat, und bei eigenem
 * Text bis einen Tag danach „Nachricht ändern“.
 */
@Composable
private fun Reaktionsblatt(
    b: Blase,
    waehlen: (String) -> Unit,
    aendern: (() -> Unit)?,
    gruppe: Boolean,
    schliessen: () -> Unit,
    /** Seit dem Paket „Antworten“: ganz oben, der häufigste Weg nach dem langen Drücken. */
    antworten: (() -> Unit)? = null,
    /** Text in die Zwischenablage, neben „Antworten“. */
    kopieren: (() -> Unit)? = null,
    /** Seit dem Paket „Weiterleiten“: öffnet die Wahl des Chats, `null` ohne. */
    weiterleiten: (() -> Unit)? = null,
    /** Seit dem Paket „Nachrichten löschen“: öffnet die Rückfrage „Bei mir“ oder „Für alle“, `null` ohne. */
    loeschen: (() -> Unit)? = null,
    /** Nur in den Notizen: den Text in das Schreibfeld eines Chats setzen, `null` ohne. */
    inChatSetzen: (() -> Unit)? = null,
) {
    val f = LocalFarben.current
    val ich = stringResource(R.string.reaktion_du)
    val ohne = stringResource(R.string.ohne_namen)
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)).clickable(onClick = schliessen),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = Rundung.blatt, topEnd = Rundung.blatt)).background(f.karte)
                .pointerInput(Unit) { detectTapGestures { } }
                .padding(start = 18.dp, end = 18.dp, top = 22.dp, bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (antworten != null || kopieren != null) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    antworten?.let { Hauptknopf(stringResource(R.string.antworten), Modifier.weight(1f), zeichen = Symbolform.ANTWORTEN, onClick = it) }
                    kopieren?.let { Nebenknopf(stringResource(R.string.kopieren), Modifier.weight(1f), zeichen = Symbolform.KOPIEREN, onClick = it) }
                }
            }
            inChatSetzen?.let { Nebenknopf(stringResource(R.string.in_chat_setzen), zeichen = Symbolform.ANTWORTEN, onClick = it) }
            weiterleiten?.let { Nebenknopf(stringResource(R.string.weiterleiten), zeichen = Symbolform.WEITERLEITEN, onClick = it) }
            if (b.reagierbar) {
                Text(stringResource(R.string.reagieren_titel), color = f.tinte, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                // Gleich breit verteilt, so passen alle sechs auch bei „Sehr groß“ auf ein schmales Handy.
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (emoji in REAKTIONEN) {
                        val gewaehlt = emoji == b.eigeneReaktion
                        val wort = stringResource(if (gewaehlt) R.string.reaktion_wegnehmen else R.string.reaktion_setzen, emoji)
                        Box(
                            Modifier.weight(1f).aspectRatio(1f).clip(CircleShape)
                                .background(if (gewaehlt) f.bernsteinHell else f.grund)
                                .then(if (gewaehlt) Modifier.border(2.dp, f.blau, CircleShape) else Modifier)
                                .clickable(role = Role.Button) { waehlen(emoji) }
                                .semantics { contentDescription = wort },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(emoji, fontSize = 26.sp)
                        }
                    }
                }
                if (b.eigeneReaktion != null) {
                    Text(stringResource(R.string.reaktion_hinweis), color = f.leise, style = MaterialTheme.typography.bodyMedium)
                }
            }
            // In Gruppen und sobald der andere reagiert hat: wer was gewählt hat, in Worten.
            // Ohne Emojis (etwa nach einem geänderten Schlüssel) steht hier wenigstens, wer reagiert hat.
            if (b.reaktionen.isNotEmpty() && (gruppe || !b.reagierbar)) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (r in b.reaktionen) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(r.emoji, fontSize = 22.sp)
                            Text(if (r.eigen) ich else r.name.ifBlank { ohne }, color = f.tinte, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            }
            aendern?.let { Nebenknopf(stringResource(R.string.bearbeiten_titel), onClick = it) }
            loeschen?.let { Nebenknopf(stringResource(R.string.loeschen), onClick = it) }
            Nebenknopf(stringResource(R.string.abbrechen), onClick = schliessen)
        }
    }
}

/**
 * Seit dem Paket „Nachrichten löschen“ (Variante A vom 18.12.2026): die Rückfrage nach „Löschen“. „Bei mir“ lässt die
 * Nachricht nur hier verschwinden, „Für alle“ (nur bei eigenen) zieht sie bei allen zurück, es bleibt ein Platzhalter.
 */
@Composable
private fun LoeschenBlatt(fuerAlle: Boolean, schliessen: () -> Unit, loeschen: (fuerAlle: Boolean) -> Unit) {
    val f = LocalFarben.current
    Blatt(schliessen) {
        Text(stringResource(R.string.loeschen_frage), color = f.tinte, fontWeight = FontWeight.Bold, fontSize = 20.sp)
        Hauptknopf(stringResource(R.string.loeschen_bei_mir)) { loeschen(false) }
        if (fuerAlle) {
            Nebenknopf(stringResource(R.string.loeschen_fuer_alle)) { loeschen(true) }
            Text(stringResource(R.string.loeschen_hinweis), color = f.leise, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** Die Emojis im Blatt (seit dem Paket „Reaktionen“): wenige, gut zu unterscheiden, wie in gängigen Messengern. */
internal val REAKTIONEN = listOf("❤️", "👍", "😂", "😮", "😢", "🙏")

/**
 * Text einer eigenen Nachricht ändern (Paket „Nachrichten bearbeiten“): liegt unten über dem Chat wie die
 * Fotowahl, mit dem alten Text im Feld, „Speichern“ und „Abbrechen“. Beim anderen steht danach „bearbeitet“.
 * Seit dem Paket „Personen umbenennen“ auch für den Namen eines Menschen ([einzeilig], höchstens
 * [NAME_BYTES] Bytes wie im Kern).
 */
@Composable
internal fun Aenderungsblatt(
    alt: String,
    titel: String,
    hinweis: String,
    speichern: (String) -> Unit,
    schliessen: () -> Unit,
    einzeilig: Boolean = false,
) {
    val f = LocalFarben.current
    var text by remember { mutableStateOf(TextFieldValue(alt, TextRange(alt.length))) }
    val fokus = remember { FocusRequester() }
    LaunchedEffect(Unit) { fokus.requestFocus() }
    Box(
        Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.35f)).clickable(onClick = schliessen),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = Rundung.blatt, topEnd = Rundung.blatt)).background(f.karte)
                // Tipps auf das Blatt selbst schließen es nicht (sonst wäre der geänderte Text weg).
                .pointerInput(Unit) { detectTapGestures { } }
                .imePadding()
                .padding(start = 18.dp, end = 18.dp, top = 22.dp, bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(titel, color = f.tinte, fontWeight = FontWeight.Bold, fontSize = 20.sp)
            TextField(
                value = text,
                // Ein Name darf nicht länger werden als der Kern annimmt, sonst ginge „Speichern“ still verloren.
                onValueChange = { text = if (einzeilig) gekuerzt(it, NAME_BYTES) else it },
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = f.tinte),
                maxLines = if (einzeilig) 1 else 6,
                singleLine = einzeilig,
                shape = RoundedCornerShape(Rundung.gross),
                keyboardOptions = KeyboardOptions(capitalization = if (einzeilig) KeyboardCapitalization.Words else KeyboardCapitalization.Sentences),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = f.grund, unfocusedContainerColor = f.grund,
                    focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                    unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                    cursorColor = f.blau,
                ),
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).border(2.dp, f.linie, RoundedCornerShape(Rundung.gross)).focusRequester(fokus),
            )
            Text(hinweis, color = f.leise, style = MaterialTheme.typography.bodyMedium)
            Hauptknopf(stringResource(R.string.speichern), aktiv = text.text.isNotBlank(), onClick = { speichern(text.text) })
            Nebenknopf(stringResource(R.string.abbrechen), onClick = schliessen)
        }
    }
}

/** Höchstens so viele Bytes hat ein Name (`Inhalt.MAX_NAME` im Kern, die App sieht den Kern nicht, `NamenTest` vergleicht). */
internal const val NAME_BYTES = 64

/**
 * Kürzt [wert] auf höchstens [bytes] Bytes UTF-8, ohne ein Zeichen zu zerteilen (Paket „Personen umbenennen“). Ein
 * zu langer eingefügter Name kommt so gekürzt ins Feld, statt dass das Feld scheinbar nichts annimmt.
 */
internal fun gekuerzt(wert: TextFieldValue, bytes: Int): TextFieldValue {
    if (wert.text.encodeToByteArray().size <= bytes) return wert
    var ende = 0
    var summe = 0
    while (ende < wert.text.length) {
        val punkt = wert.text.codePointAt(ende)
        val laenge = String(Character.toChars(punkt)).encodeToByteArray().size
        if (summe + laenge > bytes) break
        summe += laenge
        ende += Character.charCount(punkt)
    }
    val text = wert.text.substring(0, ende)
    return TextFieldValue(text, TextRange(text.length))
}

@Composable
private fun Haken(z: Zustand, beschreiben: Boolean = true, sprache: Boolean = false) {
    val f = LocalFarben.current
    // Seit dem Paket „Angehört 2“: Bei einer Sprachnachricht stehen zwei Zeichen nebeneinander. Der Haken sagt, dass der
    // andere das Gespräch geöffnet hat, das Mikrofon daneben, ob er sie wirklich abgespielt hat (grau: noch nicht).
    if (sprache && (z == Zustand.GELESEN || z == Zustand.ANGEHOERT)) {
        val angehoert = z == Zustand.ANGEHOERT
        val beschreibung = stringResource(if (angehoert) R.string.tick_gelesen_angehoert else R.string.tick_gelesen_nicht_angehoert)
        Row(
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = if (beschreiben) Modifier.semantics(mergeDescendants = true) { contentDescription = beschreibung } else Modifier,
        ) {
            Zeichen(Symbolform.GELESEN, VERLAUF, 17.dp)
            Zeichen(Symbolform.MIKROFON, if (angehoert) VERLAUF else f.aufBernsteinHell.copy(alpha = 0.7f), 17.dp)
        }
        return
    }
    val leise = f.aufBernsteinHell.copy(alpha = 0.7f)
    val (form, beschreibung, farbe) = when (z) {
        Zustand.WARTET -> Triple(Symbolform.UHR, stringResource(R.string.tick_wartet), leise)
        Zustand.GESENDET -> Triple(Symbolform.HAKEN, stringResource(R.string.tick_gesendet), leise)
        Zustand.ANGEKOMMEN -> Triple(Symbolform.ZWEI_HAKEN, stringResource(R.string.tick_angekommen), leise)
        Zustand.GELESEN -> Triple(Symbolform.GELESEN, stringResource(R.string.tick_gelesen), VERLAUF)
        // Seit dem Paket „Angehört“: Die Sprachnachricht wurde abgespielt, das Mikrofon färbt sich.
        Zustand.ANGEHOERT -> Triple(Symbolform.MIKROFON, stringResource(R.string.tick_angehoert), VERLAUF)
        Zustand.NICHT_GESENDET -> Triple(Symbolform.WARNUNG, stringResource(R.string.status_nicht_gesendet), f.koralle)
        Zustand.NEU -> return
    }
    Zeichen(form, farbe, 17.dp, modifier = if (beschreiben) Modifier.semantics { contentDescription = beschreibung } else Modifier)
}

/**
 * In der letzten eigenen Nachricht zu zweit neben der Uhrzeit: ein Wort und der Haken (seit dem Paket „Gelesen ohne
 * Verschieben“, vorher „Mia hat es gelesen“ als eigene Zeile, die die Blasen verschob, sobald sie kam oder ging).
 */
@Composable
private fun Kurzwort(z: Zustand, offline: Boolean, sprache: Boolean = false) {
    val f = LocalFarben.current
    // Ohne Internet sagt es die Warnung darunter, das Wort käme ihr in die Quere.
    if (z == Zustand.WARTET && offline) return Haken(z)
    val (text, farbe) = when (z) {
        Zustand.WARTET -> stringResource(R.string.tick_wartet) to f.aufBernsteinHell.copy(alpha = 0.7f)
        Zustand.GESENDET -> stringResource(R.string.tick_gesendet) to f.aufBernsteinHell.copy(alpha = 0.7f)
        Zustand.ANGEKOMMEN -> stringResource(R.string.tick_angekommen) to f.aufBernsteinHell.copy(alpha = 0.7f)
        Zustand.GELESEN -> stringResource(R.string.tick_gelesen) to f.blau
        Zustand.ANGEHOERT -> stringResource(if (sprache) R.string.tick_gelesen else R.string.tick_angehoert) to f.blau
        Zustand.NICHT_GESENDET -> stringResource(R.string.kurz_nicht_gesendet) to f.koralle
        Zustand.NEU -> return
    }
    Text(text, color = farbe, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
    Haken(z, beschreiben = false, sprache = sprache)
}

/** In einer Gruppe: wie weit die letzte eigene Nachricht ist, ein Tipp zeigt die Namen ([Statusblatt]). */
@Composable
private fun GruppenKurzwort(b: Blase, antippen: () -> Unit) {
    val f = LocalFarben.current
    val g = Gruppenstatus.aus(b.haken)
    val leise = f.aufBernsteinHell.copy(alpha = 0.7f)
    val (text, form, farbe) = when (g.kurz) {
        Kurzstatus.ALLE_ANGEHOERT -> Triple(stringResource(R.string.kurz_alle_angehoert), Symbolform.MIKROFON, f.blau)
        Kurzstatus.TEILS_ANGEHOERT -> Triple(stringResource(R.string.kurz_teils_angehoert, g.angehoert.size, g.gesamt), Symbolform.MIKROFON, f.blau)
        Kurzstatus.ALLE_GELESEN -> Triple(stringResource(R.string.kurz_alle_gelesen), Symbolform.GELESEN, f.blau)
        Kurzstatus.TEILS_GELESEN -> Triple(stringResource(R.string.kurz_teils_gelesen, g.gelesen.size, g.gesamt), Symbolform.GELESEN, f.blau)
        Kurzstatus.ALLE_ANGEKOMMEN -> Triple(stringResource(R.string.kurz_alle_angekommen), Symbolform.ZWEI_HAKEN, leise)
        Kurzstatus.TEILS_ANGEKOMMEN -> Triple(stringResource(R.string.kurz_teils_angekommen, g.angekommen.size, g.gesamt), Symbolform.ZWEI_HAKEN, leise)
        Kurzstatus.UNTERWEGS -> Triple(stringResource(R.string.kurz_unterwegs), Symbolform.UHR, leise)
        Kurzstatus.NICHT_GESENDET -> Triple(stringResource(R.string.kurz_nicht_gesendet), Symbolform.WARNUNG, f.koralle)
    }
    Row(
        Modifier.clip(RoundedCornerShape(Rundung.klein))
            .clickable(onClickLabel = stringResource(R.string.kurz_wer)) { antippen() }
            .padding(horizontal = 4.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, color = farbe, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
        Zeichen(form, if (form == Symbolform.GELESEN || form == Symbolform.MIKROFON) VERLAUF else farbe, 17.dp)
    }
}

/** Unter einer eigenen Nachricht zu zweit nur, wenn jemand etwas tun muss oder es nicht von selbst weitergeht. */
@Composable
private fun Warnungen(z: Zustand, wartet: String?) {
    when {
        z == Zustand.NICHT_GESENDET -> Warnbox { Warnzeile(stringResource(R.string.status_nicht_gesendet)) }
        z == Zustand.WARTET && wartet != null -> Warnbox { Warnzeile(wartet) }
    }
}

/** Dasselbe in einer Gruppe: wartet auf Internet oder ging an jemanden nicht hinaus. */
@Composable
private fun Gruppenwarnungen(b: Blase, wartetText: String?) {
    val g = Gruppenstatus.aus(b.haken)
    val wartet = wartetText != null && g.wartetNur && g.unterwegs.isNotEmpty()
    if (!wartet && g.nichtGesendet.isEmpty()) return
    Warnbox {
        if (wartet) Warnzeile(wartetText)
        if (g.nichtGesendet.isNotEmpty()) Warnzeile(stringResource(R.string.gruppe_nicht_gesendet_an, aufzaehlen(g.nichtGesendet)))
    }
}

/** Unter einer eigenen Nachricht, die seit 30 Tagen nicht angekommen ist. */
@Composable
private fun Verfallzeile(verfall: Verfall, erneut: () -> Unit) {
    val f = LocalFarben.current
    Warnbox {
        if (verfall == Verfall.WIRD_VERSUCHT) {
            Text(stringResource(R.string.verfall_wird_versucht), color = f.tinte.copy(alpha = 0.7f), style = MaterialTheme.typography.labelMedium)
        } else {
            Warnzeile(stringResource(R.string.verfall_nicht_angekommen))
            TextButton(onClick = erneut) { Text(stringResource(R.string.verfall_erneut)) }
        }
    }
}

@Composable
private fun Warnbox(inhalt: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 4.dp, end = 4.dp), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        inhalt()
    }
}

/** Blatt von unten mit den Namen: wer gelesen hat, bei wem es ankam, zu wem es unterwegs ist. */
@Composable
private fun Statusblatt(b: Blase, wartet: String?, schliessen: () -> Unit) {
    val f = LocalFarben.current
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)).clickable(onClick = schliessen),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = Rundung.blatt, topEnd = Rundung.blatt)).background(f.karte)
                // Tipps auf das Blatt selbst schließen es nicht.
                .pointerInput(Unit) { detectTapGestures { } }
                .padding(start = 18.dp, end = 18.dp, top = 22.dp, bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            GruppenStatuszeile(b, wartet)
            Nebenknopf(stringResource(R.string.schliessen), onClick = schliessen)
        }
    }
}

/**
 * Wo die letzte eigene Nachricht in einer Gruppe steht (seit M8c): in ganzen Worten, wer sie gelesen hat, bei wem
 * sie angekommen ist und zu wem sie noch unterwegs ist. Seit dem Paket „Gelesen ohne Verschieben“ im [Statusblatt].
 */
@Composable
private fun GruppenStatuszeile(b: Blase, wartet: String?) {
    val f = LocalFarben.current
    val g = Gruppenstatus.aus(b.haken)
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.Start, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when {
            g.alleAngehoert -> Status(stringResource(R.string.gruppe_alle_angehoert), f.blau, Symbolform.MIKROFON)
            g.alleGelesen -> Status(stringResource(R.string.gruppe_alle_gelesen), f.blau, Symbolform.GELESEN)
            g.alleAngekommen -> Status(stringResource(R.string.gruppe_alle_angekommen), f.leise, Symbolform.ZWEI_HAKEN)
            else -> {
                if (g.angehoert.isNotEmpty()) Status(stringResource(R.string.gruppe_angehoert_von, aufzaehlen(g.angehoert)), f.blau, Symbolform.MIKROFON)
                if (g.gelesen.isNotEmpty()) Status(stringResource(R.string.gruppe_gelesen_von, aufzaehlen(g.gelesen)), f.blau)
                if (g.angekommen.isNotEmpty()) Status(stringResource(R.string.gruppe_angekommen_bei, aufzaehlen(g.angekommen)), f.leise, Symbolform.ZWEI_HAKEN)
                if (g.unterwegs.isNotEmpty()) {
                    if (wartet != null && g.wartetNur) {
                        Warnzeile(wartet)
                    } else {
                        Status(stringResource(R.string.gruppe_unterwegs_zu, aufzaehlen(g.unterwegs)), f.leise, Symbolform.UHR)
                    }
                }
            }
        }
        if (g.nichtGesendet.isNotEmpty()) Warnzeile(stringResource(R.string.gruppe_nicht_gesendet_an, aufzaehlen(g.nichtGesendet)))
    }
}

@Composable
private fun Warnzeile(text: String) {
    val f = LocalFarben.current
    Text(
        text,
        color = f.koralle,
        fontWeight = FontWeight.Bold,
        fontSize = 16.sp,
        modifier = Modifier.clip(RoundedCornerShape(Rundung.mittel)).background(f.koralleHell).padding(horizontal = 12.dp, vertical = 8.dp),
    )
}

/** „Mia“, „Mia und Paul“, „Mia, Paul und Lina“. */
@Composable
internal fun aufzaehlen(namen: List<String>): String = when (namen.size) {
    0 -> ""
    1 -> namen[0]
    else -> stringResource(R.string.aufzaehlung, namen.dropLast(1).joinToString(", "), namen.last())
}

/** Unter dem Gruppennamen: wer dabei ist, „du“ zuletzt. */
@Composable
private fun mitgliederzeile(g: Gruppenansicht): String {
    val andere = g.mitglieder.filter { !it.ich }.map { it.name.ifBlank { stringResource(R.string.ohne_namen) } }
    val ich = g.mitglieder.any { it.ich } && g.aktiv
    return aufzaehlen(if (ich) andere + stringResource(R.string.du_klein) else andere)
}

@Composable
private fun Status(text: String, farbe: androidx.compose.ui.graphics.Color, form: Symbolform? = null) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (form != null) Zeichen(form, if (form == Symbolform.GELESEN) VERLAUF else farbe, 20.dp)
        Text(text, color = farbe, fontWeight = FontWeight.Bold, fontSize = 17.sp)
    }
}

@Composable
private fun Schreibfeld(
    senden: (String) -> Unit,
    foto: () -> Unit,
    mehr: () -> Unit,
    sprechen: Sprechwege,
    aufnahme: Aufnahmestand?,
    vorschau: Sprachvorschau?,
    wiedergabe: Wiedergabestand,
    hinweis: Sprechhinweis?,
    dateihinweis: Dateihinweis?,
    emojisZuletzt: List<String>,
    emojiBenutzt: (String) -> Unit,
    emojiAnfangsOffen: Boolean,
    diktieren: Diktierwege,
    diktat: Diktatstand,
    antwort: Zitatanzeige? = null,
    antwortZeigen: (String) -> Unit = {},
    antwortWeg: () -> Unit = {},
    antwortFokus: Int = 0,
    antwortFokusErledigt: () -> Unit = {},
    einsatz: String? = null,
    einsatzErledigt: () -> Unit = {},
) {
    val f = LocalFarben.current
    // Seit dem Paket „Emoji-Auswahl“ mit Schreibmarke, damit Emojis dort hineinkommen, wo sie steht.
    var text by remember { mutableStateOf(TextFieldValue("")) }
    // Die Emoji-Auswahl liegt an Stelle der Tastatur. Ein Tipp ins Feld holt die Tastatur zurück und schließt sie.
    var emojiOffen by remember { mutableStateOf(emojiAnfangsOffen) }
    val auswahlZeigen = emojiOffen && aufnahme == null && vorschau == null
    if (auswahlZeigen) BackHandler { emojiOffen = false }
    // Eine Aufnahme schließt die Auswahl, danach kommt wieder die gewohnte Ansicht mit „Foto“ und „Sprechen“.
    val sprichtGerade = aufnahme != null || vorschau != null
    LaunchedEffect(sprichtGerade) { if (sprichtGerade) emojiOffen = false }
    val tastatur = LocalSoftwareKeyboardController.current
    val fokusManager = LocalFocusManager.current
    val fokus = remember { FocusRequester() }
    // „In einen Chat setzen“: Der Text kommt ins Feld, hinter schon Getipptes, und lässt sich vor dem Senden ändern.
    // Während einer Sprach- oder Videovorschau ist das Feld nicht da: Dann nur den Text ablegen, ohne Fokus.
    LaunchedEffect(einsatz) {
        val neu = einsatz ?: return@LaunchedEffect
        val ganz = if (text.text.isBlank()) neu else "${text.text}\n$neu"
        text = TextFieldValue(ganz, TextRange(ganz.length))
        einsatzErledigt()
        if (!sprichtGerade) {
            fokus.requestFocus()
            tastatur?.show()
        }
    }
    // Zuletzt benutzte nur beim Öffnen übernehmen, sonst springen sie beim Antippen unter dem Finger weg.
    val zuletzt = remember(auswahlZeigen) { emojisZuletzt }
    // Seit dem Paket „Diktieren“: Was schon im Feld stand, bleibt, das Gesprochene kommt dahinter und wächst mit.
    var vorDiktat by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(diktat.laeuft, diktat.gesagt) {
        if (diktat.laeuft && vorDiktat == null) vorDiktat = text.text
        val vor = vorDiktat ?: return@LaunchedEffect
        val neu = Diktattext.imFeld(vor, diktat.gesagt)
        text = TextFieldValue(neu, TextRange(neu.length))
        if (!diktat.laeuft) vorDiktat = null
    }
    // Beendet ein laufendes Diktat. Den letzten Stand schreibt danach der Effekt oben ins Feld, nur beim Senden
    // nicht, denn das Feld wird gleich leer.
    val diktatAus = { fuerSenden: Boolean ->
        if (diktat.laeuft) diktieren.beenden()
        if (fuerSenden) vorDiktat = null
    }
    // Eine Sprachnachricht oder das Verlassen des Gesprächs beendet das Diktat, der Text bleibt.
    LaunchedEffect(sprichtGerade) { if (sprichtGerade) diktatAus(false) }
    val beendenAktuell by rememberUpdatedState(diktieren.beenden)
    val laeuftAktuell by rememberUpdatedState(diktat.laeuft)
    DisposableEffect(Unit) { onDispose { if (laeuftAktuell) beendenAktuell() } }
    // Seit dem Paket „Antworten“: Nach „Antworten“ gleich die Tastatur, außer es läuft eine Sprachnachricht.
    LaunchedEffect(antwortFokus) {
        if (antwortFokus > 0 && !sprichtGerade && !diktat.laeuft) {
            emojiOffen = false
            fokus.requestFocus()
            tastatur?.show()
        }
        // Nur einmal je Tippen: Kommt das Feld später wieder (etwa nach einem Hinweis), öffnet sich nichts von selbst.
        if (antwortFokus > 0) antwortFokusErledigt()
    }
    Column(Modifier.fillMaxWidth().background(f.grund)) {
        HorizontalDivider(color = f.linie)
        // Worauf die nächste Nachricht antwortet, ob Text, Sprachnachricht, Foto oder Datei. ✕ bricht ab.
        antwort?.let { AntwortLeiste(it, zeigen = { antwortZeigen(it.ziel) }, abbrechen = antwortWeg) }
        // Während der Aufnahme und mit Vorschau steht an Stelle des Schreibfelds, was gerade läuft. Der Text bleibt erhalten.
        if (aufnahme != null) {
            Box(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 10.dp)) {
                if (aufnahme.video) VideoAufnahmeLeiste(aufnahme, sprechen) else AufnahmeLeiste(aufnahme)
            }
        } else if (vorschau != null) {
            Box(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 10.dp)) {
                if (vorschau.video) VideoVorschauLeiste(vorschau, sprechen, wiedergabe) else VorschauLeiste(vorschau, sprechen, wiedergabe)
            }
        } else Row(
            Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val emojiName = stringResource(if (auswahlZeigen) R.string.emoji_tastatur else R.string.emoji_oeffnen)
            TextField(
                value = text,
                onValueChange = { text = it },
                placeholder = { Text(stringResource(R.string.nachricht_schreiben), style = MaterialTheme.typography.bodyLarge, maxLines = 1) },
                leadingIcon = {
                    Box(
                        Modifier.size(48.dp).clip(CircleShape)
                            .clickable(role = Role.Button) {
                                if (auswahlZeigen) {
                                    emojiOffen = false
                                    fokus.requestFocus()
                                    tastatur?.show()
                                } else {
                                    diktatAus(false)
                                    tastatur?.hide()
                                    fokusManager.clearFocus()
                                    emojiOffen = true
                                }
                            }
                            .semantics { contentDescription = emojiName },
                        contentAlignment = Alignment.Center,
                    ) {
                        Zeichen(if (auswahlZeigen) Symbolform.TASTATUR else Symbolform.SMILEY, groesse = 26.dp)
                    }
                },
                trailingIcon = if (diktieren.verfuegbar && (text.text.isBlank() || diktat.laeuft)) {
                    {
                        DiktierKnopf(
                            diktat.laeuft,
                            beginnen = {
                                emojiOffen = false
                                tastatur?.hide()
                                diktieren.beginnen()
                            },
                            beenden = { diktatAus(false) },
                        )
                    }
                } else null,
                // Während des Diktats schreibt nur die Erkennung, danach lässt sich alles ändern.
                readOnly = diktat.laeuft,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = f.tinte),
                maxLines = 5,
                shape = RoundedCornerShape(Rundung.gross),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = f.karte, unfocusedContainerColor = f.karte,
                    focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                    unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                    cursorColor = f.blau,
                ),
                modifier = Modifier.weight(1f).heightIn(min = 56.dp)
                    .border(if (diktat.laeuft) 2.dp else 1.dp, if (diktat.laeuft) f.blau else f.linie, RoundedCornerShape(Rundung.gross))
                    .focusRequester(fokus)
                    .onFocusChanged { if (it.isFocused) emojiOffen = false },
            )
            val leer = text.text.isBlank()
            // Senden (Stil „Ruhig“): Strichpfeil nach oben in Koralle im runden Quadrat, leer grau. Kein Papierflieger.
            val beschreibung = stringResource(R.string.senden)
            Box(
                Modifier.size(56.dp).clip(RoundedCornerShape(Rundung.gross))
                    .background(if (leer) f.linie else f.koralle)
                    .clickable(enabled = !leer, role = Role.Button) {
                        diktatAus(true)
                        senden(text.text)
                        text = TextFieldValue("")
                    }
                    .semantics { contentDescription = beschreibung },
                contentAlignment = Alignment.Center,
            ) {
                Zeichen(Symbolform.SENDEN, if (leer) f.leise else MaterialTheme.colorScheme.onError, 28.dp)
            }
        }
        val satz = when {
            aufnahme != null -> null
            diktat.laeuft -> null
            hinweis != null -> when (hinweis) {
                Sprechhinweis.HOCHZIEHEN -> R.string.sprechen_hochziehen
                Sprechhinweis.ZU_KURZ -> R.string.sprechen_zu_kurz
                Sprechhinweis.JETZT_SPRECHEN -> R.string.sprechen_jetzt
                Sprechhinweis.MIKROFON_FEHLT -> R.string.sprechen_mikrofon_fehlt
                Sprechhinweis.AUFNAHME_FEHLER -> R.string.sprechen_fehler
                Sprechhinweis.NICHT_GESENDET -> R.string.sprechen_nicht_gesendet
                Sprechhinweis.VIDEO_HOCHZIEHEN -> R.string.video_hochziehen
                Sprechhinweis.VIDEO_ZU_KURZ -> R.string.video_zu_kurz
                Sprechhinweis.VIDEO_JETZT -> R.string.video_jetzt
                Sprechhinweis.KAMERA_FEHLT -> R.string.video_kamera_fehlt
            }
            dateihinweis != null -> dateihinweisText(dateihinweis)
            // Hinweise zum Diktieren zuletzt, damit sie Sprachnachrichten und Dateien nicht verdecken.
            diktat.hinweis != null -> when (diktat.hinweis) {
                Diktathinweis.MIKROFON_FEHLT -> R.string.diktieren_mikrofon_fehlt
                Diktathinweis.NICHTS_GEHOERT -> R.string.diktieren_nichts
                Diktathinweis.SPRACHE_LAEDT -> R.string.diktieren_sprache_laedt
                Diktathinweis.GEHT_NICHT -> R.string.diktieren_geht_nicht
                Diktathinweis.FEHLER -> R.string.diktieren_fehler
            }
            else -> null
        }
        if (satz != null) {
            Text(
                stringResource(satz),
                color = f.aufBernsteinHell,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 10.dp)
                    .clip(RoundedCornerShape(Rundung.mittel)).background(f.bernsteinHell).padding(horizontal = 14.dp, vertical = 10.dp),
            )
        }
        if (diktat.laeuft && aufnahme == null && vorschau == null) DiktatLeiste()
        // Große Knöpfe wie im Klickentwurf: „Foto“ und „Sprechen“, während der Aufnahme „Verwerfen“ und „Stopp“,
        // an der Vorschau „Löschen“ und „Senden“.
        val knoepfe = Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 14.dp)
        if (auswahlZeigen) {
            EmojiAuswahl(
                zuletzt,
                waehlen = { e ->
                    text = mitEmoji(text, e)
                    emojiBenutzt(e)
                },
                loeschen = { text = ohneLetztesZeichen(text) },
            )
        } else if (aufnahme != null || vorschau != null) {
            SprechKnoepfe(aufnahme != null, vorschau?.sendet == true, sprechen, knoepfe)
        } else Row(knoepfe, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            // Seit dem Paket „Chat-Ansicht neu“ (Variante B): eine flache Reihe, Zeichen und Wort nebeneinander, damit
            // mehr Platz für Nachrichten bleibt. Die Wörter bleiben, notfalls etwas kleiner.
            val schrift = 15.sp
            GrosserKnopf(stringResource(R.string.foto), Modifier.weight(1f), schrift, flach = true, onClick = foto) { Kamerazeichen(it, FLACH_ZEICHEN) }
            SprechKnopf(sprechen, modifier = Modifier.weight(1.15f), schrift = schrift, flach = true)
            // Seit dem Paket „Videonotizen“ (Variante A): dritter Knopf, gleiche Geste wie „Sprechen“.
            if (sprechen.videoMoeglich) SprechKnopf(sprechen, modifier = Modifier.weight(1f), video = true, schrift = schrift, flach = true)
            val mehrBeschreibung = stringResource(R.string.mehr_beschreibung)
            GrosserKnopf(
                stringResource(R.string.mehr),
                // TalkBack soll ihn nicht mit „Mehr“ oben (drei Punkte) verwechseln.
                Modifier.weight(1f).semantics { contentDescription = mehrBeschreibung },
                schrift,
                flach = true,
                onClick = mehr,
            ) { Zeichen(Symbolform.MEHR, it, FLACH_ZEICHEN) }
        }
    }
}

/** Setzt [emoji] an der Schreibmarke ein, eine Markierung ersetzt es. Die Marke steht danach hinter dem Emoji. */
internal fun mitEmoji(t: TextFieldValue, emoji: String): TextFieldValue {
    val von = t.selection.min.coerceIn(0, t.text.length)
    val bis = t.selection.max.coerceIn(von, t.text.length)
    return TextFieldValue(t.text.replaceRange(von, bis, emoji), TextRange(von + emoji.length))
}

/**
 * Löschen in der Emoji-Auswahl: eine Markierung oder das Zeichen vor der Schreibmarke, ganze Emojis samt Hautton
 * und Verbindungen (Grenzen der Zeichen von ICU aus Android).
 */
private fun ohneLetztesZeichen(t: TextFieldValue): TextFieldValue {
    val von = t.selection.min.coerceIn(0, t.text.length)
    val bis = t.selection.max.coerceIn(von, t.text.length)
    if (von != bis) return TextFieldValue(t.text.removeRange(von, bis), TextRange(von))
    if (von == 0) return t
    val grenzen = android.icu.text.BreakIterator.getCharacterInstance()
    grenzen.setText(t.text)
    val vor = grenzen.preceding(von).takeIf { it != android.icu.text.BreakIterator.DONE } ?: (von - 1)
    return TextFieldValue(t.text.removeRange(vor, von), TextRange(vor))
}

/**
 * Wo die Liste eines Chats steht (seit dem Paket „Trennlinien im Chat“), solange dasselbe Gespräch offen ist, auch
 * über Vollbild und Kamera hinweg. [vorher] ist die Zahl der Einträge beim letzten Blick, nur im Arbeitsspeicher.
 */
class Chatlage {
    val liste = LazyListState()
    internal var vorher = 0
}

internal enum class Tagesart { HEUTE, GESTERN, DATUM }

internal sealed interface Eintrag {
    val schluessel: String

    class Tag(val art: Tagesart, val text: String, override val schluessel: String) : Eintrag

    /** Die Linie „Neue Nachrichten“ über der ersten Blase, die beim Öffnen ungelesen war. */
    object Neu : Eintrag {
        override val schluessel: String get() = "neu-ab"
    }

    class Nachricht(val blase: Blase, val uhrzeit: String, val zeigeVon: Boolean = false) : Eintrag {
        override val schluessel: String get() = blase.schluessel
    }
}

private val uhr = DateTimeFormatter.ofPattern("H:mm", Locale.GERMAN)
private val datum = DateTimeFormatter.ofPattern("EEEE, d. MMMM", Locale.GERMAN)
private val datumMitJahr = DateTimeFormatter.ofPattern("EEEE, d. MMMM yyyy", Locale.GERMAN)

/** Wie die Tageszeile ein Datum nennt, das weder heute noch gestern ist: mit Wochentag, aus anderen Jahren mit Jahr. */
internal fun tagestext(tag: LocalDate, heute: LocalDate): String = (if (tag.year == heute.year) datum else datumMitJahr).format(tag)

/**
 * Blasen mit Tageszeilen dazwischen („Heute“, „Gestern“, sonst Wochentag und Datum) und seit dem Paket „Trennlinien
 * im Chat“ der Linie „Neue Nachrichten“ über der Blase [neuAb] (nach der Tageszeile, wenn dort ein Tag beginnt).
 */
internal fun eintraege(blasen: List<Blase>, zone: ZoneId, heute: LocalDate, neuAb: String? = null): List<Eintrag> {
    val ergebnis = ArrayList<Eintrag>(blasen.size + 4)
    var tag: LocalDate? = null
    var vorige: Blase? = null
    for (b in blasen) {
        val zeit = Instant.ofEpochMilli(b.zeit).atZone(zone)
        val d = zeit.toLocalDate()
        if (d != tag) {
            tag = d
            val art = when (d) {
                heute -> Tagesart.HEUTE
                heute.minusDays(1) -> Tagesart.GESTERN
                else -> Tagesart.DATUM
            }
            // Mit der ersten Blase des Tags im Schlüssel: Springt die Uhr zurück, kommt ein Tag zweimal, der
            // Schlüssel aber nie (LazyColumn bricht bei doppelten ab).
            ergebnis += Eintrag.Tag(art, tagestext(d, heute), "tag-$d-${b.schluessel}")
            vorige = null
        }
        if (b.schluessel == neuAb) {
            ergebnis += Eintrag.Neu
            vorige = null
        }
        val v = vorige
        val zeigeVon = b.von != null && (v == null || v.eigen || v.von != b.von)
        ergebnis += Eintrag.Nachricht(b, uhr.format(zeit), zeigeVon)
        vorige = b
    }
    return ergebnis
}

/** Schriftgröße in sp für eine Nachricht aus [anzahl] Emojis: eins am größten, drei noch deutlich über dem Text. */
internal fun emojiGroesse(anzahl: Int): Int = when (anzahl) {
    1 -> 52
    2 -> 44
    else -> 36
}

/**
 * „Diktieren“ rechts im Schreibfeld (Paket „Diktieren“, Variante B, Wahl des Eigentümers vom 12.12.2026). Seit dem
 * Paket „Chat-Ansicht neu“ nur das eigene Zeichen (Mikrofon mit Zeilen), TalkBack sagt „Diktieren“. Während des
 * Diktats „Fertig“ in Rohrblau.
 */
@Composable
private fun DiktierKnopf(laeuft: Boolean, beginnen: () -> Unit, beenden: () -> Unit) {
    val f = LocalFarben.current
    val wort = stringResource(if (laeuft) R.string.diktieren_fertig else R.string.diktieren)
    Row(
        Modifier.padding(end = 6.dp).heightIn(min = 48.dp).clip(RoundedCornerShape(Rundung.mittel))
            .clickable(role = Role.Button) { if (laeuft) beenden() else beginnen() }
            .semantics(mergeDescendants = true) { if (!laeuft) contentDescription = wort },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.clip(RoundedCornerShape(Rundung.mittel)).background(if (laeuft) f.blau else f.blau.copy(alpha = 0.12f))
                .padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            // Seit dem Paket „Chat-Ansicht neu“: nur das Zeichen, damit „Nachricht“ ins Feld passt; während des Diktats „Fertig“.
            if (!laeuft) Zeichen(Symbolform.DIKTIEREN, f.blau, 22.dp)
            else Text(
                wort,
                color = f.aufBlau,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

/** Unter dem Schreibfeld, solange diktiert wird: ein roter Punkt und ein Satz, dass zugehört wird. */
@Composable
private fun DiktatLeiste() {
    val f = LocalFarben.current
    Row(
        Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 10.dp)
            .clip(RoundedCornerShape(Rundung.mittel)).background(f.blau.copy(alpha = 0.12f))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(f.koralle))
        Text(
            stringResource(R.string.diktieren_hoert),
            color = f.tinte,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

/** Die Zeile eines Zitats (Paket „Antworten“): Text, sonst in Worten, was es ist. */
@Composable
private fun zitatzeile(z: Zitatanzeige): String = when (z.art) {
    Zitatart.TEXT -> z.text.ifBlank { "…" }
    Zitatart.FOTO -> if (z.text.isBlank()) stringResource(R.string.foto) else stringResource(R.string.foto_mit_text, z.text)
    Zitatart.SPRACHE -> if (z.dauerMs > 0) stringResource(R.string.sprachnachricht_mit_dauer, dauer(z.dauerMs)) else stringResource(R.string.sprachnachricht)
    Zitatart.DATEI -> if (z.text.isBlank()) stringResource(R.string.zitat_datei) else stringResource(R.string.datei_mit_name, z.text)
    Zitatart.VIDEO -> if (z.dauerMs > 0) stringResource(R.string.zitat_video_dauer, dauer(z.dauerMs)) else stringResource(R.string.videonotiz)
}

private fun zitatsymbol(art: Zitatart): Symbolform? = when (art) {
    Zitatart.TEXT -> null
    Zitatart.FOTO -> Symbolform.KAMERA
    Zitatart.SPRACHE -> Symbolform.MIKROFON
    Zitatart.DATEI -> Symbolform.DATEI
    Zitatart.VIDEO -> Symbolform.VIDEO
}

/**
 * Das Zitat oben in einer Blase (Paket „Antworten“, Variante A): blauer Strich, wer es schrieb, eine Zeile davon. Ein
 * Tipp springt zum Original. TalkBack liest beides vor und bietet „Nachricht zeigen“ an.
 */
@Composable
private fun ZitatKasten(z: Zitatanzeige, aufBernstein: Boolean, modifier: Modifier = Modifier, antippen: () -> Unit) {
    val f = LocalFarben.current
    val wer = if (z.eigen) stringResource(R.string.zitat_du) else z.name.ifBlank { stringResource(R.string.ohne_namen) }
    val zeile = zitatzeile(z)
    val beschreibung = stringResource(R.string.zitat_beschreibung, wer, zeile)
    val leise = if (aufBernstein) f.aufBernsteinHell.copy(alpha = 0.75f) else f.leise
    Row(
        modifier
            .height(IntrinsicSize.Min)
            .clip(RoundedCornerShape(Rundung.klein))
            .background(if (aufBernstein) f.tinte.copy(alpha = 0.07f) else f.blau.copy(alpha = 0.10f))
            .clickable(onClickLabel = stringResource(R.string.zitat_zeigen), role = Role.Button, onClick = antippen)
            .semantics(mergeDescendants = true) { contentDescription = beschreibung },
    ) {
        Box(Modifier.width(4.dp).fillMaxHeight().background(f.blau))
        Column(Modifier.padding(start = 8.dp, end = 10.dp, top = 5.dp, bottom = 6.dp)) {
            Text(wer, color = f.blau, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                zitatsymbol(z.art)?.let { Zeichen(it, leise, 16.dp) }
                Text(zeile, color = leise, fontSize = 15.sp, lineHeight = 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/**
 * Seit dem Paket „Link-Vorschau“ (Variante A): Karte unter dem Text mit Bild, Titel, Zeile und Rechnername. Die ganze Karte
 * ist ein Knopf („Seite öffnen“), TalkBack liest Titel und Seite vor.
 */
@Composable
private fun Linkkarte(v: Linkvorschau, aufBernstein: Boolean, modifier: Modifier = Modifier, oeffnen: () -> Unit) {
    val f = LocalFarben.current
    // Das Bild kam von einem anderen Handy: erst die Maße lesen, nichts Großes dekodieren, nie abstürzen.
    val bild = remember(v) {
        runCatching {
            v.bild?.let { b ->
                val maße = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                android.graphics.BitmapFactory.decodeByteArray(b, 0, b.size, maße)
                if (maße.outWidth in 1..1024 && maße.outHeight in 1..1024) android.graphics.BitmapFactory.decodeByteArray(b, 0, b.size)?.asImageBitmap() else null
            }
        }.getOrNull()
    }
    val rechner = remember(v) { runCatching { java.net.URI(v.url).host.orEmpty().removePrefix("www.") }.getOrDefault("") }
    val leise = if (aufBernstein) f.aufBernsteinHell.copy(alpha = 0.75f) else f.leise
    val beschreibung = stringResource(R.string.linkvorschau_beschreibung, rechner, v.titel)
    Column(
        modifier
            .width(260.dp)
            .clip(RoundedCornerShape(Rundung.klein))
            .background(if (aufBernstein) f.tinte.copy(alpha = 0.07f) else f.blau.copy(alpha = 0.10f))
            .clickable(onClickLabel = stringResource(R.string.linkvorschau_oeffnen), role = Role.Button, onClick = oeffnen)
            .semantics(mergeDescendants = true) { contentDescription = beschreibung },
    ) {
        bild?.let {
            androidx.compose.foundation.Image(
                it, null,
                Modifier.fillMaxWidth().heightIn(max = 160.dp),
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
            )
        }
        Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
            if (v.titel.isNotBlank()) Text(v.titel, color = if (aufBernstein) f.aufBernsteinHell else f.tinte, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (v.beschreibung.isNotBlank()) Text(v.beschreibung, color = leise, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(rechner, color = leise, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * Über dem Schreibfeld, solange man antwortet (Paket „Antworten“, Variante A): „Antwort an Mia“ und eine Zeile des
 * Originals, ein Tipp darauf springt hin, ✕ bricht ab.
 */
@Composable
private fun AntwortLeiste(z: Zitatanzeige, zeigen: () -> Unit, abbrechen: () -> Unit) {
    val f = LocalFarben.current
    val titel = if (z.eigen) stringResource(R.string.antwort_an_dich) else stringResource(R.string.antwort_an, z.name.ifBlank { stringResource(R.string.ohne_namen) })
    val zeile = zitatzeile(z)
    val abbrechenText = stringResource(R.string.antwort_abbrechen)
    Row(
        Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 8.dp).height(IntrinsicSize.Min),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(4.dp).fillMaxHeight().clip(RoundedCornerShape(2.dp)).background(f.blau))
        Column(
            Modifier.weight(1f)
                .clickable(onClickLabel = stringResource(R.string.zitat_zeigen), role = Role.Button, onClick = zeigen)
                .semantics(mergeDescendants = true) { contentDescription = "$titel: $zeile" }
                .padding(start = 10.dp, top = 4.dp, bottom = 4.dp),
        ) {
            Text(titel, color = f.blau, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                zitatsymbol(z.art)?.let { Zeichen(it, f.leise, 16.dp) }
                Text(zeile, color = f.leise, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Box(
            Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = abbrechen)
                .semantics { contentDescription = abbrechenText },
            contentAlignment = Alignment.Center,
        ) {
            Zeichen(Symbolform.SCHLIESSEN, f.leise, 22.dp)
        }
    }
}

/** Ob sich der Text der Blase kopieren lässt: nur Textnachrichten, gelöschte oder leere nicht. */
private val Blase.kopierbar: Boolean get() = art == Blasenart.TEXT && !text.isNullOrBlank()

/**
 * Legt [text] in die Zwischenablage. Ab Android 13 bestätigt das System selbst unten am Rand, davor sagt es ein
 * kurzer Hinweis. Der Text geht nirgends sonst hin und steht in keinem Log (Regel 4).
 */
private fun textKopieren(kontext: Context, text: String) {
    val ablage = kontext.getSystemService(ClipboardManager::class.java) ?: return
    val clip = ClipData.newPlainText("Rohrpost", text)
    // Vertraulich: Android zeigt den Text nicht in der Vorschau, Tastaturen merken ihn sich nicht.
    clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
    ablage.setPrimaryClip(clip)
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        Toast.makeText(kontext, R.string.kopiert, Toast.LENGTH_SHORT).show()
    }
}
