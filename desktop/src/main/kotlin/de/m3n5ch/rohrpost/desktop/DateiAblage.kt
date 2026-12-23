package de.m3n5ch.rohrpost.desktop

import de.m3n5ch.rohrpost.kern.Ablage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.security.SecureRandom
import java.util.TreeMap
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Die [Ablage] des PCs: alles in einer Datei, verschlüsselt mit AES-256-GCM aus der Java-Plattform (JCE, nichts
 * Eigenes). Den 32-Byte-Hauptschlüssel erzeugt der PC beim ersten Start zufällig und legt ihn nur über den
 * [Schluesselschutz] der Plattform ab (Windows DPAPI), nie im Klartext auf der Platte.
 *
 * Dateien im Ordner [ordner]: `schluessel.dpapi` (Hauptschlüssel, geschützt) und `ablage.rpa`:
 * `"RPA1"` (4 Bytes), Nonce (12 Bytes), danach AES-GCM-Chiffretext mit Tag (16 Bytes), Zusatzdaten `"RPA1"`.
 * Klartext: Anzahl (Int), je Eintrag `writeUTF(Schlüssel)`, Länge (Int), Wert.
 * Geschrieben wird atomar (Temporärdatei, dann umbenennen), mit frischer Nonce bei jedem Schreiben. Eine falsche
 * MAC bricht immer ab.
 *
 * Seit D3 hängt jede Änderung nur noch einen Eintrag an `ablage.rpj` an (Änderungsverlauf, Entscheidung des
 * Eigentümers 18.12.2026, nicht die ganze Datei neu): Eintrag = Länge (Int), Nonce (12 Bytes), AES-GCM-Chiffretext mit Tag,
 * Zusatzdaten `"RPJ1"` und die laufende Nummer (Long, ab 0). Klartext: Anzahl (Int), je Änderung `writeUTF(Schlüssel)`,
 * Länge (Int, -1 löscht), Wert. Schlüssel und Werte sind verschlüsselt, auch die Namen. Beim Öffnen wird `ablage.rpa` gelesen
 * und der Verlauf darauf abgespielt. Ein halber letzter Eintrag (Absturz beim Schreiben) zählt nicht und wird abgeschnitten, ein
 * vollständiger mit falscher MAC oder Nummer bricht ab. Ab [VERDICHTEN_AB] Bytes schreibt [verdichten] den Stand als neue
 * `ablage.rpa` und löscht den Verlauf (nach einem Absturz dazwischen spielt sich der alte Verlauf harmlos noch einmal ab).
 */
