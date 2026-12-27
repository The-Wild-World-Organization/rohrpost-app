package de.m3n5ch.rohrpost.ui

import androidx.compose.foundation.background
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.m3n5ch.rohrpost.R
import de.m3n5ch.rohrpost.datei.Datei
import de.m3n5ch.rohrpost.kern.Anhangsstand

/** Was die Blase einer Datei braucht (seit M6d). Ohne Gerät (Vorschaubilder) passiert nichts. */
class Dateiwege(
    /** Die Datei hinter der Blase ablegen: öffnet den Dateidialog von Android. */
    val speichern: (schluessel: String, name: String, art: String) -> Unit = { _, _, _ -> },
    val laden: (String) -> Unit = {},
    /**
     * Seit dem Paket „Bilder und Videos im Chat“: Vorschau einer Bild- oder Videodatei (erstes Bild), oder `null`,
     * wenn sie sich nicht als Bild lesen lässt. Nur im Arbeitsspeicher, wie die Vorschau der Fotos.
     */
    val vorschau: suspend (schluessel: String, art: String) -> ImageBitmap? = { _, _ -> null },
    /** Eine Bilddatei groß zeigen (wie ein Foto). */
    val zeigen: (String) -> Unit = {},
    /** Seit dem Paket „Teilen“: den Anhang hinter der Blase an eine andere App geben. */
    val teilen: (String) -> Unit = {},
)

/** Bilddateien bis zu dieser Größe zeigt der Chat als Vorschau (größere entschlüsselt er dafür nicht ganz). */
const val DATEI_BILD_MAX = 20L * 1024 * 1024

/** Videodateien bis zu dieser Größe zeigen ihr erstes Bild. */
const val DATEI_VIDEO_MAX = 50L * 1024 * 1024

/** Ob der Chat über einer Datei eine Vorschau zeigt: Bild oder Video laut Absender, nicht zu groß. Geprüft wird beim Lesen. */
fun dateiMitVorschau(mime: String?, groesse: Long): Boolean = when {
    mime == null -> false
    mime.startsWith("image/") -> groesse in 1..DATEI_BILD_MAX
    mime.startsWith("video/") -> groesse in 1..DATEI_VIDEO_MAX
    else -> false
}

/**
 * Seit dem Paket „Bilder und Videos im Chat“: Über einer Bild- oder Videodatei ihr Bild, darunter die Dateikachel
 * wie bisher. Ein Tipp aufs Bild zeigt eine Bilddatei groß, Videos speichert die Kachel. Lässt sich die Datei nicht
 * als Bild lesen, bleibt nur die Kachel. Kein neuer Inhaltstyp: Das geht mit Dateien jeder App-Fassung.
 */
