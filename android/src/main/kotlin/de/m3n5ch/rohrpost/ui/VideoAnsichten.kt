package de.m3n5ch.rohrpost.ui

import android.graphics.SurfaceTexture
import android.view.Surface
import android.view.TextureView
import androidx.camera.compose.CameraXViewfinder
import androidx.camera.viewfinder.core.ImplementationMode
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import de.m3n5ch.rohrpost.R
import de.m3n5ch.rohrpost.kern.Anhangsstand
import de.m3n5ch.rohrpost.sprache.Sprache
import de.m3n5ch.rohrpost.video.Video

/** Breite einer Videonotiz im Chat (Paket „Videonotizen“). */
val VIDEO_BLASE: Dp = 220.dp

/**
 * Steht während einer Videonotiz an Stelle des Schreibfelds: das eigene Bild rund, ein Ring für die
 * [Video.MAX_MS], Länge und ein Satz, was jetzt geht. Der Sucher zeichnet auf eine `TextureView`
 * (`ImplementationMode.EMBEDDED`), denn eine `SurfaceView` hält sich nicht an die runde Form.
 */
@Composable
fun VideoAufnahmeLeiste(stand: Aufnahmestand, wege: Sprechwege) {
    val f = LocalFarben.current
    val flaeche = wege.videoFlaeche()
    val sucher = stringResource(R.string.video_sucher)
    val puls = rememberInfiniteTransition(label = "videoaufnahme")
    val sichtbar by puls.animateFloat(1f, 0.25f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "punkt")
    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.size(212.dp), contentAlignment = Alignment.Center) {
            Box(
                Modifier.size(192.dp).clip(CircleShape).background(Festfarben.schiefer).semantics { contentDescription = sucher },
            ) {
                if (flaeche != null) {
                    CameraXViewfinder(
                        surfaceRequest = flaeche,
                        implementationMode = ImplementationMode.EMBEDDED,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            Ring(stand.ms.toFloat() / Video.MAX_MS, Modifier.fillMaxSize(), breite = 6.dp)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(14.dp).alpha(sichtbar).clip(CircleShape).background(f.koralle))
            Text(
                stringResource(R.string.video_von_max, Sprache.dauer(stand.ms), Sprache.dauer(Video.MAX_MS)),
                color = f.tinte,
                fontWeight = FontWeight.Bold,
                fontSize = 20.sp,
            )
        }
        Text(
            stringResource(R.string.video_laeuft),
            color = f.leise,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
        )
    }
}

