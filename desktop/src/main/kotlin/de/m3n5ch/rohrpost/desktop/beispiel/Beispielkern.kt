package de.m3n5ch.rohrpost.desktop.beispiel

import de.m3n5ch.rohrpost.desktop.anruf.Leitung
import de.m3n5ch.rohrpost.desktop.anruf.RingRtcKern
import de.m3n5ch.rohrpost.desktop.anruf.Telefon
import de.m3n5ch.rohrpost.gestaltung.Hausfarben
import de.m3n5ch.rohrpost.kern.Anrufausgang
import de.m3n5ch.rohrpost.kern.Anrufsignal
import de.m3n5ch.rohrpost.kern.Beispielpost
import de.m3n5ch.rohrpost.kern.Iceserver
import java.awt.Color
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import kotlin.math.sin

/**
 * Spielt der Oberfläche einen Anruf vor: Es klingelt kurz, dann nimmt jemand ab. Dahinter steckt kein RingRTC, kein
 * Vermittlungsknoten, kein Mikrofon und keine Kamera, beide Bilder sind gemalt. Alle Aufrufe kommen vom Faden des [Telefon]s.
 */
internal class Beispielkern(private val uhr: () -> Long = System::currentTimeMillis) : RingRtcKern {
    private class Anruf(val peer: String, val id: Long, val video: Boolean)

    private var anruf: Anruf? = null
    private var kennung = 0L
    private var kamera = false

    /** Was der echte Kern zu welcher Zeit melden würde, in dessen Zeilenformat. */
    private val zeilen = ArrayDeque<Pair<Long, String>>()
    private var bildDort = 0L
    private var bildHier = 0L

    private fun melden(a: Anruf, nachMs: Long, zustand: String) {
        zeilen += (uhr() + nachMs) to "STATE\t${a.peer}\t${a.id}\t$zustand"
    }

    override fun naechstes(): String? = if ((zeilen.firstOrNull()?.first ?: Long.MAX_VALUE) <= uhr()) zeilen.removeFirst().second else null

    override fun neuerAnruf(peer: String, video: Boolean, eigenesGeraet: Int): Long {
        val a = Anruf(peer, ++kennung, video)
        anruf = a
        melden(a, 0, "outgoing")
        return a.id
    }

    override fun weiter(anruf: Long, ipVerbergen: Boolean, server: List<String>, sparsam: Boolean) {
        val a = this.anruf?.takeIf { it.id == anruf } ?: return
        melden(a, KLINGELT_MS, "ringing")
        melden(a, NIMMT_AB_MS, "connecting")
        melden(a, VERBUNDEN_MS, "connected")
    }

    override fun auflegen() {
        val a = anruf ?: return
        anruf = null
        zeilen.clear()
        melden(a, 0, "ended\tLocalHangup")
        melden(a, 0, "concluded")
    }

    override fun bildHolen(puffer: ByteArray, maxBreite: Int, maxHoehe: Int): IntArray? {
        if (anruf?.video != true || uhr() - bildDort < BILDPAUSE_MS) return null
        bildDort = uhr()
        return malen(puffer, bildDort, Hausfarben.hell.verlaufBis, Hausfarben.hell.verlaufVon)
    }

    override fun kameraStarten(breite: Int, hoehe: Int, bilderJeSekunde: Int, nummer: Int): Boolean {
        kamera = true
        return true
    }

    override fun kameraAnhalten() {
        kamera = false
    }

    override fun eigenesBildHolen(puffer: ByteArray, maxBreite: Int, maxHoehe: Int): IntArray? {
        if (!kamera || uhr() - bildHier < BILDPAUSE_MS) return null
        bildHier = uhr()
        return malen(puffer, bildHier + 1_500, Hausfarben.hell.bernstein, Hausfarben.hell.blau)
    }

