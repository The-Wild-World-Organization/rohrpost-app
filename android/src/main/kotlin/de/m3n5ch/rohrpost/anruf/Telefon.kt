package de.m3n5ch.rohrpost.anruf

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import de.m3n5ch.rohrpost.kern.Anrufart
import de.m3n5ch.rohrpost.kern.Anrufausgang
import de.m3n5ch.rohrpost.kern.Anrufsignal
import de.m3n5ch.rohrpost.kern.Geraeteadresse
import de.m3n5ch.rohrpost.kern.Iceserver
import org.signal.ringrtc.CallId
import org.signal.ringrtc.CallManager
import org.signal.ringrtc.CallManager.CallEndReason
import org.signal.ringrtc.CallManager.CallEvent
import org.signal.ringrtc.CallManager.CallMediaType
import org.signal.ringrtc.CallManager.HangupType
import org.signal.ringrtc.AudioConfig
import org.signal.ringrtc.CallSummary
import org.signal.ringrtc.CameraControl
import org.signal.ringrtc.HttpHeader
import org.signal.ringrtc.Log
import org.signal.ringrtc.NetworkRoute
import org.signal.ringrtc.Remote
import org.signal.ringrtc.VideoCodecConfig
import org.signal.ringrtc.VideoConfig
import org.webrtc.CapturerObserver
import org.webrtc.EglBase
import org.webrtc.PeerConnection
import java.time.Instant
import java.util.UUID
import java.util.concurrent.Executors

/**
 * Was das [Telefon] vom Briefträger braucht. Nur die [de.m3n5ch.rohrpost.Zentrale] setzt es zusammen, so sieht das
 * Telefon weder Ablage noch libsignal.
 */
interface Leitung {
    val eigenesGeraet: Int
    val eigeneIdentitaet: ByteArray
    fun identitaet(konto: String): ByteArray?
    fun name(konto: String): String
    fun istKontakt(konto: String): Boolean
    fun senden(konto: String, signal: Anrufsignal, fertig: (Boolean) -> Unit)
    /** Zugang zum Vermittlungsknoten. Leer, wenn der Server keinen anbietet oder nicht erreichbar ist. */
    fun turn(): List<Iceserver>
    fun vermerken(konto: String, eingehend: Boolean, ausgang: Anrufausgang, dauerMs: Long, video: Boolean, zeit: Long)
    /** Während eines Anrufs (auch beim Klingeln) bleibt der Websocket offen: Nur das Angebot weckt per Push. */
    fun imAnruf(ja: Boolean)
}

/** Ein Gesprächspartner für RingRTC: nur das Konto. */
private class Gegenueber(val konto: String) : Remote {
    override fun recipientEquals(remote: Remote?): Boolean = remote is Gegenueber && remote.konto == konto
    override fun toString(): String = "Gegenueber"
}

/**
 * Voreinstellung von RingRTC (nur VP8). Ausnahme Galaxy S22 5G: Dort kodiert die Hardware nicht. RingRTC sperrte das bis
 * 2.77 selbst, seit 2.79 entscheidet die App.
 */
private fun videoEinstellung() =
    if (Build.MODEL != "SM-S901B") VideoConfig()
    else VideoConfig(VideoCodecConfig(false, true, true, true), VideoCodecConfig(), VideoCodecConfig())

/** Ohne Kamera am Handy (oder wenn sie sich nicht öffnen lässt): Anrufe gehen dann nur mit Ton. */
private object OhneKamera : CameraControl {
    override fun hasCapturer(): Boolean = false
    override fun initCapturer(observer: CapturerObserver) = Unit
    override fun setEnabled(enable: Boolean) = Unit
    override fun flip() = Unit
    override fun setOrientation(orientation: Int?) = Unit
}

/**
 * RingRTC protokolliert über diese Schnittstelle (auch die Meldungen von WebRTC). Rohrpost schreibt nichts davon
 * irgendwohin: Darin stünden Adressen, Zugangsdaten des Vermittlungsknotens und Kennungen (AGENTS.md, Regel 4).
 */
