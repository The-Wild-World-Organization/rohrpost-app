package de.m3n5ch.rohrpost.kern

/**
 * Wo ein Gerät seinen Zustand hält: Identität, Prekeys, Sitzungen, Vertrauen, Verlauf. Schlüssel sind kurze
 * Texte, Werte Bytefolgen. Die App legt das verschlüsselt mit dem Android-Keystore ab (AGENTS.md, Regel 5),
 * der Kern verschlüsselt hier nicht noch einmal.
 *
 * Atomar (seit M5): [uebernehmen] schreibt und löscht alles auf einmal oder gar nichts. Der Kern sammelt jeden
 * Schritt erst in einem [Vorgang] und übernimmt ihn am Ende. So gibt es nach einem Absturz nie eine
 * weitergedrehte Ratsche ohne die Nachricht, die sie entschlüsselt hat.
 */
interface Ablage {
    fun lesen(schluessel: String): ByteArray?

    /** Alle Schlüssel, die mit [praefix] beginnen, sortiert. */
    fun schluessel(praefix: String): List<String>

    /** Schreibt alle Werte (`null` löscht) auf einmal. Erst wenn das zurückkehrt, gilt etwas davon. */
    fun uebernehmen(aenderungen: Map<String, ByteArray?>)

    fun schreiben(schluessel: String, wert: ByteArray) = uebernehmen(mapOf(schluessel to wert))

    fun loeschen(schluessel: String) = uebernehmen(mapOf(schluessel to null))
}

/** [Ablage] nur im Arbeitsspeicher, für Tests und für Abläufe, die nichts behalten sollen. */
class SpeicherAblage : Ablage {
    private val werte = HashMap<String, ByteArray>()

    @Synchronized override fun lesen(schluessel: String): ByteArray? = werte[schluessel]?.copyOf()

    @Synchronized override fun schluessel(praefix: String): List<String> =
        werte.keys.filter { it.startsWith(praefix) }.sorted()

    @Synchronized override fun uebernehmen(aenderungen: Map<String, ByteArray?>) {
        for ((schluessel, wert) in aenderungen) {
            if (wert == null) werte.remove(schluessel) else werte[schluessel] = wert.copyOf()
        }
    }

    override fun toString(): String = "SpeicherAblage"
}

/**
 * Ein Schritt über einer [Ablage]: Liest durch die eigenen Änderungen hindurch und schreibt erst mit [fertig]
 * alles auf einmal in die Ablage darunter. Wird [fertig] nicht aufgerufen (etwa nach einem Fehler), bleibt
 * die Ablage unverändert.
 */
internal class Vorgang(private val basis: Ablage) : Ablage {
    private val aenderungen = LinkedHashMap<String, ByteArray?>()

    override fun lesen(schluessel: String): ByteArray? =
        if (aenderungen.containsKey(schluessel)) aenderungen[schluessel]?.copyOf() else basis.lesen(schluessel)

    override fun schluessel(praefix: String): List<String> {
        val alle = basis.schluessel(praefix).toMutableSet()
        for ((schluessel, wert) in aenderungen) {
            if (!schluessel.startsWith(praefix)) continue
            if (wert == null) alle.remove(schluessel) else alle.add(schluessel)
        }
        return alle.sorted()
    }

    override fun uebernehmen(aenderungen: Map<String, ByteArray?>) {
        for ((schluessel, wert) in aenderungen) this.aenderungen[schluessel] = wert?.copyOf()
    }

    val leer: Boolean get() = aenderungen.isEmpty()

    fun fertig() {
        if (aenderungen.isNotEmpty()) basis.uebernehmen(aenderungen)
        aenderungen.clear()
    }

    override fun toString(): String = "Vorgang"
}
