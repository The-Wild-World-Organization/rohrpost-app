package de.m3n5ch.rohrpost.kern

import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

/** Was in eine Sicherungsdatei ging oder aus ihr kam (Paket „Chats als Datei“). */
class Dateibericht(
    /** Beim Sichern: Nachrichten in der Datei. Beim Einspielen: Nachrichten, die neu dazukamen. */
    val nachrichten: Int,
    /** Anhänge, die in die Datei gingen oder aus ihr auf das Handy kamen. */
    val anhaenge: Int,
    /** Anhänge, die auf dem Handy lagen und in der Datei fehlen oder beschädigt sind. */
    val anhaengeFehlen: Int,
    /** Beim Einspielen: Die Datei hört mittendrin auf. Was davor stand, ist übernommen. */
    val abgeschnitten: Boolean = false,
    /** Beim Sichern: Anhänge, die nicht in der Datei sind, weil dieses Handy sie noch nicht geladen hat. */
    val nichtGeladen: Int = 0,
    /** Beim Sichern: Prüfsummen (hex) der Anhänge in der Datei. */
    val summen: Set<String> = emptySet(),
) {
    override fun toString(): String = "Dateibericht($nachrichten Nachrichten, $anhaenge Anhänge, $anhaengeFehlen fehlen)"
}

/**
 * Chats samt Anhängen in einer einzigen Datei, die der Mensch selbst aufhebt (Paket „Chats als Datei“, Wahl des
 * Eigentümers vom 27.12.2026). Keine neue Krypto: Vorn steht genau die [Sicherung] (`RPS1`, Schlüssel aus dem
 * [Sicherungscode]), dahinter die Anhänge in ihrer verschlüsselten Form ([Anhangsverschluesselung]). Deren
 * Schlüssel und Prüfsummen stehen nur in der Sicherung, daran prüft das Einspielen jeden einzelnen.
 *
 * Datei: `"RPD1" ‖ lang Länge ‖ Sicherung ‖ (byte 1 ‖ 32 Bytes SHA-256 ‖ lang Länge ‖ Anhang)* ‖ byte 0`. Alles
 * lässt sich in einem Zug schreiben und lesen, das Ziel muss kein Springen können (Google Drive und andere).
 * Zu sehen sind ohne Code nur Anzahl, Größe und Prüfsumme der verschlüsselten Anhänge.
 */
internal object Sicherungsdatei {
    private val MAGIE = "RPD1".encodeToByteArray()
    private const val PRUEFSUMME = 32
    private const val ANHANG = 1
    private const val ENDE = 0
    private const val PUFFER = 64 * 1024

    /** Größter Anhang, den eine Datei nennen darf: etwas mehr, als Rohrpost verschickt. */
    private val ANHANG_MAX = Anhangsverschluesselung.verschluesselteLaenge(Brieftraeger.SENDEN_MAX)

    /** Beginnt [ein] wie eine Sicherungsdatei? */
    fun passt(ein: InputStream): Boolean = try {
        MessageDigest.isEqual(roh(ein, MAGIE.size), MAGIE)
    } catch (_: EOFException) {
        false
    }

    fun kopf(aus: OutputStream, sicherung: ByteArray) {
        aus.write(MAGIE)
        aus.write(Schreiber().lang(sicherung.size.toLong()).fertig())
        aus.write(sicherung)
    }

    /**
     * Schreibt einen Anhang aus [quelle]. Ist er kürzer als [laenge], bricht es ab, sonst wäre alles danach
     * verschoben. Liefert, ob der Inhalt zur [pruefsumme] passt.
     */
    fun anhang(aus: OutputStream, pruefsumme: ByteArray, laenge: Long, quelle: InputStream, gelesen: (Int) -> Unit): Boolean {
        require(pruefsumme.size == PRUEFSUMME && laenge in 1..ANHANG_MAX) { "Anhang ungültig" }
        aus.write(ANHANG)
        aus.write(pruefsumme)
        aus.write(Schreiber().lang(laenge).fertig())
        val summe = MessageDigest.getInstance("SHA-256")
        uebertragen(quelle, laenge) { puffer, n ->
            aus.write(puffer, 0, n)
            summe.update(puffer, 0, n)
            gelesen(n)
        }
        return MessageDigest.isEqual(summe.digest(), pruefsumme)
    }

