package de.m3n5ch.rohrpost.desktop.sprache

import io.github.jaredmdobson.concentus.OpusApplication
import io.github.jaredmdobson.concentus.OpusDecoder
import io.github.jaredmdobson.concentus.OpusEncoder
import io.github.jaredmdobson.concentus.OpusSignal
import java.io.ByteArrayOutputStream

/**
 * Opus in Ogg (RFC 7845) für Sprachnachrichten vom PC: Concentus (reines Java, BSD-Lizenz wie libopus) rechnet,
 * hier liegt nur die Verpackung. Android spielt das seit Version 5 mit demselben `MediaPlayer`, der auch AAC
 * spielt, deshalb erreicht eine Sprachnachricht vom PC jede Fassung der App (AGENTS.md, Verträglichkeit).
 */
internal object Opus {
    const val ART = "audio/ogg"

    /** Opus rechnet intern immer mit 48 kHz, das Granule zählt in dieser Rate (RFC 7845, Abschnitt 4). */
    const val TAKT = 48_000

    /** Raten, die der Encoder annimmt. */
    val RATEN = intArrayOf(48_000, 24_000, 16_000, 12_000, 8_000)

    /** Etwa 180 KB je Minute, für Sprache mehr als genug (das Handy nimmt 32 kbit/s AAC). */
    const val BITRATE = 24_000

    /** 20 ms je Paket. */
    const val PAKET_MS = 20

    /** Pakete je Ogg-Seite (eine Sekunde). */
    private const val JE_SEITE = 50

    /** Feste Serie: Es gibt nur einen Strom je Datei, eine Zufallszahl brächte nichts und machte Tests unscharf. */
    private const val SERIE = 0x52505354 // "RPST"

    /** Nimmt Proben in [rate] Hz (mono) entgegen und liefert am Ende eine Ogg-Opus-Datei. Nicht threadsicher. */
    class Schreiber(val rate: Int) {
        private val encoder: OpusEncoder
        private val proPaket = rate * PAKET_MS / 1000
        private val rest = ShortArray(proPaket)
        private var restLaenge = 0
        private val pakete = ArrayList<ByteArray>()
        private val puffer = ByteArray(1500)

        /** Echte Proben (ohne Auffüllen am Ende), in [rate] Hz. */
        var proben = 0L
            private set

        init {
            require(rate in RATEN) { "Rate ungültig" }
            encoder = OpusEncoder(rate, 1, OpusApplication.OPUS_APPLICATION_VOIP).apply {
                bitrate = BITRATE
                signalType = OpusSignal.OPUS_SIGNAL_VOICE
                complexity = 10
            }
        }

        /** Vorlauf des Encoders in 48 kHz (Feld „pre-skip“ im Kopf). */
        val vorlauf: Int get() = encoder.lookahead * (TAKT / rate)

        fun schreiben(daten: ShortArray, laenge: Int = daten.size) {
            var i = 0
            while (i < laenge) {
                val n = minOf(proPaket - restLaenge, laenge - i)
                daten.copyInto(rest, restLaenge, i, i + n)
                restLaenge += n
                i += n
                if (restLaenge == proPaket) paket()
            }
            proben += laenge
        }

        private fun paket() {
            val n = encoder.encode(rest, 0, proPaket, puffer, 0, puffer.size)
            pakete += puffer.copyOf(n)
            restLaenge = 0
        }

        /** Die fertige Datei. Danach ist der Schreiber leer. */
        fun fertig(): ByteArray {
            if (restLaenge > 0) {
                rest.fill(0, restLaenge)
                paket()
            }
            // Ein Paket Stille mehr, damit der Vorlauf des Encoders nicht das Ende abschneidet.
            rest.fill(0)
            paket()
            val aus = ByteArrayOutputStream()
            aus.write(Ogg.seite(listOf(kopf(vorlauf)), 0, SERIE, 0, Ogg.BOS))
            aus.write(Ogg.seite(listOf(KOMMENTAR), 0, SERIE, 1, 0))
            val schritt = (TAKT / rate).toLong()
            val ende = vorlauf + proben * schritt
            var folge = 2
            var gezaehlt = 0L
            for (anfang in pakete.indices step JE_SEITE) {
                val stueck = pakete.subList(anfang, minOf(anfang + JE_SEITE, pakete.size))
                gezaehlt += stueck.size * PAKET_MS * (TAKT / 1000).toLong()
                val letzte = anfang + JE_SEITE >= pakete.size
                aus.write(Ogg.seite(stueck, if (letzte) ende else minOf(gezaehlt, ende), SERIE, folge++, if (letzte) Ogg.EOS else 0))
            }
            pakete.forEach { it.fill(0) }
            pakete.clear()
            rest.fill(0)
            return aus.toByteArray()
        }

