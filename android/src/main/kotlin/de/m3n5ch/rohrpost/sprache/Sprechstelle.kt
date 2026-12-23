package de.m3n5ch.rohrpost.sprache

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import android.view.Surface
import androidx.camera.core.SurfaceRequest
import androidx.lifecycle.LifecycleOwner
import de.m3n5ch.rohrpost.video.Videoaufnahme
import de.m3n5ch.rohrpost.video.Videobild
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaDataSource
import android.media.MediaPlayer
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import de.m3n5ch.rohrpost.ui.Aufnahmestand
import de.m3n5ch.rohrpost.ui.Sprachvorschau
import de.m3n5ch.rohrpost.ui.Sprechhinweis
import de.m3n5ch.rohrpost.ui.Wiedergabestand
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Aufnehmen und Abspielen von Sprachnachrichten (seit M6c), für die Oberfläche. Alle Aufrufe auf dem Faden der
 * Oberfläche ([bereich]). Aufnahmen und abgespielte Nachrichten liegen nur im Arbeitsspeicher und werden danach
 * überschrieben (AGENTS.md, Regel 5). Es spielt immer höchstens eine Nachricht, und Aufnehmen hält sie an.
 *
 * Seit dem Paket „Aufnahme erst nach Hochziehen“ wie in gängigen Messengern: Erst Drücken und Hochziehen auf
 * „Sprechen“ beginnt die Aufnahme (ein bloßer Tipp zeigt nur [hochziehen]), sie läuft weiter, wenn der Finger loslässt, „Stopp“ macht daraus eine Vorschau je Gespräch
 * ([vorschau]), erst „Senden“ schickt. Nichts verschwindet still: Wer die App oder das Gespräch während der
 * Aufnahme verlässt, findet sie als Vorschau wieder, und was sich nicht aufnehmen oder senden lässt, sagt ein
 * Hinweis. Eine Vorschau, die nicht hinausging, bleibt stehen.
 *
 * Seit dem Paket „Videonotizen“ ebenso für kurze runde Videos mit der Kamera vorn ([beginnenVideo],
 * [Videoaufnahme]): gleiche Geste auf „Video“, gleiche Vorschau, gleiche Wiedergabe, das Bild kommt über
 * [bildflaeche] auf die runde Fläche der Blase.
 *
 * Seit dem Paket „Bildschirm am Ohr“: Spielt eine Sprachnachricht (keine Videonotiz) und kommt das Handy ans Ohr,
 * geht der Bildschirm aus und der Ton wechselt an die Hörmuschel ([Ohrnaehe]). Dafür baut die Stelle den Spieler
 * an derselben Stelle neu, etwas zurück, damit nichts fehlt. Weg vom Ohr hält die Nachricht an.
 */
