package de.m3n5ch.rohrpost.desktop.sprache

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import de.m3n5ch.rohrpost.desktop.LocalFarben
import de.m3n5ch.rohrpost.desktop.Sendeknopf
import de.m3n5ch.rohrpost.desktop.Symbolknopf
import de.m3n5ch.rohrpost.desktop.Zeichen
import de.m3n5ch.rohrpost.desktop.logbuch
import de.m3n5ch.rohrpost.desktop.sprachmodell.Abschriftzeile
import de.m3n5ch.rohrpost.gestaltung.Symbolform
import de.m3n5ch.rohrpost.kern.Briefdienst
import de.m3n5ch.rohrpost.kern.Nachricht
import de.m3n5ch.rohrpost.kern.Nachrichtenkennung
import de.m3n5ch.rohrpost.kern.Richtung
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.util.concurrent.Executor

/** Der eine Abspieler dieses PCs, mit Log. */
internal val abspieler: Abspieler by lazy {
    logbuch.schreiben("SPRACHE_AAC_KORRIGIERT", Adts.korrigiert)
    Abspieler(log = { name, wert -> logbuch.schreiben(name, wert) })
}

/** Länge zum Lesen, etwa `0:07` oder `12:05`, wie am Handy. */
internal fun dauer(ms: Long): String {
    val s = ms.coerceAtLeast(0) / 1000
    return "${s / 60}:${(s % 60).toString().padStart(2, '0')}"
}

/** Schlüssel einer Nachricht im [abspieler]. */
internal fun sprachschluessel(n: Nachricht): String = n.gespraech + "/" + n.kennung

/**
 * Abspielen einer Sprachnachricht: Knopf, Regler und Zeit. Der Ton wird erst beim Drücken entschlüsselt und
 * dekodiert und liegt nur im Arbeitsspeicher. Eingehende gelten als angehört, sobald Ton herauskommt.
 */
@Composable
internal fun Sprachnachricht(b: Briefdienst, n: Nachricht) {
    val schluessel = sprachschluessel(n)
    val w by abspieler.stand.collectAsState()
    val meine = w.schluessel == schluessel
    var laedt by remember(schluessel) { mutableStateOf(false) }
    var kaputt by remember(schluessel) { mutableStateOf(false) }
    val laenge = if (meine && w.dauerMs > 0) w.dauerMs else n.anhang?.dauerMs ?: 0
    var start by remember(schluessel) { mutableStateOf(false) }
    LaunchedEffect(start) {
        if (!start) return@LaunchedEffect
        start = false
        laedt = true
        val ton = withContext(Dispatchers.IO) {
            try {
                val bytes = b.anhangBytes(n.gespraech, n.kennung)
                try {
                    Ton.aus(bytes)
                } finally {
                    bytes.fill(0)
                }
            } catch (fehler: Exception) {
                logbuch.fehler("SPRACHE_DEKODIEREN_FEHLER", fehler)
                null
            }
        }
        laedt = false
        if (ton == null) {
            kaputt = true
        } else {
            val eingehend = n.richtung == Richtung.EIN
            abspieler.spielen(schluessel, ton) {
                if (eingehend) angehoertMelden(b, n.gespraech, n.kennung)
            }
        }
    }
    val f = LocalFarben.current
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        when {
            meine && w.spielt -> Symbolknopf(Symbolform.PAUSE, "Anhalten", f.blau) { abspieler.anhalten() }
            meine -> Symbolknopf(Symbolform.ABSPIELEN, "Weiter abspielen", f.blau) { abspieler.fortsetzen() }
            laedt -> Symbolknopf(Symbolform.UHR, "Lädt", f.leise) {}
            else -> Symbolknopf(Symbolform.ABSPIELEN, "Sprachnachricht abspielen", f.blau) { start = true }
        }
        Slider(
            value = if (meine && laenge > 0) (w.positionMs.toFloat() / laenge).coerceIn(0f, 1f) else 0f,
            onValueChange = { if (meine && laenge > 0) abspieler.springen((it * laenge).toLong()) },
            enabled = meine,
            modifier = Modifier.width(200.dp),
        )
        Text(if (meine) "${dauer(w.positionMs)} / ${dauer(laenge)}" else dauer(laenge), style = MaterialTheme.typography.labelMedium, color = f.leise)
    }
    if (kaputt || (meine && w.fehler)) {
        Text(if (kaputt) "Lässt sich nicht abspielen." else "Kein Lautsprecher gefunden.", style = MaterialTheme.typography.bodySmall, color = f.koralle)
    }
    Abschriftzeile(n)
}

private val melder: Executor = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "Angehört").apply { isDaemon = true } }

private fun angehoertMelden(b: Briefdienst, konto: String, kennung: Nachrichtenkennung) = melder.execute {
    try {
        b.angehoert(konto, kennung)
    } catch (fehler: Exception) {
        logbuch.fehler("SPRACHE_ANGEHOERT_FEHLER", fehler)
    }
}