private object Schweigen : Log.Logger {
    override fun v(tag: String?, message: String?, t: Throwable?) = Unit
    override fun d(tag: String?, message: String?, t: Throwable?) = Unit
    override fun i(tag: String?, message: String?, t: Throwable?) = Unit
    override fun w(tag: String?, message: String?, t: Throwable?) = Unit
    override fun e(tag: String?, message: String?, t: Throwable?) = Unit
}

/**
 * Anrufe zu zweit über RingRTC, wie bei Signal: mit Ton seit M9b, mit Bild seit M9c. Rohrpost baut nichts davon nach: RingRTC macht
 * Verbindungsaufbau, Medien und Schlüsseltausch, seine Signale gehen als Bytes über den Kern
 * ([de.m3n5ch.rohrpost.kern.Brieftraeger.anrufSignal]), versiegelt an den Kontakt. Alles, was RingRTC aufruft,
 * läuft nacheinander auf einem eigenen Faden. [stand] ist für die Oberfläche (Compose), der [AnrufDienst] hält
 * währenddessen Benachrichtigung, Klingeln und Mikrofon.
 *
 * Video (seit M9c): Jeder Anruf hat eine Kamera, auch ein Sprachanruf, damit beide jederzeit „Kamera“ einschalten
 * können (RingRTC meldet es dem anderen). Ein Videoanruf beginnt nur mit eingeschalteter Kamera und Lautsprecher.
 * Die Bilder gehen über je eine [Bildweiche] an die Oberfläche, nie in eine Datei. Ist der Anrufbildschirm nicht zu
 * sehen ([sichtbar]), nimmt die Kamera nichts auf und der andere sieht wieder das Bildchen.
 */
class Telefon(private val kontext: Context, private val leitung: Leitung) {
    private val faden = Executors.newSingleThreadExecutor { r -> Thread(r, "Telefon").apply { isDaemon = true } }
    private val haupt = Handler(Looper.getMainLooper())
    private var verwaltung: CallManager? = null

    /** Gemeinsamer Zeichenkontext für Kamera, Kodierer von RingRTC und die Bildflächen der Oberfläche. */
    internal val egl: EglBase by lazy { EglBase.create() }
    internal val eigenesBild = Bildweiche()
    internal val fremdesBild = Bildweiche()

    /** Anrufbildschirm nicht zu sehen: Kamera pausiert (auf dem Faden des Telefons gelesen). */
    @Volatile private var verdeckt = false

    /** Ob das zuletzt angekommene Angebot ein Videoanruf war, für den Vermerk eines verpassten Anrufs. */
    @Volatile private var angebotVideo = false
    private val ton by lazy { Tonanlage(kontext) }

    /** Der laufende Anruf, `null` ohne Anruf. Nur auf dem Hauptfaden geschrieben. */
    var stand: Anrufstand? by mutableStateOf(null)
        private set

    // Nur auf dem Faden des Telefons:
    private var anruf: CallId? = null
    private var gegenueber: String? = null
    private var eingehend = false
    private var angenommen = false
    private var verbundenSeit: Long? = null
    private var beginn = 0L
    private var vermerkt = false
    private var video = false
    private var kamera: Kamera? = null

    private val beobachter = mutableListOf<(Anrufstand?) -> Unit>()

    /** Für den [AnrufDienst]: meldet jede Änderung von [stand] (auf dem Hauptfaden). */
    fun beobachten(b: (Anrufstand?) -> Unit) {
        beobachter += b
        b(stand)
    }

    fun nichtMehrBeobachten(b: (Anrufstand?) -> Unit) {
        beobachter -= b
    }

    private fun setzen(neu: Anrufstand?) = haupt.post {
        stand = neu
        beobachter.toList().forEach { it(neu) }
    }

    private fun aendern(block: (Anrufstand) -> Anrufstand) = haupt.post {
        val alt = stand ?: return@post
        val neu = block(alt)
        stand = neu
        beobachter.toList().forEach { it(neu) }
    }

    /** RingRTC einmal je Prozess anwerfen, erst beim ersten Anruf (lädt WebRTC, etwa 30 MB). */
    private fun verwaltung(): CallManager? {
        verwaltung?.let { return it }
        return try {
            if (!gestartet) {
                CallManager.initialize(kontext.applicationContext, Schweigen, emptyMap())
                gestartet = true
            }
            CallManager.createCallManager(Ruecklauf(), egl, AudioConfig()).also { verwaltung = it }
        } catch (_: Throwable) {
            null
        }
    }

