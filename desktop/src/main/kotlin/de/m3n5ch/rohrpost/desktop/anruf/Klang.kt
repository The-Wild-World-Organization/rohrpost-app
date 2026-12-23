package de.m3n5ch.rohrpost.desktop.anruf

import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.Clip
import kotlin.math.PI
import kotlin.math.sin

/** Welcher Ton zu welchem Stand gehört. */
internal enum class Klang { KLINGELN, RUFTON, BESETZT }

internal fun klangFuer(s: Anrufstand?): Klang? = when {
    s == null -> null
    s.phase == Anrufphase.KLINGELT_HIER -> Klang.KLINGELN
    s.phase == Anrufphase.KLINGELT_DORT -> Klang.RUFTON
    s.phase == Anrufphase.VORBEI && s.grund == "Besetzt" -> Klang.BESETZT
    else -> null
}

/**
 * Töne beim Klingeln, Warten und „Besetzt“, selbst erzeugt (Sinus, 16 Bit mono), ohne Datei und ohne Bibliothek.
 * Ohne Tonausgabe (kein Gerät, Test) passiert nichts.
 */
internal class Klaenge : AutoCloseable {
    private var clip: Clip? = null
    private var aktuell: Klang? = null
    private var zu = false

    @Synchronized
    fun spielen(klang: Klang?) {
        if (zu || klang == aktuell) return
        stoppen()
        aktuell = klang
        if (klang == null) return
        var c: Clip? = null
        try {
            c = AudioSystem.getClip()
            val daten = pcm(klang)
            c.open(FORMAT, daten, 0, daten.size)
            if (klang == Klang.BESETZT) c.loop(2) else c.loop(Clip.LOOP_CONTINUOUSLY)
            clip = c
        } catch (_: Exception) {
            // Kein Tongerät: still bleiben, die halb geöffnete Leitung freigeben.
            try { c?.close() } catch (_: Exception) {}
        }
    }

    private fun stoppen() {
        clip?.let { it.stop(); it.close() }
        clip = null
        aktuell = null
    }

    @Synchronized
    override fun close() {
        zu = true
        stoppen()
    }

    companion object {
        const val RATE = 22_050f
        private val FORMAT = AudioFormat(RATE, 16, 1, true, false)

        /** Eine Runde des Tons: Folge aus (Hertz oder 0 für Pause, Millisekunden), 16 Bit little endian. */
        internal fun pcm(klang: Klang): ByteArray {
            val teile: List<Pair<Int, Int>> = when (klang) {
                Klang.KLINGELN -> listOf(880 to 150, 0 to 80, 660 to 150, 0 to 80, 880 to 150, 0 to 80, 660 to 150, 0 to 1_160)
                Klang.RUFTON -> listOf(425 to 1_000, 0 to 4_000)
                Klang.BESETZT -> listOf(425 to 480, 0 to 480)
            }
            val aus = java.io.ByteArrayOutputStream()
            for ((hz, ms) in teile) {
                val n = (RATE * ms / 1000).toInt()
                for (i in 0 until n) {
                    // Kurze Ein- und Ausblendung gegen Knacken.
                    val rand = minOf(i, n - 1 - i).coerceAtMost(220) / 220.0
                    val v = if (hz == 0) 0.0 else sin(2 * PI * hz * i / RATE) * 0.25 * rand
                    val k = (v * Short.MAX_VALUE).toInt()
                    aus.write(k and 0xff)
                    aus.write((k shr 8) and 0xff)
                }
            }
            return aus.toByteArray()
        }
    }
}
