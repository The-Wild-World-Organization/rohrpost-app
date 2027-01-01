package de.m3n5ch.rohrpost.ui

import android.content.ClipData
import android.content.ClipboardManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.padding
import de.m3n5ch.rohrpost.R
import de.m3n5ch.rohrpost.probe.Driveprobe
import kotlinx.coroutines.delay
import kotlin.concurrent.thread

/** Die Probe zur täglichen Sicherung, auf der Seite „Sicherung“ nur beim Eigentümer. Nur ein Werkzeug auf Zeit. */
@Composable
internal fun Driveprobeblock(sicherungsgroesse: Long?) {
    val f = LocalFarben.current
    val kontext = LocalContext.current.applicationContext
    var gewaehlt by remember { mutableStateOf(Driveprobe.gewaehlt(kontext)) }
    var protokoll by remember { mutableStateOf(Driveprobe.protokoll(kontext)) }
    LaunchedEffect(Unit) {
        while (true) {
            protokoll = Driveprobe.protokoll(kontext)
            delay(1000)
        }
    }
    // Schreiben und Lesen laufen auf eigenen Fäden weiter, auch wenn die Seite zugeht.
    fun imHintergrund(arbeit: () -> Unit) {
        thread(name = "Driveprobe", isDaemon = true, block = arbeit)
    }
    val wahl = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) {
            Driveprobe.waehlen(kontext, uri, sicherungsgroesse ?: 0)
            gewaehlt = true
            imHintergrund { Driveprobe.schreiben(kontext, "Von Hand", Driveprobe.KLEIN) }
        }
    }

    Text(stringResource(R.string.driveprobe_titel), Modifier.padding(top = 14.dp), style = MaterialTheme.typography.titleMedium, color = f.tinte)
    Text(stringResource(R.string.driveprobe_text), style = MaterialTheme.typography.bodyLarge, color = f.tinte)
    Nebenknopf(stringResource(R.string.driveprobe_waehlen)) { wahl.launch("Rohrpost-Probe.bin") }
    if (!gewaehlt) return
    Nebenknopf(stringResource(R.string.driveprobe_gleich)) { Driveprobe.gleich(kontext) }
    Nebenknopf(stringResource(R.string.driveprobe_abbruch)) {
        imHintergrund { Driveprobe.schreiben(kontext, "Abbruchtest", Driveprobe.KLEIN, abbruch = true) }
    }
    Nebenknopf(stringResource(R.string.driveprobe_klein)) {
        imHintergrund { Driveprobe.schreiben(kontext, "Von Hand", Driveprobe.KLEIN) }
    }
    Nebenknopf(stringResource(R.string.driveprobe_nachlesen)) { imHintergrund { Driveprobe.nachlesen(kontext) } }
    Nebenknopf(stringResource(R.string.driveprobe_kopieren)) {
        kontext.getSystemService(ClipboardManager::class.java)
            ?.setPrimaryClip(ClipData.newPlainText("Rohrpost-Probe", Driveprobe.protokoll(kontext)))
    }
    Nebenknopf(stringResource(R.string.driveprobe_ende)) {
        Driveprobe.beenden(kontext)
        gewaehlt = false
    }
    SelectionContainer { Text(protokoll, style = MaterialTheme.typography.bodyMedium, color = f.leise) }
}
