package de.m3n5ch.rohrpost.desktop.sprache

import java.io.ByteArrayOutputStream

/**
 * Ogg-Container (RFC 3533) für Opus-Sprachnachrichten vom PC. Nur Verpackung, kein Verfahren: Seiten mit Kopf,
 * Segmenttabelle und Prüfsumme (CRC-32 mit Polynom 0x04C11DB7, Startwert 0, ohne Spiegeln, wie in RFC 3533
 * Abschnitt 6). Testvektoren in `OggTest`.
 */
internal object Ogg {
    const val KOPF = 27
    const val BOS = 0x02
    const val EOS = 0x04
    private const val FORTSETZUNG = 0x01

    private val TABELLE = IntArray(256) { i ->
        var r = i shl 24
        repeat(8) { r = if (r and 0x80000000.toInt() != 0) (r shl 1) xor 0x04C11DB7 else r shl 1 }
        r
    }

    fun crc(daten: ByteArray, von: Int = 0, bis: Int = daten.size): Int {
        var c = 0
        for (i in von until bis) c = (c shl 8) xor TABELLE[((c ushr 24) xor (daten[i].toInt() and 0xFF)) and 0xFF]
        return c
    }

    /** Eine Seite mit ganzen [pakete]n (zusammen höchstens 255 Segmente). */
    fun seite(pakete: List<ByteArray>, granule: Long, serie: Int, folge: Int, flags: Int): ByteArray {
        val segmente = ArrayList<Int>()
        for (p in pakete) {
            var rest = p.size
            while (rest >= 255) {
                segmente += 255
                rest -= 255
            }
            segmente += rest
        }
        require(segmente.size <= 255) { "Seite zu groß" }
        val aus = ByteArrayOutputStream(KOPF + segmente.size + pakete.sumOf { it.size })
        aus.write("OggS".toByteArray(Charsets.US_ASCII))
        aus.write(0) // Version
        aus.write(flags)
        for (i in 0 until 8) aus.write((granule ushr (8 * i)).toInt() and 0xFF)
        klein32(aus, serie)
        klein32(aus, folge)
        klein32(aus, 0) // Prüfsumme, unten eingesetzt
        aus.write(segmente.size)
        segmente.forEach { aus.write(it) }
        pakete.forEach { aus.write(it) }
        val b = aus.toByteArray()
        val c = crc(b)
        for (i in 0 until 4) b[22 + i] = (c ushr (8 * i)).toByte()
        return b
    }

    /** Ein Paket mit dem Granule der Seite, auf der es endet. */
    class Paket(val daten: ByteArray, val granule: Long)

    /**
     * Liest alle Pakete eines Datenstroms (nur der ersten Serie). Wirft bei falscher Prüfsumme oder abgeschnittener
     * Seite: Eine beschädigte Sprachnachricht spielt nicht halb.
     */
    fun pakete(daten: ByteArray): List<Paket> {
        val aus = ArrayList<Paket>()
        var pos = 0
        var serie: Int? = null
        val offen = ByteArrayOutputStream()
        while (pos < daten.size) {
            require(daten.size - pos >= KOPF && daten[pos] == 'O'.code.toByte() && daten[pos + 1] == 'g'.code.toByte() &&
                daten[pos + 2] == 'g'.code.toByte() && daten[pos + 3] == 'S'.code.toByte()) { "Keine Ogg-Seite" }
            require(daten[pos + 4].toInt() == 0) { "Ogg-Version unbekannt" }
            val flags = daten[pos + 5].toInt() and 0xFF
            var granule = 0L
            for (i in 7 downTo 0) granule = (granule shl 8) or (daten[pos + 6 + i].toLong() and 0xFF)
            val s = klein32(daten, pos + 14)
            val pruef = klein32(daten, pos + 22)
            val anzahl = daten[pos + 26].toInt() and 0xFF
            require(daten.size - pos >= KOPF + anzahl) { "Ogg-Seite abgeschnitten" }
            var laenge = 0
            for (i in 0 until anzahl) laenge += daten[pos + KOPF + i].toInt() and 0xFF
            val ende = pos + KOPF + anzahl + laenge
            require(ende <= daten.size) { "Ogg-Seite abgeschnitten" }
            val kopie = daten.copyOfRange(pos, ende)
            for (i in 22 until 26) kopie[i] = 0
            require(crc(kopie) == pruef) { "Ogg-Prüfsumme falsch" }
            if (serie == null) serie = s
            if (s == serie) {
                if (flags and FORTSETZUNG == 0) offen.reset()
                var p = pos + KOPF + anzahl
                for (i in 0 until anzahl) {
                    val seg = daten[pos + KOPF + i].toInt() and 0xFF
                    offen.write(daten, p, seg)
                    p += seg
                    if (seg < 255) {
                        aus += Paket(offen.toByteArray(), granule)
                        offen.reset()
                    }
                }
            }
            pos = ende
        }
        return aus
    }

    private fun klein32(aus: ByteArrayOutputStream, wert: Int) {
        for (i in 0 until 4) aus.write((wert ushr (8 * i)) and 0xFF)
    }

    private fun klein32(b: ByteArray, pos: Int): Int =
        (b[pos].toInt() and 0xFF) or ((b[pos + 1].toInt() and 0xFF) shl 8) or ((b[pos + 2].toInt() and 0xFF) shl 16) or ((b[pos + 3].toInt() and 0xFF) shl 24)
}