    // --- Aus der Oberfläche ---------------------------------------------------------------------------------

    /**
     * Ruft [konto] an, einen Kontakt, mit [video] als Videoanruf (Kamera muss erlaubt sein, das fragt die Oberfläche
     * vorher). Läuft schon ein Anruf, passiert nichts.
     */
    fun anrufen(konto: String, video: Boolean = false) {
        if (stand != null) return
        val name = leitung.name(konto)
        val mitBild = video && Kamera.erlaubt(kontext)
        // Gleich in den Modus für Gespräche: Freiton und Stimme kommen dann aus der Hörmuschel (oder Bluetooth),
        // beim Videoanruf aus dem Lautsprecher, denn das Handy ist vor dem Gesicht.
        ton.gespraech()
        if (mitBild) fuerVideo()
        stand = Anrufstand(
            konto, name, eingehend = false, phase = Anrufphase.WAEHLT, tonweg = ton.aktuell(), tonwege = ton.verfuegbar(),
            video = mitBild, kamera = mitBild,
        )
        AnrufDienst.starten(kontext, mikrofon = true)
        faden.execute {
            val v = verwaltung()
            if (v == null || anruf != null || !leitung.istKontakt(konto)) {
                beenden(konto, false, Anrufausgang.GESCHEITERT)
                return@execute
            }
            neuerAnruf(konto, eingehend = false, video = mitBild)
            // Ohne Vermittlungsknoten kommt keine Verbindung zustande (hideIp): gar nicht erst klingeln lassen.
            if (iceServer().isEmpty()) {
                beenden(konto, false, Anrufausgang.GESCHEITERT)
                return@execute
            }
            try {
                v.call(Gegenueber(konto), if (mitBild) CallMediaType.VIDEO_CALL else CallMediaType.AUDIO_CALL, leitung.eigenesGeraet)
            } catch (_: Exception) {
                beenden(konto, false, Anrufausgang.GESCHEITERT)
            }
        }
    }

    /** „Annehmen“ (nur, wenn es hier klingelt). Das Mikrofon muss erlaubt sein, das fragt die Oberfläche vorher. */
    fun annehmen() {
        val s = stand ?: return
        if (!s.klingelt) return
        // Ein Videoanruf geht mit Kamera weiter, wenn sie erlaubt ist, sonst nur mit Ton (die Kamera lässt sich
        // im Gespräch noch einschalten).
        val mitBild = s.video && s.kameras > 0 && Kamera.erlaubt(kontext)
        ton.gespraech()
        if (mitBild) fuerVideo()
        stand = s.copy(phase = Anrufphase.NIMMT_AN, tonweg = ton.aktuell(), tonwege = ton.verfuegbar(), kamera = mitBild)
        AnrufDienst.starten(kontext, mikrofon = true)
        faden.execute {
            val id = anruf ?: return@execute
            angenommen = true
            versuchen { verwaltung?.acceptCall(id) }
            if (mitBild) videoAbgleichen()
        }
    }

    /** „Ablehnen“ beim Klingeln und „Auflegen“ im Gespräch sind dasselbe für RingRTC. */
    fun auflegen() {
        if (stand == null) return
        faden.execute {
            if (anruf == null && gegenueber == null) {
                haupt.post { ton.ende() }
                setzen(null)
                return@execute
            }
            versuchen { verwaltung?.hangup() }
        }
    }

    fun stumm(ja: Boolean) {
        val s = stand ?: return
        stand = s.copy(stumm = ja)
        faden.execute { if (verbundenSeit != null) versuchen { verwaltung?.setAudioEnable(!ja) } }
    }

    /**
     * „Kamera“ ein oder aus, jederzeit im Anruf, auch in einem Sprachanruf (die Kamera muss erlaubt sein, das fragt
     * die Oberfläche vorher). Mit Kamera geht der Ton auf den Lautsprecher, wenn er gerade an der Hörmuschel ist.
     */
    fun kamera(an: Boolean) {
        val s = stand ?: return
        if (s.klingelt || s.phase == Anrufphase.VORBEI) return
        val ja = an && s.kameras > 0 && Kamera.erlaubt(kontext)
        if (ja) fuerVideo()
        stand = s.copy(kamera = ja, tonweg = ton.aktuell(), tonwege = ton.verfuegbar())
        faden.execute { videoAbgleichen() }
    }

