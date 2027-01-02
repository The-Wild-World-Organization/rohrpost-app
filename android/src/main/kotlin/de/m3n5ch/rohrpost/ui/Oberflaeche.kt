package de.m3n5ch.rohrpost.ui

import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.lifecycle.LifecycleOwner
import androidx.core.net.toUri
import androidx.core.content.ContextCompat
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import de.m3n5ch.rohrpost.Einrichtfehler
import de.m3n5ch.rohrpost.Lage
import de.m3n5ch.rohrpost.Kontoloeschung
import de.m3n5ch.rohrpost.R
import de.m3n5ch.rohrpost.push.Zustellprotokoll
import de.m3n5ch.rohrpost.sicherung.Dateisicherung
import de.m3n5ch.rohrpost.sprache.Diktat
import de.m3n5ch.rohrpost.Rueckholstandzeile
import de.m3n5ch.rohrpost.Rueckholzeile
import de.m3n5ch.rohrpost.Zentrale
import de.m3n5ch.rohrpost.Zustellzeiten
import de.m3n5ch.rohrpost.datei.Dateien
import de.m3n5ch.rohrpost.datei.Geteiltes
import de.m3n5ch.rohrpost.datei.Speichern
import de.m3n5ch.rohrpost.datei.Stueck
import de.m3n5ch.rohrpost.foto.Foto
import de.m3n5ch.rohrpost.kern.Einladungscode
import de.m3n5ch.rohrpost.kern.Rueckholcode
import de.m3n5ch.rohrpost.kern.RueckholungWartet
import de.m3n5ch.rohrpost.kern.Kontaktcode
import android.content.ActivityNotFoundException
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import de.m3n5ch.rohrpost.kern.Netzfehler
import de.m3n5ch.rohrpost.kern.Netzfehlerart
import de.m3n5ch.rohrpost.kern.Quelltext
import de.m3n5ch.rohrpost.kern.Rohrpost
import de.m3n5ch.rohrpost.kern.Selbsttest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Wohin die Oberfläche gerade zeigt. Nichts davon wird gespeichert, Eingaben schon gar nicht. */
private sealed interface Ort {
    data object Start : Ort
    data object Liste : Ort
    /** [person]: Seit dem Paket „Kontaktübersicht“ führt „Zurück“ zur Personenseite, von der der Chat geöffnet wurde. */
    data class Chat(val konto: String, val person: String? = null) : Ort
    data class Kamera(val konto: String) : Ort
    data class Fotovorschau(val konto: String) : Ort
    data class Vollbild(val konto: String, val schluessel: String) : Ort
    data class Dateivorschau(val konto: String) : Ort
    data object Empfaenger : Ort
    data object Einladen : Ort
    data object NeuesHandyWahl : Ort
    /** Die gekoppelten PCs: abmelden oder einen weiteren koppeln (Variante A). */
    data object MeinePcs : Ort

    /** Der PC zeigt einen Code, dieses Handy koppelt ihn (jeder für sein eigenes Konto). */
    data object PcKoppeln : Ort
    data class NeuesHandy(val konto: String, val name: String) : Ort
    data object Ueber : Ort
    /** Stufe 1: die Einstellungsseite, Zahnrad auf der Liste. */
    data object Einstellungen : Ort
    data object Groesse : Ort
    data object Logs : Ort

    /** Selbstcheck „Zustellung prüfen“, [vorher]: wohin „Zurück“ führt. */
    data class Pruefen(val vorher: Ort) : Ort

    /** Seit M8c: Kontakte und Gruppen. */
    data object Kontakt : Ort
    data object KontaktScan : Ort
    /** [gescannt]: vom QR-Code des anderen Handys, dann gilt sein Schlüssel als geprüft (Paket „Schlüssel prüfen“). */
    data class KontaktBestaetigen(val code: Kontaktcode, val gescannt: Boolean = false) : Ort
    data object GruppeNeu : Ort
    data class GruppeInfo(val kennung: String) : Ort
    data class GruppeAendern(val kennung: String) : Ort

    /** Seit dem Paket „Kontaktübersicht“: die Seite eines Menschen aus dem Reiter „Personen“. */
    data class Person(val konto: String) : Ort
}

private sealed interface Einrichtort {
    data object Willkommen : Einrichtort
    data object Scan : Einrichtort
    data class Name(val code: Einladungscode, val gescannt: Boolean = true) : Einrichtort
    data object Erstkonto : Einrichtort
    data object Mitmachen : Einrichtort
    data class Ersatz(val code: Einladungscode) : Einrichtort
    data class Rueckholen(val code: Rueckholcode) : Einrichtort
    data class OhneCode(val code: Einladungscode?) : Einrichtort
}

@Composable
fun Oberflaeche(
    zentrale: Zentrale,
    imVordergrund: Boolean,
    hintergrund: Hintergrund = Hintergrund(),
    einstellen: (Pruefpunkt) -> Unit = {},
) {
    val f = LocalFarben.current
    Box(Modifier.fillMaxSize().background(f.grund).windowInsetsPadding(WindowInsets.safeDrawing)) {
        var fertigFuer by remember { mutableStateOf<String?>(null) }
        var notfall by remember { mutableStateOf(false) }
        // Notfallcode von damals für eine Sicherungsdatei, bleibt für einen zweiten Versuch stehen.
        var dateicode by remember { mutableStateOf(TextFieldValue("")) }
        val dateifrage = zentrale.dateisicherung.stand?.ausgang.takeIf { it == Dateiausgang.CODE || it == Dateiausgang.CODE_FALSCH }
        if (dateifrage == null && zentrale.dateisicherung.stand?.laeuft != true) SideEffect { dateicode = TextFieldValue("") }
        // Ein Tipp auf „Prüfen“ im Streifen: Der Hauptteil öffnet den Selbstcheck und setzt es zurück.
        var pruefen by remember { mutableStateOf(false) }
        when (val lage = zentrale.lage) {
            Lage.Laedt -> Laeuft(stringResource(R.string.einen_moment))
            is Lage.Kaputt -> KaputtAnsicht()
            Lage.Neu -> Einrichten(zentrale) { fertigFuer = it }
            is Lage.Wiederherstellen -> Wiederherstellen(zentrale, lage) { fertigFuer = it }
            is Lage.Mitmachen -> {
                // Der Link zum Zurückholen eines Kontos geht vor: Wer ihn antippt, braucht die Anfrage nicht mehr.
                val rueckholen = zentrale.rueckholAngebot != null
                LaunchedEffect(rueckholen) { if (rueckholen) zentrale.mitmachenAbbrechen() }
                MitmachenWartetAnsicht(lage.name, zentrale::mitmachenAbbrechen)
            }
            is Lage.Rueckholen -> RueckholenWartetAnsicht(lage.von, lage.zahl, zentrale::rueckholenAbbrechen)
            Lage.Bereit -> {
                val name = fertigFuer
                if (name != null) {
                    FertigAnsicht(name) { fertigFuer = null }
                } else if (notfall) {
                    BackHandler { notfall = false }
                    Notfallblatt(zentrale) { notfall = false }
                } else if (dateifrage != null) {
                    BackHandler { zentrale.dateisicherung.erledigt() }
                    DateicodeAnsicht(dateicode, { dateicode = it }, dateifrage == Dateiausgang.CODE_FALSCH, zentrale::codePasst, zentrale.dateisicherung::einspielenMit, zentrale.dateisicherung::erledigt)
                } else {
                    Column(Modifier.fillMaxSize()) {
                        zentrale.dateisicherung.stand?.takeIf { it.arbeit == Dateiarbeit.EINSPIELEN }?.let { Dateistreifen(it, zentrale.dateisicherung::erledigt) }
                        // Ohne Benachrichtigungen merkt niemand, dass etwas kam: unübersehbar, ein Tipp behebt es.
                        if (!hintergrund.benachrichtigungen) {
                            Hinweis(Hinweisart.ACHTUNG, stringResource(R.string.benachrichtigungen_aus), knopf = stringResource(R.string.einschalten), zeichen = Symbolform.GLOCKE, streifen = true) {
                                einstellen(Pruefpunkt.BENACHRICHTIGUNGEN)
                            }
                        } else if (Selbstcheck.streifen(Selbstcheck.befunde(hintergrund, zentrale.pushStand))) {
                            // Selbstcheck: Hält etwas Nachrichten auf, führt ein Tipp zur Liste mit den Knöpfen.
                            Hinweis(Hinweisart.ACHTUNG, stringResource(R.string.pruefen_streifen), knopf = stringResource(R.string.pruefen_kurz), zeichen = Symbolform.WARNUNG, streifen = true) { pruefen = true }
                        }
                        // Seit M7b: Ohne gespeicherten Notfallcode hilft die Sicherung niemandem.
                        if (!zentrale.stand.codeNotiert) {
                            Hinweis(Hinweisart.ACHTUNG, stringResource(R.string.code_nicht_gespeichert), knopf = stringResource(R.string.zeigen), zeichen = Symbolform.SCHLUESSEL, streifen = true) { notfall = true }
                        }
                        Box(Modifier.weight(1f)) { Hauptteil(zentrale, imVordergrund, hintergrund, einstellen, pruefen, { pruefen = false }) { notfall = true } }
                    }
                }
            }
        }
    }
}

@Composable
private fun KaputtAnsicht() {
    val f = LocalFarben.current
    Column(Modifier.fillMaxSize().background(f.grund)) {
        Kopfzeile(stringResource(R.string.app_name))
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Hinweis(Hinweisart.FEHLER, stringResource(R.string.ablage_kaputt_titel))
            Text(stringResource(R.string.ablage_kaputt_text), style = MaterialTheme.typography.bodyLarge, color = f.leise)
        }
    }
}