@Composable
fun DateiMitVorschau(b: Blase, wege: Dateiwege, farbe: Color) {
    val stand = b.anhang ?: Anhangsstand.WARTET
    val art = b.mime
    var bild by remember(b.schluessel, stand) { mutableStateOf<ImageBitmap?>(null) }
    if (stand == Anhangsstand.DA && art != null && dateiMitVorschau(art, b.groesse)) {
        LaunchedEffect(b.schluessel, stand) { bild = wege.vorschau(b.schluessel, art) }
    }
    Column(Modifier.width(260.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        bild?.let { geladen ->
            val bilddatei = art?.startsWith("image/") == true
            val beschreibung = stringResource(R.string.foto_vergroessern)
            Image(
                geladen,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.width(260.dp).aspectRatio((geladen.width.toFloat() / geladen.height).coerceIn(0.6f, 1.8f))
                    .clip(RoundedCornerShape(Rundung.mittel))
                    .then(
                        if (bilddatei) {
                            Modifier.clickable(role = Role.Image, onClickLabel = beschreibung) { wege.zeigen(b.schluessel) }
                                .semantics { contentDescription = beschreibung }
                        } else {
                            Modifier
                        },
                    ),
            )
        }
        DateiInhalt(b, wege, farbe)
    }
}

/** Blatt mit Eselsohr aus dem Symbol-Set, im Verlauf, wenn nichts anderes gesagt ist. */
@Composable
fun Dateizeichen(farbe: Color = VERLAUF, groesse: Dp = 28.dp) = Zeichen(Symbolform.DATEI, farbe, groesse)

/**
 * Eine Datei in der Blase: Zeichen, Name und Größe, darunter was ein Tipp tut. Liegt sie auf dem Handy, öffnet
 * ein Tipp den Dateidialog zum Speichern. Große Dateien kommen erst auf Tipp (mobile Daten).
 */
@Composable
fun DateiInhalt(b: Blase, wege: Dateiwege, farbe: Color) {
    val f = LocalFarben.current
    val stand = b.anhang ?: Anhangsstand.WARTET
    val name = Datei.name(b.name) ?: Datei.OHNE_NAMEN
    val groesse = Datei.groesse(b.groesse)
    val (unten, tippen) = when (stand) {
        Anhangsstand.DA -> stringResource(R.string.datei_tippen_speichern) to { wege.speichern(b.schluessel, name, Datei.art(b.mime)) }
        Anhangsstand.WARTET -> stringResource(R.string.datei_laedt) to null
        Anhangsstand.ANTIPPEN -> stringResource(R.string.datei_antippen) to { wege.laden(b.schluessel) }
        Anhangsstand.KAPUTT -> stringResource(R.string.datei_kaputt) to null
        else -> stringResource(R.string.datei_abgelaufen) to null
    }
    val beschreibung = if (stand == Anhangsstand.DA) stringResource(R.string.datei_speichern, name, groesse) else "$name, $groesse. $unten"
    Row(
        Modifier.width(260.dp).clip(RoundedCornerShape(Rundung.mittel))
            .background(f.grund.copy(alpha = 0.55f))
            .then(if (tippen != null) Modifier.clickable(role = Role.Button, onClick = tippen) else Modifier)
            .semantics(mergeDescendants = true) { contentDescription = beschreibung }
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Dateizeichen(groesse = 36.dp)
        Column(Modifier.weight(1f)) {
            Text(name, color = farbe, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.MiddleEllipsis)
            Text(groesse, color = farbe.copy(alpha = 0.75f), style = MaterialTheme.typography.bodyMedium)
            Text(
                unten,
                color = if (tippen != null) f.blau else farbe.copy(alpha = 0.75f),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (tippen != null) FontWeight.Bold else FontWeight.Normal,
                fontStyle = if (tippen != null) FontStyle.Normal else FontStyle.Italic,
            )
        }
    }
}

/** Eine Zeile der Vorschau vor dem Senden: was hinausgeht, ohne es zu öffnen. */
class Vorschauzeile(val name: String, val groesse: Long?, val foto: Boolean) {
    val zuGross: Boolean get() = !foto && (groesse ?: 0) > de.m3n5ch.rohrpost.kern.Brieftraeger.SENDEN_MAX

    override fun toString(): String = "Vorschauzeile"
}

/**
 * Vor dem Senden von Dateien oder einem geteilten Text: „An Mia schicken?“, darunter genau das, was hinausgeht,
 * und zwei Knöpfe. Erst „Senden“ schickt, nichts geht von selbst hinaus.
 */
@Composable
fun DateiVorschauAnsicht(
    name: String,
    zeilen: List<Vorschauzeile>,
    text: String?,
    laeuft: Boolean,
    fehler: Dateihinweis?,
    senden: () -> Unit,
    abbrechen: () -> Unit,
) {
    val f = LocalFarben.current
    val anzeigename = name.ifBlank { stringResource(R.string.ohne_namen) }
    val textZuLang = text != null && text.encodeToByteArray().size > de.m3n5ch.rohrpost.kern.Inhalt.MAX_TEXT
    val schickbar = zeilen.filterNot { it.zuGross }
    Column(Modifier.fillMaxSize().background(f.grund)) {
        Kopfzeile(stringResource(R.string.datei_an, anzeigename))
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (text != null) {
                item {
                    Text(
                        text,
                        color = f.tinte,
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 12,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 16.dp).fillMaxWidth().clip(RoundedCornerShape(Rundung.gross))
                            .background(f.bernsteinHell).padding(16.dp),
                    )
                }
                if (textZuLang) item { Hinweis(Hinweisart.ACHTUNG, stringResource(R.string.datei_text_zu_lang)) }
            }
            items(zeilen.size) { i ->
                val z = zeilen[i]
                Row(
                    Modifier.padding(top = if (i == 0) 16.dp else 0.dp).fillMaxWidth().clip(RoundedCornerShape(Rundung.gross))
                        .background(f.karte).border(1.dp, f.linie, RoundedCornerShape(Rundung.gross)).padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    if (z.foto) Kamerazeichen(groesse = 36.dp) else Dateizeichen(groesse = 36.dp)
                    Column(Modifier.weight(1f)) {
                        Text(z.name, color = f.tinte, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.MiddleEllipsis)
                        Text(
                            when {
                                z.zuGross -> stringResource(R.string.datei_zu_gross)
                                z.foto -> stringResource(R.string.foto)
                                z.groesse != null -> Datei.groesse(z.groesse)
                                else -> stringResource(R.string.teilen_unbekannt)
                            },
                            color = if (z.zuGross) f.koralle else f.leise,
                            fontWeight = if (z.zuGross) FontWeight.Bold else FontWeight.Normal,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
            if (fehler != null) item { Box(Modifier.padding(top = 6.dp)) { Hinweis(Hinweisart.FEHLER, stringResource(dateihinweisText(fehler))) } }
        }
        Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Nebenknopf(stringResource(R.string.abbrechen), Modifier.weight(1f), onClick = abbrechen)
            Hauptknopf(
                stringResource(if (laeuft) R.string.einen_moment else R.string.senden),
                Modifier.weight(1.4f),
                aktiv = !laeuft && !textZuLang && (schickbar.isNotEmpty() || (text != null && zeilen.isEmpty())),
                onClick = senden,
            )
        }
    }
}

/** Nach „Teilen“ bei mehreren Gesprächen: an wen? Eine große Zeile je Mensch, wie die Liste. */
@Composable
fun EmpfaengerAnsicht(gespraeche: List<Gespraechszeile>, waehlen: (String) -> Unit, abbrechen: () -> Unit) {
    val f = LocalFarben.current
    Column(Modifier.fillMaxSize().background(f.grund)) {
        Kopfzeile(stringResource(R.string.an_wen))
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            items(gespraeche.size, key = { gespraeche[it].konto }) { i ->
                val g = gespraeche[i]
                val name = g.name.ifBlank { stringResource(R.string.ohne_namen) }
                Row(
                    Modifier.fillMaxWidth().clickable(role = Role.Button) { waehlen(g.konto) }.padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Bildchen(name, groesse = 60.dp)
                    Text(name, style = MaterialTheme.typography.titleLarge, fontSize = 22.sp, color = f.tinte, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Box(Modifier.fillMaxWidth().padding(14.dp)) { Nebenknopf(stringResource(R.string.abbrechen), onClick = abbrechen) }
    }
}

/** Der Satz zu einem [Dateihinweis]. */
fun dateihinweisText(h: Dateihinweis): Int = when (h) {
    Dateihinweis.ZU_GROSS -> R.string.datei_zu_gross
    Dateihinweis.NICHT_LESBAR -> R.string.datei_nicht_lesbar
    Dateihinweis.GESPEICHERT -> R.string.datei_gespeichert
    Dateihinweis.NICHT_GESPEICHERT -> R.string.datei_nicht_gespeichert
}
