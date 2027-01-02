package de.m3n5ch.rohrpost.desktop.helfer

import de.m3n5ch.rohrpost.desktop.logbuch
import de.m3n5ch.rohrpost.desktop.sprache.Aufnahme
import de.m3n5ch.rohrpost.desktop.sprache.Opus
import de.m3n5ch.rohrpost.kern.Briefdienst
import de.m3n5ch.rohrpost.kern.Nachrichtenkennung
import java.util.concurrent.Executor
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Wie eine [Aufnahme] entsteht. Tests geben hier ein erfundenes Mikrofon hinein. */
internal typealias Aufnahmebau = (pegel: (Float, Long) -> Unit, voll: () -> Unit, aufgegeben: () -> Unit) -> Aufnahme

internal val standardmikrofon: Aufnahmebau = { pegel, voll, aufgegeben ->
    Aufnahme(pegel, voll, aufgegeben, log = { name, wert -> logbuch.schreiben(name, wert) })
}

/**
 * Die eine laufende Sprachnachricht. Aufgenommen wird hier im Kern, nicht im Fenster: Die Seite braucht kein
 * Recht am Mikrofon, und das Format ist dasselbe wie bisher (Opus in Ogg). [melden] schickt `aufnahme`-Ereignisse.
 */
internal class Sprechen(
    private val bauen: Aufnahmebau,
    private val melden: (JsonObjectBuilder.() -> Unit) -> Unit,
) {
    private class Lauf(val konto: String) {
        lateinit var aufnahme: Aufnahme
    }

    private var lauf: Lauf? = null

    @Synchronized fun starten(konto: String): Boolean {
        if (lauf != null) return false
        val neu = Lauf(konto)
        neu.aufnahme = bauen(
            { pegel, ms ->
                melden {
                    put("zustand", "laeuft")
                    put("pegel", pegel)
                    put("ms", ms)
                }
            },
            { melden { put("zustand", "voll") } },
            { aufgeben(neu) },
        )
        lauf = neu
        neu.aufnahme.starten()
        return true
    }

    @Synchronized private fun aufgeben(l: Lauf) {
        if (lauf !== l) return
        lauf = null
        melden {
            put("zustand", "fehler")
            put("grund", l.aufnahme.grund?.name)
        }
    }

    /** Beendet die Aufnahme und verschickt sie auf [sender]. [fertig] bekommt `{}` oder den Grund, warum nichts ging. */
    fun senden(d: Briefdienst, antwortAuf: Nachrichtenkennung?, sender: Executor, fertig: (JsonElement?) -> Unit) {
        val l = synchronized(this) { lauf.also { lauf = null } } ?: return fertig(null)
        // Sofort, nicht erst wenn [sender] frei ist: Sonst liefe das Mikrofon hinter einem großen Anhang weiter.
        l.aufnahme.stoppen()
        sender.execute {
            val e = l.aufnahme.beenden()
            if (e == null) return@execute fertig(buildJsonObject { put("grund", l.aufnahme.grund?.name) })
            val gesendet = try {
                d.anhangSenden(l.konto, e.datei.inputStream(), e.datei.size.toLong(), Opus.ART, null, e.dauerMs, antwortAuf = antwortAuf)
                true
            } catch (_: Exception) {
                false
            } finally {
                e.datei.fill(0)
            }
            fertig(if (gesendet) buildJsonObject {} else null)
        }
    }

    @Synchronized fun verwerfen() {
        lauf?.aufnahme?.verwerfen()
        lauf = null
    }
}
