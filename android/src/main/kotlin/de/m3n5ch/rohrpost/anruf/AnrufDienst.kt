package de.m3n5ch.rohrpost.anruf

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import de.m3n5ch.rohrpost.R
import de.m3n5ch.rohrpost.RohrpostAnwendung
import de.m3n5ch.rohrpost.push.Sperre

/**
 * Hält einen Anruf am Leben (seit M9b), als Dienst im Vordergrund: Benachrichtigung (beim Klingeln als Vollbild,
 * auch bei gesperrtem Handy, mit Klingelton des Handys), Mikrofon im Hintergrund, Bildschirm aus am Ohr. Solange er
 * läuft, beendet Android den Prozess nicht, und der Websocket bleibt offen (Auflegen und ICE kommen nicht dringend).
 * Nicht exportiert, nur die App selbst startet ihn.
 *
 * Typ `phoneCall` erlaubt den Start aus einem Push mit hoher Priorität, braucht aber `MANAGE_OWN_CALLS`. Das
 * Mikrofon (`microphone`) kommt erst dazu, wenn der Mensch im Fenster „Anrufen“ oder „Annehmen“ tippt, denn Android
 * erlaubt es nur aus dem Vordergrund.
 */
class AnrufDienst : Service() {
    private val telefon: Telefon? get() = (application as RohrpostAnwendung).zentrale.telefon
    private val beobachter: (Anrufstand?) -> Unit = ::zeigen
    private var mikrofon = false
    private var nah: PowerManager.WakeLock? = null
    private var beobachtet = false
    private val haupt = Handler(Looper.getMainLooper())

    /** Seit M10b: Bildschirm aus oder entsperrt baut die Benachrichtigung neu (gesperrt ohne Namen, [Sperre]). */
    private var sperre: BroadcastReceiver? = null

    private val geraete = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
            telefon?.tonwegeGeaendert()
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            telefon?.tonwegeGeaendert()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val t = telefon
        if (intent?.action == AKTION_AUFLEGEN) t?.auflegen()
        if (intent?.getBooleanExtra(EXTRA_MIKROFON, false) == true) mikrofon = true
        val stand = t?.stand
        // Android verlangt startForeground in jedem Fall, auch wenn der Anruf schon vorbei ist.
        vorn(stand)
        if (t == null || stand == null) {
            aufhoeren()
            return START_NOT_STICKY
        }
        if (!beobachtet) {
            beobachtet = true
            t.beobachten(beobachter)
            getSystemService(AudioManager::class.java)?.registerAudioDeviceCallback(geraete, haupt)
            sperre = Sperre.beobachten(this, aus = ::leisteNeu, entsperrt = ::leisteNeu)
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        telefon?.nichtMehrBeobachten(beobachter)
        getSystemService(AudioManager::class.java)?.unregisterAudioDeviceCallback(geraete)
        sperre?.let {
            try {
                unregisterReceiver(it)
            } catch (_: IllegalArgumentException) {
                // schon abgemeldet
            }
        }
        sperre = null
        nahAus()
        super.onDestroy()
    }

    private fun zeigen(stand: Anrufstand?) {
        if (stand == null) return aufhoeren()
        vorn(stand)
        // Mit Bild hält niemand das Handy ans Ohr (seit M9c): dann bleibt der Bildschirm an.
        val amOhr = stand.tonweg == Tonweg.OHR && !stand.kamera && !stand.fremdesBild && stand.phase in setOf(
            Anrufphase.WAEHLT, Anrufphase.KLINGELT_DORT, Anrufphase.NIMMT_AN, Anrufphase.LAEUFT, Anrufphase.SUCHT,
        )
        if (amOhr) nahAn() else nahAus()
    }

    /**
     * Nur die Benachrichtigung neu (gesperrt ohne Namen), ohne `startForeground`: Das liefe im Hintergrund und
     * könnte Android dazu bringen, dem laufenden Anruf das Mikrofon zu nehmen.
     */
    private fun leisteNeu() {
        val stand = telefon?.stand ?: return
        getSystemService(NotificationManager::class.java)?.notify(ID, bauen(this, stand))
    }

