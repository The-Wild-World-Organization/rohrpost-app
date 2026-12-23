package de.m3n5ch.rohrpost.kern

import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

internal fun hex(text: String): ByteArray {
    val rein = text.replace(" ", "")
    return ByteArray(rein.length / 2) { rein.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
}

internal fun ByteArray.alsHex(): String = joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }

/** Erwartet einen [Protokollfehler] der Art [art]. */
internal fun erwarteFehler(art: Fehlerart, block: () -> Unit) {
    val fehler = assertFailsWith<Protokollfehler> { block() }
    assertEquals(art, fehler.art)
}
