package de.m3n5ch.rohrpost.desktop.anruf

import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.net.URLClassLoader
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

/**
 * Der RingRTC-Kern für die JVM (Repo `ringrtc-jvm`, AGPL-3.0, `de.m3n5ch.ringrtc.Native`) in Kotlin-Form. Alle Aufrufe
 * gehören auf einen Faden ([Telefon] sorgt dafür). Zeilenformate und Bedeutung: `docs/SCHNITTSTELLE.md` dort.
 * Ein Kern ist nur für 1:1-Anrufe da, Gruppenanrufe gibt es in Rohrpost nicht.
 */
internal interface RingRtcKern : AutoCloseable {
    /** Nächstes Ereignis oder `null`. */
    fun naechstes(): String?
    fun neuerAnruf(peer: String, video: Boolean, eigenesGeraet: Int): Long

    /** [server]: je Eintrag `Benutzer\u0001Kennwort\u0001Hostname\u0001url1,url2`. */
    fun weiter(anruf: Long, ipVerbergen: Boolean, server: List<String>, sparsam: Boolean)
    fun annehmen(anruf: Long)
    fun uebergehen(anruf: Long)
    fun auflegen()
    fun gesendet(anruf: Long)
    fun sendenFehlgeschlagen(anruf: Long)
    fun angebotErhalten(
        peer: String, vonGeraet: Int, anGeraet: Int, alterSek: Long, anruf: Long, video: Boolean,
        daten: ByteArray, absenderSchluessel: ByteArray, empfaengerSchluessel: ByteArray,
    )
    fun antwortErhalten(peer: String, vonGeraet: Int, anruf: Long, daten: ByteArray, absenderSchluessel: ByteArray, empfaengerSchluessel: ByteArray)
    fun iceErhalten(peer: String, vonGeraet: Int, anruf: Long, kandidaten: List<ByteArray>)
    fun auflegenErhalten(peer: String, vonGeraet: Int, anruf: Long, art: Int, geraetDesAuflegens: Int)
    fun besetztErhalten(peer: String, vonGeraet: Int, anruf: Long)
    fun tonSenden(an: Boolean)
    fun bildSenden(an: Boolean)

    /** Ein Bild der Kamera (Format 0 I420, 1 NV12, 2 RGBA, wie `VideoPixelFormat`) an die Gegenstelle. */
    fun bildGeben(breite: Int, hoehe: Int, format: Int, daten: ByteArray) {}

    /** Neues Bild der Gegenstelle als RGBA in [puffer], `{Breite, Höhe}` oder `null`, wenn keins da ist. */
    fun bildHolen(puffer: ByteArray, maxBreite: Int, maxHoehe: Int): IntArray? = null

    /**
     * Startet die Kamera am PC (ringrtc-jvm, nokhwa, eigener Faden), ihre Bilder gehen an die ausgehende Videoquelle.
     * `false`, wenn die Bibliothek noch keine Kamera kennt (ältere ringrtc-jvm). Ob sie wirklich läuft, melden die
     * Zeilen `CAMERA …` ([Anrufereignis.Kamera]).
     */
    fun kameraStarten(breite: Int, hoehe: Int, bilderJeSekunde: Int, nummer: Int = 0): Boolean = false
    fun kameraAnhalten() {}

    /** Letztes eigenes Kamerabild als RGBA in [puffer], `{Breite, Höhe}` oder `null`. */
    fun eigenesBildHolen(puffer: ByteArray, maxBreite: Int, maxHoehe: Int): IntArray? = null

    /** Kameras am PC, `null`, wenn die Bibliothek keine Liste kennt (dann nimmt sie immer die erste). */
    fun kameras(): List<Kamerainfo>? = null

    /**
     * Mikrofone ([mikrofon]) oder Lautsprecher mit Windows-Standard, `null`, wenn die Bibliothek keine Wahl kennt
     * (ältere `ringrtc_jvm.dll`). Ohne gewähltes Gerät startet RingRTC keinen Ton, darum wählt [Telefon] immer eins.
     */
    fun tongeraete(mikrofon: Boolean): Tonliste? = null

    /** Wählt ein Tongerät, das Ergebnis kommt als [Anrufereignis.TonGewaehlt] mit [anfrage]. */
    fun tongeraetWaehlen(mikrofon: Boolean, kennung: String, anfrage: Int) {}
}

/**
 * Spricht `de.m3n5ch.ringrtc.Native` über Reflexion an. So hat Rohrpost keine Abhängigkeit zur Bibliothek zur
 * Bauzeit (AGPL, eigenes Repo, die Windows-DLL baut nur der PC des Eigentümers): Die Klasse und die Bibliothek kommen erst zur
 * Laufzeit, aus [finden]. Die CI deckt die Anbindung mit einer Ersatzklasse gleichen Namens ab (`ReflektierterKernTest`).
 */
internal class ReflektierterKern private constructor(private val methoden: Map<String, Method>) : RingRtcKern {
    private val handle: Long = aufrufen("create") as Long
    private var offen = true

