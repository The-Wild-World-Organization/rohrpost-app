package de.m3n5ch.rohrpost.desktop.sprachmodell

import de.m3n5ch.rohrpost.desktop.sprache.Ton
import de.m3n5ch.rohrpost.kern.Ablage
import de.m3n5ch.rohrpost.kern.Anhangsstand
import de.m3n5ch.rohrpost.kern.Brieftraeger
import de.m3n5ch.rohrpost.kern.Nachricht
import de.m3n5ch.rohrpost.kern.Nachrichtenkennung
import de.m3n5ch.rohrpost.kern.Richtung
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Eine Sprachnachricht, die sich abschreiben lässt. */
internal class Sprachposten(val konto: String, val kennung: Nachrichtenkennung, val eingang: Long) {
    val schluessel: String get() = "$konto/$kennung"
    override fun toString(): String = "Sprachposten"
}

/** Woher die Sprachnachrichten kommen: der Kern ([Kernquelle]), im Test ein Nachbau. */
internal interface Sprachquelle {
    /** Eingehende Sprachnachrichten, die seit [ab] kamen und auf dem PC liegen. */
    fun neueste(ab: Long): List<Sprachposten>

    /** Ob es die Nachricht noch gibt (nicht gelöscht). */
    fun gibtEs(konto: String, kennung: Nachrichtenkennung): Boolean

    /** Entschlüsselter Inhalt, der Aufrufer überschreibt ihn. */
    fun bytes(konto: String, kennung: Nachrichtenkennung): ByteArray
}

internal class Kernquelle(private val b: Brieftraeger) : Sprachquelle {
    override fun neueste(ab: Long): List<Sprachposten> =
        // Gespräche, in denen seither nichts ankam, muss niemand entschlüsseln.
        b.verlauf.gespraeche().filter { (it.letzte?.eingang ?: 0) >= ab }.flatMap { g ->
            b.verlauf.nachrichten(g.konto, ZULETZT)
                .filter { Abschriften.abschreibbar(it) && it.eingang >= ab && it.anhang?.stand == Anhangsstand.DA }
                .map { Sprachposten(it.gespraech, it.kennung, it.eingang) }
        }

    override fun gibtEs(konto: String, kennung: Nachrichtenkennung) = b.verlauf.nachricht(konto, kennung)?.let { it.geloescht == null } ?: false

    override fun bytes(konto: String, kennung: Nachrichtenkennung): ByteArray = b.anhangBytes(konto, kennung)

    private companion object {
        /** So viele Nachrichten je Gespräch sieht die Suche an, wie am Handy. */
        const val ZULETZT = 50
    }
}

/** Abschriften für die Oberfläche. Schlüssel wie [Abschriften.schluessel]. `toString()` zeigt nie Text (Regel 4). */
internal class Abschriftenstand(
    /** Fertige Texte, leer heißt „nichts zu verstehen“. */
    val texte: Map<String, String> = emptyMap(),
    /** Wird gerade abgeschrieben oder wartet darauf, weil jemand „Abschreiben“ gewählt hat. */
    val offen: Set<String> = emptySet(),
    val gescheitert: Set<String> = emptySet(),
) {
    override fun toString(): String = "Abschriftenstand(${texte.size}, ${offen.size}, ${gescheitert.size})"
}

/**
 * Schreibt eingehende Sprachnachrichten mit dem lokalen Modell ab, wie am Handy: neue (höchstens [ALTER_MS] alt) von
 * selbst, ältere auf „Abschreiben“. Die Texte liegen nur in der verschlüsselten Ablage dieses PCs und werden nie
 * gesendet. Verschwindet eine Nachricht, verschwindet ihr Text beim nächsten Durchgang mit.
 *
 * Was scheitert, versucht dieser Lauf nicht von selbst noch einmal (der [Sprachdienst] hat es dann schon mehrfach
 * versucht), nach dem nächsten Start oder auf „Abschreiben“ schon.
 */
