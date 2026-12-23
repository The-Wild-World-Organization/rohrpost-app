package de.m3n5ch.rohrpost.anruf

import android.content.Context
import android.graphics.SurfaceTexture
import android.view.TextureView
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import org.webrtc.EglBase
import org.webrtc.EglRenderer
import org.webrtc.GlRectDrawer
import org.webrtc.ThreadUtils
import org.webrtc.VideoFrame
import org.webrtc.VideoSink
import java.util.concurrent.CountDownLatch

/**
 * Das eigene Bild im Anruf (Paket „Bild-in-Bild“, Wahl des Eigentümers vom 12.12.2026). Eine `SurfaceView` wie in
 * [Bildflaeche] liegt in einer eigenen Ebene und hält sich nicht an runde Ecken aus Compose, das Bild war deshalb
 * eckig in einem hellen Rahmen. Eine [TextureView] zeichnet Compose mit, so greifen Rundung und Schatten (wie bei
 * Signal, `TextureViewRenderer`). Gezeichnet wird mit dem `EglRenderer` von WebRTC aus RingRTC, das Bild füllt die
 * Fläche und wird dafür beschnitten. Wie bei [Bildflaeche] gehen die Bilder nur auf den Bildschirm, nie in eine Datei.
 */
@Composable
internal fun Kleinbild(weiche: Bildweiche, egl: EglBase, spiegeln: Boolean, modifier: Modifier = Modifier) {
    AndroidView(
        factory = { kontext -> Texturbild(kontext, egl).also { weiche.ziel = it } },
        update = { it.spiegeln(spiegeln) },
        onRelease = {
            if (weiche.ziel === it) weiche.ziel = null
            it.freigeben()
        },
        modifier = modifier,
    )
}

private class Texturbild(kontext: Context, egl: EglBase) : TextureView(kontext), TextureView.SurfaceTextureListener, VideoSink {
    private val zeichner = EglRenderer("Kleinbild")

    init {
        zeichner.init(egl.eglBaseContext, EglBase.CONFIG_PLAIN, GlRectDrawer())
        surfaceTextureListener = this
    }

    fun spiegeln(an: Boolean) = zeichner.setMirror(an)

    /** Gibt erst die Fläche und dann den Zeichner frei, beides fertig, bevor Android die Textur wegnimmt (wie bei Signal). */
    fun freigeben() {
        flaecheFreigeben()
        zeichner.release()
    }

    private fun flaecheFreigeben() {
        val fertig = CountDownLatch(1)
        zeichner.releaseEglSurface(fertig::countDown)
        ThreadUtils.awaitUninterruptibly(fertig)
    }

    override fun onFrame(frame: VideoFrame?) {
        if (frame != null) zeichner.onFrame(frame)
    }

    /** Beschneidet das Bild auf die Form der Fläche, damit es sie ganz füllt. */
    private fun form(breite: Int, hoehe: Int) {
        if (breite > 0 && hoehe > 0) zeichner.setLayoutAspectRatio(breite.toFloat() / hoehe)
    }

    override fun onSurfaceTextureAvailable(flaeche: SurfaceTexture, breite: Int, hoehe: Int) {
        form(breite, hoehe)
        zeichner.createEglSurface(flaeche)
    }

    override fun onSurfaceTextureSizeChanged(flaeche: SurfaceTexture, breite: Int, hoehe: Int) = form(breite, hoehe)

    override fun onSurfaceTextureDestroyed(flaeche: SurfaceTexture): Boolean {
        flaecheFreigeben()
        return true
    }

    override fun onSurfaceTextureUpdated(flaeche: SurfaceTexture) = Unit
}
