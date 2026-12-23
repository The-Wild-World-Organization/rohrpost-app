package de.m3n5ch.rohrpost.ablage

import de.m3n5ch.rohrpost.kern.Ablage
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
import java.security.SecureRandom
import java.util.TreeMap
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Die Ablage auf dem Handy ließ sich nicht lesen oder schreiben. Ohne Inhalte und ohne Ursache (AGENTS.md, Regel 4). */
class AblageFehler(val art: Art) : IOException(art.text) {
    enum class Art(val text: String) {
        BESCHAEDIGT("Ablage beschädigt"),
        SCHLUESSEL_FEHLT("Schlüssel der Ablage fehlt"),
        SCHREIBEN("Ablage nicht schreibbar"),
    }
}

/**
 * Die [Ablage] der App in einer einzigen Datei, verschlüsselt mit AES-256-GCM (AGENTS.md, Regel 5). Den Schlüssel
 * dafür verpackt der Android-Keystore ([Schluesselhuelle]), er liegt nur im Arbeitsspeicher offen.
 *
 * Format Version 1 (ändert sich nie, `DateiAblageTest` hält einen Testvektor fest):
 * - Kopf: `RPA1` (ASCII) und 16 Zufallsbytes, die Generation der Datei.
 * - Danach je [uebernehmen] ein Satz: Länge (4 Bytes, Big Endian) von allem Folgenden, 12 Bytes Nonce, dann
 *   AES-256-GCM (Tag 128 Bit) über den Inhalt. Zusätzliche Daten (AAD) sind Kopf und Nummer des Satzes (8 Bytes,
 *   ab 0), so lassen sich Sätze weder vertauschen noch aus einer anderen Datei einschieben.
 * - Inhalt eines Satzes: Zahl der Änderungen (4 Bytes), je Änderung Schlüssel (2 Bytes Länge, UTF-8), dann 0
 *   (löschen) oder 1 und der Wert (4 Bytes Länge, Bytes).
 *
 * Atomar: Ein Satz gilt erst, wenn er vollständig auf dem Speicher steht ([FileChannel.force]). Ein am Ende
 * abgeschnittener Satz (Absturz beim Schreiben) wird beim Öffnen weggeschnitten. Eine falsche MAC bricht immer ab
 * (AGENTS.md, Regel 1), auch im letzten Satz.
 *
 * Wächst die Datei weit über ihren Inhalt, schreibt die Ablage alles als einen Satz in eine neue Datei mit neuer
 * Generation und ersetzt die alte erst danach mit einem Umbenennen.
 */
