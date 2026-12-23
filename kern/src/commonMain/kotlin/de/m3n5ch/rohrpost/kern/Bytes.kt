package de.m3n5ch.rohrpost.kern

import java.io.ByteArrayOutputStream

/**
 * Schreibt die eigenen Formate von Rohrpost (Prekeys, Inhalte, Kopplung): Zahlen big-endian, Bytefolgen
 * und Texte mit vorangestellter Länge (4 Bytes). Keine Krypto, nur Aufreihen.
 */
internal class Schreiber {
    private val puffer = ByteArrayOutputStream()

    fun byte(wert: Int): Schreiber = apply { puffer.write(wert and 0xFF) }

    fun zahl(wert: Int): Schreiber = apply {
        for (verschiebung in intArrayOf(24, 16, 8, 0)) puffer.write((wert ushr verschiebung) and 0xFF)
    }

    fun lang(wert: Long): Schreiber = apply {
        for (verschiebung in 56 downTo 0 step 8) puffer.write(((wert ushr verschiebung) and 0xFF).toInt())
    }

    fun roh(bytes: ByteArray): Schreiber = apply { puffer.write(bytes) }

    fun folge(bytes: ByteArray): Schreiber = apply { zahl(bytes.size); puffer.write(bytes) }

    fun text(wert: String): Schreiber = folge(wert.encodeToByteArray())

    fun fertig(): ByteArray = puffer.toByteArray()
}

/**
 * Liest, was [Schreiber] schreibt, streng: Jede Länge wird gegen eine Obergrenze und den Rest geprüft, am
 * Ende darf nichts übrig sein ([ende]). Fehler sind feste Texte ohne Eingabewerte (AGENTS.md, Regel 4).
 */
internal class Leser(private val daten: ByteArray) {
    private var stelle = 0

    private fun brauche(anzahl: Int) {
        if (anzahl < 0 || anzahl > daten.size - stelle) throw Protokollfehler(Fehlerart.UNGUELTIG)
    }

    fun byte(): Int {
        brauche(1)
        return daten[stelle++].toInt() and 0xFF
    }

    fun zahl(): Int {
        brauche(4)
        var wert = 0
        repeat(4) { wert = (wert shl 8) or (daten[stelle++].toInt() and 0xFF) }
        return wert
    }

    fun lang(): Long {
        brauche(8)
        var wert = 0L
        repeat(8) { wert = (wert shl 8) or (daten[stelle++].toLong() and 0xFF) }
        return wert
    }

    fun roh(anzahl: Int): ByteArray {
        brauche(anzahl)
        return daten.copyOfRange(stelle, stelle + anzahl).also { stelle += anzahl }
    }

    fun folge(hoechstens: Int): ByteArray {
        val laenge = zahl()
        if (laenge < 0 || laenge > hoechstens) throw Protokollfehler(Fehlerart.UNGUELTIG)
        return roh(laenge)
    }

    /** Text in UTF-8. Ungültige Zeichenfolgen lehnt er ab, statt sie zu ersetzen. */
    fun text(hoechstensBytes: Int): String {
        val bytes = folge(hoechstensBytes)
        return try {
            bytes.decodeToString(throwOnInvalidSequence = true)
        } catch (_: CharacterCodingException) {
            throw Protokollfehler(Fehlerart.UNGUELTIG)
        }
    }

    /** Der Rest darf nur aus Nullen bestehen (Polsterung), danach ist alles gelesen. */
    fun nurNullen() {
        while (stelle < daten.size) if (daten[stelle++] != 0.toByte()) throw Protokollfehler(Fehlerart.UNGUELTIG)
    }

    fun ende() {
        if (stelle != daten.size) throw Protokollfehler(Fehlerart.UNGUELTIG)
    }

    /** Ist alles gelesen? Für Felder, die eine neuere Fassung angehängt hat. */
    fun amEnde(): Boolean = stelle == daten.size
}
