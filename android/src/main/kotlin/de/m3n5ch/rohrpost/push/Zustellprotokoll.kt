package de.m3n5ch.rohrpost.push

import de.m3n5ch.rohrpost.kern.Fehlercode
import de.m3n5ch.rohrpost.kern.Protokollereignis
import java.nio.ByteBuffer

/**
 * Was auf dem Weg einer Nachricht zu diesem Handy geschah, damit sich verspätete Zustellung erklären lässt (wie
 * bei Signal: Nachrichten kamen erst beim Öffnen der App). Nur Uhrzeit und ein festes Ereignis, nie Inhalt,
 * Absender oder Kennungen (AGENTS.md, Regel 4). Liegt nur in der verschlüsselten Ablage (Regel 5), geht nie an
 * den Server und nicht in die Sicherung.
 */
enum class Zustellereignis(val zahl: Int) {
    /** Der Prozess startete (etwa geweckt von einem Push). */
    START(1),

    /** Push mit hoher Priorität angekommen. */
    PUSH_HOCH(2),

    /** Push mit normaler Priorität angekommen (so geschickt, etwa Bestätigungen). */
    PUSH_NORMAL(3),

    /** Push hoch geschickt, aber von Android auf normal abgestuft (FCM „deprioritized“): kommt verspätet. */
    PUSH_ABGESTUFT(4),

    /** Push verarbeitet: entschlüsselt, abgelegt und quittiert oder abgeholt. */
    PUSH_VERARBEITET(5),

    /** Push nicht verarbeitet (Ablage nicht rechtzeitig offen oder kein Netz), Nachholen geplant. */
    PUSH_GESCHEITERT(6),

    /** Google hat Pushs verworfen (zu viele oder zu alt), Nachholen geplant. */
    PUSHS_VERWORFEN(7),

    /** Der Nachholdienst hat das Postfach abgeholt. */
    NACHGEHOLT(8),

    /** Der Nachholdienst kam nicht durch, Android versucht es später wieder. */
    NACHHOLEN_GESCHEITERT(9),

    /** Websocket verbunden (App zu sehen oder Anruf). */
    VERBUNDEN(10),

    /** Websocket getrennt, ab jetzt kommt alles über Push. */
    GETRENNT(11),

    /** Server nicht erreichbar, der Briefträger versucht es weiter. */
    KEIN_SERVER(12),

    /** Push-Kennung beim eigenen Server angemeldet. */
    KENNUNG_GEMELDET(13),

    /** Push-Kennung ließ sich nicht anmelden, nächster Versuch beim Öffnen oder wenn Internet da ist. */
    KENNUNG_GESCHEITERT(14),

    /** Die App ist ohne Firebase gebaut, es gibt keinen Push. */
    OHNE_FIREBASE(15),

    /** Benachrichtigung gezeigt. */
    BENACHRICHTIGT(16),

    /** Benachrichtigung nicht gezeigt, weil Benachrichtigungen für Rohrpost aus sind. */
    NICHT_ERLAUBT(17),

    /** Firebase gestartet, Push-Kennung bei Google angefragt. */
    KENNUNG_ANGEFRAGT(18),

    /** Push-Kennung von Google erhalten. */
    KENNUNG_ERHALTEN(19),

    /** Eine Sprach- oder Dateisendung wurde nicht angenommen (etwa Speicher voll oder Datei weg). */
    SENDEN_GESCHEITERT(20),

    /** Eine Sprachnachricht wurde abgeschrieben. */
    ABSCHRIFT_FERTIG(21),

    /** Das Abschreiben einer Sprachnachricht ist gescheitert. */
    ABSCHRIFT_GESCHEITERT(22),

    // Seit dem Paket „Logging“: was der Kern beim Koppeln und bei der Übergabe des Verlaufs an den PC tut, gleiche
    // Namen wie [Protokollereignis] (der Test prüft das). Die Zahl am Eintrag ist eine Anzahl, Größe, Gerätenummer
    // oder ein Fehlercode ([Fehlercode]), nie Inhalt oder Kennungen.
    KOPPLUNG_BEANTWORTET(23),
    KOPPLUNG_GESCHEITERT(24),
    VERLAUF_NACHRICHTEN(25),
    VERLAUF_GESPRAECHE(26),
    VERLAUF_HOCHGELADEN(27),
    VERLAUF_GESCHICKT(28),
    VERLAUF_OHNE_PC(29),
    VERLAUF_GESCHEITERT(30),
    UEBERGABE_ANGEKOMMEN(31),
    UEBERGABE_ABGELEHNT(32),
    UEBERGABE_GELADEN(33),
    UEBERGABE_GESCHEITERT(34),
    UEBERGABE_EINTRAEGE(35),
    UEBERNOMMEN_NACHRICHTEN(36),
    UEBERNOMMEN_GESPRAECHE(37),
    UEBERSPRUNGEN_SCHON_DA(38),
    UEBERSPRUNGEN_WARTEND(39),
    UEBERSPRUNGEN_UNLESBAR(40),
    UNLESBAR(41),
    HINTERGRUND_FEHLER(42),
    VERLAUF_AUFGEGEBEN(43),
    HOCHLADEN_BEGONNEN(44),
    HOCHLADEN_FORTGESETZT(45),
    HOCHLADEN_ABGEBROCHEN(46),
    HOCHLADEN_NEU_BEGONNEN(47),
    HOCHLADEN_FERTIG(48),
    ;

