package de.m3n5ch.rohrpost.anruf

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.AndroidView
import org.webrtc.EglBase
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoFrame
import org.webrtc.VideoSink

/**
 * Verteilt die Bilder eines Anrufs (seit M9c): RingRTC bekommt für die Dauer des Anrufs je eine Weiche für das
 * eigene und das fremde Bild, die Oberfläche hängt eine [Bildflaeche] an, solange sie zu sehen ist. Ohne Fläche
 * gehen die Bilder nirgendwohin, nie in eine Datei.
 */
internal class Bildweiche : VideoSink {
    @Volatile var ziel: VideoSink? = null

    /** Größe des Bilds, wie es zu sehen ist, nur auf dem Hauptfaden gesetzt. Bleibt über Ein- und Ausschalten der Kamera. */
    var groesse by mutableStateOf(0 to 0)

    override fun onFrame(frame: VideoFrame?) {
        if (frame != null) ziel?.onFrame(frame)
    }
}

/**
 * Zeigt das Bild einer [Bildweiche] mit dem Renderer von WebRTC aus RingRTC. [klein]: ein Bild über einem anderen,
 * es füllt seine Fläche (das eigene Bild zeichnet seit 12.12.2026 `Kleinbild`, denn eine `SurfaceView` hält sich
 * nicht an runde Ecken). Das große fremde Bild steht in der Mitte und nur so groß,
 * dass mindestens [Bildausschnitt.ANTEIL] von Breite und Höhe zu sehen sind, sonst bliebe auf einem hohen Handy nur
 * das Gesicht. [spiegeln]: Kamera vorn, wie in einem Spiegel. Screenshots sind wie im übrigen Bildschirm erlaubt
 * (AGENTS.md Regel 5), deshalb kein `setSecure`.
 */
@Composable
internal fun Bildflaeche(weiche: Bildweiche, egl: EglBase, klein: Boolean, spiegeln: Boolean, modifier: Modifier = Modifier) {
    if (klein) {
        Renderer(weiche, egl, klein = true, spiegeln = spiegeln, groesse = null, modifier = modifier)
        return
    }
    val bild = weiche.groesse
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val dichte = LocalDensity.current
        val (b, h) = Bildausschnitt.flaeche(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat(), bild.first, bild.second)
        val flaeche = with(dichte) { Modifier.size(b.toDp(), h.toDp()) }
        Box(flaeche) {
            Renderer(weiche, egl, klein = false, spiegeln = spiegeln, groesse = { breite, hoehe -> weiche.groesse = breite to hoehe }, modifier = Modifier.matchParentSize())
        }
    }
}

@Composable
private fun Renderer(
    weiche: Bildweiche,
    egl: EglBase,
    klein: Boolean,
    spiegeln: Boolean,
    groesse: ((Int, Int) -> Unit)?,
    modifier: Modifier,
) {
    AndroidView(
        factory = { kontext ->
            SurfaceViewRenderer(kontext).apply {
                val flaeche = this
                if (klein) setZOrderMediaOverlay(true)
                init(egl.eglBaseContext, groesse?.let { melden ->
                    object : RendererCommon.RendererEvents {
                        override fun onFirstFrameRendered() = Unit

                        // Faden des Renderers: erst auf den Hauptfaden, dort setzt Compose den Zustand.
                        override fun onFrameResolutionChanged(breite: Int, hoehe: Int, drehung: Int) {
                            // Nur, solange diese Fläche noch das Ziel ist: Eine abgelöste meldet sonst die alte Größe.
                            post {
                                if (weiche.ziel !== flaeche) return@post
                                if (drehung % 180 == 0) melden(breite, hoehe) else melden(hoehe, breite)
                            }
                        }
                    }
                })
                setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
                setEnableHardwareScaler(true)
                weiche.ziel = this
            }
        },
        update = { it.setMirror(spiegeln) },
        onRelease = {
            if (weiche.ziel === it) weiche.ziel = null
            it.release()
        },
        modifier = modifier,
    )
}
