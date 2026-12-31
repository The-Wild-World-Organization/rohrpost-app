package de.m3n5ch.rohrpost.ui

import android.content.Context
import android.os.SystemClock
import android.view.accessibility.AccessibilityManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.m3n5ch.rohrpost.R
import de.m3n5ch.rohrpost.anruf.Anrufphase
import de.m3n5ch.rohrpost.anruf.Anrufregeln
import de.m3n5ch.rohrpost.anruf.Anrufstand
import de.m3n5ch.rohrpost.anruf.Tonweg
import de.m3n5ch.rohrpost.kern.Anrufausgang
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Der Anrufbildschirm (seit M9b), so einfach wie ein Telefon: oben groß, wer es ist, darunter in ganzen Worten, was
 * gerade passiert („Klingelt bei Mia …“, „Verbunden · 1:23“). Klingelt es, gibt es nur zwei große runde Knöpfe,
 * „Ablehnen“ links in Rot und „Annehmen“ rechts in Grün. Im Gespräch „Stumm“, „Kamera“, „Lautsprecher“ und (wenn da)
 * „Bluetooth“ mit Wort unter dem Zeichen, darunter groß „Auflegen“. [jetzt] nur für Vorschaubilder.
 *
 * Video (seit M9c): Schickt der andere ein Bild, füllt es den Bildschirm, Name und Lage stehen oben auf einem
 * Schleier, die Knöpfe unten auf einer hellen Fläche, das eigene Bild klein oben rechts. Ist nur die eigene Kamera
 * an (etwa während es beim anderen klingelt), steht das eigene Bild groß an Stelle des Bildchens. Am eigenen Bild
 * steht „Umdrehen“ (Kamera vorn oder hinten). [fremdesBild] und [eigenesBild] zeichnen die Bildflächen, ohne sie
 * (Vorschaubilder ohne RingRTC) bleibt es beim Bildchen.
 *
 * Vollbild und Schutz vor Fehlberührungen (Wunsch des Eigentümers vom 08.12.2026, [Knopfwache]): Läuft das Gespräch
 * mit fremdem Bild, blendet ein Tipp aufs Bild Name, Knöpfe und „Umdrehen“ aus und wieder ein, ohne Berührung
 * verschwinden sie nach 5 Sekunden von selbst, nur das eigene Bild bleibt. Mit TalkBack bleibt alles stehen.
 * „Auflegen“ legt erst nach einer Sekunde Gedrückthalten auf, ein Ring füllt sich dabei, ein kurzer Tipp sagt nur
 * „Zum Auflegen gedrückt halten“ (nur im Gespräch, beim Wählen legt ein Tipp auf). Ist das Mikrofon aus, steht es in
 * Worten im Bild, auch im Vollbild, damit niemand unbemerkt stumm bleibt.
 *
 * Kindersicherung (Wunsch des Eigentümers vom 16.12.2026): Im Gespräch mit fremdem Bild steht über den Knöpfen eine
 * sichtbare Schiebefläche [Kindersicherung]. Ganz nach rechts geschoben rastet sie ein, es vibriert, und alle Knöpfe,
 * Name und Tipps aufs Bild sind aus, nur die Fläche bleibt (Zurück-Wischen tut nichts). Zum Aufheben wieder ganz nach links schieben, es vibriert
 * beim Einrasten noch einmal. Sie endet mit dem Gespräch.
 */