    private fun vorn(stand: Anrufstand?) {
        val n = bauen(this, stand)
        val darfMikrofon = mikrofon && checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val typ = if (darfMikrofon && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        } else {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL
        }
        try {
            startForeground(ID, n, typ)
        } catch (_: RuntimeException) {
            // Android erlaubt das Mikrofon gerade nicht (App nicht vorn): ohne, der Anruf klingelt trotzdem.
            try {
                startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL)
            } catch (_: RuntimeException) {
                aufhoeren()
            }
        }
    }

    private fun aufhoeren() {
        nahAus()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /** Bildschirm aus, solange das Handy am Ohr ist (Näherungssensor). */
    private fun nahAn() {
        if (nah?.isHeld == true) return
        val pm = getSystemService(PowerManager::class.java) ?: return
        if (!pm.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) return
        nah = pm.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "rohrpost:anruf").also {
            // Mit Zeitgrenze: Hängt ein Anruf ohne Ende, bleibt der Bildschirm nicht ewig aus. Danach ist der Sensor
            // aus, bis die nächste Zustandsänderung des Anrufs nahAn wieder aufruft.
            it.acquire(NAH_MAX_MS)
        }
    }

    private fun nahAus() {
        nah?.let { if (it.isHeld) it.release(PowerManager.RELEASE_FLAG_WAIT_FOR_NO_PROXIMITY) }
        nah = null
    }

    companion object {
        private const val ID = 7
        private const val NAH_MAX_MS = 4 * 60 * 60_000L
        const val KANAL_KLINGELN = "anrufe"
        const val KANAL_GESPRAECH = "anruf"
        private const val AKTION_AUFLEGEN = "de.m3n5ch.rohrpost.AUFLEGEN"
        private const val EXTRA_MIKROFON = "mikrofon"

        /** Startet den Dienst. [mikrofon] nur, wenn der Mensch gerade im Fenster getippt hat (Android verlangt das). */
        fun starten(kontext: Context, mikrofon: Boolean) {
            kanaele(kontext)
            val absicht = Intent(kontext, AnrufDienst::class.java).putExtra(EXTRA_MIKROFON, mikrofon)
            try {
                kontext.startForegroundService(absicht)
            } catch (_: RuntimeException) {
                // Android lässt den Dienst nicht starten (etwa Push ohne hohe Priorität): dann wenigstens die Meldung.
                val stand = (kontext.applicationContext as RohrpostAnwendung).zentrale.telefon?.stand
                kontext.getSystemService(NotificationManager::class.java)?.notify(ID, bauen(kontext, stand))
            }
        }

        /** Zwei Kanäle: Klingeln (laut, mit Klingelton und Vibration, Vollbild) und laufendes Gespräch (still). */
        fun kanaele(kontext: Context) {
            val v = kontext.getSystemService(NotificationManager::class.java) ?: return
            if (v.getNotificationChannel(KANAL_KLINGELN) == null) {
                val k = NotificationChannel(KANAL_KLINGELN, kontext.getString(R.string.kanal_anrufe), NotificationManager.IMPORTANCE_HIGH)
                k.description = kontext.getString(R.string.kanal_anrufe_text)
                k.setSound(
                    RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE),
                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build(),
                )
                k.enableVibration(true)
                k.vibrationPattern = longArrayOf(0, 1000, 1000)
                k.lockscreenVisibility = Notification.VISIBILITY_PRIVATE
                v.createNotificationChannel(k)
            }
            if (v.getNotificationChannel(KANAL_GESPRAECH) == null) {
                val k = NotificationChannel(KANAL_GESPRAECH, kontext.getString(R.string.kanal_anruf), NotificationManager.IMPORTANCE_LOW)
                k.setSound(null, null)
                k.lockscreenVisibility = Notification.VISIBILITY_PRIVATE
                v.createNotificationChannel(k)
            }
        }

        /**
         * Die Benachrichtigung des Anrufs. Klingelt es, ist es eine Anrufbenachrichtigung mit „Annehmen“ und
         * „Ablehnen“ und dem Anrufbildschirm als Vollbild (auch bei gesperrtem Handy), wiederholt laut, bis jemand
         * etwas tut. Auf dem Sperrbildschirm steht in der Leiste nur „Ruft an“, der Name nur im Anrufbildschirm.
         * Seit M10b sorgt Rohrpost dafür selbst ([Sperre]), denn Android verbirgt ihn voreingestellt nicht: Gesperrt
         * steht an Stelle des Namens „Rohrpost“.
         */
        internal fun bauen(kontext: Context, stand: Anrufstand?): Notification {
            val name = if (Sperre.verdeckt(kontext)) {
                kontext.getString(R.string.app_name)
            } else {
                stand?.name?.ifBlank { null } ?: kontext.getString(R.string.ohne_namen)
            }
            val fenster = PendingIntent.getActivity(
                kontext, 1, Intent(kontext, AnrufActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val annehmen = PendingIntent.getActivity(
                kontext, 2,
                Intent(kontext, AnrufActivity::class.java).setAction(AnrufActivity.AKTION_ANNEHMEN).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val auflegen = PendingIntent.getService(
                kontext, 3, Intent(kontext, AnrufDienst::class.java).setAction(AKTION_AUFLEGEN),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val klingelt = stand?.klingelt == true
            val kanal = if (klingelt) KANAL_KLINGELN else KANAL_GESPRAECH
            val oeffentlich = Notification.Builder(kontext, kanal)
                .setSmallIcon(R.drawable.ic_benachrichtigung)
                .setContentTitle(kontext.getString(R.string.app_name))
                .setContentText(kontext.getString(if (klingelt) kommt(stand) else R.string.anruf_laeuft))
                .build()
            val b = Notification.Builder(kontext, kanal)
                .setSmallIcon(R.drawable.ic_benachrichtigung)
                .setColor(kontext.getColor(R.color.blau))
                .setCategory(Notification.CATEGORY_CALL)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setPublicVersion(oeffentlich)
                .setContentIntent(fenster)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentTitle(name)
                .setContentText(kontext.getString(text(stand)))
            val seit = stand?.seit
            if (seit != null) {
                b.setUsesChronometer(true).setWhen(System.currentTimeMillis() - (SystemClock.elapsedRealtime() - seit)).setShowWhen(true)
            }
            if (klingelt) b.setFullScreenIntent(fenster, true)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val person = Person.Builder().setName(name).setImportant(true).build()
                b.style = if (klingelt) {
                    Notification.CallStyle.forIncomingCall(person, auflegen, annehmen)
                } else {
                    Notification.CallStyle.forOngoingCall(person, auflegen)
                }
            } else if (klingelt) {
                b.addAction(Notification.Action.Builder(null, kontext.getString(R.string.ablehnen), auflegen).build())
                b.addAction(Notification.Action.Builder(null, kontext.getString(R.string.annehmen), annehmen).build())
            } else if (stand != null && stand.phase != Anrufphase.VORBEI) {
                b.addAction(Notification.Action.Builder(null, kontext.getString(R.string.auflegen), auflegen).build())
            }
            val n = b.build()
            // Laut wiederholen, bis angenommen oder abgelehnt wird (wie ein Telefon klingelt).
            if (klingelt) n.flags = n.flags or Notification.FLAG_INSISTENT
            return n
        }

        /** Seit M9c: „Videoanruf“ statt „Ruft an“, damit man weiß, dass der andere einen sehen möchte. */
        private fun kommt(stand: Anrufstand?): Int = if (stand?.video == true) R.string.videoanruf_kommt else R.string.anruf_kommt

        private fun text(stand: Anrufstand?): Int = when (stand?.phase) {
            Anrufphase.KLINGELT_HIER -> kommt(stand)
            Anrufphase.WAEHLT -> R.string.anruf_verbindet
            Anrufphase.KLINGELT_DORT -> R.string.anruf_klingelt_dort
            Anrufphase.NIMMT_AN -> R.string.anruf_verbindet
            Anrufphase.LAEUFT -> R.string.anruf_laeuft
            Anrufphase.SUCHT -> R.string.anruf_sucht
            Anrufphase.VORBEI -> if (stand.ende == null) R.string.anruf_woanders else R.string.anruf_vorbei
            null -> R.string.anruf_vorbei
        }
    }
}