@Composable
private fun Einrichten(zentrale: Zentrale, fertig: (String) -> Unit) {
    val bereich = rememberCoroutineScope()
    var ort by remember { mutableStateOf<Einrichtort>(Einrichtort.Willkommen) }
    var laeuft by remember { mutableStateOf(false) }
    var fehler by remember { mutableStateOf<Einrichtfehler?>(null) }
    // Bleibt beim Wechsel von „Einrichten“ zu „Wiederherstellen“ ausgesucht.
    val datei = zentrale.ersatzdatei
    val dateiAussuchen = sicherungsdateiAussuchen(zentrale) { stueck ->
        fehler = if (stueck == null) Einrichtfehler.DATEI else null
        if (stueck != null) zentrale.ersatzdatei = stueck
    }
    var einfuegenHinweis by remember { mutableStateOf<Int?>(null) }
    val kontext = LocalContext.current
    if (ort != Einrichtort.Willkommen) BackHandler(enabled = !laeuft) { ort = Einrichtort.Willkommen; fehler = null }
    // Seit dem Paket „Einladung als Link“: Ein angetippter Link öffnet die Seite mit dem Namen wie „Einladung
    // einfügen“, nur ohne Zwischenablage. Ein Link kommt nie von Angesicht zu Angesicht, der Schlüssel gilt ungeprüft.
    val angebot = zentrale.einladungAngebot
    LaunchedEffect(angebot, laeuft) {
        // Läuft gerade etwas, wartet das Angebot, bis es fertig ist.
        val code = angebot ?: return@LaunchedEffect
        if (laeuft) return@LaunchedEffect
        zentrale.einladungAngebotErledigt()
        if (code.ersatz) {
            einfuegenHinweis = R.string.einladung_ersatz_nur_qr
            ort = Einrichtort.Willkommen
        } else {
            einfuegenHinweis = null
            ort = Einrichtort.Name(code, gescannt = false)
        }
    }
    val rueckholen = zentrale.rueckholAngebot
    LaunchedEffect(rueckholen, laeuft) {
        val code = rueckholen ?: return@LaunchedEffect
        if (laeuft) return@LaunchedEffect
        zentrale.rueckholAngebotErledigt()
        einfuegenHinweis = null
        fehler = null
        ort = Einrichtort.Rueckholen(code)
    }
    when (val o = ort) {
        Einrichtort.Willkommen -> WillkommenAnsicht(
            einlesen = { einfuegenHinweis = null; ort = Einrichtort.Scan },
            einfuegen = {
                // Gelesen wird die Zwischenablage nur jetzt, auf diesen Tipp hin, und nur ihr erster Text (seit M10c).
                val clip = kontext.getSystemService(ClipboardManager::class.java)?.primaryClip
                val text = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()
                val code = text?.let(zentrale::einladungFinden)
                val zurueckholen = text?.let(zentrale::rueckholungFinden)
                when {
                    zurueckholen != null -> {
                        einfuegenHinweis = null
                        ort = Einrichtort.Rueckholen(zurueckholen)
                    }
                    code == null -> einfuegenHinweis = R.string.einladung_keine_in_ablage
                    // Ein neues Handy mit den alten Chats nur von Angesicht zu Angesicht.
                    code.ersatz -> einfuegenHinweis = R.string.einladung_ersatz_nur_qr
                    else -> {
                        // Mit dem Link lässt sich das Konto anlegen, er bleibt nicht in der Zwischenablage liegen.
                        try {
                            kontext.getSystemService(ClipboardManager::class.java)?.clearPrimaryClip()
                        } catch (_: Exception) {
                            // Leeren ist nur Vorsicht, das Einrichten geht trotzdem weiter.
                        }
                        einfuegenHinweis = null
                        ort = Einrichtort.Name(code, gescannt = false)
                    }
                }
            },
            hinweis = einfuegenHinweis ?: zentrale.mitmachHinweis,
            mitmachen = if (zentrale.testlabor) null else ({ einfuegenHinweis = null; ort = Einrichtort.Mitmachen }),
            erstesHandy = { einfuegenHinweis = null; ort = Einrichtort.Erstkonto },
        )
        Einrichtort.Mitmachen -> MitmachenAnsicht(
            laeuft = laeuft,
            fehler = fehler,
            senden = { name, email, wort ->
                laeuft = true
                fehler = null
                bereich.launch {
                    fehler = zentrale.mitmachen(name, email, wort)
                    laeuft = false
                }
            },
            zurueck = { ort = Einrichtort.Willkommen; fehler = null },
        )
        Einrichtort.Scan -> ScanAnsicht(
            gelesen = { text ->
                val code = zentrale.codeLesen(text)
                val zurueckholen = if (code == null) zentrale.rueckholungFinden(text) else null
                if (code != null) ort = if (code.ersatz) Einrichtort.Ersatz(code) else Einrichtort.Name(code)
                if (zurueckholen != null) ort = Einrichtort.Rueckholen(zurueckholen)
                code != null || zurueckholen != null
            },
            zurueck = { ort = Einrichtort.Willkommen },
        )
        is Einrichtort.Name -> NameAnsicht(
            von = o.code.name,
            laeuft = laeuft,
            fehler = fehler,
            weiter = { name ->
                laeuft = true
                fehler = null
                bereich.launch {
                    val ergebnis = zentrale.annehmen(o.code, name, o.gescannt)
                    laeuft = false
                    fehler = ergebnis
                    if (ergebnis == null) fertig(o.code.name)
                }
            },
            zurueck = { ort = Einrichtort.Willkommen; fehler = null },
        )
        Einrichtort.Erstkonto -> ErstkontoAnsicht(
            laeuft = laeuft,
            fehler = fehler,
            einrichten = { server, code, name ->
                laeuft = true
                fehler = null
                bereich.launch {
                    fehler = zentrale.einrichten(server, code, name)
                    laeuft = false
                }
            },
            zurueck = { ort = Einrichtort.Willkommen; fehler = null },
        )
        is Einrichtort.Rueckholen -> RueckholenAnsicht(
            von = o.code.name,
            laeuft = laeuft,
            weiter = {
                laeuft = true
                bereich.launch {
                    if (!zentrale.rueckholen(o.code)) {
                        einfuegenHinweis = R.string.fehler_anders
                        ort = Einrichtort.Willkommen
                    }
                    laeuft = false
                }
            },
            zurueck = { ort = Einrichtort.Willkommen },
        )
        is Einrichtort.Ersatz -> WiederherstellenAnsicht(
            von = o.code.name,
            laeuft = laeuft,
            fehler = fehler,
            passt = zentrale::codePasst,
            datei = datei?.name,
            dateiAussuchen = dateiAussuchen,
            ohneDatei = { zentrale.ersatzdatei = null; fehler = null },
            holen = { eingabe ->
                laeuft = true
                fehler = null
                bereich.launch {
                    val ergebnis = zentrale.wiederherstellen(o.code, eingabe, datei?.uri)
                    laeuft = false
                    fehler = ergebnis
                    if (ergebnis == null) fertig(o.code.name)
                }
            },
            ohneCode = { ort = Einrichtort.OhneCode(o.code); fehler = null },
            zurueck = { ort = Einrichtort.Willkommen; fehler = null },
        )
        is Einrichtort.OhneCode -> OhneCodeAnsicht(
            laeuft = laeuft,
            fehler = fehler,
            weiter = { name ->
                laeuft = true
                fehler = null
                bereich.launch {
                    val ergebnis = zentrale.ohneSicherungWeiter(o.code, name)
                    laeuft = false
                    fehler = ergebnis
                    if (ergebnis == null) fertig(o.code?.name.orEmpty())
                }
            },
            zurueck = { ort = o.code?.let { Einrichtort.Ersatz(it) } ?: Einrichtort.Willkommen; fehler = null },
        )
    }
}

/** Der Dateidialog für „Ich habe die Chats als Datei“. [ergebnis] bekommt `null`, wenn es keine Sicherungsdatei ist. */
@Composable
private fun sicherungsdateiAussuchen(zentrale: Zentrale, ergebnis: (Stueck?) -> Unit): () -> Unit {
    val bereich = rememberCoroutineScope()
    val kontext = LocalContext.current
    val dialog = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            bereich.launch { ergebnis(withContext(Dispatchers.IO) { Dateien.lesen(kontext, uri)?.takeIf { zentrale.dateisicherung.passt(uri) } }) }
        }
    }
    return { dialog.launch(arrayOf("*/*")) }
}

/**
 * Die Ersatzeinladung ist eingelöst, die Chats sind noch nicht zurück (seit M7b, auch nach einem Neustart der App).
 * Ein Zurück zum Anfang gibt es nicht mehr: Das Handy ist schon angemeldet, das alte abgemeldet.
 */
@Composable
private fun Wiederherstellen(zentrale: Zentrale, lage: Lage.Wiederherstellen, fertig: (String) -> Unit) {
    val bereich = rememberCoroutineScope()
    var laeuft by remember { mutableStateOf(false) }
    var ohneCode by remember { mutableStateOf(false) }
    var fehler by remember(lage) { mutableStateOf(lage.fehler) }
    // Bleibt beim Wechsel von „Einrichten“ zu „Wiederherstellen“ ausgesucht.
    val datei = zentrale.ersatzdatei
    val dateiAussuchen = sicherungsdateiAussuchen(zentrale) { stueck ->
        fehler = if (stueck == null) Einrichtfehler.DATEI else null
        if (stueck != null) zentrale.ersatzdatei = stueck
    }
    fun holen(eingabe: String, nurDatei: Boolean) {
        laeuft = true
        fehler = null
        bereich.launch {
            val ergebnis = zentrale.fortsetzen(eingabe, datei?.uri, nurDatei)
            laeuft = false
            fehler = ergebnis
            if (ergebnis == null && !lage.eigentuemer) fertig(lage.von)
        }
    }
    if (ohneCode) {
        BackHandler(enabled = !laeuft) { ohneCode = false; fehler = null }
        OhneCodeAnsicht(
            laeuft = laeuft,
            fehler = fehler,
            weiter = { name ->
                laeuft = true
                fehler = null
                bereich.launch {
                    val ergebnis = zentrale.ohneSicherungWeiter(null, name)
                    laeuft = false
                    fehler = ergebnis
                    // Das eigene Handy des Eigentümers (seit M7d) braucht kein „Du kannst … jetzt schreiben“.
                    if (ergebnis == null && !lage.eigentuemer) fertig(lage.von)
                }
            },
            zurueck = { ohneCode = false; fehler = null },
        )
    } else {
        WiederherstellenAnsicht(
            von = lage.von,
            laeuft = laeuft,
            fehler = fehler,
            passt = zentrale::codePasst,
            datei = datei?.name,
            dateiAussuchen = dateiAussuchen,
            ohneDatei = { zentrale.ersatzdatei = null; fehler = null },
            holen = { eingabe -> holen(eingabe, false) },
            nurDatei = { eingabe -> holen(eingabe, true) },
            vorbelegt = zentrale.ersatzcode,
            ohneCode = { ohneCode = true; fehler = null },
            zurueck = null,
        )
    }
}

/** Notfallblatt mit dem Code dieses Handys (seit M7b). Der Code liegt nur, solange die Seite offen ist, im Speicher. */
@Composable
private fun Notfallblatt(zentrale: Zentrale, fertig: () -> Unit) {
    var code by remember { mutableStateOf<String?>(null) }
    var geladen by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        code = zentrale.sicherungscode()
        geladen = true
    }
    if (!geladen) {
        Laeuft(stringResource(R.string.einen_moment))
        return
    }
    val schonGespeichert = zentrale.stand.codeNotiert
    NotfallblattAnsicht(
        code = code,
        name = zentrale.stand.eigenerName,
        kopieren = { code?.let(zentrale::codeKopieren) },
        gespeichert = if (schonGespeichert) null else ({ zentrale.codeNotiert(); fertig() }),
        zurueck = fertig,
    )
}

