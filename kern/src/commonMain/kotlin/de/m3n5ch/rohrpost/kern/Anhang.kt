package de.m3n5ch.rohrpost.kern

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow

/**
 * Wo ein verschlüsselter Anhang liegt und wie er sich öffnen lässt. Reist nur in einer Signal-Nachricht
 * ([Inhalt.Anhang]), der Server sieht nur [ablage] und den verschlüsselten Anhang.
 *
 * - [schluessel]: 64 Bytes, AES-256 und HMAC-SHA256, je Anhang frisch aus dem Zufall der Plattform
 * - [pruefsumme]: SHA-256 über den ganzen verschlüsselten Anhang
 * - [groesse]: Länge des Klartexts ohne Polsterung
 *
 * `toString()` zeigt keinen Schlüssel (AGENTS.md, Regel 4).
 */
class Anhangsverweis(
    val ablage: String,
    schluessel: ByteArray,
    pruefsumme: ByteArray,
    val groesse: Long,
    val art: String,
    val name: String? = null,
    val dauerMs: Long = 0,
) {
    private val schluesselBytes = schluessel.copyOf()
    private val pruefsummeBytes = pruefsumme.copyOf()

    val schluessel: ByteArray get() = schluesselBytes.copyOf()
    val pruefsumme: ByteArray get() = pruefsummeBytes.copyOf()

    init {
        require(ABLAGE.matches(ablage)) { "Ablagekennung ungültig" }
        require(schluesselBytes.size == Anhangsverschluesselung.SCHLUESSEL) { "Schlüssel muss 64 Bytes haben" }
        require(pruefsummeBytes.size == 32) { "Prüfsumme muss 32 Bytes haben" }
        require(groesse in 0..Anhangsverschluesselung.MAX_GROESSE) { "Größe ungültig" }
        require(art.isNotEmpty() && art.encodeToByteArray().size <= 128) { "Art ungültig" }
        require(name == null || name.encodeToByteArray().size in 1..255) { "Name ungültig" }
        require(dauerMs >= 0) { "Dauer ungültig" }
    }

    internal fun schreiben(schreiber: Schreiber) {
        schreiber.text(ablage).roh(schluesselBytes).roh(pruefsummeBytes).lang(groesse).text(art)
        if (name == null) schreiber.byte(0) else schreiber.byte(1).text(name)
        schreiber.lang(dauerMs)
    }

    override fun toString(): String = "Anhangsverweis($art, $groesse Bytes)"

    internal companion object {
        private val ABLAGE = Regex("[A-Za-z0-9_-]{1,128}")

        fun lesen(leser: Leser): Anhangsverweis {
            val ablage = leser.text(128)
            val schluessel = leser.roh(Anhangsverschluesselung.SCHLUESSEL)
            val pruefsumme = leser.roh(32)
            val groesse = leser.lang()
            val art = leser.text(128)
            val name = when (leser.byte()) {
                0 -> null
                1 -> leser.text(255)
                else -> throw Protokollfehler(Fehlerart.UNGUELTIG)
            }
            val dauer = leser.lang()
            return try {
                Anhangsverweis(ablage, schluessel, pruefsumme, groesse, art, name, dauer)
            } catch (_: IllegalArgumentException) {
                throw Protokollfehler(Fehlerart.UNGUELTIG)
            }
        }
    }
}

/** Ergebnis von [Anhangsverschluesselung.verschluesseln]: was hochgeladen wird und was in die Nachricht kommt. */
class VerschluesselterAnhang internal constructor(
    val daten: ByteArray,
    schluessel: ByteArray,
    val pruefsumme: ByteArray,
    val groesse: Long,
) {
    private val schluesselBytes = schluessel.copyOf()
    val schluessel: ByteArray get() = schluesselBytes.copyOf()

    /** Verweis für die Nachricht, sobald der Server die Ablagekennung genannt hat. */
    fun verweis(ablage: String, art: String, name: String? = null, dauerMs: Long = 0) =
        Anhangsverweis(ablage, schluesselBytes, pruefsumme, groesse, art, name, dauerMs)

    override fun toString(): String = "VerschluesselterAnhang(${daten.size} Bytes)"
}

/**
 * Ergebnis von [Anhangsverschluesselung.verschluesseln] mit Datenströmen: Der Anhang selbst steht schon in der
 * Ausgabe, hier nur, was in die Nachricht kommt. [laenge] ist die Länge des verschlüsselten Anhangs.
 */
