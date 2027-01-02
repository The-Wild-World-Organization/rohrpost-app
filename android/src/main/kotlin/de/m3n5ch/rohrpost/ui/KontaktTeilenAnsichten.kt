package de.m3n5ch.rohrpost.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.m3n5ch.rohrpost.R

/**
 * Was der Chat mit „Kontakt teilen“ tun kann (Paket „Kontakt teilen“, Wahl des Eigentümers vom 13.12.2026, Variante A):
 * [teilbar] sind die Menschen (Konto, Name), die sich an den Chatpartner weitergeben lassen, [teilen] fragt einen davon,
 * [antworten] sagt Ja oder Nein auf eine Frage, [hinzufuegen] nimmt den Menschen von einer Karte in die Liste,
 * [schreiben] öffnet den Chat mit einem, der schon da ist.
 */
class Kontaktwege(
    val teilbar: List<Pair<String, String>> = emptyList(),
    val teilen: (wen: String) -> Unit = {},
    val antworten: (schluessel: String, ja: Boolean) -> Unit = { _, _ -> },
    val hinzufuegen: (schluessel: String) -> Unit = {},
    val schreiben: (konto: String) -> Unit = {},
    /** Seit dem Paket „Gruppeneinladung“: Ja oder Nein auf eine Einladung in eine Gruppe. */
    val einladungAntworten: (schluessel: String, ja: Boolean) -> Unit = { _, _ -> },
    /** Ob das Menü „Kontakt teilen“ in diesem Chat erscheint (der Chatpartner lässt sich weitergeben und bekommen). */
    val teilenMoeglich: Boolean = true,
)

/**
 * Frage oder Karte in der Blase. [partner] ist der Name des anderen in diesem Chat: der Fragende bei einer Frage, der
 * Teilende bei einer fremden Karte, der Bekommende bei einer eigenen. Einfach für Mia: ein Satz, höchstens zwei Knöpfe.
 */
@Composable
fun KontaktInhalt(b: Blase, partner: String, wege: Kontaktwege, farbe: Color) {
    val f = LocalFarben.current
    val k = b.kontakt ?: return
    val leise = if (b.eigen) f.aufBernsteinHell.copy(alpha = 0.75f) else f.leise
    val name = b.text.orEmpty()
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (b.art == Blasenart.KONTAKTFRAGE) {
            Text(
                stringResource(R.string.kontaktfrage_titel, partner, name.ifBlank { stringResource(R.string.kontakt_jemand) }),
                color = farbe, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp, lineHeight = 26.sp,
            )
            when (k.lage) {
                Kontaktlage.FRAGE_OFFEN -> {
                    Text(stringResource(R.string.kontaktfrage_erklaerung, name.ifBlank { stringResource(R.string.ohne_namen) }), color = leise, style = MaterialTheme.typography.bodyLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Nebenknopf(stringResource(R.string.kontaktfrage_nein), Modifier.weight(1f)) { wege.antworten(b.schluessel, false) }
                        Hauptknopf(stringResource(R.string.kontaktfrage_ja), Modifier.weight(1f)) { wege.antworten(b.schluessel, true) }
                    }
                }
                Kontaktlage.FRAGE_JA -> Text(stringResource(R.string.kontaktfrage_gesagt_ja), color = leise, style = MaterialTheme.typography.bodyLarge)
                Kontaktlage.FRAGE_NEIN -> Text(stringResource(R.string.kontaktfrage_gesagt_nein), color = leise, style = MaterialTheme.typography.bodyLarge)
                else -> Text(stringResource(R.string.kontaktfrage_vorbei), color = leise, style = MaterialTheme.typography.bodyLarge)
            }
        } else {
            KarteInhalt(b, k, partner, wege, farbe, leise)
        }
    }
}

/**
 * Seit dem Paket „Gruppeneinladung“ (Wahl des Eigentümers vom 17.12.2026, Variante B): Einladung in eine Gruppe.
 * [Blase.text] ist der Gruppenname, die folgenden Zeilen sind die, die schon dabei sind. [partner] lädt ein.
 * Eigene Einladung: nur der Stand („wartet auf Antwort“).
 */
