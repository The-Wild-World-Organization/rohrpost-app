package de.m3n5ch.rohrpost.anruf

import de.m3n5ch.rohrpost.kern.Anrufausgang
import de.m3n5ch.rohrpost.kern.Iceserver
import org.signal.ringrtc.CallManager.CallEndReason

/**
 * Wo ein Anruf steht (seit M9b), in den Worten, die der Anrufbildschirm zeigt. Die Reihenfolge ist die eines
 * Anrufs: Ein ausgehender beginnt bei [WAEHLT] (verbindet zum anderen) und geht über [KLINGELT_DORT] zu [LAEUFT], ein
 * eingehender beginnt bei [KLINGELT_HIER] und geht über [NIMMT_AN] zu [LAEUFT]. [SUCHT] heißt: Die Verbindung ist
 * kurz weg, RingRTC sucht einen neuen Weg. Am Ende steht [VORBEI], bis der Bildschirm sich schließt.
 */
enum class Anrufphase { WAEHLT, KLINGELT_DORT, KLINGELT_HIER, NIMMT_AN, LAEUFT, SUCHT, VORBEI }

/** Wohin der Ton geht. [OHR]: Hörmuschel, wie beim Telefonieren üblich. */
enum class Tonweg { OHR, LAUTSPRECHER, BLUETOOTH, KABEL }

/**
 * Der Anruf, so wie die Oberfläche ihn braucht. `toString()` zeigt keinen Namen (AGENTS.md, Regel 4).
 * [seit]: Uhrzeit (ms seit Gerätestart), ab der verbunden ist, für die Dauer. [ende]: wie er ausging, nur bei [Anrufphase.VORBEI].
 */
data class Anrufstand(
    val konto: String,
    val name: String,
    val eingehend: Boolean,
    val phase: Anrufphase,
    val seit: Long? = null,
    val stumm: Boolean = false,
    val tonweg: Tonweg = Tonweg.OHR,
    val tonwege: Set<Tonweg> = setOf(Tonweg.OHR, Tonweg.LAUTSPRECHER),
    val ende: Anrufausgang? = null,
    /** Seit M9c: als Videoanruf begonnen (beim Klingeln „Videoanruf“). */
    val video: Boolean = false,
    /** Seit M9c: die eigene Kamera ist eingeschaltet (der Mensch hat es so gewählt). */
    val kamera: Boolean = false,
    /** Seit M9c: die Kamera vorn nimmt auf (eigenes Bild spiegelverkehrt). */
    val vorn: Boolean = true,
    /** Seit M9c: wie viele Kameras das Handy hat, 0 heißt: nur Ton. Ab zwei gibt es „Umdrehen“. */
    val kameras: Int = 0,
    /** Seit M9c: der andere schickt gerade ein Bild. */
    val fremdesBild: Boolean = false,
) {
    /** Klingelt hier und wartet auf „Annehmen“ oder „Ablehnen“. */
    val klingelt: Boolean get() = phase == Anrufphase.KLINGELT_HIER

    /** Seit M9c: Bild im Gespräch, eigenes oder fremdes. Dann zeigt der Anrufbildschirm Video statt Bildchen. */
    val mitBild: Boolean get() = (kamera || fremdesBild) && phase != Anrufphase.KLINGELT_HIER && phase != Anrufphase.VORBEI

    override fun toString(): String = "Anrufstand($phase, eingehend=$eingehend, video=$video)"
}

/** Reine Regeln ohne Android und ohne RingRTC, damit sie sich testen lassen. */
object Anrufregeln {
    /** Das eine Datenstück eines Angebots oder einer Antwort, `null` bei jeder anderen Anzahl (statt `single()`). */
    fun einziges(daten: List<ByteArray>): ByteArray? = daten.singleOrNull()

    /**
     * Wie ein Anruf ausging, für den Vermerk im Verlauf. [verbunden]: Es kam eine Verbindung zustande (dann zählt nur
     * die Dauer). [angenommen]: Hier wurde angenommen, die Verbindung kam aber nicht zustande. `null` heißt: kein
     * Vermerk, weil ein anderes eigenes Gerät angenommen hat.
     */
    fun ausgang(eingehend: Boolean, verbunden: Boolean, angenommen: Boolean, grund: CallEndReason): Anrufausgang? = when {
        verbunden -> Anrufausgang.GESPROCHEN
        eingehend -> when (grund) {
            CallEndReason.REMOTE_HANGUP_ACCEPTED -> null
            CallEndReason.LOCAL_HANGUP, CallEndReason.REMOTE_HANGUP_DECLINED -> if (angenommen) Anrufausgang.GESCHEITERT else Anrufausgang.ABGELEHNT
            else -> if (angenommen) Anrufausgang.GESCHEITERT else Anrufausgang.VERPASST
        }
        else -> when (grund) {
            CallEndReason.REMOTE_BUSY, CallEndReason.REMOTE_HANGUP_BUSY -> Anrufausgang.BESETZT
            CallEndReason.LOCAL_HANGUP, CallEndReason.REMOTE_HANGUP, CallEndReason.REMOTE_HANGUP_DECLINED,
            CallEndReason.REMOTE_HANGUP_ACCEPTED, CallEndReason.REMOTE_HANGUP_NEED_PERMISSION, CallEndReason.TIMEOUT,
            -> Anrufausgang.NICHT_ANGENOMMEN
            else -> Anrufausgang.GESCHEITERT
        }
    }

    /**
     * RingRTC will die Identitätsschlüssel ohne das Typbyte `0x05` vorn, wie Signal sie übergibt
     * (`WebRtcUtil.getPublicKeyBytes`). Beide Seiten müssen es gleich halten, sonst passen die Schlüssel nicht.
     */
    fun ohneTyp(schluessel: ByteArray): ByteArray =
        if (schluessel.size == 33 && schluessel[0] == 0x05.toByte()) schluessel.copyOfRange(1, 33) else schluessel.copyOf()

    /**
     * Seit M10c laufen Anrufe nur über den Vermittlungsknoten (`hideIp`, Befund 6 aus M10b). RingRTC nimmt dann nur
     * Wege über TURN, deshalb zählen nur `turn:`- und `turns:`-Adressen mit Benutzer und Kennwort. Leer heißt: Ein
     * Anruf käme nicht zustande, er beginnt gar nicht erst.
     */
    fun vermittlung(server: List<Iceserver>): List<Iceserver> = server.mapNotNull { s ->
        if (s.benutzer.isNullOrEmpty() || s.kennwort.isNullOrEmpty()) return@mapNotNull null
        val adressen = s.adressen.filter { it.startsWith("turn:") || it.startsWith("turns:") }
        if (adressen.isEmpty()) null else Iceserver(adressen, s.benutzer, s.kennwort)
    }

    /** Dauer als „3:07“ oder „1:02:03“. */
    fun dauer(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(0)
        val h = s / 3600
        val m = (s % 3600) / 60
        val r = s % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, r) else "%d:%02d".format(m, r)
    }
}