/** Steht nach „Stopp“ an Stelle des Schreibfelds: die Videonotiz klein und rund zum Ansehen, bevor sie hinausgeht. */
@Composable
fun VideoVorschauLeiste(vorschau: Sprachvorschau, wege: Sprechwege, wiedergabe: Wiedergabestand) {
    val f = LocalFarben.current
    val schluessel = wege.vorschauSchluessel
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(Rundung.gross))
            .background(f.karte)
            .border(2.dp, f.linie, RoundedCornerShape(Rundung.gross))
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Rundvideo(schluessel, wege.vorschauBild(), vorschau.dauerMs, 128.dp, wege, wiedergabe, aktiv = !vorschau.sendet)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                if (vorschau.sendet) stringResource(R.string.sprechen_wird_gesendet) else stringResource(R.string.video_vorschau, Sprache.dauer(vorschau.dauerMs)),
                color = f.tinte,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
            )
            if (wiedergabe.fehler == schluessel) {
                Text(stringResource(R.string.sprache_fehler), color = f.koralle, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

/** Die Videonotiz in einer Blase: rund, erstes Bild still, ein Tipp spielt mit Ton, sonst ein Satz, was los ist. */
@Composable
fun VideoInhalt(b: Blase, wege: Sprechwege, wiedergabe: Wiedergabestand) {
    val f = LocalFarben.current
    val stand = b.anhang ?: Anhangsstand.WARTET
    if (stand != Anhangsstand.DA) {
        val (text, tippen) = when (stand) {
            Anhangsstand.WARTET -> stringResource(R.string.video_laedt) to null
            Anhangsstand.ANTIPPEN -> stringResource(R.string.video_antippen) to { wege.laden(b.schluessel) }
            Anhangsstand.ABGELAUFEN -> stringResource(R.string.video_abgelaufen) to null
            else -> stringResource(R.string.video_kaputt) to null
        }
        Box(
            Modifier.size(VIDEO_BLASE).clip(CircleShape).background(f.linie)
                .then(if (tippen != null) Modifier.clickable(role = Role.Button, onClick = tippen) else Modifier)
                .padding(28.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(text, color = f.tinte, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        }
        return
    }
    var bild by remember(b.schluessel) { mutableStateOf(wege.videobildSofort(b.schluessel)) }
    LaunchedEffect(b.schluessel) { if (bild == null) bild = wege.videobild(b.schluessel) }
    Column {
        Rundvideo(b.schluessel, bild, b.dauerMs, VIDEO_BLASE, wege, wiedergabe)
        if (wiedergabe.fehler == b.schluessel) {
            Text(
                stringResource(R.string.sprache_fehler),
                color = f.koralle,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(start = 8.dp, top = 6.dp),
            )
        }
    }
}

/**
 * Eine Videonotiz rund: das erste Bild still mit Knopf zum Abspielen und der Länge. Spielt sie (oder ist angehalten),
 * liegt darüber eine `TextureView`, deren Fläche der Spieler bekommt ([Sprechwege.bildflaeche]), und ein Ring
 * zeigt, wie weit sie ist.
 */
@Composable
private fun Rundvideo(
    schluessel: String,
    bild: ImageBitmap?,
    dauerMs: Long,
    groesse: Dp,
    wege: Sprechwege,
    wiedergabe: Wiedergabestand,
    aktiv: Boolean = true,
) {
    val diese = wiedergabe.schluessel == schluessel
    val spielt = diese && wiedergabe.spielt
    val position = if (diese) wiedergabe.positionMs.coerceIn(0, maxOf(dauerMs, 0)) else 0L
    val laenge = Sprache.dauer(dauerMs)
    val beschreibung = if (spielt) stringResource(R.string.video_anhalten) else stringResource(R.string.video_abspielen, laenge)
    Box(
        Modifier.size(groesse).clip(CircleShape).background(Festfarben.schiefer)
            .clickable(enabled = aktiv, role = Role.Button, onClickLabel = beschreibung) { wege.abspielen(schluessel) }
            .semantics { contentDescription = beschreibung },
        contentAlignment = Alignment.Center,
    ) {
        if (bild != null) Image(bild, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        if (diese) Flaeche(schluessel, wege)
        if (diese && dauerMs > 0) Ring(position.toFloat() / dauerMs, Modifier.fillMaxSize().padding(3.dp), breite = 4.dp)
        if (!spielt) {
            val f = LocalFarben.current
            Box(
                Modifier.size(if (groesse > 150.dp) 60.dp else 48.dp).clip(CircleShape)
                    .background(Brush.linearGradient(listOf(f.verlaufVon, f.verlaufBis))),
                contentAlignment = Alignment.Center,
            ) {
                if (diese && wiedergabe.laedt) {
                    Text("…", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                } else {
                    Zeichen(Symbolform.ABSPIELEN, Color.White, if (groesse > 150.dp) 26.dp else 22.dp)
                }
            }
        }
        Text(
            if (diese && (spielt || position > 0)) Sprache.dauer(position) else laenge,
            color = Color.White,
            fontWeight = FontWeight.Bold,
            fontSize = 14.sp,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = groesse / 10)
                .clip(RoundedCornerShape(9.dp)).background(Festfarben.schleier).padding(horizontal = 8.dp, vertical = 2.dp),
        )
    }
}

/** Die Fläche, auf die der Spieler das Video zeichnet. Sie meldet sich an und ab, die `Surface` gibt sie selbst frei. */
@Composable
private fun Flaeche(schluessel: String, wege: Sprechwege) {
    val melden by rememberUpdatedState(wege.bildflaeche)
    AndroidView(
        factory = { k ->
            TextureView(k).apply {
                isOpaque = false
                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    private var flaeche: Surface? = null

                    override fun onSurfaceTextureAvailable(st: SurfaceTexture, breite: Int, hoehe: Int) {
                        val s = Surface(st)
                        flaeche = s
                        melden(schluessel, s, null)
                    }

                    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, breite: Int, hoehe: Int) {}

                    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                        melden(schluessel, null, flaeche)
                        flaeche?.release()
                        flaeche = null
                        return true
                    }

                    override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
                }
            }
        },
        modifier = Modifier.fillMaxSize(),
    )
}

/** Ein Ring am Rand, gefüllt zu [anteil] (0 bis 1) im Verlauf der Hausfarben, oben beginnend. */
@Composable
private fun Ring(anteil: Float, modifier: Modifier, breite: Dp) {
    val f = LocalFarben.current
    val pinsel = Brush.linearGradient(listOf(f.verlaufVon, f.verlaufBis))
    val grund = f.linie
    Canvas(modifier) {
        val b = breite.toPx()
        val ecke = Offset(b / 2, b / 2)
        val masse = Size(size.width - b, size.height - b)
        drawArc(grund, -90f, 360f, false, ecke, masse, style = Stroke(b))
        val a = anteil.coerceIn(0f, 1f)
        if (a > 0f) drawArc(pinsel, -90f, 360f * a, false, ecke, masse, style = Stroke(b, cap = StrokeCap.Round))
    }
}