    /** „Umdrehen“: Kamera vorn oder hinten. */
    fun umdrehen() {
        if (stand?.kamera != true) return
        faden.execute { kamera?.flip() }
    }

    /**
     * Der Anrufbildschirm ist zu sehen oder nicht (Fenster im Vordergrund). Nicht zu sehen nimmt die Kamera nichts
     * auf, und der andere sieht wieder das Bildchen, bis der Bildschirm wieder da ist.
     */
    fun sichtbar(ja: Boolean) {
        verdeckt = !ja
        faden.execute {
            kamera?.pausieren(!ja)
            videoAbgleichen()
        }
    }

    fun tonweg(weg: Tonweg) {
        val s = stand ?: return
        ton.waehlen(weg)
        stand = s.copy(tonweg = ton.aktuell(), tonwege = ton.verfuegbar())
    }

    /** Wird vom [AnrufDienst] gerufen, wenn sich Kopfhörer oder Bluetooth ändern. */
    internal fun tonwegeGeaendert() = aendern { it.copy(tonweg = ton.aktuell(), tonwege = ton.verfuegbar()) }

    // --- Aus dem Kern ---------------------------------------------------------------------------------------

    /** Ein Anrufsignal ist angekommen (Faden des Briefträgers). Nur von Kontakten, der Kern prüft das schon. */
    fun signal(von: Geraeteadresse, signal: Anrufsignal, alterMs: Long, identitaet: ByteArray) {
        faden.execute {
            val v = verwaltung() ?: return@execute
            val wer = Gegenueber(von.konto)
            val id = CallId(signal.anruf)
            val daten = signal.daten
            versuchen {
                when (signal.art) {
                    Anrufart.ANGEBOT -> {
                        angebotVideo = signal.video
                        val art = if (signal.video) CallMediaType.VIDEO_CALL else CallMediaType.AUDIO_CALL
                        val angebot = Anrufregeln.einziges(daten) ?: return@versuchen
                        v.receivedOffer(
                            id, wer, von.geraet, angebot, alterMs / 1000, art, leitung.eigenesGeraet,
                            Anrufregeln.ohneTyp(identitaet), Anrufregeln.ohneTyp(leitung.eigeneIdentitaet),
                        )
                    }
                    Anrufart.ANTWORT -> {
                        val antwort = Anrufregeln.einziges(daten) ?: return@versuchen
                        v.receivedAnswer(
                            id, wer, von.geraet, antwort, Anrufregeln.ohneTyp(identitaet), Anrufregeln.ohneTyp(leitung.eigeneIdentitaet),
                        )
                    }
                    Anrufart.ICE -> v.receivedIceCandidates(id, wer, von.geraet, daten)
                    Anrufart.AUFLEGEN -> {
                        val art = HangupType.entries.getOrNull(signal.auflegen) ?: HangupType.NORMAL
                        v.receivedHangup(id, wer, von.geraet, art, signal.geraet)
                    }
                    Anrufart.BESETZT -> v.receivedBusy(id, wer, von.geraet)
                }
            }
        }
    }

    // --- intern (Faden des Telefons) ------------------------------------------------------------------------

    private fun neuerAnruf(konto: String, eingehend: Boolean, video: Boolean) {
        gegenueber = konto
        this.eingehend = eingehend
        this.video = video
        angenommen = false
        verbundenSeit = null
        beginn = System.currentTimeMillis()
        vermerkt = false
        leitung.imAnruf(true)
    }