class DateiAblage private constructor(
    private val datei: File,
    private val schluessel: SecretKeySpec,
    private val zufall: (Int) -> ByteArray,
) : Ablage {
    private val werte = TreeMap<String, ByteArray>()
    private var kopf = ByteArray(0)
    private var saetze = 0L
    private var laenge = 0L
    private var inhalt = 0L
    private var kaputt = false

    @Synchronized override fun lesen(schluessel: String): ByteArray? = werte[schluessel]?.copyOf()

    @Synchronized override fun schluessel(praefix: String): List<String> =
        werte.subMap(praefix, true, praefix + Char.MAX_VALUE, true).keys.filter { it.startsWith(praefix) }

    @Synchronized override fun uebernehmen(aenderungen: Map<String, ByteArray?>) {
        if (aenderungen.isEmpty()) return
        if (kaputt) throw AblageFehler(AblageFehler.Art.SCHREIBEN)
        val satz = satz(kopf, saetze, inhaltBytes(aenderungen), zufall(NONCE))
        try {
            FileChannel.open(datei.toPath(), StandardOpenOption.WRITE).use { kanal ->
                kanal.position(laenge)
                schreibeGanz(kanal, satz)
                kanal.force(false)
            }
        } catch (_: IOException) {
            zurueckschneiden()
            throw AblageFehler(AblageFehler.Art.SCHREIBEN)
        }
        laenge += satz.size
        saetze++
        anwenden(aenderungen)
        if (laenge > VERDICHTEN_AB && laenge > inhalt * VERDICHTEN_FAKTOR) leise { verdichten() }
    }

    private fun zurueckschneiden() {
        try {
            RandomAccessFile(datei, "rw").use { it.setLength(laenge) }
        } catch (_: IOException) {
            // Hängt ein halber Satz am Ende, ginge der nächste dahinter verloren. Deshalb nichts mehr schreiben.
            kaputt = true
        }
    }

    private fun anwenden(aenderungen: Map<String, ByteArray?>) {
        for ((k, v) in aenderungen) {
            werte.remove(k)?.let { inhalt -= k.length + it.size }
            if (v != null) {
                werte[k] = v.copyOf()
                inhalt += k.length + v.size
            }
        }
    }

    /** Schreibt alles als einen Satz in eine neue Datei und ersetzt die alte erst, wenn die neue vollständig ist. */
    private fun verdichten() {
        val neu = File(datei.path + NEU)
        val neuerKopf = MAGIE + zufall(GENERATION)
        val satz = satz(neuerKopf, 0, inhaltBytes(werte), zufall(NONCE))
        FileChannel.open(neu.toPath(), StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE).use {
            schreibeGanz(it, neuerKopf + satz)
            it.force(true)
        }
        if (!neu.renameTo(datei)) {
            neu.delete()
            return
        }
        ordnerSichern(datei.parentFile)
        kopf = neuerKopf
        saetze = 1
        laenge = (neuerKopf.size + satz.size).toLong()
    }

    private fun laden() {
        val bytes = datei.readBytes()
        if (bytes.size < KOPF || !bytes.copyOfRange(0, MAGIE.size).contentEquals(MAGIE)) throw AblageFehler(AblageFehler.Art.BESCHAEDIGT)
        kopf = bytes.copyOfRange(0, KOPF)
        var pos = KOPF
        while (pos < bytes.size) {
            // Unvollständig am Ende: Absturz beim Schreiben, dieser Satz galt nie.
            if (bytes.size - pos < 4) break
            val n = ByteBuffer.wrap(bytes, pos, 4).int
            if (n < NONCE + TAG || n > MAX_SATZ) throw AblageFehler(AblageFehler.Art.BESCHAEDIGT)
            if (bytes.size - pos - 4 < n) break
            val nonce = bytes.copyOfRange(pos + 4, pos + 4 + NONCE)
            val chiffre = bytes.copyOfRange(pos + 4 + NONCE, pos + 4 + n)
            val klar = try {
                gcm(Cipher.DECRYPT_MODE, schluessel, nonce, aad(kopf, saetze)).doFinal(chiffre)
            } catch (_: AEADBadTagException) {
                throw AblageFehler(AblageFehler.Art.BESCHAEDIGT)
            }
            anwenden(inhaltLesen(klar))
            saetze++
            pos += 4 + n
        }
        laenge = pos.toLong()
        if (laenge < bytes.size) {
            RandomAccessFile(datei, "rw").use { it.setLength(laenge) }
        }
    }

    private fun neuAnlegen() {
        kopf = MAGIE + zufall(GENERATION)
        val tmp = File(datei.path + NEU)
        FileChannel.open(tmp.toPath(), StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE).use {
            schreibeGanz(it, kopf)
            it.force(true)
        }
        if (!tmp.renameTo(datei)) throw AblageFehler(AblageFehler.Art.SCHREIBEN)
        ordnerSichern(datei.parentFile)
        laenge = kopf.size.toLong()
    }

    override fun toString(): String = "DateiAblage"

    companion object {
        private val MAGIE = "RPA1".encodeToByteArray()
        private const val GENERATION = 16
        private const val KOPF = 20
        private const val NONCE = 12
        private const val TAG = 16
        private const val SCHLUESSEL = 32
        private const val MAX_SATZ = 256 * 1024 * 1024
        private const val VERDICHTEN_AB = 1024 * 1024L
        private const val VERDICHTEN_FAKTOR = 3
        private const val NEU = ".neu"
        private val sicher = SecureRandom()
        private val echterZufall: (Int) -> ByteArray = { n -> ByteArray(n).also { sicher.nextBytes(it) } }

        /**
         * Öffnet die Ablage in [ordner] (`ablage.rpa` und `ablage.schluessel`) oder legt sie leer an. Der Schlüssel
         * entsteht nur zusammen mit einer neuen Ablage. Fehlt er zu einer vorhandenen, bleibt sie unlesbar.
         */
        fun oeffnen(ordner: File, huelle: Schluesselhuelle, zufall: (Int) -> ByteArray = echterZufall): DateiAblage {
            // Beim allerersten Start gibt es den Ordner noch nicht (Befund aus M10c: sonst „Daten nicht öffnen“).
            if (!ordner.isDirectory) {
                if (!ordner.mkdirs() && !ordner.isDirectory) throw AblageFehler(AblageFehler.Art.SCHREIBEN)
                ordner.parentFile?.let { verzeichnisSichern(it) }
            }
            val datei = File(ordner, "ablage.rpa")
            val schluesselDatei = File(ordner, "ablage.schluessel")
            File(datei.path + NEU).delete()
            File(schluesselDatei.path + NEU).delete()
            val roh = when {
                schluesselDatei.exists() -> huelle.auspacken(schluesselDatei.readBytes())
                datei.exists() -> throw AblageFehler(AblageFehler.Art.SCHLUESSEL_FEHLT)
                else -> zufall(SCHLUESSEL).also { neu ->
                    val tmp = File(schluesselDatei.path + NEU)
                    FileChannel.open(tmp.toPath(), StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE).use {
                        schreibeGanz(it, huelle.verpacken(neu))
                        it.force(true)
                    }
                    if (!tmp.renameTo(schluesselDatei)) throw AblageFehler(AblageFehler.Art.SCHREIBEN)
                    verzeichnisSichern(ordner)
                }
            }
            if (roh.size != SCHLUESSEL) throw AblageFehler(AblageFehler.Art.SCHLUESSEL_FEHLT)
            val ablage = DateiAblage(datei, SecretKeySpec(roh, "AES"), zufall)
            roh.fill(0)
            if (datei.exists()) ablage.laden() else ablage.neuAnlegen()
            return ablage
        }

        /** Schreibt den Eintrag im Verzeichnis fest (neuer Ordner, umbenannte Datei), damit ein Stromausfall ihn nicht verliert. */
        private fun verzeichnisSichern(verzeichnis: File) {
            try {
                FileChannel.open(verzeichnis.toPath(), StandardOpenOption.READ).use { it.force(true) }
            } catch (_: java.io.IOException) {
                // Nicht jedes Dateisystem erlaubt das für Ordner, dann bleibt es beim Schreiben der Datei selbst.
            }
        }

        internal fun aad(kopf: ByteArray, nummer: Long): ByteArray = kopf + ByteBuffer.allocate(8).putLong(nummer).array()

        private fun gcm(modus: Int, schluessel: SecretKeySpec, nonce: ByteArray, aad: ByteArray): Cipher =
            Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(modus, schluessel, GCMParameterSpec(TAG * 8, nonce))
                updateAAD(aad)
            }

        private fun DateiAblage.satz(kopf: ByteArray, nummer: Long, klar: ByteArray, nonce: ByteArray): ByteArray {
            val chiffre = gcm(Cipher.ENCRYPT_MODE, schluessel, nonce, aad(kopf, nummer)).doFinal(klar)
            return ByteBuffer.allocate(4 + NONCE + chiffre.size).putInt(NONCE + chiffre.size).put(nonce).put(chiffre).array()
        }

        internal fun inhaltBytes(aenderungen: Map<String, ByteArray?>): ByteArray {
            val puffer = ByteArrayOutputStream()
            DataOutputStream(puffer).use { aus ->
                aus.writeInt(aenderungen.size)
                for ((k, v) in aenderungen) {
                    val name = k.encodeToByteArray()
                    require(name.size <= 0xFFFF) { "Schlüssel zu lang" }
                    aus.writeShort(name.size)
                    aus.write(name)
                    if (v == null) {
                        aus.writeByte(0)
                    } else {
                        aus.writeByte(1)
                        aus.writeInt(v.size)
                        aus.write(v)
                    }
                }
            }
            return puffer.toByteArray()
        }

        private fun inhaltLesen(klar: ByteArray): Map<String, ByteArray?> {
            try {
                val ein = DataInputStream(klar.inputStream())
                val zahl = ein.readInt()
                if (zahl < 0) throw AblageFehler(AblageFehler.Art.BESCHAEDIGT)
                val ergebnis = LinkedHashMap<String, ByteArray?>()
                repeat(zahl) {
                    val name = ByteArray(ein.readUnsignedShort()).also { ein.readFully(it) }
                    val k = name.decodeToString(throwOnInvalidSequence = true)
                    ergebnis[k] = when (ein.readUnsignedByte()) {
                        0 -> null
                        1 -> {
                            val n = ein.readInt()
                            if (n < 0 || n > klar.size) throw AblageFehler(AblageFehler.Art.BESCHAEDIGT)
                            ByteArray(n).also { ein.readFully(it) }
                        }
                        else -> throw AblageFehler(AblageFehler.Art.BESCHAEDIGT)
                    }
                }
                if (ein.available() != 0) throw AblageFehler(AblageFehler.Art.BESCHAEDIGT)
                return ergebnis
            } catch (e: AblageFehler) {
                throw e
            } catch (_: Exception) {
                throw AblageFehler(AblageFehler.Art.BESCHAEDIGT)
            }
        }

        private fun schreibeGanz(kanal: FileChannel, bytes: ByteArray) {
            val puffer = ByteBuffer.wrap(bytes)
            while (puffer.hasRemaining()) kanal.write(puffer)
        }

        /** Damit das Umbenennen selbst einen Absturz übersteht (Linux). Klappt es nicht, bleibt es beim Umbenennen. */
        private fun ordnerSichern(ordner: File?) {
            if (ordner == null) return
            leise { FileChannel.open(ordner.toPath(), StandardOpenOption.READ).use { it.force(true) } }
        }

        private inline fun leise(block: () -> Unit) {
            try {
                block()
            } catch (_: Exception) {
                // bewusst still: Verdichten und Ordner sichern sind nur Zugaben, die Ablage bleibt gültig
            }
        }
    }
}