    companion object {
        fun von(zahl: Int): Zustellereignis? = entries.firstOrNull { it.zahl == zahl }

        /** Das Ereignis gleichen Namens zu einem des Kerns. */
        fun von(kern: Protokollereignis): Zustellereignis = valueOf(kern.name)
    }
}

/** [zahl]: siehe die Ereignisse des Kerns, sonst 0. */
class Zustelleintrag(val zeit: Long, val ereignis: Zustellereignis, val zahl: Long = 0) {
    override fun toString(): String = "Zustelleintrag($ereignis)"
}

object Zustellprotokoll {
    /** Höchstens so viele Einträge, die ältesten fallen weg. */
    const val HOECHSTENS = 2000

    /** Einträge älter als 14 Tage fallen weg. */
    const val TAGE = 14
    private const val TAG_MS = 24 * 60 * 60 * 1000L
    private const val FASSUNG_1: Byte = 1
    private const val EINTRAG_1 = 9
    private const val FASSUNG: Byte = 2
    private const val EINTRAG = 17

    /** Hängt [neu] an und kürzt auf [HOECHSTENS] und [TAGE]. */
    fun anhaengen(alt: List<Zustelleintrag>, neu: Zustelleintrag, jetzt: Long): List<Zustelleintrag> {
        val grenze = jetzt - TAGE * TAG_MS
        return (alt + neu).filter { it.zeit >= grenze }.takeLast(HOECHSTENS)
    }

    /**
     * Format Fassung 2 (seit dem Paket „Logging“): ein Byte Fassung, dann je Eintrag 8 Bytes Zeit (ms), 1 Byte
     * Ereignis und 8 Bytes Zahl, Big Endian. Fassung 1 (ohne Zahl) wird noch gelesen.
     */
    fun kodieren(eintraege: List<Zustelleintrag>): ByteArray {
        val puffer = ByteBuffer.allocate(1 + eintraege.size * EINTRAG)
        puffer.put(FASSUNG)
        eintraege.forEach {
            puffer.putLong(it.zeit)
            puffer.put(it.ereignis.zahl.toByte())
            puffer.putLong(it.zahl)
        }
        return puffer.array()
    }

    /** Liest streng, unbekannte Ereignisse fallen weg. Kaputtes gilt als leer, es ist nur ein Protokoll. */
    fun lesen(bytes: ByteArray?): List<Zustelleintrag> {
        if (bytes == null || bytes.isEmpty()) return emptyList()
        val laenge = when (bytes[0]) {
            FASSUNG_1 -> EINTRAG_1
            FASSUNG -> EINTRAG
            else -> return emptyList()
        }
        if ((bytes.size - 1) % laenge != 0) return emptyList()
        val puffer = ByteBuffer.wrap(bytes, 1, bytes.size - 1)
        return List((bytes.size - 1) / laenge) {
            val zeit = puffer.getLong()
            val ereignis = Zustellereignis.von(puffer.get().toInt())
            val zahl = if (laenge == EINTRAG) puffer.getLong() else 0
            ereignis?.let { e -> Zustelleintrag(zeit, e, zahl) }
        }.filterNotNull()
    }

    /**
     * Das Protokoll als Text zum Teilen (Knopf „Teilen“ in den Logs), älteste zuerst: Zeit, Ereignis, Zahl. Nur
     * feste Namen und Zahlen, nie Inhalt (Regel 4).
     */
    fun alsText(eintraege: List<Zustelleintrag>, kopf: String, zone: java.util.TimeZone = java.util.TimeZone.getDefault()): String {
        val uhr = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.GERMANY).apply { timeZone = zone }
        val text = StringBuilder(kopf).append('\n')
        for (e in eintraege.sortedBy { it.zeit }) {
            text.append(uhr.format(java.util.Date(e.zeit))).append("  ").append(e.ereignis.name)
            zahlText(e)?.let { text.append("  ").append(it) }
            text.append('\n')
        }
        return text.toString()
    }

    private val OHNE_ZAHL = setOf(Protokollereignis.VERLAUF_OHNE_PC, Protokollereignis.UEBERGABE_ANGEKOMMEN, Protokollereignis.UNLESBAR, Protokollereignis.VERLAUF_AUFGEGEBEN, Protokollereignis.HOCHLADEN_NEU_BEGONNEN)

    /** Die Zahl eines Eintrags lesbar (Fehlercode als Name), `null`, wenn das Ereignis keine trägt. */
    fun zahlText(e: Zustelleintrag): String? {
        val kern = runCatching { Protokollereignis.valueOf(e.ereignis.name) }.getOrNull() ?: return null
        if (kern in OHNE_ZAHL) return null
        return if (kern in Fehlercode.TRAEGT_FEHLER) Fehlercode.text(e.zahl) else e.zahl.toString()
    }
}
