package de.m3n5ch.rohrpost

import android.Manifest
import android.annotation.SuppressLint
import android.app.ActivityManager
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.net.toUri
import androidx.lifecycle.lifecycleScope
import de.m3n5ch.rohrpost.anruf.AnrufDienst
import de.m3n5ch.rohrpost.push.Melder
import de.m3n5ch.rohrpost.ui.Hintergrund
import de.m3n5ch.rohrpost.ui.Kanalstufe
import de.m3n5ch.rohrpost.ui.Pruefpunkt
import de.m3n5ch.rohrpost.ui.Oberflaeche
import de.m3n5ch.rohrpost.ui.RohrpostThema
import kotlinx.coroutines.launch

/**
 * Einziges Fenster der App. Screenshots sind seit 07.12.2026 erlaubt (AGENTS.md, Regel 5).
 * Solange es zu sehen ist, hält der Briefträger den Websocket zum Server offen, Nachrichten kommen dann sofort.
 * Seit M5c fragt es nach dem Einrichten einmal nach Benachrichtigungen und der Ausnahme vom Akkusparen und
 * öffnet das Gespräch einer angetippten Benachrichtigung. Seit M6d nimmt es an, was andere Apps über „Teilen“
 * schicken.
 */
class RohrpostActivity : ComponentActivity() {
    private val zentrale: Zentrale get() = (application as RohrpostAnwendung).zentrale
    private var vorn by mutableStateOf(false)
    private var hintergrund by mutableStateOf(Hintergrund())
    private var gefragt = false

