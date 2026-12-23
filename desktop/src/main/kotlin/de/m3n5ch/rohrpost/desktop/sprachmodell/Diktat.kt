package de.m3n5ch.rohrpost.desktop.sprachmodell

import de.m3n5ch.rohrpost.desktop.sprache.Aufnahme
import de.m3n5ch.rohrpost.desktop.sprache.Ton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Was das Diktat gerade tut. */
internal sealed interface Diktatstand {
    data object Ruhe : Diktatstand
    data class Hoert(val pegel: Float = 0f, val ms: Long = 0) : Diktatstand
    data object Schreibt : Diktatstand
}

/**
 * Diktieren am PC: aufnehmen, bei [fertig] mit dem lokalen Modell in Text wandeln, den Text über [ergebnis] abgeben.
 * Gesendet wird hier nie etwas. Der Ton liegt nur im Arbeitsspeicher ([Aufnahme]) und wird danach überschrieben.
 * [zustellen] führt den letzten Schritt im Faden der Oberfläche aus: Ein verworfenes Diktat schreibt nichts mehr.
 */
internal class Diktat(
    private val dienst: Sprachdienst,
    private val ergebnis: (String) -> Unit,
    private val log: (String, Any?) -> Unit = { _, _ -> },
    private val zustellen: (() -> Unit) -> Unit = { it() },
    private val aufnehmen: (pegel: (Float, Long) -> Unit, voll: () -> Unit, aufgegeben: () -> Unit) -> Aufnahme =
        { p, v, a -> Aufnahme(p, v, a, log) },
) {
    private val zustand = MutableStateFlow<Diktatstand>(Diktatstand.Ruhe)
    val stand: StateFlow<Diktatstand> = zustand
    private val satz = MutableStateFlow("")

    /** Ein kurzer Satz für den Menschen, wenn es nicht ging. Leer, wenn alles gut ist. */
    val hinweis: StateFlow<String> = satz

    /** Ein Diktat vom Beginn bis zum Text. Nur das aktuelle ([lauf]) darf noch etwas ändern. */
    private class Lauf {
        lateinit var aufnahme: Aufnahme
    }

    private var lauf: Lauf? = null

    @Synchronized
    fun beginnen() {
        if (lauf != null) return
        val l = Lauf()
        satz.value = ""
        zustand.value = Diktatstand.Hoert()
        l.aufnahme = aufnehmen(
            { p, ms -> hoert(l, p, ms) },
            { fertig(l) },
            { ende(l, if (l.aufnahme.grund == Aufnahme.Grund.KEIN_MIKROFON) KEIN_MIKROFON else "Das Mikrofon ist ausgefallen. Bitte noch einmal diktieren.") },
        )
        lauf = l
        l.aufnahme.starten()
        dienst.vorwaermen()
    }

    @Synchronized
    private fun hoert(l: Lauf, pegel: Float, ms: Long) {
        if (lauf === l && zustand.value is Diktatstand.Hoert) zustand.value = Diktatstand.Hoert(pegel, ms)
    }

    /** „Fertig“: hört auf zuzuhören und schreibt auf. */
    fun fertig() {
        synchronized(this) { lauf }?.let { fertig(it) }
    }

    @Synchronized
    private fun fertig(l: Lauf) {
        if (lauf !== l || zustand.value !is Diktatstand.Hoert) return
        zustand.value = Diktatstand.Schreibt
        // Eigener Faden: [Aufnahme.beenden] wartet auf den Aufnahmefaden, aus dem dieser Ruf selbst kommen kann (volle Länge).
        Thread({ aufschreiben(l) }, "Diktat").apply { isDaemon = true }.start()
    }

    private fun aufschreiben(l: Lauf) {
        try {
            val e = l.aufnahme.beenden() ?: return ende(
                l,
                when (l.aufnahme.grund) {
                    Aufnahme.Grund.KEIN_MIKROFON -> KEIN_MIKROFON
                    Aufnahme.Grund.ZU_KURZ -> "Das war zu kurz. Bitte noch einmal diktieren."
                    else -> GING_NICHT
                },
            )
            val ton = try {
                Ton.aus(e.datei)
            } finally {
                e.datei.fill(0)
            }
            val text = try {
                dienst.abschreiben(ton, eilig = true) { aktuell(l) }
            } finally {
                ton.vergessen()
            }
            log(if (text == null) "DIKTAT_GESCHEITERT" else "DIKTAT_FERTIG", null)
            ende(l, if (text == null) GING_NICHT else if (text.isEmpty()) "Ich habe nichts gehört. Bitte noch einmal diktieren." else "", text.orEmpty())
        } catch (e: Exception) {
            log("DIKTAT_FEHLER", e.javaClass.simpleName)
            ende(l, GING_NICHT)
        }
    }

    @Synchronized
    private fun aktuell(l: Lauf) = lauf === l

    private fun ende(l: Lauf, hinweis: String, text: String = "") = zustellen {
        val gilt = synchronized(this) {
            if (lauf !== l) false else {
                lauf = null
                zustand.value = Diktatstand.Ruhe
                satz.value = hinweis
                true
            }
        }
        if (gilt && text.isNotEmpty()) ergebnis(text)
    }

    /** Hört auf und vergisst alles, auch einen Text, der noch unterwegs ist. */
    @Synchronized
    fun verwerfen() {
        val l = lauf
        lauf = null
        zustand.value = Diktatstand.Ruhe
        satz.value = ""
        l?.aufnahme?.verwerfen()
    }

    private companion object {
        const val KEIN_MIKROFON = "Kein Mikrofon gefunden. Bitte eins anschließen."
        const val GING_NICHT = "Das Diktieren hat gerade nicht geklappt. Bitte noch einmal versuchen."
    }
}
