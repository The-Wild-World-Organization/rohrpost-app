package de.m3n5ch.rohrpost.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import de.m3n5ch.rohrpost.R
import de.m3n5ch.rohrpost.Zentrale
import de.m3n5ch.rohrpost.sicherung.drive.Laufergebnis
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Tägliche Sicherung nach Google Drive: der Abschnitt auf der Seite „Sicherung“.

/** Wie „Aus Drive holen“ steht. */
enum class Driveholen { LAEDT, NICHTS, KEIN_PLATZ, ANMELDUNG, GESCHEITERT }

data class Drivezustand(
    val an: Boolean = false,
    val bestaetigt: Long? = null,
    val laeuft: Boolean = false,
    val prozent: Int? = null,
    val zustimmungFehlt: Boolean = false,
    val gescheitert: Laufergebnis? = null,
    val holen: Driveholen? = null,
)

/** Was der Abschnitt tun kann. */
class Driveknoepfe(
    val schalten: (Boolean) -> Unit = {},
    val zustimmen: () -> Unit = {},
    val jetzt: () -> Unit = {},
    val holen: () -> Unit = {},
)

@Composable
internal fun Driveblock(z: Drivezustand, knoepfe: Driveknoepfe) {
    val f = LocalFarben.current
    Text(stringResource(R.string.drive_titel), Modifier.padding(top = 14.dp), style = MaterialTheme.typography.titleMedium, color = f.tinte)
    Row(
        Modifier.fillMaxWidth().toggleable(value = z.an, role = Role.Switch, onValueChange = knoepfe.schalten),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.drive_schalter), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = f.tinte)
        Switch(checked = z.an, onCheckedChange = null)
    }
    Text(stringResource(if (z.an) R.string.drive_an else R.string.drive_aus), style = MaterialTheme.typography.bodyMedium, color = f.leise)
    if (z.an) {
        val tag = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.GERMANY)
        Text(
            z.bestaetigt?.let { stringResource(R.string.drive_zuletzt, tag.format(Date(it))) } ?: stringResource(R.string.drive_noch_nie),
            style = MaterialTheme.typography.bodyLarge,
            color = f.tinte,
        )
        if (z.zustimmungFehlt) {
            Hinweis(Hinweisart.ACHTUNG, stringResource(R.string.drive_meldung_zustimmung))
            Hauptknopf(stringResource(R.string.drive_zustimmen), onClick = knoepfe.zustimmen)
        }
    }
    if (z.laeuft || z.holen == Driveholen.LAEDT) {
        Text(
            stringResource(if (z.laeuft) R.string.drive_laedt_hoch else R.string.drive_laedt_herunter),
            style = MaterialTheme.typography.bodyLarge,
            color = f.leise,
        )
        val prozent = z.prozent
        if (prozent == null) {
            LinearProgressIndicator(Modifier.fillMaxWidth(), color = f.blau, trackColor = f.linie)
        } else {
            LinearProgressIndicator(progress = { prozent / 100f }, modifier = Modifier.fillMaxWidth(), color = f.blau, trackColor = f.linie)
        }
        return
    }
    when (z.gescheitert) {
        Laufergebnis.VOLL -> Hinweis(Hinweisart.FEHLER, stringResource(R.string.drive_voll))
        Laufergebnis.GESCHEITERT -> Hinweis(Hinweisart.FEHLER, stringResource(R.string.drive_klappte_nicht))
        else -> {}
    }
    when (z.holen) {
        Driveholen.NICHTS -> Hinweis(Hinweisart.ACHTUNG, stringResource(R.string.drive_nichts))
        Driveholen.KEIN_PLATZ -> Hinweis(Hinweisart.FEHLER, stringResource(R.string.chatdatei_kein_platz))
        Driveholen.ANMELDUNG -> Hinweis(Hinweisart.FEHLER, stringResource(R.string.drive_anmeldung))
        Driveholen.GESCHEITERT -> Hinweis(Hinweisart.FEHLER, stringResource(R.string.drive_holen_klappte_nicht))
        else -> {}
    }
    if (z.an && !z.zustimmungFehlt) Nebenknopf(stringResource(R.string.drive_jetzt), zeichen = Symbolform.SICHERUNG, onClick = knoepfe.jetzt)
    Nebenknopf(stringResource(R.string.drive_holen), zeichen = Symbolform.SICHERUNG, onClick = knoepfe.holen)
}

/** Verbindet die Knöpfe mit der [de.m3n5ch.rohrpost.sicherung.drive.Drivesicherung] samt dem Fenster von Google. */
@Composable
internal fun driveknoepfe(zentrale: Zentrale, bereich: CoroutineScope): Driveknoepfe {
    val drive = zentrale.driveSicherung
    // Was nach der Zustimmung passieren soll: einschalten oder holen.
    var holenDanach by rememberSaveable { mutableStateOf(false) }
    fun weiter(holen: Boolean) {
        if (holen) drive.holen() else bereich.launch { drive.einschalten() }
    }
    val fenster = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { ergebnis ->
        if (drive.zugestimmt(ergebnis.data)) weiter(holenDanach) else drive.anmeldungGescheitert()
    }
    fun erstFragen(holen: Boolean) {
        holenDanach = holen
        bereich.launch {
            try {
                val frage = drive.fragen()
                if (frage == null) weiter(holen) else fenster.launch(IntentSenderRequest.Builder(frage.intentSender).build())
            } catch (_: Exception) {
                // Ohne Einzelheiten (Regel 4): kein Netz oder Google Play antwortet nicht
                drive.anmeldungGescheitert()
            }
        }
    }
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { drive.auffrischen() } }
    return Driveknoepfe(
        schalten = { an -> if (an) erstFragen(holen = false) else bereich.launch { drive.ausschalten() } },
        zustimmen = { erstFragen(holen = false) },
        jetzt = { bereich.launch { drive.jetzt() } },
        holen = { erstFragen(holen = true) },
    )
}
