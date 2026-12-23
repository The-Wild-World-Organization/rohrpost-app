package de.m3n5ch.rohrpost.desktop.sprache

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.concurrent.withLock
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.SourceDataLine

/** Was gerade spielt: [schluessel] der Nachricht, Stelle und Länge in Millisekunden. */
internal data class Wiedergabe(val schluessel: String? = null, val spielt: Boolean = false, val positionMs: Long = 0, val dauerMs: Long = 0, val fehler: Boolean = false)

/**
 * Spielt Sprachnachrichten am PC über den Standard-Lautsprecher (javax.sound, ohne Bibliothek). Es spielt immer nur
 * eine, eine neue hält die alte an. Der Ton liegt nur im Arbeitsspeicher und wird beim Wechsel überschrieben.
 *
 * Selbstheilend: Der Faden schreibt nie blockierend, sondern nur so viel, wie die Ausgabe aufnimmt. Kommt sie
 * [STEHT_MS] lang nicht voran (Kopfhörer abgezogen, Gerät gewechselt) oder wirft sie, öffnet er die Standardausgabe
 * neu und spielt an derselben Stelle weiter, bis zu [NEUVERSUCHE] Mal je Nachricht. Erst dann zeigt die Oberfläche
 * einen Fehler. [log] bekommt feste Namen und höchstens eine Zahl, nie Inhalte (AGENTS.md, Regel 4).
 */
