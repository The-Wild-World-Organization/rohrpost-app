package de.m3n5ch.rohrpost.desktop.sprache

import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.TargetDataLine
import kotlin.math.sqrt

/**
 * Eine Sprachnachricht vom Standard-Mikrofon des PCs (javax.sound), gleich als Opus ([Opus.Schreiber]). Alles bleibt
 * im Arbeitsspeicher (AGENTS.md, Regel 5), Rohdaten werden nach Gebrauch überschrieben. Grenzen wie am Handy:
 * kürzer als [MIN_MS] gilt als Versehen, nach [MAX_MS] ist von selbst Schluss ([voll]).
 *
 * Selbstheilend: Liefert das Mikrofon [STEHT_MS] lang nichts (abgezogen, von Windows gewechselt) oder wirft es,
 * öffnet der Faden das Standardmikrofon neu und nimmt weiter auf, die Lücke wird Stille, damit die Länge stimmt.
 * Erst nach [NEUVERSUCHE] gescheiterten Versuchen in Folge gibt er auf. [pegel] meldet etwa zehnmal je Sekunde
 * Lautstärke (0 bis 1) und Länge. [log] bekommt feste Namen und höchstens eine Zahl (Regel 4).
 */
internal class Aufnahme(
    private val pegel: (Float, Long) -> Unit,
    private val voll: () -> Unit,
    /** Kein Mikrofon da, oder der Faden hat nach [NEUVERSUCHE] aufgegeben ([grund]): Die Oberfläche beendet die Aufnahme und sagt es, es wird nichts gesendet. */
    private val aufgegeben: () -> Unit = {},
    private val log: (String, Any?) -> Unit = { _, _ -> },
    private val mikrofon: (AudioFormat) -> TargetDataLine = { AudioSystem.getTargetDataLine(it) },
) {
    /** Ergebnis: die fertige Datei ([Opus.ART]) und ihre Länge. */
    class Ergebnis(val datei: ByteArray, val dauerMs: Long) {
        override fun toString(): String = "Ergebnis(${datei.size} Bytes, $dauerMs ms)"
    }

    /** Warum eine Aufnahme nichts liefert. */
    enum class Grund { KEIN_MIKROFON, ZU_KURZ, FEHLER }

    @Volatile private var weiter = true
    @Volatile private var verworfen = false
    @Volatile private var aufgegebenFlag = false
    private var ergebnis: Ergebnis? = null
    var grund: Grund? = null
        private set
    private val faden = Thread(::laufen, "Sprachaufnahme").apply { isDaemon = true }

    fun starten() = faden.start()

    /** Schließt das Mikrofon, ohne zu warten. Das Ergebnis holt [beenden]. */
    fun stoppen() {
        weiter = false
    }

    /** Hört auf und gibt die Aufnahme zurück, `null` mit [grund], wenn es keine gibt. Wartet auf den Faden. */
    fun beenden(): Ergebnis? {
        weiter = false
        faden.join()
        return ergebnis
    }

    /** Hört auf und vergisst alles. Wartet nicht. */
    fun verwerfen() {
        verworfen = true
        weiter = false
    }

    /** Öffnet das Standardmikrofon in der ersten Rate aus [Opus.RATEN], die es kann (Windows rechnet sonst um). */
    private fun oeffnen(): Pair<TargetDataLine, Int> {
        var letzter: Exception? = null
        for (rate in intArrayOf(48_000, 16_000)) {
            val f = AudioFormat(rate.toFloat(), 16, 1, true, false)
            try {
                val l = mikrofon(f)
                l.open(f, f.frameSize * rate / 5)
                l.start()
                return l to rate
            } catch (e: Exception) {
                letzter = e
            }
        }
        throw letzter ?: IllegalStateException("kein Mikrofon")
    }

    private fun laufen() {
        var leitung: TargetDataLine? = null
        var schreiber: Opus.Schreiber? = null
        val roh = ByteArray(4096)
        val proben = ShortArray(roh.size / 2)
        try {
            val (l0, rate) = try {
                oeffnen()
            } catch (e: Exception) {
                log("SPRACHE_KEIN_MIKROFON", e.javaClass.simpleName)
                grund = Grund.KEIN_MIKROFON
                return
            }
            leitung = l0
            log("SPRACHE_AUFNAHME_START", rate)
            val s = Opus.Schreiber(rate)
            schreiber = s
            val maxProben = MAX_MS * rate / 1000
            var gemeldet = 0L
            var summe = 0.0
            var gezaehlt = 0
            var stillSeit = System.currentTimeMillis()
            var versuche = 0
            while (weiter && s.proben < maxProben) {
                try {
                    val l = leitung ?: oeffnen().let { (neu, r) ->
                        // Neu geöffnet: nur weiter, wenn die Rate passt, sonst stimmte die Länge nicht.
                        if (r != rate) {
                            neu.close()
                            throw IllegalStateException("Rate gewechselt")
                        }
                        neu
                    }.also { leitung = it }
                    val frei = minOf(l.available() / 2 * 2, roh.size)
                    if (frei == 0) {
                        if (System.currentTimeMillis() - stillSeit > STEHT_MS) throw IllegalStateException("Mikrofon steht")
                        Thread.sleep(10)
                        continue
                    }
                    val n = l.read(roh, 0, frei) / 2
                    if (n <= 0) continue
                    // Eine Lücke (Mikrofon neu geöffnet) wird Stille, damit Länge und Zeit stimmen.
                    val luecke = System.currentTimeMillis() - stillSeit
                    if (versuche > 0 && luecke > 100) {
                        val stille = minOf(luecke * rate / 1000, maxProben - s.proben).toInt()
                        s.schreiben(ShortArray(stille.coerceAtLeast(0)))
                    }
                    versuche = 0
                    stillSeit = System.currentTimeMillis()
                    for (i in 0 until n) {
                        val p = ((roh[2 * i + 1].toInt() shl 8) or (roh[2 * i].toInt() and 0xFF)).toShort()
                        proben[i] = p
                        summe += p.toDouble() * p
                    }
                    gezaehlt += n
                    s.schreiben(proben, minOf(n.toLong(), maxProben - s.proben).toInt())
                    if (s.proben - gemeldet >= rate / 10) {
                        gemeldet = s.proben
                        val rms = if (gezaehlt == 0) 0.0 else sqrt(summe / gezaehlt) / Short.MAX_VALUE
                        pegel((rms * 4).toFloat().coerceIn(0f, 1f), s.proben * 1000 / rate)
                        summe = 0.0
                        gezaehlt = 0
                    }
                } catch (e: InterruptedException) {
                    throw e
                } catch (fehler: Exception) {
                    leitung?.let { still { it.close() } }
                    leitung = null
                    versuche++
                    log("SPRACHE_MIKROFON_NEU", versuche)
                    if (versuche > NEUVERSUCHE) {
                        log("SPRACHE_AUFNAHME_FEHLER", fehler.javaClass.simpleName)
                        aufgegebenFlag = true
                        break
                    }
                    Thread.sleep(300L * versuche)
                }
            }
            if (weiter && s.proben >= maxProben) voll()
            val dauer = s.proben * 1000 / rate
            log("SPRACHE_AUFNAHME_ENDE", dauer / 1000)
            when {
                verworfen -> s.fertig().fill(0)
                // Ein abgebrochenes Stück geht nie still als vollständige Nachricht hinaus.
                aufgegebenFlag -> {
                    s.fertig().fill(0)
                    grund = Grund.FEHLER
                }
                dauer < MIN_MS -> {
                    s.fertig().fill(0)
                    grund = if (versuche > NEUVERSUCHE) Grund.FEHLER else Grund.ZU_KURZ
                }
                else -> ergebnis = Ergebnis(s.fertig(), dauer)
            }
        } catch (_: InterruptedException) {
            grund = Grund.FEHLER
        } catch (fehler: Exception) {
            log("SPRACHE_AUFNAHME_FEHLER", fehler.javaClass.simpleName)
            grund = Grund.FEHLER
        } finally {
            roh.fill(0)
            proben.fill(0)
            leitung?.let { still { it.close() } }
            if (ergebnis == null) still { schreiber?.fertig()?.fill(0) }
            if (!verworfen && (grund == Grund.KEIN_MIKROFON || grund == Grund.FEHLER)) still { aufgegeben() }
        }
    }

    companion object {
        const val MIN_MS = 1_000L
        const val MAX_MS = 15 * 60_000L
        const val STEHT_MS = 2_000L
        const val NEUVERSUCHE = 5
    }
}