internal class Anhangsschluessel(schluessel: ByteArray, val pruefsumme: ByteArray, val groesse: Long, val laenge: Long) {
    private val schluesselBytes = schluessel.copyOf()
    val schluessel: ByteArray get() = schluesselBytes.copyOf()

    override fun toString(): String = "Anhangsschluessel($groesse Bytes)"
}

/**
 * Anhänge wie bei Signal (`AttachmentCipherOutputStream`, `PaddingInputStream`): Klartext mit Nullen auf eine
 * Größenstufe gepolstert, dann `IV ‖ AES-256-CBC(PKCS#7) ‖ HMAC-SHA256(IV ‖ Chiffretext)`, darüber SHA-256 als
 * Prüfsumme in der Nachricht. Alle Verfahren kommen aus der Plattform (`javax.crypto`), hier wird nur
 * zusammengesetzt. Prüfsumme und MAC werden vor dem Entschlüsseln in konstanter Zeit verglichen, eine falsche
 * bricht immer ab.
 *
 * Seit M6 mit Datenströmen, damit auch große Anhänge (bis [MAX_GROESSE]) nicht ganz im Speicher liegen. Die
 * Fassungen mit Bytes rufen dieselben Schritte auf.
 */
object Anhangsverschluesselung {
    const val SCHLUESSEL = 64
    const val MAX_GROESSE = 1L shl 30

    /** Größte Klartextgröße, die Apps vor „Große Videos“ lesen. Darüber geht der Anhang als eigener Inhaltstyp. */
    const val MAX_GROESSE_ALT = 100L * 1024 * 1024
    private const val IV = 16
    private const val MAC = 32
    private const val BLOCK = 16
    private const val PUFFER = 64 * 1024
    private val zufall = SecureRandom()

    fun verschluesseln(klartext: ByteArray): VerschluesselterAnhang {
        require(klartext.size <= MAX_GROESSE) { "Anhang zu groß" }
        val schluessel = ByteArray(SCHLUESSEL).also { zufall.nextBytes(it) }
        val iv = ByteArray(IV).also { zufall.nextBytes(it) }
        return verschluesseln(klartext, schluessel, iv).also { schluessel.fill(0) }
    }

    /** Mit festem Schlüssel und IV, nur für [verschluesseln] und für Testvektoren. */
    internal fun verschluesseln(klartext: ByteArray, schluessel: ByteArray, iv: ByteArray): VerschluesselterAnhang {
        val aus = ByteArrayOutputStream()
        val ergebnis = verschluesseln(ByteArrayInputStream(klartext), klartext.size.toLong(), aus, schluessel, iv)
        return VerschluesselterAnhang(aus.toByteArray(), schluessel, ergebnis.pruefsumme, ergebnis.groesse)
    }

    /**
     * Liest genau [groesse] Bytes aus [eingabe] und schreibt den verschlüsselten Anhang nach [ausgabe]. Endet die
     * Eingabe früher oder später, bricht es ab (dann gilt die Ausgabe nicht).
     */
    internal fun verschluesseln(eingabe: InputStream, groesse: Long, ausgabe: OutputStream): Anhangsschluessel {
        require(groesse in 0..MAX_GROESSE) { "Anhang zu groß" }
        val schluessel = ByteArray(SCHLUESSEL).also { zufall.nextBytes(it) }
        val iv = ByteArray(IV).also { zufall.nextBytes(it) }
        return try {
            verschluesseln(eingabe, groesse, ausgabe, schluessel, iv)
        } finally {
            schluessel.fill(0)
        }
    }