    fun ende(aus: OutputStream) = aus.write(ENDE)

    /** Liest Kopf und Sicherung. Danach steht [ein] vor dem ersten Anhang. */
    fun sicherung(ein: InputStream): ByteArray {
        try {
            if (!passt(ein)) throw Protokollfehler(Fehlerart.UNGUELTIG)
            val laenge = Leser(roh(ein, 8)).lang()
            if (laenge !in 1..Sicherung.DATEI_MAX) throw Protokollfehler(Fehlerart.UNGUELTIG)
            return roh(ein, laenge.toInt())
        } catch (_: EOFException) {
            throw Protokollfehler(Fehlerart.UNGUELTIG)
        }
    }

    /**
     * Geht die Anhänge der Reihe nach durch. [nehmen] bekommt Prüfsumme (Hex), Länge und einen Strom, der genau
     * diesen Anhang hergibt. Was es nicht liest, überspringt der nächste Schritt. Hört die Datei mittendrin auf,
     * wirft es [EOFException].
     */
    fun anhaenge(ein: InputStream, nehmen: (String, Long, InputStream) -> Unit) {
        while (true) {
            when (ein.read()) {
                ENDE -> {
                    if (ein.read() >= 0) throw Protokollfehler(Fehlerart.UNGUELTIG)
                    return
                }
                ANHANG -> Unit
                -1 -> throw EOFException()
                else -> throw Protokollfehler(Fehlerart.UNGUELTIG)
            }
            val summe = Verlauf.hex(roh(ein, PRUEFSUMME))
            val laenge = Leser(roh(ein, 8)).lang()
            if (laenge !in 1..ANHANG_MAX) throw Protokollfehler(Fehlerart.UNGUELTIG)
            val stueck = Stueck(ein, laenge)
            nehmen(summe, laenge, stueck)
            stueck.ueberspringen()
        }
    }

    private fun roh(ein: InputStream, anzahl: Int): ByteArray {
        val bytes = ByteArray(anzahl)
        var stelle = 0
        while (stelle < anzahl) {
            val n = ein.read(bytes, stelle, anzahl - stelle)
            if (n < 0) throw EOFException()
            stelle += n
        }
        return bytes
    }

    private inline fun uebertragen(ein: InputStream, laenge: Long, nehmen: (ByteArray, Int) -> Unit) {
        val puffer = ByteArray(PUFFER)
        var rest = laenge
        while (rest > 0) {
            val n = ein.read(puffer, 0, minOf(PUFFER.toLong(), rest).toInt())
            if (n < 0) throw EOFException()
            nehmen(puffer, n)
            rest -= n
        }
    }

    /** Genau [rest] Bytes aus [ein]. Endet [ein] vorher, wirft es, statt einen halben Anhang als ganzen auszugeben. */
    private class Stueck(private val ein: InputStream, private var rest: Long) : InputStream() {
        override fun read(): Int {
            val eins = ByteArray(1)
            return if (read(eins, 0, 1) < 0) -1 else eins[0].toInt() and 0xFF
        }

        override fun read(ziel: ByteArray, ab: Int, laenge: Int): Int {
            if (laenge == 0) return 0
            if (rest == 0L) return -1
            val n = ein.read(ziel, ab, minOf(laenge.toLong(), rest).toInt())
            if (n < 0) throw EOFException()
            rest -= n
            return n
        }

        fun ueberspringen() = uebertragen(this, rest) { _, _ -> }
    }
}
