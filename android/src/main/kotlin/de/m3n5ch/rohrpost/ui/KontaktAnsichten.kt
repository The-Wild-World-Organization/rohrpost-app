package de.m3n5ch.rohrpost.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.m3n5ch.rohrpost.Kontaktfehler
import de.m3n5ch.rohrpost.R

/** Was beim Hinzufügen eines Kontakts zu sagen ist (seit M8c). */
enum class Kontakthinweis { KEIN_CODE_IN_ABLAGE, EIGENES, ANDERER_SERVER, KEIN_NETZ, ANDERS }

fun kontakthinweis(f: Kontaktfehler): Kontakthinweis = when (f) {
    Kontaktfehler.EIGENES -> Kontakthinweis.EIGENES
    Kontaktfehler.ANDERER_SERVER -> Kontakthinweis.ANDERER_SERVER
    Kontaktfehler.KEIN_NETZ -> Kontakthinweis.KEIN_NETZ
    Kontaktfehler.ANDERS -> Kontakthinweis.ANDERS
}

@Composable
private fun kontakthinweisText(h: Kontakthinweis): String = stringResource(
    when (h) {
        Kontakthinweis.KEIN_CODE_IN_ABLAGE -> R.string.kontakt_kein_link
        Kontakthinweis.EIGENES -> R.string.kontakt_eigenes
        Kontakthinweis.ANDERER_SERVER -> R.string.kontakt_anderer_server
        Kontakthinweis.KEIN_NETZ -> R.string.fehler_kein_netz
        Kontakthinweis.ANDERS -> R.string.kontakt_klappte_nicht
    },
)

/**
 * „Kontakt hinzufügen“ (seit M8c): Oben der eigene Code, den das andere Handy einliest, darunter der Weg
 * andersherum. Einer von beiden reicht, das andere Handy fügt dann von selbst zurück hinzu. Für die Ferne gibt es
 * den Code als Link zum Schicken und zum Einfügen.
 */
@Composable
fun KontaktAnsicht(
    code: String?,
    hinweis: Kontakthinweis?,
    einlesen: () -> Unit,
    linkSchicken: () -> Unit,
    linkEinfuegen: () -> Unit,
    zurueck: () -> Unit,
) {
    Seite {
        Titel(stringResource(R.string.kontakt_titel))
        Absatz(stringResource(R.string.kontakt_text))
        if (code == null) {
            Laeuft(stringResource(R.string.einen_moment))
        } else {
            QrBild(code, stringResource(R.string.kontakt_qr_beschreibung))
        }
        Hauptknopf(stringResource(R.string.kontakt_einlesen), zeichen = Symbolform.QR_LESEN, onClick = einlesen)
        if (hinweis != null) Hinweis(Hinweisart.FEHLER, kontakthinweisText(hinweis))
        Absatz(stringResource(R.string.kontakt_ferne))
        Nebenknopf(stringResource(R.string.kontakt_link_schicken), zeichen = Symbolform.TEILEN, onClick = linkSchicken)
        Nebenknopf(stringResource(R.string.kontakt_link_einfuegen), zeichen = Symbolform.KOPIEREN, onClick = linkEinfuegen)
        Nebenknopf(stringResource(R.string.zurueck), onClick = zurueck)
    }
}

/**
 * Bevor jemand dazukommt, fragt Rohrpost immer (seit M8c), auch nach einem gescannten Code: So fügt kein
 * fremder Link heimlich jemanden hinzu.
 */
@Composable
fun KontaktBestaetigenAnsicht(
    name: String,
    hinweis: Kontakthinweis?,
    laeuft: Boolean,
    hinzufuegen: (() -> Unit)?,
    abbrechen: () -> Unit,
) {
    val f = LocalFarben.current
    val anzeigename = name.ifBlank { stringResource(R.string.ohne_namen) }
    Seite {
        Titel(stringResource(R.string.kontakt_bestaetigen_titel))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Bildchen(anzeigename, groesse = 68.dp)
            Text(anzeigename, style = MaterialTheme.typography.titleLarge, fontSize = 24.sp, color = f.tinte, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Absatz(stringResource(R.string.kontakt_bestaetigen_text, anzeigename))
        if (hinweis != null) Hinweis(Hinweisart.FEHLER, kontakthinweisText(hinweis))
        if (laeuft) {
            Laeuft(stringResource(R.string.einen_moment))
        } else {
            if (hinzufuegen != null) Hauptknopf(stringResource(R.string.kontakt_hinzufuegen_knopf), onClick = hinzufuegen)
            Nebenknopf(stringResource(R.string.abbrechen), onClick = abbrechen)
        }
    }
}
