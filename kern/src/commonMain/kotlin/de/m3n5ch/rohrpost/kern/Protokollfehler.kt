package de.m3n5ch.rohrpost.kern

/** Was beim Ver- und Entschlüsseln schiefgehen kann. Die Oberfläche entscheidet daraus, was sie zeigt. */
enum class Fehlerart(internal val text: String) {
    /** Daten passen nicht zum Format, sind verändert oder die MAC stimmt nicht. Bricht immer ab. */
    UNGUELTIG("Ungültige Daten"),

    /** Diese Nachricht wurde schon entschlüsselt. */
    DOPPELT("Nachricht schon empfangen"),

    /** Für dieses Gerät gibt es keine Sitzung und kein Schlüsselbündel. */
    KEINE_SITZUNG("Keine Sitzung mit diesem Gerät"),

    /** Ein geprüfter Kontakt hat einen neuen Identitätsschlüssel. Senden geht erst nach [Geraet.aenderungAnnehmen]. */
    IDENTITAET_GEAENDERT("Identitätsschlüssel hat sich geändert"),

    /** Die Nachricht nennt einen Prekey, den dieses Gerät nicht (mehr) hat. */
    PREKEY_FEHLT("Prekey nicht vorhanden"),

    /** Das Gerät ist noch nicht eingerichtet oder die Ablage passt nicht dazu. */
    NICHT_EINGERICHTET("Gerät nicht eingerichtet"),

    /** Das Absenderzertifikat einer versiegelten Nachricht passt nicht zu den bekannten Wurzeln oder ist abgelaufen. */
    ZERTIFIKAT("Absenderzertifikat ungültig"),

    /** Der Anhang liegt (noch) nicht auf dem Handy (seit M6). */
    NICHT_DA("Anhang nicht vorhanden"),

    /**
     * Die gespeicherte Sitzung mit dem Absender war beschädigt und ist verworfen. Diese Nachricht ging damit
     * verloren, die nächste an ihn baut die Sitzung neu auf.
     */
    SITZUNG_BESCHAEDIGT("Gespeicherte Sitzung beschädigt"),

    /** Der Notfallcode öffnet nur die Sicherungsdatei, die Sicherung beim Server gehört zu einem anderen (Paket „Chats als Datei“). */
    ANDERE_SICHERUNG("Sicherung beim Server gehört zu einem anderen Notfallcode"),
}

/**
 * Fehler des Protokollkerns. Die Meldung ist ein fester Text ohne Eingabewerte und ohne angehängte Ursache,
 * damit nie ein Schlüssel oder Inhalt in ein Log gerät (AGENTS.md, Regel 4).
 */
class Protokollfehler internal constructor(
    val art: Fehlerart,
    /** Bei versiegelten Nachrichten der Absender aus dem Zertifikat, wenn erst das Innere scheiterte. */
    internal val absender: Geraeteadresse? = null,
) : Exception(art.text)
