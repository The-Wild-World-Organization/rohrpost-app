package de.m3n5ch.rohrpost.ui

import android.view.Surface
import androidx.camera.core.SurfaceRequest
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.m3n5ch.rohrpost.R
import de.m3n5ch.rohrpost.kern.Anhangsstand
import de.m3n5ch.rohrpost.sprache.Sprache

/** Was die Blasen und die Knöpfe rund um „Sprechen“ brauchen (seit M6c). Ohne Gerät (Vorschaubilder) tut nichts etwas. */
class Sprechwege(
    val erlaubt: () -> Boolean = { true },
    /** Fragt nach dem Mikrofon. */
    val erlauben: () -> Unit = {},
    /** Liefert, ob die Aufnahme wirklich begonnen hat. */
    val beginnen: () -> Boolean = { true },
    /** „Sprechen“ nur angetippt: zeigt, wie es geht. */
    val hochziehen: () -> Unit = {},
    /** „Stopp“: aus der Aufnahme wird die Vorschau. */
    val stoppen: () -> Unit = {},
    /** „Verwerfen“ während der Aufnahme. */
    val verwerfen: () -> Unit = {},
    /** „Löschen“ an der Vorschau. */
    val loeschen: () -> Unit = {},
    /** „Senden“ an der Vorschau. */
    val schicken: () -> Unit = {},
    val abspielen: (String) -> Unit = {},
    /** Seit dem Paket „Vorspulen“: Balken angetippt oder gezogen, springt an diese Stelle (Millisekunden). */
    val spulen: (String, Long) -> Unit = { _, _ -> },
    /** Seit dem Paket „Abschrift nachträglich“: „Abschreiben“ unter einer Sprachnachricht ohne Text. */
    val abschreiben: (String) -> Unit = {},
    val laden: (String) -> Unit = {},
    /** Unter diesem Schlüssel spielt die Vorschau in [Wiedergabestand]. */
    val vorschauSchluessel: String = "",
    /** Seit dem Paket „Videonotizen“: ob es den Knopf „Video“ gibt (ab Android 11). */
    val videoMoeglich: Boolean = false,
    /** Kamera und Mikrofon erlaubt. */
    val videoErlaubt: () -> Boolean = { true },
    /** Fragt nach Kamera und Mikrofon. */
    val videoErlauben: () -> Unit = {},
    /** Liefert, ob die Videonotiz wirklich begonnen hat. */
    val videoBeginnen: () -> Boolean = { true },
    /** „Video“ nur angetippt. */
    val videoHochziehen: () -> Unit = {},
    /** Das Bild der Kamera für den runden Sucher, solange eine Videonotiz läuft. */
    val videoFlaeche: () -> SurfaceRequest? = { null },
    /** Die runde Fläche unter einem Schlüssel ist da (neue) oder weg (`null`, dazu die verschwundene), dort spielt die Videonotiz. */
    val bildflaeche: (String, Surface?, Surface?) -> Unit = { _, _, _ -> },
    /** Das erste Bild der Videonotiz hinter einer Blase, geprüft entschlüsselt, sonst `null`. */
    val videobild: suspend (String) -> ImageBitmap? = { null },
    /** Wie [videobild], aber nur aus dem Arbeitsspeicher, ohne zu warten. */
    val videobildSofort: (String) -> ImageBitmap? = { null },
    /** Das erste Bild der Videonotiz in der Vorschau. */
    val vorschauBild: () -> ImageBitmap? = { null },
)

/**
 * „Sprechen“ (seit dem Paket „Sprachnachrichten überarbeiten“, seit dem Paket „Aufnahme erst nach Hochziehen“
 * wie in gängigen Messengern, Wunsch des Eigentümers vom 08.12.2026): Drücken allein nimmt nichts auf, erst wenn
 * der Finger vom Knopf ein Stück nach oben zieht ([HOCHZUG]), beginnt die Aufnahme. Solange er liegt, wandern
 * Mikrofon und Wort mit und der Knopf sagt „Hochziehen ↑“. Loslassen vor der Schwelle zeigt nur den Hinweis,
 * wie es geht. Nach dem Beginn beendet Loslassen nichts, die Aufnahme läuft bis „Stopp“ oder „Verwerfen“.
 * Gemessen wird über dem Fenster ([Hochzug]), so beginnt keine Aufnahme, nur weil sich die Ansicht unter dem
 * Finger verschiebt. Ohne Mikrofon fragt erst das Hochziehen danach. TalkBack tippt doppelt und meint es, dort
 * beginnt die Aufnahme sofort.
 */
