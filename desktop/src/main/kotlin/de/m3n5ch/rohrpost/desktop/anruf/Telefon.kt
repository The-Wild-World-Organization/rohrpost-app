package de.m3n5ch.rohrpost.desktop.anruf

import de.m3n5ch.rohrpost.kern.Anrufart
import de.m3n5ch.rohrpost.kern.Anrufausgang
import de.m3n5ch.rohrpost.kern.Anrufempfang
import de.m3n5ch.rohrpost.kern.Anrufsignal
import de.m3n5ch.rohrpost.kern.Brieftraeger
import de.m3n5ch.rohrpost.kern.Geraeteadresse
import de.m3n5ch.rohrpost.kern.Iceserver
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/** Was das [Telefon] vom Briefträger braucht, damit es weder Ablage noch libsignal sieht. */
internal interface Leitung {
    val eigenesGeraet: Int
    val eigeneIdentitaet: ByteArray
    fun senden(konto: String, signal: Anrufsignal, fertig: (Boolean) -> Unit)

    /** Zugang zum Vermittlungsknoten, leer, wenn der Server keinen anbietet oder nicht antwortet. */
    fun turn(): List<Iceserver>

    /** Vermerkt den Anruf im Verlauf dieses PCs, wie am Handy (`Brieftraeger.anrufVermerken`, geht nie hinaus). */
    fun vermerken(konto: String, eingehend: Boolean, ausgang: Anrufausgang, dauerMs: Long, video: Boolean, zeit: Long) {}
}

internal class BrieftraegerLeitung(private val b: Brieftraeger) : Leitung {
    override val eigenesGeraet: Int get() = b.adresse.geraet
    override val eigeneIdentitaet: ByteArray get() = b.eigeneIdentitaet
    override fun senden(konto: String, signal: Anrufsignal, fertig: (Boolean) -> Unit) = b.anrufSignal(konto, signal, fertig)
    override fun turn(): List<Iceserver> = try {
        b.turn()?.server.orEmpty()
    } catch (_: Exception) {
        emptyList()
    }

    override fun vermerken(konto: String, eingehend: Boolean, ausgang: Anrufausgang, dauerMs: Long, video: Boolean, zeit: Long) {
        try {
            b.anrufVermerken(konto, eingehend, ausgang, dauerMs, video = video, zeit = zeit)
        } catch (_: Exception) {
            // bewusst still: etwa der Kontakt ist inzwischen weg, keine Inhalte in Logs (Regel 4)
        }
    }
}

enum class Anrufphase { WAEHLT, KLINGELT_DORT, KLINGELT_HIER, VERBINDET, LAEUFT, VORBEI }

/**
 * Stand eines Anrufs für die Oberfläche. [grund] nur in der Phase [Anrufphase.VORBEI] (kurzer Text für den Menschen).
 * `toString()` zeigt weder Konto noch Inhalt (Regel 4).
 */
class Anrufstand(
    val konto: String,
    val eingehend: Boolean,
    val video: Boolean,
    val phase: Anrufphase,
    val grund: String? = null,
    val mikrofonAn: Boolean = true,
    val kameraAn: Boolean = false,
    val gegenstelleTonAn: Boolean = true,
    val gegenstelleBildAn: Boolean = false,
) {
    internal fun mit(
        phase: Anrufphase = this.phase, grund: String? = this.grund, mikrofonAn: Boolean = this.mikrofonAn,
        kameraAn: Boolean = this.kameraAn, gegenstelleTonAn: Boolean = this.gegenstelleTonAn, gegenstelleBildAn: Boolean = this.gegenstelleBildAn,
    ) = Anrufstand(konto, eingehend, video, phase, grund, mikrofonAn, kameraAn, gegenstelleTonAn, gegenstelleBildAn)

    override fun toString(): String = "Anrufstand($phase)"
}

/**
 * Das Telefon am PC (D4): Kotlin-Schicht über [RingRtcKern]. Sie macht aus den Zeilen des Kerns Anrufsignale
 * ([Anrufsignal], gehen über die vorhandene Zustellung zum Gegenüber, nie anders) und aus angekommenen Anrufsignalen
 * Aufrufe des Kerns, so wie die Android-App es mit `org.signal.ringrtc` tut. Rohrpost baut nichts nach, es verbindet nur.
 *
 * Ein Faden macht alles ([faden], auch das Abfragen der Ereignisse alle [TAKT_MS] ms), so braucht der Kern keine Sperren.
 * Es gibt höchstens einen Anruf, nur 1:1. Der PC ruft immer über den Vermittlungsknoten (TURN, wie das Handy).
 * [beiAenderung] läuft auf dem Faden des Telefons, die Oberfläche muss selbst auf ihren Faden wechseln.
 */