@Composable
fun AnrufAnsicht(
    stand: Anrufstand,
    mikrofonFehlt: Boolean = false,
    kameraFehlt: Boolean = false,
    annehmen: () -> Unit = {},
    auflegen: () -> Unit = {},
    stumm: (Boolean) -> Unit = {},
    tonweg: (Tonweg) -> Unit = {},
    kamera: (Boolean) -> Unit = {},
    umdrehen: () -> Unit = {},
    fremdesBild: (@Composable (Modifier) -> Unit)? = null,
    eigenesBild: (@Composable (Modifier) -> Unit)? = null,
    jetzt: (() -> Long)? = null,
) {
    val f = LocalFarben.current
    val name = stand.name.ifBlank { stringResource(R.string.ohne_namen) }
    var uhr by remember { mutableLongStateOf(jetzt?.invoke() ?: SystemClock.elapsedRealtime()) }
    if (jetzt == null) {
        LaunchedEffect(stand.seit) {
            while (stand.seit != null) {
                uhr = SystemClock.elapsedRealtime()
                delay(500)
            }
        }
    }
    val zeigtFremdes = stand.mitBild && stand.fremdesBild && fremdesBild != null
    val zeigtEigenes = stand.kamera && !stand.klingelt && stand.phase != Anrufphase.VORBEI && eigenesBild != null
    val umdrehenText = if (stand.kameras > 1) stringResource(R.string.umdrehen) else null
    val wache = remember { Knopfwache() }
    val kontext = LocalContext.current
    // TalkBack kann man jederzeit ein- und ausschalten, auch mitten im Gespräch.
    var vorleser by remember { mutableStateOf(false) }
    DisposableEffect(kontext) {
        val am = kontext.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
        val hoerer = AccessibilityManager.TouchExplorationStateChangeListener { vorleser = it }
        vorleser = am?.isTouchExplorationEnabled == true
        am?.addTouchExplorationStateChangeListener(hoerer)
        onDispose { am?.removeTouchExplorationStateChangeListener(hoerer) }
    }
    // Ausblenden nur im laufenden Gespräch mit fremdem Bild: Klingeln, Verbinden und schlechte Verbindung zeigen alles.
    val darfAusblenden = zeigtFremdes && stand.phase == Anrufphase.LAEUFT && !vorleser
    LaunchedEffect(darfAusblenden) { if (!darfAusblenden) wache.einblenden(SystemClock.uptimeMillis()) }
    LaunchedEffect(darfAusblenden, wache.sichtbar, wache.anstoss) {
        if (darfAusblenden && wache.sichtbar) {
            delay(Knopfwache.AUSBLENDEN_MS)
            wache.ausblenden()
        }
    }
    var gesperrt by rememberSaveable { mutableStateOf(false) }
    // Setzen lässt sich die Sperre nur mit fremdem Bild im laufenden Gespräch. Fällt das Bild kurz weg, bleibt sie
    // stehen (sonst käme ein Kind an „Auflegen“), nur das Gesprächsende hebt sie auf.
    val sperrbar = zeigtFremdes && stand.phase == Anrufphase.LAEUFT
    LaunchedEffect(stand.phase) { if (stand.phase == Anrufphase.VORBEI) gesperrt = false }
    val sperreAktiv = gesperrt && !stand.klingelt && stand.phase != Anrufphase.VORBEI
    // Zurück-Wischen tut bei gesperrtem Bildschirm nichts.
    BackHandler(enabled = sperreAktiv) {}
    val haptik = LocalHapticFeedback.current
    val knoepfe = !sperreAktiv && (wache.sichtbar || !darfAusblenden)
    val kopfSichtbarkeit by animateFloatAsState(if (knoepfe) 1f else 0f, tween(200), label = "kopf")
    val zaehlt = { !sperreAktiv && (!darfAusblenden || wache.knopfZaehlt(SystemClock.uptimeMillis())) }
    fun geschuetzt(aktion: () -> Unit): () -> Unit = { if (zaehlt()) aktion() }
    val stummHinweis = if (stand.stumm && stand.phase != Anrufphase.VORBEI) stringResource(R.string.anruf_stumm_hinweis) else null
    val knoepfeZeigen = stringResource(R.string.anruf_knoepfe_zeigen)
    Box(
        Modifier.fillMaxSize().background(if (zeigtFremdes) Color.Black else f.grund).then(
            // Knöpfe nehmen ihre Tipps selbst, hier kommt nur an, was das Bild trifft.
            // Für Schalterbedienung und Sprachsteuerung dieselbe Wirkung als Aktion, solange die Knöpfe weg sind.
            if (darfAusblenden && !sperreAktiv) {
                Modifier.pointerInput(Unit) { detectTapGestures { wache.tippAufsBild(SystemClock.uptimeMillis()) } }
                    .then(if (knoepfe) Modifier else Modifier.semantics { onClick(label = knoepfeZeigen) { wache.einblenden(SystemClock.uptimeMillis()); true } })
            } else {
                Modifier
            },
        ),
    ) {
        if (zeigtFremdes) fremdesBild(Modifier.fillMaxSize())
        Column(
            // Seitlich nur 16 dp, damit auf schmalen Handys vier Schalter nebeneinander lesbar bleiben (seit M9c).
            Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 16.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (zeigtFremdes) {
                // Oben nur Name und Lage auf einem Schleier, damit sie auf jedem Bild lesbar bleiben.
                Column(
                    Modifier.fillMaxWidth().graphicsLayer { alpha = kopfSichtbarkeit }
                        .then(if (knoepfe) Modifier else Modifier.clearAndSetSemantics { })
                        .clip(RoundedCornerShape(Rundung.gross)).background(Color.Black.copy(alpha = 0.5f))
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(name, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(wasPassiert(stand, name, uhr), color = Color.White, style = MaterialTheme.typography.titleMedium)
                }
                // Stumm bleibt auch im Vollbild stehen, sonst bliebe man unbemerkt stumm.
                if (stummHinweis != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        stummHinweis,
                        color = Color.White,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(Festfarben.auflegenRot.copy(alpha = 0.85f)).padding(horizontal = 14.dp, vertical = 6.dp),
                    )
                }
                if (zeigtEigenes) {
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        EigenesBild(eigenesBild, Modifier.size(width = 108.dp, height = 144.dp), umdrehenText.takeIf { knoepfe }, geschuetzt(umdrehen))
                    }
                }
                Spacer(Modifier.weight(1f))
            } else {
                Spacer(Modifier.height(if (zeigtEigenes) 8.dp else 36.dp))
                Text(
                    stringResource(
                        when {
                            stand.video && stand.eingehend -> R.string.videoanruf_von_rohrpost
                            stand.video -> R.string.videoanruf_mit_rohrpost
                            stand.eingehend -> R.string.anruf_von_rohrpost
                            else -> R.string.anruf_mit_rohrpost
                        },
                    ),
                    style = MaterialTheme.typography.bodyLarge,
                    color = f.leise,
                )
                Spacer(Modifier.height(if (zeigtEigenes) 12.dp else 24.dp))
                if (zeigtEigenes) {
                    EigenesBild(eigenesBild, Modifier.size(width = 150.dp, height = 200.dp), umdrehenText, geschuetzt(umdrehen))
                } else {
                    Bildchen(name, groesse = 132.dp)
                }
                Spacer(Modifier.height(20.dp))
                Text(
                    name,
                    style = MaterialTheme.typography.headlineMedium,
                    fontSize = 34.sp,
                    lineHeight = 40.sp,
                    color = f.tinte,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    wasPassiert(stand, name, uhr),
                    style = MaterialTheme.typography.titleMedium,
                    color = if (stand.phase == Anrufphase.SUCHT) f.koralle else f.blau,
                    textAlign = TextAlign.Center,
                )
                if (stummHinweis != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(stummHinweis, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = f.koralle, textAlign = TextAlign.Center)
                }
                val hinweis = when {
                    mikrofonFehlt && stand.klingelt -> R.string.anruf_mikrofon_fehlt
                    kameraFehlt && !stand.kamera && stand.phase != Anrufphase.VORBEI -> R.string.anruf_kamera_fehlt
                    else -> null
                }
                if (hinweis != null) {
                    Spacer(Modifier.height(12.dp))
                    Text(stringResource(hinweis), style = MaterialTheme.typography.bodyLarge, color = f.koralle, textAlign = TextAlign.Center)
                }
                Spacer(Modifier.weight(1f))
            }
            when {
                stand.klingelt -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    RunderKnopf(stringResource(R.string.ablehnen), onClick = auflegen) { Hoererzeichen(Festfarben.auflegenRot, 44.dp, aufgelegt = true) }
                    RunderKnopf(stringResource(R.string.annehmen), onClick = annehmen) {
                        if (stand.video) Videozeichen(Festfarben.annehmenGruen, 44.dp) else Hoererzeichen(Festfarben.annehmenGruen, 44.dp)
                    }
                }
                stand.phase == Anrufphase.VORBEI -> Spacer(Modifier.height(120.dp))
                sperreAktiv -> Box(Modifier.padding(horizontal = 14.dp)) { Kindersicherung(true, {}, { haptik.performHapticFeedback(HapticFeedbackType.LongPress); gesperrt = false }) }
                else -> AnimatedVisibility(knoepfe, enter = fadeIn(tween(200)), exit = fadeOut(tween(200))) { Column(
                    Modifier.fillMaxWidth().then(
                        // Ein knapp danebengegangener Tipp auf die Fläche tut nichts, statt alle Knöpfe auszublenden.
                        if (zeigtFremdes) {
                            Modifier.clip(RoundedCornerShape(Rundung.blatt)).background(f.grund.copy(alpha = 0.92f))
                                .pointerInput(Unit) { detectTapGestures { } }.padding(vertical = 14.dp)
                        } else {
                            Modifier
                        },
                    ),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (sperrbar) {
                        // Auf der hellen Fläche (fremdes Bild) mit Abstand zu deren Rand, sonst klebt der Schieber an der Kante.
                        Box(Modifier.padding(horizontal = 14.dp)) {
                            Kindersicherung(false, { wache.knopfZaehlt(SystemClock.uptimeMillis()) }, { haptik.performHapticFeedback(HapticFeedbackType.LongPress); gesperrt = true })
                        }
                        Spacer(Modifier.height(16.dp))
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        val breit = Modifier.weight(1f)
                        Schalter(stringResource(R.string.stumm), stand.stumm, breit, onClick = geschuetzt { stumm(!stand.stumm) }) { Zeichen(if (stand.stumm) Symbolform.MIKROFON_AUS else Symbolform.MIKROFON, it, 30.dp) }
                        if (stand.kameras > 0) {
                            Schalter(stringResource(R.string.kamera), stand.kamera, breit, onClick = geschuetzt { kamera(!stand.kamera) }) { Videozeichen(it, 30.dp) }
                        }
                        val laut = stand.tonweg == Tonweg.LAUTSPRECHER
                        Schalter(stringResource(R.string.lautsprecher), laut, breit, onClick = geschuetzt { tonweg(if (laut) ohneLautsprecher(stand) else Tonweg.LAUTSPRECHER) }) {
                            Lautsprecherzeichen(it, 30.dp)
                        }
                        if (Tonweg.BLUETOOTH in stand.tonwege) {
                            val blau = stand.tonweg == Tonweg.BLUETOOTH
                            Schalter(stringResource(R.string.bluetooth), blau, breit, onClick = geschuetzt { tonweg(if (blau) Tonweg.OHR else Tonweg.BLUETOOTH) }) {
                                Bluetoothzeichen(it, 30.dp)
                            }
                        }
                    }
                    Spacer(Modifier.height(if (zeigtFremdes) 20.dp else 36.dp))
                    // Halten nur im Gespräch. Beim Wählen und Klingeln legt ein Tipp gleich auf (falsch angerufen).
                    if (stand.phase == Anrufphase.LAEUFT || stand.phase == Anrufphase.SUCHT) {
                        HalteKnopf(stringResource(R.string.auflegen), stringResource(R.string.auflegen_halten), Festfarben.auflegenRot, zaehlt, auflegen) {
                            Hoererzeichen(Festfarben.auflegenRot, 44.dp, aufgelegt = true)
                        }
                    } else {
                        RunderKnopf(stringResource(R.string.auflegen), onClick = auflegen) { Hoererzeichen(Festfarben.auflegenRot, 44.dp, aufgelegt = true) }
                    }
                } }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

/**
 * Die Schiebefläche der Kindersicherung: eine sichtbare Bahn mit rundem Griff. Aus steht der Griff links, „Zum Sperren
 * nach rechts schieben“, an steht er rechts, „Zum Entsperren nach links schieben“. Erst am anderen Ende rastet er ein
 * ([gewechselt] vibriert und schaltet um), vorher springt er beim Loslassen zurück. Für TalkBack und
 * Schalterbedienung gibt es eine Aktion statt des Schiebens.
 */
@Composable
private fun Kindersicherung(gesperrt: Boolean, beruehrt: () -> Unit, gewechselt: () -> Unit) {
    val f = LocalFarben.current
    val aktuell by rememberUpdatedState(gewechselt)
    val aktuellBeruehrt by rememberUpdatedState(beruehrt)
    val text = stringResource(if (gesperrt) R.string.kindersicherung_aus else R.string.kindersicherung_an)
    val stand = stringResource(if (gesperrt) R.string.kindersicherung_ist_an else R.string.kindersicherung_ist_aus)
    val anteil = remember(gesperrt) { Animatable(if (gesperrt) 1f else 0f) }
    val scope = rememberCoroutineScope()
    val griff = 56.dp
    val rand = 10.dp
    BoxWithConstraints(
        Modifier.fillMaxWidth().height(griff + rand * 2).clip(RoundedCornerShape((griff + rand * 2) / 2))
            .background(if (gesperrt) Festfarben.auflegenRot.copy(alpha = 0.9f) else Color.Black.copy(alpha = 0.55f))
            .semantics(mergeDescendants = true) {
                contentDescription = text
                stateDescription = stand
                role = Role.Switch
                onClick(label = text) { aktuell(); true }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        val weg = with(LocalDensity.current) { (maxWidth - griff - rand * 2).toPx() }
        Text(
            text,
            color = Color.White,
            fontWeight = FontWeight.Bold,
            fontSize = 17.sp,
            textAlign = TextAlign.Center,
            maxLines = 2,
            modifier = Modifier.fillMaxWidth().padding(start = if (gesperrt) 24.dp else 76.dp, end = if (gesperrt) 76.dp else 24.dp)
                .graphicsLayer { alpha = 1f - 0.8f * (if (gesperrt) 1f - anteil.value else anteil.value) },
        )
        Box(
            Modifier.offset(x = rand).graphicsLayer { translationX = anteil.value * weg }
                .size(griff).clip(CircleShape).background(Color.White)
                .pointerInput(gesperrt, weg) {
                    var geschafft = false
                    var pos = anteil.value
                    detectHorizontalDragGestures(
                        onDragStart = { geschafft = false; pos = anteil.value },
                        onDragEnd = { if (!geschafft) scope.launch { anteil.animateTo(if (gesperrt) 1f else 0f, tween(150)) } },
                        onDragCancel = { if (!geschafft) scope.launch { anteil.animateTo(if (gesperrt) 1f else 0f, tween(150)) } },
                    ) { change, dx ->
                        change.consume()
                        if (geschafft || weg <= 0f) return@detectHorizontalDragGestures
                        aktuellBeruehrt()
                        val neu = (pos + dx / weg).coerceIn(0f, 1f)
                        pos = neu
                        scope.launch { anteil.snapTo(neu) }
                        val ziel = if (gesperrt) 0f else 1f
                        if (kotlin.math.abs(neu - ziel) < 0.02f) {
                            geschafft = true
                            scope.launch { anteil.snapTo(ziel) }
                            aktuell()
                        }
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Zeichen(if (gesperrt) Symbolform.SCHLOSS else Symbolform.SCHLOSS_OFFEN, if (gesperrt) Festfarben.auflegenRot else f.blau, 30.dp)
        }
    }
}

/**
 * Das eigene Bild (seit M9c) im Hochformat 3:4 mit runden Ecken, ohne Rand, mit leichtem Schatten (Variante
 * „Schwebend“, Wahl des Eigentümers vom 12.12.2026), und, wenn das Handy zwei Kameras hat, darauf unten „Umdrehen“
 * mit Wort, damit niemand raten muss, was das Zeichen tut. Die Rundung greift nur, weil das Bild eine `TextureView`
 * ist (`Kleinbild`).
 */
@Composable
private fun EigenesBild(bild: @Composable (Modifier) -> Unit, modifier: Modifier, umdrehenText: String?, umdrehen: () -> Unit) {
    val form = RoundedCornerShape(Rundung.gross)
    Box(modifier.shadow(10.dp, form).clip(form).background(Color.Black)) {
        bild(Modifier.fillMaxSize())
        if (umdrehenText != null) {
            Row(
                Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp).clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.6f))
                    .clickable(role = Role.Button, onClick = umdrehen)
                    .semantics(mergeDescendants = true) { contentDescription = umdrehenText }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Umdrehzeichen(Color.White, 18.dp)
                Text(umdrehenText, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

/** Lautsprecher aus: zurück zu Kabel oder Bluetooth, wenn da, sonst ans Ohr. */
private fun ohneLautsprecher(s: Anrufstand): Tonweg = when {
    Tonweg.BLUETOOTH in s.tonwege -> Tonweg.BLUETOOTH
    Tonweg.KABEL in s.tonwege -> Tonweg.KABEL
    else -> Tonweg.OHR
}

@Composable
private fun wasPassiert(s: Anrufstand, name: String, uhr: Long): String = when (s.phase) {
    Anrufphase.WAEHLT -> stringResource(R.string.anruf_verbindet)
    Anrufphase.KLINGELT_DORT -> stringResource(R.string.anruf_klingelt_bei, name)
    Anrufphase.KLINGELT_HIER -> stringResource(R.string.anruf_ruft_an)
    Anrufphase.NIMMT_AN -> stringResource(R.string.anruf_verbindet)
    Anrufphase.LAEUFT -> stringResource(R.string.anruf_verbunden, Anrufregeln.dauer(uhr - (s.seit ?: uhr)))
    Anrufphase.SUCHT -> stringResource(R.string.anruf_sucht)
    Anrufphase.VORBEI -> when (s.ende) {
        Anrufausgang.BESETZT -> stringResource(R.string.anruf_besetzt)
        Anrufausgang.NICHT_ANGENOMMEN -> stringResource(R.string.anruf_nicht_angenommen)
        Anrufausgang.GESCHEITERT -> stringResource(R.string.anruf_gescheitert)
        // Ohne Ausgang endet ein Anruf nur, wenn ein anderes eigenes Gerät ihn angenommen hat (Anrufregeln.ausgang).
        null -> stringResource(R.string.anruf_woanders)
        else -> stringResource(R.string.anruf_vorbei)
    }
}

/** Großer runder Knopf mit Zeichen und Wort darunter (Annehmen, Ablehnen, Auflegen). */
@Composable
private fun RunderKnopf(text: String, onClick: () -> Unit, zeichen: @Composable () -> Unit) {
    val f = LocalFarben.current
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(88.dp).shadow(6.dp, RoundedCornerShape(Rundung.blatt)).clip(RoundedCornerShape(Rundung.blatt)).background(f.karte)
                .clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = text },
            contentAlignment = Alignment.Center,
        ) { zeichen() }
        Spacer(Modifier.height(8.dp))
        Text(text, color = f.tinte, fontWeight = FontWeight.Bold, fontSize = 19.sp)
    }
}

/**
 * „Auflegen“ im Gespräch (seit 08.12.2026): Wie [RunderKnopf], aber es legt erst auf, wenn der Finger
 * [Knopfwache.AUFLEGEN_HALTEN_MS] lang liegen bleibt. Ein Ring um den Knopf füllt sich dabei, am Ende ruckelt das
 * Handy kurz. Wer früher loslässt oder vom Knopf rutscht, legt nicht auf und liest statt „Auflegen“ ein paar
 * Sekunden lang [hinweis]. [zaehlt] fragt beim Aufsetzen, ob der Knopf gerade zählt. TalkBack legt mit Doppeltipp
 * sofort auf, denn dort tippt niemand aus Versehen.
 */
@Composable
private fun HalteKnopf(text: String, hinweis: String, farbe: Color, zaehlt: () -> Boolean, fertig: () -> Unit, zeichen: @Composable () -> Unit) {
    val f = LocalFarben.current
    val fortschritt = remember { Animatable(0f) }
    var zeigeHinweis by remember { mutableStateOf(false) }
    val haptik = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val aktuellZaehlt by rememberUpdatedState(zaehlt)
    val aktuellFertig by rememberUpdatedState(fertig)
    LaunchedEffect(zeigeHinweis) {
        if (zeigeHinweis) {
            delay(2_500)
            zeigeHinweis = false
        }
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(104.dp)
                .semantics {
                    contentDescription = text
                    role = Role.Button
                    onClick(label = text) { aktuellFertig(); true }
                }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown().consume()
                        if (!aktuellZaehlt()) {
                            waitForUpOrCancellation()?.consume()
                            return@awaitEachGesture
                        }
                        val ring = scope.launch {
                            fortschritt.snapTo(0f)
                            fortschritt.animateTo(1f, tween(Knopfwache.AUFLEGEN_HALTEN_MS.toInt(), easing = LinearEasing))
                        }
                        // null heißt: die Zeit ist um und der Finger liegt noch auf dem Knopf.
                        val losgelassen = withTimeoutOrNull(Knopfwache.AUFLEGEN_HALTEN_MS) {
                            waitForUpOrCancellation()?.consume()
                            true
                        }
                        ring.cancel()
                        if (losgelassen == null) {
                            haptik.performHapticFeedback(HapticFeedbackType.LongPress)
                            aktuellFertig()
                            waitForUpOrCancellation()?.consume()
                        } else {
                            zeigeHinweis = true
                            scope.launch { fortschritt.animateTo(0f, tween(150)) }
                        }
                    }
                }
                .drawBehind {
                    val breite = 6.dp.toPx()
                    val anteil = fortschritt.value
                    if (anteil > 0f) {
                        drawArc(
                            color = farbe,
                            startAngle = -90f,
                            sweepAngle = 360f * anteil,
                            useCenter = false,
                            topLeft = Offset(breite / 2, breite / 2),
                            size = Size(size.width - breite, size.height - breite),
                            style = Stroke(width = breite),
                        )
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(88.dp).shadow(6.dp, RoundedCornerShape(Rundung.blatt)).clip(RoundedCornerShape(Rundung.blatt)).background(f.karte), contentAlignment = Alignment.Center) { zeichen() }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            if (zeigeHinweis) hinweis else text,
            color = if (zeigeHinweis) f.koralle else f.tinte,
            fontWeight = FontWeight.Bold,
            fontSize = 19.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.clearAndSetSemantics { },
        )
    }
}

/**
 * Ein- und Ausschalter (Stumm, Kamera, Lautsprecher, Bluetooth): an ist er mit dem Verlauf gefüllt, das Zeichen
 * weiß. Das Wort wird kleiner, wenn vier nebeneinander auf ein schmales Handy müssen, aber nie abgeschnitten.
 */
@Composable
private fun Schalter(text: String, an: Boolean, modifier: Modifier, onClick: () -> Unit, zeichen: @Composable (Color) -> Unit) {
    val f = LocalFarben.current
    val ein = stringResource(R.string.an)
    val aus = stringResource(R.string.aus)
    Column(
        modifier.widthIn(max = 96.dp).clip(RoundedCornerShape(Rundung.gross))
            .clickable(role = Role.Switch, onClick = onClick)
            .semantics { stateDescription = if (an) ein else aus }
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(64.dp).clip(CircleShape)
                .then(if (an) Modifier.background(Brush.linearGradient(listOf(f.verlaufVon, f.verlaufBis))) else Modifier.background(f.karte).border(2.dp, f.linie, CircleShape)),
            contentAlignment = Alignment.Center,
        ) { zeichen(if (an) Color.White else VERLAUF) }
        Spacer(Modifier.height(6.dp))
        BasicText(
            text,
            style = TextStyle(color = f.tinte, fontWeight = FontWeight.Bold, fontSize = 16.sp, textAlign = TextAlign.Center),
            maxLines = 1,
            autoSize = TextAutoSize.StepBased(minFontSize = 12.sp, maxFontSize = 16.sp, stepSize = 0.5.sp),
        )
    }
}

/** Telefonhörer aus dem Symbol-Set. [aufgelegt] dreht ihn waagerecht nach unten, wie man es von „Auflegen“ kennt. */
@Composable
fun Hoererzeichen(farbe: Color = VERLAUF, groesse: Dp = 28.dp, aufgelegt: Boolean = false) {
    Zeichen(Symbolform.HOERER, farbe, groesse, drehung = if (aufgelegt) 135f else 0f)
}

/** Videokamera aus dem Symbol-Set (seit M9c). */
@Composable
fun Videozeichen(farbe: Color = VERLAUF, groesse: Dp = 28.dp) = Zeichen(Symbolform.VIDEO, farbe, groesse)

/** Zwei Pfeile im Kreis für „Umdrehen“ (seit M9c), aus dem Symbol-Set. */
@Composable
fun Umdrehzeichen(farbe: Color = VERLAUF, groesse: Dp = 24.dp) = Zeichen(Symbolform.UMDREHEN, farbe, groesse)

/** Lautsprecher mit Schallbögen aus dem Symbol-Set. */
@Composable
fun Lautsprecherzeichen(farbe: Color = VERLAUF, groesse: Dp = 28.dp) = Zeichen(Symbolform.LAUTSPRECHER, farbe, groesse)

/** Das Zeichen für Bluetooth aus dem Symbol-Set. */
@Composable
fun Bluetoothzeichen(farbe: Color = VERLAUF, groesse: Dp = 28.dp) = Zeichen(Symbolform.BLUETOOTH, farbe, groesse)

/**
 * Ein Anruf im Chat (seit M9b): keine Blase, sondern eine Zeile in der Mitte mit Hörer, was war, und der Uhrzeit.
 * Bei einem verpassten oder nicht angenommenen Anruf daneben „Zurückrufen“.
 */
@Composable
fun AnrufZeile(b: Blase, uhrzeit: String, zurueckrufen: (() -> Unit)?) {
    val f = LocalFarben.current
    val verpasst = b.anruf == Anrufausgang.VERPASST
    val farbe = if (verpasst) f.koralle else f.leise
    Row(
        Modifier.fillMaxWidth().padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.clip(RoundedCornerShape(Rundung.mittel)).background(f.karte).border(1.dp, f.linie, RoundedCornerShape(Rundung.mittel))
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            when {
                b.anrufVideo -> Videozeichen(if (verpasst) f.koralle else VERLAUF, 22.dp)
                else -> Zeichen(if (verpasst) Symbolform.VERPASST else Symbolform.HOERER, if (verpasst) f.koralle else VERLAUF, 22.dp)
            }
            Column(Modifier.weight(1f, fill = false)) {
                Text(anrufText(b), color = if (verpasst) f.koralle else f.tinte, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                Text(uhrzeit, color = f.leise, style = MaterialTheme.typography.labelMedium)
            }
            if (zurueckrufen != null && (verpasst || b.anruf == Anrufausgang.NICHT_ANGENOMMEN || b.anruf == Anrufausgang.BESETZT)) {
                Box(
                    Modifier.clip(RoundedCornerShape(Rundung.mittel)).background(f.blau)
                        .clickable(role = Role.Button, onClick = zurueckrufen).padding(horizontal = 12.dp, vertical = 8.dp),
                ) { Text(stringResource(R.string.zurueckrufen), color = f.grund, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1, softWrap = false) }
            }
        }
    }
}

/** Was ein Anruf im Verlauf war, in Worten („Verpasster Anruf“, „Anruf, 3:07“, …). */
@Composable
fun anrufText(b: Blase): String = when (b.anruf) {
    Anrufausgang.VERPASST -> stringResource(if (b.anrufVideo) R.string.videoanruf_verpasst else R.string.anruf_verpasst)
    Anrufausgang.ABGELEHNT -> stringResource(R.string.anruf_abgelehnt)
    Anrufausgang.NICHT_ANGENOMMEN -> stringResource(R.string.anruf_nicht_angenommen)
    Anrufausgang.BESETZT -> stringResource(R.string.anruf_besetzt)
    Anrufausgang.GESCHEITERT -> stringResource(R.string.anruf_gescheitert)
    Anrufausgang.GESPROCHEN -> stringResource(
        when {
            b.anrufVideo && b.eigen -> R.string.videoanruf_ausgehend_dauer
            b.anrufVideo -> R.string.videoanruf_eingehend_dauer
            b.eigen -> R.string.anruf_ausgehend_dauer
            else -> R.string.anruf_eingehend_dauer
        },
        Anrufregeln.dauer(b.dauerMs),
    )
    null -> stringResource(if (b.anrufVideo) R.string.videoanruf else R.string.anruf)
}

/**
 * Der Hörer oben im Chat (seit dem Paket „Chat-Ansicht neu“, Variante B, Wahl des Eigentümers vom 13.12.2026): ein
 * runder Knopf, ein Tipp öffnet ein kleines Fenster mit „Anrufen“, „Videoanruf“ (wenn möglich) und „Abbrechen“.
 * Erst die Wahl ruft an. Daneben tippen und die Zurück-Taste schließen es ebenfalls ohne Anruf.
 */
@Composable
fun AnrufWahl(anrufen: () -> Unit, videoAnrufen: (() -> Unit)?) {
    val f = LocalFarben.current
    var offen by remember { mutableStateOf(false) }
    val beschreibung = stringResource(if (videoAnrufen != null) R.string.anrufen_oder_video else R.string.anrufen)
    Box {
        Box(
            Modifier.size(48.dp).clip(CircleShape).background(f.karte).border(1.5.dp, f.linie, CircleShape)
                .clickable(role = Role.Button) { offen = true }
                .semantics { contentDescription = beschreibung },
            contentAlignment = Alignment.Center,
        ) { Hoererzeichen(VERLAUF, 24.dp) }
        DropdownMenu(
            expanded = offen,
            onDismissRequest = { offen = false },
            shape = RoundedCornerShape(Rundung.gross),
            containerColor = f.karte,
        ) {
            // Das Fenster hat die Dichte von Android, die Schriftgröße der App gilt auch hier.
            ImFensterMitGroesse {
                Column(Modifier.widthIn(min = 220.dp)) {
                    Anrufwahlzeile(stringResource(R.string.anrufen), { Hoererzeichen(VERLAUF, 26.dp) }) { offen = false; anrufen() }
                    if (videoAnrufen != null) {
                        HorizontalDivider(color = f.linie)
                        Anrufwahlzeile(stringResource(R.string.videoanruf), { Videozeichen(VERLAUF, 26.dp) }) { offen = false; videoAnrufen() }
                    }
                    HorizontalDivider(color = f.linie)
                    Anrufwahlzeile(stringResource(R.string.abbrechen), { Zeichen(Symbolform.SCHLIESSEN, f.leise, 24.dp) }, leise = true) { offen = false }
                }
            }
        }
    }
}

@Composable
private fun Anrufwahlzeile(text: String, zeichen: @Composable () -> Unit, leise: Boolean = false, onClick: () -> Unit) {
    val f = LocalFarben.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        zeichen()
        Text(
            text,
            color = if (leise) f.leise else f.tinte,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = if (leise) FontWeight.SemiBold else FontWeight.ExtraBold,
            fontSize = if (leise) 17.sp else 19.sp,
        )
    }
}
