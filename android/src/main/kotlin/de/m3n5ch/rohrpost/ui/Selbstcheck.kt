package de.m3n5ch.rohrpost.ui

/**
 * Selbstcheck „Zustellung prüfen“: Was dieses Handy einstellen muss, damit Nachrichten und Anrufe auch bei
 * geschlossener App sofort ankommen und sich melden. Nur Zustände von Android und der App, keine Inhalte. Die
 * Werte liest das Fenster bei jedem Zurückkommen neu ([Hintergrund]), die Regeln hier sind ohne Gerät prüfbar.
 */
enum class Pruefpunkt {
    /** Benachrichtigungen für Rohrpost erlaubt (Berechtigung und Schalter der App). */
    BENACHRICHTIGUNGEN,

    /** Kanal „Nachrichten“ an und mit hoher Wichtigkeit. */
    KANAL_NACHRICHTEN,

    /** Kanal „Anrufe“ an und mit hoher Wichtigkeit. */
    KANAL_ANRUFE,

    /** Akku „Nicht eingeschränkt“: vom Akkusparen ausgenommen. */
    AKKU,

    /** Akku „Eingeschränkt“: dann kommt bei geschlossener App nichts an. */
    EINGESCHRAENKT,

    /** Hintergrunddaten erlaubt (Datensparmodus oder Schalter der App). */
    HINTERGRUNDDATEN,

    /** Push über Google: Kennung beim eigenen Server angemeldet (Anrufe zählen für den Streifen nicht). */
    PUSH,

    /** Anrufe groß auf dem gesperrten Handy (ab Android 14 eigene Erlaubnis). */
    VOLLBILD,

    /** „Bitte nicht stören“ ist gerade an. Nur ein Hinweis, das stellt jeder selbst. */
    NICHT_STOEREN,
}

enum class Ampel { OK, WARNUNG, FEHLT }

/** Wie laut ein Kanal ist: hoch (Ton, Banner), leiser oder ganz aus. */
enum class Kanalstufe { LAUT, LEISE, AUS }

/** Stand der Push-Kennung beim eigenen Server. */
enum class Pushstand {
    ANGEMELDET,

    /** Gerade beim Anmelden (nach dem Einrichten oder „Erneut versuchen“), noch kein Ergebnis. Gelb. */
    MELDET,

    /** Anmelden ist gescheitert oder kam nicht, etwa ohne Google-Play-Dienste oder ohne Netz. Rot. */
    WARTET,

    /** Diese Fassung ist ohne Firebase gebaut (CI), sie kann das Handy nicht wecken. Gelb, nur Bauten zum Prüfen. */
    OHNE_FIREBASE,
}

class Befund(val punkt: Pruefpunkt, val ampel: Ampel) {
    override fun toString(): String = "Befund($punkt, $ampel)"
}

object Selbstcheck {
    /** Alle Punkte in fester Reihenfolge, das Wichtigste zuerst. */
    fun befunde(h: Hintergrund, push: Pushstand): List<Befund> = listOf(
        Befund(Pruefpunkt.BENACHRICHTIGUNGEN, if (h.benachrichtigungen) Ampel.OK else Ampel.FEHLT),
        Befund(Pruefpunkt.KANAL_NACHRICHTEN, kanal(h.kanalNachrichten)),
        Befund(Pruefpunkt.EINGESCHRAENKT, if (h.eingeschraenkt) Ampel.FEHLT else Ampel.OK),
        Befund(Pruefpunkt.AKKU, if (h.akku) Ampel.OK else Ampel.FEHLT),
        Befund(Pruefpunkt.HINTERGRUNDDATEN, if (h.hintergrunddaten) Ampel.OK else Ampel.FEHLT),
        Befund(
            Pruefpunkt.PUSH,
            when (push) {
                Pushstand.ANGEMELDET -> Ampel.OK
                Pushstand.WARTET -> Ampel.FEHLT
                Pushstand.MELDET, Pushstand.OHNE_FIREBASE -> Ampel.WARNUNG
            },
        ),
        Befund(Pruefpunkt.KANAL_ANRUFE, kanal(h.kanalAnrufe)),
        Befund(Pruefpunkt.VOLLBILD, if (h.vollbild) Ampel.OK else Ampel.WARNUNG),
        Befund(Pruefpunkt.NICHT_STOEREN, if (h.nichtStoeren) Ampel.WARNUNG else Ampel.OK),
    )

    /** Ob irgendetwas rot ist (Zusammenfassung in der Ansicht). */
    fun fehlt(befunde: List<Befund>): Boolean = befunde.any { it.ampel == Ampel.FEHLT }

    /**
     * Ob beim Start der Streifen „Nachrichten könnten zu spät kommen“ erscheint: nur bei roten Punkten, die
     * Nachrichten aufhalten. Gelbe (leiser Kanal, Vollbild, „Bitte nicht stören“, Anmeldung läuft) und der Kanal
     * „Anrufe“ stehen nur in der Ansicht.
     */
    fun streifen(befunde: List<Befund>): Boolean =
        befunde.any { it.ampel == Ampel.FEHLT && it.punkt != Pruefpunkt.KANAL_ANRUFE }

    private fun kanal(k: Kanalstufe): Ampel = when (k) {
        Kanalstufe.LAUT -> Ampel.OK
        Kanalstufe.LEISE -> Ampel.WARNUNG
        Kanalstufe.AUS -> Ampel.FEHLT
    }
}