    private fun verschluesseln(
        eingabe: InputStream,
        groesse: Long,
        ausgabe: OutputStream,
        schluessel: ByteArray,
        iv: ByteArray,
    ): Anhangsschluessel {
        require(schluessel.size == SCHLUESSEL && iv.size == IV)
        val aes = Cipher.getInstance("AES/CBC/PKCS5Padding")
        aes.init(Cipher.ENCRYPT_MODE, SecretKeySpec(schluessel, 0, 32, "AES"), IvParameterSpec(iv))
        val mac = mac(schluessel)
        val summe = MessageDigest.getInstance("SHA-256")
        var laenge = 0L
        fun hinaus(bytes: ByteArray?) {
            if (bytes == null || bytes.isEmpty()) return
            mac.update(bytes)
            summe.update(bytes)
            ausgabe.write(bytes)
            laenge += bytes.size
        }
        hinaus(iv)
        val puffer = ByteArray(PUFFER)
        try {
            var gelesen = 0L
            while (gelesen < groesse) {
                val n = eingabe.read(puffer, 0, minOf(PUFFER.toLong(), groesse - gelesen).toInt())
                if (n < 0) throw IllegalArgumentException("Eingabe kürzer als angegeben")
                gelesen += n
                hinaus(aes.update(puffer, 0, n))
            }
            if (eingabe.read() >= 0) throw IllegalArgumentException("Eingabe länger als angegeben")
            // Polsterung mit Nullen bis zur Größenstufe
            puffer.fill(0)
            var polster = gepolsterteGroesse(groesse) - groesse
            while (polster > 0) {
                val n = minOf(PUFFER.toLong(), polster).toInt()
                hinaus(aes.update(puffer, 0, n))
                polster -= n
            }
            hinaus(aes.doFinal())
        } finally {
            puffer.fill(0)
        }
        val tag = mac.doFinal()
        summe.update(tag)
        ausgabe.write(tag)
        laenge += tag.size
        return Anhangsschluessel(schluessel, summe.digest(), groesse, laenge)
    }

    fun entschluesseln(daten: ByteArray, verweis: Anhangsverweis): ByteArray {
        val aus = ByteArrayOutputStream()
        entschluesseln({ ByteArrayInputStream(daten) }, daten.size.toLong(), verweis, aus)
        return aus.toByteArray()
    }

    /**
     * Prüft den verschlüsselten Anhang (Länge [laenge], [quelle] öffnet ihn jedes Mal von vorn) und schreibt den
     * Klartext nach [ausgabe], ohne Polsterung. Erst ein Durchgang über alles für Prüfsumme und MAC, dann der
     * zweite zum Entschlüsseln, der die MAC noch einmal rechnet. Wirft es, gilt die Ausgabe nicht, auch wenn
     * schon etwas darin steht.
     */
    internal fun entschluesseln(quelle: () -> InputStream, laenge: Long, verweis: Anhangsverweis, ausgabe: OutputStream) {
        if (laenge < IV + BLOCK + MAC || (laenge - IV - MAC) % BLOCK != 0L) throw Protokollfehler(Fehlerart.UNGUELTIG)
        val schluessel = verweis.schluessel
        try {
            val erwartet = durchgang(quelle, laenge, schluessel, null, verweis)
            if (!MessageDigest.isEqual(erwartet.first, verweis.pruefsumme)) throw Protokollfehler(Fehlerart.UNGUELTIG)
            if (!MessageDigest.isEqual(erwartet.second, erwartet.third)) throw Protokollfehler(Fehlerart.UNGUELTIG)
            val zweiter = durchgang(quelle, laenge, schluessel, ausgabe, verweis)
            if (!MessageDigest.isEqual(zweiter.second, zweiter.third)) throw Protokollfehler(Fehlerart.UNGUELTIG)
        } finally {
            schluessel.fill(0)
        }
    }

    /** Prüft nur (Prüfsumme, MAC, Polsterung), ohne den Klartext herauszugeben. */
    internal fun pruefen(quelle: () -> InputStream, laenge: Long, verweis: Anhangsverweis) =
        entschluesseln(quelle, laenge, verweis, OutputStream.nullOutputStream())