    /** Ein Umriss, der sich leicht wiegt, damit das Bild lebt. RGBA nach [puffer], liefert Breite und Höhe. */
    private fun malen(puffer: ByteArray, zeit: Long, grund: Long, mensch: Long): IntArray {
        val bild = BufferedImage(BREITE, HOEHE, BufferedImage.TYPE_INT_RGB)
        val g = bild.createGraphics()
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g.color = Color(grund.toInt())
            g.fillRect(0, 0, BREITE, HOEHE)
            g.color = Color(mensch.toInt())
            val x = BREITE / 2 + (sin(zeit / 700.0) * 10).toInt()
            g.fillOval(x - 55, 80, 110, 130)
            g.fillOval(x - 130, 230, 260, 300)
        } finally {
            g.dispose()
        }
        val punkte = bild.getRGB(0, 0, BREITE, HOEHE, null, 0, BREITE)
        for ((i, p) in punkte.withIndex()) {
            puffer[4 * i] = (p shr 16).toByte()
            puffer[4 * i + 1] = (p shr 8).toByte()
            puffer[4 * i + 2] = p.toByte()
            puffer[4 * i + 3] = -1
        }
        return intArrayOf(BREITE, HOEHE)
    }

    override fun close() {
        anruf = null
        zeilen.clear()
    }

    // Angerufen wird man im Beispiel nicht, und niemand da draußen hört zu.
    override fun annehmen(anruf: Long) = Unit
    override fun uebergehen(anruf: Long) = Unit
    override fun gesendet(anruf: Long) = Unit
    override fun sendenFehlgeschlagen(anruf: Long) = Unit
    override fun tonSenden(an: Boolean) = Unit
    override fun bildSenden(an: Boolean) = Unit
    override fun angebotErhalten(
        peer: String, vonGeraet: Int, anGeraet: Int, alterSek: Long, anruf: Long, video: Boolean,
        daten: ByteArray, absenderSchluessel: ByteArray, empfaengerSchluessel: ByteArray,
    ) = Unit
    override fun antwortErhalten(peer: String, vonGeraet: Int, anruf: Long, daten: ByteArray, absenderSchluessel: ByteArray, empfaengerSchluessel: ByteArray) = Unit
    override fun iceErhalten(peer: String, vonGeraet: Int, anruf: Long, kandidaten: List<ByteArray>) = Unit
    override fun auflegenErhalten(peer: String, vonGeraet: Int, anruf: Long, art: Int, geraetDesAuflegens: Int) = Unit
    override fun besetztErhalten(peer: String, vonGeraet: Int, anruf: Long) = Unit

    override fun toString(): String = "Beispielkern"

    companion object {
        private const val KLINGELT_MS = 500L
        private const val NIMMT_AB_MS = 3_500L
        private const val VERBUNDEN_MS = 4_000L
        private const val BILDPAUSE_MS = 100L
        private const val BREITE = 640
        private const val HOEHE = 360
    }
}

/** Die [Leitung] dazu: Signale verfallen, der Anruf steht danach im Verlauf des Beispiels. */
internal class Beispielleitung(private val post: Beispielpost) : Leitung {
    override val eigenesGeraet: Int get() = post.adresse.geraet
    override val eigeneIdentitaet: ByteArray get() = ByteArray(33)
    override fun senden(konto: String, signal: Anrufsignal, fertig: (Boolean) -> Unit) = fertig(true)

    /** Ohne Vermittlungsknoten wählt das [Telefon] gar nicht erst. Diese Adresse fragt niemand, der [Beispielkern] übergeht sie. */
    override fun turn(): List<Iceserver> = listOf(Iceserver(listOf("turn:beispiel.invalid"), "beispiel", "beispiel"))

    override fun vermerken(konto: String, eingehend: Boolean, ausgang: Anrufausgang, dauerMs: Long, video: Boolean, zeit: Long) =
        post.anrufAblegen(konto, eingehend, ausgang, dauerMs, video, zeit)
}

/** Ein [Telefon], das den Anruf nur vorspielt. */
internal fun beispieltelefon(post: Beispielpost): Telefon = Telefon(Beispielkern(), Beispielleitung(post))
