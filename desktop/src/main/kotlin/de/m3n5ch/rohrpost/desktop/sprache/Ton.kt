package de.m3n5ch.rohrpost.desktop.sprache

import net.sourceforge.jaad.aac.Decoder
import net.sourceforge.jaad.aac.SampleBuffer

/**
 * Eine Sprachnachricht als Proben: 16 Bit, mono, [rate] Hz. Nur im Arbeitsspeicher (AGENTS.md, Regel 5), [vergessen]
 * überschreibt sie. `toString` verrät nur die Länge (Regel 4).
 */
internal class Ton(val proben: ShortArray, val rate: Int) {
    val dauerMs: Long get() = proben.size * 1000L / rate

    fun vergessen() = proben.fill(0)

    override fun toString(): String = "Ton($dauerMs ms, $rate Hz)"

    companion object {
        /**
         * Macht aus einer Sprachnachricht Proben, gleich welcher Fassung sie kommt: AAC in ADTS (Handy, `audio/aac`)
         * oder Opus in Ogg (PC, `audio/ogg`). Erkannt wird am Inhalt, nicht an der Art, die der Absender angibt.
         */
        fun aus(datei: ByteArray): Ton = when {
            Opus.istOgg(datei) -> Opus.dekodieren(datei)
            Adts.istAdts(datei) -> Adts.dekodieren(datei)
            else -> throw IllegalArgumentException("Tonformat unbekannt")
        }

        /** Für die Abschrift (whisper und Verwandte wollen 16 kHz mono). */
        const val ABSCHRIFT_RATE = 16_000
    }

    /**
     * Derselbe Ton in [ziel] Hz. Beim Verkleinern mittelt ein Fenster über die Proben, die auf eine fallen (einfacher
     * Tiefpass gegen Aliasing), beim Vergrößern wird linear eingefügt. Reicht für Sprache und für die Abschrift.
     */
    fun inRate(ziel: Int): Ton {
        if (ziel == rate) return Ton(proben.copyOf(), rate)
        val n = (proben.size.toLong() * ziel / rate).toInt()
        val aus = ShortArray(n)
        val schritt = rate.toDouble() / ziel
        for (i in 0 until n) {
            val mitte = i * schritt
            if (schritt <= 1.0) {
                val a = mitte.toInt().coerceAtMost(proben.size - 1)
                val b = (a + 1).coerceAtMost(proben.size - 1)
                val t = mitte - a
                aus[i] = (proben[a] * (1 - t) + proben[b] * t).toInt().toShort()
            } else {
                val von = mitte.toInt()
                val bis = minOf(proben.size, (mitte + schritt).toInt().coerceAtLeast(von + 1))
                var summe = 0L
                for (k in von until bis) summe += proben[k]
                aus[i] = (summe / (bis - von)).toInt().toShort()
            }
        }
        return Ton(aus, ziel)
    }
}

/** Wachsende Liste von Proben, die beim Wachsen den alten Inhalt überschreibt. */
internal class Probenpuffer(start: Int = 48_000) {
    private var daten = ShortArray(start)
    var laenge = 0
        private set

    fun add(p: Short) {
        if (laenge == daten.size) wachsen(laenge + 1)
        daten[laenge++] = p
    }

    fun add(p: ShortArray, n: Int = p.size) {
        if (laenge + n > daten.size) wachsen(laenge + n)
        p.copyInto(daten, laenge, 0, n)
        laenge += n
    }

    private fun wachsen(mindestens: Int) {
        val neu = daten.copyOf(maxOf(daten.size * 2, mindestens))
        daten.fill(0)
        daten = neu
    }

    fun fertig(): ShortArray = daten.copyOf(laenge).also { vergessen() }

    fun vergessen() {
        daten.fill(0)
        laenge = 0
    }
}

/**
 * AAC-LC in ADTS-Rahmen, wie das Handy Sprachnachrichten schickt (`audio/aac`, 44,1 kHz mono, siehe
 * `android/…/sprache/Adts.kt`). Den Rahmen liest Rohrpost selbst, rechnen tut JAAD (gemeinfrei, reines Java).
 */
internal object Adts {
    private val RATEN = intArrayOf(96000, 88200, 64000, 48000, 44100, 32000, 24000, 22050, 16000, 12000, 11025, 8000, 7350)

    /**
     * Ob die korrigierte Klasse `ICStream` aus diesem Modul geladen ist und nicht die fehlerhafte aus der Bibliothek
     * (Rauschfüllung macht sonst alles still, siehe Kopf dort). Das Log nennt es beim ersten Abspielen.
     */
    val korrigiert: Boolean by lazy {
        runCatching { net.sourceforge.jaad.aac.syntax.ICStream::class.java.getField("ROHRPOST_KORRIGIERT").getBoolean(null) }.getOrDefault(false)
    }

    fun istAdts(b: ByteArray): Boolean = b.size >= 7 && b[0] == 0xFF.toByte() && (b[1].toInt() and 0xF6) == 0xF0

    /** Proben in der Rate der Datei, mono (mehrere Kanäle gemittelt). Wirft bei kaputten Rahmen. */
    fun dekodieren(datei: ByteArray): Ton {
        require(istAdts(datei)) { "Kein ADTS" }
        val profil = (datei[2].toInt() ushr 6) and 3
        val index = (datei[2].toInt() ushr 2) and 0xF
        val kanaele = ((datei[2].toInt() and 1) shl 2) or ((datei[3].toInt() ushr 6) and 3)
        require(profil == 1 && index < RATEN.size && kanaele in 1..2) { "AAC-Art nicht unterstützt" }
        // AudioSpecificConfig (ISO/IEC 14496-3, 1.6.2.1): Objekttyp 2 (LC), Ratenindex, Kanäle.
        val objekt = profil + 1
        val asc = byteArrayOf(((objekt shl 3) or (index ushr 1)).toByte(), (((index and 1) shl 7) or (kanaele shl 3)).toByte())
        val decoder = Decoder(asc)
        val puffer = SampleBuffer().apply { setBigEndian(false) }
        val aus = Probenpuffer()
        var pos = 0
        while (pos + 7 <= datei.size) {
            require(datei[pos] == 0xFF.toByte() && (datei[pos + 1].toInt() and 0xF6) == 0xF0) { "ADTS-Rahmen kaputt" }
            val ohneCrc = datei[pos + 1].toInt() and 1 == 1
            val laenge = ((datei[pos + 3].toInt() and 3) shl 11) or ((datei[pos + 4].toInt() and 0xFF) shl 3) or ((datei[pos + 5].toInt() and 0xFF) ushr 5)
            val kopf = if (ohneCrc) 7 else 9
            require(laenge > kopf && pos + laenge <= datei.size) { "ADTS-Rahmen kaputt" }
            val rahmen = datei.copyOfRange(pos + kopf, pos + laenge)
            decoder.decodeFrame(rahmen, puffer)
            rahmen.fill(0)
            val d = puffer.data
            val k = puffer.channels.coerceAtLeast(1)
            var i = 0
            while (i + 2 * k <= d.size) {
                var summe = 0
                for (c in 0 until k) summe += ((d[i + 2 * c + 1].toInt() shl 8) or (d[i + 2 * c].toInt() and 0xFF)).toShort().toInt()
                aus.add((summe / k).toShort())
                i += 2 * k
            }
            d.fill(0)
            pos += laenge
        }
        return Ton(aus.fertig(), RATEN[index])
    }
}