    /**
     * Ein Durchgang: liefert SHA-256 über alles, die gerechnete MAC und die MAC aus der Datei. Mit [ausgabe]
     * wird auch entschlüsselt, die Polsterung geprüft und nur der Klartext geschrieben.
     */
    private fun durchgang(
        quelle: () -> InputStream,
        laenge: Long,
        schluessel: ByteArray,
        ausgabe: OutputStream?,
        verweis: Anhangsverweis,
    ): Triple<ByteArray, ByteArray, ByteArray> {
        val summe = MessageDigest.getInstance("SHA-256")
        val mac = mac(schluessel)
        val tag = ByteArray(MAC)
        val iv = ByteArray(IV)
        val groesse = verweis.groesse
        val gepolstert = laenge - IV - MAC
        // PKCS#7 hängt bei Vielfachen von 16 einen ganzen Block an, sonst füllt es auf.
        if (ausgabe != null && (groesse > gepolstert || (gepolsterteGroesse(groesse) / BLOCK + 1) * BLOCK != gepolstert)) {
            throw Protokollfehler(Fehlerart.UNGUELTIG)
        }
        var aes: Cipher? = null
        var geschrieben = 0L
        val puffer = ByteArray(PUFFER)
        quelle().use { ein ->
            var stelle = 0L
            while (stelle < laenge) {
                val n = ein.read(puffer, 0, minOf(PUFFER.toLong(), laenge - stelle).toInt())
                if (n < 0) throw Protokollfehler(Fehlerart.UNGUELTIG)
                summe.update(puffer, 0, n)
                // Bytes einzeln einordnen: IV, Chiffretext oder MAC am Ende
                var i = 0
                while (i < n) {
                    val pos = stelle + i
                    when {
                        pos < IV -> {
                            val k = minOf(n - i, (IV - pos).toInt())
                            System.arraycopy(puffer, i, iv, pos.toInt(), k)
                            mac.update(puffer, i, k)
                            i += k
                            if (pos + k == IV.toLong() && ausgabe != null) {
                                aes = Cipher.getInstance("AES/CBC/PKCS5Padding").apply {
                                    init(Cipher.DECRYPT_MODE, SecretKeySpec(schluessel, 0, 32, "AES"), IvParameterSpec(iv))
                                }
                            }
                        }
                        pos < laenge - MAC -> {
                            val k = minOf(n - i, (laenge - MAC - pos).toInt())
                            mac.update(puffer, i, k)
                            aes?.let { c -> schreiben(c.update(puffer, i, k), groesse, geschrieben, ausgabe!!).also { geschrieben = it } }
                            i += k
                        }
                        else -> {
                            val k = n - i
                            System.arraycopy(puffer, i, tag, (pos - (laenge - MAC)).toInt(), k)
                            i += k
                        }
                    }
                }
                stelle += n
            }
            if (ein.read() >= 0) throw Protokollfehler(Fehlerart.UNGUELTIG)
        }
        aes?.let { c ->
            val rest = try {
                c.doFinal()
            } catch (_: GeneralSecurityException) {
                throw Protokollfehler(Fehlerart.UNGUELTIG)
            }
            geschrieben = schreiben(rest, groesse, geschrieben, ausgabe!!)
            if (geschrieben != gepolsterteGroesse(groesse)) throw Protokollfehler(Fehlerart.UNGUELTIG)
        }
        puffer.fill(0)
        return Triple(summe.digest(), mac.doFinal(), tag)
    }

    /** Schreibt vom entschlüsselten Stück nur, was zum Klartext gehört. Die Polsterung dahinter muss aus Nullen bestehen. */
    private fun schreiben(stueck: ByteArray?, groesse: Long, bisher: Long, ausgabe: OutputStream): Long {
        if (stueck == null || stueck.isEmpty()) return bisher
        val nutz = (groesse - bisher).coerceIn(0, stueck.size.toLong()).toInt()
        if (nutz > 0) ausgabe.write(stueck, 0, nutz)
        for (i in nutz until stueck.size) {
            if (stueck[i] != 0.toByte()) {
                stueck.fill(0)
                throw Protokollfehler(Fehlerart.UNGUELTIG)
            }
        }
        stueck.fill(0)
        return bisher + stueck.size
    }

    /**
     * Größenstufen wie bei Signal: mindestens 541 Bytes, darüber Schritte von 5 %. Rundet die Gleitkommarechnung
     * einmal unter die Größe, gilt die Größe selbst, damit nie etwas abgeschnitten wird.
     */
    internal fun gepolsterteGroesse(groesse: Long): Long =
        max(groesse, max(541.0, floor(1.05.pow(ceil(ln(groesse.toDouble()) / ln(1.05))))).toLong())

    /** Länge des verschlüsselten Anhangs zu einer Klartextgröße. */
    internal fun verschluesselteLaenge(groesse: Long): Long = IV + (gepolsterteGroesse(groesse) / BLOCK + 1) * BLOCK + MAC

    private fun mac(schluessel: ByteArray): Mac =
        Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(schluessel, 32, 32, "HmacSHA256")) }
}