/**
 * Knopf „Sprachnachricht“ neben dem Eingabefeld. Ein Klick nimmt auf, dann zeigen Zeit und Pegel, dass das Mikrofon
 * hört, „Senden“ schickt sie, „Verwerfen“ vergisst sie. Nach 15 Minuten geht sie von selbst hinaus, wie am Handy.
 * [antwortAuf] ist die Nachricht, auf die sie antwortet, [gesendet] kommt danach (etwa um die Antwort zu leeren), [nimmtAuf] sagt,
 * ob gerade aufgenommen wird (dann gibt es kein Diktat, beide brauchen das Mikrofon). Während eines Diktats ist der Knopf
 * [verborgen], nicht weg: Ein Hinweis zur letzten Sprachnachricht (etwa „ließ sich nicht senden“) bleibt zu sehen.
 */
@Composable
internal fun Sprachknopf(b: Briefdienst, ziel: String, antwortAuf: Nachricht?, sender: Executor, verborgen: Boolean = false, nimmtAuf: (Boolean) -> Unit = {}, gesendet: () -> Unit) {
    var aufnahme by remember(ziel) { mutableStateOf<Aufnahme?>(null) }
    var pegel by remember { mutableFloatStateOf(0f) }
    var zeit by remember { mutableLongStateOf(0L) }
    var hinweis by remember(ziel) { mutableStateOf("") }

    fun absenden(a: Aufnahme) {
        aufnahme = null
        val auf = antwortAuf?.kennung
        gesendet()
        sender.execute {
            val e = a.beenden()
            if (e == null) {
                hinweis = when (a.grund) {
                    Aufnahme.Grund.KEIN_MIKROFON -> "Kein Mikrofon gefunden. Bitte eins anschließen."
                    Aufnahme.Grund.ZU_KURZ -> "Zu kurz, nichts gesendet."
                    else -> "Die Aufnahme ging schief, nichts gesendet."
                }
                return@execute
            }
            try {
                b.anhangSenden(ziel, ByteArrayInputStream(e.datei), e.datei.size.toLong(), Opus.ART, null, e.dauerMs, antwortAuf = auf)
            } catch (fehler: Exception) {
                logbuch.fehler("SPRACHE_SENDEN_FEHLER", fehler)
                hinweis = "Die Sprachnachricht ließ sich nicht senden."
            } finally {
                e.datei.fill(0)
            }
        }
    }

    // Chat gewechselt oder Knopf verschwunden: Mikrofon zu, Aufnahme vergessen (AGENTS.md, Regel 5).
    DisposableEffect(ziel) { onDispose { aufnahme?.verwerfen(); nimmtAuf(false) } }
    // Fenster geschlossen, Rohrpost lebt im Infobereich weiter: Niemand sähe mehr, dass das Mikrofon offen ist.
    DisposableEffect(ziel) {
        val abmelden = Fensterschluss.hoeren { aufnahme?.verwerfen(); aufnahme = null }
        onDispose(abmelden)
    }
    val f = LocalFarben.current
    val a = aufnahme
    LaunchedEffect(a != null) { nimmtAuf(a != null) }
    if (a == null) {
        if (!verborgen) Symbolknopf(Symbolform.MIKROFON, if (hinweis.isEmpty()) "Sprachnachricht aufnehmen" else hinweis, if (hinweis.isEmpty()) f.leise else f.koralle) {
            hinweis = ""
            zeit = 0
            pegel = 0f
            lateinit var neu: Aufnahme
            neu = Aufnahme(
                pegel = { p, ms -> pegel = p; zeit = ms },
                voll = { if (aufnahme === neu) absenden(neu) },
                aufgegeben = {
                    if (aufnahme === neu) {
                        aufnahme = null
                        neu.verwerfen()
                        hinweis = if (neu.grund == Aufnahme.Grund.KEIN_MIKROFON) "Kein Mikrofon gefunden. Bitte eins anschließen." else "Das Mikrofon ist ausgefallen, nichts gesendet."
                    }
                },
                log = { name, wert -> logbuch.schreiben(name, wert) },
            )
            aufnahme = neu
            neu.starten()
        }
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Zeichen(Symbolform.MIKROFON, f.koralle)
            Text(dauer(zeit), style = MaterialTheme.typography.labelLarge, color = f.koralle)
            LinearProgressIndicator(progress = { pegel }, modifier = Modifier.width(80.dp), color = f.koralle, trackColor = f.linie)
            Symbolknopf(Symbolform.VERWERFEN, "Aufnahme verwerfen", f.leise) { aufnahme = null; a.verwerfen() }
            Sendeknopf(true, "Sprachnachricht senden") { absenden(a) }
        }
    }
    if (hinweis.isNotEmpty()) Text(hinweis, style = MaterialTheme.typography.bodySmall, color = f.koralle)
}
