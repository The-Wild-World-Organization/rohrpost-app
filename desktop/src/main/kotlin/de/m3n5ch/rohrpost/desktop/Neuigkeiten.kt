package de.m3n5ch.rohrpost.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.m3n5ch.rohrpost.gestaltung.PcMasse
import de.m3n5ch.rohrpost.gestaltung.Projektfarben
import de.m3n5ch.rohrpost.gestaltung.Symbolform
import de.m3n5ch.rohrpost.kern.Ablage
import de.m3n5ch.rohrpost.kern.Feedeintrag
import de.m3n5ch.rohrpost.kern.Neuigkeiten
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Die Neuigkeiten der Projekte (öffentlicher Text vom eigenen Server, wie am Handy). [laden] fragt nur, solange der
 * Reiter eingeschaltet ist. Nur die Nummer der neuesten gesehenen liegt in der Ablage, der Text nirgends.
 */
internal class Feedstand(
    private val ablage: Ablage,
    private val e: Einstellungen,
    private val log: (String, Any?) -> Unit = { _, _ -> },
    private val holen: () -> Neuigkeiten,
) {
    var inhalt by mutableStateOf<Neuigkeiten?>(null)
        private set
    var laedt by mutableStateOf(false)
        private set
    var fehler by mutableStateOf(false)
        private set
    private var gelesenBis by mutableLongStateOf(gelesen() ?: 0L)
    private val laeuft = AtomicBoolean()

    @Volatile private var fehlversuche = 0

    /** Bis zum nächsten Holen: stündlich, nach einem Fehler schon nach 1, 2, 4 … Minuten (etwa Autostart vor dem WLAN). */
    val pauseMs: Long get() = if (fehlversuche == 0) TAKT_MS else minOf(TAKT_MS, 60_000L shl minOf(fehlversuche - 1, 6))

    /** Noch nicht gesehene Einträge der sichtbaren Projekte, für die Zahl in der Leiste. */
    val ungelesen: Int get() = inhalt?.eintraege.orEmpty().count { it.nummer > gelesenBis && it.projekt !in e.ausgeblendet }

    private fun gelesen(): Long? = ablage.lesen(Einstellungen.NEUIGKEITEN_GELESEN)?.decodeToString()?.toLongOrNull()

    /** Blockiert, gehört in den Hintergrund. */
    fun laden() {
        if (!e.neuigkeiten || !laeuft.compareAndSet(false, true)) return
        laedt = true
        try {
            val neu = holen()
            // Inzwischen ausgeschaltet: nichts behalten.
            if (!e.neuigkeiten) return
            // Beim ersten Mal ist nichts neu.
            if (gelesen() == null) merken(neu.eintraege.maxOfOrNull { it.nummer } ?: 0L)
            inhalt = neu
            fehler = false
            fehlversuche = 0
        } catch (f: Exception) {
            fehler = true
            fehlversuche++
            log("NEUIGKEITEN_FEHLER", f.javaClass.simpleName)
        } finally {
            laedt = false
            laeuft.set(false)
        }
    }

    /** Alles bis zur neuesten geholten ist gesehen (der Reiter ist offen). */
    fun gesehen() {
        val neueste = inhalt?.eintraege?.maxOfOrNull { it.nummer } ?: return
        if (e.neuigkeiten && neueste > gelesenBis) merken(neueste)
    }

    fun vergessen() {
        inhalt = null
        fehler = false
    }

    private fun merken(nummer: Long) {
        gelesenBis = nummer
        try {
            ablage.schreiben(Einstellungen.NEUIGKEITEN_GELESEN, nummer.toString().encodeToByteArray())
        } catch (f: Exception) {
            log("NEUIGKEITEN_MERKEN_FEHLER", f.javaClass.simpleName)
        }
    }

    private companion object {
        const val TAKT_MS = 60 * 60_000L
    }
}

private val UHRZEIT = DateTimeFormatter.ofPattern("HH:mm")
private val TAG = DateTimeFormatter.ofPattern("dd.MM.")
private val TAG_JAHR = DateTimeFormatter.ofPattern("dd.MM.yyyy")

/** „heute 10:12“, „gestern 18:00“, sonst der Tag. Unlesbares ergibt nichts. */
internal fun feedzeit(iso: String, jetzt: Instant = Instant.now(), zone: ZoneId = ZoneId.of("Europe/Berlin")): String {
    val zeit = try {
        Instant.parse(iso).atZone(zone)
    } catch (_: DateTimeParseException) {
        return ""
    }
    val heute = LocalDate.ofInstant(jetzt, zone)
    return when (zeit.toLocalDate()) {
        heute -> "heute " + UHRZEIT.format(zeit)
        heute.minusDays(1) -> "gestern " + UHRZEIT.format(zeit)
        else -> (if (zeit.year == heute.year) TAG else TAG_JAHR).format(zeit)
    }
}

/** Höhe des Textes einer Kachel im Ruhezustand, alle sind gleich hoch (wie am Handy). */
private val KACHELTEXT = 104.dp

