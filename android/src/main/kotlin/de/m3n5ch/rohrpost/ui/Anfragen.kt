package de.m3n5ch.rohrpost.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.m3n5ch.rohrpost.Anfragezeile
import de.m3n5ch.rohrpost.R
import de.m3n5ch.rohrpost.kern.Anfrageeintrag
import de.m3n5ch.rohrpost.kern.Anfragestand
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Paket „Anfragen-Übersicht“: Inhalt des Reiters „Anfragen“, nur auf dem Handy, das einladen darf. Oben die offenen
 * [anfragen] mit „Freigeben“ und „Ablehnen“, darunter der [verlauf] aller übrigen mit ihrem Stand.
 */
@Composable
fun AnfragenListe(
    anfragen: List<Anfragezeile>,
    verlauf: List<Anfrageeintrag>,
    freigeben: (Long) -> Unit,
    ablehnen: (Long) -> Unit,
    modifier: Modifier = Modifier,
    /** Seit 0.47: das Mitmach-Wort, `null` ohne Wort, und wie man es ändert (`true`, wenn es geklappt hat). */
    mitmachWort: String? = null,
    mitmachWortSetzen: (suspend (String) -> Boolean)? = null,
) {
    val f = LocalFarben.current
    // Ohne Netz kennt das Handy offene Anfragen nur aus dem Verlauf: Die stehen dann ohne Knöpfe bei „Bisher“.
    val karten = anfragen.map { it.nummer }.toSet()
    val bisher = verlauf.filter { it.stand != Anfragestand.OFFEN || it.nummer !in karten }
    LazyColumn(modifier) {
        if (mitmachWortSetzen != null) item(key = "wort") { WortKarte(mitmachWort, mitmachWortSetzen) }
        if (anfragen.isEmpty() && bisher.isEmpty()) {
            item {
                Szene(R.drawable.bild_keine_anfragen, 120.dp, Modifier.padding(top = 24.dp))
                Text(
                    stringResource(R.string.anfragen_leer),
                    Modifier.fillMaxWidth().padding(24.dp),
                    style = MaterialTheme.typography.bodyLarge,
                    color = f.leise,
                    textAlign = TextAlign.Center,
                )
            }
        }
        if (anfragen.isNotEmpty()) {
            item { Abschnitt(stringResource(R.string.anfragen_offen)) }
            items(anfragen.size, key = { "offen-" + anfragen[it].nummer }) { i -> Anfragekarte(anfragen[i], freigeben, ablehnen) }
        }
        if (bisher.isNotEmpty()) {
            item { Abschnitt(stringResource(R.string.anfragen_bisher)) }
            items(bisher.size, key = { "bisher-" + bisher[it].nummer }) { i ->
                Verlaufszeile(bisher[i])
                HorizontalDivider(color = f.linie)
            }
        }
    }
}

/**
 * Seit 0.47: Das Mitmach-Wort. Wer mitmachen will, braucht es, sonst nimmt der Server die Anfrage nicht an (Befund
 * vom 14.12.2026: Googles Prüfroboter schickte Anfragen). Leer speichern nimmt das Wort weg.
 */
@Composable
private fun WortKarte(wort: String?, setzen: suspend (String) -> Boolean) {
    val f = LocalFarben.current
    // Nur `remember`: Eingaben kommen nicht in den gespeicherten Zustand der Oberfläche (docs/ARCHITEKTUR.md).
    var eingabe by remember(wort) { mutableStateOf(wort.orEmpty()) }
    var laeuft by remember { mutableStateOf(false) }
    var fehler by remember { mutableStateOf(false) }
    val bereich = rememberCoroutineScope()
    Abschnitt(stringResource(R.string.mitmachwort_titel))
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            if (wort == null) stringResource(R.string.mitmachwort_ohne) else stringResource(R.string.mitmachwort_mit),
            style = MaterialTheme.typography.bodyMedium,
            color = if (wort == null) f.koralle else f.leise,
        )
        Feld(eingabe, { if (it.encodeToByteArray().size <= 64) { eingabe = it; fehler = false } }, stringResource(R.string.mitmachwort_feld), woerter = false)
        if (fehler) Hinweis(Hinweisart.FEHLER, stringResource(R.string.mitmachwort_fehler))
        val neu = eingabe.trim()
        if (neu != wort.orEmpty() && !laeuft) {
            Hauptknopf(stringResource(if (neu.isEmpty()) R.string.mitmachwort_entfernen else R.string.mitmachwort_speichern)) {
                laeuft = true
                bereich.launch {
                    fehler = !setzen(neu)
                    laeuft = false
                }
            }
        }
    }
    HorizontalDivider(color = f.linie)
}

@Composable
private fun Abschnitt(text: String) {
    Text(
        text.uppercase(Locale.GERMAN),
        Modifier.padding(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 4.dp),
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.Bold,
        color = LocalFarben.current.leise,
    )
}

@Composable
private fun Verlaufszeile(e: Anfrageeintrag) {
    val f = LocalFarben.current
    val name = e.name.ifBlank { stringResource(R.string.ohne_namen) }
    val wann = anfrageZeit(e.seit)
    val (text, farbe) = when (e.stand) {
        Anfragestand.FREIGEGEBEN -> stringResource(R.string.anfrage_stand_freigegeben, wann) to f.tinte
        Anfragestand.NICHT_EINGERICHTET -> stringResource(R.string.anfrage_stand_nicht_eingerichtet, wann) to f.koralle
        Anfragestand.DABEI -> stringResource(R.string.anfrage_stand_dabei, wann) to f.blau
        Anfragestand.ABGELEHNT -> stringResource(R.string.anfrage_stand_abgelehnt, wann) to f.leise
        Anfragestand.ABGELAUFEN -> stringResource(R.string.anfrage_stand_abgelaufen, wann) to f.leise
        Anfragestand.VERSCHWUNDEN -> stringResource(R.string.anfrage_stand_verschwunden) to f.leise
        Anfragestand.OFFEN -> stringResource(R.string.anfrage_stand_offen) to f.leise
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Bildchen(name, groesse = 52.dp, farbe = if (e.stand == Anfragestand.DABEI || e.stand == Anfragestand.FREIGEGEBEN) null else f.leise)
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.titleMedium, fontSize = 19.sp, color = f.tinte, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (e.email.isNotBlank()) {
                Text(e.email, style = MaterialTheme.typography.bodySmall, color = f.leise, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(text, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, color = farbe)
        }
    }
}

private val uhrzeit = DateTimeFormatter.ofPattern("H:mm", Locale.GERMAN)
private val tagMonat = DateTimeFormatter.ofPattern("d.M.", Locale.GERMAN)
private val tagMonatJahr = DateTimeFormatter.ofPattern("d.M.yyyy", Locale.GERMAN)

/** „heute 5:20“, „gestern 5:20“, „12.12.“ oder mit Jahr, je nach Abstand. */
@Composable
internal fun anfrageZeit(ms: Long): String {
    val zone = ZoneId.systemDefault()
    val zeit = Instant.ofEpochMilli(ms).atZone(zone)
    val heute = LocalDate.now(zone)
    return when (zeit.toLocalDate()) {
        heute -> stringResource(R.string.anfrage_heute, zeit.format(uhrzeit))
        heute.minusDays(1) -> stringResource(R.string.anfrage_gestern, zeit.format(uhrzeit))
        else -> if (zeit.year == heute.year) zeit.format(tagMonat) else zeit.format(tagMonatJahr)
    }
}
