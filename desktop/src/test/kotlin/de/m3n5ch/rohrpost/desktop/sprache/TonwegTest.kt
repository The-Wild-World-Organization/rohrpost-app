package de.m3n5ch.rohrpost.desktop.sprache

import java.io.ByteArrayOutputStream
import java.lang.reflect.Proxy
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import javax.sound.sampled.LineUnavailableException
import javax.sound.sampled.SourceDataLine
import javax.sound.sampled.TargetDataLine
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Abspielen und Aufnehmen mit nachgebauten Leitungen: ohne Lautsprecher und Mikrofon, wie in der CI. */
class TonwegTest {
    /** Eine Ausgabe, die mitschreibt. [kaputt]: wirft beim ersten Schreiben (Gerät weg). */
    private fun ausgabe(mit: ByteArrayOutputStream, kaputt: Boolean = false): SourceDataLine {
        var laeuft = false
        return Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SourceDataLine::class.java)) { _, m, a ->
            when (m.name) {
                "start" -> { laeuft = true; null }
                "stop" -> { laeuft = false; null }
                "isRunning" -> laeuft
                "available" -> 4096
                "write" -> {
                    if (kaputt) throw IllegalArgumentException("weg")
                    synchronized(mit) { mit.write(a[0] as ByteArray, a[1] as Int, a[2] as Int) }
                    a[2]
                }
                "isOpen" -> true
                else -> null
            }
        } as SourceDataLine
    }

    @Test
    fun spieltAllesUndMeldetAngehoertEinmal() {
        val mit = ByteArrayOutputStream()
        val gestartet = CountDownLatch(1)
        var starts = 0
        val log = CopyOnWriteArrayList<String>()
        val a = Abspieler(log = { n, _ -> log += n }, ausgabe = { ausgabe(mit) })
        a.spielen("x", Ton(ShortArray(48_000) { it.toShort() }, 48_000)) { starts++; gestartet.countDown() }
        assertTrue(gestartet.await(5, TimeUnit.SECONDS))
        warten { !a.stand.value.spielt }
        assertEquals(96_000, mit.size())
        assertEquals(1, starts)
        assertEquals(0, a.stand.value.positionMs)
        a.beenden()
    }

    @Test
    fun oeffnetNeuWennDasGeraetWegIst() {
        val mit = ByteArrayOutputStream()
        var n = 0
        val log = CopyOnWriteArrayList<String>()
        val a = Abspieler(log = { name, _ -> log += name }, ausgabe = { ausgabe(mit, kaputt = n++ == 0) })
        a.spielen("x", Ton(ShortArray(4_800), 48_000))
        warten { mit.size() == 9_600 && !a.stand.value.spielt }
        assertTrue("SPRACHE_AUSGABE_NEU" in log)
        assertEquals(false, a.stand.value.fehler)
        a.beenden()
    }

    /** Ein Mikrofon mit Sinuston. [stumm]: liefert nie etwas (abgezogen). */
    private fun mikrofon(rate: Int, stumm: Boolean = false, geoeffnet: MutableList<Int>): TargetDataLine {
        var t = 0
        return Proxy.newProxyInstance(javaClass.classLoader, arrayOf(TargetDataLine::class.java)) { _, m, a ->
            when (m.name) {
                "open" -> { geoeffnet += rate; null }
                "available" -> if (stumm) 0 else { Thread.sleep(5); 2 * rate / 100 }
                "read" -> {
                    val b = a[0] as ByteArray
                    val von = a[1] as Int
                    val n = (a[2] as Int) / 2
                    for (i in 0 until n) {
                        val p = (sin(2 * PI * 440 * t++ / rate) * 8000).toInt()
                        b[von + 2 * i] = p.toByte()
                        b[von + 2 * i + 1] = (p shr 8).toByte()
                    }
                    2 * n
                }
                "isOpen", "isRunning" -> true
                else -> null
            }
        } as TargetDataLine
    }

    @Test
    fun nimmtAufUndLiefertOpus() {
        val geoeffnet = CopyOnWriteArrayList<Int>()
        val laenge = AtomicLong()
        val a = Aufnahme(pegel = { _, ms -> laenge.set(ms) }, voll = {}, mikrofon = { f -> mikrofon(f.sampleRate.toInt(), geoeffnet = geoeffnet) })
        a.starten()
        // Auf aufgenommene Länge warten, nicht auf die Uhr: Auf einem vollen Runner braucht schon Opus beim Start lange.
        warten { laenge.get() >= 1_200 }
        val e = assertNotNull(a.beenden())
        val ton = Ton.aus(e.datei)
        assertTrue(abs(ton.dauerMs - e.dauerMs) <= 1, "${ton.dauerMs} / ${e.dauerMs}")
        assertTrue(e.dauerMs >= 1_000)
        assertEquals(listOf(48_000), geoeffnet)
    }

    @Test
    fun steheMikrofonWirdNeuGeoeffnet() {
        val geoeffnet = CopyOnWriteArrayList<Int>()
        var n = 0
        val log = CopyOnWriteArrayList<String>()
        val a = Aufnahme(pegel = { _, _ -> }, voll = {}, log = { name, _ -> log += name }, mikrofon = { f -> mikrofon(f.sampleRate.toInt(), stumm = n++ == 0, geoeffnet = geoeffnet) })
        a.starten()
        Thread.sleep(Aufnahme.STEHT_MS + 1_800)
        val e = assertNotNull(a.beenden())
        assertTrue("SPRACHE_MIKROFON_NEU" in log)
        assertTrue(geoeffnet.size >= 2)
        // Die Lücke ist Stille, die Länge entspricht der echten Zeit.
        assertTrue(e.dauerMs >= Aufnahme.STEHT_MS, "${e.dauerMs}")
    }

    @Test
    fun ohneMikrofonKeineAufnahme() {
        val a = Aufnahme(pegel = { _, _ -> }, voll = {}, mikrofon = { throw LineUnavailableException() })
        a.starten()
        assertNull(a.beenden())
        assertEquals(Aufnahme.Grund.KEIN_MIKROFON, a.grund)
    }

    @Test
    fun zuKurzGehtNichtHinaus() {
        val a = Aufnahme(pegel = { _, _ -> }, voll = {}, mikrofon = { f -> mikrofon(f.sampleRate.toInt(), geoeffnet = ArrayList()) })
        a.starten()
        Thread.sleep(200)
        assertNull(a.beenden())
        assertEquals(Aufnahme.Grund.ZU_KURZ, a.grund)
    }

    private fun warten(bedingung: () -> Boolean) {
        val ende = System.currentTimeMillis() + 10_000
        while (!bedingung()) {
            check(System.currentTimeMillis() < ende) { "Zeit um" }
            Thread.sleep(10)
        }
    }
}