        override fun toString(): String = "Opus.Schreiber($rate Hz)"
    }

    /** Der Kopf „OpusHead“ (RFC 7845, Abschnitt 5.1): Version 1, mono, Vorlauf, Rate 48 kHz, ohne Verstärkung. */
    fun kopf(vorlauf: Int): ByteArray = ByteArray(19).also {
        "OpusHead".toByteArray(Charsets.US_ASCII).copyInto(it)
        it[8] = 1
        it[9] = 1
        it[10] = vorlauf.toByte()
        it[11] = (vorlauf ushr 8).toByte()
        val r = TAKT
        for (i in 0 until 4) it[12 + i] = (r ushr (8 * i)).toByte()
    }

    /** Der Kommentar „OpusTags“ (Abschnitt 5.2) mit Hersteller „Rohrpost“ und ohne Einträge. */
    val KOMMENTAR: ByteArray = ByteArray(8 + 4 + 8 + 4).also {
        "OpusTags".toByteArray(Charsets.US_ASCII).copyInto(it)
        it[8] = 8
        "Rohrpost".toByteArray(Charsets.US_ASCII).copyInto(it, 12)
    }

    /** Ob [b] eine Ogg-Datei ist. */
    fun istOgg(b: ByteArray): Boolean = b.size >= 4 && b[0] == 'O'.code.toByte() && b[1] == 'g'.code.toByte() && b[2] == 'g'.code.toByte() && b[3] == 'S'.code.toByte()

    /** Macht aus einer Ogg-Opus-Datei Proben in 48 kHz, mono (mehrere Kanäle werden gemittelt). */
    fun dekodieren(datei: ByteArray): Ton {
        val pakete = Ogg.pakete(datei)
        require(pakete.size >= 2) { "Kein Opus" }
        val kopf = pakete[0].daten
        require(kopf.size >= 19 && String(kopf, 0, 8, Charsets.US_ASCII) == "OpusHead") { "Kein Opus" }
        require(kopf[8].toInt() and 0xF0 == 0) { "Opus-Version unbekannt" }
        val kanaele = kopf[9].toInt() and 0xFF
        require(kanaele in 1..2 && (kopf.size < 19 || kopf[18].toInt() == 0)) { "Opus-Kanäle nicht unterstützt" }
        val vorlauf = (kopf[10].toInt() and 0xFF) or ((kopf[11].toInt() and 0xFF) shl 8)
        require(String(pakete[1].daten, 0, minOf(8, pakete[1].daten.size), Charsets.US_ASCII) == "OpusTags") { "Kein Opus" }
        val decoder = OpusDecoder(TAKT, kanaele)
        val rahmen = ShortArray(TAKT * 120 / 1000 * kanaele)
        val aus = Probenpuffer()
        var ende = 0L
        for (p in pakete.drop(2)) {
            if (p.daten.isEmpty()) continue
            val n = decoder.decode(p.daten, 0, p.daten.size, rahmen, 0, rahmen.size / kanaele, false)
            for (i in 0 until n) {
                aus.add(if (kanaele == 1) rahmen[i] else ((rahmen[2 * i] + rahmen[2 * i + 1]) / 2).toShort())
            }
            ende = p.granule
        }
        rahmen.fill(0)
        val alle = aus.fertig()
        // Vorlauf vorn weg, hinten bis zum letzten Granule (RFC 7845, Abschnitt 4.4).
        val bis = (ende - vorlauf).coerceIn(0, (alle.size - vorlauf).coerceAtLeast(0).toLong()).toInt()
        val ton = Ton(alle.copyOfRange(minOf(vorlauf, alle.size), minOf(vorlauf, alle.size) + bis), TAKT)
        alle.fill(0)
        return ton
    }
}
