package de.m3n5ch.rohrpost.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import de.m3n5ch.rohrpost.Einrichtfehler
import de.m3n5ch.rohrpost.R
import kotlinx.coroutines.delay
import androidx.compose.foundation.Image
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush

/** Das Logo der App (seit 07.12.2026, hell und dunkel als eigene Vektoren), oben auf den Seiten zum Einrichten. */
@Composable
fun Kapsel(modifier: Modifier = Modifier) {
    Image(painterResource(R.drawable.logo), contentDescription = null, modifier = modifier.size(88.dp))
}

@Composable
internal fun Seite(inhalt: @Composable () -> Unit) {
    val f = LocalFarben.current
    Column(
        Modifier.fillMaxSize().background(f.grund).verticalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) { inhalt() }
}

@Composable
internal fun Titel(text: String) {
    Text(text, style = MaterialTheme.typography.headlineMedium, color = LocalFarben.current.tinte, modifier = Modifier.padding(top = 8.dp))
}

@Composable
internal fun Absatz(text: String) {
    Text(text, style = MaterialTheme.typography.bodyLarge, color = LocalFarben.current.leise)
}

@Composable
fun fehlertext(f: Einrichtfehler): String = stringResource(
    when (f) {
        Einrichtfehler.KEIN_NETZ -> R.string.fehler_kein_netz
        Einrichtfehler.ABGELEHNT -> R.string.fehler_abgelehnt
        Einrichtfehler.ADRESSE -> R.string.fehler_adresse
        Einrichtfehler.CODE -> R.string.fehler_code
        Einrichtfehler.ANDERS -> R.string.fehler_anders
        Einrichtfehler.SICHERUNGSCODE -> R.string.fehler_sicherungscode
        Einrichtfehler.KEINE_SICHERUNG -> R.string.fehler_keine_sicherung
        Einrichtfehler.DATEI -> R.string.chatdatei_keine
        Einrichtfehler.DATEI_CODE -> R.string.fehler_datei_code
        Einrichtfehler.ANDERE_SICHERUNG -> R.string.fehler_andere_sicherung
        Einrichtfehler.MITMACHEN_AUS -> R.string.fehler_mitmachen_aus
        Einrichtfehler.MITMACHEN_SPAETER -> R.string.fehler_mitmachen_spaeter
        Einrichtfehler.MITMACHEN_WORT -> R.string.fehler_mitmachen_wort
    },
)

/** Der Hinweis zu einem Fehler beim Einrichten, bei fehlendem Netz mit Bild. */
@Composable
fun Fehlerhinweis(fehler: Einrichtfehler) {
    if (fehler == Einrichtfehler.KEIN_NETZ) Szene(R.drawable.bild_kein_internet, 112.dp)
    Hinweis(Hinweisart.FEHLER, fehlertext(fehler))
}

@Composable
fun WillkommenAnsicht(einlesen: () -> Unit, einfuegen: () -> Unit, hinweis: Int?, mitmachen: (() -> Unit)?, erstesHandy: () -> Unit) {
    Seite {
        Szene(R.drawable.bild_willkommen)
        Titel(stringResource(R.string.willkommen_titel))
        Absatz(stringResource(R.string.willkommen_text1))
        Absatz(stringResource(R.string.willkommen_text2))
        Spacer(Modifier.size(24.dp))
        Hauptknopf(stringResource(R.string.code_einlesen), zeichen = Symbolform.QR_LESEN, onClick = einlesen)
        // Seit M10c: Einladung als Link, wenn der Eigentümer nicht danebensteht.
        Nebenknopf(stringResource(R.string.einladung_einfuegen), onClick = einfuegen)
        if (hinweis != null) Hinweis(Hinweisart.FEHLER, stringResource(hinweis))
        // Paket „Mitmachen“: ohne Code um Aufnahme bitten, der Eigentümer gibt auf seinem Handy frei. Ohne (null) im Testlabor.
        if (mitmachen != null) Nebenknopf(stringResource(R.string.mitmachen_knopf), onClick = mitmachen)
        Nebenknopf(stringResource(R.string.erstes_handy), onClick = erstesHandy)
    }
}

/**
 * Paket „Mitmachen“: Name, wenn gewünscht E-Mail, und seit 0.47 das Mitmach-Wort, das der Eigentümer den Leuten sagt.
 * Alles sieht nur das Handy des Eigentümers.
 */
