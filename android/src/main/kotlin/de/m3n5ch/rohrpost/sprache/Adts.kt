package de.m3n5ch.rohrpost.sprache

/**
 * ADTS-Rahmen für AAC (ISO/IEC 13818-7, Abschnitt 6.2 „Audio Data Transport Stream“): jeder AAC-Rahmen bekommt
 * einen Kopf von 7 Bytes ohne CRC. Kein Verfahren, nur Verpackung. Testvektoren in `AdtsTest`.
 */
object Adts {
    const val KOPF = 7

    /** Höchste Rahmenlänge samt Kopf (13 Bit). */
    const val MAX_RAHMEN = 0x1FFF

    /** Abtastraten in der Reihenfolge ihres Index im Kopf. */
    private val RATEN = intArrayOf(96000, 88200, 64000, 48000, 44100, 32000, 24000, 22050, 16000, 12000, 11025, 8000, 7350)

    /** Proben je AAC-LC-Rahmen. */
    const val PROBEN = 1024

    fun rateIndex(rate: Int): Int = RATEN.indexOf(rate).also { require(it >= 0) { "Abtastrate ungültig" } }

    /** Der Kopf für einen AAC-LC-Rahmen mit [nutzlast] Bytes, [rate] Hz und [kanaele] Kanälen. */
    fun kopf(nutzlast: Int, rate: Int, kanaele: Int): ByteArray {
        val laenge = nutzlast + KOPF
        require(nutzlast > 0 && laenge <= MAX_RAHMEN) { "Rahmen ungültig" }
        require(kanaele in 1..7) { "Kanäle ungültig" }
        val profil = 1 // AAC LC (Audio Object Type 2, im Kopf minus 1)
        val index = rateIndex(rate)
        return byteArrayOf(
            0xFF.toByte(),
            0xF1.toByte(), // Sync, MPEG-4, Layer 0, ohne CRC
            ((profil shl 6) or (index shl 2) or (kanaele shr 2)).toByte(),
            (((kanaele and 3) shl 6) or (laenge shr 11)).toByte(),
            ((laenge shr 3) and 0xFF).toByte(),
            (((laenge and 7) shl 5) or 0x1F).toByte(), // Pufferfüllstand 0x7FF: variable Bitrate
            0xFC.toByte(), // Rest des Füllstands, ein Rahmen je ADTS-Rahmen
        )
    }

    /**
     * Zählt die Rahmen in [daten] und prüft dabei jeden Kopf (Sync, ohne CRC, AAC LC, gleiche Rate und Kanäle,
     * Länge im Rahmen). Gibt `null` zurück, wenn etwas nicht passt oder ein Rest übrig bleibt.
     */
    fun rahmen(daten: ByteArray, rate: Int, kanaele: Int): Int? {
        val index = rateIndex(rate)
        var pos = 0
        var anzahl = 0
        while (pos < daten.size) {
            if (daten.size - pos < KOPF) return null
            val b = { i: Int -> daten[pos + i].toInt() and 0xFF }
            if (b(0) != 0xFF || b(1) != 0xF1) return null
            if (b(2) shr 6 != 1 || (b(2) shr 2) and 0xF != index) return null
            if (((b(2) and 1) shl 2) or (b(3) shr 6) != kanaele) return null
            val laenge = ((b(3) and 3) shl 11) or (b(4) shl 3) or (b(5) shr 5)
            if (laenge <= KOPF || pos + laenge > daten.size) return null
            pos += laenge
            anzahl++
        }
        return anzahl
    }

    /** Länge in Millisekunden für [rahmen] Rahmen bei [rate] Hz. */
    fun dauerMs(rahmen: Int, rate: Int): Long = rahmen.toLong() * PROBEN * 1000 / rate
}
