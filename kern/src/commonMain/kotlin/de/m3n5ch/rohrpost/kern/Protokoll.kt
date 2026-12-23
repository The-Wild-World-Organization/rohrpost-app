package de.m3n5ch.rohrpost.kern

/**
 * Was der Kern beim Koppeln und bei der Übergabe des Verlaufs an den PC tut (seit dem Paket „Logging“), damit sich
 * Fehler dort nachlesen statt erraten lassen. Jedes Ereignis trägt höchstens eine Zahl: eine Anzahl, eine Größe in
 * Bytes, eine Gerätenummer oder einen [Fehlercode]. Nie Inhalt, Namen, Kontokennungen oder Schlüssel (AGENTS.md,
 * Regel 4). Die App hält die Ereignisse fest (Android im Zustellprotokoll, der PC in seiner Logdatei).
 *
 * Die Namen sind fest: Android ordnet sie seinen Zustellereignissen gleichen Namens zu.
 */
enum class Protokollereignis {
    /** Handy: QR-Code des PCs beantwortet, die Zahl ist die Nummer des neuen Geräts. */
    KOPPLUNG_BEANTWORTET,

    /** Handy: Koppeln gescheitert, die Zahl ist ein [Fehlercode]. */
    KOPPLUNG_GESCHEITERT,

    /** Handy: Verlauf für den PC gesammelt, die Zahl ist die Anzahl der Nachrichten. */
    VERLAUF_NACHRICHTEN,

    /** Handy: … und die Anzahl der Gespräche. */
    VERLAUF_GESPRAECHE,

    /** Handy: Verlauf verschlüsselt beim Server abgelegt, die Zahl ist seine Größe in Bytes. */
    VERLAUF_HOCHGELADEN,

    /** Handy: Verweis auf den Verlauf an die eigenen Geräte geschickt, die Zahl ist die Anzahl der Geräte. */
    VERLAUF_GESCHICKT,

    /** Handy: Verweis ließ sich an kein eigenes Gerät schicken (der Server kennt keinen PC oder er hat noch keine Schlüssel). Wird wiederholt. */
    VERLAUF_OHNE_PC,

    /** Handy: Übergabe gescheitert, die Zahl ist ein [Fehlercode]. Ohne Netz versucht es der Briefträger später. */
    VERLAUF_GESCHEITERT,

    /** Handy: Übergabe nach Ablauf der Frist aufgegeben (der PC nahm sie nie an). */
    VERLAUF_AUFGEGEBEN,

    /** PC: Verweis auf einen Verlauf angekommen und vorgemerkt. */
    UEBERGABE_ANGEKOMMEN,

    /** PC oder Handy: Verweis nicht angenommen. Zahl 1: nicht von einem eigenen Gerät, 2: dieses Gerät ist kein PC. */
    UEBERGABE_ABGELEHNT,

    /** PC: Verlauf vom Server geladen, die Zahl ist seine Größe in Bytes. */
    UEBERGABE_GELADEN,

    /** PC: Laden oder Lesen gescheitert, die Zahl ist ein [Fehlercode]. */
    UEBERGABE_GESCHEITERT,

    /** PC: Einträge im geladenen Verlauf. */
    UEBERGABE_EINTRAEGE,

    /** PC: neu übernommene Nachrichten. */
    UEBERNOMMEN_NACHRICHTEN,

    /** PC: Gespräche im geladenen Verlauf. */
    UEBERNOMMEN_GESPRAECHE,

    /** PC: Nachrichten, die hier schon standen (gleiche Kennung). */
    UEBERSPRUNGEN_SCHON_DA,

    /** PC: eigene Nachrichten, die auf dem Handy noch auf das Senden warten. */
    UEBERSPRUNGEN_WARTEND,

    /** PC: Nachrichten, deren Kopf sich nicht lesen ließ. */
    UEBERSPRUNGEN_UNLESBAR,

    /** Eine Nachricht ließ sich nicht entschlüsseln und erscheint als „unlesbar“. */
    UNLESBAR,

    /** Ein Fehler im Hintergrund des Briefträgers, die Zahl ist ein [Fehlercode]. Der nächste Anstoß versucht es neu. */
    HINTERGRUND_FEHLER,

    /** Ein Anhang beginnt hochzugehen, die Zahl ist seine Größe in Bytes (seit dem Paket „Sende-Fortschritt“). */
    HOCHLADEN_BEGONNEN,

    /** Ein abgebrochenes Hochladen geht weiter, die Zahl ist, wie viele Bytes schon beim Server liegen. */
    HOCHLADEN_FORTGESETZT,

    /** Hochladen abgebrochen, die Zahl ist ein [Fehlercode]. Der Briefträger versucht es von selbst wieder. */
    HOCHLADEN_ABGEBROCHEN,

    /** Der Server kannte das angefangene Hochladen nicht mehr (nach 24 h weggeräumt), es beginnt neu. */
    HOCHLADEN_NEU_BEGONNEN,

    /** Anhang ganz oben, die Zahl ist seine Größe in Bytes. */
    HOCHLADEN_FERTIG,
}

/** Bekommt die [Protokollereignis]se des Kerns. Von beliebigen Fäden, darf nicht blockieren und nicht werfen. */
fun interface Protokollant {
    fun vermerken(ereignis: Protokollereignis, zahl: Long)
}

/**
 * Eine Ausnahme als Zahl, ohne ihren Text (der könnte Inhalt tragen): Netzfehler 1000 + Art, Protokollfehler 2000 +
 * Art, sonst 3000 + feste Nummer der Klasse. [text] macht daraus wieder etwas Lesbares für das Log.
 */
object Fehlercode {
    private val KLASSEN = listOf(
        "IllegalArgumentException", "IllegalStateException", "IOException", "SocketTimeoutException",
        "NullPointerException", "IndexOutOfBoundsException", "ArithmeticException", "OutOfMemoryError",
        "UnsupportedOperationException", "ConcurrentModificationException", "NoSuchElementException",
    )

    fun von(fehler: Throwable): Long = when (fehler) {
        is Netzfehler -> 1000L + fehler.art.ordinal
        is Protokollfehler -> 2000L + fehler.art.ordinal
        else -> 3000L + (KLASSEN.indexOf(fehler.javaClass.simpleName) + 1)
    }

    fun text(code: Long): String = when (code) {
        in 1000 until 2000 -> "Netz: " + (Netzfehlerart.entries.getOrNull((code - 1000).toInt())?.name ?: "?")
        in 2000 until 3000 -> "Protokoll: " + (Fehlerart.entries.getOrNull((code - 2000).toInt())?.name ?: "?")
        in 3001 until 4000 -> KLASSEN.getOrNull((code - 3001).toInt()) ?: "?"
        3000L -> "andere Ausnahme"
        else -> code.toString()
    }

    /** Ereignisse, deren Zahl ein Fehlercode ist. */
    val TRAEGT_FEHLER = setOf(
        Protokollereignis.KOPPLUNG_GESCHEITERT, Protokollereignis.VERLAUF_GESCHEITERT,
        Protokollereignis.UEBERGABE_GESCHEITERT, Protokollereignis.HINTERGRUND_FEHLER,
        Protokollereignis.HOCHLADEN_ABGEBROCHEN,
    )
}

/** Zählt beim Übernehmen eines Verlaufs mit ([Verlauf.uebernehmen]). */
internal class Uebernahmezahlen {
    var neu = 0
    var schonDa = 0
    var wartend = 0
    var unlesbar = 0
    var gespraeche = 0
}
