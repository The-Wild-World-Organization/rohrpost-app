package de.m3n5ch.rohrpost.desktop.galerie

import de.m3n5ch.rohrpost.kern.Ablage
import de.m3n5ch.rohrpost.kern.Anhangsstand
import de.m3n5ch.rohrpost.kern.Brieftraeger
import de.m3n5ch.rohrpost.kern.Nachrichtenkennung
import de.m3n5ch.rohrpost.kern.Protokollfehler
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.FilterOutputStream
import java.io.IOException
import java.io.OutputStream
import java.nio.channels.Channels
import java.nio.channels.FileChannel
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.FileTime
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Ein Foto oder Video, das auf dem PC liegt und in die Galerie darf. */
internal class Galerieposten(
    val konto: String,
    val kennung: Nachrichtenkennung,
    /** Sendezeit, auf allen Geräten gleich: So heißt die Datei nach neuem Koppeln wieder genauso. */
    val zeit: Long,
    val eingang: Long,
    val ziel: Galerieziel,
) {
    val schluessel: String get() = "$konto/$kennung"
    override fun toString(): String = "Galerieposten"
}

/** Woher die Fotos und Videos kommen: der Kern ([Kerngalerie]), im Test ein Nachbau. */
internal interface Galeriequelle {
    /** [alle]: der ganze Verlauf, sonst nur die letzten Nachrichten je Gespräch. */
    fun posten(alle: Boolean): List<Galerieposten>

    /** Schreibt den geprüft entschlüsselten Inhalt nach [aus]. Wirft [Protokollfehler], wenn er nicht stimmt. */
    fun schreiben(p: Galerieposten, aus: OutputStream)
}

internal class Kerngalerie(private val b: Brieftraeger) : Galeriequelle {
    override fun posten(alle: Boolean): List<Galerieposten> = b.verlauf.gespraeche().flatMap { g ->
        b.verlauf.nachrichten(g.konto, if (alle) Int.MAX_VALUE else ZULETZT).mapNotNull { n ->
            val a = n.anhang?.takeIf { it.stand == Anhangsstand.DA && n.geloescht == null } ?: return@mapNotNull null
            Galerie.ziel(a.art, a.name)?.let { Galerieposten(n.gespraech, n.kennung, n.zeit, n.eingang, it) }
        }
    }

    override fun schreiben(p: Galerieposten, aus: OutputStream) = b.anhangOeffnen(p.konto, p.kennung, aus)

    private companion object {
        /** So viele Nachrichten je Gespräch sieht die Suche nach einer Änderung an, wie am Handy. */
        const val ZULETZT = 50
    }
}

/** Warum gerade nichts abgelegt wird. */
internal enum class Galerieproblem { ORDNER, SCHREIBEN }

/**
 * Legt Fotos und Videos aus Rohrpost, gesendet und empfangen, unverschlüsselt in `Bilder\Rohrpost` und
 * `Videos\Rohrpost` (Freigabe des Eigentümers vom 22.12.2026, ab Werk aus). Läuft nur, solange [an] `true` liefert.
 * Ausschalten lässt Abgelegtes liegen, Rohrpost löscht dort nie etwas Fertiges.
 *
 * Eins nach dem anderen auf einem eigenen Faden: in eine Datei `.<Name>.teil`, dann umbenennen, dann merken
 * (`desktop/galerie/<gespräch>/<kennung>`). Ein Absturz dazwischen ersetzt beim nächsten Mal dieselbe Datei durch
 * denselben Inhalt. Wer eine abgelegte Datei löscht, bekommt sie nicht wieder.
 *
 * Es heilt sich selbst: Klemmt der Ordner oder die Platte, kommt nach [wiederholenMs] der nächste Versuch über den
 * ganzen Verlauf. Lässt sich ein einzelner Anhang gerade nicht lesen, kommen die übrigen trotzdem dran. Nur was nicht zu seiner Art passt oder beschädigt ist, bleibt bis zum nächsten Start liegen.
 */
