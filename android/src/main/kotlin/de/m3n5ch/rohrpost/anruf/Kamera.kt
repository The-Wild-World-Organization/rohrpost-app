package de.m3n5ch.rohrpost.anruf

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import org.signal.ringrtc.CameraControl
import org.webrtc.Camera1Enumerator
import org.webrtc.Camera2Enumerator
import org.webrtc.CameraEnumerator
import org.webrtc.CameraVideoCapturer
import org.webrtc.CapturerObserver
import org.webrtc.EglBase
import org.webrtc.SurfaceTextureHelper

/**
 * Die Kamera für Videoanrufe (seit M9c), wie Signal sie an RingRTC gibt (`ringrtc/Camera.java` in Signal-Android):
 * die Kamera vorn zuerst, sonst die hinten, aufgenommen mit dem Capturer von WebRTC aus RingRTC (Camera2, wo es
 * geht). Rohrpost baut davon nichts nach. Die Bilder gehen nur an RingRTC, nie in eine Datei.
 *
 * RingRTC schaltet sie mit [setEnabled] ein und aus. Dazu kommt [pausieren]: Ist der Anrufbildschirm nicht zu sehen,
 * nimmt Rohrpost nichts auf, auch wenn die Kamera eingeschaltet ist (wie FaceTime). So braucht der Dienst keinen
 * Typ `camera`, und niemand filmt aus Versehen aus der Tasche.
 *
 * Eine Kamera gehört zu genau einem Anruf und wird danach mit [freigeben] weggeräumt. Alle Aufrufe kommen vom Faden
 * des [Telefon] oder von RingRTC, deshalb `@Synchronized`.
 */
internal class Kamera(private val kontext: Context, private val egl: EglBase, private val gewechselt: (vorn: Boolean) -> Unit) : CameraControl {
    private val auswahl: CameraEnumerator = auswahl(kontext)
    @Volatile private var vorn = true
    private val aufnahme: CameraVideoCapturer? = erzeugen(vorne = true) ?: erzeugen(vorne = false).also { vorn = false }
    private var helfer: SurfaceTextureHelper? = null
    private var bereit = false
    private var an = false
    private var pause = false
    private var laeuft = false

    /** Wie viele Kameras das Handy hat. Erst ab zwei gibt es „Umdrehen“. */
    val anzahl: Int = try {
        auswahl.deviceNames.size
    } catch (_: RuntimeException) {
        0
    }

    /** Ob gerade die Kamera vorn aufnimmt (dann zeigt das eigene Bild spiegelverkehrt, wie in einem Spiegel). */
    val istVorn: Boolean get() = vorn

    override fun hasCapturer(): Boolean = aufnahme != null

    @Synchronized
    override fun initCapturer(observer: CapturerObserver) {
        val a = aufnahme ?: return
        try {
            val h = SurfaceTextureHelper.create("Rohrpost-Kamera", egl.eglBaseContext)
            a.initialize(h, kontext, observer)
            helfer = h
            bereit = true
            abgleichen()
        } catch (_: RuntimeException) {
            bereit = false
        }
    }

    @Synchronized
    override fun setEnabled(enable: Boolean) {
        an = enable
        abgleichen()
    }

    @Synchronized
    override fun flip() {
        val a = aufnahme ?: return
        if (anzahl < 2) return
        try {
            a.switchCamera(object : CameraVideoCapturer.CameraSwitchHandler {
                override fun onCameraSwitchDone(isFrontFacing: Boolean) {
                    // Faden der Kamera: ohne Sperre, sonst wartet stopCapture womöglich auf sich selbst.
                    vorn = isFrontFacing
                    gewechselt(isFrontFacing)
                }

                override fun onCameraSwitchError(errorDescription: String?) = Unit
            })
        } catch (_: RuntimeException) {
            // bewusst still: keine Inhalte in Logs (Regel 4). Die Kamera bleibt, wie sie war.
        }
    }

    /** RingRTC reicht hier die Lage des Bildschirms durch. WebRTC liest sie selbst aus Android, wenn keine kommt. */
    override fun setOrientation(orientation: Int?) = Unit

    /** Anrufbildschirm nicht zu sehen: nichts aufnehmen. Wieder zu sehen: weiter, wenn die Kamera an ist. */
    @Synchronized
    fun pausieren(ja: Boolean) {
        pause = ja
        abgleichen()
    }

    @Synchronized
    fun freigeben() {
        an = false
        abgleichen()
        try {
            aufnahme?.dispose()
        } catch (_: RuntimeException) {
        }
        helfer?.dispose()
        helfer = null
        bereit = false
    }

    /** Nimmt genau dann auf, wenn RingRTC sie eingeschaltet hat, der Bildschirm zu sehen ist und Android es erlaubt. */
    private fun abgleichen() {
        val a = aufnahme ?: return
        if (!bereit) return
        val soll = an && !pause && erlaubt(kontext)
        if (soll == laeuft) return
        try {
            if (soll) a.startCapture(BREITE, HOEHE, BILDER) else a.stopCapture()
            laeuft = soll
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        } catch (_: RuntimeException) {
            laeuft = false
        }
    }

    private fun erzeugen(vorne: Boolean): CameraVideoCapturer? = try {
        auswahl.deviceNames.firstOrNull { if (vorne) auswahl.isFrontFacing(it) else auswahl.isBackFacing(it) }
            ?.let { auswahl.createCapturer(it, null) }
    } catch (_: RuntimeException) {
        null
    }

    companion object {
        // 4:3 statt 16:9 wie bei Signal (seit 0.43): Die Sensoren der Handys sind 4:3, 16:9 schnitt ein Viertel ab,
        // im Hochformat links und rechts. WebRTC nimmt die nächste Größe, die die Kamera kann, RingRTC verkleinert
        // für die Leitung selbst. 960 × 720 hat weniger Bildpunkte als 1280 × 720.
        private const val BREITE = 960
        private const val HOEHE = 720
        private const val BILDER = 30

        fun erlaubt(kontext: Context): Boolean =
            kontext.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

        private fun auswahl(kontext: Context): CameraEnumerator = try {
            if (Camera2Enumerator.isSupported(kontext)) Camera2Enumerator(kontext) else Camera1Enumerator(true)
        } catch (_: RuntimeException) {
            Camera1Enumerator(true)
        }
    }
}
