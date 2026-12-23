package de.m3n5ch.rohrpost.desktop.sprachmodell

import de.m3n5ch.rohrpost.desktop.sprache.Ton
import de.m3n5ch.rohrpost.kern.Ablage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** Wie es um das Sprachmodell auf diesem PC steht. */
internal sealed interface Modellstand {
    /** Beim Start: Programm und Modell werden gesucht und geprüft. */
    data object Pruefe : Modellstand

    /** whisper.cpp liegt nicht bei (Quelltext ohne Paketdateien): Abschrift und Diktieren gibt es hier nicht. */
    data object OhneProgramm : Modellstand

    /** Alles bereit zum Laden, aber noch nicht gewünscht. */
    data object Fehlt : Modellstand

    /** [bytes] sind schon da. [wartet]: kein Netz, es geht von selbst weiter. */
    data class Laedt(val bytes: Long, val wartet: Boolean = false) : Modellstand
    data object Bereit : Modellstand

    /** [grund] ist ein fester Name (`PLATZ`, `PRUEFSUMME`, …), nie der Text einer Ausnahme. */
    data class Gescheitert(val grund: String) : Modellstand
}

/**
 * Das eine Sprachmodell dieses PCs für Abschrift und Diktieren: lädt es auf Wunsch ([laden], nur Opt-in, AGENTS.md,
 * Regel 6), hält das Programm bereit und schreibt ab. Der Wunsch steht in der Ablage ([AN]).
 *
 * Selbstheilend: Wurde Rohrpost beim Laden beendet, geht es beim nächsten Start ab der erreichten Stelle weiter. Ohne
 * Netz versucht es der Lader jede Minute neu. Ein beschädigtes Modell fällt beim Start auf und wird neu geladen.
 * Nach [ruheMs] ohne Arbeit endet der Kindprozess (er belegt rund 1 GB), der nächste Ton startet ihn wieder.
 *
 * Es rechnet immer nur einer. Ein Diktat (`eilig`) kommt vor dem nächsten Stück einer laufenden Abschrift dran.
 */