@Composable
fun EinladungInhalt(b: Blase, partner: String, wege: Kontaktwege, farbe: Color) {
    val f = LocalFarben.current
    val k = b.kontakt ?: return
    val leise = if (b.eigen) f.aufBernsteinHell.copy(alpha = 0.75f) else f.leise
    val zeilen = b.text.orEmpty().lines()
    val gruppe = zeilen.firstOrNull().orEmpty().ifBlank { stringResource(R.string.ohne_namen) }
    val dabei = zeilen.drop(1).filter { it.isNotBlank() }.joinToString(", ")
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.einladung_titel, gruppe), color = farbe, fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.titleLarge)
        if (b.eigen) {
            val satz = when (k.lage) {
                Kontaktlage.GETEILT -> R.string.einladung_eigen_ja
                Kontaktlage.ABGELEHNT -> R.string.einladung_eigen_nein
                Kontaktlage.KEINE_ANTWORT -> R.string.einladung_eigen_keine_antwort
                Kontaktlage.NICHT_GEFRAGT -> R.string.einladung_eigen_nicht_gesendet
                else -> R.string.einladung_eigen_wartet
            }
            Text(stringResource(satz, partner), color = leise, style = MaterialTheme.typography.bodyLarge)
            return@Column
        }
        when (k.lage) {
            Kontaktlage.FRAGE_OFFEN -> {
                Text(stringResource(R.string.einladung_erklaerung, partner), color = leise, style = MaterialTheme.typography.bodyLarge)
                if (dabei.isNotEmpty()) Text(stringResource(R.string.einladung_dabei, dabei), color = leise, style = MaterialTheme.typography.bodyLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Nebenknopf(stringResource(R.string.kontaktfrage_nein), Modifier.weight(1f)) { wege.einladungAntworten(b.schluessel, false) }
                    Hauptknopf(stringResource(R.string.einladung_ja), Modifier.weight(1f)) { wege.einladungAntworten(b.schluessel, true) }
                }
            }
            Kontaktlage.FRAGE_JA -> Text(stringResource(R.string.einladung_gesagt_ja), color = leise, style = MaterialTheme.typography.bodyLarge)
            Kontaktlage.FRAGE_NEIN -> Text(stringResource(R.string.kontaktfrage_gesagt_nein), color = leise, style = MaterialTheme.typography.bodyLarge)
            else -> Text(stringResource(R.string.einladung_vorbei), color = leise, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

/** Eine Karte: Bildchen und Name wie in der Liste, darunter der Stand und höchstens ein Knopf. */
@Composable
private fun KarteInhalt(b: Blase, k: Kontaktanzeige, partner: String, wege: Kontaktwege, farbe: Color, leise: Color) {
    val name = b.text.orEmpty()
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val anzeige = name.ifBlank { stringResource(R.string.ohne_namen) }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Bildchen(anzeige, groesse = 44.dp)
            Text(anzeige, color = farbe, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        val satz = when (k.lage) {
            Kontaktlage.GEFRAGT -> stringResource(R.string.kontaktkarte_gefragt, anzeige)
            Kontaktlage.GETEILT -> stringResource(R.string.kontaktkarte_geteilt, anzeige)
            Kontaktlage.ABGELEHNT -> stringResource(R.string.kontaktkarte_abgelehnt, anzeige)
            Kontaktlage.KEINE_ANTWORT -> stringResource(R.string.kontaktkarte_keine_antwort, anzeige)
            Kontaktlage.NICHT_GEFRAGT -> stringResource(R.string.kontaktkarte_nicht_gefragt, anzeige)
            Kontaktlage.SCHON_DA -> stringResource(R.string.kontaktkarte_schon_da)
            Kontaktlage.NICHT_MOEGLICH -> stringResource(R.string.kontaktkarte_geht_nicht)
            else -> stringResource(R.string.kontaktkarte_von, partner, anzeige)
        }
        Text(satz, color = leise, style = MaterialTheme.typography.bodyLarge)
        when (k.lage) {
            Kontaktlage.HINZUFUEGEN -> Hauptknopf(stringResource(R.string.kontaktkarte_hinzufuegen)) { wege.hinzufuegen(b.schluessel) }
            Kontaktlage.SCHON_DA -> k.konto?.let { konto -> Nebenknopf(stringResource(R.string.kontaktkarte_schreiben)) { wege.schreiben(konto) } }
            else -> Unit
        }
    }
}

/**
 * „Kontakt teilen“ aus dem Menü im Chat mit [partner]: eine Liste der Menschen, die man weitergeben kann. Ein Tipp
 * fragt den Menschen, das Blatt schließt sich, im Chat steht die Karte „wurde gefragt“.
 */
@Composable
fun KontaktTeilenBlatt(partner: String, wege: Kontaktwege, schliessen: () -> Unit) {
    val f = LocalFarben.current
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)).clickable(onClick = schliessen),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = Rundung.blatt, topEnd = Rundung.blatt)).background(f.karte)
                .pointerInput(Unit) { detectTapGestures { } }
                .verticalScroll(rememberScrollState())
                .padding(start = 18.dp, end = 18.dp, top = 22.dp, bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(stringResource(R.string.kontakt_teilen_wen, partner), color = f.tinte, fontWeight = FontWeight.Bold, fontSize = 20.sp)
            if (wege.teilbar.isEmpty()) {
                Text(stringResource(R.string.kontakt_teilen_niemand), color = f.leise, style = MaterialTheme.typography.bodyLarge)
            }
            for ((konto, name) in wege.teilbar) {
                val anzeige = name.ifBlank { stringResource(R.string.ohne_namen) }
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(Rundung.mittel))
                        .clickable(role = Role.Button) { schliessen(); wege.teilen(konto) }
                        .padding(vertical = 10.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Bildchen(anzeige, groesse = 44.dp)
                    Text(anzeige, color = f.tinte, style = MaterialTheme.typography.bodyLarge, fontSize = 19.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                HorizontalDivider(color = f.linie)
            }
            if (wege.teilbar.isNotEmpty()) {
                Text(stringResource(R.string.kontakt_teilen_hinweis), color = f.leise, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
            }
            Nebenknopf(stringResource(R.string.abbrechen), Modifier.padding(top = 10.dp), onClick = schliessen)
        }
    }
}