@Composable
fun SprechKnopf(wege: Sprechwege, modifier: Modifier = Modifier, video: Boolean = false, schrift: TextUnit = 17.sp, flach: Boolean = false) {
    val f = LocalFarben.current
    val haptik = LocalHapticFeedback.current
    val aktuelleWege by rememberUpdatedState(wege)
    val beschreibung = stringResource(if (video) R.string.video_beschreibung else R.string.sprechen_beschreibung)
    val dichte = LocalDensity.current
    val schwelle = with(dichte) { HOCHZUG.toPx() }
    val hub = with(dichte) { 18.dp.toPx() }
    val zug = remember { Hochzug(schwelle) }
    zug.schwellePx = schwelle
    var gedrueckt by remember { mutableStateOf(false) }
    var anteil by remember { mutableFloatStateOf(0f) }
    // Oberkante des Knopfs im Fenster, frisch nach jedem Layout, auch während der Finger liegt.
    val oben = remember { floatArrayOf(0f) }
    fun beginnen() {
        val w = aktuelleWege
        if (video) {
            if (!w.videoErlaubt()) w.videoErlauben() else if (w.videoBeginnen()) haptik.performHapticFeedback(HapticFeedbackType.LongPress)
        } else if (!w.erlaubt()) {
            w.erlauben()
        } else {
            if (w.beginnen()) haptik.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }
    Knopfrahmen(
        modifier,
        flach,
        if (gedrueckt) lerp(f.blau, f.koralle, anteil) else f.linie,
        vorher = Modifier.onGloballyPositioned { oben[0] = it.positionInRoot().y },
        innen = Modifier
            // Wasserstand: Der Knopf füllt sich von unten, je weiter der Finger oben ist, und färbt sich dabei zur Aufnahmefarbe.
            .drawBehind {
                if (anteil > 0f) {
                    drawRect(
                        lerp(f.blau.copy(alpha = 0.22f), f.koralle.copy(alpha = 0.38f), anteil),
                        topLeft = Offset(0f, size.height * (1f - anteil)),
                        size = Size(size.width, size.height * anteil),
                    )
                }
            }
            .semantics {
                contentDescription = beschreibung
                role = Role.Button
                onClick { beginnen(); true }
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val erster = awaitFirstDown()
                    erster.consume()
                    zug.aufsetzen(oben[0] + erster.position.y)
                    gedrueckt = true
                    anteil = 0f
                    try {
                        while (true) {
                            val ereignis = awaitPointerEvent()
                            val finger = ereignis.changes.firstOrNull { it.id == erster.id } ?: break
                            finger.consume()
                            if (!finger.pressed) {
                                if (!zug.begonnen) {
                                    if (video) aktuelleWege.videoHochziehen() else aktuelleWege.hochziehen()
                                }
                                break
                            }
                            if (zug.ziehen(oben[0] + finger.position.y)) {
                                gedrueckt = false
                                beginnen()
                            }
                            // Nach dem Beginn bleibt nichts gefüllt, auch wenn der Finger noch liegt.
                            anteil = if (zug.begonnen) 0f else zug.anteil
                        }
                    } finally {
                        gedrueckt = false
                        anteil = 0f
                    }
                }
            },
    ) {
        // Zeichen und Wort wandern mit dem Finger, der Rahmen bleibt stehen.
        val wandern = Modifier.graphicsLayer { translationY = -anteil * hub }
        val groesse = if (flach) FLACH_ZEICHEN else 28.dp
        val inhalt: @Composable () -> Unit = {
            // Flach ist neben dem Zeichen wenig Platz: Solange der Finger liegt, steht dort nur „Hochziehen ↑“.
            if (!(flach && gedrueckt)) {
                if (video) Zeichen(Symbolform.VIDEO, VERLAUF, groesse) else Mikrofonzeichen(VERLAUF, groesse)
            }
            // „Hochziehen ↑“ ist länger als „Sprechen“, notfalls kleiner (vier Knöpfe nebeneinander).
            Knopfwort(
                stringResource(if (gedrueckt) R.string.sprechen_ziehen else if (video) R.string.video_knopf else R.string.sprechen),
                if (gedrueckt) lerp(f.blau, f.koralle, anteil) else f.tinte,
                schrift,
            )
        }
        if (flach) {
            Row(wandern, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) { inhalt() }
        } else {
            Column(wandern, horizontalAlignment = Alignment.CenterHorizontally) { inhalt() }
        }
    }
}

