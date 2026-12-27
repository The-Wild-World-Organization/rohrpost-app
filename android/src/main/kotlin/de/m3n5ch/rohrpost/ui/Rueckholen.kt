package de.m3n5ch.rohrpost.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import de.m3n5ch.rohrpost.R
import de.m3n5ch.rohrpost.Rueckholausgang
import de.m3n5ch.rohrpost.Rueckholzeile
import kotlinx.coroutines.launch

// Konto zurückholen per Link: die Seiten auf dem neuen Handy und das Fenster mit der Zahl auf dem Handy des Eigentümers.

/** „646785“ als „646 785“, so liest man sie am Telefon vor. */
internal fun zahlLesbar(zahl: String): String = zahl.chunked(3).joinToString(" ")

/** Die Zahl zum Vergleichen, groß. Die Vorlesehilfe nennt jede Ziffer einzeln. */
@Composable
private fun Vergleichszahl(zahl: String) {
    val f = LocalFarben.current
    val vorlesen = zahl.toList().joinToString(" ")
    Text(
        zahlLesbar(zahl),
        Modifier.fillMaxWidth().clip(RoundedCornerShape(Rundung.mittel)).background(f.grund).padding(vertical = 14.dp)
            .semantics { contentDescription = vorlesen },
        style = MaterialTheme.typography.headlineMedium,
        color = f.tinte,
        textAlign = TextAlign.Center,
    )
}

/** Neues Handy: Der Link ist da, los geht es erst auf „Weiter“, denn er gilt nur einmal. */
@Composable
fun RueckholenAnsicht(von: String, laeuft: Boolean, weiter: () -> Unit, zurueck: () -> Unit) {
    val name = von.ifBlank { stringResource(R.string.ohne_namen) }
    Seite {
        Szene(R.drawable.bild_handy_wechseln, 120.dp)
        Titel(stringResource(R.string.rueckholen_titel))
        Absatz(stringResource(R.string.rueckholen_text, name))
        Absatz(stringResource(R.string.rueckholen_nur_hier))
        if (laeuft) {
            Laeuft(stringResource(R.string.einen_moment))
        } else {
            Hauptknopf(stringResource(R.string.weiter), onClick = weiter)
            Nebenknopf(stringResource(R.string.zurueck), onClick = zurueck)
        }
    }
}

/** Neues Handy: Es wartet auf die Freigabe und zeigt die Zahl, sobald der Server den Link angenommen hat. */
@Composable
fun RueckholenWartetAnsicht(von: String, zahl: String?, abbrechen: () -> Unit) {
    val name = von.ifBlank { stringResource(R.string.ohne_namen) }
    Seite {
        Kapsel()
        if (zahl == null) {
            Titel(stringResource(R.string.rueckholen_titel))
            Laeuft(stringResource(R.string.rueckholen_verbindet))
        } else {
            Titel(stringResource(R.string.rueckholen_zahl_titel, name))
            Vergleichszahl(zahl)
            Absatz(stringResource(R.string.rueckholen_zahl_text, name))
            Laeuft(stringResource(R.string.rueckholen_wartet, name))
        }
        Spacer(Modifier.size(24.dp))
        Nebenknopf(stringResource(R.string.abbrechen), onClick = abbrechen)
    }
}

/** Handy des Eigentümers: Jemand wartet auf die Freigabe, das Fenster ging mit „Später“ zu. */
@Composable
internal fun Rueckholkarte(a: Rueckholzeile, zeigen: () -> Unit) {
    val f = LocalFarben.current
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp).clip(RoundedCornerShape(Rundung.mittel)).background(f.karte).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            stringResource(R.string.rueckholung_frage, a.name.ifBlank { stringResource(R.string.ohne_namen) }),
            style = MaterialTheme.typography.titleLarge,
            color = f.tinte,
        )
        Hauptknopf(stringResource(R.string.rueckholung_zahl_zeigen), onClick = zeigen)
    }
}

/**
 * Handy des Eigentümers: das Fenster mit der Zahl. Freigegeben wird erst nach dem Vergleich am Telefon, daneben liegt gleich
 * groß „Ablehnen“. Zurück oder ein Tipp daneben heißt „Später“, dann bleibt die [Rueckholkarte] in der Liste.
 */
@Composable
internal fun Rueckholfenster(a: Rueckholzeile, freigeben: suspend (Long) -> Rueckholausgang, ablehnen: suspend (Long) -> Rueckholausgang, zu: () -> Unit) {
    val f = LocalFarben.current
    val bereich = rememberCoroutineScope()
    var laeuft by remember(a.nummer) { mutableStateOf(false) }
    var ausgang by remember(a.nummer) { mutableStateOf<Rueckholausgang?>(null) }
    val name = a.name.ifBlank { stringResource(R.string.ohne_namen) }
    Dialog(onDismissRequest = { if (!laeuft) zu() }, properties = DialogProperties(dismissOnClickOutside = false)) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(Rundung.gross)).background(f.karte).verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (ausgang == Rueckholausgang.GEKLAPPT || ausgang == Rueckholausgang.ZU_SPAET) {
                val frei = ausgang == Rueckholausgang.GEKLAPPT
                Text(
                    stringResource(if (frei) R.string.rueckholung_frei_titel else R.string.rueckholung_zu_spaet_titel),
                    style = MaterialTheme.typography.titleLarge,
                    color = f.tinte,
                )
                Absatz(stringResource(if (frei) R.string.rueckholung_frei_text else R.string.rueckholung_zu_spaet_text, name))
                Hauptknopf(stringResource(R.string.fertig), onClick = zu)
                return@Column
            }
            Text(stringResource(R.string.rueckholung_frage, name), style = MaterialTheme.typography.titleLarge, color = f.tinte)
            Absatz(stringResource(R.string.rueckholung_anrufen, name))
            Vergleichszahl(a.zahl)
            Absatz(stringResource(R.string.rueckholung_folge))
            if (ausgang == Rueckholausgang.FEHLER) Hinweis(Hinweisart.FEHLER, stringResource(R.string.rueckholung_fehler))
            if (laeuft) {
                Laeuft(stringResource(R.string.einen_moment))
            } else {
                Hauptknopf(stringResource(R.string.rueckholung_freigeben)) {
                    laeuft = true
                    bereich.launch {
                        ausgang = freigeben(a.nummer)
                        laeuft = false
                    }
                }
                Nebenknopf(stringResource(R.string.rueckholung_ablehnen)) {
                    laeuft = true
                    bereich.launch {
                        val ergebnis = ablehnen(a.nummer)
                        if (ergebnis == Rueckholausgang.GEKLAPPT) zu() else ausgang = ergebnis
                        laeuft = false
                    }
                }
                Nebenknopf(stringResource(R.string.rueckholung_spaeter), onClick = zu)
            }
        }
    }
}