    private fun beenden(konto: String, eingehend: Boolean, ausgang: Anrufausgang?, dauerMs: Long = 0) {
        if (!vermerkt && ausgang != null) {
            vermerkt = true
            versuchen { leitung.vermerken(konto, eingehend, ausgang, dauerMs, video, if (beginn > 0) beginn else System.currentTimeMillis()) }
        }
        kamera?.freigeben()
        kamera = null
        anruf = null
        gegenueber = null
        verbundenSeit = null
        beginn = 0
        leitung.imAnruf(false)
        // Die Größe des fremden Bilds gilt nur für diesen Anruf, der nächste beginnt ohne.
        haupt.post { ton.ende(); fremdesBild.groesse = 0 to 0 }
        aendern { it.copy(phase = Anrufphase.VORBEI, ende = ausgang, kamera = false, fremdesBild = false) }
        // Der Bildschirm zeigt kurz, wie es ausging, dann schließt er sich.
        haupt.postDelayed({ if (stand?.phase == Anrufphase.VORBEI) setzen(null) }, ZEIGEN_MS)
    }

    /** Beim Videoanruf geht der Ton auf den Lautsprecher, außer Kopfhörer oder Bluetooth sind dran. Hauptfaden. */
    private fun fuerVideo() {
        if (ton.aktuell() == Tonweg.OHR) ton.waehlen(Tonweg.LAUTSPRECHER)
    }

    /** Sagt RingRTC (und damit dem anderen), ob das eigene Bild gerade geht: Kamera an und Bildschirm zu sehen. */
    private fun videoAbgleichen() {
        if (anruf == null) return
        val an = stand?.kamera == true && !verdeckt
        versuchen { verwaltung?.setVideoEnable(an, false) }
    }

    /** Nur Wege über den Vermittlungsknoten (seit M10c, [Anrufregeln.vermittlung]). Leer: kein Anruf möglich. */
    private fun iceServer(): List<PeerConnection.IceServer> = try {
        Anrufregeln.vermittlung(leitung.turn()).map { s ->
            val b = PeerConnection.IceServer.builder(s.adressen)
            s.benutzer?.let { b.setUsername(it) }
            s.kennwort?.let { b.setPassword(it) }
            b.createIceServer()
        }
    } catch (_: Exception) {
        emptyList()
    }

    private inline fun versuchen(block: () -> Unit) {
        try {
            block()
        } catch (_: Exception) {
            // bewusst still: keine Inhalte in Logs (Regel 4). RingRTC meldet das Ende über onCallEnded.
        }
    }