internal class Sprachdienst(
    private val ablage: Ablage,
    private val ordner: Path,
    private val lieferung: Lieferung = Lieferung.MODELL,
    private val log: (String, Any?) -> Unit = { _, _ -> },
    private val engineSuchen: () -> Path? = { Engine.finden() },
    private val lader: () -> Herunterlader = { Herunterlader(ordner, log = log) },
    private val schreiber: (Path, Path, Abschreiber.Modus) -> Abschreiber = { e, m, modus -> Abschreiber(e, m, modus, log = log) },
    private val frei: (Path) -> Long = { Files.getFileStore(it).usableSpace },
    private val netzWartenMs: Long = 60_000,
    private val ruheMs: Long = 5 * 60_000L,
) : AutoCloseable {
    private val zustand = MutableStateFlow<Modellstand>(Modellstand.Pruefe)
    val stand: StateFlow<Modellstand> = zustand

    /** Kommt, sobald das Modell bereit ist (aus einem Hintergrundfaden). */
    @Volatile
    var beiBereit: () -> Unit = {}

    private val faden = Executors.newSingleThreadExecutor { r -> Thread(r, "Sprachmodell").apply { isDaemon = true } }
    private val waermer = Executors.newSingleThreadExecutor { r -> Thread(r, "Sprachmodell-Start").apply { isDaemon = true } }
    private val ruhe = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "Sprachmodell-Ruhe").apply { isDaemon = true } }
    private val modell: Path = ordner.resolve(lieferung.name)

    @Volatile
    private var engine: Path? = null

    // Der laufende Ladeauftrag. Wer ihn nicht mehr in der Hand hat (Abbruch), ändert den Stand nicht mehr.
    private val sperre = ReentrantLock()
    private val geaendert = sperre.newCondition()
    private var auftrag: Any? = null
    private var laufend: Herunterlader? = null

    // Die eine Spur zum Rechnen.
    private val spur = ReentrantLock(true)
    private val eilige = AtomicInteger()

    @Volatile
    private var abschreiber: Abschreiber? = null

    @Volatile
    private var modus = Abschreiber.Modus.AUTO

    @Volatile
    private var zuletzt = System.nanoTime()

    @Volatile
    private var geschlossen = false

    /** Sucht Programm und Modell. War das Modell gewünscht, wird es geprüft und, wenn nötig, (weiter) geladen. */
    fun starten() {
        ruhe.scheduleWithFixedDelay({ ausruhen() }, ruheMs, maxOf(1L, ruheMs / 5), TimeUnit.MILLISECONDS)
        faden.execute {
            val e = try {
                engineSuchen()
            } catch (_: IOException) {
                null
            }
            engine = e
            if (e == null) {
                log("SPRACHMODELL_OHNE_PROGRAMM", null)
                zustand.value = Modellstand.OhneProgramm
                return@execute
            }
            waisenBeenden(e)
            if (gewuenscht()) beauftragen(Modellstand.Pruefe) else zustand.value = Modellstand.Fehlt
        }
    }

    private fun gewuenscht(): Boolean = try {
        ablage.lesen(AN) != null
    } catch (_: Exception) {
        false
    }

    /** Lädt das Modell (Wunsch des Menschen, bleibt gemerkt). */
    fun laden() {
        if (engine == null || zustand.value == Modellstand.Bereit) return
        ruhigAblage { ablage.schreiben(AN, byteArrayOf(1)) }
        beauftragen(Modellstand.Laedt(0))
    }

    private fun beauftragen(anfang: Modellstand) {
        val meiner = Any()
        sperre.withLock {
            if (auftrag != null || geschlossen) return
            auftrag = meiner
            zustand.value = anfang
        }
        faden.execute { holen(meiner) }
    }

    /** Bricht das Laden ab und vergisst den Wunsch und das Angefangene. */
    fun abbrechen() = entfernen()

    /** Entfernt das Modell von diesem PC. Abschrift und Diktieren sind danach aus, abgeschriebene Texte bleiben. */
    fun entfernen() {
        sperre.withLock {
            auftrag = null
            laufend?.abbrechen()
            laufend = null
            geaendert.signalAll()
            if (engine != null) zustand.value = Modellstand.Fehlt
        }
        ruhigAblage { ablage.loeschen(AN) }
        faden.execute {
            // Wurde inzwischen neu geladen, bleibt alles.
            if (gewuenscht()) return@execute
            abschreiber?.close()
            abschreiber = null
            for (p in listOf(modell, ordner.resolve(lieferung.name + ".teil"))) {
                try {
                    Files.deleteIfExists(p)
                } catch (e: IOException) {
                    log("SPRACHMODELL_LOESCHEN_FEHLER", e.javaClass.simpleName)
                }
            }
            log("SPRACHMODELL_ENTFERNT", null)
        }
    }

    private fun melden(meiner: Any, neu: Modellstand, ende: Boolean = false): Boolean = sperre.withLock {
        if (auftrag !== meiner) return@withLock false
        zustand.value = neu
        if (ende) {
            auftrag = null
            laufend = null
        }
        true
    }

    private fun holen(meiner: Any) {
        while (true) {
            val h = lader()
            sperre.withLock {
                if (auftrag !== meiner) return
                laufend = h
            }
            val ergebnis = try {
                if (platzFehlt()) Ergebnis.Gescheitert("PLATZ") else {
                    var gemeldet = 0L
                    h.laden(lieferung) { b ->
                        // Höchstens alle paar MB, sonst zeichnet das Fenster ununterbrochen.
                        if (b - gemeldet >= lieferung.groesse / 500 || b == lieferung.groesse) {
                            gemeldet = b
                            melden(meiner, Modellstand.Laedt(b))
                        }
                    }
                }
            } catch (e: Exception) {
                log("SPRACHMODELL_FEHLER", e.javaClass.simpleName)
                Ergebnis.Gescheitert("FEHLER")
            }
            when {
                ergebnis is Ergebnis.Fertig -> {
                    if (melden(meiner, Modellstand.Bereit, ende = true)) beiBereit()
                    return
                }
                ergebnis is Ergebnis.Gescheitert && ergebnis.grund == "NETZ" -> {
                    if (!melden(meiner, Modellstand.Laedt(angefangen(), wartet = true))) return
                    sperre.withLock { if (auftrag === meiner) geaendert.await(netzWartenMs, TimeUnit.MILLISECONDS) }
                }
                ergebnis is Ergebnis.Gescheitert -> {
                    log("SPRACHMODELL_GESCHEITERT", ergebnis.grund)
                    melden(meiner, Modellstand.Gescheitert(ergebnis.grund), ende = true)
                    return
                }
                else -> return
            }
        }
    }

    private fun angefangen(): Long = try {
        Files.size(ordner.resolve(lieferung.name + ".teil"))
    } catch (_: IOException) {
        0
    }

    private fun platzFehlt(): Boolean {
        if (Files.exists(modell)) return false
        Files.createDirectories(ordner)
        return frei(ordner) < lieferung.groesse - angefangen() + PLATZ_RESERVE
    }

    private inline fun ruhigAblage(block: () -> Unit) {
        try {
            block()
        } catch (e: Exception) {
            log("SPRACHMODELL_ABLAGE_FEHLER", e.javaClass.simpleName)
        }
    }

    /** Startet das Programm schon, während jemand zu diktieren beginnt. Wartet nicht. */
    fun vorwaermen() {
        if (zustand.value != Modellstand.Bereit) return
        waermer.execute {
            if (!spur.tryLock()) return@execute
            try {
                schreiberHolen()?.let {
                    it.vorwaermen()
                    modus = it.modus
                }
                zuletzt = System.nanoTime()
            } finally {
                spur.unlock()
            }
        }
    }

    /**
     * Schreibt [ton] ab und wartet darauf. Leer heißt „nichts zu verstehen“, null heißt gescheitert (oder [weiter]
     * sagte zwischen zwei Stücken nein). [ton] bleibt unverändert, eigene Kopien werden überschrieben.
     */
    fun abschreiben(ton: Ton, eilig: Boolean = false, weiter: () -> Boolean = { true }): String? {
        val t = ton.inRate(Ton.ABSCHRIFT_RATE)
        val stuecke = try {
            Abschrifttext.stuecke(t)
        } finally {
            t.vergessen()
        }
        try {
            val teile = ArrayList<String>()
            for (s in stuecke) {
                if (!weiter()) return null
                if (Abschrifttext.still(s)) continue
                teile += (rechnen(s, eilig) ?: return null)
            }
            return Abschrifttext.zusammen(teile)
        } finally {
            stuecke.forEach { it.vergessen() }
        }
    }

    private fun rechnen(s: Ton, eilig: Boolean): String? {
        if (eilig) eilige.incrementAndGet()
        try {
            // Wer nicht eilig ist, lässt wartende Diktate vor.
            while (!eilig && eilige.get() > 0) Thread.sleep(50)
            spur.withLock {
                val a = schreiberHolen() ?: return null
                val text = a.abschreiben(s)
                modus = a.modus
                zuletzt = System.nanoTime()
                return text
            }
        } finally {
            if (eilig) eilige.decrementAndGet()
        }
    }

    /** Nur mit [spur] in der Hand. */
    private fun schreiberHolen(): Abschreiber? {
        val e = engine
        if (geschlossen || e == null || zustand.value != Modellstand.Bereit) return null
        return abschreiber ?: schreiber(e, modell, modus).also { abschreiber = it }
    }

    private fun ausruhen() {
        if (abschreiber == null || !spur.tryLock()) return
        try {
            if (System.nanoTime() - zuletzt < ruheMs * 1_000_000) return
            abschreiber?.close()
            abschreiber = null
            log("SPRACHMODELL_RUHT", null)
        } finally {
            spur.unlock()
        }
    }

    /** Beendet Programm und Laden. Der Wunsch bleibt, beim nächsten Start geht es weiter. */
    override fun close() {
        geschlossen = true
        sperre.withLock {
            auftrag = null
            laufend?.abbrechen()
            geaendert.signalAll()
        }
        abschreiber?.close()
        faden.shutdown()
        waermer.shutdown()
        ruhe.shutdownNow()
    }

    companion object {
        /** Ablageschlüssel: Der Mensch will das Sprachmodell auf diesem PC. */
        const val AN = "desktop/sprachmodell-an"

        /** So viel bleibt nach dem Laden mindestens frei. */
        const val PLATZ_RESERVE = 200L * 1024 * 1024

        /**
         * Beendet whisper-Prozesse aus genau diesem [engine], deren Rohrpost nicht mehr lebt (nach einem harten Ende
         * bleibt der Kindprozess sonst liegen und belegt Speicher).
         */
        fun waisenBeenden(engine: Path) {
            try {
                ProcessHandle.allProcesses()
                    .filter { p -> p.info().command().map { it.equals(engine.toString(), ignoreCase = true) }.orElse(false) }
                    .filter { p -> p.parent().map { !it.isAlive }.orElse(true) }
                    .forEach { it.destroyForcibly() }
            } catch (_: Exception) {
                // Dann bleibt er eben, die Abschrift startet ihren eigenen.
            }
        }
    }
}