@Composable
fun MitmachenAnsicht(laeuft: Boolean, fehler: Einrichtfehler?, senden: (String, String, String) -> Unit, zurueck: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var wort by remember { mutableStateOf("") }
    Seite {
        Kapsel()
        Titel(stringResource(R.string.mitmachen_titel))
        Absatz(stringResource(R.string.mitmachen_text))
        Feld(name, { if (it.encodeToByteArray().size <= 64) name = it }, stringResource(R.string.mitmachen_name))
        Feld(email, { if (it.encodeToByteArray().size <= 254) email = it.trim() }, stringResource(R.string.mitmachen_email), woerter = false)
        Feld(wort, { if (it.encodeToByteArray().size <= 64) wort = it }, stringResource(R.string.mitmachen_wort), woerter = false)
        if (fehler != null) Fehlerhinweis(fehler)
        if (laeuft) {
            Laeuft(stringResource(R.string.einen_moment))
        } else {
            Hauptknopf(stringResource(R.string.mitmachen_senden), aktiv = name.isNotBlank()) { senden(name, email, wort) }
            Nebenknopf(stringResource(R.string.zurueck), onClick = zurueck)
        }
    }
}

/** Paket „Mitmachen“: Die Anfrage ist beim Eigentümer. Geht von selbst weiter, sobald er freigibt. */
@Composable
fun MitmachenWartetAnsicht(name: String, abbrechen: () -> Unit) {
    Seite {
        Kapsel()
        Titel(if (name.isBlank()) stringResource(R.string.mitmachen_wartet_titel_ohne) else stringResource(R.string.mitmachen_wartet_titel, name))
        Absatz(stringResource(R.string.mitmachen_wartet_text))
        Laeuft(stringResource(R.string.mitmachen_wartet))
        Spacer(Modifier.size(24.dp))
        Nebenknopf(stringResource(R.string.mitmachen_zurueckziehen), onClick = abbrechen)
    }
}

/** Kamera auf den Code. Fragt nach der Kamera, erst wenn diese Seite erscheint. */
@Composable
fun ScanAnsicht(gelesen: (String) -> Boolean, zurueck: () -> Unit) {
    val kontext = LocalContext.current
    var erlaubt by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(kontext, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var gefragt by remember { mutableStateOf(false) }
    val fragen = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        erlaubt = it
        gefragt = true
    }
    LaunchedEffect(Unit) { if (!erlaubt) fragen.launch(Manifest.permission.CAMERA) }
    var falsch by remember { mutableStateOf(false) }
    LaunchedEffect(falsch) {
        if (falsch) {
            delay(2500)
            falsch = false
        }
    }
    Seite {
        Titel(stringResource(R.string.scan_titel))
        if (erlaubt) {
            QrLeser({ text -> if (!gelesen(text)) falsch = true }, Modifier.fillMaxWidth().aspectRatio(1f))
            Absatz(stringResource(if (falsch) R.string.scan_kein_code else R.string.einen_moment))
        } else if (gefragt) {
            Szene(R.drawable.bild_einrichten_qr)
            Absatz(stringResource(R.string.scan_kamera_fehlt))
            Hauptknopf(stringResource(R.string.scan_kamera_erlauben)) { fragen.launch(Manifest.permission.CAMERA) }
        }
        Nebenknopf(stringResource(R.string.zurueck), onClick = zurueck)
    }
}

/** Nach dem Scannen: Name, wenn sie will, dann einrichten. */
@Composable
fun NameAnsicht(von: String, laeuft: Boolean, fehler: Einrichtfehler?, weiter: (String) -> Unit, zurueck: () -> Unit) {
    var name by remember { mutableStateOf("") }
    Seite {
        Szene(R.drawable.bild_einrichten_name, 120.dp)
        Titel(if (von.isBlank()) stringResource(R.string.name_titel_ohne) else stringResource(R.string.name_titel, von))
        Absatz(stringResource(R.string.name_frage))
        Feld(name, { if (it.encodeToByteArray().size <= 64) name = it }, stringResource(R.string.name_feld))
        if (fehler != null) Fehlerhinweis(fehler)
        if (laeuft) {
            Laeuft(stringResource(R.string.richte_ein))
        } else {
            Hauptknopf(stringResource(R.string.weiter)) { weiter(name) }
            Nebenknopf(stringResource(R.string.zurueck), onClick = zurueck)
        }
    }
}

