package de.m3n5ch.rohrpost.anruf

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import de.m3n5ch.rohrpost.RohrpostAnwendung
import de.m3n5ch.rohrpost.ui.AnrufAnsicht
import de.m3n5ch.rohrpost.ui.RohrpostThema

/**
 * Der Anrufbildschirm (seit M9b), ein eigenes Fenster, damit nur er über dem Sperrbildschirm erscheint und den
 * Bildschirm einschaltet, nie die Chats. Screenshots erlaubt wie überall (AGENTS.md, Regel 5). Nicht exportiert:
 * Nur die eigene Benachrichtigung und die App öffnen ihn. Er schließt sich, sobald kein Anruf mehr läuft.
 */
class AnrufActivity : ComponentActivity() {
    private val telefon: Telefon? get() = (application as RohrpostAnwendung).zentrale.telefon
    private var mikrofonFehlt by mutableStateOf(false)
    private var kameraFehlt by mutableStateOf(false)

    /** Annehmen braucht das Mikrofon, ein Videoanruf dazu die Kamera (ohne sie geht er nur mit Ton weiter). */
    private val fuerAnnehmen = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { antwort ->
        val erlaubt = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        mikrofonFehlt = !erlaubt
        if (Manifest.permission.CAMERA in antwort) kameraFehlt = !Kamera.erlaubt(this)
        if (erlaubt) telefon?.annehmen()
    }

    /** „Kamera“ im Gespräch, wenn die Kamera noch nicht erlaubt ist. */
    private val fuerKamera = registerForActivityResult(ActivityResultContracts.RequestPermission()) { erlaubt ->
        kameraFehlt = !erlaubt
        if (erlaubt) telefon?.kamera(true)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        // Echtes Vollbild: Status- und Navigationsleiste weg, Wischen vom Rand holt sie kurz zurück.
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            window.attributes = window.attributes.also {
                it.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        vollbild()
        if (savedInstanceState == null) aufnehmen(intent)
        setContent {
            val t = telefon
            val stand = t?.stand
            LaunchedEffect(stand == null) { if (stand == null) finish() }
            if (t != null && stand != null) {
                RohrpostThema(groesse = (application as RohrpostAnwendung).zentrale.groesse) {
                    AnrufAnsicht(
                        stand = stand,
                        mikrofonFehlt = mikrofonFehlt,
                        kameraFehlt = kameraFehlt,
                        annehmen = ::annehmen,
                        auflegen = t::auflegen,
                        stumm = t::stumm,
                        tonweg = t::tonweg,
                        kamera = ::kamera,
                        umdrehen = t::umdrehen,
                        fremdesBild = { m -> Bildflaeche(t.fremdesBild, t.egl, klein = false, spiegeln = false, modifier = m) },
                        eigenesBild = { m -> Kleinbild(t.eigenesBild, t.egl, spiegeln = stand.vorn, modifier = m) },
                    )
                }
            }
        }
    }

    private fun vollbild() {
        val regler = WindowCompat.getInsetsController(window, window.decorView)
        regler.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        regler.hide(WindowInsetsCompat.Type.systemBars())
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) vollbild()
    }

    // Seit M9c: Nur solange der Anrufbildschirm zu sehen ist, nimmt die Kamera auf.
    override fun onStart() {
        super.onStart()
        telefon?.sichtbar(true)
    }

    override fun onStop() {
        telefon?.sichtbar(false)
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        aufnehmen(intent)
    }

    /** „Annehmen“ in der Benachrichtigung öffnet dieses Fenster mit eigener Aktion. */
    private fun aufnehmen(intent: Intent?) {
        if (intent?.action == AKTION_ANNEHMEN) annehmen()
    }

    private fun annehmen() {
        val s = telefon?.stand ?: return
        if (!s.klingelt) return
        val fehlt = buildList {
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) add(Manifest.permission.RECORD_AUDIO)
            // Die Kamera nur einmal fragen: Wer sie abgelehnt hat, nimmt danach ohne Bild an.
            if (s.video && s.kameras > 0 && !Kamera.erlaubt(this@AnrufActivity) && !kameraFehlt) add(Manifest.permission.CAMERA)
        }
        if (fehlt.isEmpty()) telefon?.annehmen() else fuerAnnehmen.launch(fehlt.toTypedArray())
    }

    private fun kamera(an: Boolean) {
        if (!an || Kamera.erlaubt(this)) telefon?.kamera(an) else fuerKamera.launch(Manifest.permission.CAMERA)
    }

    companion object {
        const val AKTION_ANNEHMEN = "de.m3n5ch.rohrpost.ANNEHMEN"

        fun oeffnen(kontext: Context) {
            try {
                kontext.startActivity(Intent(kontext, AnrufActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: RuntimeException) {
                // Android lässt es aus dem Hintergrund nicht zu: Dann öffnet die Benachrichtigung den Bildschirm.
            }
        }
    }
}