class Sprechstelle(
    private val kontext: Context,
    private val bereich: CoroutineScope,
    /** Die geprüft entschlüsselte Sprachnachricht hinter einer Blase, `null`, wenn sie nicht da ist. */
    private val bytes: suspend (String) -> ByteArray?,
    /** Schickt eine Aufnahme an ein Konto (`true` am Ende: Videonotiz) und überschreibt die Bytes danach. `true` heißt im Ausgang. */
    private val senden: suspend (String, ByteArray, Long, Boolean) -> Boolean,
    /** Seit dem Paket „Angehört“: Die Nachricht hinter der Blase spielt gerade zum ersten Mal hörbar los. */
    private val angehoert: (String) -> Unit = {},
) {
    /** Die laufende Aufnahme, sonst `null`. Sie gehört zum Gespräch [aufnahmeFuer]. */
    var aufnahme: Aufnahmestand? by mutableStateOf(null)
        private set

    /** Das Gespräch, für das gerade aufgenommen wird. */
    var aufnahmeFuer: String? by mutableStateOf(null)
        private set

    var wiedergabe: Wiedergabestand by mutableStateOf(Wiedergabestand())
        private set

    /** Ein Satz unter dem Schreibfeld, verschwindet nach ein paar Sekunden. */
    var hinweis: Sprechhinweis? by mutableStateOf(null)
        private set

    /** Das Gespräch, zu dem [hinweis] gehört, `null` für alle. */
    var hinweisFuer: String? by mutableStateOf(null)
        private set

    /** Bei einer Videonotiz: das Bild der Kamera für den runden Sucher, solange sie läuft. */
    var videoFlaeche: SurfaceRequest? by mutableStateOf(null)
        private set

    /** Fertige Aufnahmen, die noch nicht hinausgingen, je Gespräch. */
    private val entwuerfe = mutableStateMapOf<String, Entwurf>()

    private var laufend: Lauf? = null

    /** Flächen der runden Blasen, auf die eine Videonotiz spielen kann, je Schlüssel. */
    private val flaechen = HashMap<String, Surface>()

    /** Gespräche, deren Aufnahme gerade zur Vorschau wird. So lange beginnt keine neue, das Mikrofon ist noch belegt. */
    private val fertigend = mutableSetOf<String>()
    private var nummer = 0
    private var seit = 0L
    private var hinweisWeg: Job? = null

    private var spieler: MediaPlayer? = null
    private var quelle: Speicherquelle? = null
    private var takt: Job? = null
    private val ton = kontext.getSystemService(AudioManager::class.java)
    private var fokus: AudioFocusRequest? = null

    /** Ob die laufende Wiedergabe eine Sprachnachricht ist (nur dann zählt das Ohr). */
    private var sprache = false

    /** Ob das Handy gerade am Ohr ist und der Ton aus der Hörmuschel kommt. */
    private var amOhr = false
    private val ohr = Ohrnaehe(kontext, ::ohrWechsel)

    /** Aufnahme im Arbeitsspeicher, [aac] (bei Videonotizen MP4) wird beim Löschen und nach dem Senden überschrieben. */
    private class Entwurf(
        val aac: ByteArray,
        val dauerMs: Long,
        val sendet: Boolean = false,
        val video: Boolean = false,
        val bild: Bitmap? = null,
    ) {
        override fun toString(): String = "Entwurf"

        fun mit(sendet: Boolean) = Entwurf(aac, dauerMs, sendet, video, bild)
    }

    /** Eine laufende Aufnahme, Ton oder Video. [beenden] wartet und liefert Bytes und Länge, `null` bei Fehler. */
    private class Lauf(val video: Boolean, val beenden: () -> Pair<ByteArray, Long>?, val verwerfen: () -> Unit)

    /** Videonotizen gibt es ab Android 11, denn erst dort bleibt die Datei im Arbeitsspeicher (`memfd_create`). */
    fun videoMoeglich(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

    /** Kamera und Mikrofon erlaubt. */
    fun videoErlaubt(): Boolean = erlaubt() &&
        ContextCompat.checkSelfPermission(kontext, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    /** Antwort auf die Frage nach Kamera und Mikrofon für eine Videonotiz. */
    fun videoErlaubnis() {
        zeigen(if (videoErlaubt()) Sprechhinweis.VIDEO_JETZT else Sprechhinweis.KAMERA_FEHLT)
    }

    fun erlaubt(): Boolean =
        ContextCompat.checkSelfPermission(kontext, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** Antwort auf die Frage nach dem Mikrofon. */
    fun erlaubnis(ja: Boolean) {
        zeigen(if (ja) Sprechhinweis.JETZT_SPRECHEN else Sprechhinweis.MIKROFON_FEHLT)
    }

    /** „Sprechen“ nur angetippt, nicht hochgezogen: sagt, wie es geht. Eine laufende Aufnahme bleibt unberührt. */
    fun hochziehen(konto: String, video: Boolean = false) {
        if (laufend == null) zeigen(if (video) Sprechhinweis.VIDEO_HOCHZIEHEN else Sprechhinweis.HOCHZIEHEN, konto)
    }

    /** Die Vorschau für [konto], sonst `null`. */
    fun vorschau(konto: String): Sprachvorschau? = entwuerfe[konto]?.let { Sprachvorschau(it.dauerMs, it.sendet, it.video) }

    /** Das erste Bild der Videonotiz in der Vorschau von [konto], sonst `null`. */
    fun vorschauBild(konto: String): Bitmap? = entwuerfe[konto]?.bild

    /**
     * Die runde Fläche einer Blase (oder der Vorschau) unter [schluessel] ist da ([flaeche]) oder weg (`null`).
     * Spielt dort gerade die Videonotiz, bekommt der Spieler sie sofort.
     */
    fun bildflaeche(schluessel: String, flaeche: Surface?, weg: Surface? = null) {
        if (flaeche == null) {
            // Nur die Fläche abmelden, die wirklich verschwindet, nicht eine neuere unter demselben Schlüssel.
            if (flaechen[schluessel] !== weg) return
            flaechen.remove(schluessel)
        } else {
            flaechen[schluessel] = flaeche
        }
        if (wiedergabe.schluessel == schluessel) {
            try {
                spieler?.setSurface(flaeche)
            } catch (_: Exception) {
            }
        }
    }

    /** Schlüssel, unter dem die Vorschau von [konto] in [wiedergabe] spielt. Blasen haben nie diese Form. */
    fun vorschauSchluessel(konto: String): String = VORSCHAU + konto

    /**
     * „Sprechen“ hochgezogen: Aufnahme für [konto] beginnt. Steht dort noch eine Vorschau, bleibt sie, nichts
     * beginnt. Liefert, ob die Aufnahme begonnen hat (nur dann vibriert der Knopf).
     */
    fun beginnen(konto: String): Boolean {
        if (laufend != null || !erlaubt() || entwuerfe.containsKey(konto) || fertigend.isNotEmpty()) return false
        anhalten()
        hinweis = null
        hinweisFuer = null
        val meine = ++nummer
        val a = Aufnahme(
            pegel = { p, ms -> bereich.launch { if (nummer == meine && laufend != null) aufnahme = Aufnahmestand(ms, p) } },
            // Die längste Aufnahme ist erreicht: Sie wird zur Vorschau wie nach „Stopp“.
            voll = { bereich.launch { if (nummer == meine) stoppen() } },
        )
        laufend = Lauf(false, { a.beenden()?.let { it.aac to it.dauerMs } }, a::verwerfen)
        aufnahmeFuer = konto
        seit = SystemClock.elapsedRealtime()
        aufnahme = Aufnahmestand()
        a.starten()
        return true
    }

    /**
     * „Video“ hochgezogen (Paket „Videonotizen“): Videonotiz für [konto] beginnt, die Kamera hängt an [besitzer]
     * (geht er in den Hintergrund, ruft die Oberfläche [ruhe]). Sonst wie [beginnen].
     */
    fun beginnenVideo(konto: String, besitzer: LifecycleOwner): Boolean {
        if (!videoMoeglich()) return false
        if (laufend != null || !videoErlaubt() || entwuerfe.containsKey(konto) || fertigend.isNotEmpty()) return false
        anhalten()
        hinweis = null
        hinweisFuer = null
        val meine = ++nummer
        val a = try {
            Videoaufnahme(
                kontext,
                besitzer,
                pegel = { p, ms -> bereich.launch { if (nummer == meine && laufend != null) aufnahme = Aufnahmestand(ms, p, video = true) } },
                voll = { bereich.launch { if (nummer == meine) stoppen() } },
                flaeche = { f -> if (nummer == meine) videoFlaeche = f },
                // Kamera belegt (etwa im Anruf), kein Mikrofon oder kein Encoder: sofort und ehrlich sagen.
                kaputt = {
                    bereich.launch {
                        if (nummer == meine && laufend != null) {
                            verwerfen()
                            zeigen(Sprechhinweis.AUFNAHME_FEHLER, konto)
                        }
                    }
                },
            )
        } catch (_: Exception) {
            zeigen(Sprechhinweis.AUFNAHME_FEHLER, konto)
            return false
        }
        laufend = Lauf(true, { a.beenden()?.let { it.mp4 to it.dauerMs } }, a::verwerfen)
        aufnahmeFuer = konto
        seit = SystemClock.elapsedRealtime()
        aufnahme = Aufnahmestand(video = true)
        try {
            a.starten()
        } catch (_: Exception) {
            verwerfen()
            zeigen(Sprechhinweis.AUFNAHME_FEHLER, konto)
            return false
        }
        return true
    }

    /** „Stopp“: Aus der Aufnahme wird die Vorschau. Zu kurz oder gescheitert sagt ein Hinweis. */
    fun stoppen() {
        val a = laufend ?: return
        val konto = aufnahmeFuer ?: return
        laufend = null
        aufnahmeFuer = null
        aufnahme = null
        videoFlaeche = null
        if (SystemClock.elapsedRealtime() - seit < Sprache.MIN_MS) {
            a.verwerfen()
            zeigen(if (a.video) Sprechhinweis.VIDEO_ZU_KURZ else Sprechhinweis.ZU_KURZ, konto)
            return
        }
        fertigend += konto
        bereich.launch {
            val e = try {
                withContext(Dispatchers.Default) { a.beenden() }
            } catch (abbruch: CancellationException) {
                // Die Aufnahme endet trotzdem, ihr Ergebnis wird überschrieben (Regel 5).
                a.verwerfen()
                throw abbruch
            } finally {
                fertigend -= konto
            }
            if (e == null) {
                zeigen(Sprechhinweis.AUFNAHME_FEHLER, konto)
            } else {
                val bild = try {
                    if (a.video) withContext(Dispatchers.Default) { Videobild.erstes(e.first, VORSCHAUBILD) } else null
                } catch (abbruch: CancellationException) {
                    e.first.fill(0) // Regel 5: nichts bleibt ungelöscht liegen
                    throw abbruch
                }
                entwuerfe.remove(konto)?.aac?.fill(0)
                entwuerfe[konto] = Entwurf(e.first, e.second, video = a.video, bild = bild)
            }
        }
    }

    /** „Verwerfen“ während der Aufnahme: Der Mensch will sie nicht. */
    fun verwerfen() {
        laufend?.verwerfen?.invoke()
        laufend = null
        aufnahmeFuer = null
        aufnahme = null
        videoFlaeche = null
    }

    /** „Löschen“ an der Vorschau von [konto]. */
    fun loeschen(konto: String) {
        val e = entwuerfe[konto] ?: return
        if (e.sendet) return
        if (wiedergabe.schluessel == vorschauSchluessel(konto)) anhalten()
        entwuerfe.remove(konto)
        e.aac.fill(0)
    }

    /** „Senden“ an der Vorschau von [konto]. Geht es nicht, bleibt die Vorschau stehen und ein Hinweis sagt es. */
    fun schicken(konto: String) {
        val e = entwuerfe[konto] ?: return
        if (e.sendet) return
        if (wiedergabe.schluessel == vorschauSchluessel(konto)) anhalten()
        val sendend = e.mit(sendet = true)
        entwuerfe[konto] = sendend
        bereich.launch {
            val geklappt = try {
                senden(konto, e.aac.copyOf(), e.dauerMs, e.video)
            } catch (abbruch: CancellationException) {
                throw abbruch
            } catch (_: Exception) {
                false
            }
            if (entwuerfe[konto] !== sendend) return@launch
            if (geklappt) {
                entwuerfe.remove(konto)
                e.aac.fill(0)
            } else {
                entwuerfe[konto] = e.mit(sendet = false)
                zeigen(Sprechhinweis.NICHT_GESENDET, konto)
            }
        }
    }

    /** Spielt die Nachricht hinter [schluessel], hält sie an oder spielt weiter. */
    private var spulBis = 0L

    fun abspielen(schluessel: String) = abspielen(schluessel, 0L)

    /** Springt in der Nachricht an [ms]. Spielt sie gerade nicht, geht es dort los (Balken angetippt oder gezogen). */
    fun spulen(schluessel: String, ms: Long) {
        if (laufend != null) return
        val w = wiedergabe
        val s = spieler
        // Lädt diese Nachricht gerade, läuft das Laden weiter, ein zweiter Anlauf würde es verwerfen.
        if (w.schluessel == schluessel && w.laedt) return
        if (w.schluessel == schluessel && s != null) {
            val ziel = ms.coerceIn(0L, maxOf(s.duration, 0).toLong())
            try {
                s.seekTo(ziel.toInt())
            } catch (_: Exception) {
                return
            }
            spulBis = System.nanoTime() + 400_000_000L
            wiedergabe = w.copy(positionMs = ziel)
            if (!w.spielt) abspielen(schluessel, ziel)
        } else {
            abspielen(schluessel, ms.coerceAtLeast(0L))
        }
    }

    private fun abspielen(schluessel: String, abMs: Long) {
        if (laufend != null) return
        val w = wiedergabe
        val s = spieler
        if (w.schluessel == schluessel && s != null && !w.laedt) {
            if (w.spielt) {
                s.pause()
                takt?.cancel()
                fokusAbgeben()
                ohrLoslassen()
                wiedergabe = w.copy(spielt = false, positionMs = s.currentPosition.toLong())
            } else if (fokusHolen()) {
                s.start()
                wiedergabe = w.copy(spielt = true)
                taktStarten()
                if (sprache) ohr.beobachten(true)
                // Auch wenn der erste Start am Audiofokus scheiterte, zählt erst dieser.
                if (!schluessel.startsWith(VORSCHAU)) angehoert(schluessel)
            }
            return
        }
        anhalten()
        wiedergabe = Wiedergabestand(schluessel = schluessel, laedt = true)
        bereich.launch {
            val b = if (schluessel.startsWith(VORSCHAU)) {
                entwuerfe[schluessel.removePrefix(VORSCHAU)]?.aac?.copyOf()
            } else {
                bytes(schluessel)
            }
            if (wiedergabe.schluessel != schluessel || !wiedergabe.laedt) {
                b?.fill(0)
                return@launch
            }
            if (b == null) {
                wiedergabe = Wiedergabestand(fehler = schluessel)
                return@launch
            }
            starten(schluessel, b, abMs = abMs)
        }
    }

    /**
     * Baut den Spieler für [b] und spielt ab [abMs] los ([spielen]) oder bleibt dort angehalten. [hoerer]: Ton für
     * die Hörmuschel. [erst]: das erste Abspielen dieser Nachricht, nicht ein Umbau fürs Ohr.
     */
    private fun starten(schluessel: String, b: ByteArray, hoerer: Boolean = false, abMs: Long = 0, spielen: Boolean = true, erst: Boolean = true) {
        val q = Speicherquelle(b)
        val mp = MediaPlayer()
        spieler = mp
        quelle = q
        try {
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(if (hoerer) AudioAttributes.USAGE_VOICE_COMMUNICATION else AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            mp.setDataSource(q)
            flaechen[schluessel]?.let { mp.setSurface(it) }
            mp.setOnPreparedListener {
                if (spieler !== mp) return@setOnPreparedListener
                if (abMs > 0) mp.seekTo(abMs.toInt())
                // Videonotizen schaut man an, das Ohr zählt nur bei Sprachnachrichten.
                if (erst) sprache = mp.videoWidth == 0 && !flaechen.containsKey(schluessel)
                if (spielen && fokusHolen()) {
                    mp.start()
                    wiedergabe = Wiedergabestand(schluessel = schluessel, spielt = true, positionMs = abMs)
                    taktStarten()
                    // Erst wenn sie wirklich spielt, zählt sie als angehört (der Kern meldet es nur einmal).
                    if (erst && !schluessel.startsWith(VORSCHAU)) angehoert(schluessel)
                    if (sprache) ohr.beobachten(true)
                } else {
                    if (!spielen) fokusAbgeben()
                    wiedergabe = Wiedergabestand(schluessel = schluessel, positionMs = abMs)
                }
            }
            mp.setOnCompletionListener { if (spieler === mp) anhalten() }
            mp.setOnErrorListener { _, _, _ ->
                if (spieler === mp) {
                    anhalten()
                    wiedergabe = Wiedergabestand(fehler = schluessel)
                }
                true
            }
            mp.prepareAsync()
        } catch (_: Exception) {
            anhalten()
            wiedergabe = Wiedergabestand(fehler = schluessel)
        }
    }

    /** Der Sensor meldet nah oder fern. Nur Wechsel zählen, und nur bei einer spielenden Sprachnachricht. */
    private fun ohrWechsel(nah: Boolean) {
        val w = wiedergabe
        val s = spieler ?: return
        val schluessel = w.schluessel ?: return
        if (nah && !amOhr) {
            if (!w.spielt || w.laedt || !sprache || quelle == null || ohr.extern()) return
            amOhr = true
            ohr.bildschirm(aus = true)
            ohr.hoerer(true)
            umbauen(schluessel, s, hoerer = true, abMs = maxOf(0L, s.currentPosition.toLong() - ZURUECK_MS), spielen = true)
        } else if (!nah && amOhr) {
            ohrWeg(schluessel, s)
        }
    }

    /** Vom Ohr zurück: Ton und Bildschirm wie vorher, angehalten an derselben Stelle, ein Tipp spielt laut weiter. */
    private fun ohrWeg(schluessel: String, s: MediaPlayer) {
        // Während des Umbaus steht der neue Spieler noch bei 0, die Stelle steht dann in der Wiedergabe.
        val w = wiedergabe
        val ab = if (w.laedt) w.positionMs else s.currentPosition.toLong()
        ohrLoslassen()
        umbauen(schluessel, s, hoerer = false, abMs = ab, spielen = false)
    }

    /** Neuer Spieler mit anderem Tonweg an [abMs]. `MediaPlayer` lässt das nach dem Vorbereiten nicht mehr zu. */
    private fun umbauen(schluessel: String, alt: MediaPlayer, hoerer: Boolean, abMs: Long, spielen: Boolean) {
        val b = quelle?.kopie() ?: return
        takt?.cancel()
        takt = null
        spieler = null
        // Schließt auch die alte Quelle und überschreibt ihre Bytes.
        try {
            alt.release()
        } catch (_: Exception) {
        }
        quelle?.close()
        quelle = null
        wiedergabe = Wiedergabestand(schluessel = schluessel, laedt = true, positionMs = abMs)
        starten(schluessel, b, hoerer = hoerer, abMs = abMs, spielen = spielen, erst = false)
    }

    /** Nicht mehr aufs Ohr achten, Bildschirm und Ton zurück (der Spieler bleibt, wie er ist). */
    private fun ohrLoslassen() {
        amOhr = false
        ohr.aus()
    }

    /** Hält an und vergisst die abgespielte Nachricht. */
    fun anhalten() {
        takt?.cancel()
        takt = null
        spieler?.let {
            spieler = null
            try {
                it.release()
            } catch (_: Exception) {
            }
        }
        quelle?.close()
        quelle = null
        fokusAbgeben()
        ohrLoslassen()
        sprache = false
        wiedergabe = Wiedergabestand()
    }

    /**
     * Die App ist nicht mehr zu sehen oder das Gespräch wechselt: Nichts spielt, eine laufende Aufnahme wird zur
     * Vorschau, damit nichts still verloren geht.
     */
    fun ruhe(vordergrundWeg: Boolean = false) {
        stoppen()
        // Am Ohr ist der Bildschirm absichtlich aus, das ist kein Verlassen der App. Alles andere hält an.
        if (!(vordergrundWeg && amOhr)) anhalten()
    }

    private fun taktStarten() {
        takt?.cancel()
        takt = bereich.launch {
            while (isActive) {
                val s = spieler ?: break
                // Kurz nach dem Spulen liefert der Spieler noch die alte Stelle, die Anzeige bleibt beim Ziel.
                if (System.nanoTime() >= spulBis) wiedergabe = wiedergabe.copy(positionMs = s.currentPosition.toLong())
                delay(100)
            }
        }
    }

    private fun zeigen(h: Sprechhinweis, konto: String? = null) {
        hinweis = h
        hinweisFuer = konto
        hinweisWeg?.cancel()
        hinweisWeg = bereich.launch {
            delay(HINWEIS_MS)
            hinweis = null
        }
    }

    /** Kurz den Ton für sich: andere Apps werden leiser oder halten an, bei einem Anruf hält Rohrpost an. */
    private fun fokusHolen(): Boolean {
        val anfrage = fokus ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
            )
            .setOnAudioFocusChangeListener { aenderung ->
                if (aenderung < 0) {
                    bereich.launch {
                        val w = wiedergabe
                        val s = spieler
                        // Am Ohr übertönt nur ein Benachrichtigungston kurz, dafür hält die Nachricht nicht an.
                        if (amOhr && aenderung == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) return@launch
                        if (amOhr && s != null && w.schluessel != null) {
                            // Angehalten, und weiter geht es danach laut, nicht über den Spieler für die Hörmuschel.
                            ohrWeg(w.schluessel, s)
                        } else if (w.spielt && s != null) {
                            s.pause()
                            takt?.cancel()
                            ohrLoslassen()
                            wiedergabe = w.copy(spielt = false, positionMs = s.currentPosition.toLong())
                        }
                    }
                }
            }
            .build()
            .also { fokus = it }
        return ton.requestAudioFocus(anfrage) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    private fun fokusAbgeben() {
        fokus?.let { ton.abandonAudioFocusRequest(it) }
    }

    /** Liefert `MediaPlayer` die Bytes aus dem Arbeitsspeicher, statt aus einer Datei. */
    private class Speicherquelle(private val daten: ByteArray) : MediaDataSource() {
        @Volatile private var zu = false

        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
            if (zu || position >= daten.size) return -1
            val n = minOf(size.toLong(), daten.size - position).toInt()
            daten.copyInto(buffer, offset, position.toInt(), position.toInt() + n)
            return n
        }

        override fun getSize(): Long = daten.size.toLong()

        /** Eine Kopie der Bytes für einen neuen Spieler, `null`, wenn die Quelle schon zu ist. */
        fun kopie(): ByteArray? = if (zu) null else daten.copyOf()

        override fun close() {
            zu = true
            daten.fill(0)
        }
    }

    private companion object {
        const val HINWEIS_MS = 8_000L

        /** So weit springt eine Sprachnachricht zurück, wenn sie ans Ohr wechselt, damit nichts fehlt. */
        const val ZURUECK_MS = 1_500L

        /** Breite des ersten Bilds in der Vorschau einer Videonotiz. */
        const val VORSCHAUBILD = 360

        /** Vorne an Schlüsseln der Vorschau, kommt in Schlüsseln von Blasen nie vor. */
        const val VORSCHAU = "\u0000vorschau/"
    }
}