internal class Galeriedienst(
    private val quelle: Galeriequelle,
    private val ablage: Ablage,
    private val an: () -> Boolean,
    private val ordnerFinden: () -> Galerieordner? = Galerieordner::dieserRechner,
    private val log: (String, Any?) -> Unit = { _, _ -> },
    private val uhr: () -> Long = System::currentTimeMillis,
    private val sammelnMs: Long = 500,
    private val wiederholenMs: Long = 10 * 60_000L,
) : AutoCloseable {
    private val zustand = MutableStateFlow<Galerieproblem?>(null)
    val problem: StateFlow<Galerieproblem?> = zustand
    private val faden = ScheduledThreadPoolExecutor(1) { r -> Thread(r, "Galerie").apply { isDaemon = true } }
        .apply { executeExistingDelayedTasksAfterShutdownPolicy = false }
    private val vorgemerkt = AtomicBoolean()

    /** Beim Start und nach dem Einschalten zählt der ganze Verlauf. */
    private val alleOffen = AtomicBoolean(true)
    private val erneut = AtomicBoolean()

    @Volatile private var geschlossen = false

    // Nur auf dem Faden.
    private var letzterVoller = 0L
    private var ordner: Galerieordner? = null
    private var erledigt: HashSet<String>? = null
    private val untauglich = HashSet<String>()

    private fun laeuft() = !geschlossen && an()

    /** Etwas hat sich geändert: bald nachsehen. [alle] sucht durch den ganzen Verlauf (Start, Einschalten). */
    fun anstossen(alle: Boolean = false) {
        if (alle) alleOffen.set(true)
        if (!laeuft() || !vorgemerkt.compareAndSet(false, true)) return
        planen(sammelnMs) {
            vorgemerkt.set(false)
            durchgang()
        }
    }

    private fun planen(ms: Long, block: () -> Unit) {
        try {
            faden.schedule({
                try {
                    block()
                } catch (e: Exception) {
                    log("GALERIE_FEHLER", e.javaClass.simpleName)
                    spaeter()
                }
            }, ms, TimeUnit.MILLISECONDS)
        } catch (_: RejectedExecutionException) {
            // schon zu
        }
    }

    /** Noch einmal über alles, aber nicht sofort. */
    private fun spaeter() {
        alleOffen.set(true)
        if (geschlossen || !erneut.compareAndSet(false, true)) return
        planen(wiederholenMs) {
            erneut.set(false)
            anstossen()
        }
    }

    private fun durchgang() {
        if (!laeuft()) return
        val o = ordner ?: ordnerFinden()?.also { ordner = it; resteLoeschen(it) } ?: return klemmt(Galerieproblem.ORDNER)
        // Ab und zu der ganze Verlauf: Ein altes Video, das erst jetzt geladen wurde, steht nicht unter den letzten.
        val alle = alleOffen.getAndSet(false) || uhr() - letzterVoller >= VOLL_MS
        if (alle) letzterVoller = uhr()
        val fertig = erledigt ?: ablage.schluessel(PRAEFIX).mapTo(HashSet()) { it.removePrefix(PRAEFIX) }.also { erledigt = it }
        var zahl = 0
        var ungelesen = 0
        for (p in quelle.posten(alle)) {
            if (p.schluessel in fertig || p.schluessel in untauglich) continue
            if (!laeuft()) {
                // Mittendrin ausgeschaltet: Beim Einschalten fängt die Suche von vorn an.
                alleOffen.set(true)
                break
            }
            try {
                ablegen(p, o.fuer(p.ziel))
            } catch (_: Abgebrochen) {
                alleOffen.set(true)
                break
            } catch (_: Artfehler) {
                untauglich += p.schluessel
                log("GALERIE_ART_PASST_NICHT", null)
                continue
            } catch (_: Protokollfehler) {
                untauglich += p.schluessel
                log("GALERIE_INHALT_UNGUELTIG", null)
                continue
            } catch (_: Quellenfehler) {
                ungelesen++
                continue
            } catch (e: IOException) {
                // Platte voll, Ordner weg oder gesperrt: Das trifft alle, also nicht jedes Video einzeln versuchen.
                log("GALERIE_SCHREIBEN_FEHLER", e.javaClass.simpleName)
                if (zahl > 0) log("GALERIE_ABGELEGT", zahl)
                ordner = null
                return klemmt(Galerieproblem.SCHREIBEN)
            }
            ablage.schreiben(PRAEFIX + p.schluessel, ByteArray(0))
            fertig += p.schluessel
            zahl++
        }
        zustand.value = null
        if (zahl > 0) log("GALERIE_ABGELEGT", zahl)
        if (ungelesen > 0) {
            log("GALERIE_LESEN_FEHLER", ungelesen)
            spaeter()
        }
    }

    private fun klemmt(p: Galerieproblem) {
        if (zustand.value != p) log("GALERIE_KLEMMT", p.name)
        zustand.value = p
        spaeter()
    }

    private fun ablegen(p: Galerieposten, ziel: Path) {
        Files.createDirectories(ziel)
        val name = Galerie.dateiname(p.zeit, p.kennung.toString(), p.ziel.endung)
        val teil = ziel.resolve(".$name$TEIL")
        try {
            FileChannel.open(teil, StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING).use { kanal ->
                val platte = Abbrechbar(Channels.newOutputStream(kanal).buffered(PUFFER))
                val aus = Kopfpruefer(platte, p.ziel.mime)
                try {
                    quelle.schreiben(p, aus)
                } catch (e: Artfehler) {
                    throw e
                } catch (e: IOException) {
                    // Kam der Fehler nicht vom Schreiben, ist nur dieser eine Anhang nicht lesbar.
                    throw if (platte.fehler) e else Quellenfehler()
                }
                aus.fertig()
                kanal.force(true)
            }
            Files.setLastModifiedTime(teil, FileTime.fromMillis(p.eingang))
            val datei = ziel.resolve(name)
            try {
                Files.move(teil, datei, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(teil, datei, StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            try {
                Files.deleteIfExists(teil)
            } catch (_: IOException) {
                // Der nächste Start räumt auf.
            }
        }
    }

    /** Halbe Dateien von einem Absturz. Nur die eigenen, am Namen erkannt. */
    private fun resteLoeschen(o: Galerieordner) {
        for (d in listOf(o.bilder, o.videos)) {
            if (!Files.isDirectory(d)) continue
            try {
                Files.newDirectoryStream(d, ".Rohrpost_*$TEIL").use { reste -> reste.forEach { Files.deleteIfExists(it) } }
            } catch (_: Exception) {
                // beim nächsten Start wieder
            }
        }
    }

    private class Abgebrochen : IOException("abgebrochen")

    /** Der verschlüsselte Anhang ließ sich nicht lesen (gesperrt, Platte beschädigt). */
    private class Quellenfehler : IOException("Quelle")

    /** Ausschalten oder Beenden hält auch ein großes Video sofort an. [fehler]: Das Schreiben ist gescheitert, nicht das Lesen. */
    private inner class Abbrechbar(aus: OutputStream) : FilterOutputStream(aus) {
        var fehler = false
            private set

        override fun write(b: Int) = schreibend { out.write(b) }
        override fun write(b: ByteArray, off: Int, len: Int) = schreibend { out.write(b, off, len) }
        override fun flush() = schreibend { out.flush() }

        private inline fun schreibend(block: () -> Unit) {
            try {
                if (!laeuft()) throw Abgebrochen()
                block()
            } catch (e: IOException) {
                fehler = true
                throw e
            }
        }
    }

    /** Hält an und wartet kurz, bis eine angefangene Datei weg ist. */
    override fun close() {
        geschlossen = true
        // Nicht unterbrechen: Der Faden schreibt vielleicht gerade in die Ablage. Die Datei bricht von selbst ab.
        faden.shutdown()
        try {
            faden.awaitTermination(3, TimeUnit.SECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }

    companion object {
        const val PRAEFIX = "desktop/galerie/"
        private const val TEIL = ".teil"
        private const val PUFFER = 256 * 1024
        private const val VOLL_MS = 10 * 60_000L
    }
}