/** So weit muss der Finger auf „Sprechen“ nach oben, bevor die Aufnahme beginnt. */
val HOCHZUG: Dp = 56.dp

/** Steht während der Aufnahme an Stelle des Schreibfelds: roter Punkt, Länge, Lautstärke und was jetzt geht. */
@Composable
fun AufnahmeLeiste(stand: Aufnahmestand) {
    val f = LocalFarben.current
    val puls = rememberInfiniteTransition(label = "aufnahme")
    val sichtbar by puls.animateFloat(1f, 0.25f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "punkt")
    Column(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(Rundung.gross))
            .background(f.karte)
            .border(2.dp, f.koralle, RoundedCornerShape(Rundung.gross))
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(14.dp).alpha(sichtbar).clip(CircleShape).background(f.koralle))
            Text(Sprache.dauer(stand.ms), color = f.tinte, fontWeight = FontWeight.Bold, fontSize = 20.sp)
            Pegel(stand.pegel, Modifier.weight(1f))
        }
        Text(stringResource(R.string.sprechen_laeuft), color = f.leise, style = MaterialTheme.typography.bodyMedium)
    }
}

/** Steht nach „Stopp“ an Stelle des Schreibfelds: Anhören, Länge und Fortschritt, bevor etwas hinausgeht. */
@Composable
fun VorschauLeiste(vorschau: Sprachvorschau, wege: Sprechwege, wiedergabe: Wiedergabestand) {
    val f = LocalFarben.current
    val diese = wiedergabe.schluessel == wege.vorschauSchluessel
    val spielt = diese && wiedergabe.spielt
    val position = if (diese) wiedergabe.positionMs.coerceIn(0, maxOf(vorschau.dauerMs, 0)) else 0L
    var zieh by remember { mutableStateOf<Float?>(null) }
    val zeigt = zieh ?: if (vorschau.dauerMs > 0) position.toFloat() / vorschau.dauerMs else 0f
    val laenge = Sprache.dauer(vorschau.dauerMs)
    val beschreibung = if (spielt) stringResource(R.string.sprache_anhalten) else stringResource(R.string.sprache_abspielen, laenge)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(Rundung.gross))
            .background(f.karte)
            .border(2.dp, f.linie, RoundedCornerShape(Rundung.gross))
            .clickable(enabled = !vorschau.sendet, role = Role.Button, onClickLabel = beschreibung) { wege.abspielen(wege.vorschauSchluessel) }
            .semantics { contentDescription = beschreibung }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier.size(48.dp).clip(CircleShape).background(Brush.linearGradient(listOf(f.verlaufVon, f.verlaufBis))),
            contentAlignment = Alignment.Center,
        ) {
            Zeichen(if (spielt) Symbolform.PAUSE else Symbolform.ABSPIELEN, Color.White, 22.dp)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Spulbalken(zeigt, vorschau.dauerMs, { zieh = it }) { wege.spulen(wege.vorschauSchluessel, it) }
            val gezeigt = if (zieh != null) (zeigt * vorschau.dauerMs).toLong() else position
            val zeit = if (zieh != null || (diese && (spielt || position > 0))) "${Sprache.dauer(gezeigt)} / $laenge" else laenge
            Text(
                if (vorschau.sendet) stringResource(R.string.sprechen_wird_gesendet) else stringResource(R.string.sprechen_vorschau, zeit),
                color = f.tinte,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
            )
            if (wiedergabe.fehler == wege.vorschauSchluessel) {
                Text(stringResource(R.string.sprache_fehler), color = f.koralle, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

/**
 * Die zwei großen Knöpfe während der Aufnahme („Verwerfen“, „Stopp“) und an der Vorschau („Löschen“, „Senden“),
 * an der Stelle von „Foto“ und „Sprechen“. Der rechte, der weitermacht, ist gefüllt.
 */
@Composable
fun SprechKnoepfe(aufnahme: Boolean, sendet: Boolean, wege: Sprechwege, modifier: Modifier = Modifier) {
    val f = LocalFarben.current
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        GrosserKnopf(
            stringResource(if (aufnahme) R.string.sprechen_verwerfen_knopf else R.string.sprechen_loeschen),
            Modifier.weight(1f).alpha(if (sendet) 0.4f else 1f),
            onClick = { if (aufnahme) wege.verwerfen() else if (!sendet) wege.loeschen() },
        ) { Zeichen(Symbolform.VERWERFEN, f.koralle, 28.dp) }
        val rechts = stringResource(if (aufnahme) R.string.sprechen_stopp else R.string.senden)
        Column(
            Modifier.weight(1f)
                .alpha(if (sendet) 0.6f else 1f)
                .heightIn(min = 76.dp)
                .clip(RoundedCornerShape(Rundung.gross))
                .background(Brush.linearGradient(listOf(f.verlaufVon, f.verlaufBis)))
                .clickable(enabled = !sendet, role = Role.Button) { if (aufnahme) wege.stoppen() else wege.schicken() }
                .padding(vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Zeichen(if (aufnahme) Symbolform.STOPP else Symbolform.SENDEN, Color.White, 28.dp)
            Text(rechts, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp)
        }
    }
}

/** Lautstärke als Balken, damit man sieht, dass das Handy zuhört. */
@Composable
private fun Pegel(wert: Float, modifier: Modifier) {
    val f = LocalFarben.current
    Box(modifier.height(10.dp).clip(RoundedCornerShape(5.dp)).background(f.linie)) {
        Box(Modifier.fillMaxWidth(wert.coerceIn(0.03f, 1f)).height(10.dp).clip(RoundedCornerShape(5.dp)).background(f.blau))
    }
}

/** Die Sprachnachricht in einer Blase: Knopf zum Abspielen, Fortschritt und Länge, sonst ein Satz, was los ist. */
@Composable
fun SpracheInhalt(b: Blase, wege: Sprechwege, wiedergabe: Wiedergabestand) {
    val f = LocalFarben.current
    val stand = b.anhang ?: Anhangsstand.WARTET
    val farbe = if (b.eigen) f.aufBernsteinHell else f.tinte
    if (stand != Anhangsstand.DA) {
        val (text, tippen) = when (stand) {
            Anhangsstand.WARTET -> stringResource(R.string.sprache_laedt) to null
            Anhangsstand.ANTIPPEN -> stringResource(R.string.sprache_antippen) to { wege.laden(b.schluessel) }
            Anhangsstand.ABGELAUFEN -> stringResource(R.string.sprache_abgelaufen) to null
            else -> stringResource(R.string.sprache_kaputt) to null
        }
        Row(
            Modifier.width(240.dp).then(if (tippen != null) Modifier.clickable(role = Role.Button, onClick = tippen) else Modifier),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Mikrofonzeichen(f.leise, 32.dp)
            Text(text, color = f.leise, style = MaterialTheme.typography.bodyMedium, fontStyle = FontStyle.Italic)
        }
        return
    }
    val diese = wiedergabe.schluessel == b.schluessel
    val spielt = diese && wiedergabe.spielt
    val laedt = diese && wiedergabe.laedt
    val position = if (diese) wiedergabe.positionMs.coerceIn(0, maxOf(b.dauerMs, 0)) else 0L
    var zieh by remember { mutableStateOf<Float?>(null) }
    val zeigt = zieh ?: if (b.dauerMs > 0) position.toFloat() / b.dauerMs else 0f
    val laenge = Sprache.dauer(b.dauerMs)
    // Seit dem Paket „Angehört“: eingehend und hier noch von keinem abgespielt.
    val neu = b.ungehoert && !diese
    val knopf = if (spielt) stringResource(R.string.sprache_anhalten) else stringResource(R.string.sprache_abspielen, laenge)
    val beschreibung = if (neu) "${stringResource(R.string.sprache_neu)}. $knopf" else knopf
    // Paket „Sprachnachrichten abschreiben“: der auf dem Handy erkannte Text klein darunter (Wahl des Eigentümers vom
    // 12.12.2026). TalkBack liest ihn mit, die Knöpfe bleiben gleich.
    Column(Modifier.width(240.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            Modifier.width(240.dp).clickable(role = Role.Button, onClickLabel = knopf) { wege.abspielen(b.schluessel) }
                .semantics { contentDescription = beschreibung },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                Modifier.size(52.dp).clip(CircleShape).background(Brush.linearGradient(listOf(f.verlaufVon, f.verlaufBis))),
                contentAlignment = Alignment.Center,
            ) {
                val zeichen = Color.White
                when {
                    laedt -> Text("…", color = zeichen, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                    spielt -> Zeichen(Symbolform.PAUSE, zeichen, 24.dp)
                    else -> Zeichen(Symbolform.ABSPIELEN, zeichen, 24.dp)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Spulbalken(zeigt, b.dauerMs, { zieh = it }) { wege.spulen(b.schluessel, it) }
                val gezeigt = if (zieh != null) (zeigt * b.dauerMs).toLong() else position
                val zeit = if (zieh != null || (diese && (spielt || position > 0))) "${Sprache.dauer(gezeigt)} / $laenge" else laenge
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(zeit, color = farbe, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    // Ein Punkt zeigt eingehende Sprachnachrichten, die hier noch keiner abgespielt hat.
                    if (neu) Box(Modifier.size(10.dp).clip(CircleShape).background(f.blau))
                }
                if (wiedergabe.fehler == b.schluessel) {
                    Text(stringResource(R.string.sprache_fehler), color = f.koralle, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        b.abschrift?.let { text ->
            Text(text, color = f.leise, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Normal, fontStyle = FontStyle.Italic)
        }
        if (b.abschrift == null) {
            if (b.abschriftLaeuft) {
                Text(stringResource(R.string.abschrift_laeuft), color = f.leise, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Normal)
            } else if (b.abschreibbar) {
                if (b.abschriftGescheitert) {
                    Text(stringResource(R.string.abschrift_fehler), color = f.koralle, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Normal)
                }
                Text(
                    stringResource(R.string.abschreiben),
                    Modifier.heightIn(min = 48.dp).clickable(role = Role.Button) { wege.abschreiben(b.schluessel) }.wrapContentHeight(Alignment.CenterVertically),
                    color = f.blau, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.ExtraBold,
                )
            }
        }
    }
}

/** Mikrofon aus dem Symbol-Set, im Verlauf, wenn nichts anderes gesagt ist. */
@Composable
fun Mikrofonzeichen(farbe: Color = VERLAUF, groesse: Dp = 28.dp) = Zeichen(Symbolform.MIKROFON, farbe, groesse)


/**
 * Seit dem Paket „Vorspulen“: der Fortschrittsbalken einer Sprachnachricht, antippen oder mit dem Finger ziehen springt an
 * die Stelle. Während des Ziehens zeigt [zieh] den Anteil, erst beim Loslassen wird gespult ([spulen] in Millisekunden).
 */
@Composable
fun Spulbalken(anteil: Float, dauerMs: Long, zieht: (Float?) -> Unit, spulen: (Long) -> Unit) {
    val f = LocalFarben.current
    var breite by remember { mutableStateOf(1) }
    var ziehen by remember { mutableStateOf<Float?>(null) }
    val spulenJetzt = rememberUpdatedState(spulen)
    val ziehtJetzt = rememberUpdatedState(zieht)
    val gezeigt = anteil.coerceIn(0f, 1f)
    val beschreibung = stringResource(R.string.sprache_spulen)
    Box(
        Modifier.fillMaxWidth().height(32.dp)
            .onSizeChanged { breite = maxOf(it.width, 1) }
            .pointerInput(dauerMs) {
                detectTapGestures { o -> if (dauerMs > 0) spulenJetzt.value((o.x / breite).coerceIn(0f, 1f).times(dauerMs).toLong()) }
            }
            .pointerInput(dauerMs) {
                detectHorizontalDragGestures(
                    onDragStart = { o -> (o.x / breite).coerceIn(0f, 1f).let { ziehen = it; ziehtJetzt.value(it) } },
                    onDragEnd = {
                        ziehen?.let { if (dauerMs > 0) spulenJetzt.value((it * dauerMs).toLong()) }
                        ziehen = null
                        ziehtJetzt.value(null)
                    },
                    onDragCancel = { ziehen = null; ziehtJetzt.value(null) },
                ) { change, d ->
                    change.consume()
                    ((ziehen ?: 0f) + d / breite).coerceIn(0f, 1f).let { ziehen = it; ziehtJetzt.value(it) }
                }
            }
            .semantics {
                contentDescription = beschreibung
                progressBarRangeInfo = ProgressBarRangeInfo(gezeigt, 0f..1f)
                setProgress { ziel -> if (dauerMs > 0) spulenJetzt.value((ziel.coerceIn(0f, 1f) * dauerMs).toLong()); true }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(f.linie)) {
            if (gezeigt > 0f) {
                Box(Modifier.fillMaxWidth(gezeigt).height(6.dp).clip(RoundedCornerShape(3.dp)).background(f.blau))
            }
        }
        if (ziehen != null) {
            val kreis = 18.dp
            Box(
                Modifier.offset { IntOffset((gezeigt * breite - kreis.toPx() / 2).toInt().coerceIn(0, (breite - kreis.toPx()).toInt().coerceAtLeast(0)), 0) }
                    .size(kreis).clip(CircleShape).background(f.blau),
            )
        }
    }
}