    /** Rückmeldungen von RingRTC (eigene Fäden), weiter auf den Faden des Telefons. */
    private inner class Ruecklauf : CallManager.Observer {
        override fun onStartCall(remote: Remote?, callId: CallId, isOutgoing: Boolean, callMediaType: CallMediaType?) {
            faden.execute {
                val konto = (remote as? Gegenueber)?.konto ?: return@execute
                val v = verwaltung ?: return@execute
                // Seit M10c nur über den Vermittlungsknoten. Fehlt er gerade, klingelt es hier nicht erst, sondern der
                // Anruf steht gleich als „keine Verbindung“ im Verlauf.
                val ice = iceServer()
                if (ice.isEmpty()) {
                    versuchen { v.drop(callId) }
                    if (!isOutgoing) neuerAnruf(konto, eingehend = true, video = callMediaType == CallMediaType.VIDEO_CALL)
                    beenden(konto, !isOutgoing, Anrufausgang.GESCHEITERT)
                    return@execute
                }
                val k = try {
                    Kamera(kontext, egl) { vorn -> aendern { it.copy(vorn = vorn) } }.takeIf { it.hasCapturer() }
                } catch (_: RuntimeException) {
                    null
                }
                k?.pausieren(verdeckt)
                val anzahl = k?.anzahl ?: 0
                val vorn = k?.istVorn ?: true
                if (!isOutgoing) {
                    neuerAnruf(konto, eingehend = true, video = callMediaType == CallMediaType.VIDEO_CALL)
                    setzen(
                        Anrufstand(
                            konto, leitung.name(konto), eingehend = true, phase = Anrufphase.KLINGELT_HIER,
                            video = video, kameras = anzahl, vorn = vorn,
                        ),
                    )
                    haupt.post {
                        AnrufDienst.starten(kontext, mikrofon = false)
                        // Ist Rohrpost gerade zu sehen, gleich der Anrufbildschirm. Sonst zeigt Android ihn über die
                        // Benachrichtigung (gesperrt als Vollbild, entsperrt oben mit „Annehmen“ und „Ablehnen“).
                        AnrufActivity.oeffnen(kontext)
                    }
                } else {
                    aendern { it.copy(kameras = anzahl, vorn = vorn, kamera = it.kamera && k != null) }
                }
                anruf = callId
                kamera = k
                // Ein Videoanruf von hier zeigt das eigene Bild schon, während es beim anderen klingelt.
                val gleichMitBild = isOutgoing && video && k != null && Kamera.erlaubt(kontext) && !verdeckt
                try {
                    v.proceed(
                        callId, eigenesBild, fremdesBild, k ?: OhneKamera, ice,
                        // hideIp: immer über den Vermittlungsknoten, keiner sieht die Netzadresse des anderen
                        // (Befund 6 aus M10b, Entscheidung des Eigentümers vom 07.12.2026). Ohne TURN kein Anruf.
                        true, CallManager.DataMode.NORMAL, null, videoEinstellung(), null,
                        // enableAudioAdaptation: neu in RingRTC 2.79.0, bleibt aus (Verhalten wie bisher).
                        false, gleichMitBild, null,
                    )
                } catch (_: Exception) {
                    versuchen { v.drop(callId) }
                }
            }
        }

        override fun onCallEvent(remote: Remote?, event: CallEvent) {
            faden.execute {
                val konto = (remote as? Gegenueber)?.konto ?: return@execute
                when (event) {
                    CallEvent.LOCAL_RINGING -> Unit
                    CallEvent.REMOTE_RINGING -> {
                        aendern { it.copy(phase = Anrufphase.KLINGELT_DORT) }
                        haupt.post { ton.freiton(true) }
                    }
                    CallEvent.LOCAL_CONNECTED, CallEvent.REMOTE_CONNECTED -> {
                        if (verbundenSeit == null) verbundenSeit = SystemClock.elapsedRealtime()
                        val seit = verbundenSeit
                        val stumm = stand?.stumm ?: false
                        versuchen { verwaltung?.setAudioEnable(!stumm) }
                        videoAbgleichen()
                        haupt.post {
                            ton.freiton(false)
                            ton.gespraech()
                        }
                        aendern { it.copy(phase = Anrufphase.LAEUFT, seit = seit, tonweg = ton.aktuell(), tonwege = ton.verfuegbar()) }
                    }
                    CallEvent.REMOTE_VIDEO_ENABLE -> aendern { it.copy(fremdesBild = true) }
                    CallEvent.REMOTE_VIDEO_DISABLE -> aendern { it.copy(fremdesBild = false) }
                    CallEvent.RECONNECTING -> aendern { it.copy(phase = Anrufphase.SUCHT) }
                    CallEvent.RECONNECTED -> aendern { it.copy(phase = Anrufphase.LAEUFT) }
                    // Ein Anruf, der hier nicht klingeln konnte: zu alt angekommen oder während eines anderen Anrufs.
                    CallEvent.RECEIVED_OFFER_EXPIRED, CallEvent.RECEIVED_OFFER_WHILE_ACTIVE ->
                        versuchen { leitung.vermerken(konto, true, Anrufausgang.VERPASST, 0, angebotVideo, System.currentTimeMillis()) }
                    else -> Unit
                }
            }
        }

        override fun onCallEnded(remote: Remote?, reason: CallEndReason, summary: CallSummary) {
            faden.execute {
                val konto = (remote as? Gegenueber)?.konto ?: return@execute
                if (konto != gegenueber) return@execute
                val seit = verbundenSeit
                val dauer = if (seit != null) SystemClock.elapsedRealtime() - seit else 0L
                val ausgang = Anrufregeln.ausgang(eingehend, seit != null, angenommen, reason)
                if (!eingehend && ausgang == Anrufausgang.BESETZT) haupt.post { ton.besetzt() }
                beenden(konto, eingehend, ausgang, if (ausgang == Anrufausgang.GESPROCHEN) dauer else 0)
            }
        }

        override fun onCallConcluded(remote: Remote?) = Unit

        override fun onNetworkRouteChanged(remote: Remote?, networkRoute: NetworkRoute?) = Unit
        override fun onAudioLevels(remote: Remote?, capturedLevel: Int, receivedLevel: Int) = Unit
        override fun onLowBandwidthForVideo(remote: Remote?, recovered: Boolean) = Unit

        override fun onSendOffer(callId: CallId, remote: Remote?, remoteDeviceId: Int?, broadcast: Boolean?, opaque: ByteArray, callMediaType: CallMediaType?) =
            senden(callId, remote, remoteDeviceId, broadcast, Anrufart.ANGEBOT, listOf(opaque), video = callMediaType == CallMediaType.VIDEO_CALL)

        override fun onSendAnswer(callId: CallId, remote: Remote?, remoteDeviceId: Int?, broadcast: Boolean?, opaque: ByteArray) =
            senden(callId, remote, remoteDeviceId, broadcast, Anrufart.ANTWORT, listOf(opaque))

        override fun onSendIceCandidates(callId: CallId, remote: Remote?, remoteDeviceId: Int?, broadcast: Boolean?, iceCandidates: MutableList<ByteArray>?) {
            val liste = iceCandidates.orEmpty()
            if (liste.isEmpty()) return
            liste.chunked(Anrufsignal.MAX_ICE).forEach { senden(callId, remote, remoteDeviceId, broadcast, Anrufart.ICE, it) }
        }

        override fun onSendHangup(callId: CallId, remote: Remote?, remoteDeviceId: Int?, broadcast: Boolean?, hangupType: HangupType, deviceId: Int?) =
            senden(callId, remote, remoteDeviceId, broadcast, Anrufart.AUFLEGEN, emptyList(), auflegen = hangupType.ordinal, geraet = deviceId ?: 0)

        override fun onSendBusy(callId: CallId, remote: Remote?, remoteDeviceId: Int?, broadcast: Boolean?) =
            senden(callId, remote, remoteDeviceId, broadcast, Anrufart.BESETZT, emptyList())

        // Gruppenanrufe gibt es in Rohrpost nicht (Entscheidung des Eigentümers vom 07.12.2026).
        override fun onSendCallMessage(recipientUuid: UUID, message: ByteArray, urgency: CallManager.CallMessageUrgency) = Unit
        override fun onSendCallMessageToGroup(groupId: ByteArray, message: ByteArray, urgency: CallManager.CallMessageUrgency, overrideRecipients: MutableList<UUID>) = Unit
        override fun onSendCallMessageToAdhocGroup(message: ByteArray, urgency: CallManager.CallMessageUrgency, expiration: Instant?, recipientsToEndorsements: MutableMap<UUID, ByteArray>) = Unit
        override fun onGroupCallRingUpdate(groupId: ByteArray, ringId: Long, sender: UUID, update: CallManager.RingUpdate?, messageTimestamp: Long?) = Unit

        /** RingRTC fragt nur für Gruppenanrufe ins Netz. Rohrpost spricht nur mit dem eigenen Server (Regel 6). */
        override fun onSendHttpRequest(requestId: Long, url: String, method: CallManager.HttpMethod, headers: MutableList<HttpHeader>?, body: ByteArray?) {
            faden.execute { versuchen { verwaltung?.httpRequestFailed(requestId) } }
        }

        private fun senden(
            callId: CallId,
            remote: Remote?,
            remoteDeviceId: Int?,
            broadcast: Boolean?,
            art: Anrufart,
            daten: List<ByteArray>,
            video: Boolean = false,
            auflegen: Int = 0,
            geraet: Int = 0,
        ) {
            val konto = (remote as? Gegenueber)?.konto ?: return
            val ziel = if (broadcast == true) null else remoteDeviceId?.takeIf { it in 1..127 }
            val signal = try {
                Anrufsignal(callId.longValue(), art, daten, video, auflegen, geraet, ziel)
            } catch (_: IllegalArgumentException) {
                faden.execute { versuchen { verwaltung?.messageSendFailure(callId) } }
                return
            }
            leitung.senden(konto, signal) { ok ->
                faden.execute { versuchen { if (ok) verwaltung?.messageSent(callId) else verwaltung?.messageSendFailure(callId) } }
            }
        }
    }

    private companion object {
        @Volatile var gestartet = false

        /** So lange zeigt der Anrufbildschirm, wie der Anruf ausging. */
        const val ZEIGEN_MS = 2_500L
    }
}