internal class Abspieler(
    private val log: (String, Any?) -> Unit = { _, _ -> },
    private val ausgabe: (AudioFormat) -> SourceDataLine = { AudioSystem.getSourceDataLine(it) },
) {
    private val zustand = MutableStateFlow(Wiedergabe())
    val stand: StateFlow<Wiedergabe> = zustand

    private val sperre = ReentrantLock()
    private val wecker = sperre.newCondition()
    private var ton: Ton? = null
    private var position = 0 // in Proben
    private var spielen = false
    private var beimStart: (() -> Unit)? = null
    private var leeren = false
    private var faden: Thread? = null

    /**
     * Spielt [ton] als [schluessel] ab [abMs]. [gestartet] kommt einmal, sobald wirklich Ton herauskommt (für
     * „angehört“). Gehört der Ton schon zu [schluessel], geht es nur weiter.
     */
    fun spielen(schluessel: String, ton: Ton, abMs: Long = 0, gestartet: () -> Unit = {}) {
        sperre.withLock {
            if (zustand.value.schluessel != schluessel) {
                this.ton?.vergessen()
                this.ton = ton
                position = ((abMs * ton.rate) / 1000).toInt().coerceIn(0, ton.proben.size)
                beimStart = gestartet
                leeren = true
            } else if (this.ton !== ton) {
                ton.vergessen()
            }
            val t = this.ton ?: return
            if (position >= t.proben.size) position = 0
            spielen = true
            zustand.value = Wiedergabe(schluessel, true, positionMs(), t.dauerMs)
            if (faden?.isAlive != true) faden = Thread(::laufen, "Sprachnachricht").apply { isDaemon = true; start() }
            wecker.signalAll()
        }
    }

    /** Spielt die angehaltene Nachricht weiter. */
    fun fortsetzen() = sperre.withLock {
        val t = ton ?: return@withLock
        if (position >= t.proben.size) position = 0
        spielen = true
        zustand.value = zustand.value.copy(spielt = true, fehler = false, positionMs = positionMs())
        if (faden?.isAlive != true) faden = Thread(::laufen, "Sprachnachricht").apply { isDaemon = true; start() }
        wecker.signalAll()
    }

    fun anhalten() = sperre.withLock {
        spielen = false
        zustand.value = zustand.value.copy(spielt = false, positionMs = positionMs())
        wecker.signalAll()
    }

    /** Springt an [ms] in der laufenden oder angehaltenen Nachricht. */
    fun springen(ms: Long) = sperre.withLock {
        val t = ton ?: return@withLock
        position = ((ms * t.rate) / 1000).toInt().coerceIn(0, t.proben.size)
        leeren = true
        zustand.value = zustand.value.copy(positionMs = positionMs())
        wecker.signalAll()
    }

    /** Hört auf und vergisst den Ton. */
    fun beenden() = sperre.withLock {
        spielen = false
        ton?.vergessen()
        ton = null
        zustand.value = Wiedergabe()
        wecker.signalAll()
    }

    private fun positionMs(): Long = ton?.let { position * 1000L / it.rate } ?: 0

    private fun laufen() {
        var leitung: SourceDataLine? = null
        var format: AudioFormat? = null
        var versuche = 0
        var letzter: Ton? = null
        var stillSeit = 0L
        val stueck = ByteArray(4096)
        try {
            while (true) {
                var flush = false
                val (t, pos) = sperre.withLock {
                    while (!spielen || ton == null) {
                        leitung?.let { if (it.isRunning) it.stop() }
                        wecker.await(1, TimeUnit.SECONDS)
                        if (!spielen && ton == null) {
                            leitung?.close()
                            leitung = null
                        }
                    }
                    flush = leeren
                    leeren = false
                    ton!! to position
                }
                if (t !== letzter) {
                    letzter = t
                    versuche = 0
                }
                try {
                    val f = AudioFormat(t.rate.toFloat(), 16, 1, true, false)
                    var l = leitung
                    if (l == null || format != f) {
                        l?.close()
                        l = ausgabe(f).apply { open(f, f.frameSize * t.rate / 5) } // 200 ms Puffer
                        leitung = l
                        format = f
                        log("SPRACHE_AUSGABE_OFFEN", t.rate)
                    }
                    if (flush) l.flush()
                    if (!l.isRunning) l.start()
                    if (pos >= t.proben.size) {
                        l.drain()
                        sperre.withLock {
                            if (ton === t && position >= t.proben.size) {
                                spielen = false
                                position = 0
                                zustand.value = zustand.value.copy(spielt = false, positionMs = 0)
                            }
                        }
                        continue
                    }
                    val frei = l.available() / 2 * 2
                    if (frei == 0) {
                        val jetzt = System.currentTimeMillis()
                        if (stillSeit == 0L) stillSeit = jetzt
                        if (jetzt - stillSeit > STEHT_MS) throw IllegalStateException("Ausgabe steht")
                        Thread.sleep(10)
                        continue
                    }
                    stillSeit = 0L
                    val n = minOf(frei / 2, stueck.size / 2, t.proben.size - pos)
                    for (i in 0 until n) {
                        val p = t.proben[pos + i].toInt()
                        stueck[2 * i] = p.toByte()
                        stueck[2 * i + 1] = (p shr 8).toByte()
                    }
                    l.write(stueck, 0, 2 * n)
                    val start = sperre.withLock {
                        if (ton === t && position == pos) position = pos + n
                        zustand.value = zustand.value.copy(positionMs = positionMs())
                        if (ton === t) beimStart.also { beimStart = null } else null
                    }
                    start?.invoke()
                } catch (e: InterruptedException) {
                    throw e
                } catch (fehler: Exception) {
                    // Gerät weg oder belegt: neu öffnen und an derselben Stelle weiter (siehe Klassenkopf).
                    leitung?.let { still { it.close() } }
                    leitung = null
                    stillSeit = 0L
                    versuche++
                    log("SPRACHE_AUSGABE_NEU", versuche)
                    if (versuche > NEUVERSUCHE) {
                        log("SPRACHE_AUSGABE_FEHLER", fehler.javaClass.simpleName)
                        sperre.withLock {
                            spielen = false
                            zustand.value = zustand.value.copy(spielt = false, fehler = true)
                        }
                        versuche = 0
                    } else {
                        Thread.sleep(300L * versuche)
                    }
                }
            }
        } catch (_: InterruptedException) {
        } finally {
            stueck.fill(0)
            leitung?.let { still { it.close() } }
        }
    }

    companion object {
        const val STEHT_MS = 2_000L
        const val NEUVERSUCHE = 5
    }
}

/** Führt [block] aus und schluckt Fehler (Aufräumen, das nichts aufhalten darf). */
internal inline fun still(block: () -> Unit) {
    try {
        block()
    } catch (_: Exception) {
    }
}