    private fun aufrufen(name: String, vararg argumente: Any?): Any? {
        val m = methoden[name] ?: error("RingRTC-Aufruf fehlt: $name")
        return try {
            m.invoke(null, *argumente)
        } catch (e: InvocationTargetException) {
            // Nur die Art, nie der Text: Fehlermeldungen des Kerns könnten Kennungen enthalten (Regel 4).
            throw IllegalStateException("RingRTC-Fehler (${e.targetException::class.simpleName})")
        }
    }

    override fun naechstes(): String? = aufrufen("pollEvent", handle) as String?
    override fun neuerAnruf(peer: String, video: Boolean, eigenesGeraet: Int): Long =
        aufrufen("createOutgoingCall", handle, peer, video, eigenesGeraet) as Long

    override fun weiter(anruf: Long, ipVerbergen: Boolean, server: List<String>, sparsam: Boolean) {
        aufrufen("proceed", handle, anruf, ipVerbergen, server.toTypedArray(), if (sparsam) 1 else 0)
    }

    override fun annehmen(anruf: Long) { aufrufen("accept", handle, anruf) }
    override fun uebergehen(anruf: Long) { aufrufen("ignore", handle, anruf) }
    override fun auflegen() { aufrufen("hangup", handle) }
    override fun gesendet(anruf: Long) { aufrufen("messageSent", handle, anruf) }
    override fun sendenFehlgeschlagen(anruf: Long) { aufrufen("messageSendFailed", handle, anruf) }

    override fun angebotErhalten(
        peer: String, vonGeraet: Int, anGeraet: Int, alterSek: Long, anruf: Long, video: Boolean,
        daten: ByteArray, absenderSchluessel: ByteArray, empfaengerSchluessel: ByteArray,
    ) {
        aufrufen("receivedOffer", handle, peer, vonGeraet, anGeraet, alterSek, anruf, if (video) 1 else 0, daten, absenderSchluessel, empfaengerSchluessel)
    }

    override fun antwortErhalten(peer: String, vonGeraet: Int, anruf: Long, daten: ByteArray, absenderSchluessel: ByteArray, empfaengerSchluessel: ByteArray) {
        aufrufen("receivedAnswer", handle, peer, vonGeraet, anruf, daten, absenderSchluessel, empfaengerSchluessel)
    }

    override fun iceErhalten(peer: String, vonGeraet: Int, anruf: Long, kandidaten: List<ByteArray>) {
        aufrufen("receivedIce", handle, peer, vonGeraet, anruf, kandidaten.toTypedArray())
    }

    override fun auflegenErhalten(peer: String, vonGeraet: Int, anruf: Long, art: Int, geraetDesAuflegens: Int) {
        aufrufen("receivedHangup", handle, peer, vonGeraet, anruf, art, geraetDesAuflegens)
    }

    override fun besetztErhalten(peer: String, vonGeraet: Int, anruf: Long) { aufrufen("receivedBusy", handle, peer, vonGeraet, anruf) }
    override fun tonSenden(an: Boolean) { aufrufen("setOutgoingAudioEnabled", handle, an) }
    override fun bildSenden(an: Boolean) { aufrufen("setOutgoingVideoEnabled", handle, an) }
    override fun bildGeben(breite: Int, hoehe: Int, format: Int, daten: ByteArray) { aufrufen("sendVideoFrame", handle, breite, hoehe, format, daten) }
    override fun bildHolen(puffer: ByteArray, maxBreite: Int, maxHoehe: Int): IntArray? =
        aufrufen("receiveVideoFrame", handle, puffer, maxBreite, maxHoehe) as IntArray?

    private val hatKamera = methoden.keys.containsAll(listOf("startCamera", "stopCamera", "ownVideoFrame"))
    private val hatKamerawahl = methoden.keys.containsAll(listOf("cameraList", "startCameraAt"))
    private val hatTonwahl = methoden.keys.containsAll(listOf("audioDevices", "setAudioDevice"))

    override fun kameraStarten(breite: Int, hoehe: Int, bilderJeSekunde: Int, nummer: Int): Boolean {
        if (!hatKamera) return false
        if (hatKamerawahl) aufrufen("startCameraAt", handle, nummer, breite, hoehe, bilderJeSekunde)
        else aufrufen("startCamera", handle, breite, hoehe, bilderJeSekunde)
        return true
    }

    override fun kameras(): List<Kamerainfo>? = if (hatKamerawahl) Kamerainfo.lesen(aufrufen("cameraList") as String?) else null

    override fun tongeraete(mikrofon: Boolean): Tonliste? =
        if (hatTonwahl) Tonliste.lesen(aufrufen("audioDevices", handle, mikrofon) as String?) else null

    override fun tongeraetWaehlen(mikrofon: Boolean, kennung: String, anfrage: Int) {
        if (hatTonwahl) aufrufen("setAudioDevice", handle, mikrofon, kennung, anfrage)
    }