    private val benachrichtigungenFragen = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        auffrischen()
        akkuFragen()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) aufnehmen(intent)
        setContent {
            LaunchedEffect(zentrale.lage) {
                if (zentrale.lage == Lage.Bereit) {
                    auffrischen()
                    erlaubnisseFragen()
                }
            }
            RohrpostThema(groesse = zentrale.groesse) {
                Oberflaeche(
                    zentrale,
                    vorn,
                    hintergrund,
                    einstellen = ::einstellen,
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        aufnehmen(intent)
    }

    /**
     * Nur die eigene Aktion der Benachrichtigung zählt, und nur mit einem Gespräch, das es gibt. Seit M6d dazu
     * „Teilen“ aus anderen Apps: Was ankommt, geht erst nach „Senden“ in der Vorschau hinaus.
     */
    private fun aufnehmen(intent: Intent?) {
        when (intent?.action) {
            // Seit M10b nur über den nicht exportierten Namen [GESPRAECH], den nur die eigenen Benachrichtigungen nutzen.
            AKTION_GESPRAECH -> if (intent.component?.className == GESPRAECH) zentrale.zeigen(intent.getStringExtra(EXTRA_KONTO))
            Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE -> zentrale.teilen(intent)
            // Seit M8c: ein Kontaktlink `rohrpost:…`, seit dem Paket „Einladung als Link“ auch https://…/kontakt#… und
            // /einladung#… (App Link). Nur ein Angebot, hinzugefügt wird erst nach „Hinzufügen“ oder „Weiter“.
            Intent.ACTION_VIEW -> if (Linkregeln.eigener(intent.scheme, intent.data?.host, getString(R.string.mitmach_rechner))) zentrale.link(intent.dataString)
        }
    }

    override fun onStart() {
        super.onStart()
        zentrale.sichtbar(true)
    }

    override fun onResume() {
        super.onResume()
        vorn = true
        auffrischen()
    }

    override fun onPause() {
        vorn = false
        super.onPause()
    }

    override fun onStop() {
        zentrale.sichtbar(false)
        super.onStop()
    }

    /**
     * Liest bei jedem Zurückkommen, was Android für Rohrpost eingestellt hat (Selbstcheck „Zustellung prüfen“).
     * Nur Zustände, die Android der App selbst ohne weitere Berechtigung nennt.
     */
    private fun auffrischen() {
        val nm = getSystemService(NotificationManager::class.java)
        val erlaubt = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        // Auch der Hauptschalter „Alle Rohrpost-Benachrichtigungen“ in den Einstellungen der App zählt.
        val benachrichtigungen = erlaubt && nm?.areNotificationsEnabled() != false
        val akku = getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(packageName) ?: true
        // Seit M9b: Ab Android 14 braucht der Anrufbildschirm auf dem Sperrbildschirm eine eigene Erlaubnis.
        val vollbild = Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE || nm?.canUseFullScreenIntent() != false
        // Akku „Eingeschränkt“ (Pixel: App-Info > Akku). Den Eimer „eingeschränkt“ fragt die App nicht ab: Im
        // Vordergrund ist sie immer „aktiv“, die Antwort wäre nie eine andere.
        val eingeschraenkt = getSystemService(ActivityManager::class.java)?.isBackgroundRestricted == true
        // ENABLED heißt: Datensparmodus ohne Ausnahme für Rohrpost oder „Hintergrunddaten“ der App aus.
        val hintergrunddaten = getSystemService(ConnectivityManager::class.java)?.restrictBackgroundStatus !=
            ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED
        AnrufDienst.kanaele(this)
        hintergrund = Hintergrund(
            benachrichtigungen = benachrichtigungen,
            akku = akku,
            vollbild = vollbild,
            kanalNachrichten = kanalstufe(nm, Melder.KANAL),
            kanalAnrufe = kanalstufe(nm, AnrufDienst.KANAL_KLINGELN),
            eingeschraenkt = eingeschraenkt,
            hintergrunddaten = hintergrunddaten,
            nichtStoeren = nm != null && nm.currentInterruptionFilter > NotificationManager.INTERRUPTION_FILTER_ALL,
        )
    }

    /** Fehlt der Kanal noch, legt die App ihn laut an: das zählt als laut. */
    private fun kanalstufe(nm: NotificationManager?, id: String): Kanalstufe {
        val kanal = nm?.getNotificationChannel(id) ?: return Kanalstufe.LAUT
        return when {
            kanal.importance == NotificationManager.IMPORTANCE_NONE -> Kanalstufe.AUS
            kanal.importance < NotificationManager.IMPORTANCE_HIGH -> Kanalstufe.LEISE
            else -> Kanalstufe.LAUT
        }
    }

    /** Öffnet zu einem Punkt des Selbstchecks genau die Seite von Android, auf der er sich einstellen lässt. */
    private fun einstellen(punkt: Pruefpunkt) {
        when (punkt) {
            Pruefpunkt.BENACHRICHTIGUNGEN -> benachrichtigungenEinschalten()
            Pruefpunkt.KANAL_NACHRICHTEN -> kanalOeffnen(Melder.KANAL)
            Pruefpunkt.KANAL_ANRUFE -> kanalOeffnen(AnrufDienst.KANAL_KLINGELN)
            Pruefpunkt.AKKU -> akkuErlauben()
            Pruefpunkt.EINGESCHRAENKT -> appInfo()
            Pruefpunkt.HINTERGRUNDDATEN -> oeffnen(
                Intent(Settings.ACTION_IGNORE_BACKGROUND_DATA_RESTRICTIONS_SETTINGS, "package:$packageName".toUri()),
                ersatz = ::appInfo,
            )
            Pruefpunkt.PUSH -> zentrale.pushErneut()
            Pruefpunkt.VOLLBILD -> vollbildErlauben()
            Pruefpunkt.NICHT_STOEREN -> oeffnen(Intent(Settings.ACTION_ZEN_MODE_PRIORITY_SETTINGS))
        }
    }

    private fun kanalOeffnen(id: String) {
        oeffnen(
            Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                .putExtra(Settings.EXTRA_CHANNEL_ID, id),
            ersatz = ::benachrichtigungenEinschalten,
        )
    }

    /** App-Info von Android: dort stehen „Akku“ und „Mobile Daten und WLAN“. */
    private fun appInfo() {
        oeffnen(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$packageName".toUri()))
    }

    /** Einmal je Fenster, sobald das Handy eingerichtet ist: erst Benachrichtigungen, dann Akku. */
    private fun erlaubnisseFragen() {
        if (gefragt) return
        gefragt = true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hintergrund.benachrichtigungen) {
            benachrichtigungenFragen.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            akkuFragen()
        }
    }

    /** Von selbst nur ein einziges Mal, danach über „Zustellung prüfen“. */
    private fun akkuFragen() {
        if (hintergrund.akku) return
        lifecycleScope.launch { if (!zentrale.akkuGefragt()) akkuErlauben() }
    }

    /**
     * Fragt Android, ob Rohrpost vom Akkusparen ausgenommen wird (ein Dialog mit Ja und Nein). So kommt Push auch
     * nach Tagen ohne Öffnen der App sofort an. Für Messenger erlaubt (Android: „Acceptable use cases“).
     */
    @SuppressLint("BatteryLife")
    private fun akkuErlauben() {
        val bitte = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, "package:$packageName".toUri())
        try {
            startActivity(bitte)
        } catch (_: ActivityNotFoundException) {
            oeffnen(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

    /** Öffnet die Seite von Android, auf der Rohrpost Anrufe groß auf dem Sperrbildschirm zeigen darf (seit M9b). */
    private fun vollbildErlauben() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            oeffnen(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, "package:$packageName".toUri()))
        }
    }

    /** Fragt noch einmal oder öffnet die Einstellungen der App, wenn Android nicht mehr fragt. */
    private fun benachrichtigungenEinschalten() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)
        ) {
            benachrichtigungenFragen.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            oeffnen(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
        }
    }

    private fun oeffnen(intent: Intent, ersatz: (() -> Unit)? = null) {
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            // Ohne diese Einstellungsseite (sehr altes oder verändertes Android) die allgemeinere oder nur der Hinweis.
            ersatz?.invoke()
        }
    }

    companion object {
        const val AKTION_GESPRAECH = "de.m3n5ch.rohrpost.GESPRAECH"
        const val EXTRA_KONTO = "konto"

        /** Nicht exportierter zweiter Name dieses Fensters (`activity-alias` im Manifest), seit M10b. */
        const val GESPRAECH = "de.m3n5ch.rohrpost.Gespraech"
    }
}