/**
 * Seit dem Paket „Weiterleiten“ (Variante A vom 17.12.2026): [ziele] sind die Chats (Konto, Name), in die sich etwas
 * weiterleiten lässt, [senden] leitet die Nachricht hinter dem Schlüssel an ein Konto weiter.
 */
class Weiterleitwege(
    val ziele: List<Pair<String, String>> = emptyList(),
    val senden: (schluessel: String, an: String) -> Unit = { _, _ -> },
)

/** Die Liste der Chats nach „Weiterleiten“: Ein Tipp auf einen Namen sendet sofort, das Blatt schließt sich. */
@Composable
fun WeiterleitBlatt(
    ziele: List<Pair<String, String>>,
    schliessen: () -> Unit,
    /** Anhänge gehen auch an eine andere App, dann steht diese Zeile oben. `null` ohne. */
    andereApp: (() -> Unit)? = null,
    titel: Int = R.string.weiterleiten_an,
    hinweis: Int = R.string.weiterleiten_hinweis,
    waehlen: (String) -> Unit,
) {
    val f = LocalFarben.current
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)).clickable(onClick = schliessen),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            Modifier.fillMaxWidth().heightIn(max = 560.dp).clip(RoundedCornerShape(topStart = Rundung.blatt, topEnd = Rundung.blatt)).background(f.karte)
                .pointerInput(Unit) { detectTapGestures { } }
                .verticalScroll(rememberScrollState())
                .padding(start = 18.dp, end = 18.dp, top = 22.dp, bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(stringResource(titel), color = f.tinte, fontWeight = FontWeight.Bold, fontSize = 20.sp)
            andereApp?.let { geben ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(Rundung.mittel))
                        .clickable(role = Role.Button, onClick = geben)
                        .padding(vertical = 10.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Box(Modifier.size(44.dp).clip(CircleShape).background(f.blauHell), contentAlignment = Alignment.Center) {
                        Zeichen(Symbolform.TEILEN, f.blau)
                    }
                    Text(stringResource(R.string.weiterleiten_andere_app), color = f.tinte, style = MaterialTheme.typography.bodyLarge)
                }
                HorizontalDivider(color = f.linie)
            }
            for ((konto, name) in ziele) {
                val anzeige = name.ifBlank { stringResource(R.string.ohne_namen) }
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(Rundung.mittel))
                        .clickable(role = Role.Button) { waehlen(konto) }
                        .padding(vertical = 10.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Bildchen(anzeige, groesse = 44.dp)
                    Text(anzeige, color = f.tinte, style = MaterialTheme.typography.bodyLarge, fontSize = 19.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                HorizontalDivider(color = f.linie)
            }
            if (ziele.isNotEmpty()) {
                Text(stringResource(hinweis), color = f.leise, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
            }
            Nebenknopf(stringResource(R.string.abbrechen), Modifier.padding(top = 10.dp), onClick = schliessen)
        }
    }
}