    override fun kameraAnhalten() { if (hatKamera) aufrufen("stopCamera", handle) }
    override fun eigenesBildHolen(puffer: ByteArray, maxBreite: Int, maxHoehe: Int): IntArray? =
        if (hatKamera) aufrufen("ownVideoFrame", handle, puffer, maxBreite, maxHoehe) as IntArray? else null

    override fun close() {
        if (!offen) return
        offen = false
        aufrufen("destroy", handle)
    }

    companion object {
        const val KLASSE = "de.m3n5ch.ringrtc.Native"

        /** Pfad der Bibliothek (`ringrtc_jvm.dll`), Systemeigenschaft zuerst, dann Umgebungsvariable. */
        const val EIGENSCHAFT_BIBLIOTHEK = "rohrpost.ringrtc.bibliothek"
        const val EIGENSCHAFT_KLASSEN = "rohrpost.ringrtc.klassen"

        private val lader = HashMap<Path, ClassLoader>()

        /**
         * Je Pfad ein Klassenlader für das ganze Programm: Eine Bibliothek gehört dem Lader, der sie zuerst geladen hat,
         * ein zweiter bekäme sie nicht mehr. Sonst gäbe es nach Abmelden und neuem Koppeln keine Anrufe bis zum Neustart.
         */
        internal fun laderFuer(klassen: Path): ClassLoader = synchronized(lader) {
            lader.getOrPut(klassen.toAbsolutePath().normalize()) {
                URLClassLoader(arrayOf(klassen.toUri().toURL()), ReflektierterKern::class.java.classLoader)
            }
        }

        /**
         * Lädt Klasse und Bibliothek. [klassen] ist ein Ordner oder eine Jar mit `Native.class`, `null` heißt: schon im
         * Klassenpfad. Wirft, wenn etwas fehlt.
         */
        fun laden(bibliothek: Path, klassen: Path?): ReflektierterKern {
            val lader = klassen?.let(::laderFuer) ?: ReflektierterKern::class.java.classLoader
            val klasse = Class.forName(KLASSE, true, lader)
            val methoden = klasse.methods.filter { java.lang.reflect.Modifier.isStatic(it.modifiers) }.associateBy { it.name }
            // Native.load ruft System.load aus der Klasse selbst, so gehört die Bibliothek ihrem Klassenlader.
            val laden = methoden["load"] ?: error("RingRTC-Aufruf fehlt: load")
            laden.invoke(null, bibliothek.toAbsolutePath().toString())
            return ReflektierterKern(methoden)
        }

        /** Dateien im Installationspaket: `ringrtc\ringrtc_jvm.dll` und `ringrtc\ringrtc-jvm.jar` (mit `Native.class`), beide nötig. */
        fun beigelegt(ressourcen: String?): Pair<Path, Path>? {
            if (ressourcen.isNullOrBlank()) return null
            val ordner = Paths.get(ressourcen).resolve("ringrtc")
            val dll = ordner.resolve("ringrtc_jvm.dll")
            val jar = ordner.resolve("ringrtc-jvm.jar")
            return if (Files.isRegularFile(dll) && Files.isRegularFile(jar)) dll to jar else null
        }

        /**
         * Aus Systemeigenschaften oder Umgebung, `null` ohne Angabe oder wenn das Laden scheitert (dann gibt es keine
         * Anrufe). [bericht] bekommt einen festen Namen und bei einem Fehler die Ausnahme (nur fürs Log, nie ihren Text).
         */
        fun finden(bericht: (String, Throwable?) -> Unit = { _, _ -> }): ReflektierterKern? {
            val angegeben = System.getProperty(EIGENSCHAFT_BIBLIOTHEK) ?: System.getenv("ROHRPOST_RINGRTC_BIBLIOTHEK")
            // Ohne Angabe: das Installationspaket bringt DLL und Klassen im Ressourcenordner mit (Paket D6).
            val beigelegt = if (angegeben == null) beigelegt(System.getProperty("compose.application.resources.dir")) else null
            val dll = angegeben ?: beigelegt?.first?.toString()
            if (dll == null) {
                bericht("ANRUF_OHNE_ANGABE", null)
                return null
            }
            val klassen = if (angegeben == null) beigelegt?.second?.toString()
            else System.getProperty(EIGENSCHAFT_KLASSEN) ?: System.getenv("ROHRPOST_RINGRTC_KLASSEN")
            val pfad = Paths.get(dll)
            if (!Files.isRegularFile(pfad)) {
                bericht("ANRUF_DLL_FEHLT", null)
                return null
            }
            return try {
                laden(pfad, klassen?.let { Paths.get(it) }).also { bericht("ANRUF_KERN_GELADEN", null) }
            } catch (e: Exception) {
                bericht("ANRUF_KERN_FEHLER", e.cause ?: e)
                null
            } catch (e: LinkageError) {
                bericht("ANRUF_KERN_FEHLER", e)
                null
            }
        }
    }
}