@Composable
fun Laeuft(text: String) {
    val f = LocalFarben.current
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        CircularProgressIndicator(color = f.blau)
        Text(text, style = MaterialTheme.typography.bodyLarge, color = f.leise)
    }
}

@Composable
fun FertigAnsicht(name: String, weiter: () -> Unit) {
    val f = LocalFarben.current
    val anzeige = name.ifBlank { stringResource(R.string.ohne_namen) }
    Seite {
        Box(
            Modifier.size(96.dp).clip(CircleShape).background(Brush.linearGradient(listOf(f.verlaufVon, f.verlaufBis))),
            contentAlignment = Alignment.Center,
        ) { Zeichen(Symbolform.HAKEN, Color.White, 56.dp) }
        Titel(stringResource(R.string.fertig_titel))
        Absatz(stringResource(R.string.fertig_text, anzeige))
        Spacer(Modifier.size(24.dp))
        Hauptknopf(stringResource(R.string.zu_person, anzeige), onClick = weiter)
    }
}

/** Erstes Konto, nur für den Eigentümer: Serveradresse, Einrichtungscode, Name. */
@Composable
fun ErstkontoAnsicht(laeuft: Boolean, fehler: Einrichtfehler?, einrichten: (String, String, String) -> Unit, zurueck: () -> Unit) {
    var server by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    Seite {
        Titel(stringResource(R.string.erst_titel))
        Absatz(stringResource(R.string.erst_text))
        Feld(server, { server = it.trim() }, stringResource(R.string.erst_server), woerter = false)
        Feld(code, { code = it }, stringResource(R.string.erst_code), woerter = false, geheim = true)
        Feld(name, { if (it.encodeToByteArray().size <= 64) name = it }, stringResource(R.string.erst_name))
        if (fehler != null) Fehlerhinweis(fehler)
        if (laeuft) {
            Laeuft(stringResource(R.string.richte_ein))
        } else {
            Hauptknopf(stringResource(R.string.einrichten), aktiv = server.isNotBlank() && code.isNotBlank()) { einrichten(server, code, name) }
            Nebenknopf(stringResource(R.string.zurueck), onClick = zurueck)
        }
    }
}

/** Der Eigentümer lädt ein: erst der Name, dann der Code zum Scannen. */
@Composable
fun EinladenAnsicht(
    code: String?,
    fuer: String,
    linkFehler: Boolean,
    laeuft: Boolean,
    fehler: Einrichtfehler?,
    verboten: Boolean,
    codeHolen: (String) -> Unit,
    linkSchicken: () -> Unit,
    fertig: () -> Unit,
) {
    Geheimschutz()
    var name by remember { mutableStateOf(fuer) }
    Seite {
        if (code == null) {
            Titel(stringResource(R.string.einladen_titel))
            Absatz(stringResource(R.string.einladen_text))
            Feld(name, { if (it.encodeToByteArray().size <= 64) name = it }, stringResource(R.string.einladen_name))
            if (verboten) Hinweis(Hinweisart.FEHLER, stringResource(R.string.fehler_einladen_verboten))
            if (fehler != null) Fehlerhinweis(fehler)
            if (laeuft) {
                Laeuft(stringResource(R.string.einen_moment))
            } else {
                Hauptknopf(stringResource(R.string.code_zeigen), aktiv = name.isNotBlank(), zeichen = Symbolform.QR_ZEIGEN) { codeHolen(name) }
                Nebenknopf(stringResource(R.string.zurueck), onClick = fertig)
            }
        } else {
            Titel(stringResource(R.string.einladen_qr_titel, fuer))
            QrBild(code, stringResource(R.string.einladen_qr_beschreibung))
            Absatz(stringResource(R.string.einladen_qr_text))
            Hauptknopf(stringResource(R.string.fertig), onClick = fertig)
            // Seit M10c: Steht die Person nicht daneben, geht die Einladung als Link, etwa über Signal.
            Absatz(stringResource(R.string.einladen_link_text, fuer))
            Nebenknopf(stringResource(R.string.einladen_link_schicken), onClick = linkSchicken)
            if (linkFehler) Hinweis(Hinweisart.FEHLER, stringResource(R.string.einladen_link_fehler))
        }
    }
}