/** Der Reiter „Neuigkeiten“: oben der Filter, darunter Kacheln mit Kopf in der Farbe des Projekts, wie am Handy. */
@Composable
internal fun NeuigkeitenAnsicht(inhalt: Neuigkeiten?, ausgeblendet: Set<String>, laedt: Boolean, fehler: Boolean, nochmal: () -> Unit) {
    val f = LocalFarben.current
    var wahl by remember { mutableStateOf(emptySet<String>()) }
    val eintraege = inhalt?.eintraege.orEmpty()
    val sichtbar = inhalt?.projekte.orEmpty().filter { it !in ausgeblendet }
    val gewaehlt = wahl.filter { it in sichtbar }.toSet()
    val farben = remember(inhalt) { Projektfarben.verteilen(inhalt?.projekte.orEmpty() + eintraege.map { it.projekt }) }
    val gezeigt = eintraege.filter { it.projekt !in ausgeblendet && (gewaehlt.isEmpty() || it.projekt in gewaehlt) }
    LazyColumn(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, contentPadding = PaddingValues(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item(key = "kopf") {
            Row(Modifier.widthIn(max = PcMasse.INHALT_MAX.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Neuigkeiten", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
                if (sichtbar.isNotEmpty()) Projektwahl(sichtbar, gewaehlt) { wahl = it }
            }
        }
        if (gezeigt.isEmpty()) item(key = "leer") {
            Column(Modifier.widthIn(max = PcMasse.INHALT_MAX.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when {
                    fehler && eintraege.isEmpty() -> {
                        Hinweis("Die Neuigkeiten sind gerade nicht angekommen. Ist das Internet da?", warnung = true)
                        Nebenknopf("Nochmal versuchen", Symbolform.UMDREHEN, nochmal)
                    }
                    laedt || inhalt == null -> Text("Einen Moment …", style = MaterialTheme.typography.bodyLarge, color = f.leise)
                    else -> Text("Noch keine Neuigkeiten.", style = MaterialTheme.typography.bodyLarge, color = f.leise)
                }
            }
        }
        items(gezeigt, key = { it.nummer }) { Kachel(it, Color(farben.getValue(it.projekt))) }
    }
}

@Composable
private fun Projektwahl(projekte: List<String>, gewaehlt: Set<String>, aendern: (Set<String>) -> Unit) {
    var offen by remember { mutableStateOf(false) }
    val titel = when (gewaehlt.size) {
        0 -> "Alle Projekte"
        1 -> gewaehlt.first()
        else -> "${gewaehlt.size} Projekte"
    }
    Box {
        Nebenknopf(titel, Symbolform.LUPE) { offen = true }
        DropdownMenu(offen, { offen = false }, Modifier.widthIn(min = 220.dp)) {
            DropdownMenuItem(text = { Text("Alle Projekte") }, trailingIcon = { Checkbox(gewaehlt.isEmpty(), null) }, onClick = { aendern(emptySet()) })
            for (p in projekte) {
                val an = p in gewaehlt
                DropdownMenuItem(text = { Text(p) }, trailingIcon = { Checkbox(an, null) }, onClick = { aendern(if (an) gewaehlt - p else gewaehlt + p) })
            }
        }
    }
}

@Composable
private fun Kachel(e: Feedeintrag, kopf: Color) {
    val f = LocalFarben.current
    val form = RoundedCornerShape(Rundung.mittel)
    var auf by remember(e.nummer) { mutableStateOf(false) }
    var voll by remember(e.nummer) { mutableIntStateOf(0) }
    val ueberlauf = voll > with(LocalDensity.current) { KACHELTEXT.roundToPx() }
    val punkte = e.neu.map { Triple(Festfarben.punktNeu, "Neu", it) } +
        e.behoben.map { Triple(f.koralle, "Repariert", it) } + e.besser.map { Triple(f.bernstein, "Anders", it) }
    Column(Modifier.widthIn(max = PcMasse.INHALT_MAX.dp).fillMaxWidth().clip(form).background(f.karte).border(1.dp, f.linie, form)) {
        Row(Modifier.fillMaxWidth().background(kopf).padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${e.projekt} ${e.version}", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = Festfarben.weiss, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(feedzeit(e.zeit), style = MaterialTheme.typography.labelMedium, color = Festfarben.weiss)
        }
        Box(Modifier.fillMaxWidth().then(if (auf) Modifier else Modifier.height(KACHELTEXT)).clipToBounds()) {
            Column(
                Modifier.fillMaxWidth().wrapContentHeight(Alignment.Top, unbounded = true).onSizeChanged { voll = it.height }.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                if (e.titel.isNotBlank()) Text(e.titel, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
                for ((farbe, art, text) in punkte) Row {
                    Box(Modifier.padding(top = 6.dp, end = 10.dp).size(9.dp).clip(CircleShape).background(farbe).semantics { contentDescription = art })
                    Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                }
            }
            if (!auf && ueberlauf) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(28.dp).background(Brush.verticalGradient(listOf(Color.Transparent, f.karte))))
        }
        // Die Zeile bleibt immer stehen, damit kurze und lange Kacheln gleich hoch sind.
        Box(Modifier.fillMaxWidth().height(32.dp), contentAlignment = Alignment.Center) {
            if (ueberlauf || auf) {
                val t = if (auf) "Weniger" else "Mehr"
                Text(t, Modifier.clip(RoundedCornerShape(Rundung.klein)).klickbar(t) { auf = !auf }.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.labelLarge, color = f.blau)
            }
        }
    }
}