@Composable
private fun Hauptteil(
    zentrale: Zentrale,
    imVordergrund: Boolean,
    hintergrund: Hintergrund,
    einstellen: (Pruefpunkt) -> Unit,
    pruefenAngefragt: Boolean,
    pruefenErledigt: () -> Unit,
    notfallZeigen: () -> Unit,
) {
    val stand = zentrale.stand
    val bereich = rememberCoroutineScope()
    // „Meine PCs“ bleibt beim Drehen offen, sonst verschwände dort die Rückfrage oder das Ergebnis des Abmeldens.
    var pcsOffen by rememberSaveable { mutableStateOf(false) }
    var ort by remember { mutableStateOf<Ort>(if (pcsOffen) Ort.MeinePcs else Ort.Start) }
    LaunchedEffect(ort) { pcsOffen = ort == Ort.MeinePcs }
    var ueberSeite by remember { mutableStateOf(Ueberseite.INFO) }
    var vonEinstellungen by remember { mutableStateOf(false) }
    var logsZurueck by remember { mutableStateOf<Ort>(Ort.Ueber) }
    // Hat jemand mit nur einem Gespräch die Liste geöffnet, führt der Weg zurück (etwa aus „Über Rohrpost“) dorthin.
    // Nur ein Wahrheitswert, er übersteht auch das Drehen des Handys.
    var listeGewaehlt by rememberSaveable { mutableStateOf(false) }
    // Seit dem Paket „Suche in Chats“: die Nachricht, zu der der Chat nach einem Tipp auf einen Treffer springt.
    var sprungZiel by remember { mutableStateOf<Pair<String, String>?>(null) }
    // Seit dem Paket „Kontaktübersicht“: welcher Reiter der Startseite offen ist, auch nach Drehen und Zurück.
    var reiter by rememberSaveable { mutableStateOf(Reiterwahl.CHATS) }
    // Einladen
    var einladenFuer by remember { mutableStateOf("") }
    var einladeCode by remember { mutableStateOf<String?>(null) }
    var einladenLinkFehler by remember { mutableStateOf(false) }
    var einladenLaeuft by remember { mutableStateOf(false) }
    var einladenFehler by remember { mutableStateOf<Einrichtfehler?>(null) }
    var einladenVerboten by remember { mutableStateOf(false) }
    var bekannt by remember { mutableStateOf(emptySet<String>()) }
    // Foto vor dem Senden, nur im Arbeitsspeicher (seit M6b)
    val kontext = LocalContext.current
    // Fotos vor dem Senden (seit M6b, mehrere auf einmal seit dem Paket „Mehrere Fotos“): verkleinert, ohne
    // Metadaten, nur im Arbeitsspeicher. Lässt sich ein Bild nicht lesen, bleibt es weg und die Vorschau sagt es.
    var fotoJpegs by remember { mutableStateOf<List<ByteArray>>(emptyList()) }
    var fotoBilder by remember { mutableStateOf<List<ImageBitmap>>(emptyList()) }
    var fotoFertig by remember { mutableStateOf(false) }
    var fotoFehlen by remember { mutableIntStateOf(0) }
    var fotoUebrig by remember { mutableIntStateOf(0) }
    // Jede Auswahl hat eine Nummer: Ein langsames Aufbereiten einer früheren Auswahl überschreibt nie eine neuere.
    var fotoLauf by remember { mutableIntStateOf(0) }
    var fotoWahl by remember { mutableStateOf(false) }
    // Die Bildunterschrift zum Gespräch: bleibt beim Tausch des Fotos („Anderes“) stehen.
    var fotoText by remember { mutableStateOf<Pair<String, String>?>(null) }
    var fotoFuer by remember { mutableStateOf<String?>(null) }
    val fotosAufbereiten: (String, List<suspend () -> ByteArray>, Int) -> Unit = { konto, aufbereiter, uebrig ->
        val lauf = ++fotoLauf
        fotoJpegs = emptyList()
        fotoBilder = emptyList()
        fotoFertig = false
        fotoFehlen = 0
        fotoUebrig = uebrig
        ort = Ort.Fotovorschau(konto)
        bereich.launch {
            // Ein Foto zeigt die Vorschau groß, mehrere als kleine Kacheln (spart Arbeitsspeicher).
            val kante = if (aufbereiter.size == 1) Foto.KANTE else Foto.KACHEL
            val ergebnisse = withContext(Dispatchers.Default) {
                aufbereiter.map { aufbereiten ->
                    try {
                        val jpeg = aufbereiten()
                        jpeg to Foto.zeigen(jpeg, kante).asImageBitmap()
                    } catch (_: Exception) {
                        null
                    }
                }
            }
            if (lauf != fotoLauf) return@launch
            val gut = ergebnisse.filterNotNull()
            fotoJpegs = gut.map { it.first }
            fotoBilder = gut.map { it.second }
            fotoFehlen = ergebnisse.size - gut.size
            fotoFertig = true
        }
    }
    val fotoAufbereiten: (String, suspend () -> ByteArray) -> Unit = { konto, aufbereiten -> fotosAufbereiten(konto, listOf(aufbereiten), 0) }
    // Bildauswahl von Android: ohne Berechtigung, Rohrpost sieht nur die ausgesuchten Bilder (höchstens MAX_FOTOS).
    val auswahl = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(Foto.MAX_FOTOS)) { uris ->
        val konto = fotoFuer
        if (uris.isNotEmpty() && konto != null) {
            // Ohne Bildauswahl von Android (Ersatz über den Dateidialog) gilt die Grenze nicht, darüber sagt die Vorschau es.
            fotosAufbereiten(konto, uris.take(Foto.MAX_FOTOS).map { uri -> suspend { Foto.ausAuswahl(kontext, uri) } }, (uris.size - Foto.MAX_FOTOS).coerceAtLeast(0))
        }
    }
    val fotoAussuchen: (String) -> Unit = { konto ->
        fotoFuer = konto
        auswahl.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    // Sprachnachrichten (seit M6c): Aufnahme und Wiedergabe nur im Arbeitsspeicher.
    // Seit dem Paket „Sprachnachrichten überarbeiten“ in der Zentrale, damit Vorschauen eine neue Oberfläche überstehen.
    val sprechstelle = zentrale.sprechstelle
    DisposableEffect(sprechstelle) { onDispose { sprechstelle.ruhe() } }
    LaunchedEffect(imVordergrund) { if (!imVordergrund) sprechstelle.ruhe(vordergrundWeg = true) }
    // Seit 0.16: Während einer Aufnahme geht der Bildschirm nicht von selbst aus, sonst endete sie mit der
    // automatischen Sperre. Wer selbst sperrt, bekommt wie bisher die Vorschau.
    val ansicht = LocalView.current
    // Dasselbe beim Abspielen: Die automatische Sperre schickt die App in den Hintergrund, und dann hält
    // `ruhe(vordergrundWeg = true)` die Wiedergabe an. Sonst bräche jede lange Nachricht nach der Bildschirmzeit ab.
    // Am Ohr schaltet der Näherungssensor den Bildschirm weiterhin aus.
    val nimmtAuf = sprechstelle.aufnahme != null || sprechstelle.wiedergabe.spielt
    DisposableEffect(ansicht, nimmtAuf) {
        if (nimmtAuf) ansicht.keepScreenOn = true
        onDispose { if (nimmtAuf) ansicht.keepScreenOn = false }
    }
    val mikrofon = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { sprechstelle.erlaubnis(it) }
    // Videonotizen (Paket „Videonotizen“): Kamera und Mikrofon zusammen, die Kamera hängt am Fenster.
    val videoErlauben = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { sprechstelle.videoErlaubnis() }
    val fensterBesitzer = kontext as LifecycleOwner
    // Diktieren (Paket „Diktieren“): Erkennung nur auf dem Handy, hört auf, wenn die App nicht mehr zu sehen ist.
    val diktat = remember { Diktat(kontext) }
    DisposableEffect(diktat) { onDispose { diktat.zerstoeren() } }
    LaunchedEffect(imVordergrund) { if (!imVordergrund) diktat.ruhe() }
    val diktatMikrofon = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { diktat.erlaubnis(it) }

    // Anrufe (seit M9b): erst das Mikrofon erlauben, dann klingelt es beim anderen. Ein Videoanruf (seit M9c) fragt
    // dazu nach der Kamera, ohne sie wird es ein Anruf nur mit Ton.
    var anrufFuer by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    val anrufErlauben = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        val wunsch = anrufFuer
        anrufFuer = null
        val mikrofonDa = ContextCompat.checkSelfPermission(kontext, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (mikrofonDa && wunsch != null) zentrale.anrufen(wunsch.first, wunsch.second)
    }
    val anrufen: (String, Boolean) -> Unit = { konto, video ->
        val fehlt = buildList {
            if (ContextCompat.checkSelfPermission(kontext, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) add(Manifest.permission.RECORD_AUDIO)
            if (video && ContextCompat.checkSelfPermission(kontext, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) add(Manifest.permission.CAMERA)
        }
        if (fehlt.isEmpty()) {
            zentrale.anrufen(konto, video)
        } else {
            anrufFuer = konto to video
            anrufErlauben.launch(fehlt.toTypedArray())
        }
    }

    // Dateien (seit M6d): was gleich hinausgeht, nur Adressen im Arbeitsspeicher, gelesen erst beim Senden.
    var stuecke by remember { mutableStateOf<List<Stueck>>(emptyList()) }
    var teilText by remember { mutableStateOf<String?>(null) }
    var fotosErlaubt by remember { mutableStateOf(false) }
    var dateiLaeuft by remember { mutableStateOf(false) }
    var dateiFehler by remember { mutableStateOf<Dateihinweis?>(null) }
    var dateihinweis by remember { mutableStateOf<Dateihinweis?>(null) }
    var dateiFuer by remember { mutableStateOf<String?>(null) }
    var speichernFuer by remember { mutableStateOf<String?>(null) }
    val teilenFehlt = stringResource(R.string.teilen_fehlt)
    val teilen: (String) -> Unit = { schluessel ->
        bereich.launch {
            val geteilt = try {
                zentrale.teilen(schluessel)?.let { kontext.startActivity(it); true } ?: false
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
            if (!geteilt) Toast.makeText(kontext, teilenFehlt, Toast.LENGTH_SHORT).show()
        }
    }
    LaunchedEffect(dateihinweis) { if (dateihinweis != null) { delay(HINWEIS_MS); dateihinweis = null } }
    val vorschauZeigen: (String, List<Stueck>, String?, Boolean) -> Unit = { konto, liste, text, fotos ->
        stuecke = liste
        teilText = text
        fotosErlaubt = fotos
        dateiFehler = null
        dateiLaeuft = false
        ort = Ort.Dateivorschau(konto)
    }
    // Dateidialog von Android: ohne Berechtigung, Rohrpost sieht nur die eine ausgesuchte Datei. Sie geht
    // unverändert hinaus, auch ein Bild (wer ein Foto verkleinert schicken will, nimmt „Fotos aussuchen“).
    val dateiDialog = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val konto = dateiFuer
        if (uri != null && konto != null) {
            bereich.launch {
                val stueck = withContext(Dispatchers.IO) { Dateien.lesen(kontext, uri) }
                if (stueck == null) dateihinweis = Dateihinweis.NICHT_LESBAR else vorschauZeigen(konto, listOf(stueck), null, false)
            }
        }
    }
    val speichernDialog = rememberLauncherForActivityResult(Speichern()) { uri ->
        val schluessel = speichernFuer
        speichernFuer = null
        if (uri != null && schluessel != null) {
            bereich.launch {
                dateihinweis = if (zentrale.dateiSpeichern(schluessel, uri)) Dateihinweis.GESPEICHERT else Dateihinweis.NICHT_GESPEICHERT
            }
        }
    }
    // Chats als Datei: Wohin und woher, wählt der Mensch im Fenster von Android.
    val sicherungsziel = rememberLauncherForActivityResult(Speichern()) { uri -> if (uri != null) zentrale.dateisicherung.speichern(uri) }
    val sicherungsquelle = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) zentrale.dateisicherung.einspielen(uri)
    }
    // „Teilen“ aus einer anderen App: nur Fotos (ohne Text) wie „Fotos aussuchen“, sonst die Vorschau für Dateien.
    var geteiltes by remember { mutableStateOf<Geteiltes?>(null) }
    val teilenAn: (String, Geteiltes) -> Unit = { konto, g ->
        geteiltes = null
        val nurFotos = g.text == null && g.dateien.isNotEmpty() && g.dateien.size <= Foto.MAX_FOTOS && g.dateien.all { it.alsFoto }
        if (nurFotos) {
            fotosAufbereiten(konto, g.dateien.map { st -> suspend { Foto.ausAuswahl(kontext, st.uri) } }, 0)
        } else {
            vorschauZeigen(konto, g.dateien, g.text, true)
        }
    }

    val gespraeche = stand.gespraeche
    val chats = listOfNotNull(stand.notizen) + gespraeche
    // Als Ziel für Geteiltes erst, wenn die Notizen benutzt werden: Sonst fragte die App bei nur einem Kontakt nach.
    val teilziele = listOfNotNull(stand.notizen?.takeIf { it.letzteArt != null }) + gespraeche
    // Notizen: Text, der beim nächsten Öffnen dieses Chats ins Schreibfeld kommt.
    var einsatz by remember { mutableStateOf<Pair<String, String>?>(null) }
    val neuGeteilt = zentrale.geteilt
    LaunchedEffect(neuGeteilt) {
        val g = neuGeteilt ?: return@LaunchedEffect
        zentrale.geteiltErledigt()
        // Zu große Dateien sind schon bei der Annahme abgewiesen (nicht erst beim Senden).
        if (g.zuGross > 0) Toast.makeText(kontext, R.string.datei_zu_gross, Toast.LENGTH_LONG).show()
        if (g.dateien.isEmpty() && g.text.isNullOrBlank()) return@LaunchedEffect
        when (teilziele.size) {
            0 -> Unit
            1 -> teilenAn(teilziele.first().konto, g)
            else -> {
                geteiltes = g
                ort = Ort.Empfaenger
            }
        }
    }
    // Kontakte und Gruppen (seit M8c)
    var eigenerKontaktcode by remember { mutableStateOf<String?>(null) }
    var kontakthinweis by remember { mutableStateOf<Kontakthinweis?>(null) }
    var kontaktLaeuft by remember { mutableStateOf(false) }
    var gruppeLaeuft by remember { mutableStateOf(false) }
    var gruppeFehler by remember { mutableStateOf(false) }
    val kontaktOeffnen = {
        kontakthinweis = null
        ort = Ort.Kontakt
    }
    val gruppeNeu = {
        gruppeFehler = false
        gruppeLaeuft = false
        ort = Ort.GruppeNeu
    }
    // Eine angetippte Einladung gilt nur auf einem Handy ohne Konto (seit dem Paket „Einladung als Link“).
    val einladungAngebot = zentrale.einladungAngebot
    LaunchedEffect(einladungAngebot) { if (einladungAngebot != null) zentrale.einladungAngebotErledigt() }
    // Ein Link zum Zurückholen gehört auf das neue Handy. Hier getippt, bleibt er unverbraucht.
    val rueckholAngebot = zentrale.rueckholAngebot
    LaunchedEffect(rueckholAngebot) {
        if (rueckholAngebot == null) return@LaunchedEffect
        zentrale.rueckholAngebotErledigt()
        Toast.makeText(kontext, R.string.rueckholen_falsches_handy, Toast.LENGTH_LONG).show()
    }
    // Wartet ein neues Handy auf die Freigabe, geht das Fenster mit der Zahl von selbst auf, einmal je Anfrage. „Später“
    // lässt die Karte in der Liste. Das gezeigte bleibt stehen, bis es zugeht, auch wenn die Liste neu lädt.
    var rueckholGesehen by remember { mutableStateOf(emptySet<Long>()) }
    var rueckholFenster by remember { mutableStateOf<Rueckholzeile?>(null) }
    LaunchedEffect(zentrale.rueckholungen, rueckholFenster) {
        if (rueckholFenster != null) return@LaunchedEffect
        val neu = zentrale.rueckholungen.firstOrNull { it.nummer !in rueckholGesehen } ?: return@LaunchedEffect
        rueckholGesehen = rueckholGesehen + neu.nummer
        rueckholFenster = neu
    }
    rueckholFenster?.let { a ->
        Rueckholfenster(a, zentrale::rueckholungFreigeben, zentrale::rueckholungAblehnen) {
            rueckholFenster = null
            zentrale.anfragenLaden()
        }
    }
    val angebot = zentrale.kontaktAngebot
    LaunchedEffect(angebot) {
        val code = angebot ?: return@LaunchedEffect
        zentrale.kontaktAngebotErledigt()
        kontakthinweis = zentrale.kontaktPruefen(code)?.let(::kontakthinweis)
        kontaktLaeuft = false
        ort = Ort.KontaktBestaetigen(code)
    }
    val menschen = gespraeche.filter { !it.gruppe }

    val aktuell: Ort = when (val o = ort) {
        Ort.Start -> when {
            stand.offen != null && chats.any { it.konto == stand.offen } -> Ort.Chat(stand.offen)
            gespraeche.isEmpty() -> Ort.Start
            gespraeche.size == 1 && !listeGewaehlt -> Ort.Chat(gespraeche.first().konto)
            else -> Ort.Liste
        }
        else -> o
    }
    // Selbstcheck als eigener Ort: Ein offener Chat gilt dabei als zu (nichts wird fälschlich „gelesen“).
    val pruefenZeigen = { if (ort !is Ort.Pruefen) ort = Ort.Pruefen(aktuell) }
    LaunchedEffect(pruefenAngefragt) {
        if (pruefenAngefragt) {
            pruefenZeigen()
            pruefenErledigt()
        }
    }
    // Eine angetippte Benachrichtigung öffnet ihr Gespräch, sobald es in der Liste steht.
    val ziel = zentrale.ziel
    LaunchedEffect(ziel, gespraeche) {
        if (ziel != null && gespraeche.any { it.konto == ziel }) {
            ort = Ort.Chat(ziel)
            zentrale.zielErledigt()
        }
    }
    // Auch Kamera, Vorschau und Vollbild gehören zum Gespräch: Es bleibt offen und gelesen.
    val offenesKonto = when (aktuell) {
        is Ort.Chat -> aktuell.konto
        is Ort.Kamera -> aktuell.konto
        is Ort.Fotovorschau -> aktuell.konto
        is Ort.Vollbild -> aktuell.konto
        is Ort.Dateivorschau -> aktuell.konto
        is Ort.GruppeInfo -> aktuell.kennung
        is Ort.GruppeAendern -> aktuell.kennung
        else -> null
    }
    // Ein anderes Gespräch beendet das Diktat, damit nichts im falschen Chat landet.
    LaunchedEffect(offenesKonto) { diktat.ruhe() }
    LaunchedEffect(offenesKonto, imVordergrund) { zentrale.offen(offenesKonto, imVordergrund) }
    // Seit dem Paket „Trennlinien im Chat“: Zu welcher Linie „Neue Nachrichten“ der Chat schon gesprungen ist (auch
    // über Drehen hinweg) und wo die Liste steht, über Vollbild und Kamera hinweg, damit er dort weitergeht.
    val gesprungen = rememberSaveable { mutableStateOf<String?>(null) }
    val chatlage = remember(offenesKonto) { Chatlage() }
    val chatOffen = (aktuell as? Ort.Chat)?.konto
    // Jeder Wechsel weg vom Gespräch: Nichts spielt weiter, eine laufende Aufnahme wird dort zur Vorschau.
    LaunchedEffect(chatOffen) { sprechstelle.ruhe() }

    // Kommt die eingeladene Person an, geht es gleich in den Chat mit ihr.
    LaunchedEffect(gespraeche, einladeCode) {
        if (einladeCode != null) {
            val neu = gespraeche.firstOrNull { it.konto !in bekannt }
            if (neu != null) {
                einladeCode = null
                ort = Ort.Chat(neu.konto)
            }
        }
    }

    val einladen = {
        einladenFuer = ""
        einladeCode = null
        einladenFehler = null
        einladenVerboten = false
        ort = Ort.Einladen
    }
    // Neues Handy für jemanden, der schon da ist (seit M7b)
    var ersatzCode by remember { mutableStateOf<String?>(null) }
    var ersatzLaeuft by remember { mutableStateOf(false) }
    var ersatzFehler by remember { mutableStateOf<Einrichtfehler?>(null) }
    // Anleitung und Neuigkeiten auf dem eigenen Server, im Browser (Hilfeseite.kt). Ohne Browser passiert nichts.
    val hilfeOeffnen: () -> Unit = { imBrowser(kontext, Hilfeseite.adresse(stand.server)) }
    val datenschutzOeffnen: () -> Unit = { imBrowser(kontext, Hilfeseite.datenschutz(stand.server)) }
    val menue = buildList {
        add(stringResource(R.string.kontakt_titel) to kontaktOeffnen)
        if (menschen.isNotEmpty()) add(stringResource(R.string.gruppe_neu_titel) to gruppeNeu)
        if (stand.darfEinladen) add(stringResource(R.string.einladen) to einladen)
        if (stand.darfEinladen && menschen.isNotEmpty()) add(stringResource(R.string.neues_handy) to { ort = Ort.NeuesHandyWahl })
        add(stringResource(R.string.pcs_titel) to { ort = Ort.MeinePcs })
        add(stringResource(R.string.groesse_titel) to { ort = Ort.Groesse })
        add(stringResource(R.string.pruefen_titel) to pruefenZeigen)
        add(stringResource(R.string.hilfe) to hilfeOeffnen)
        add(stringResource(R.string.ueber) to { ueberSeite = Ueberseite.INFO; ort = Ort.Ueber })
    }
    val einstellungenOeffnen: () -> Unit = { vonEinstellungen = false; ort = Ort.Einstellungen }
    // Seiten, die von den Einstellungen aus geöffnet wurden, führen mit „Zurück“ wieder dorthin, sonst zur Startseite.
    val zurueckVon: () -> Ort = { if (vonEinstellungen) Ort.Einstellungen else Ort.Start }
    val vonEinstellungenZu = { o: Ort -> vonEinstellungen = true; ort = o }
    // Gestartet wird mit nur einem Gespräch im Chat, Pfeil und Zurück-Taste führen aber immer zur Liste.
    val zurListe: () -> Unit = { listeGewaehlt = true; ort = Ort.Liste }

    Uebergang(aktuell, stand.weicheUebergaenge, { it == Ort.Einstellungen || it == Ort.Ueber || it == Ort.Groesse || it == Ort.Logs }) { gezeigt ->
    when (gezeigt) {
        Ort.Start -> LeerAnsicht(stand.darfEinladen, stand.verbindung, stand.handynetz, einstellungenOeffnen, einladen, kontaktOeffnen)
        Ort.Liste -> ListeAnsicht(
            gespraeche,
            stand.verbindung,
            stand.handynetz,
            einstellungenOeffnen,
            stummSchalten = zentrale::stummSchalten,
            kontaktHinzufuegen = kontaktOeffnen,
            gruppeAnlegen = if (menschen.isNotEmpty()) gruppeNeu else null,
            einladen = if (stand.darfEinladen) einladen else null,
            personen = stand.personen,
            reiter = reiter,
            reiterWaehlen = {
                reiter = it
                if (it == Reiterwahl.ANFRAGEN) zentrale.anfragenLaden()
                if (it == Reiterwahl.NEUIGKEITEN) zentrale.neuigkeitenLaden()
            },
            notizen = stand.notizen,
            personOeffnen = { ort = Ort.Person(it) },
            anfragen = zentrale.anfragen,
            freigeben = { nummer -> bereich.launch { zentrale.freigeben(nummer) } },
            ablehnen = { nummer -> bereich.launch { zentrale.ablehnen(nummer) } },
            rueckholungen = zentrale.rueckholungen,
            rueckholungZeigen = { nummer -> rueckholFenster = zentrale.rueckholungen.firstOrNull { it.nummer == nummer } },
            anfragenReiter = stand.darfEinladen,
            anfrageverlauf = zentrale.anfrageverlauf,
            mitmachWort = zentrale.mitmachWort,
            mitmachWortSetzen = if (stand.darfEinladen) zentrale::mitmachWortSetzen else null,
            neuigkeitenReiter = stand.neuigkeitenAn,
            neuigkeiten = zentrale.neuigkeiten?.eintraege ?: emptyList(),
            neuigkeitenProjekte = zentrale.neuigkeiten?.projekte ?: emptyList(),
            neuigkeitenAus = stand.neuigkeitenAus,
            neuigkeitenGelesen = stand.neuigkeitenGelesen,
            neuigkeitenLaedt = zentrale.neuigkeitenLaedt,
            neuigkeitenFehler = zentrale.neuigkeitenFehler,
            neuigkeitenNochmal = zentrale::neuigkeitenLaden,
            neuigkeitenGesehen = zentrale::neuigkeitenGelesen,
            suchen = zentrale::suchen,
            trefferOeffnen = { konto, schluessel -> sprungZiel = konto to schluessel; ort = Ort.Chat(konto) },
        ) { ort = Ort.Chat(it) }
        is Ort.Person -> {
            val person = stand.personen.firstOrNull { it.konto == gezeigt.konto }
            if (person == null) {
                // Gibt es den Menschen nicht mehr (etwa nach dem Löschen), geht es zurück zur Liste.
                LaunchedEffect(Unit) { zurListe() }
            } else {
                val kannAnrufen = zentrale.telefon != null && !person.schluesselGeaendert
                PersonAnsicht(
                    person = person,
                    zurueck = zurListe,
                    schreiben = { ort = Ort.Chat(person.konto, person = person.konto) },
                    anrufen = if (kannAnrufen) ({ anrufen(person.konto, false) }) else null,
                    videoAnrufen = if (kannAnrufen) ({ anrufen(person.konto, true) }) else null,
                    umbenennen = { neu -> zentrale.umbenennen(person.konto, neu) },
                    gruppeOeffnen = { ort = Ort.Chat(it, person = person.konto) },
                )
            }
        }
        is Ort.Chat -> {
            val vonPerson = gezeigt.person
            val zurueckZu: () -> Unit = if (vonPerson != null) ({ ort = Ort.Person(vonPerson) }) else zurListe
            // Ein nicht eingesetzter Text soll nicht irgendwann später im Feld auftauchen.
            val zurueckAusChat: () -> Unit = { einsatz = null; zurueckZu() }
            BackHandler { zurueckAusChat() }
            val g = chats.firstOrNull { it.konto == gezeigt.konto }
            val notizen = g?.notizen == true
            val konto = gezeigt.konto
            // „Anderes“ in der Vorschau öffnet die Wahl gleich wieder, die Ansicht übernimmt sie beim ersten Zeigen.
            val wahlOffen = fotoWahl
            LaunchedEffect(wahlOffen) { if (wahlOffen) fotoWahl = false }
            val gruppe = stand.gruppe?.takeIf { it.kennung == konto && stand.offen == konto }
            val weitergeleitet = stringResource(R.string.weiterleiten_fertig)
            val weiterleitenFehlt = stringResource(R.string.weiterleiten_fehlt)
            val kannAnrufen = g != null && !g.gruppe && !notizen && zentrale.telefon != null &&
                !(stand.offen == konto && stand.schluesselwechsel.isNotEmpty())
            val gruppeAnsehen: (() -> Unit)? = if (g?.gruppe == true) ({ gruppeFehler = false; gruppeLaeuft = false; ort = Ort.GruppeInfo(konto) }) else null
            // Je Gespräch ein eigenes Schreibfeld: Text und Diktat wandern nie in einen anderen Chat.
            key(konto) {
              CompositionLocalProvider(LocalSendefortschritte provides zentrale.sendefortschritte) {
                ChatAnsicht(
                    name = g?.name.orEmpty(),
                    blasen = if (stand.offen == konto) stand.blasen else emptyList(),
                    springeZu = sprungZiel?.takeIf { it.first == konto && stand.offen == konto }?.second,
                    springeErledigt = { sprungZiel = null },
                    neuAb = if (stand.offen == konto) stand.neuAb else null,
                    lage = chatlage,
                    gesprungen = gesprungen,
                    verbindung = stand.verbindung,
                    handynetz = stand.handynetz,
                    zurueck = zurueckAusChat,
                    menue = if (gruppeAnsehen != null) listOf(stringResource(R.string.gruppe_ansehen) to gruppeAnsehen) + menue else menue,
                    gruppe = gruppe,
                    gruppeAnsehen = gruppeAnsehen,
                    // Seit dem Paket „Personen umbenennen“: nur Menschen, der Name gilt nur auf diesem Handy.
                    umbenennen = if (g != null && !g.gruppe && !notizen) ({ neu -> zentrale.umbenennen(konto, neu) }) else null,
                    stummBis = g?.stummBis,
                    stummSchalten = if (g != null && !notizen) ({ dauer -> zentrale.stummSchalten(konto, dauer) }) else null,
                    // Bei geändertem Schlüssel kein Anruf: Er käme nicht durch, zuerst steht der Hinweis im Chat.
                    anrufen = if (kannAnrufen) ({ anrufen(konto, false) }) else null,
                    videoAnrufen = if (kannAnrufen) ({ anrufen(konto, true) }) else null,
                    senden = { zentrale.schreiben(konto, it) },
                    emojisZuletzt = zentrale.emojisZuletzt,
                    emojiBenutzt = zentrale::emojiBenutzt,
                    fotos = Fotowege(
                        bild = { schluessel, kante -> zentrale.foto(schluessel, kante)?.asImageBitmap() },
                        sofort = { zentrale.fotoSofort(it, BLASE_KANTE)?.asImageBitmap() },
                        laden = zentrale::anhangLaden,
                        zeigen = { ort = Ort.Vollbild(konto, it) },
                        machen = { ort = Ort.Kamera(konto) },
                        aussuchen = { fotoAussuchen(konto) },
                    ),
                    fotoWahlOffen = wahlOffen,
                    sprechen = Sprechwege(
                        erlaubt = sprechstelle::erlaubt,
                        erlauben = { mikrofon.launch(Manifest.permission.RECORD_AUDIO) },
                        // Eine Sprachnachricht beendet zuerst das Diktat, damit nicht beide am Mikrofon hängen.
                        beginnen = { diktat.beenden(); sprechstelle.beginnen(konto) },
                        hochziehen = { sprechstelle.hochziehen(konto) },
                        stoppen = sprechstelle::stoppen,
                        verwerfen = sprechstelle::verwerfen,
                        loeschen = { sprechstelle.loeschen(konto) },
                        schicken = { sprechstelle.schicken(konto) },
                        abspielen = { sprechstelle.abspielen(it) },
                        spulen = sprechstelle::spulen,
                        laden = zentrale::anhangLaden,
                        abschreiben = { zentrale.abschreiben(konto, it) },
                        vorschauSchluessel = sprechstelle.vorschauSchluessel(konto),
                        videoMoeglich = sprechstelle.videoMoeglich(),
                        videoErlaubt = sprechstelle::videoErlaubt,
                        videoErlauben = { videoErlauben.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)) },
                        videoBeginnen = { diktat.beenden(); sprechstelle.beginnenVideo(konto, fensterBesitzer) },
                        videoHochziehen = { sprechstelle.hochziehen(konto, video = true) },
                        videoFlaeche = { sprechstelle.videoFlaeche },
                        bildflaeche = sprechstelle::bildflaeche,
                        videobild = { zentrale.videobild(it)?.asImageBitmap() },
                        videobildSofort = { zentrale.videobildSofort(it)?.asImageBitmap() },
                        vorschauBild = { sprechstelle.vorschauBild(konto)?.asImageBitmap() },
                    ),
                    diktieren = Diktierwege(
                        verfuegbar = diktat.verfuegbar,
                        beginnen = { if (diktat.erlaubt()) diktat.beginnen() else diktatMikrofon.launch(Manifest.permission.RECORD_AUDIO) },
                        beenden = diktat::beenden,
                    ),
                    diktat = Diktatstand(diktat.laeuft, diktat.gesagt, diktat.hinweis),
                    aufnahme = sprechstelle.aufnahme.takeIf { sprechstelle.aufnahmeFuer == konto },
                    sprachvorschau = sprechstelle.vorschau(konto),
                    wiedergabe = sprechstelle.wiedergabe,
                    hinweis = sprechstelle.hinweis.takeIf { sprechstelle.hinweisFuer.let { k -> k == null || k == konto } },
                    dateien = Dateiwege(
                        speichern = { schluessel, name, art ->
                            speichernFuer = schluessel
                            speichernDialog.launch(name to art)
                        },
                        laden = zentrale::anhangLaden,
                        vorschau = { schluessel, art ->
                            if (art.startsWith("video/")) zentrale.videobild(schluessel)?.asImageBitmap()
                            else zentrale.foto(schluessel, BLASE_KANTE)?.asImageBitmap()
                        },
                        zeigen = { ort = Ort.Vollbild(konto, it) },
                        teilen = teilen,
                    ),
                    dateihinweis = dateihinweis,
                    dateiAussuchen = {
                        dateiFuer = konto
                        dateiDialog.launch(arrayOf("*/*"))
                    },
                    schluesselwechsel = if (stand.offen == konto) stand.schluesselwechsel else emptyList(),
                    trotzdemWeiterschreiben = { wer -> bereich.launch { zentrale.aenderungAnnehmen(wer) } },
                    neueSchluessel = if (stand.offen == konto) stand.neueSchluessel else emptyList(),
                    neueSchluesselGesehen = { wer -> bereich.launch { zentrale.neueSchluesselGesehen(wer) } },
                    bearbeiten = { schluessel, text -> zentrale.bearbeiten(konto, schluessel, text) },
                    reagieren = { schluessel, emoji -> zentrale.reagieren(konto, schluessel, emoji) },
                    abstimmungen = Abstimmungswege(
                        senden = { frage, antworten, mehrere -> zentrale.abstimmungSenden(konto, frage, antworten, mehrere) },
                        abstimmen = zentrale::abstimmen,
                        beenden = zentrale::abstimmungBeenden,
                        bearbeiten = zentrale::abstimmungBearbeiten,
                    ),
                    // Seit dem Paket „Weiterleiten“: alle anderen Chats, in die sich schreiben lässt.
                    weiterleiten = Weiterleitwege(
                        ziele = chats.filter { it.konto != konto && (!it.gruppe || it.aktiv) }.map { it.konto to it.name },
                        senden = { schluessel, an ->
                            zentrale.weiterleiten(schluessel, an) { ok ->
                                Toast.makeText(kontext, if (ok) weitergeleitet else weiterleitenFehlt, Toast.LENGTH_SHORT).show()
                            }
                        },
                    ),
                    notizen = notizen,
                    inChatSetzen = { an, text ->
                        einsatz = an to text
                        ort = Ort.Chat(an)
                    },
                    einsatz = einsatz?.takeIf { it.first == konto }?.second,
                    einsatzErledigt = { einsatz = null },
                    loeschen = zentrale::loeschen,
                    erneutSenden = zentrale::erneutSenden,
                    antwort = if (stand.offen == konto) stand.antwort else null,
                    antworten = { zentrale.antworten(konto, it) },
                    // Seit dem Paket „Kontakt teilen“: nur zu zweit, weitergeben lassen sich die anderen Menschen.
                    kontakte = if (g != null && !g.gruppe && !notizen) {
                        Kontaktwege(
                            einladungAntworten = zentrale::einladungAntworten,
                            teilenMoeglich = konto in stand.teilbar,
                            teilbar = if (konto in stand.teilbar) menschen.filter { it.konto != konto && it.konto in stand.teilbar }.map { it.konto to it.name } else emptyList(),
                            teilen = { wen -> zentrale.kontaktTeilen(konto, wen) },
                            antworten = zentrale::kontaktAntworten,
                            hinzufuegen = { schluessel -> bereich.launch { zentrale.kontaktkarteHinzufuegen(schluessel)?.let { ort = Ort.Chat(it) } } },
                            schreiben = { ort = Ort.Chat(it) },
                        )
                    } else {
                        null
                    },
                )
              }
            }
        }
        is Ort.Kamera -> {
            BackHandler { ort = Ort.Chat(gezeigt.konto) }
            KameraAnsicht(
                aufgenommen = { bitmap, drehung ->
                    fotoAufbereiten(gezeigt.konto) {
                        try {
                            Foto.ausKamera(bitmap, drehung)
                        } finally {
                            bitmap.recycle()
                        }
                    }
                },
                zurueck = { ort = Ort.Chat(gezeigt.konto) },
            )
        }
        is Ort.Fotovorschau -> {
            val weg = {
                fotoLauf++
                fotoJpegs = emptyList()
                fotoBilder = emptyList()
                ort = Ort.Chat(gezeigt.konto)
            }
            val unterschrift = fotoText?.takeIf { it.first == gezeigt.konto }?.second.orEmpty()
            BackHandler {
                fotoText = null
                weg()
            }
            FotoVorschauAnsicht(
                name = gespraeche.firstOrNull { it.konto == gezeigt.konto }?.name.orEmpty(),
                bilder = fotoBilder,
                fertig = fotoFertig,
                fehlen = fotoFehlen,
                uebrig = fotoUebrig,
                text = unterschrift,
                onText = { fotoText = gezeigt.konto to it },
                senden = {
                    zentrale.fotosSenden(gezeigt.konto, fotoJpegs, unterschrift)
                    fotoText = null
                    weg()
                },
                anderes = {
                    weg()
                    fotoWahl = true
                },
            )
        }
        is Ort.Vollbild -> {
            BackHandler { ort = Ort.Chat(gezeigt.konto) }
            VollbildAnsicht(
                bild = { zentrale.foto(gezeigt.schluessel, VOLLBILD_KANTE)?.asImageBitmap() },
                zurueck = { ort = Ort.Chat(gezeigt.konto) },
            )
        }
        is Ort.Dateivorschau -> {
            val weg = {
                stuecke = emptyList()
                teilText = null
                ort = Ort.Chat(gezeigt.konto)
            }
            BackHandler(enabled = !dateiLaeuft) { weg() }
            DateiVorschauAnsicht(
                name = gespraeche.firstOrNull { it.konto == gezeigt.konto }?.name.orEmpty(),
                zeilen = stuecke.map { Vorschauzeile(it.name, it.groesse, fotosErlaubt && it.alsFoto) },
                text = teilText,
                laeuft = dateiLaeuft,
                fehler = dateiFehler,
                senden = {
                    val konto = gezeigt.konto
                    val liste = stuecke
                    val text = teilText
                    val fotos = fotosErlaubt
                    dateiLaeuft = true
                    dateiFehler = null
                    bereich.launch {
                        if (text != null) zentrale.schreiben(konto, text)
                        var problem: Dateihinweis? = null
                        for (st in liste) {
                            val zeile = Vorschauzeile(st.name, st.groesse, fotos && st.alsFoto)
                            if (zeile.zuGross) continue
                            val h = if (zeile.foto) zentrale.geteiltesFotoSenden(konto, st) else zentrale.dateiSenden(konto, st)
                            if (h != null) problem = h
                        }
                        dateiLaeuft = false
                        if (problem != null && liste.size == 1) {
                            // Bei einer einzelnen Datei bleibt die Vorschau offen und sagt, was los ist.
                            dateiFehler = problem
                        } else {
                            dateihinweis = problem
                            weg()
                        }
                    }
                },
                abbrechen = weg,
            )
        }
        Ort.Empfaenger -> {
            val weg = {
                geteiltes = null
                ort = Ort.Start
            }
            BackHandler { weg() }
            EmpfaengerAnsicht(
                gespraeche = teilziele.filter { it.aktiv },
                waehlen = { konto -> geteiltes?.let { teilenAn(konto, it) } ?: weg() },
                abbrechen = weg,
            )
        }
        Ort.Einladen -> {
            BackHandler { ort = zurueckVon() }
            val einladenLinkSatz = stringResource(R.string.einladen_link_satz)
            val einladenLinkTitel = stringResource(R.string.einladen_link_schicken)
            EinladenAnsicht(
                code = einladeCode,
                fuer = einladenFuer,
                linkFehler = einladenLinkFehler,
                laeuft = einladenLaeuft,
                fehler = einladenFehler,
                verboten = einladenVerboten,
                codeHolen = { name ->
                    einladenFuer = name.trim()
                    einladenLaeuft = true
                    einladenFehler = null
                    einladenVerboten = false
                    einladenLinkFehler = false
                    bekannt = gespraeche.map { it.konto }.toSet()
                    bereich.launch {
                        val ergebnis = zentrale.einladen(name)
                        einladenLaeuft = false
                        ergebnis.onSuccess { einladeCode = it }
                        ergebnis.onFailure { e ->
                            if (e is Netzfehler && e.art == Netzfehlerart.ABGELEHNT) {
                                einladenVerboten = true
                            } else {
                                einladenFehler = if (e is Netzfehler && e.art == Netzfehlerart.KEIN_NETZ) Einrichtfehler.KEIN_NETZ else Einrichtfehler.ANDERS
                            }
                        }
                    }
                },
                linkSchicken = {
                    val code = einladeCode
                    if (code != null) {
                        bereich.launch {
                            // Erst merken, dass sie als Link hinausgeht (Mia gilt dann ungeprüft), dann teilen.
                            einladenLinkFehler = false
                            val link = zentrale.einladungslink(code)
                            val geteilt = link != null && zentrale.einladungAlsLink(code) && try {
                                val senden = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "$einladenLinkSatz\n$link")
                                kontext.startActivity(Intent.createChooser(senden, einladenLinkTitel))
                                true
                            } catch (_: Exception) {
                                false
                            }
                            // Ging es nicht, sagt die Seite das, dann bleibt der QR-Code.
                            einladenLinkFehler = !geteilt
                        }
                    }
                },
                fertig = { einladeCode = null; einladenLinkFehler = false; ort = zurueckVon() },
            )
        }
        Ort.NeuesHandyWahl -> {
            BackHandler { ort = zurueckVon() }
            NeuesHandyWahlAnsicht(
                gespraeche = menschen,
                waehlen = { g ->
                    ersatzCode = null
                    ersatzFehler = null
                    ort = Ort.NeuesHandy(g.konto, g.name)
                },
                abbrechen = { ort = zurueckVon() },
            )
        }
        is Ort.NeuesHandy -> {
            val weg = {
                ersatzCode = null
                ort = Ort.Start
            }
            BackHandler(enabled = !ersatzLaeuft) { weg() }
            var link by remember(gezeigt.konto) { mutableStateOf<Rueckholstandzeile?>(null) }
            var linkFehler by remember(gezeigt.konto) { mutableStateOf<Int?>(null) }
            // Auch wenn jemand den Link gerade geöffnet hat: Dann gibt es hier nichts mehr zu schicken.
            LaunchedEffect(gezeigt.konto, zentrale.rueckholungen) { link = zentrale.rueckhollink(gezeigt.konto) }
            val linkTitel = stringResource(R.string.neues_handy_link)
            val linkSatz = stringResource(R.string.neues_handy_link_satz)
            NeuesHandyAnsicht(
                name = gezeigt.name,
                code = ersatzCode,
                laeuft = ersatzLaeuft,
                fehler = ersatzFehler,
                linkBis = link?.let { anfrageZeit(it.gueltigBis) },
                linkFehler = linkFehler,
                linkSchicken = {
                    ersatzLaeuft = true
                    ersatzFehler = null
                    linkFehler = null
                    bereich.launch {
                        // Ein noch offener Link geht noch einmal hinaus, abgelaufen oder keiner da: ein neuer.
                        val offen = zentrale.rueckhollink(gezeigt.konto)
                        val ergebnis = if (offen != null) Result.success(offen) else zentrale.rueckhollinkAnlegen(gezeigt.konto)
                        ersatzLaeuft = false
                        ergebnis.onSuccess {
                            link = it
                            try {
                                val senden = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "$linkSatz\n${it.link}")
                                kontext.startActivity(Intent.createChooser(senden, linkTitel))
                            } catch (_: Exception) {
                                linkFehler = R.string.neues_handy_link_teilen_fehler
                            }
                        }
                        // Wartet schon ein neues Handy, zeigt die Seite es jetzt.
                        ergebnis.onFailure { if (it !is RueckholungWartet) linkFehler = R.string.neues_handy_link_fehler }
                    }
                },
                linkZurueckziehen = {
                    val nummer = link?.nummer
                    if (nummer != null) {
                        ersatzLaeuft = true
                        linkFehler = null
                        bereich.launch {
                            if (zentrale.rueckhollinkZurueckziehen(nummer)) link = null else linkFehler = R.string.neues_handy_link_fehler
                            ersatzLaeuft = false
                        }
                    }
                },
                zahlVergleichen = zentrale.rueckholungen.firstOrNull { it.konto == gezeigt.konto }?.let { a -> { rueckholFenster = a } },
                codeHolen = {
                    ersatzLaeuft = true
                    ersatzFehler = null
                    bereich.launch {
                        val ergebnis = zentrale.ersatzEinladen(gezeigt.konto)
                        ersatzLaeuft = false
                        ergebnis.onSuccess { ersatzCode = it }
                        ergebnis.onFailure { e ->
                            ersatzFehler = if (e is Netzfehler && e.art == Netzfehlerart.KEIN_NETZ) Einrichtfehler.KEIN_NETZ else Einrichtfehler.ANDERS
                        }
                    }
                },
                fertig = weg,
            )
        }
        Ort.Kontakt -> {
            BackHandler { ort = Ort.Start }
            LaunchedEffect(Unit) { if (eigenerKontaktcode == null) eigenerKontaktcode = zentrale.kontaktcode() }
            val teilenText = stringResource(R.string.kontakt_link_satz)
            val teilenTitel = stringResource(R.string.kontakt_link_schicken)
            KontaktAnsicht(
                code = eigenerKontaktcode,
                hinweis = kontakthinweis,
                einlesen = { kontakthinweis = null; ort = Ort.KontaktScan },
                linkSchicken = {
                    val link = eigenerKontaktcode?.let(zentrale::kontaktlink)
                    if (link != null) {
                        val senden = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "$teilenText\n$link")
                        try {
                            kontext.startActivity(Intent.createChooser(senden, teilenTitel))
                        } catch (_: Exception) {
                            // Kein Weg zum Teilen auf diesem Handy, dann bleibt der QR-Code.
                        }
                    }
                },
                linkEinfuegen = {
                    // Gelesen wird die Zwischenablage nur jetzt, auf diesen Tipp hin, und nur ihr erster Text.
                    val clip = kontext.getSystemService(ClipboardManager::class.java)?.primaryClip
                    val text = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()
                    val code = text?.let(zentrale::kontaktLesen)
                    if (code == null) {
                        kontakthinweis = Kontakthinweis.KEIN_CODE_IN_ABLAGE
                    } else {
                        kontakthinweis = zentrale.kontaktPruefen(code)?.let(::kontakthinweis)
                        kontaktLaeuft = false
                        ort = Ort.KontaktBestaetigen(code)
                    }
                },
                zurueck = { ort = Ort.Start },
            )
        }
        Ort.MeinePcs -> {
            BackHandler { ort = zurueckVon() }
            PcAnsicht(laden = zentrale::pcs, abmelden = zentrale::pcAbmelden, koppeln = { ort = Ort.PcKoppeln }, zurueck = { ort = zurueckVon() })
        }
        Ort.PcKoppeln -> {
            BackHandler { ort = Ort.MeinePcs }
            // 0 scannen, 1 koppelt gerade, 2 fertig, 3 gescheitert, 4 erklären: Der PC bekommt alle Chats, das sagt die
            // Seite vor dem Scannen, damit niemand einen fremden Code einliest.
            var pcStand by remember { mutableStateOf(4) }
            when (pcStand) {
                0 -> ScanAnsicht(
                    gelesen = { text ->
                        val ist = zentrale.istPcCode(text)
                        // Die Kamera liefert den Code mehrmals, gekoppelt wird nur beim ersten Mal.
                        if (ist && pcStand == 0) {
                            pcStand = 1
                            bereich.launch { pcStand = if (zentrale.pcKoppeln(text)) 2 else 3 }
                        }
                        ist
                    },
                    zurueck = { ort = Ort.MeinePcs },
                )
                4 -> Seite {
                    Titel(stringResource(R.string.pc_koppeln))
                    Absatz(stringResource(R.string.pc_koppeln_text))
                    Hinweis(Hinweisart.ACHTUNG, stringResource(R.string.pc_koppeln_achtung))
                    Hauptknopf(stringResource(R.string.pc_koppeln_scannen)) { pcStand = 0 }
                    Nebenknopf(stringResource(R.string.zurueck)) { ort = Ort.MeinePcs }
                }
                1 -> Seite { Laeuft(stringResource(R.string.einen_moment)) }
                2 -> Seite {
                    Titel(stringResource(R.string.pc_koppeln_fertig_titel))
                    Absatz(stringResource(R.string.pc_koppeln_fertig_text))
                    Hauptknopf(stringResource(R.string.weiter)) { ort = Ort.MeinePcs }
                }
                else -> Seite {
                    Titel(stringResource(R.string.pc_koppeln))
                    Hinweis(Hinweisart.FEHLER, stringResource(R.string.pc_koppeln_fehler))
                    Hauptknopf(stringResource(R.string.weiter)) { pcStand = 0 }
                    Nebenknopf(stringResource(R.string.zurueck)) { ort = Ort.MeinePcs }
                }
            }
        }
        Ort.KontaktScan -> {
            BackHandler { ort = Ort.Kontakt }
            ScanAnsicht(
                gelesen = { text ->
                    val code = zentrale.kontaktLesen(text)
                    if (code != null) {
                        kontakthinweis = zentrale.kontaktPruefen(code)?.let(::kontakthinweis)
                        kontaktLaeuft = false
                        ort = Ort.KontaktBestaetigen(code, gescannt = true)
                    }
                    code != null
                },
                zurueck = { ort = Ort.Kontakt },
            )
        }
        is Ort.KontaktBestaetigen -> {
            val weg = { kontakthinweis = null; ort = Ort.Start }
            BackHandler(enabled = !kontaktLaeuft) { weg() }
            val geht = kontakthinweis != Kontakthinweis.EIGENES && kontakthinweis != Kontakthinweis.ANDERER_SERVER
            KontaktBestaetigenAnsicht(
                name = gezeigt.code.name,
                hinweis = kontakthinweis,
                laeuft = kontaktLaeuft,
                hinzufuegen = if (!geht) null else ({
                    kontaktLaeuft = true
                    kontakthinweis = null
                    bereich.launch {
                        val ergebnis = zentrale.kontaktHinzufuegen(gezeigt.code, gezeigt.gescannt)
                        kontaktLaeuft = false
                        ergebnis.onSuccess { ort = Ort.Chat(it) }
                        ergebnis.onFailure { kontakthinweis = Kontakthinweis.ANDERS }
                    }
                }),
                abbrechen = weg,
            )
        }
        Ort.GruppeNeu -> {
            BackHandler(enabled = !gruppeLaeuft) { ort = Ort.Start }
            GruppeBearbeitenAnsicht(
                neu = true,
                name = "",
                menschen = menschen.map { Wahlzeile(it.konto, it.name) }.sortedBy { it.name.lowercase() },
                gewaehlt = emptySet(),
                laeuft = gruppeLaeuft,
                fehler = gruppeFehler,
                speichern = { name, mitglieder, _ ->
                    gruppeLaeuft = true
                    gruppeFehler = false
                    bereich.launch {
                        val kennung = zentrale.gruppeAnlegen(name, mitglieder)
                        gruppeLaeuft = false
                        if (kennung == null) gruppeFehler = true else ort = Ort.Chat(kennung)
                    }
                },
                abbrechen = { ort = Ort.Start },
            )
        }
        is Ort.GruppeInfo -> {
            val zumChat = { ort = Ort.Chat(gezeigt.kennung) }
            BackHandler(enabled = !gruppeLaeuft) { zumChat() }
            val gruppe = stand.gruppe?.takeIf { it.kennung == gezeigt.kennung }
            if (gruppe == null) {
                Laeuft(stringResource(R.string.einen_moment))
            } else {
                GruppeInfoAnsicht(
                    gruppe = gruppe,
                    aendern = if (gruppe.darfAendern) ({ gruppeFehler = false; ort = Ort.GruppeAendern(gezeigt.kennung) }) else null,
                    verlassen = if (gruppe.aktiv) ({
                        gruppeLaeuft = true
                        gruppeFehler = false
                        bereich.launch {
                            val ok = zentrale.austreten(gezeigt.kennung)
                            gruppeLaeuft = false
                            if (ok) zumChat() else gruppeFehler = true
                        }
                    }) else null,
                    laeuft = gruppeLaeuft,
                    fehler = gruppeFehler,
                    zurueck = zumChat,
                )
            }
        }
        is Ort.GruppeAendern -> {
            val zurInfo = { ort = Ort.GruppeInfo(gezeigt.kennung) }
            BackHandler(enabled = !gruppeLaeuft) { zurInfo() }
            val gruppe = stand.gruppe?.takeIf { it.kennung == gezeigt.kennung }
            if (gruppe == null) {
                Laeuft(stringResource(R.string.einen_moment))
            } else {
                val dabei = gruppe.mitglieder.filter { !it.ich }
                val wahl = (menschen.map { Wahlzeile(it.konto, it.name) } + dabei.map { Wahlzeile(it.konto, it.name) })
                    .distinctBy { it.konto }
                    .sortedBy { it.name.lowercase() }
                GruppeBearbeitenAnsicht(
                    neu = false,
                    name = gruppe.name,
                    menschen = wahl,
                    gewaehlt = dabei.map { it.konto }.toSet(),
                    laeuft = gruppeLaeuft,
                    fehler = gruppeFehler,
                    verwalter = dabei.filter { it.verwalter }.map { it.konto }.toSet(),
                    // Wer die Gruppe angelegt hat, bleibt dabei und Verwalter, solange er nicht selbst geht.
                    fest = dabei.firstOrNull { it.ersteller }?.konto,
                    speichern = { name, mitglieder, chefs ->
                        gruppeLaeuft = true
                        gruppeFehler = false
                        bereich.launch {
                            val ok = zentrale.gruppeAendern(gezeigt.kennung, name, mitglieder, chefs)
                            gruppeLaeuft = false
                            if (ok) zurInfo() else gruppeFehler = true
                        }
                    },
                    abbrechen = zurInfo,
                )
            }
        }
        Ort.Logs -> {
            BackHandler { ort = logsZurueck }
            val logsTitel = stringResource(R.string.logs_teilen)
            LogAnsicht(
                zentrale.zustellprotokoll,
                teilen = {
                    val kopf = "Rohrpost ${Rohrpost.VERSION} (${Rohrpost.COMMIT}), Android ${android.os.Build.VERSION.SDK_INT}"
                    val text = Zustellprotokoll.alsText(zentrale.zustellprotokoll, kopf)
                    val senden = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
                    try {
                        kontext.startActivity(Intent.createChooser(senden, logsTitel))
                    } catch (_: Exception) {
                        // Kein Weg zum Teilen auf diesem Handy, die Logs bleiben hier zu sehen.
                    }
                },
            ) { ort = logsZurueck }
        }
        Ort.Einstellungen -> {
            BackHandler { ort = Ort.Start }
            val ueberOeffnen = { r: Ueberseite -> ueberSeite = r; vonEinstellungenZu(Ort.Ueber) }
            val befundeFehlen = Selbstcheck.streifen(Selbstcheck.befunde(hintergrund, zentrale.pushStand))
            EinstellungenAnsicht(
                listOf(
                    Einstellungsabschnitt(
                        stringResource(R.string.einstellungen_anzeige),
                        listOf(
                            Einstellungszeile(stringResource(R.string.groesse_titel)) { vonEinstellungenZu(Ort.Groesse) },
                            Einstellungszeile(
                                stringResource(R.string.uebergaenge_titel),
                                stringResource(if (stand.weicheUebergaenge) R.string.an else R.string.aus),
                            ) { zentrale.uebergaengeUmschalten() },
                        ),
                    ),
                    Einstellungsabschnitt(
                        stringResource(R.string.einstellungen_privatsphaere),
                        listOf(
                            Einstellungszeile(
                                stringResource(R.string.lesebestaetigung_titel),
                                stringResource(if (stand.lesebestaetigung) R.string.an else R.string.aus),
                            ) { zentrale.lesebestaetigungUmschalten() },
                        ),
                    ),
                    Einstellungsabschnitt(
                        stringResource(R.string.einstellungen_zustellung),
                        listOf(
                            Einstellungszeile(
                                stringResource(R.string.pruefen_titel),
                                if (befundeFehlen) stringResource(R.string.einstellungen_pruefen_fehlt) else null,
                                warnt = befundeFehlen,
                                oeffnen = pruefenZeigen,
                            ),
                            Einstellungszeile(stringResource(R.string.logs_titel)) { logsZurueck = Ort.Einstellungen; vonEinstellungenZu(Ort.Logs) },
                        ),
                    ),
                    Einstellungsabschnitt(
                        stringResource(R.string.einstellungen_nachrichten),
                        listOf(Einstellungszeile(stringResource(R.string.einstellungen_abschrift_galerie)) { ueberOeffnen(Ueberseite.NACHRICHTEN) }),
                    ),
                    Einstellungsabschnitt(
                        stringResource(R.string.einstellungen_sicherung),
                        listOf(Einstellungszeile(stringResource(R.string.einstellungen_sicherung_notfall)) { ueberOeffnen(Ueberseite.SICHERUNG) }),
                    ),
                    Einstellungsabschnitt(
                        stringResource(R.string.einstellungen_konto),
                        buildList {
                            if (stand.darfEinladen) add(Einstellungszeile(stringResource(R.string.einladen), oeffnen = { einladen(); vonEinstellungen = true }))
                            if (stand.darfEinladen && menschen.isNotEmpty()) add(Einstellungszeile(stringResource(R.string.neues_handy)) { vonEinstellungenZu(Ort.NeuesHandyWahl) })
                            add(Einstellungszeile(stringResource(R.string.pcs_titel)) { vonEinstellungenZu(Ort.MeinePcs) })
                            add(Einstellungszeile(stringResource(R.string.einstellungen_mein_konto)) { ueberOeffnen(Ueberseite.KONTO) })
                        },
                    ),
                    Einstellungsabschnitt(
                        stringResource(R.string.einstellungen_info),
                        listOf(
                            Einstellungszeile(stringResource(R.string.hilfe), oeffnen = hilfeOeffnen),
                            Einstellungszeile(stringResource(R.string.datenschutz), oeffnen = datenschutzOeffnen),
                            Einstellungszeile(stringResource(R.string.quelltext)) { imBrowser(kontext, Quelltext.ADRESSE) },
                            Einstellungszeile(stringResource(R.string.ueber)) { ueberOeffnen(Ueberseite.INFO) },
                        ),
                    ),
                ),
            ) { ort = Ort.Start }
        }
        Ort.Groesse -> {
            BackHandler { ort = Ort.Einstellungen }
            GroesseAnsicht(zentrale.groesse, zentrale::groesseWaehlen) { ort = Ort.Einstellungen }
        }
        is Ort.Pruefen -> {
            val zurueck = { ort = gezeigt.vorher }
            BackHandler(onBack = zurueck)
            SelbstcheckAnsicht(
                befunde = Selbstcheck.befunde(hintergrund, zentrale.pushStand),
                push = zentrale.pushStand,
                version = stringResource(R.string.version, Rohrpost.VERSION, Rohrpost.COMMIT),
                einstellen = einstellen,
                zurueck = zurueck,
            )
        }
        Ort.Ueber -> {
            BackHandler { ort = Ort.Einstellungen }
            var sichertGerade by remember { mutableStateOf(false) }
            var sichernGescheitert by remember { mutableStateOf(false) }
            var prueftGerade by remember { mutableStateOf(false) }
            var pruefenGescheitert by remember { mutableStateOf(false) }
            var laeuftSignal by remember { mutableStateOf<Boolean?>(null) }
            var zeiten by remember { mutableStateOf<Zustellzeiten?>(null) }
            var loeschtGerade by remember { mutableStateOf(false) }
            var loeschFehler by remember { mutableStateOf<Kontoloeschung?>(null) }
            val dateisicherung = zentrale.dateisicherung
            var dateiInfo by remember { mutableStateOf<Pair<Long?, Long>?>(null) }
            LaunchedEffect(dateisicherung.stand?.ausgang) { dateiInfo = zentrale.dateiInfo() }
            val driveknoepfe = driveknoepfe(zentrale, bereich)
            // Seite verlassen heißt gelesen: Ein altes Ergebnis soll beim nächsten Mal nicht mehr dastehen.
            DisposableEffect(Unit) { onDispose { if (dateisicherung.stand?.arbeit != Dateiarbeit.EINSPIELEN) dateisicherung.erledigt() } }
            LaunchedEffect(Unit) { laeuftSignal = withContext(Dispatchers.Default) { Selbsttest.laeuft() } }
            LaunchedEffect(stand) { zeiten = zentrale.zustellzeiten() }
            LaunchedEffect(Unit) { zentrale.abschriftPruefen() }
            UeberAnsicht(
                eigenerName = stand.eigenerName,
                server = stand.server,
                version = stringResource(R.string.version, Rohrpost.VERSION, Rohrpost.COMMIT),
                verschluesselung = laeuftSignal,
                etwasFehlt = Selbstcheck.streifen(Selbstcheck.befunde(hintergrund, zentrale.pushStand)),
                pruefen = pruefenZeigen,
                hilfe = hilfeOeffnen,
                zeiten = zeiten,
                logs = { logsZurueck = Ort.Ueber; ort = Ort.Logs },
                seite = ueberSeite,
                sicherung = Sicherungsstand(
                    stand.letzteSicherung, sichertGerade, sichernGescheitert,
                    stand.anhaengeGesichert, stand.anhaengeFehlen, stand.probe,
                    dateiInfo?.first, dateiInfo?.second, dateisicherung.stand, prueftGerade, pruefenGescheitert,
                ),
                drive = zentrale.driveSicherung.zustand,
                driveknoepfe = driveknoepfe,
                dateiknoepfe = Dateiknoepfe(
                    speichern = { sicherungsziel.launch(dateisicherung.name() to Dateisicherung.ART) },
                    weitergeben = { bereich.launch { dateisicherung.weitergeben()?.let { auswahlZeigen(kontext, it) } } },
                    nochmal = { dateisicherung.stand?.weitergeben?.let { auswahlZeigen(kontext, it) } },
                    einspielen = { sicherungsquelle.launch(arrayOf("*/*")) },
                ),
                jetztPruefen = {
                    prueftGerade = true
                    pruefenGescheitert = false
                    bereich.launch {
                        pruefenGescheitert = !zentrale.jetztPruefen()
                        prueftGerade = false
                    }
                },
                jetztSichern = {
                    sichertGerade = true
                    sichernGescheitert = false
                    bereich.launch {
                        sichernGescheitert = !zentrale.jetztSichern()
                        sichertGerade = false
                    }
                },
                codeZeigen = notfallZeigen,
                abschrift = zentrale.pixelStand,
                abschriftGrund = zentrale.pixelGrund,
                abschriftLaedt = zentrale.pixelLaedt,
                abschriftEinrichten = zentrale::pixelEinrichten,
                abschriftAbbrechen = zentrale::pixelEinrichtenAbbrechen,
                abschriftFortschritt = zentrale.pixelFortschritt,
                galerie = stand.galerie,
                galerieSchalten = zentrale::galerieSchalten,
                linkvorschau = stand.linkvorschau,
                linkvorschauSchalten = zentrale::linkvorschauSchalten,
                neuigkeiten = stand.neuigkeitenAn,
                neuigkeitenSchalten = zentrale::neuigkeitenSchalten,
                neuigkeitenProjekte = zentrale.neuigkeiten?.projekte ?: emptyList(),
                neuigkeitenAus = stand.neuigkeitenAus,
                neuigkeitenProjektSchalten = zentrale::neuigkeitenProjekt,
                datenschutz = datenschutzOeffnen,
                konto = Kontostand(stand.darfEinladen, loeschtGerade, loeschFehler),
                kontoLoeschen = {
                    loeschtGerade = true
                    loeschFehler = null
                    bereich.launch {
                        // Klappt es, beendet Android die App, und sie beginnt beim nächsten Öffnen neu.
                        val ergebnis = zentrale.kontoLoeschen()
                        if (ergebnis != Kontoloeschung.GELOESCHT) loeschFehler = ergebnis
                        loeschtGerade = false
                    }
                },
                zurueck = { ort = Ort.Einstellungen },
            )
        }
    }
    }
}

/** Zeigt die Auswahl der Apps. Ist Rohrpost gerade nicht vorn, lässt Android das womöglich nicht zu, dann hilft „Noch einmal weitergeben“. */
private fun auswahlZeigen(kontext: Context, auswahl: Intent) {
    try {
        kontext.startActivity(auswahl)
    } catch (_: ActivityNotFoundException) {
        // Keine App nimmt Dateien an: Speichern geht immer.
    }
}

/** Öffnet [adresse] (eine Seite des eigenen Servers, Hilfeseite.kt, oder den Quelltext) im Browser. Ohne Browser passiert nichts. */
private fun imBrowser(kontext: Context, adresse: String?) {
    if (adresse == null) return
    try {
        kontext.startActivity(Intent(Intent.ACTION_VIEW, adresse.toUri()).addCategory(Intent.CATEGORY_BROWSABLE))
    } catch (_: ActivityNotFoundException) {
        // Kein Browser: dann eben nichts.
    }
}

/** So lange steht ein Satz wie „Gespeichert.“ unter dem Schreibfeld. */
private const val HINWEIS_MS = 5_000L