internal class Abschriften(
    private val quelle: Sprachquelle,
    private val ablage: Ablage,
    private val dienst: Sprachdienst,
    private val log: (String, Any?) -> Unit = { _, _ -> },
    private val uhr: () -> Long = System::currentTimeMillis,
    private val sammelnMs: Long = 300,
) : AutoCloseable {
    private val zustand = MutableStateFlow(Abschriftenstand())
    val stand: StateFlow<Abschriftenstand> = zustand
    private val faden = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "Abschrift").apply { isDaemon = true } }
    private val vorgemerkt = AtomicBoolean()

    /** Auf Wunsch abzuschreiben, in der Reihenfolge des Klickens. */
    private val wunsch = LinkedHashMap<String, Sprachposten>()

    @Volatile
    private var geschlossen = false

    init {
        faden.execute { sicher { texteLesen() } }
        anstossen()
    }

    private fun texteLesen() {
        val texte = ablage.schluessel(PRAEFIX).mapNotNull { k -> ablage.lesen(k)?.let { k.removePrefix(PRAEFIX) to it.decodeToString() } }.toMap()
        aendern { Abschriftenstand(texte, it.offen, it.gescheitert) }
    }

    /** Etwas hat sich geändert (neue Nachricht, Modell bereit): bald nachsehen. Mehrere Rufe kurz hintereinander zählen einmal. */
    fun anstossen() {
        if (geschlossen || !vorgemerkt.compareAndSet(false, true)) return
        try {
            faden.schedule({
                vorgemerkt.set(false)
                sicher { durchgang() }
            }, sammelnMs, TimeUnit.MILLISECONDS)
        } catch (_: RejectedExecutionException) {
            // schon zu
        }
    }

    /** „Abschreiben“ unter einer Sprachnachricht. */
    fun abschreiben(n: Sprachposten) {
        val s = n.schluessel
        synchronized(wunsch) { wunsch[s] = n }
        aendern { Abschriftenstand(it.texte, it.offen + s, it.gescheitert - s) }
        anstossen()
    }

    private fun durchgang() {
        aufraeumen()
        // Nach jeder Abschrift neu nachsehen: Was inzwischen kam, angeklickt oder gelöscht wurde, ist gleich dabei.
        while (!geschlossen && dienst.stand.value == Modellstand.Bereit) {
            val n = naechste() ?: break
            eine(n)
            aufraeumen()
        }
        // Ohne Modell (gerade entfernt) wartet niemand auf Text.
        if (dienst.stand.value != Modellstand.Bereit) {
            synchronized(wunsch) { wunsch.clear() }
            aendern { Abschriftenstand(it.texte, emptySet(), it.gescheitert) }
        }
    }

    /** Texte zu Nachrichten, die es nicht mehr gibt oder die gelöscht wurden, fallen weg. */
    private fun aufraeumen() {
        val weg = zustand.value.texte.keys.filter { s ->
            val i = s.lastIndexOf('/')
            val kennung = if (i > 0) kennung(s.substring(i + 1)) else null
            kennung == null || !quelle.gibtEs(s.substring(0, i), kennung)
        }
        if (weg.isEmpty()) return
        ablage.uebernehmen(weg.associate { PRAEFIX + it to null })
        aendern { Abschriftenstand(it.texte - weg.toSet(), it.offen, it.gescheitert) }
    }

    private fun naechste(): Sprachposten? {
        synchronized(wunsch) { wunsch.values.firstOrNull() }?.let { return it }
        val st = zustand.value
        // Die neueste zuerst.
        return quelle.neueste(uhr() - ALTER_MS).filter { it.schluessel !in st.texte && it.schluessel !in st.gescheitert }.maxByOrNull { it.eingang }
    }

    private fun eine(n: Sprachposten) {
        val s = n.schluessel
        aendern { Abschriftenstand(it.texte, it.offen + s, it.gescheitert) }
        val fertig = try {
            val bytes = quelle.bytes(n.konto, n.kennung)
            val ton = try {
                Ton.aus(bytes)
            } finally {
                bytes.fill(0)
            }
            val text = try {
                dienst.abschreiben(ton) { !geschlossen && quelle.gibtEs(n.konto, n.kennung) }
            } finally {
                ton.vergessen()
            }
            // Inzwischen gelöscht: Dann bleibt auch kein Text. Lässt er sich nicht speichern, gilt er als gescheitert.
            text?.takeIf { quelle.gibtEs(n.konto, n.kennung) }?.also { ablage.schreiben(PRAEFIX + s, it.encodeToByteArray()) }
        } catch (e: Exception) {
            log("ABSCHRIFT_FEHLER", e.javaClass.simpleName)
            null
        }
        // Wurde das Modell mittendrin entfernt, liegt es nicht an der Nachricht: Sie kommt dran, wenn es wieder da ist.
        val gescheitert = fertig == null && dienst.stand.value == Modellstand.Bereit
        synchronized(wunsch) { wunsch.remove(s) }
        aendern { Abschriftenstand(if (fertig != null) it.texte + (s to fertig) else it.texte, it.offen - s, if (gescheitert) it.gescheitert + s else it.gescheitert) }
        log(if (fertig != null) "ABSCHRIFT_FERTIG" else "ABSCHRIFT_GESCHEITERT", null)
    }

    private inline fun aendern(neu: (Abschriftenstand) -> Abschriftenstand) = zustand.update(neu)

    /** Ein Fehler hält die Abschrift nicht für immer an: Der nächste Anstoß versucht es wieder. */
    private fun sicher(block: () -> Unit) {
        try {
            block()
        } catch (e: Exception) {
            log("ABSCHRIFT_DURCHGANG_FEHLER", e.javaClass.simpleName)
            // Der Wunsch, an dem es hing, blockiert die anderen nicht.
            val s = synchronized(wunsch) { wunsch.keys.firstOrNull()?.also { wunsch.remove(it) } }
            aendern { Abschriftenstand(it.texte, synchronized(wunsch) { wunsch.keys.toSet() }, if (s != null) it.gescheitert + s else it.gescheitert) }
        }
    }

    override fun close() {
        geschlossen = true
        faden.shutdown()
    }

    companion object {
        const val PRAEFIX = "desktop/abschrift/"

        /** Wie am Handy: Ältere Sprachnachrichten nur auf „Abschreiben“. */
        const val ALTER_MS = 24 * 60 * 60_000L

        fun schluessel(n: Nachricht) = "${n.gespraech}/${n.kennung}"

        /** Nur, was von anderen kommt (wie am Handy) und noch da ist. */
        fun abschreibbar(n: Nachricht) = n.sprache && n.richtung == Richtung.EIN && n.geloescht == null

        private fun kennung(hex: String): Nachrichtenkennung? =
            if (Regex("[0-9a-f]{32}").matches(hex)) Nachrichtenkennung(ByteArray(16) { hex.substring(2 * it, 2 * it + 2).toInt(16).toByte() }) else null
    }
}