class DateiAblage internal constructor(
    private val ordner: Path,
    private val schutz: Schluesselschutz,
    private val nonce: () -> ByteArray,
) : Ablage {
    constructor(ordner: Path, schutz: Schluesselschutz) : this(ordner, schutz, { ByteArray(NONCE).also(zufall::nextBytes) })

    private val werte = TreeMap<String, ByteArray>()
    private val schluessel: SecretKeySpec
    private var naechsteNummer = 0L
    private var verlaufGroesse = 0L
    private var vernichtet = false

    init {
        Files.createDirectories(ordner)
        val schluesselDatei = ordner.resolve(SCHLUESSEL_DATEI)
        val hauptschluessel: ByteArray = if (Files.exists(schluesselDatei)) {
            schutz.oeffnen(Files.readAllBytes(schluesselDatei))
        } else {
            check(!Files.exists(ordner.resolve(ABLAGE_DATEI)) && !Files.exists(ordner.resolve(VERLAUF_DATEI))) { "Ablage ohne Schlüssel" }
            ByteArray(SCHLUESSEL).also(zufall::nextBytes).also { dauerhaftSchreiben(schluesselDatei, schutz.schuetzen(it)) }
        }
        check(hauptschluessel.size == SCHLUESSEL) { "Schlüssel ungültig" }
        schluessel = SecretKeySpec(hauptschluessel, "AES")
        hauptschluessel.fill(0)
        val datei = ordner.resolve(ABLAGE_DATEI)
        if (Files.exists(datei)) lesen(Files.readAllBytes(datei))
        verlaufAbspielen()
    }

    @Synchronized override fun lesen(schluessel: String): ByteArray? = werte[schluessel]?.copyOf()

    @Synchronized override fun schluessel(praefix: String): List<String> =
        werte.tailMap(praefix).keys.takeWhile { it.startsWith(praefix) }.toList()

    @Synchronized override fun uebernehmen(aenderungen: Map<String, ByteArray?>) {
        if (aenderungen.isEmpty()) return
        check(!vernichtet) { "Ablage gelöscht" }
        val vorher = TreeMap(werte)
        for ((k, wert) in aenderungen) if (wert == null) werte.remove(k) else werte[k] = wert.copyOf()
        try {
            anhaengen(aenderungen)
        } catch (fehler: Exception) {
            // Wie die Ablage von Android: Erst wenn es auf der Platte liegt, gilt es. Ein halb geschriebener Eintrag wird abgeschnitten.
            werte.clear()
            werte.putAll(vorher)
            try {
                FileChannel.open(ordner.resolve(VERLAUF_DATEI), StandardOpenOption.WRITE).use { it.truncate(verlaufGroesse) }
            } catch (_: Exception) {
                // Beim nächsten Öffnen zählt ein halber Eintrag nicht.
            }
            throw fehler
        }
        // Die Änderung ist dauerhaft. Scheitert das Verdichten, bleibt sie gültig und es wird beim nächsten Mal versucht.
        if (verlaufGroesse > VERDICHTEN_AB) {
            try {
                verdichten()
            } catch (_: Exception) {
                // bewusst still
            }
        }
    }

    /**
     * „Dieses Gerät abmelden“: Ab jetzt ist die Ablage leer, und kein Faden, der noch läuft, legt die Dateien wieder
     * an. Die Dateien selbst löscht [Abmeldung], sobald niemand mehr schreibt.
     */
    @Synchronized internal fun vernichten() {
        vernichtet = true
        werte.values.forEach { it.fill(0) }
        werte.clear()
    }

    /** Hängt eine Änderung an den Verlauf an und zwingt sie auf die Platte. */
    private fun anhaengen(aenderungen: Map<String, ByteArray?>) {
        val klar = ByteArrayOutputStream().also { aus ->
            DataOutputStream(aus).use { d ->
                d.writeInt(aenderungen.size)
                for ((k, wert) in aenderungen) {
                    d.writeUTF(k)
                    if (wert == null) {
                        d.writeInt(-1)
                    } else {
                        d.writeInt(wert.size)
                        d.write(wert)
                    }
                }
            }
        }.toByteArray()
        val n = nonce()
        check(n.size == NONCE) { "Nonce ungültig" }
        val chiffre = Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.ENCRYPT_MODE, schluessel, GCMParameterSpec(TAG_BITS, n))
            updateAAD(verlaufZusatz(naechsteNummer))
            doFinal(klar)
        }
        klar.fill(0)
        val eintrag = ByteBuffer.allocate(4 + NONCE + chiffre.size).putInt(NONCE + chiffre.size).put(n).put(chiffre).array()
        FileChannel.open(ordner.resolve(VERLAUF_DATEI), StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.APPEND).use { kanal ->
            val puffer = ByteBuffer.wrap(eintrag)
            while (puffer.hasRemaining()) kanal.write(puffer)
            kanal.force(true)
        }
        naechsteNummer++
        verlaufGroesse += eintrag.size
    }

    /** Schreibt den ganzen Stand als neue `ablage.rpa` und leert den Verlauf. */
    internal fun verdichten() {
        schreiben()
        Files.deleteIfExists(ordner.resolve(VERLAUF_DATEI))
        naechsteNummer = 0
        verlaufGroesse = 0
    }

    private fun verlaufZusatz(nummer: Long): ByteArray = ByteBuffer.allocate(VERLAUF_MAGIE.size + 8).put(VERLAUF_MAGIE).putLong(nummer).array()

    private fun verlaufAbspielen() {
        val datei = ordner.resolve(VERLAUF_DATEI)
        if (!Files.exists(datei)) return
        val bytes = Files.readAllBytes(datei)
        var pos = 0
        while (bytes.size - pos >= 4) {
            val laenge = ByteBuffer.wrap(bytes, pos, 4).int
            if (laenge < NONCE + TAG_BITS / 8) {
                // Nullen am Ende (NTFS nach Stromausfall) sind ein abgebrochenes Schreiben, alles andere ist beschädigt.
                check((pos until bytes.size).all { bytes[it].toInt() == 0 }) { "Ablage ungültig" }
                break
            }
            // Ein halber letzter Eintrag ist ein Absturz beim Schreiben: Er zählt nicht.
            if (bytes.size - pos - 4 < laenge) break
            val n = bytes.copyOfRange(pos + 4, pos + 4 + NONCE)
            val klar = try {
                Cipher.getInstance("AES/GCM/NoPadding").run {
                    init(Cipher.DECRYPT_MODE, schluessel, GCMParameterSpec(TAG_BITS, n))
                    updateAAD(verlaufZusatz(naechsteNummer))
                    doFinal(bytes, pos + 4 + NONCE, laenge - NONCE)
                }
            } catch (_: Exception) {
                throw IllegalStateException("Ablage ungültig")
            }
            try {
                DataInputStream(ByteArrayInputStream(klar)).use { d ->
                    repeat(d.readInt()) {
                        val k = d.readUTF()
                        val l = d.readInt()
                        if (l < 0) werte.remove(k) else werte[k] = ByteArray(l).also { d.readFully(it) }
                    }
                    check(d.read() == -1) { "Ablage ungültig" }
                }
            } finally {
                klar.fill(0)
            }
            naechsteNummer++
            pos += 4 + laenge
        }
        if (pos < bytes.size) {
            FileChannel.open(datei, StandardOpenOption.WRITE).use { it.truncate(pos.toLong()) }
        }
        verlaufGroesse = pos.toLong()
    }

    private fun schreiben() {
        val klar = ByteArrayOutputStream().also { aus ->
            DataOutputStream(aus).use { d ->
                d.writeInt(werte.size)
                for ((k, wert) in werte) {
                    d.writeUTF(k)
                    d.writeInt(wert.size)
                    d.write(wert)
                }
            }
        }.toByteArray()
        val n = nonce()
        check(n.size == NONCE) { "Nonce ungültig" }
        val chiffre = Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.ENCRYPT_MODE, schluessel, GCMParameterSpec(TAG_BITS, n))
            updateAAD(MAGIE)
            doFinal(klar)
        }
        klar.fill(0)
        val ziel = ordner.resolve(ABLAGE_DATEI)
        dauerhaftSchreiben(ziel, MAGIE + n + chiffre)
    }

    /** Temporärdatei schreiben und auf die Platte zwingen, dann umbenennen: Nach einem Absturz gilt die alte oder die neue Datei ganz. */
    private fun dauerhaftSchreiben(ziel: Path, bytes: ByteArray) {
        val temp = ziel.resolveSibling(ziel.fileName.toString() + ".neu")
        FileChannel.open(temp, StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING).use { kanal ->
            val puffer = ByteBuffer.wrap(bytes)
            while (puffer.hasRemaining()) kanal.write(puffer)
            kanal.force(true)
        }
        try {
            Files.move(temp, ziel, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(temp, ziel, StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private fun lesen(datei: ByteArray) {
        check(datei.size > MAGIE.size + NONCE + TAG_BITS / 8 && datei.copyOfRange(0, MAGIE.size).contentEquals(MAGIE)) { "Ablage ungültig" }
        val n = datei.copyOfRange(MAGIE.size, MAGIE.size + NONCE)
        val klar = try {
            Cipher.getInstance("AES/GCM/NoPadding").run {
                init(Cipher.DECRYPT_MODE, schluessel, GCMParameterSpec(TAG_BITS, n))
                updateAAD(MAGIE)
                doFinal(datei, MAGIE.size + NONCE, datei.size - MAGIE.size - NONCE)
            }
        } catch (_: Exception) {
            throw IllegalStateException("Ablage ungültig")
        }
        try {
            DataInputStream(ByteArrayInputStream(klar)).use { d ->
                repeat(d.readInt()) {
                    val k = d.readUTF()
                    werte[k] = ByteArray(d.readInt()).also { d.readFully(it) }
                }
                check(d.read() == -1) { "Ablage ungültig" }
            }
        } finally {
            klar.fill(0)
        }
    }

    override fun toString(): String = "DateiAblage"

    internal companion object {
        const val SCHLUESSEL_DATEI = "schluessel.dpapi"
        const val ABLAGE_DATEI = "ablage.rpa"
        const val VERLAUF_DATEI = "ablage.rpj"
        const val VERDICHTEN_AB = 4L * 1024 * 1024
        private val VERLAUF_MAGIE = "RPJ1".encodeToByteArray()
        private const val SCHLUESSEL = 32
        private const val NONCE = 12
        private const val TAG_BITS = 128
        private val MAGIE = "RPA1".encodeToByteArray()
        private val zufall = SecureRandom()
    }
}