class Telefon internal constructor(
    private val kern: RingRtcKern,
    private val leitung: Leitung,
    private val nachwirkMs: Long = NACHWIRK_MS,
    /** Fürs Log am PC: fester Name und höchstens ein Wert, nie Inhalte (docs/DESKTOP.md, Abschnitt Log). */
    private val bericht: (String, String?) -> Unit = { _, _ -> },
    /** Kamerawächter: wie oft er prüft und meldet, und ab wann eine Kamera ohne neue Bilder als stehend gilt. */
    private val waechterMs: Long = WAECHTER_MS,
    private val stillstandMs: Long = STILLSTAND_MS,
    /** Gemerkte Wahl von Mikrofon, Lautsprecher und Kamera (am PC in der verschlüsselten Ablage). */
    private val wahl: Geraetewahl = SpeicherWahl(),
) : AutoCloseable {
    private val faden: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "Telefon").apply { isDaemon = true } }

    /** Holt den Zugang zum Vermittlungsknoten (Netz) abseits des Fadens, damit Auflegen und Ereignisse nicht warten. */
    private val netz: java.util.concurrent.ExecutorService = Executors.newSingleThreadExecutor { r -> Thread(r, "Telefon-Netz").apply { isDaemon = true } }

    @Volatile private var empfaengerGesetzt: Brieftraeger? = null

    @Volatile private var zu = false

    @Volatile var stand: Anrufstand? = null
        private set

    /** Wird nach jeder Änderung von [stand] gerufen (auch mit `null`, wenn der Anruf ganz vorbei ist). */
    @Volatile var beiAenderung: ((Anrufstand?) -> Unit)? = null

    /** Neues Bild der Gegenstelle (Faden des Telefons, die Oberfläche wechselt selbst auf ihren Faden). */
    @Volatile var beiBild: ((Videobild) -> Unit)? = null
    private var bildDefekt = false
    private val bildpuffer by lazy { ByteArray(MAX_BREITE * MAX_HOEHE * 4) }

    /** Eigenes Kamerabild für die Vorschau (Faden des Telefons, wie [beiBild]). */
    @Volatile var beiEigenemBild: ((Videobild) -> Unit)? = null
    private val eigenpuffer by lazy { ByteArray(MAX_BREITE * MAX_HOEHE * 4) }

    // Nur auf dem Faden: Die Kamera läuft (zwischen kameraStarten und kameraAnhalten).
    private var kameraLaeuft = false

    // Kamerawächter (nur auf dem Faden): letzte Bildzahl der Kamera, wann sie zuletzt wuchs, wann er zuletzt prüfte.
    private var kameraBilder = 0L
    private var kameraBilderZeit = 0L
    private var waechterZeit = 0L
    private var letzterSenderstand: String? = null

    /** Geräte zur Auswahl, aktuell nach jeder Änderung; [beiGeraeten] meldet sie (Faden des Telefons). */
    @Volatile var geraete: Geraeteuebersicht = Geraeteuebersicht()
        private set
    @Volatile var beiGeraeten: ((Geraeteuebersicht) -> Unit)? = null

    // Gerätewahl (nur auf dem Faden), Schlüssel true = Mikrofon. Ohne gewähltes Gerät startet RingRTC keinen Ton.
    private val tonListen = HashMap<Boolean, Tonliste>()
    private val tonAngewandt = HashMap<Boolean, String>()
    private val tonGescheitert = HashMap<Boolean, MutableSet<String>>()
    private val tonAnfragen = HashMap<Int, Pair<Boolean, String>>()
    private var tonAnfrage = 0
    private var tonZeit = 0L
    private var kameraliste: List<Kamerainfo>? = null

    /** Der laufende Anruf für den Vermerk im Verlauf (nur auf dem Faden). */
    private class Gespraech(val konto: String, val eingehend: Boolean, val video: Boolean, val beginn: Long) {
        var verbundenSeit: Long? = null
        var angenommen = false
        var vermerkt = false
    }
    private var gespraech: Gespraech? = null

    /** Letztes angekommenes Angebot (Kennung, Video), für den Vermerk eines Anrufs, der hier nie klingelte. */
    private var letztesAngebot: Pair<Long, Boolean>? = null

    // Nur auf dem Faden.
    private var anruf: Long? = null
    private var server: List<String> = emptyList()
    private var geschlossen = false

    init {
        // Ein Ausreißer darf das Abfragen nie beenden (scheduleWithFixedDelay stoppt nach einer Ausnahme für immer).
        faden.scheduleWithFixedDelay({ versuchen { pollen() } }, TAKT_MS, TAKT_MS, TimeUnit.MILLISECONDS)
        faden.execute { tonAbgleichen() }
    }

    // --- Aus der Oberfläche ---------------------------------------------------------------------------------

    /** Ruft [konto] an, einen Kontakt. Läuft schon ein Anruf, passiert nichts. */
    fun anrufen(konto: String, video: Boolean = false) {
        faden.execute {
            if (geschlossen || laeuft()) return@execute
            tonGescheitert.clear() // Ein kurzer Fehlschlag (Gerät belegt) soll nicht für alle späteren Anrufe gelten.
            tonAbgleichen()
            gespraech = Gespraech(konto, false, video, System.currentTimeMillis())
            setzen(Anrufstand(konto, false, video, Anrufphase.WAEHLT, kameraAn = video))
            eisServerHolen { ice ->
                val s = stand
                if (s == null || s.konto != konto || s.phase != Anrufphase.WAEHLT) return@eisServerHolen
                if (ice.isEmpty()) {
                    // Ohne Vermittlungsknoten kommt keine Verbindung zustande: gar nicht erst klingeln lassen.
                    setzen(s.mit(phase = Anrufphase.VORBEI, grund = "Kein Anruf möglich: Der Server bietet keine Verbindung an."))
                    return@eisServerHolen
                }
                server = ice
                versuchen {
                    anruf = kern.neuerAnruf(konto, video, leitung.eigenesGeraet)
                    if (video) kameraEin()
                }
            }
        }
    }

    /** „Annehmen“, nur wenn es hier klingelt. */
    fun annehmen() = faden.execute {
        val s = stand ?: return@execute
        val id = anruf ?: return@execute
        if (s.phase != Anrufphase.KLINGELT_HIER) return@execute
        gespraech?.angenommen = true
        versuchen {
            setzen(s.mit(phase = Anrufphase.VERBINDET))
            kern.annehmen(id)
        }
    }

    /** Auflegen oder Ablehnen, je nach Stand. */
    fun auflegen() = faden.execute {
        if (stand == null) return@execute
        versuchen { kern.auflegen() }
    }

    fun mikrofon(an: Boolean) = faden.execute {
        val s = stand ?: return@execute
        versuchen {
            kern.tonSenden(an)
            setzen(s.mit(mikrofonAn = an))
        }
    }

    /** Kamera am PC an oder aus, während ein Anruf läuft oder klingelt. Ohne Kamera bleibt sie aus. */
    fun kamera(an: Boolean) = faden.execute {
        val s = stand ?: return@execute
        if (s.phase == Anrufphase.VORBEI) return@execute
        versuchen {
            bericht(if (an) "KAMERA_AN" else "KAMERA_AUS", null)
            if (an) kameraEin() else kameraAus()
            stand?.let { setzen(it.mit(kameraAn = an && kameraLaeuft)) }
        }
    }

    /**
     * Merkt die Wahl ([wert]: Kennung bei Ton, Name bei der Kamera, `null` = automatisch) und wendet sie sofort an,
     * auch mitten im Gespräch (RingRTC startet den Ton auf dem neuen Gerät neu, die Kamera startet neu).
     */
    fun waehlen(art: Geraeteart, wert: String?) = faden.execute {
        if (geschlossen) return@execute
        versuchen {
            wahl.setzen(art, wert)
            bericht("GERAET_GEWAEHLT", art.schluessel + if (wert == null) " automatisch" else " fest")
            when (art) {
                Geraeteart.KAMERA -> if (kameraLaeuft) {
                    kern.kameraAnhalten()
                    kameraLaeuft = false
                    kameraEin()
                }
                else -> {
                    val m = art == Geraeteart.MIKROFON
                    if (wert != null) tonGescheitert[m]?.remove(wert)
                    tonAbgleichen()
                }
            }
            uebersichtMelden()
        }
    }

    /** Liest die Geräte neu (auch die Kameras), etwa wenn die Auswahl aufgeht. */
    fun geraeteAuffrischen() = faden.execute {
        if (geschlossen) return@execute
        try {
            kameraliste = kern.kameras()
            tonAbgleichen()
        } catch (_: Exception) {
            // Die Auswahl ist Nebensache, sie darf den Anruf nie stören.
        }
        uebersichtMelden()
    }

    private fun kameraEin() {
        if (!kameraLaeuft) {
            if (kern.kameraStarten(MAX_BREITE, MAX_HOEHE, KAMERA_FPS, kameraNummer())) {
                kameraLaeuft = true
                kameraBilder = 0
                kameraBilderZeit = jetzt()
            } else {
                bericht("KAMERA_FEHLT_IM_KERN", null)
            }
        }
        kern.bildSenden(kameraLaeuft)
    }

    private fun kameraAus() {
        kern.bildSenden(false)
        if (kameraLaeuft) {
            kameraLaeuft = false
            kern.kameraAnhalten()
        }
    }

    /** Nach dem Anruf: Kamera sicher aus, ein Fehler dabei stört nichts mehr. */
    private fun kameraAusLeise() {
        if (!kameraLaeuft) return
        try {
            kameraAus()
        } catch (_: Exception) {
            kameraLaeuft = false
        }
    }

    // --- Aus dem Kern des Briefträgers ----------------------------------------------------------------------

    /** Hängt das Telefon an den Briefträger: Angekommene Anrufsignale gehen ab jetzt hierher. */
    fun anschliessen(b: Brieftraeger) {
        empfaengerGesetzt = b
        b.anrufempfang = Anrufempfang { von, signal, alterMs, identitaet -> signal(von, signal, alterMs, identitaet) }
    }

    /** Ein Anrufsignal ist angekommen (Faden des Briefträgers). Nur von Kontakten, der Kern des Briefträgers prüft das schon. */
    fun signal(von: Geraeteadresse, signal: Anrufsignal, alterMs: Long, identitaet: ByteArray) {
        if (zu) return
        try {
            faden.execute { signalBearbeiten(von, signal, alterMs, identitaet) }
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            // Gerade geschlossen: das Signal verfällt wie bei jedem Gerät ohne Telefon.
        }
    }

    private fun signalBearbeiten(von: Geraeteadresse, signal: Anrufsignal, alterMs: Long, identitaet: ByteArray) {
        run {
            if (geschlossen) return@run
            val peer = von.konto
            val daten = signal.daten
            versuchen {
                when (signal.art) {
                    Anrufart.ANGEBOT -> {
                        letztesAngebot = signal.anruf to signal.video
                        val angebot = daten.singleOrNull() ?: return@versuchen
                        kern.angebotErhalten(
                            peer, von.geraet, leitung.eigenesGeraet, alterMs / 1000, signal.anruf, signal.video, angebot,
                            ohneTyp(identitaet), ohneTyp(leitung.eigeneIdentitaet),
                        )
                    }
                    Anrufart.ANTWORT -> {
                        val antwort = daten.singleOrNull() ?: return@versuchen
                        kern.antwortErhalten(peer, von.geraet, signal.anruf, antwort, ohneTyp(identitaet), ohneTyp(leitung.eigeneIdentitaet))
                    }
                    Anrufart.ICE -> kern.iceErhalten(peer, von.geraet, signal.anruf, daten)
                    Anrufart.AUFLEGEN -> kern.auflegenErhalten(peer, von.geraet, signal.anruf, signal.auflegen, signal.geraet)
                    Anrufart.BESETZT -> kern.besetztErhalten(peer, von.geraet, signal.anruf)
                }
            }
        }
    }

    // --- intern (Faden des Telefons) ------------------------------------------------------------------------

    /** Ein Anruf, der noch nicht vorbei ist (ein vorbeigegangener bleibt nur zum Anzeigen stehen). */
    private fun laeuft(): Boolean = stand?.let { it.phase != Anrufphase.VORBEI } ?: false

    private fun pollen() {
        var zeile = kern.naechstes()
        var n = 0
        while (zeile != null && n++ < MAX_JE_TAKT) {
            Anrufereignis.lesen(zeile)?.let { ereignis(it) }
            zeile = kern.naechstes()
        }
        bildAbholen()
        eigenesBildAbholen()
        kameraWaechter()
        val t = jetzt()
        if (t - tonZeit >= waechterMs) {
            tonZeit = t
            tonAbgleichen()
        }
    }

    /** Kamera nach Wunsch (Name), fehlt sie, die erste. Die Liste wird dafür neu gelesen (Kamera ab- oder angesteckt). */
    private fun kameraNummer(): Int {
        val liste = try { kern.kameras() } catch (_: Exception) { null } ?: return 0
        kameraliste = liste
        return kameraWaehlen(liste, wahl.lesen(Geraeteart.KAMERA))
    }

    /**
     * Wählt Mikrofon und Lautsprecher (siehe [tonWaehlen]): beim Start, vor jedem Anruf, nach jedem An- oder Abstecken
     * und zur Sicherheit alle [waechterMs]. Gewählt wird nur, wenn sich das Ziel ändert. Ließ sich ein Gerät nicht
     * wählen oder starten, kommt es erst wieder dran, wenn sich die Geräte ändern oder es gewünscht wird.
     */
    private fun tonAbgleichen() {
        var geaendert = false
        for (m in listOf(true, false)) {
            val liste = try { kern.tongeraete(m) } catch (_: Exception) { null } ?: continue
            val vorher = tonListen[m]
            if (vorher == null || vorher.geraete.map { it.kennung } != liste.geraete.map { it.kennung } ||
                vorher.kommunikation != liste.kommunikation || vorher.konsole != liste.konsole
            ) {
                if (vorher != null) tonGescheitert[m]?.clear()
                tonListen[m] = liste
                geaendert = true
            }
            val art = if (m) Geraeteart.MIKROFON else Geraeteart.LAUTSPRECHER
            // Ist das zuletzt gewählte Gerät weg, muss es beim Wiederanstecken neu gewählt werden.
            tonAngewandt[m]?.let { alt -> if (liste.geraete.none { it.kennung == alt }) tonAngewandt.remove(m) }
            val (kennung, quelle) = tonWaehlen(liste, wahl.lesen(art), tonGescheitert[m].orEmpty()) ?: continue
            if (tonAngewandt[m] == kennung) continue
            val anfrage = ++tonAnfrage
            tonAnfragen[anfrage] = m to kennung
            tonAngewandt[m] = kennung
            bericht("TON_GEWAEHLT", "${art.schluessel} ${quelle.name.lowercase()}")
            try {
                kern.tongeraetWaehlen(m, kennung, anfrage)
            } catch (_: Exception) {
                // Eine gescheiterte Wahl darf nie den Anruf beenden: das Gerät ruht, der Wächter nimmt ein anderes.
                tonAnfragen.remove(anfrage)
                bericht("TON_WAHL_GESCHEITERT", art.schluessel)
                tonGescheitert(m, kennung)
            }
            geaendert = true
        }
        if (geaendert) uebersichtMelden()
    }

    private fun tonGescheitert(m: Boolean, kennung: String?) {
        if (kennung == null) return
        tonGescheitert.getOrPut(m) { HashSet() } += kennung
        if (tonAngewandt[m] == kennung) tonAngewandt.remove(m)
        // Kein sofortiger neuer Versuch: Das übernimmt der Wächter im nächsten Takt, so kreist nichts.
    }

    private fun uebersichtMelden() {
        val neu = Geraeteuebersicht(
            mikrofone = tonListen[true]?.geraete.orEmpty(),
            lautsprecher = tonListen[false]?.geraete.orEmpty(),
            kameras = kameraliste.orEmpty(),
            mikrofonWunsch = wahl.lesen(Geraeteart.MIKROFON),
            lautsprecherWunsch = wahl.lesen(Geraeteart.LAUTSPRECHER),
            kameraWunsch = wahl.lesen(Geraeteart.KAMERA),
            tonWaehlbar = tonListen.isNotEmpty(),
            kameraWaehlbar = kameraliste != null,
        )
        geraete = neu
        try {
            beiGeraeten?.invoke(neu)
        } catch (_: Exception) {
            // Die Oberfläche darf das Telefon nicht stören.
        }
    }

    /**
     * Vermerkt den Anruf im Verlauf, einmal je Anruf, wie am Handy ([ausgang]). [grund] ist der Grund von RingRTC,
     * `null`, wenn der Anruf ohne ihn endete (kein Vermittlungsknoten, Fehler im Kern).
     */
    private fun vermerken(grund: String?, sofort: Boolean = false) {
        val g = gespraech ?: return
        if (g.vermerkt) return
        g.vermerkt = true
        val seit = g.verbundenSeit
        val ausgang = ausgang(g.eingehend, seit != null, g.angenommen, grund) ?: return
        val dauer = if (ausgang == Anrufausgang.GESPROCHEN && seit != null) (jetzt() - seit).coerceAtLeast(0) else 0L
        bericht("ANRUF_VERMERKT", ausgang.name)
        if (sofort) {
            try {
                leitung.vermerken(g.konto, g.eingehend, ausgang, dauer, g.video, g.beginn)
            } catch (_: Exception) {
                // bewusst still (Regel 4)
            }
        } else {
            verlaufSchreiben(g.konto, g.eingehend, ausgang, dauer, g.video, g.beginn)
        }
    }

    /** Schreibt abseits des Fadens (Ablage auf der Platte), Auflegen und Ereignisse warten nie darauf. */
    private fun verlaufSchreiben(konto: String, eingehend: Boolean, ausgang: Anrufausgang, dauer: Long, video: Boolean, zeit: Long) {
        try {
            netz.execute {
                try {
                    leitung.vermerken(konto, eingehend, ausgang, dauer, video, zeit)
                } catch (_: Exception) {
                    // bewusst still (Regel 4)
                }
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            // geschlossen
        }
    }

    private fun jetzt(): Long = System.nanoTime() / 1_000_000

    /**
     * Kamerawächter: Solange die Kamera läuft und das Gespräch steht, meldet er alle [waechterMs] erneut, dass hier Bild
     * kommt. RingRTC bestätigt diese Meldung nicht, und vor dem Verbinden geht sie ins Leere; so merkt die Gegenstelle es
     * spätestens nach einem Takt, auch wenn eine Meldung verloren ging. Liefert die Kamera [stillstandMs] lang keine neuen
     * Bilder, startet er sie neu.
     */
    private fun kameraWaechter() {
        if (!kameraLaeuft) return
        val t = jetzt()
        if (t - waechterZeit < waechterMs) return
        waechterZeit = t
        if (t - kameraBilderZeit > stillstandMs) {
            bericht("KAMERA_STEHT", kameraBilder.toString())
            kern.kameraAnhalten()
            kameraBilder = 0
            kameraBilderZeit = t
            if (!kern.kameraStarten(MAX_BREITE, MAX_HOEHE, KAMERA_FPS, kameraNummer())) {
                kameraLaeuft = false
                kern.bildSenden(false)
                stand?.let { if (it.kameraAn) setzen(it.mit(kameraAn = false)) }
                return
            }
        }
        if (stand?.phase == Anrufphase.LAEUFT) kern.bildSenden(true)
    }

    private fun eigenesBildAbholen() {
        val ziel = beiEigenemBild ?: return
        if (!kameraLaeuft) return
        try {
            val groesse = kern.eigenesBildHolen(eigenpuffer, MAX_BREITE, MAX_HOEHE) ?: return
            val b = groesse[0]
            val h = groesse[1]
            if (b <= 0 || h <= 0 || b > MAX_BREITE || h > MAX_HOEHE) return
            ziel(Videobild(b, h, eigenpuffer.copyOf(b * h * 4)))
        } catch (_: Exception) {
            // Die Vorschau ist Nebensache, sie darf den Anruf nie stören.
        }
    }

    private fun bildAbholen() {
        val ziel = beiBild ?: return
        if (stand?.phase != Anrufphase.LAEUFT) return
        if (bildDefekt) return
        try {
            val groesse = kern.bildHolen(bildpuffer, MAX_BREITE, MAX_HOEHE) ?: return
            val b = groesse[0]
            val h = groesse[1]
            if (b <= 0 || h <= 0 || b > MAX_BREITE || h > MAX_HOEHE) return
            ziel(Videobild(b, h, bildpuffer.copyOf(b * h * 4)))
        } catch (_: Exception) {
            // Ein Fehler beim Bild darf Ton und Anrufsignale nicht stören: ab jetzt kein Bild mehr (Text der Ausnahme bleibt draußen, Regel 4).
            bildDefekt = true
        }
    }

    private fun ereignis(e: Anrufereignis) {
        when (e) {
            is Anrufereignis.Angebot -> senden(e.peer, e.anruf, e.geraet, Anrufart.ANGEBOT, listOf(e.daten), video = e.video)
            is Anrufereignis.Antwort -> senden(e.peer, e.anruf, e.geraet, Anrufart.ANTWORT, listOf(e.daten))
            is Anrufereignis.Ice -> {
                if (e.kandidaten.isEmpty()) kern.gesendet(e.anruf)
                else e.kandidaten.chunked(Anrufsignal.MAX_ICE).forEachIndexed { i, teil ->
                    // RingRTC braucht nur eine Rückmeldung je Ereignis, nach dem letzten Stück.
                    senden(e.peer, e.anruf, e.geraet, Anrufart.ICE, teil, rueckmelden = i == (e.kandidaten.size - 1) / Anrufsignal.MAX_ICE)
                }
            }
            is Anrufereignis.Auflegen -> senden(e.peer, e.anruf, e.geraet, Anrufart.AUFLEGEN, emptyList(), auflegen = e.art, geraetDesAuflegens = e.vonGeraet.coerceAtLeast(0))
            is Anrufereignis.Besetzt -> senden(e.peer, e.anruf, e.geraet, Anrufart.BESETZT, emptyList())
            is Anrufereignis.Eingehend -> {
                if (laeuft()) {
                    kern.uebergehen(e.anruf)
                    // Wie am Handy: ein Anruf während eines anderen gilt als verpasst.
                    bericht("ANRUF_VERMERKT", Anrufausgang.VERPASST.name)
                    verlaufSchreiben(e.peer, true, Anrufausgang.VERPASST, 0, e.video, System.currentTimeMillis())
                    return
                }
                anruf = e.anruf
                tonGescheitert.clear()
                tonAbgleichen()
                gespraech = Gespraech(e.peer, true, e.video, System.currentTimeMillis())
                setzen(Anrufstand(e.peer, true, e.video, Anrufphase.KLINGELT_HIER))
                // Der Aufbau läuft schon beim Klingeln, „Annehmen“ ändert dann nur noch den Entschluss.
                eisServerHolen { ice ->
                    val s = stand
                    if (s == null || anruf != e.anruf || s.phase == Anrufphase.VORBEI) return@eisServerHolen
                    if (ice.isEmpty()) {
                        kern.uebergehen(e.anruf)
                        setzen(s.mit(phase = Anrufphase.VORBEI, grund = "Beendet"))
                        return@eisServerHolen
                    }
                    server = ice
                    versuchen { kern.weiter(e.anruf, true, server, false) }
                }
            }
            is Anrufereignis.Ausgehend -> if (e.anruf == anruf) kern.weiter(e.anruf, true, server, false)
            is Anrufereignis.Verlauf -> if (e.anruf == anruf) verlauf(e.zustand)
            is Anrufereignis.Ende -> if (e.anruf == anruf) {
                vermerken(e.grund)
                stand?.let { setzen(it.mit(phase = Anrufphase.VORBEI, grund = grundText(e.grund, e.abgelehnt))) }
            } else if (e.abgelehnt && e.grund.startsWith("ReceivedOfferExpired")) {
                // Zu alt angekommen: Der PC war aus oder ohne Netz, meist hat ein anderes Gerät den Anruf längst
                // angenommen. Das Handy vermerkt ihn, der PC nicht (sonst stünde ein falscher „Verpasster Anruf“ hier).
                bericht("ANRUF_ZU_ALT", null)
            } else if (e.abgelehnt && hierVerpasst(e.grund)) {
                // Ein Anruf, der hier nicht klingeln konnte (zu alt angekommen oder während eines anderen): wie am Handy verpasst.
                val video = letztesAngebot?.takeIf { it.first == e.anruf }?.second ?: false
                bericht("ANRUF_VERMERKT", Anrufausgang.VERPASST.name)
                verlaufSchreiben(e.peer, true, Anrufausgang.VERPASST, 0, video, System.currentTimeMillis())
            }
            is Anrufereignis.Tongeraete -> {
                bericht("TON_GERAETE", (if (e.mikrofon) "mikrofon " else "lautsprecher ") + e.anzahl)
                tonAbgleichen()
            }
            is Anrufereignis.TonGewaehlt -> {
                val (m, kennung) = tonAnfragen.remove(e.anfrage) ?: return
                if (!e.geklappt) {
                    bericht("TON_WAHL_GESCHEITERT", if (m) "mikrofon" else "lautsprecher")
                    tonGescheitert(m, kennung)
                }
            }
            is Anrufereignis.TonStart -> {
                bericht(if (e.geklappt) "TON_LAEUFT" else "TON_START_GESCHEITERT", if (e.mikrofon) "mikrofon" else "lautsprecher")
                // Läuft schon eine neuere Wahl, gehört der Fehlschlag zum alten Gerät: nichts tun.
                if (!e.geklappt && tonAnfragen.values.none { it.first == e.mikrofon }) tonGescheitert(e.mikrofon, tonAngewandt[e.mikrofon])
            }
            is Anrufereignis.Gegenstelle -> stand?.let {
                when (e.art) {
                    "AUDIO" -> setzen(it.mit(gegenstelleTonAn = e.an))
                    "VIDEO" -> {
                        bericht("ANRUF_GEGENSTELLE_BILD", if (e.an) "an" else "aus")
                        setzen(it.mit(gegenstelleBildAn = e.an))
                    }
                }
            }
            is Anrufereignis.Kamera -> kameraMelden(e)
            is Anrufereignis.Senderstand -> {
                // Der Wächter meldet laufend, ins Log kommt nur ein Wechsel.
                val wert = (if (e.an) "an" else "aus") + if (e.gesendet) " gemeldet" else " ohne_Verbindung"
                val name = "ANRUF_EIGENES_" + (if (e.art == "video") "BILD" else "TON")
                if ("$name $wert" != letzterSenderstand) bericht(name, wert)
                letzterSenderstand = "$name $wert"
            }
        }
    }

    /** Zeilen der Kamera ins Log (nur Zahlen, Format, Stufe, Fehlerart); scheitert sie, geht sie aus. */
    private fun kameraMelden(e: Anrufereignis.Kamera) {
        val name = "KAMERA_" + e.art.filter { it.isLetterOrDigit() || it == '_' }.take(20)
        val wert = e.werte.joinToString(" ") { w -> w.filter { it.isLetterOrDigit() || it == '_' }.take(20) }.take(120)
        // FRAMES kommt alle 10 s, ein Stillstand zeigt sich hier zuerst; den Zwischenstand loggt der Wächter nicht ein zweites Mal.
        if (e.art == "FIRST_FRAME" || e.art == "FRAMES") {
            val n = if (e.art == "FIRST_FRAME") 1L else e.werte.firstOrNull()?.toLongOrNull() ?: 0L
            if (n > kameraBilder) {
                kameraBilder = n
                kameraBilderZeit = jetzt()
            }
        }
        bericht(name, wert.ifEmpty { null })
        if (kameraLaeuft && kameraZuEnde(e)) {
            // Der Faden der Kamera ist von selbst zu Ende: aufräumen, damit ein neuer Versuch wieder startet.
            kameraAusLeise()
            stand?.let { if (it.kameraAn) setzen(it.mit(kameraAn = false)) }
        }
    }

    private fun verlauf(zustand: String) {
        val s = stand ?: return
        bericht("ANRUF_STAND", zustand.filter { it.isLetter() }.take(20))
        when (zustand) {
            "ringing" -> if (!s.eingehend) setzen(s.mit(phase = Anrufphase.KLINGELT_DORT))
            "connecting" -> setzen(s.mit(phase = Anrufphase.VERBINDET))
            "connected" -> {
                gespraech?.let { if (it.verbundenSeit == null) it.verbundenSeit = jetzt() }
                setzen(s.mit(phase = Anrufphase.LAEUFT))
                // Vor dem Verbinden geht der eigene Stand nirgends hin (RingRTC hat noch keine Verbindung). Wie
                // Signal-Desktop: jetzt noch einmal melden, sonst weiß das Handy nicht, dass hier die Kamera läuft.
                if (kameraLaeuft) kern.bildSenden(true)
            }
            "concluded" -> {
                anruf = null
                if (s.phase == Anrufphase.VORBEI && nachwirkMs > 0) {
                    // Der Grund („Besetzt“, „Abgelehnt“) soll lesbar bleiben, bevor die Leiste verschwindet.
                    faden.schedule({ if (stand === s) setzen(null) }, nachwirkMs, TimeUnit.MILLISECONDS)
                } else {
                    setzen(null)
                }
            }
        }
    }

    private fun senden(
        peer: String, id: Long, geraet: Int, art: Anrufart, daten: List<ByteArray>,
        video: Boolean = false, auflegen: Int = 0, geraetDesAuflegens: Int = 0, rueckmelden: Boolean = true,
    ) {
        val ziel = geraet.takeIf { it in 1..127 }
        val signal = try {
            Anrufsignal(id, art, daten, video, auflegen, geraetDesAuflegens, ziel)
        } catch (_: IllegalArgumentException) {
            kern.sendenFehlgeschlagen(id)
            return
        }
        leitung.senden(peer, signal) { ok ->
            faden.execute {
                if (geschlossen) return@execute
                versuchen { if (!ok) kern.sendenFehlgeschlagen(id) else if (rueckmelden) kern.gesendet(id) }
            }
        }
    }

    /** Holt den Zugang abseits des Fadens und macht auf dem Faden mit [weiter] weiter. */
    private fun eisServerHolen(weiter: (List<String>) -> Unit) {
        try {
            netz.execute {
                val ice = try { eisServer() } catch (_: Exception) { emptyList() }
                try {
                    faden.execute { if (!geschlossen) versuchen { weiter(ice) } }
                } catch (_: java.util.concurrent.RejectedExecutionException) {
                    // geschlossen
                }
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            // geschlossen
        }
    }

    /** Nur `turn:`- und `turns:`-Adressen mit Zugangsdaten: Anrufe laufen nie direkt (Regel 6, wie am Handy). */
    private fun eisServer(): List<String> = leitung.turn().mapNotNull { s ->
        val adressen = s.adressen.filter { it.startsWith("turn:") || it.startsWith("turns:") }
        val benutzer = s.benutzer
        val kennwort = s.kennwort
        if (adressen.isEmpty() || benutzer.isNullOrEmpty() || kennwort.isNullOrEmpty()) null
        else listOf(benutzer, kennwort, "", adressen.joinToString(",")).joinToString("\u0001")
    }

    private fun setzen(neu: Anrufstand?) {
        stand = neu
        if (neu == null || neu.phase == Anrufphase.VORBEI) {
            kameraAusLeise()
            vermerken(null)
        }
        if (neu == null) anruf = null
        try {
            beiAenderung?.invoke(neu)
        } catch (_: Exception) {
            // Die Oberfläche darf das Telefon nicht stören.
        }
    }

    /** Fehler des Kerns beenden den Anruf, ohne ihn zu verschweigen und ohne Inhalte in einer Meldung (Regel 4). */
    private inline fun versuchen(aufgabe: () -> Unit) {
        try {
            aufgabe()
        } catch (_: Exception) {
            // Eine Ausnahme beendet den Anruf, nie die Abfrage. Der Text der Ausnahme bleibt draußen (Regel 4).
            val s = stand
            if (s != null && s.phase != Anrufphase.VORBEI) setzen(s.mit(phase = Anrufphase.VORBEI, grund = "Der Anruf ist schiefgegangen."))
        }
    }

    /** Es klingelt, wählt oder läuft gerade. */
    val imAnruf: Boolean get() = stand.let { it != null && it.phase != Anrufphase.VORBEI }

    /** Darf mehrmals kommen (Abmelden schließt selbst, danach noch einmal die Oberfläche). */
    override fun close() {
        synchronized(this) {
            if (zu) return
            zu = true
        }
        empfaengerGesetzt?.let { if (it.anrufempfang != null) it.anrufempfang = null }
        faden.execute {
            geschlossen = true
            try {
                kameraAusLeise()
                if (stand != null) {
                    // Fenster zu mitten im Anruf: wie Auflegen, und der Anruf steht trotzdem im Verlauf.
                    if (stand?.phase != Anrufphase.VORBEI) vermerken("LocalHangup", sofort = true)
                    kern.auflegen()
                }
                kern.close()
            } catch (_: Exception) {
                // schließt trotzdem
            }
        }
        faden.shutdown()
        faden.awaitTermination(2, TimeUnit.SECONDS)
        // Erst jetzt: Ein Vermerk kurz vor dem Schließen soll noch geschrieben werden.
        netz.shutdown()
        if (!netz.awaitTermination(2, TimeUnit.SECONDS)) netz.shutdownNow()
    }

    companion object {
        const val TAKT_MS = 50L
        private const val NACHWIRK_MS = 4_000L
        private const val MAX_JE_TAKT = 200
        const val MAX_BREITE = 1280
        const val MAX_HOEHE = 720
        private const val KAMERA_FPS = 30
        private const val WAECHTER_MS = 3_000L

        /** Die Kamera meldet ihre Bildzahl alle 10 s, nach zwei ausbleibenden Zuwächsen gilt sie als stehend. */
        private const val STILLSTAND_MS = 25_000L

        /** Zeilen, nach denen der Faden der Kamera nicht mehr läuft (ringrtc-jvm, docs/SCHNITTSTELLE.md). */
        internal fun kameraZuEnde(e: Anrufereignis.Kamera): Boolean = when (e.art) {
            "NONE", "STOPPED" -> true
            "ERROR" -> e.werte.firstOrNull() in setOf("open", "stream", "platform")
            else -> false
        }

        /** Wie Signal den Schlüssel in den Anruf einbindet: ohne das Typbyte 0x05 (`WebRtcUtil.getPublicKeyBytes`), wie am Handy. */
        internal fun ohneTyp(schluessel: ByteArray): ByteArray =
            if (schluessel.size == 33 && schluessel[0] == 0x05.toByte()) schluessel.copyOfRange(1, 33) else schluessel.copyOf()

        /** Grund in Worten. Namen wie `CallEndReason` in RingRTC 2.78 (`common/mod.rs`, Debug-Form). */
        internal fun grundText(grund: String, abgelehnt: Boolean): String = when {
            abgelehnt -> "Abgelehnt"
            grund == "Declined" || grund == "RemoteHangupDeclined" -> "Abgelehnt"
            grund == "Busy" || grund == "RemoteBusy" || grund == "RemoteHangupBusy" -> "Besetzt"
            grund.startsWith("Timeout") -> "Niemand hat abgenommen"
            grund == "RemoteHangupAccepted" || grund.endsWith("OnAnotherDevice") -> "Auf einem anderen Gerät beantwortet"
            grund == "LocalHangup" || grund == "RemoteHangup" -> "Aufgelegt"
            grund.endsWith("Failure") -> "Verbindung gescheitert"
            else -> "Beendet"
        }

        /**
         * Was ein Anruf im Verlauf war, wie am Handy (`Anrufregeln.ausgang` in der Android-App), mit den Namen von RingRTC.
         * `null` heißt: kein Vermerk (ein anderes eigenes Gerät hat angenommen). [grund] `null`: endete ohne Grund.
         */
        internal fun ausgang(eingehend: Boolean, verbunden: Boolean, angenommen: Boolean, grund: String?): Anrufausgang? = when {
            verbunden -> Anrufausgang.GESPROCHEN
            eingehend -> when (grund) {
                "RemoteHangupAccepted" -> null
                "LocalHangup", "RemoteHangupDeclined" -> if (angenommen) Anrufausgang.GESCHEITERT else Anrufausgang.ABGELEHNT
                else -> if (angenommen) Anrufausgang.GESCHEITERT else Anrufausgang.VERPASST
            }
            else -> when (grund) {
                "RemoteBusy", "RemoteHangupBusy" -> Anrufausgang.BESETZT
                "LocalHangup", "RemoteHangup", "RemoteHangupDeclined", "RemoteHangupAccepted", "RemoteHangupNeedPermission", "Timeout" -> Anrufausgang.NICHT_ANGENOMMEN
                else -> Anrufausgang.GESCHEITERT
            }
        }

        /** Abgewiesene Angebote, die als verpasster Anruf zählen (wie RECEIVED_OFFER_EXPIRED/WHILE_ACTIVE am Handy). */
        internal fun hierVerpasst(grund: String): Boolean = grund.startsWith("ReceivedOfferExpired") || grund == "ReceivedOfferWhileActive"

        /** Das Telefon, wenn Klasse und Bibliothek da sind (siehe [ReflektierterKern.finden]), sonst `null`. */
        fun oeffnen(
            b: Brieftraeger,
            wahl: Geraetewahl = SpeicherWahl(),
            log: (String, String?) -> Unit = { _, _ -> },
            bericht: (String, Throwable?) -> Unit = { _, _ -> },
        ): Telefon? {
            val kern = ReflektierterKern.finden(bericht) ?: return null
            return Telefon(kern, BrieftraegerLeitung(b), bericht = log, wahl = wahl).also { it.anschliessen(b) }
        }
    }
}

/** Ein Bild der Gegenstelle, RGBA, 4 Byte je Punkt. `toString()` zeigt nur die Größe (Regel 4). */
class Videobild(val breite: Int, val hoehe: Int, val rgba: ByteArray) {
    override fun toString(): String = "Videobild(${breite}x$hoehe)"
}
